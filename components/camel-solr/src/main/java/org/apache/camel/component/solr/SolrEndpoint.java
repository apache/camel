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
package org.apache.camel.component.solr;

import java.io.InputStream;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import org.apache.camel.CamelContext;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.URISupport;
import org.apache.solr.client.solrj.SolrClient;
import org.apache.solr.client.solrj.impl.HttpJdkSolrClient;
import org.apache.solr.client.solrj.impl.HttpSolrClientBase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Index, search and delete documents in Apache Solr.
 */
@UriEndpoint(firstVersion = "4.8.0", scheme = "solr", title = "Solr", syntax = "solr:host:port/basePath", producerOnly = true,
             category = { Category.SEARCH }, headersClass = SolrConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  byOption = @BodyType.When(option = "operation", value = "DELETE",
                                                            carriers = { Carrier.TEXT, Carrier.LIST }),
                                  description = "What the operation needs: INSERT a Map or a SolrInputDocument, a List of"
                                                + " them or of @Field beans, a JSON array or XML text, or a file; DELETE the id"
                                                + " or, with deleteByQuery=true, the query, as text or a List of text; SEARCH"
                                                + " the query as text or a SolrQuery; PING does not use it. Convert bytes or a"
                                                + " stream to text first. The CamelSolrField. and CamelSolrQueryString headers"
                                                + " can replace the body"),
           producerOut = @BodyType(value = Carrier.MAP,
                                   description = "The response of Solr as a Map (a SimpleOrderedMap) with the responseHeader"
                                                 + " and, for a search, the documents under response as a SolrDocumentList."
                                                 + " Convert it to a QueryResponse or a SolrPingResponse to read it with"
                                                 + " SolrJ"))
public class SolrEndpoint extends DefaultEndpoint implements EndpointServiceLocation {

    private static final Logger LOG = LoggerFactory.getLogger(SolrEndpoint.class);

    @UriParam
    private final SolrConfiguration configuration;

    private SolrClient solrClient;

    public SolrEndpoint(String uri, SolrComponent component, SolrConfiguration configuration) {
        super(uri, component);
        this.configuration = configuration;
    }

    public SolrConfiguration getConfiguration() {
        return configuration;
    }

    @Override
    public Producer createProducer() {
        return new SolrProducer(this, configuration);
    }

    @Override
    public Consumer createConsumer(Processor processor) {
        throw new UnsupportedOperationException("Cannot consume from a Solr endpoint: " + getEndpointUri());
    }

    @Override
    public String getServiceUrl() {
        return configuration.getSolrBaseUrl();
    }

    @Override
    public String getServiceProtocol() {
        return "solr";
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        // preconfigured solr client
        if (solrClient == null && configuration.getSolrClient() == null) {
            // create solr client from config
            solrClient = createSolrClient();
            LOG.info("Starting SolrClient: {}",
                    getSolrClientInfoString(solrClient, isProcessAsync(solrClient, configuration), this.getEndpointUri()));
        }
    }

    @Override
    protected void doShutdown() throws Exception {
        // stop solr client when created (not pre-configured)
        if (solrClient != null) {
            LOG.info("Stopping SolrClient: {}",
                    getSolrClientInfoString(solrClient, isProcessAsync(solrClient, configuration), this.getEndpointUri()));
            IOHelper.close(solrClient);
            solrClient = null;
        }
    }

    public SolrClient getSolrClient() {
        if (configuration.getSolrClient() != null) {
            return configuration.getSolrClient();
        }
        return solrClient;
    }

    public static String getSolrClientInfoString(SolrClient solrClient, boolean async, String endpointUri) {
        return String.format(
                "%s %s (async=%s; endpoint=%s)",
                solrClient.getClass().getSimpleName(),
                solrClient instanceof HttpJdkSolrClient httpJdkSolrClient
                        ? "@ " + httpJdkSolrClient.getBaseURL()
                        : "",
                async,
                URISupport.sanitizeUri(endpointUri));
    }

    public SolrClient createSolrClient() {
        final HttpJdkSolrClient.Builder builder = new HttpJdkSolrClient.Builder(configuration.getSolrBaseUrl());
        builder.withConnectionTimeout(configuration.getConnectionTimeout(), TimeUnit.MILLISECONDS);
        builder.withRequestTimeout(configuration.getRequestTimeout(), TimeUnit.MILLISECONDS);
        if (checkCredentials()) {
            builder.withBasicAuthCredentials(configuration.getUsername(), configuration.getPassword());
        }
        if (checkSslConfiguration()) {
            if (configuration.getSslContextParameters() != null) {
                builder.withSSLContext(createSslContext(getCamelContext(), configuration.getSslContextParameters()));
            } else if (ObjectHelper.isNotEmpty(configuration.getCertificatePath())) {
                builder.withSSLContext(createSslContextFromCa(getCamelContext(), configuration.getCertificatePath()));
            }
        }
        if (configuration.getCollection() != null) {
            builder.withDefaultCollection(configuration.getCollection());
        }
        return builder.build();
    }

    /**
     * Checks that the username and password options of the client that Camel creates are set together, as the client
     * sends credentials only when both are set.
     *
     * @return true when both are set, so the client uses HTTP basic authentication
     */
    private boolean checkCredentials() {
        final boolean username = ObjectHelper.isNotEmpty(configuration.getUsername());
        final boolean password = ObjectHelper.isNotEmpty(configuration.getPassword());
        if (username != password) {
            throw new IllegalArgumentException(
                    "The " + (username ? "username" : "password") + " option is set, but the "
                                               + (username ? "password" : "username")
                                               + " option is not, so the client would send no credentials to Solr. Set"
                                               + " both options for HTTP basic authentication, or neither, on endpoint: "
                                               + URISupport.sanitizeUri(getEndpointUri()));
        }
        return username;
    }

    /**
     * Checks the SSL options of the client that Camel creates.
     *
     * @return true when the client connects with HTTPS, so the SSL context is configured
     */
    private boolean checkSslConfiguration() {
        final String certificatePath = configuration.getCertificatePath();
        if (ObjectHelper.isNotEmpty(certificatePath) && certificatePath.regionMatches(true, 0, "http:", 0, 5)) {
            throw new IllegalArgumentException(
                    "The certificatePath option must not be an http: URL, as the certificate would be loaded over plain"
                                               + " HTTP. Use the classpath:, file: or https: prefix instead on endpoint: "
                                               + URISupport.sanitizeUri(getEndpointUri()));
        }
        if (configuration.isEnableSSL()) {
            return true;
        }
        final SSLContextParameters sslContextParameters = configuration.getSslContextParameters();
        final boolean global
                = sslContextParameters != null && sslContextParameters == getCamelContext().getSSLContextParameters();
        if (ObjectHelper.isNotEmpty(certificatePath) || (sslContextParameters != null && !global)) {
            throw new IllegalArgumentException(
                    "The certificatePath or sslContextParameters option is set, but enableSSL is false, so the client would"
                                               + " connect to Solr with plain HTTP and not use them. Set enableSSL=true to"
                                               + " connect with HTTPS on endpoint: "
                                               + URISupport.sanitizeUri(getEndpointUri()));
        }
        if (global) {
            LOG.warn("The global SSL context parameters are not used as enableSSL is false, so the client connects to Solr"
                     + " with plain HTTP on endpoint: {}",
                    URISupport.sanitizeUri(getEndpointUri()));
        }
        return false;
    }

    protected static boolean isProcessAsync(SolrClient solrClient, SolrConfiguration configuration) {
        if (!(solrClient instanceof HttpSolrClientBase)) {
            return false;
        }
        return configuration.isAsync();
    }

    /**
     * An SSL context based on the provided {@link SSLContextParameters}. Using SSLContextParameters allows fine-grained
     * TLS configuration such as named groups, signature schemes, cipher suites and protocols (e.g. for post-quantum
     * readiness on JDK 25+).
     *
     * @return a customized SSL Context
     */
    private static SSLContext createSslContext(CamelContext camelContext, SSLContextParameters sslContextParameters) {
        try {
            return sslContextParameters.createSSLContext(camelContext);
        } catch (Exception e) {
            throw new RuntimeException("Failed to create SSLContext from SSLContextParameters", e);
        }
    }

    /**
     * An SSL context based on the self-signed CA, so that using this SSL Context allows to connect to the solr instance
     *
     * @return a customized SSL Context
     */
    private static SSLContext createSslContextFromCa(CamelContext camelContext, String certificatePath) {
        try {
            CertificateFactory factory = CertificateFactory.getInstance("X.509");
            InputStream resolveMandatoryResourceAsInputStream
                    = ResourceHelper.resolveMandatoryResourceAsInputStream(
                            camelContext, certificatePath);
            Certificate trustedCa = factory.generateCertificate(resolveMandatoryResourceAsInputStream);
            KeyStore trustStore = KeyStore.getInstance("pkcs12");
            trustStore.load(null, null);
            trustStore.setCertificateEntry("ca", trustedCa);
            final SSLContext sslContext = SSLContext.getInstance("TLSv1.3");
            TrustManagerFactory trustManagerFactory
                    = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trustManagerFactory.init(trustStore);
            sslContext.init(null, trustManagerFactory.getTrustManagers(), null);
            return sslContext;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

}
