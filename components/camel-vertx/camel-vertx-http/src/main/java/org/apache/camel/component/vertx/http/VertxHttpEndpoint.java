/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.component.vertx.http;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import io.vertx.core.Vertx;
import io.vertx.core.http.PoolOptions;
import io.vertx.core.net.ClientOptionsBase;
import io.vertx.core.net.ProxyOptions;
import io.vertx.ext.web.client.WebClient;
import io.vertx.ext.web.client.WebClientOptions;
import io.vertx.ext.web.client.WebClientSession;
import io.vertx.ext.web.client.spi.CookieStore;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.vertx.common.VertxHelper;
import org.apache.camel.http.base.HttpHelper;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.http.HttpUtil;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.URISupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@UriEndpoint(firstVersion = "3.5.0", scheme = "vertx-http", title = "Vert.x HTTP Client", syntax = "vertx-http:httpUri",
             category = { Category.HTTP }, producerOnly = true, lenientProperties = true,
             headersClass = VertxHttpConstants.class)
@BodyTypes(producerIn = @BodyType(value = { Carrier.NULL, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  description = "The request body: text, bytes, a stream or a file (a file as a multipart form"
                                                + " with multipartUpload), or a Vert.x Buffer, MultiMap (a form) or"
                                                + " MultipartForm. A Map, a List or a POJO fails: marshal it first. Without"
                                                + " httpMethod, a query string in the URI or no body sends a GET, and a body a"
                                                + " POST"),
           producerOut = @BodyType(value = { Carrier.BYTES, Carrier.NULL },
                                   description = "The response body as a byte array, or null for a response without a body. A"
                                                 + " Vert.x Buffer with responsePayloadAsByteArray=false, which stream caching"
                                                 + " turns into a stream"))
public class VertxHttpEndpoint extends DefaultEndpoint implements EndpointServiceLocation {

    private static final Logger LOG = LoggerFactory.getLogger(VertxHttpEndpoint.class);

    @UriParam
    private final VertxHttpConfiguration configuration;

    private final AtomicBoolean deniedSerializedResponseReported = new AtomicBoolean();
    private WebClient webClient;
    private int minOkRange;
    private int maxOkRange;

    public VertxHttpEndpoint(String uri, VertxHttpComponent component, VertxHttpConfiguration configuration) {
        super(uri, component);
        this.configuration = configuration;
    }

    @Override
    public String getServiceUrl() {
        if (configuration != null && configuration.getHttpUri() != null) {
            return configuration.getHttpUri().toString();
        }
        return null;
    }

    @Override
    public String getServiceProtocol() {
        return "http";
    }

    @Override
    public VertxHttpComponent getComponent() {
        return (VertxHttpComponent) super.getComponent();
    }

    @Override
    protected void doInit() throws Exception {
        String range = configuration.getOkStatusCodeRange();
        parseStatusRange(range);
    }

    private void parseStatusRange(String range) {
        if (!range.contains(",")) {
            if (!HttpUtil.parseStatusRange(range, this::setRanges)) {
                minOkRange = Integer.parseInt(range);
                maxOkRange = minOkRange;
            }
        }
    }

    private void setRanges(int minOkRange, int maxOkRange) {
        this.minOkRange = minOkRange;
        this.maxOkRange = maxOkRange;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new VertxHttpProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("vertx-http consumers are not supported");
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        if (webClient == null) {
            WebClientOptions options;
            if (configuration.getWebClientOptions() != null) {
                // a copy, as the options can be shared with other endpoints (component option), and the
                // sslContextParameters of this endpoint must not end up in them
                options = new WebClientOptions(configuration.getWebClientOptions());
                warnIfOptionsIgnored();
            } else {
                if (configuration.getConnectTimeout() < 0) {
                    throw new IllegalArgumentException(
                            "connectTimeout must be 0 (no timeout) or more, was: " + configuration.getConnectTimeout());
                }
                options = new WebClientOptions();
                options.setDecompressionSupported(configuration.isUseCompression());
                options.setConnectTimeout(configuration.getConnectTimeout());

                if (configuration.getTracingPolicy() != null) {
                    options.setTracingPolicy(configuration.getTracingPolicy());
                }

                configureProxyOptionsIfRequired(options);
            }

            SSLContextParameters sslContextParameters = configuration.getSslContextParameters();
            if (sslContextParameters != null) {
                VertxHelper.setupSSLOptions(getCamelContext(), sslContextParameters, options);
                warnIfHttpAddressWithSsl();
            }

            PoolOptions poolOptions = new PoolOptions()
                    .setHttp1MaxSize(configuration.getMaxPoolSize())
                    .setMaxWaitQueueSize(configuration.getMaxWaitQueueSize())
                    .setMaxLifetime((int) Math.min(configuration.getMaxPoolLifetime(), Integer.MAX_VALUE))
                    .setMaxLifetimeUnit(TimeUnit.MILLISECONDS);
            webClient = WebClient.create(getVertx(), options, poolOptions);
            if (configuration.isSessionManagement()) {
                CookieStore cookieStore
                        = configuration.getCookieStore() == null ? CookieStore.build() : configuration.getCookieStore();
                webClient = WebClientSession.create(webClient, cookieStore);
            }
        }
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        if (webClient != null) {
            webClient.close();
            webClient = null;
        }
    }

    @Override
    public boolean isLenientProperties() {
        return true;
    }

    public VertxHttpConfiguration getConfiguration() {
        return configuration;
    }

    protected Vertx getVertx() {
        return getComponent().getVertx();
    }

    protected WebClient getWebClient() {
        return this.webClient;
    }

    protected boolean isStatusCodeOk(int responseCode) {
        if (minOkRange > 0) {
            return responseCode >= minOkRange && responseCode <= maxOkRange;
        } else {
            return HttpHelper.isStatusCodeOk(responseCode, configuration.getOkStatusCodeRange());
        }
    }

    private void warnIfOptionsIgnored() {
        List<String> ignored = new ArrayList<>();
        if (configuration.getConnectTimeout() != ClientOptionsBase.DEFAULT_CONNECT_TIMEOUT) {
            ignored.add("connectTimeout");
        }
        if (configuration.isUseCompression()) {
            ignored.add("useCompression");
        }
        if (configuration.getTracingPolicy() != null) {
            ignored.add("tracingPolicy");
        }
        if (isProxyConfigurationPresent()) {
            ignored.add("proxy options");
        }
        if (!ignored.isEmpty()) {
            LOG.warn("The options {} (of the endpoint or of the component) are not used by the endpoint {} because"
                     + " webClientOptions is set: set them on the WebClientOptions instead",
                    ignored, URISupport.sanitizeUri(getEndpointUri()));
        }
    }

    private void warnIfHttpAddressWithSsl() {
        URI httpUri = configuration.getHttpUri();
        if (httpUri != null && "http".equalsIgnoreCase(httpUri.getScheme())) {
            LOG.warn("sslContextParameters is configured (on the endpoint, on the component or with"
                     + " useGlobalSslContextParameters), but the endpoint {} has an http:// address, which is called"
                     + " without TLS: use an https:// address to call the server with TLS",
                    URISupport.sanitizeUri(getEndpointUri()));
        }
    }

    /**
     * Whether this is the first response of this endpoint that is not deserialized because Java serialization is not
     * allowed, so that it is reported once at WARN level.
     */
    boolean isFirstDeniedSerializedResponse() {
        return deniedSerializedResponseReported.compareAndSet(false, true);
    }

    private void configureProxyOptionsIfRequired(WebClientOptions options) {
        if (isProxyConfigurationPresent()) {
            ProxyOptions proxyOptions = new ProxyOptions();

            if (ObjectHelper.isNotEmpty(configuration.getProxyHost())) {
                proxyOptions.setHost(configuration.getProxyHost());
            }

            if (ObjectHelper.isNotEmpty(configuration.getProxyPort())) {
                proxyOptions.setPort(configuration.getProxyPort());
            }

            if (ObjectHelper.isNotEmpty(configuration.getProxyUsername())) {
                proxyOptions.setUsername(configuration.getProxyUsername());
            }

            if (ObjectHelper.isNotEmpty(configuration.getProxyPassword())) {
                proxyOptions.setPassword(configuration.getProxyPassword());
            }

            if (ObjectHelper.isNotEmpty(configuration.getProxyType())) {
                proxyOptions.setType(configuration.getProxyType());
            }

            options.setProxyOptions(proxyOptions);
        }
    }

    private boolean isProxyConfigurationPresent() {
        return ObjectHelper.isNotEmpty(configuration.getProxyHost())
                || ObjectHelper.isNotEmpty(configuration.getProxyPort())
                || ObjectHelper.isNotEmpty(configuration.getProxyUsername())
                || ObjectHelper.isNotEmpty(configuration.getProxyPassword())
                || ObjectHelper.isNotEmpty(configuration.getProxyType());
    }
}
