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
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import io.vertx.core.Vertx;
import io.vertx.core.VertxOptions;
import io.vertx.core.http.PoolOptions;
import io.vertx.core.net.ProxyType;
import io.vertx.core.tracing.TracingPolicy;
import io.vertx.ext.web.client.WebClientOptions;
import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.Producer;
import org.apache.camel.SSLContextParametersAware;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.RestConfiguration;
import org.apache.camel.spi.RestProducerFactory;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.HeaderFilterStrategyComponent;
import org.apache.camel.support.RestProducerFactoryHelper;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.UnsafeUriCharactersEncoder;

@Component("vertx-http")
public class VertxHttpComponent extends HeaderFilterStrategyComponent
        implements RestProducerFactory, SSLContextParametersAware {

    private volatile boolean managedVertx;

    @Metadata(label = "security",
              description = "The user name to use for basic authentication. Used by the endpoints that do not set it.")
    private String basicAuthUsername;
    @Metadata(label = "security", security = "secret",
              description = "The password to use for basic authentication. Used by the endpoints that do not set it.")
    private String basicAuthPassword;
    @Metadata(label = "security", security = "secret",
              description = "The bearer token to use for bearer token authentication. Used by the endpoints that do not"
                            + " set it.")
    private String bearerToken;
    @Metadata(label = "security",
              description = "To configure security using SSLContextParameters. Used for https:// addresses only: an"
                            + " http:// address is called without TLS.")
    private SSLContextParameters sslContextParameters;
    @Metadata(label = "proxy",
              description = "The host name of the proxy server. Used by the endpoints that do not set it. The proxy"
                            + " options are not applied when webClientOptions is set.")
    private String proxyHost;
    @Metadata(label = "proxy",
              description = "The port of the proxy server. Used by the endpoints that do not set it. Vert.x uses 3128"
                            + " when a proxy is configured without a port.")
    private Integer proxyPort;
    @Metadata(label = "proxy", enums = "HTTP,SOCKS4,SOCKS5",
              description = "The type of the proxy server. Used by the endpoints that do not set it. Vert.x uses HTTP"
                            + " when not set.")
    private ProxyType proxyType;
    @Metadata(label = "proxy", description = "The proxy server username if authentication is required.")
    private String proxyUsername;
    @Metadata(label = "proxy", security = "secret",
              description = "The proxy server password if authentication is required.")
    private String proxyPassword;

    @Metadata(label = "advanced",
              description = "To use an existing Vert.x instance. When not set, the single Vertx in the registry is used,"
                            + " otherwise the component creates its own instance and closes it when it stops.")
    private volatile Vertx vertx;
    @Metadata(label = "advanced",
              description = "The options of the Vert.x instance that the component creates, when it does not use an"
                            + " existing one.")
    private VertxOptions vertxOptions;
    @Metadata(label = "advanced",
              description = "A custom VertxHttpBinding that controls how the Camel message is turned into the Vert.x"
                            + " HTTP request, and the HTTP response into the Camel message. Used by the endpoints that"
                            + " do not set it.")
    private VertxHttpBinding vertxHttpBinding;
    @Metadata(label = "security", defaultValue = "false",
              description = "Enable usage of global SSL context parameters. Used for https:// addresses only: an"
                            + " http:// address is called without TLS.")
    private boolean useGlobalSslContextParameters;
    @Metadata(label = "advanced", security = "insecure:serialization",
              description = "Whether to allow Java serialization with the content type application/x-java-serialized-object:"
                            + " a request body with this content type is sent as a serialized Java object, and a response"
                            + " with this content type is deserialized into a Java object. This is disabled by default."
                            + " If you enable this, be aware that Java will deserialize the data of the response, which"
                            + " can be a security risk.")
    private boolean allowJavaSerializedObject;
    @Metadata(label = "producer", defaultValue = "true",
              description = "Whether to set the response body as a byte[]. When false, the body is the"
                            + " io.vertx.core.buffer.Buffer of Vert.x. Used as the default of the endpoints.")
    private boolean responsePayloadAsByteArray = true;
    @Metadata(label = "advanced",
              description = "Custom options of the Vert.x WebClient, used by the endpoints that do not set them. When"
                            + " set, the connectTimeout, useCompression, tracingPolicy and proxy options are not"
                            + " applied: set them on these options instead.")
    private WebClientOptions webClientOptions;
    @Metadata(label = "advanced",
              description = "Custom options for configuring the HTTP connection pool. Used by the endpoints that do"
                            + " not set them.")
    private PoolOptions poolOptions;
    @Metadata(label = "advanced",
              description = "The tracing policy used by the HTTP client when integrating with observability frameworks"
                            + " such as OpenTelemetry. If not specified the HTTP client applies a default tracing policy"
                            + " of PROPAGATE. Used by the endpoints that do not set it. Not applied when"
                            + " webClientOptions is set.")
    private TracingPolicy tracingPolicy;

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        VertxHttpConfiguration configuration = new VertxHttpConfiguration();
        configuration.setResponsePayloadAsByteArray(responsePayloadAsByteArray);

        URI uriHttpUriAddress = new URI(UnsafeUriCharactersEncoder.encodeHttpURI(remaining));

        // the configuration starts with a default header filter strategy, so remember whether the endpoint sets one
        boolean endpointHeaderFilterStrategy = parameters.containsKey("headerFilterStrategy");

        VertxHttpEndpoint endpoint = new VertxHttpEndpoint(uri, this, configuration);
        setProperties(endpoint, parameters);

        if (configuration.getBasicAuthUsername() == null) {
            configuration.setBasicAuthUsername(getBasicAuthUsername());
        }
        if (configuration.getBasicAuthPassword() == null) {
            configuration.setBasicAuthPassword(getBasicAuthPassword());
        }
        if (configuration.getBearerToken() == null) {
            configuration.setBearerToken(getBearerToken());
        }
        if (configuration.getSslContextParameters() == null) {
            configuration.setSslContextParameters(getSslContextParameters());
        }
        if (configuration.getProxyType() == null) {
            configuration.setProxyType(getProxyType());
        }
        if (configuration.getProxyHost() == null) {
            configuration.setProxyHost(getProxyHost());
        }
        if (configuration.getProxyPort() == null) {
            configuration.setProxyPort(getProxyPort());
        }
        if (configuration.getProxyUsername() == null) {
            configuration.setProxyUsername(getProxyUsername());
        }
        if (configuration.getProxyPassword() == null) {
            configuration.setProxyPassword(getProxyPassword());
        }
        if (configuration.getSslContextParameters() == null) {
            configuration.setSslContextParameters(retrieveGlobalSslContextParameters());
        }
        if (configuration.getVertxHttpBinding() == null) {
            configuration.setVertxHttpBinding(getVertxHttpBinding());
        }
        if (!endpointHeaderFilterStrategy && getHeaderFilterStrategy() != null) {
            configuration.setHeaderFilterStrategy(getHeaderFilterStrategy());
        }
        if (configuration.getWebClientOptions() == null) {
            configuration.setWebClientOptions(getWebClientOptions());
        }
        if (configuration.getPoolOptions() == null) {
            configuration.setPoolOptions(getPoolOptions());
        }
        if (configuration.getTracingPolicy() == null) {
            configuration.setTracingPolicy(getTracingPolicy());
        }

        // Recreate the http uri with the remaining parameters which the endpoint did not use
        URI httpUri = URISupport.createRemainingURI(
                new URI(
                        uriHttpUriAddress.getScheme(),
                        uriHttpUriAddress.getUserInfo(),
                        uriHttpUriAddress.getHost(),
                        uriHttpUriAddress.getPort(),
                        uriHttpUriAddress.getPath(),
                        uriHttpUriAddress.getQuery(),
                        uriHttpUriAddress.getFragment()),
                parameters);

        configuration.setHttpUri(httpUri);

        return endpoint;
    }

    @Override
    public Producer createProducer(
            CamelContext camelContext, String host,
            String verb, String basePath, String uriTemplate, String queryParameters, String consumes,
            String produces, RestConfiguration configuration, Map<String, Object> parameters)
            throws Exception {
        // avoid leading slash
        basePath = FileUtil.stripLeadingSeparator(basePath);
        uriTemplate = FileUtil.stripLeadingSeparator(uriTemplate);

        // get the endpoint
        String scheme = "vertx-http:";
        String url = scheme + host;
        if (!ObjectHelper.isEmpty(basePath)) {
            url += "/" + basePath;
        }
        if (!ObjectHelper.isEmpty(uriTemplate)) {
            url += "/" + uriTemplate;
        }

        RestConfiguration config = configuration;
        if (config == null) {
            config = CamelContextHelper.getRestConfiguration(getCamelContext(), null, scheme);
        }

        Map<String, Object> map = new HashMap<>();
        // build query string, and append any endpoint configuration properties
        if (config.getProducerComponent() == null || config.getProducerComponent().equals(scheme)) {
            // setup endpoint options
            if (config.getEndpointProperties() != null && !config.getEndpointProperties().isEmpty()) {
                map.putAll(config.getEndpointProperties());
            }
        }

        // get the endpoint
        String query = URISupport.createQueryString(map);
        if (!query.isEmpty()) {
            url = url + "?" + query;
        }

        parameters = parameters != null ? new HashMap<>(parameters) : new HashMap<>();

        // there are cases where we might end up here without component being created beforehand
        // we need to abide by the component properties specified in the parameters when creating
        // the component, one such case is when we switch from "http" to "https" component name
        RestProducerFactoryHelper.setupComponentFor(url, camelContext, (Map<String, Object>) parameters.remove("component"));

        VertxHttpEndpoint endpoint = (VertxHttpEndpoint) camelContext.getEndpoint(url, parameters);
        String path = uriTemplate != null ? uriTemplate : basePath;
        HeaderFilterStrategy headerFilterStrategy
                = resolveAndRemoveReferenceParameter(parameters, "headerFilterStrategy", HeaderFilterStrategy.class);
        if (headerFilterStrategy != null) {
            endpoint.getConfiguration().setHeaderFilterStrategy(headerFilterStrategy);
        } else {
            endpoint.getConfiguration().setHeaderFilterStrategy(new VertxHttpRestHeaderFilterStrategy(path, queryParameters));
        }
        // the endpoint must be started before creating the producer
        ServiceHelper.startService(endpoint);

        return endpoint.createProducer();
    }

    @Override
    protected void doInit() throws Exception {
        if (vertx == null) {
            Set<Vertx> vertxes = getCamelContext().getRegistry().findByType(Vertx.class);
            if (vertxes.size() == 1) {
                vertx = vertxes.iterator().next();
            }
        }
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        if (vertx == null) {
            createManagedVertx();
        }
    }

    private void createManagedVertx() {
        if (vertxOptions != null) {
            vertx = Vertx.vertx(vertxOptions);
        } else {
            vertx = Vertx.vertx();
        }
        managedVertx = true;
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();

        synchronized (this) {
            if (managedVertx && vertx != null) {
                vertx.close();
            }
            vertx = null;
        }
    }

    public Vertx getVertx() {
        if (vertx == null && (isNew() || isInit() || isStarting() || isStarted())) {
            // an endpoint can start before this component: a component resolved while the routes start (the
            // rest-openapi producer picks its HTTP client at that point) is built and initialized but not started,
            // and its endpoint then found no Vert.x (CAMEL-24822); the managed instance is created on first use
            synchronized (this) {
                // re-checked under the monitor doStop uses: a stop that won the race must not be followed by an
                // instance nobody closes
                if (vertx == null && (isNew() || isInit() || isStarting() || isStarted())) {
                    createManagedVertx();
                }
            }
        }
        return vertx;
    }

    /**
     * To use an existing Vert.x instance. When not set, the single Vertx in the registry is used, otherwise the
     * component creates its own instance and closes it when it stops.
     */
    public void setVertx(Vertx vertx) {
        this.vertx = vertx;
    }

    public VertxOptions getVertxOptions() {
        return vertxOptions;
    }

    /**
     * The options of the Vert.x instance that the component creates, when it does not use an existing one.
     */
    public void setVertxOptions(VertxOptions vertxOptions) {
        this.vertxOptions = vertxOptions;
    }

    public VertxHttpBinding getVertxHttpBinding() {
        if (vertxHttpBinding == null) {
            vertxHttpBinding = new DefaultVertxHttpBinding();
        }
        return vertxHttpBinding;
    }

    /**
     * A custom VertxHttpBinding that controls how the Camel message is turned into the Vert.x HTTP request, and the
     * HTTP response into the Camel message. Used by the endpoints that do not set it.
     */
    public void setVertxHttpBinding(VertxHttpBinding vertxHttpBinding) {
        this.vertxHttpBinding = vertxHttpBinding;
    }

    @Override
    public boolean isUseGlobalSslContextParameters() {
        return this.useGlobalSslContextParameters;
    }

    /**
     * Enable usage of global SSL context parameters. Used for https:// addresses only: an http:// address is called
     * without TLS.
     */
    @Override
    public void setUseGlobalSslContextParameters(boolean useGlobalSslContextParameters) {
        this.useGlobalSslContextParameters = useGlobalSslContextParameters;
    }

    public boolean isAllowJavaSerializedObject() {
        return allowJavaSerializedObject;
    }

    /**
     * Whether to allow Java serialization with the content type application/x-java-serialized-object: a request body
     * with this content type is sent as a serialized Java object, and a response with this content type is deserialized
     * into a Java object. This is disabled by default. If you enable this, be aware that Java will deserialize the data
     * of the response, which can be a security risk.
     */
    public void setAllowJavaSerializedObject(boolean allowJavaSerializedObject) {
        this.allowJavaSerializedObject = allowJavaSerializedObject;
    }

    public boolean isResponsePayloadAsByteArray() {
        return responsePayloadAsByteArray;
    }

    /**
     * Whether to set the response body as a byte[]. When false, the body is the io.vertx.core.buffer.Buffer of Vert.x.
     * Used as the default of the endpoints.
     */
    public void setResponsePayloadAsByteArray(boolean responsePayloadAsByteArray) {
        this.responsePayloadAsByteArray = responsePayloadAsByteArray;
    }

    /**
     * The host name of the proxy server. Used by the endpoints that do not set it. The proxy options are not applied
     * when webClientOptions is set.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The port of the proxy server. Used by the endpoints that do not set it. Vert.x uses 3128 when a proxy is
     * configured without a port.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The proxy server username if authentication is required.
     */
    public void setProxyUsername(String proxyUsername) {
        this.proxyUsername = proxyUsername;
    }

    public String getProxyUsername() {
        return proxyUsername;
    }

    /**
     * The proxy server password if authentication is required.
     */
    public void setProxyPassword(String proxyPassword) {
        this.proxyPassword = proxyPassword;
    }

    public String getProxyPassword() {
        return proxyPassword;
    }

    /**
     * The type of the proxy server. Used by the endpoints that do not set it. Vert.x uses HTTP when not set.
     */
    public void setProxyType(ProxyType proxyType) {
        this.proxyType = proxyType;
    }

    public ProxyType getProxyType() {
        return proxyType;
    }

    /**
     * The user name to use for basic authentication. Used by the endpoints that do not set it.
     */
    public void setBasicAuthUsername(String basicAuthUsername) {
        this.basicAuthUsername = basicAuthUsername;
    }

    public String getBasicAuthUsername() {
        return basicAuthUsername;
    }

    /**
     * The password to use for basic authentication. Used by the endpoints that do not set it.
     */
    public void setBasicAuthPassword(String basicAuthPassword) {
        this.basicAuthPassword = basicAuthPassword;
    }

    public String getBasicAuthPassword() {
        return basicAuthPassword;
    }

    /**
     * The bearer token to use for bearer token authentication. Used by the endpoints that do not set it.
     */
    public void setBearerToken(String bearerToken) {
        this.bearerToken = bearerToken;
    }

    public String getBearerToken() {
        return bearerToken;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * To configure security using SSLContextParameters. Used for https:// addresses only: an http:// address is called
     * without TLS.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public WebClientOptions getWebClientOptions() {
        return webClientOptions;
    }

    /**
     * Custom options of the Vert.x WebClient, used by the endpoints that do not set them. When set, the connectTimeout,
     * useCompression, tracingPolicy and proxy options are not applied: set them on these options instead.
     */
    public void setWebClientOptions(WebClientOptions webClientOptions) {
        this.webClientOptions = webClientOptions;
    }

    public PoolOptions getPoolOptions() {
        return poolOptions;
    }

    /**
     * Custom options for configuring the HTTP connection pool. Used by the endpoints that do not set them.
     */
    public void setPoolOptions(PoolOptions poolOptions) {
        this.poolOptions = poolOptions;
    }

    /**
     * The tracing policy used by the HTTP client when integrating with observability frameworks such as OpenTelemetry.
     * If not specified the HTTP client applies a default tracing policy of PROPAGATE. Used by the endpoints that do not
     * set it. Not applied when webClientOptions is set.
     */
    public void setTracingPolicy(TracingPolicy tracingPolicy) {
        this.tracingPolicy = tracingPolicy;
    }

    public TracingPolicy getTracingPolicy() {
        return tracingPolicy;
    }
}
