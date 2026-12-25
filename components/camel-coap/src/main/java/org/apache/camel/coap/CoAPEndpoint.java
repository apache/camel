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
package org.apache.camel.coap;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.Iterator;
import java.util.List;

import javax.net.ssl.SSLContext;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.spi.HeaderFilterStrategyAware;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.DefaultHeaderFilterStrategy;
import org.apache.camel.support.jsse.ClientAuthentication;
import org.apache.camel.support.jsse.KeyManagersParameters;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.eclipse.californium.core.CoapClient;
import org.eclipse.californium.core.CoapServer;
import org.eclipse.californium.core.network.CoapEndpoint;
import org.eclipse.californium.core.server.resources.Resource;
import org.eclipse.californium.elements.config.CertificateAuthenticationMode;
import org.eclipse.californium.elements.config.Configuration;
import org.eclipse.californium.elements.tcp.netty.TcpClientConnector;
import org.eclipse.californium.elements.tcp.netty.TlsClientConnector;
import org.eclipse.californium.scandium.DTLSConnector;
import org.eclipse.californium.scandium.config.DtlsConfig;
import org.eclipse.californium.scandium.config.DtlsConfig.DtlsRole;
import org.eclipse.californium.scandium.config.DtlsConnectorConfig;
import org.eclipse.californium.scandium.dtls.CertificateType;
import org.eclipse.californium.scandium.dtls.cipher.CipherSuite;
import org.eclipse.californium.scandium.dtls.pskstore.AdvancedPskStore;
import org.eclipse.californium.scandium.dtls.x509.NewAdvancedCertificateVerifier;
import org.eclipse.californium.scandium.dtls.x509.SingleCertificateProvider;
import org.eclipse.californium.scandium.dtls.x509.StaticNewAdvancedCertificateVerifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.eclipse.californium.scandium.config.DtlsConfig.DTLS_CERTIFICATE_TYPES;
import static org.eclipse.californium.scandium.config.DtlsConfig.DTLS_CIPHER_SUITES;
import static org.eclipse.californium.scandium.config.DtlsConfig.DTLS_CLIENT_AUTHENTICATION_MODE;
import static org.eclipse.californium.scandium.config.DtlsConfig.DTLS_RECOMMENDED_CIPHER_SUITES_ONLY;

/**
 * Send and receive messages to/from CoAP (Constrained Application Protocol) capable devices.
 */
@UriEndpoint(firstVersion = "2.16.0", scheme = "coap,coaps,coap+tcp,coaps+tcp", title = "CoAP", syntax = "coap:uri",
             category = { Category.IOT }, headersClass = CoAPConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.BYTES, javaType = "byte[]",
                                   description = "The request payload as a byte array, empty for a request without a"
                                                 + " payload, such as a GET; with observe, the payload of each"
                                                 + " notification of the observed resource"),
           consumerReply = @BodyType(value = { Carrier.NULL, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                     description = "The response payload: text, bytes, a stream, a file or no body. A Map,"
                                                   + " a POJO or a number is answered with 5.00 Internal Server Error:"
                                                   + " convert or marshal it first"),
           producerIn = @BodyType(value = { Carrier.NULL, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  description = "The payload of a POST or a PUT: text, bytes, a stream or a file. A Map,"
                                                + " a POJO or a number fails the exchange: marshal it first."
                                                + " Without CamelCoapMethod, no body sends a GET and a body a POST"),
           producerOut = @BodyType(value = { Carrier.BYTES, Carrier.VALUE },
                                   byOption = @BodyType.When(option = "notify", value = "true",
                                                             carriers = Carrier.UNCHANGED),
                                   description = "The response payload as a byte array, empty for a response without a"
                                                 + " payload; a Boolean for a PING (CamelCoapMethod=PING). The response"
                                                 + " code is in the CamelCoapResponseCode header"))
public class CoAPEndpoint extends DefaultEndpoint implements EndpointServiceLocation, HeaderFilterStrategyAware {
    final static Logger LOGGER = LoggerFactory.getLogger(CoAPEndpoint.class);
    @UriPath(description = "The CoAP URI, such as coap://localhost:5683/sensors/temperature. A consumer listens on the port"
                           + " of the URI on all network interfaces (when the URI has no port, the default port of the scheme:"
                           + " 5683 for coap and coap+tcp, 5684 for coaps and coaps+tcp) and"
                           + " serves the resource at its path, where a path segment in braces, such as {id}, matches any"
                           + " segment and sets a header of that name. A producer and an observe consumer send their"
                           + " requests to this URI, without its query: the options of the endpoint are not sent to the"
                           + " server.")
    private URI uri;
    @UriParam(label = "consumer", enums = "DELETE,GET,POST,PUT", multiEnum = true,
              description = "Comma-separated list of the request methods that the consumer answers; a request with another"
                            + " method gets 4.05 Method Not Allowed. By default the consumer answers DELETE, GET, POST and"
                            + " PUT.")
    private String coapMethodRestrict;
    @UriParam(label = "security", security = "secret",
              description = "The private key of a raw public key (RPK, RFC 7250) identity for coaps (DTLS): the identity of"
                            + " a consumer, or of a producer for client authentication. publicKey must be set too. Not used"
                            + " when sslContextParameters has key managers, nor with coaps+tcp.")
    private PrivateKey privateKey;
    @UriParam(label = "security",
              description = "The public key that goes with privateKey in a raw public key (RPK, RFC 7250) identity for coaps"
                            + " (DTLS).")
    private PublicKey publicKey;
    @UriParam(label = "security",
              description = "The Scandium certificate verifier (NewAdvancedCertificateVerifier) that decides whether the raw"
                            + " public key or the certificate chain of the peer is trusted, for coaps (DTLS), such as a"
                            + " StaticNewAdvancedCertificateVerifier with the trusted raw public keys. It replaces the"
                            + " verifier built from the trust store of sslContextParameters. A producer needs this,"
                            + " sslContextParameters or advancedPskStore. Not used with coaps+tcp.")
    private NewAdvancedCertificateVerifier advancedCertificateVerifier;
    @UriParam(label = "security",
              description = "The Scandium pre-shared key store (AdvancedPskStore) with the PSK identities and secrets for"
                            + " coaps (DTLS), such as an AdvancedSinglePskStore for a producer or an AdvancedMultiPskStore"
                            + " for a consumer. It enables the PSK cipher suites. Not used with coaps+tcp.")
    private AdvancedPskStore advancedPskStore;
    @UriParam(label = "security",
              description = "Comma-separated list, without spaces, of the DTLS cipher suites for coaps, by their Scandium"
                            + " CipherSuite names, such as TLS_ECDHE_ECDSA_WITH_AES_128_CCM_8; an unknown name fails with an"
                            + " IllegalArgumentException. When not set, the cipher suites of sslContextParameters are used,"
                            + " and else Scandium selects them from the configured keys and PSK store. Not used with"
                            + " coaps+tcp, where the cipher suites come from sslContextParameters.")
    private String cipherSuites;
    private transient String[] configuredCipherSuites;
    @UriParam(label = "security",
              description = "Whether a consumer with coaps (DTLS) or coaps+tcp (TLS) asks the client to authenticate with a"
                            + " certificate or raw public key: NONE (not asked), WANTED (asked, but optional) or NEEDED (the"
                            + " handshake fails without a trusted one, which requires a trust store or certificate"
                            + " verifier). When not set, the clientAuthentication of the server parameters of"
                            + " sslContextParameters is used, and else NONE.")
    private CertificateAuthenticationMode clientAuthentication;
    @UriParam(label = "security",
              description = "The alias of the key entry in the key store of sslContextParameters that holds the private key"
                            + " and certificate chain for coaps (DTLS): the identity of a consumer, or of a producer for"
                            + " client authentication. When not set, the first key entry of the key store is used. Not used"
                            + " with coaps+tcp, raw public keys or pre-shared keys.")
    private String alias;
    @UriParam(label = "security",
              description = "The SSLContextParameters for coaps (DTLS) and coaps+tcp (TLS). With coaps, the key store of its"
                            + " key managers gives the certificate identity (a KeyManager object is not supported), its trust"
                            + " store the trusted certificates, and its cipher suites and the client authentication of its"
                            + " server parameters apply when cipherSuites and clientAuthentication are not set; a consumer"
                            + " needs this, privateKey or advancedPskStore. A coaps+tcp consumer needs it; a coaps+tcp"
                            + " producer without it uses the default trust store of the JVM.")
    private SSLContextParameters sslContextParameters;
    @UriParam(label = "security", defaultValue = "true",
              description = "Whether only the DTLS cipher suites that Scandium recommends can be used with coaps. When true,"
                            + " a configured cipher suite that is not recommended, such as an AES-CBC one, fails the creation"
                            + " of the DTLS connector, and the cipher suites that Scandium selects are only recommended ones."
                            + " Set to false to use the CBC cipher suites. Not used with coaps+tcp.")
    private boolean recommendedCipherSuitesOnly = true;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether the consumer observes a remote resource (RFC 7641) instead of serving one: it sends a GET"
                            + " request with the Observe option to the URI, as a client, and routes each notification of"
                            + " the resource as a message. When the observation fails or times out, the error goes to the"
                            + " exception handler and the consumer observes the resource again.")
    private boolean observe;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether the resource that the consumer serves can be observed (RFC 7641): a CoAP client registers"
                            + " with a GET request with the Observe option, and gets a notification each time a producer"
                            + " with notify=true sends a message to the same URI.")
    private boolean observable;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "If enabled and an Exchange failed processing on the consumer side, the 5.00 (Internal "
                            + "Server Error) response sent to the client won't contain the exception's message.")
    private boolean muteException = true;
    @UriParam(label = "producer", defaultValue = "false",
              description = "Whether the producer notifies the observers (RFC 7641) of a resource that an observable consumer"
                            + " of this Camel context serves, instead of sending a request; the URI must have the port and"
                            + " path of that consumer. Californium then runs the consumer route again for each observer and"
                            + " sends its reply as the notification: the message body is not sent. A path with the"
                            + " {placeholders} of the consumer notifies all its observers, a path with the segments filled"
                            + " in only the observers of that path.")
    private boolean notify;
    @UriParam(label = "producer,advanced",
              description = "A Californium CoapClient that the producer uses instead of creating its own. The producer sends"
                            + " every request to the URI of this client, through its own CoAP endpoint, so the URI and the"
                            + " security options of this endpoint are not used, and the producer does not shut it down. Not"
                            + " used by an observe consumer or a notify producer.")
    private CoapClient client;
    @UriParam(label = "advanced",
              description = "To use a custom HeaderFilterStrategy that decides which URI query parameters of an incoming"
                            + " request the consumer maps to message headers. The default filters out the Camel headers"
                            + " (Camel*, in any case).")
    private HeaderFilterStrategy headerFilterStrategy;

    private CoAPComponent component;

    public CoAPEndpoint(String uri, CoAPComponent component) {
        super(uri, component);
        try {
            this.uri = new URI(uri);
        } catch (URISyntaxException use) {
            this.uri = null;
        }
        this.component = component;
    }

    @Override
    public String getServiceUrl() {
        if (uri != null) {
            return uri.toString();
        }
        return null;
    }

    @Override
    public String getServiceProtocol() {
        if (uri != null) {
            return uri.getScheme();
        }
        return null;
    }

    /**
     * Comma-separated list of the request methods that the consumer answers; a request with another method gets 4.05
     * Method Not Allowed. By default the consumer answers DELETE, GET, POST and PUT.
     */
    public void setCoapMethodRestrict(String coapMethodRestrict) {
        this.coapMethodRestrict = coapMethodRestrict;
    }

    public String getCoapMethodRestrict() {
        return this.coapMethodRestrict;
    }

    @Override
    public Producer createProducer() throws Exception {
        if (isNotify()) {
            return new CoAPNotifier(this);
        } else {
            CoAPProducer answer = new CoAPProducer(this);
            answer.setClient(client);
            return answer;
        }
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        final Consumer consumer;
        if (isObserve()) {
            consumer = new CoAPObserver(this, processor);
        } else {
            consumer = new CoAPConsumer(this, processor);
        }
        configureConsumer(consumer);
        return consumer;
    }

    /**
     * The CoAP URI, such as coap://localhost:5683/sensors/temperature. A consumer listens on the port of the URI on all
     * network interfaces (when the URI has no port, the default port of the scheme: 5683 for coap and coap+tcp, 5684
     * for coaps and coaps+tcp) and serves the resource at its path, where a path segment in braces, such as {id},
     * matches any segment and sets a header of that name. A producer and an observe consumer send their requests to
     * this URI, without its query: the options of the endpoint are not sent to the server.
     */
    public void setUri(URI u) {
        uri = u;
    }

    public URI getUri() {
        return uri;
    }

    public CamelCoapResource getCamelCoapResource(String path) throws IOException, GeneralSecurityException {
        Iterator<String> pathSegments = CoAPHelper.getPathSegmentsFromPath(path).iterator();
        if (!pathSegments.hasNext()) {
            return null;
        }

        Resource current = getCoapServer().getRoot();
        while (pathSegments.hasNext() && current != null) {
            current = current.getChild(pathSegments.next());
        }
        return (CamelCoapResource) current;
    }

    public List<String> getPathSegmentsFromURI() {
        return CoAPHelper.getPathSegmentsFromPath(getUri().getPath());
    }

    public CoapServer getCoapServer() throws IOException, GeneralSecurityException {
        return component.getServer(getUri().getPort(), this);
    }

    public String getAlias() {
        return alias;
    }

    /**
     * The alias of the key entry in the key store of sslContextParameters that holds the private key and certificate
     * chain for coaps (DTLS): the identity of a consumer, or of a producer for client authentication. When not set, the
     * first key entry of the key store is used. Not used with coaps+tcp, raw public keys or pre-shared keys.
     */
    public void setAlias(String alias) {
        this.alias = alias;
    }

    public boolean isObserve() {
        return observe;
    }

    /**
     * Whether the consumer observes a remote resource (RFC 7641) instead of serving one: it sends a GET request with
     * the Observe option to the URI, as a client, and routes each notification of the resource as a message. When the
     * observation fails or times out, the error goes to the exception handler and the consumer observes the resource
     * again.
     */
    public void setObserve(boolean observe) {
        this.observe = observe;
    }

    public boolean isObservable() {
        return observable;
    }

    /**
     * Whether the resource that the consumer serves can be observed (RFC 7641): a CoAP client registers with a GET
     * request with the Observe option, and gets a notification each time a producer with notify=true sends a message to
     * the same URI.
     */
    public void setObservable(boolean observable) {
        this.observable = observable;
    }

    public boolean isMuteException() {
        return muteException;
    }

    /**
     * If enabled and an Exchange failed processing on the consumer side, the 5.00 (Internal Server Error) response sent
     * to the client won't contain the exception's message.
     */
    public void setMuteException(boolean muteException) {
        this.muteException = muteException;
    }

    public boolean isNotify() {
        return notify;
    }

    /**
     * Whether the producer notifies the observers (RFC 7641) of a resource that an observable consumer of this Camel
     * context serves, instead of sending a request; the URI must have the port and path of that consumer. Californium
     * then runs the consumer route again for each observer and sends its reply as the notification: the message body is
     * not sent. A path with the {placeholders} of the consumer notifies all its observers, a path with the segments
     * filled in only the observers of that path.
     */
    public void setNotify(boolean notify) {
        this.notify = notify;
    }

    public CoapClient getClient() {
        return client;
    }

    /**
     * A Californium CoapClient that the producer uses instead of creating its own. The producer sends every request to
     * the URI of this client, through its own CoAP endpoint, so the URI and the security options of this endpoint are
     * not used, and the producer does not shut it down. Not used by an observe consumer or a notify producer.
     */
    public void setClient(CoapClient client) {
        this.client = client;
    }

    @Override
    public HeaderFilterStrategy getHeaderFilterStrategy() {
        if (headerFilterStrategy == null) {
            headerFilterStrategy = new DefaultHeaderFilterStrategy();
        }
        return headerFilterStrategy;
    }

    /**
     * To use a custom HeaderFilterStrategy that decides which URI query parameters of an incoming request the consumer
     * maps to message headers. The default filters out the Camel headers (Camel*, in any case).
     */
    @Override
    public void setHeaderFilterStrategy(HeaderFilterStrategy headerFilterStrategy) {
        this.headerFilterStrategy = headerFilterStrategy;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * The SSLContextParameters for coaps (DTLS) and coaps+tcp (TLS). With coaps, the key store of its key managers
     * gives the certificate identity (a KeyManager object is not supported), its trust store the trusted certificates,
     * and its cipher suites and the client authentication of its server parameters apply when cipherSuites and
     * clientAuthentication are not set; a consumer needs this, privateKey or advancedPskStore. A coaps+tcp consumer
     * needs it; a coaps+tcp producer without it uses the default trust store of the JVM.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public NewAdvancedCertificateVerifier getAdvancedCertificateVerifier() {
        return advancedCertificateVerifier;
    }

    /**
     * The Scandium certificate verifier (NewAdvancedCertificateVerifier) that decides whether the raw public key or the
     * certificate chain of the peer is trusted, for coaps (DTLS), such as a StaticNewAdvancedCertificateVerifier with
     * the trusted raw public keys. It replaces the verifier built from the trust store of sslContextParameters. A
     * producer needs this, sslContextParameters or advancedPskStore. Not used with coaps+tcp.
     */
    public void setAdvancedCertificateVerifier(NewAdvancedCertificateVerifier advancedCertificateVerifier) {
        this.advancedCertificateVerifier = advancedCertificateVerifier;
    }

    public AdvancedPskStore getAdvancedPskStore() {
        return advancedPskStore;
    }

    /**
     * The Scandium pre-shared key store (AdvancedPskStore) with the PSK identities and secrets for coaps (DTLS), such
     * as an AdvancedSinglePskStore for a producer or an AdvancedMultiPskStore for a consumer. It enables the PSK cipher
     * suites. Not used with coaps+tcp.
     */
    public void setAdvancedPskStore(AdvancedPskStore advancedPskStore) {
        this.advancedPskStore = advancedPskStore;
    }

    public PrivateKey getPrivateKey() {
        return privateKey;
    }

    /**
     * The private key of a raw public key (RPK, RFC 7250) identity for coaps (DTLS): the identity of a consumer, or of
     * a producer for client authentication. publicKey must be set too. Not used when sslContextParameters has key
     * managers, nor with coaps+tcp.
     */
    public void setPrivateKey(PrivateKey privateKey) {
        this.privateKey = privateKey;
    }

    public PublicKey getPublicKey() {
        return publicKey;
    }

    /**
     * The public key that goes with privateKey in a raw public key (RPK, RFC 7250) identity for coaps (DTLS).
     */
    public void setPublicKey(PublicKey publicKey) {
        this.publicKey = publicKey;
    }

    public String getCipherSuites() {
        return cipherSuites;
    }

    /**
     * Comma-separated list, without spaces, of the DTLS cipher suites for coaps, by their Scandium CipherSuite names,
     * such as TLS_ECDHE_ECDSA_WITH_AES_128_CCM_8; an unknown name fails with an IllegalArgumentException. When not set,
     * the cipher suites of sslContextParameters are used, and else Scandium selects them from the configured keys and
     * PSK store. Not used with coaps+tcp, where the cipher suites come from sslContextParameters.
     */
    public void setCipherSuites(String cipherSuites) {
        this.cipherSuites = cipherSuites;
        if (cipherSuites != null) {
            configuredCipherSuites = cipherSuites.split(",");
        }
    }

    private String[] getConfiguredCipherSuites() {
        if (configuredCipherSuites != null) {
            return configuredCipherSuites;
        } else if (sslContextParameters != null && sslContextParameters.getCipherSuites() != null) {
            return sslContextParameters.getCipherSuites().getCipherSuite().toArray(new String[0]);
        }
        return null;
    }

    public CertificateAuthenticationMode getClientAuthentication() {
        return clientAuthentication;
    }

    /**
     * Whether a consumer with coaps (DTLS) or coaps+tcp (TLS) asks the client to authenticate with a certificate or raw
     * public key: NONE (not asked), WANTED (asked, but optional) or NEEDED (the handshake fails without a trusted one,
     * which requires a trust store or certificate verifier). When not set, the clientAuthentication of the server
     * parameters of sslContextParameters is used, and else NONE.
     */
    public void setClientAuthentication(CertificateAuthenticationMode clientAuthentication) {
        this.clientAuthentication = clientAuthentication;
    }

    public boolean isRecommendedCipherSuitesOnly() {
        return recommendedCipherSuitesOnly;
    }

    /**
     * Whether only the DTLS cipher suites that Scandium recommends can be used with coaps. When true, a configured
     * cipher suite that is not recommended, such as an AES-CBC one, fails the creation of the DTLS connector, and the
     * cipher suites that Scandium selects are only recommended ones. Set to false to use the CBC cipher suites. Not
     * used with coaps+tcp.
     */
    public void setRecommendedCipherSuitesOnly(boolean recommendedCipherSuitesOnly) {
        this.recommendedCipherSuitesOnly = recommendedCipherSuitesOnly;
    }

    public boolean isClientAuthenticationRequired() {
        return getClientAuthenticationMode() == CertificateAuthenticationMode.NEEDED;
    }

    public boolean isClientAuthenticationWanted() {
        return getClientAuthenticationMode() == CertificateAuthenticationMode.WANTED;
    }

    /**
     * The client authentication of a server: the clientAuthentication option, or else the clientAuthentication of the
     * server parameters of sslContextParameters, whose values (NONE, WANT, REQUIRE) are those of
     * {@link ClientAuthentication} and are mapped to the Californium ones (NONE, WANTED, NEEDED).
     */
    private CertificateAuthenticationMode getClientAuthenticationMode() {
        if (clientAuthentication != null) {
            return clientAuthentication;
        }
        if (sslContextParameters == null || sslContextParameters.getServerParameters() == null
                || sslContextParameters.getServerParameters().getClientAuthentication() == null) {
            return null;
        }
        String value = sslContextParameters.getServerParameters().getClientAuthentication();
        if (getCamelContext() != null) {
            value = getCamelContext().resolvePropertyPlaceholders(value);
        }
        return switch (ClientAuthentication.valueOf(value)) {
            case NONE -> CertificateAuthenticationMode.NONE;
            case WANT -> CertificateAuthenticationMode.WANTED;
            case REQUIRE -> CertificateAuthenticationMode.NEEDED;
        };
    }

    /**
     * Get all the certificates contained in the sslContextParameters truststore
     */
    private X509Certificate[] getTrustedCerts() throws GeneralSecurityException, IOException {
        if (sslContextParameters != null && sslContextParameters.getTrustManagers() != null) {
            KeyStore trustStore = sslContextParameters.getTrustManagers().getKeyStore().createKeyStore();
            Enumeration<String> aliases = trustStore.aliases();
            List<Certificate> trustCerts = new ArrayList<>();
            while (aliases.hasMoreElements()) {
                String alias = aliases.nextElement();
                X509Certificate cert = (X509Certificate) trustStore.getCertificate(alias);
                if (cert != null) {
                    trustCerts.add(cert);
                }
            }

            return trustCerts.toArray(new X509Certificate[0]);
        }

        return new X509Certificate[0];
    }

    public static boolean enableDTLS(URI uri) {
        return "coaps".equals(uri.getScheme());
    }

    public static boolean enableTCP(URI uri) {
        return uri.getScheme().endsWith("+tcp");
    }

    public DTLSConnector createDTLSConnector(InetSocketAddress address, boolean client, Configuration config)
            throws IOException {
        DtlsConnectorConfig.Builder builder = new DtlsConnectorConfig.Builder(config);
        if (client) {
            setupCreateDTLSConnectorClient(builder);
        } else {
            setupCreateDTLSConnectorServer(address, builder);
        }

        try {
            // Configure the identity if the sslContextParameters or privateKey
            // parameter is specified
            if (sslContextParameters != null && sslContextParameters.getKeyManagers() != null) {
                configureIdentity(builder);

            } else if (privateKey != null) {
                builder.setCertificateIdentityProvider(new SingleCertificateProvider(privateKey, publicKey));
            }

            if (advancedPskStore != null) {
                builder.setAdvancedPskStore(advancedPskStore);
            }

            // Add all certificates from the truststore
            X509Certificate[] certs = getTrustedCerts();
            if (certs.length > 0) {
                NewAdvancedCertificateVerifier trust = StaticNewAdvancedCertificateVerifier
                        .builder()
                        .setTrustedCertificates(certs)
                        .build();
                builder.setAdvancedCertificateVerifier(trust);
            }
            if (advancedCertificateVerifier != null) {
                builder.set(DTLS_CERTIFICATE_TYPES, Arrays.asList(CertificateType.RAW_PUBLIC_KEY));
                builder.setAdvancedCertificateVerifier(advancedCertificateVerifier);
            }
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Error in configuring TLS", e);
        }

        if (getConfiguredCipherSuites() != null) {
            LOGGER.debug("There are configured cipher suites: {}", Arrays.toString(getConfiguredCipherSuites()));
            builder.set(DTLS_CIPHER_SUITES, CipherSuite.getTypesByNames(getConfiguredCipherSuites()));
        }

        return new DTLSConnector(builder.build());
    }

    private void configureIdentity(DtlsConnectorConfig.Builder builder) throws GeneralSecurityException, IOException {
        KeyManagersParameters keyManagers = sslContextParameters.getKeyManagers();
        if (keyManagers.getKeyManager() != null) {
            // DTLS reads the private key and certificate chain from the key store, so an existing key manager
            // cannot be used (coap+tcp uses the SSLContext of the sslContextParameters, which supports it)
            throw new IllegalArgumentException(
                    "A KeyManager set on the key managers of sslContextParameters is not supported with DTLS (coaps):"
                                               + " configure a keyStore instead");
        }
        KeyStore keyStore = keyManagers.getKeyStore().createKeyStore();

        // Use the configured alias or fall back to the first alias in
        // the keystore that contains a key
        String alias = getAlias();
        if (alias == null) {
            Enumeration<String> aliases = keyStore.aliases();
            while (aliases.hasMoreElements()) {
                String ksAlias = aliases.nextElement();
                if (keyStore.isKeyEntry(ksAlias)) {
                    alias = ksAlias;
                    break;
                }
            }
        }
        if (alias == null) {
            throw new IllegalStateException("The sslContextParameters keystore must contain a key entry");
        }

        PrivateKey privateKey = (PrivateKey) keyStore.getKey(alias, keyManagers.getKeyPassword().toCharArray());
        builder.setCertificateIdentityProvider(
                new SingleCertificateProvider(privateKey, keyStore.getCertificateChain(alias)));
    }

    private void setupCreateDTLSConnectorServer(InetSocketAddress address, DtlsConnectorConfig.Builder builder) {
        if (privateKey == null && sslContextParameters == null && advancedPskStore == null) {
            throw new IllegalStateException(
                    "Either a privateKey, sslContextParameters or advancedPskStore object "
                                            + "must be configured for a TLS service");
        }
        if (privateKey != null && publicKey == null) {
            throw new IllegalStateException("A public key must be configured to use a Raw Public Key with TLS");
        }
        if ((isClientAuthenticationRequired() || isClientAuthenticationWanted())
                && (sslContextParameters == null || sslContextParameters.getTrustManagers() == null)
                && publicKey == null) {
            throw new IllegalStateException("A truststore must be configured to support TLS client authentication");
        }

        builder.setAddress(address);
        if (isClientAuthenticationRequired()) {
            builder.set(DTLS_CLIENT_AUTHENTICATION_MODE, CertificateAuthenticationMode.NEEDED);
        } else if (isClientAuthenticationWanted()) {
            builder.set(DTLS_CLIENT_AUTHENTICATION_MODE, CertificateAuthenticationMode.WANTED);
        } else {
            // Is it right to set to NONE here?
            builder.set(DTLS_CLIENT_AUTHENTICATION_MODE, CertificateAuthenticationMode.NONE);
        }
        builder.set(DTLS_RECOMMENDED_CIPHER_SUITES_ONLY, isRecommendedCipherSuitesOnly());
    }

    private void setupCreateDTLSConnectorClient(DtlsConnectorConfig.Builder builder) {
        if (advancedCertificateVerifier == null && sslContextParameters == null && advancedPskStore == null) {
            throw new IllegalStateException(
                    "Either an advancedCertificateVerifier, sslContextParameters or advancedPskStore object "
                                            + "must be configured for a TLS client");
        }
        builder.set(DTLS_RECOMMENDED_CIPHER_SUITES_ONLY, isRecommendedCipherSuitesOnly());
        builder.set(DtlsConfig.DTLS_ROLE, DtlsRole.CLIENT_ONLY);
    }

    public CoapClient createCoapClient(URI uri) throws IOException, GeneralSecurityException {
        // the query of the endpoint URI holds the Camel options of the endpoint (an unknown option fails the creation of
        // the endpoint), which must not be sent to the server as Uri-Query options
        CoapClient client = new CoapClient(withoutQuery(uri));

        CoapEndpoint.Builder builder = new CoapEndpoint.Builder();
        Configuration config = component.loadConfiguration();
        builder.setConfiguration(config);

        // Configure TLS and / or TCP
        if (CoAPEndpoint.enableDTLS(uri)) {
            DTLSConnector connector = createDTLSConnector(null, true, config);
            builder.setConnector(connector);
        } else if (CoAPEndpoint.enableTCP(uri)) {
            TcpClientConnector tcpConnector;
            // TLS + TCP
            if (uri.getScheme().startsWith("coaps")) {
                SSLContextParameters params = getSslContextParameters();
                if (params == null) {
                    params = new SSLContextParameters();
                }
                SSLContext sslContext = params.createSSLContext(getCamelContext());
                tcpConnector = new TlsClientConnector(sslContext, config);
            } else {
                tcpConnector = new TcpClientConnector(config);
            }
            builder.setConnector(tcpConnector);
        }
        client.setEndpoint(builder.build());
        return client;
    }

    /**
     * The URI without its query and fragment (a #bean reference in the query of an endpoint URI is parsed as a
     * fragment).
     */
    static String withoutQuery(URI uri) {
        String answer = uri.toString();
        int idx = answer.indexOf('?');
        int fragment = answer.indexOf('#');
        if (fragment != -1 && (idx == -1 || fragment < idx)) {
            idx = fragment;
        }
        return idx == -1 ? answer : answer.substring(0, idx);
    }
}
