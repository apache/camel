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
package org.apache.camel.component.milo.client;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

import jakarta.xml.bind.annotation.XmlTransient;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.milo.KeyStoreLoader;
import org.apache.camel.component.milo.KeyStoreLoader.Result;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.eclipse.milo.opcua.sdk.client.OpcUaClientConfigBuilder;
import org.eclipse.milo.opcua.stack.core.security.CertificateValidator;
import org.eclipse.milo.opcua.stack.core.security.SecurityPolicy;
import org.eclipse.milo.opcua.stack.core.types.builtin.LocalizedText;
import org.eclipse.milo.opcua.stack.core.types.builtin.unsigned.UInteger;
import org.eclipse.milo.opcua.stack.core.types.builtin.unsigned.Unsigned;
import org.eclipse.milo.shaded.com.google.common.base.Supplier;

@UriParams
public class MiloClientConfiguration implements Cloneable {

    private static final String DEFAULT_APPLICATION_URI = "http://camel.apache.org/EclipseMilo/Client";

    private static final String DEFAULT_APPLICATION_NAME = "Apache Camel adapter for Eclipse Milo";

    private static final String DEFAULT_PRODUCT_URI = "http://camel.apache.org/EclipseMilo";

    private static final Double DEFAULT_REQUESTED_PUBLISHING_INTERVAL = 1_000.0;

    @XmlTransient // to not be included in component docs
    private String endpointUri;

    @UriParam(description = "The URI of the discovery endpoint that the client gets the endpoint descriptions of the server"
                            + " from, instead of the endpoint URI. It takes precedence over discoveryEndpointSuffix.")
    private String discoveryEndpointUri;

    @UriParam(description = "A suffix that the client appends to the endpoint URI to get the URI of the discovery endpoint,"
                            + " for example /discovery. Not used when discoveryEndpointUri is set.")
    private String discoveryEndpointSuffix;

    @UriParam(description = "An ID that is part of the key of the shared connections: endpoints with the same endpoint URI,"
                            + " requestedPublishingInterval and clientId use the same connection to the server. Set a different"
                            + " value to give an endpoint a connection of its own.")
    private String clientId;

    @UriParam(label = "client", defaultValue = DEFAULT_APPLICATION_NAME,
              description = "The application name of the client, which it sends to the server in its application"
                            + " description.")
    private String applicationName = DEFAULT_APPLICATION_NAME;

    @UriParam(label = "client", defaultValue = DEFAULT_APPLICATION_URI,
              description = "The application URI of the client, which it sends to the server in its application description."
                            + " With a client certificate, it should match the application URI in that certificate.")
    private String applicationUri = DEFAULT_APPLICATION_URI;

    @UriParam(label = "client", defaultValue = DEFAULT_PRODUCT_URI,
              description = "The product URI of the client, which it sends to the server in its application description.")
    private String productUri = DEFAULT_PRODUCT_URI;

    @UriParam(label = "client",
              description = "The timeout in milliseconds of a request to the server. If not set, the default of Eclipse Milo"
                            + " is used.")
    private Long requestTimeout;

    @UriParam(label = "client", defaultValue = "10000",
              description = "The delay in milliseconds before the client tries again to connect to the server after "
                            + "an attempt failed, and between two attempts to create the monitored items that the "
                            + "server refused. Neither attempt is made while the OPC UA client recovers a lost "
                            + "session on its own.")
    private long reconnectTimeout = 10_000;

    @UriParam(label = "client",
              description = "The requested lifetime in milliseconds of the security token of the secure channel, after which"
                            + " the client renews it. If not set, the default of Eclipse Milo is used.")
    private Long channelLifetime;

    @UriParam(label = "client",
              description = "The name of the session that the client creates on the server. If not set, Eclipse Milo"
                            + " generates one.")
    private String sessionName;

    @UriParam(label = "client",
              description = "The requested timeout in milliseconds of the session, after which the server closes a session"
                            + " without activity. If not set, the default of Eclipse Milo is used.")
    private Long sessionTimeout;

    @UriParam(label = "client",
              description = "The maximum number of publish requests that the client keeps pending at the server for its"
                            + " subscription. If not set, the default of Eclipse Milo is used.")
    private Long maxPendingPublishRequests;

    @UriParam(label = "client",
              description = "The maximum size in bytes of a response message that the client accepts from the server. If not"
                            + " set, the default of Eclipse Milo is used.")
    private Long maxResponseMessageSize;

    @UriParam(label = "client",
              description = "The URL of the key store with the certificate and the private key of the client, for example"
                            + " file:/etc/opcua/client.p12. A security policy other than None needs it.")
    private String keyStoreUrl;

    @UriParam(label = "client", defaultValue = KeyStoreLoader.DEFAULT_KEY_STORE_TYPE,
              description = "The type of the key store of keyStoreUrl, as a java.security.KeyStore type.")
    private String keyStoreType = KeyStoreLoader.DEFAULT_KEY_STORE_TYPE;

    @UriParam(label = "client",
              description = "The alias of the private key and its certificate in the key store. It can be omitted when the"
                            + " key store holds a single entry.")
    private String keyAlias;

    @UriParam(label = "client", security = "secret",
              description = "The password of the key store of keyStoreUrl.")
    private String keyStorePassword;

    @UriParam(label = "client", security = "secret",
              description = "The password of the private key of keyAlias in the key store.")
    private String keyPassword;

    @UriParam(label = "client", javaType = "java.lang.String",
              description = "A comma-separated list of the security policies that the client may use, as URIs or as names of"
                            + " org.eclipse.milo.opcua.stack.core.security.SecurityPolicy, for example Basic256Sha256. Of the"
                            + " endpoints of the server with an allowed policy, the client uses the one with the highest"
                            + " security level. If not set, every policy is allowed, None included.")
    private Set<String> allowedSecurityPolicies = new HashSet<>();

    @UriParam(label = "client",
              description = "Whether to replace the host of the endpoint URL that the server reports with the host of the"
                            + " endpoint URI. Use it when the server reports a host name that the client cannot reach.")
    private boolean overrideHost;

    @UriParam(label = "client",
              description = "Whether to replace the port of the endpoint URL that the server reports with the port of the"
                            + " endpoint URI. Use it when the server reports a port that the client cannot reach.")
    private boolean overridePort;

    @UriParam(label = "client", defaultValue = "1_000.0",
              description = "The publishing interval in milliseconds that the client requests for the subscription of its"
                            + " connection, which carries the values of the monitored nodes. Endpoints with different values"
                            + " use different connections.")
    private Double requestedPublishingInterval = DEFAULT_REQUESTED_PUBLISHING_INTERVAL;

    @UriParam(label = "security",
              description = "The username for authentication. Use this instead of embedding credentials in the "
                            + "endpoint URI when the username contains special characters (such as ?, /, @, &).")
    private String username;

    @UriParam(label = "security", security = "secret",
              description = "The password for authentication. Use this instead of embedding credentials in the "
                            + "endpoint URI when the password contains special characters (such as ?, /, @, &).")
    private String password;

    @UriParam(label = "security",
              description = "The directory holding the trust list used to validate the certificate of the OPC UA "
                            + "server, in the layout used by Eclipse Milo: trusted certificates in trusted/certs, "
                            + "CRLs of trusted certificates in trusted/crl, certificates of issuing CAs in "
                            + "issuer/certs and their CRLs in issuer/crl. The directories are created if they do not "
                            + "exist. Besides the chain of trust, the validity period, the revocation by a CRL of the "
                            + "trust list and the application URI of the server certificate are checked. A "
                            + "certificate issued by a CA is refused when its revocation status cannot be established. "
                            + "When the trust list holds no CRL of that CA (an empty CRL is enough), the JDK first "
                            + "tries to download one from the CRL distribution point of the certificate, which cannot "
                            + "be turned off: the certificate is accepted when that CRL does not revoke it, and an "
                            + "unreachable distribution point holds up the connection for up to 30 seconds per "
                            + "distribution point by default. "
                            + "A server certificate that does not chain up to a trusted "
                            + "certificate is written to rejected/certs, from where it can be moved to trusted/certs "
                            + "once it has been checked.")
    private String trustListDirectory;

    @UriParam(label = "security",
              description = "A custom validator for the certificate of the OPC UA server. When set, it is used "
                            + "instead of the trust list configured with trustListDirectory. Endpoints share a "
                            + "connection only when they use the same validator instance.")
    private CertificateValidator certificateValidator;

    @UriParam(label = "security", security = "insecure:ssl",
              description = "Whether to accept any certificate presented by the OPC UA server. This is insecure: "
                            + "the connection is encrypted, but the client does not authenticate the server it talks "
                            + "to. It only applies when neither certificateValidator nor trustListDirectory is "
                            + "configured.")
    private boolean trustAllCertificates;

    public MiloClientConfiguration() {
    }

    public MiloClientConfiguration(final MiloClientConfiguration other) {
        this.endpointUri = other.endpointUri;
        this.discoveryEndpointUri = other.discoveryEndpointUri;
        this.discoveryEndpointSuffix = other.discoveryEndpointSuffix;
        this.clientId = other.clientId;
        this.applicationName = other.applicationName;
        this.applicationUri = other.applicationUri;
        this.productUri = other.productUri;
        this.requestTimeout = other.requestTimeout;
        this.sessionTimeout = other.sessionTimeout;
        this.reconnectTimeout = other.reconnectTimeout;
        this.channelLifetime = other.channelLifetime;
        this.sessionName = other.sessionName;
        this.maxPendingPublishRequests = other.maxPendingPublishRequests;
        this.maxResponseMessageSize = other.maxResponseMessageSize;
        this.keyStoreUrl = other.keyStoreUrl;
        this.keyStoreType = other.keyStoreType;
        this.keyAlias = other.keyAlias;
        this.keyStorePassword = other.keyStorePassword;
        this.keyPassword = other.keyPassword;
        this.allowedSecurityPolicies = new HashSet<>(other.allowedSecurityPolicies);
        this.overrideHost = other.overrideHost;
        this.overridePort = other.overridePort;
        this.requestedPublishingInterval = other.requestedPublishingInterval;
        this.username = other.username;
        this.password = other.password;
        this.trustListDirectory = other.trustListDirectory;
        this.certificateValidator = other.certificateValidator;
        this.trustAllCertificates = other.trustAllCertificates;
    }

    /**
     * The OPC UA server endpoint
     */
    public void setEndpointUri(final String endpointUri) {
        this.endpointUri = endpointUri;
    }

    public String getEndpointUri() {
        return this.endpointUri;
    }

    /**
     * The URI of the discovery endpoint that the client gets the endpoint descriptions of the server from, instead of
     * the endpoint URI. It takes precedence over discoveryEndpointSuffix.
     */
    public void setDiscoveryEndpointUri(final String endpointDiscoveryUri) {
        this.discoveryEndpointUri = endpointDiscoveryUri;
    }

    public String getDiscoveryEndpointUri() {
        return this.discoveryEndpointUri;
    }

    /**
     * A suffix that the client appends to the endpoint URI to get the URI of the discovery endpoint, for example
     * /discovery. Not used when discoveryEndpointUri is set.
     */
    public void setDiscoveryEndpointSuffix(final String endpointDiscoverySuffix) {
        this.discoveryEndpointSuffix = endpointDiscoverySuffix;
    }

    public String getDiscoveryEndpointSuffix() {
        return this.discoveryEndpointSuffix;
    }

    /**
     * An ID that is part of the key of the shared connections: endpoints with the same endpoint URI,
     * requestedPublishingInterval and clientId use the same connection to the server. Set a different value to give an
     * endpoint a connection of its own.
     */
    public void setClientId(final String clientId) {
        this.clientId = clientId;
    }

    public String getClientId() {
        return this.clientId;
    }

    /**
     * The application name of the client, which it sends to the server in its application description.
     */
    public void setApplicationName(final String applicationName) {
        this.applicationName = applicationName;
    }

    public String getApplicationName() {
        return this.applicationName;
    }

    /**
     * The application URI of the client, which it sends to the server in its application description. With a client
     * certificate, it should match the application URI in that certificate.
     */
    public void setApplicationUri(final String applicationUri) {
        this.applicationUri = applicationUri;
    }

    public String getApplicationUri() {
        return this.applicationUri;
    }

    /**
     * The product URI of the client, which it sends to the server in its application description.
     */
    public void setProductUri(final String productUri) {
        this.productUri = productUri;
    }

    public String getProductUri() {
        return this.productUri;
    }

    /**
     * The timeout in milliseconds of a request to the server. If not set, the default of Eclipse Milo is used.
     */
    public void setRequestTimeout(final Long requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

    public Long getRequestTimeout() {
        return this.requestTimeout;
    }

    /**
     * The delay in milliseconds before the client tries again to connect to the server after an attempt failed, and
     * between two attempts to create the monitored items that the server refused. Neither attempt is made while the OPC
     * UA client recovers a lost session on its own.
     */
    public void setReconnectTimeout(final long reconnectTimeout) {
        if (reconnectTimeout <= 0) {
            throw new IllegalArgumentException("reconnectTimeout must be > 0, got: " + reconnectTimeout);
        }
        this.reconnectTimeout = reconnectTimeout;
    }

    public long getReconnectTimeout() {
        return this.reconnectTimeout;
    }

    /**
     * The requested lifetime in milliseconds of the security token of the secure channel, after which the client renews
     * it. If not set, the default of Eclipse Milo is used.
     */
    public void setChannelLifetime(final Long channelLifetime) {
        this.channelLifetime = channelLifetime;
    }

    public Long getChannelLifetime() {
        return this.channelLifetime;
    }

    /**
     * The name of the session that the client creates on the server. If not set, Eclipse Milo generates one.
     */
    public void setSessionName(final String sessionName) {
        this.sessionName = sessionName;
    }

    public String getSessionName() {
        return this.sessionName;
    }

    /**
     * The requested timeout in milliseconds of the session, after which the server closes a session without activity.
     * If not set, the default of Eclipse Milo is used.
     */
    public void setSessionTimeout(final Long sessionTimeout) {
        this.sessionTimeout = sessionTimeout;
    }

    public Long getSessionTimeout() {
        return this.sessionTimeout;
    }

    /**
     * The maximum number of publish requests that the client keeps pending at the server for its subscription. If not
     * set, the default of Eclipse Milo is used.
     */
    public void setMaxPendingPublishRequests(final Long maxPendingPublishRequests) {
        this.maxPendingPublishRequests = maxPendingPublishRequests;
    }

    public Long getMaxPendingPublishRequests() {
        return this.maxPendingPublishRequests;
    }

    /**
     * The maximum size in bytes of a response message that the client accepts from the server. If not set, the default
     * of Eclipse Milo is used.
     */
    public void setMaxResponseMessageSize(final Long maxResponseMessageSize) {
        this.maxResponseMessageSize = maxResponseMessageSize;
    }

    public Long getMaxResponseMessageSize() {
        return this.maxResponseMessageSize;
    }

    /**
     * The URL of the key store with the certificate and the private key of the client, for example
     * file:/etc/opcua/client.p12. A security policy other than None needs it.
     */
    public void setKeyStoreUrl(String keyStoreUrl) {
        this.keyStoreUrl = keyStoreUrl;
    }

    public String getKeyStoreUrl() {
        return this.keyStoreUrl;
    }

    /**
     * The type of the key store of keyStoreUrl, as a java.security.KeyStore type.
     */
    public void setKeyStoreType(final String keyStoreType) {
        this.keyStoreType = keyStoreType;
    }

    public String getKeyStoreType() {
        return this.keyStoreType;
    }

    /**
     * The alias of the private key and its certificate in the key store. It can be omitted when the key store holds a
     * single entry.
     */
    public void setKeyAlias(final String keyAlias) {
        this.keyAlias = keyAlias;
    }

    public String getKeyAlias() {
        return this.keyAlias;
    }

    /**
     * The password of the key store of keyStoreUrl.
     */
    public void setKeyStorePassword(final String keyStorePassword) {
        this.keyStorePassword = keyStorePassword;
    }

    public String getKeyStorePassword() {
        return this.keyStorePassword;
    }

    /**
     * The password of the private key of keyAlias in the key store.
     */
    public void setKeyPassword(final String keyPassword) {
        this.keyPassword = keyPassword;
    }

    public String getKeyPassword() {
        return this.keyPassword;
    }

    /**
     * A comma-separated list of the security policies that the client may use, as URIs or as names of
     * org.eclipse.milo.opcua.stack.core.security.SecurityPolicy, for example Basic256Sha256. Of the endpoints of the
     * server with an allowed policy, the client uses the one with the highest security level. If not set, every policy
     * is allowed, None included.
     */
    public void setAllowedSecurityPolicies(final Set<String> allowedSecurityPolicies) {
        this.allowedSecurityPolicies = allowedSecurityPolicies;
    }

    /**
     * A comma-separated list of the security policies that the client may use, as URIs or as names of
     * org.eclipse.milo.opcua.stack.core.security.SecurityPolicy, for example Basic256Sha256. Of the endpoints of the
     * server with an allowed policy, the client uses the one with the highest security level. If not set, every policy
     * is allowed, None included.
     */
    public void setAllowedSecurityPolicies(final String allowedSecurityPolicies) {

        // check if we are reset or set

        if (allowedSecurityPolicies == null) {
            // resetting to null
            this.allowedSecurityPolicies = null;
            return;
        }

        // split and convert

        this.allowedSecurityPolicies = new HashSet<>();
        final String[] policies = allowedSecurityPolicies.split(",");
        for (final String policy : policies) {

            String adding = null;
            try {
                adding = SecurityPolicy.fromUri(policy).getUri();
            } catch (Exception e) {
            }
            if (adding == null) {
                try {
                    adding = SecurityPolicy.valueOf(policy).getUri();
                } catch (Exception e) {
                }
            }

            if (adding == null) {
                throw new RuntimeCamelException("Unknown security policy: " + policy);
            }

            this.allowedSecurityPolicies.add(adding);
        }

    }

    public Set<String> getAllowedSecurityPolicies() {
        return this.allowedSecurityPolicies;
    }

    /**
     * Whether to replace the host of the endpoint URL that the server reports with the host of the endpoint URI. Use it
     * when the server reports a host name that the client cannot reach.
     */
    public void setOverrideHost(boolean overrideHost) {
        this.overrideHost = overrideHost;
    }

    public boolean isOverrideHost() {
        return overrideHost;
    }

    /**
     * Whether to replace the port of the endpoint URL that the server reports with the port of the endpoint URI. Use it
     * when the server reports a port that the client cannot reach.
     */
    public void setOverridePort(boolean overridePort) {
        this.overridePort = overridePort;
    }

    public boolean isOverridePort() {
        return overridePort;
    }

    /**
     * The publishing interval in milliseconds that the client requests for the subscription of its connection, which
     * carries the values of the monitored nodes. Endpoints with different values use different connections.
     */
    public void setRequestedPublishingInterval(Double requestedPublishingInterval) {
        this.requestedPublishingInterval = requestedPublishingInterval;
    }

    /**
     * The username for authentication. Use this instead of embedding credentials in the endpoint URI when the username
     * contains special characters (such as ?, /, &#64;, &amp;).
     */
    public void setUsername(final String username) {
        this.username = username;
    }

    public String getUsername() {
        return this.username;
    }

    /**
     * The password for authentication. Use this instead of embedding credentials in the endpoint URI when the password
     * contains special characters (such as ?, /, &#64;, &amp;).
     */
    public void setPassword(final String password) {
        this.password = password;
    }

    public String getPassword() {
        return this.password;
    }

    /**
     * The directory holding the trust list used to validate the certificate of the OPC UA server, in the layout used by
     * Eclipse Milo: trusted certificates in trusted/certs, CRLs of trusted certificates in trusted/crl, certificates of
     * issuing CAs in issuer/certs and their CRLs in issuer/crl. The directories are created if they do not exist.
     * Besides the chain of trust, the validity period, the revocation by a CRL of the trust list and the application
     * URI of the server certificate are checked. A certificate issued by a CA is refused when its revocation status
     * cannot be established. When the trust list holds no CRL of that CA (an empty CRL is enough), the JDK first tries
     * to download one from the CRL distribution point of the certificate, which cannot be turned off: the certificate
     * is accepted when that CRL does not revoke it, and an unreachable distribution point holds up the connection for
     * up to 30 seconds per distribution point by default. A server certificate that does not chain up to a trusted
     * certificate is written to rejected/certs, from where it can be moved to trusted/certs once it has been checked.
     */
    public void setTrustListDirectory(final String trustListDirectory) {
        this.trustListDirectory = trustListDirectory;
    }

    public String getTrustListDirectory() {
        return this.trustListDirectory;
    }

    /**
     * A custom validator for the certificate of the OPC UA server. When set, it is used instead of the trust list
     * configured with trustListDirectory. Endpoints share a connection only when they use the same validator instance.
     */
    public void setCertificateValidator(final CertificateValidator certificateValidator) {
        this.certificateValidator = certificateValidator;
    }

    public CertificateValidator getCertificateValidator() {
        return this.certificateValidator;
    }

    /**
     * Whether to accept any certificate presented by the OPC UA server. This is insecure: the connection is encrypted,
     * but the client does not authenticate the server it talks to. It only applies when neither certificateValidator
     * nor trustListDirectory is configured.
     */
    public void setTrustAllCertificates(final boolean trustAllCertificates) {
        this.trustAllCertificates = trustAllCertificates;
    }

    public boolean isTrustAllCertificates() {
        return this.trustAllCertificates;
    }

    public Double getRequestedPublishingInterval() {
        return requestedPublishingInterval;
    }

    @Override
    public MiloClientConfiguration clone() {
        try {
            MiloClientConfiguration copy = (MiloClientConfiguration) super.clone();
            copy.allowedSecurityPolicies
                    = this.allowedSecurityPolicies != null ? new HashSet<>(this.allowedSecurityPolicies) : null;
            return copy;
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

    public String toCacheId() {
        final String cacheId;
        if (this.clientId != null && !this.clientId.isEmpty()) {
            cacheId = this.endpointUri + "|" + this.clientId + "|" + this.requestedPublishingInterval;
        } else {
            cacheId = this.endpointUri + "|" + this.requestedPublishingInterval;
        }
        // endpoints that validate the server certificate differently must not share a connection
        return cacheId + serverCertificateTrustCacheId();
    }

    private String serverCertificateTrustCacheId() {
        if (this.certificateValidator != null) {
            return "|certificateValidator=" + this.certificateValidator.getClass().getName() + "@"
                   + Integer.toHexString(System.identityHashCode(this.certificateValidator));
        }
        if (this.trustListDirectory != null && !this.trustListDirectory.isEmpty()) {
            return "|trustListDirectory=" + this.trustListDirectory;
        }
        if (this.trustAllCertificates) {
            return "|trustAllCertificates";
        }
        return "";
    }

    public OpcUaClientConfigBuilder newBuilder() {
        return mapToClientConfiguration(this);
    }

    private static OpcUaClientConfigBuilder mapToClientConfiguration(final MiloClientConfiguration configuration) {
        final OpcUaClientConfigBuilder builder = new OpcUaClientConfigBuilder();

        whenHasText(configuration::getApplicationName, value -> builder.setApplicationName(LocalizedText.english(value)));
        whenHasText(configuration::getApplicationUri, builder::setApplicationUri);
        whenHasText(configuration::getProductUri, builder::setProductUri);

        if (configuration.getRequestTimeout() != null) {
            builder.setRequestTimeout(Unsigned.uint(configuration.getRequestTimeout()));
        }
        // FIXME - validate moving of ChannelLifetime to SubscriptionManager
        //        if (configuration.getChannelLifetime() != null) {
        //            builder.setChannelLifetime(Unsigned.uint(configuration.getChannelLifetime()));
        //        }

        whenHasText(configuration::getSessionName, value -> builder.setSessionName(() -> value));
        if (configuration.getSessionTimeout() != null) {
            builder.setSessionTimeout(UInteger.valueOf(configuration.getSessionTimeout()));
        }

        if (configuration.getMaxPendingPublishRequests() != null) {
            builder.setMaxPendingPublishRequests(UInteger.valueOf(configuration.getMaxPendingPublishRequests()));
        }

        if (configuration.getMaxResponseMessageSize() != null) {
            builder.setMaxResponseMessageSize(UInteger.valueOf(configuration.getMaxResponseMessageSize()));
        }

        if (configuration.getKeyStoreUrl() != null) {
            setKey(configuration, builder);
        }

        return builder;
    }

    private static void setKey(final MiloClientConfiguration configuration, final OpcUaClientConfigBuilder builder) {
        final KeyStoreLoader loader = new KeyStoreLoader();

        final Result result;
        try {
            // key store properties
            loader.setType(configuration.getKeyStoreType());
            loader.setUrl(configuration.getKeyStoreUrl());
            loader.setKeyStorePassword(configuration.getKeyStorePassword());

            // key properties
            loader.setKeyAlias(configuration.getKeyAlias());
            loader.setKeyPassword(configuration.getKeyPassword());

            result = loader.load();
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException("Failed to load key", e);
        }

        if (result == null) {
            throw new IllegalStateException("Key not found in keystore");
        }

        // the chain starts with the certificate of the client, followed by its issuers
        builder.setCertificateIdentity(result.getKeyPair(), result.getCertificateChain());
    }

    private static void whenHasText(final Supplier<String> valueSupplier, final Consumer<String> valueConsumer) {
        final String value = valueSupplier.get();
        if (value != null && !value.isEmpty()) {
            valueConsumer.accept(value);
        }
    }

}
