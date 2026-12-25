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
package org.apache.camel.component.milo.server;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.apache.camel.Endpoint;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.milo.KeyStoreLoader;
import org.apache.camel.component.milo.server.internal.CamelNamespace;
import org.apache.camel.component.milo.server.internal.CertificateValidatorCertificateManager;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.eclipse.milo.opcua.sdk.server.EndpointConfig;
import org.eclipse.milo.opcua.sdk.server.OpcUaServer;
import org.eclipse.milo.opcua.sdk.server.OpcUaServerConfig;
import org.eclipse.milo.opcua.sdk.server.OpcUaServerConfigBuilder;
import org.eclipse.milo.opcua.sdk.server.identity.AnonymousIdentityValidator;
import org.eclipse.milo.opcua.sdk.server.identity.CompositeValidator;
import org.eclipse.milo.opcua.sdk.server.identity.IdentityValidator;
import org.eclipse.milo.opcua.sdk.server.identity.UsernameIdentityValidator;
import org.eclipse.milo.opcua.sdk.server.util.HostnameUtil;
import org.eclipse.milo.opcua.stack.core.NodeIds;
import org.eclipse.milo.opcua.stack.core.StatusCodes;
import org.eclipse.milo.opcua.stack.core.UaException;
import org.eclipse.milo.opcua.stack.core.security.*;
import org.eclipse.milo.opcua.stack.core.transport.TransportProfile;
import org.eclipse.milo.opcua.stack.core.types.builtin.LocalizedText;
import org.eclipse.milo.opcua.stack.core.types.builtin.NodeId;
import org.eclipse.milo.opcua.stack.core.types.enumerated.MessageSecurityMode;
import org.eclipse.milo.opcua.stack.core.types.enumerated.UserTokenType;
import org.eclipse.milo.opcua.stack.core.types.structured.BuildInfo;
import org.eclipse.milo.opcua.stack.core.types.structured.UserTokenPolicy;
import org.eclipse.milo.opcua.stack.transport.server.tcp.OpcTcpServerTransport;
import org.eclipse.milo.opcua.stack.transport.server.tcp.OpcTcpServerTransportConfig;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * OPC UA Server based component
 */
@Component("milo-server")
public class MiloServerComponent extends DefaultComponent {
    public static final String DEFAULT_NAMESPACE_URI = "urn:org:apache:camel";

    private static final Logger LOG = LoggerFactory.getLogger(MiloServerComponent.class);

    private static final String URL_CHARSET = "UTF-8";

    // the certificate types that the certificate group of defaultCertificateValidator can hold: every application
    // certificate type that Milo infers from the key of a certificate
    private static final List<NodeId> SERVER_CERTIFICATE_TYPE_IDS = List.of(
            NodeIds.RsaSha256ApplicationCertificateType,
            NodeIds.RsaMinApplicationCertificateType,
            NodeIds.EccNistP256ApplicationCertificateType,
            NodeIds.EccNistP384ApplicationCertificateType,
            NodeIds.EccBrainpoolP256r1ApplicationCertificateType,
            NodeIds.EccBrainpoolP384r1ApplicationCertificateType,
            NodeIds.EccCurve25519ApplicationCertificateType,
            NodeIds.EccCurve448ApplicationCertificateType);

    private final List<Runnable> runOnStop = new LinkedList<>();

    private OpcUaServerConfigBuilder opcServerConfig;
    private OpcUaServer server;
    private CamelNamespace namespace;

    @Metadata(description = "The TCP port that the server listens on.")
    private int port;
    @Metadata(defaultValue = "localhost",
              description = "A comma-separated list of the local addresses that the server binds to. If not set, it binds to"
                            + " localhost. For each address, the server has endpoints for the host name of the machine and"
                            + " for the host names of that address.")
    private List<String> bindAddresses;
    @Metadata(defaultValue = "" + DEFAULT_NAMESPACE_URI,
              description = "The URI of the namespace that holds the items of the milo-server endpoints. A client addresses an"
                            + " item with this URI and the item ID, for example nsu=urn:org:apache:camel;s=myItem.")
    private String namespaceUri = DEFAULT_NAMESPACE_URI;
    @Metadata(defaultValue = "urn:org:apache:camel:milo", description = "The product URI of the server.")
    private String productUri;
    @Metadata(defaultValue = "urn:org:apache:camel:milo:server", description = "The application URI of the server.")
    private String applicationUri;
    @Metadata(defaultValue = "Apache Camel Milo Server", description = "The application name of the server.")
    private String applicationName;
    @Metadata(description = "The path of the endpoint URLs of the server, after the host and the port. It does not need to"
                            + " start with a slash. The discovery endpoint always has the path /discovery.")
    private String path;
    @Metadata(description = "The build information of the server, as an"
                            + " org.eclipse.milo.opcua.stack.core.types.structured.BuildInfo, which clients can read from the"
                            + " Server object.")
    private BuildInfo buildInfo;
    @Metadata(label = "security",
              description = "Whether the endpoints of the server offer the Anonymous user token policy, for clients that"
                            + " connect without a user name.")
    private Boolean enableAnonymousAuthentication;
    @Metadata(label = "security",
              description = "To use a custom org.eclipse.milo.opcua.stack.core.security.CertificateManager that holds the"
                            + " certificate and the key pair of the server. Not used when defaultCertificateValidator is"
                            + " set. When certificateValidator is set, the certificate groups of this certificate manager"
                            + " validate the certificates of the clients with that validator.")
    private CertificateManager certificateManager;
    @Metadata(label = "security",
              description = "A comma-separated list of the security policies of the endpoints of the server, as URIs or as"
                            + " names of org.eclipse.milo.opcua.stack.core.security.SecurityPolicy. They are added to the"
                            + " securityPolicies option.")
    private String securityPoliciesById;
    @Metadata(label = "security",
              description = "The security policies of the endpoints of the server, as a Set of"
                            + " org.eclipse.milo.opcua.stack.core.security.SecurityPolicy. Each policy other than None"
                            + " gets a TCP endpoint with the security mode SignAndEncrypt and an HTTPS endpoint with the"
                            + " security mode Sign. If neither this option nor securityPoliciesById is set, the endpoints"
                            + " use None.")
    private Set<SecurityPolicy> securityPolicies;
    @Metadata(label = "security", security = "secret",
              description = "The users that the server accepts, as comma-separated user:password pairs, for example"
                            + " user1:pwd1,user2:pwd2. The user names and passwords are URL decoded: URL encode a comma, a percent"
                            + " sign or a plus sign in them, and a colon in a user name.")
    private String userAuthenticationCredentials;
    @Metadata(label = "security", defaultValue = "Basic256Sha256",
              description = "The security policy of the UserName user token policy, which the client uses to encrypt the"
                            + " password, as a name of org.eclipse.milo.opcua.stack.core.security.SecurityPolicy. If not set,"
                            + " Basic256Sha256 is used. Only used when userAuthenticationCredentials is set.")
    private String usernameSecurityPolicyUri = OpcUaServerConfig.USER_TOKEN_POLICY_USERNAME.getSecurityPolicyUri();
    @Metadata(label = "security",
              description = "The directory of a file based trust list for the certificates of the OPC UA clients, in the"
                            + " layout used by Eclipse Milo: trusted certificates in trusted/certs, their CRLs in"
                            + " trusted/crl, certificates of issuing CAs in issuer/certs and their CRLs in issuer/crl."
                            + " Rejected certificates are put in rejected/certs. The directories are created if they do not"
                            + " exist.")
    private String defaultCertificateValidator;
    @Metadata(label = "security",
              description = "To use a custom org.eclipse.milo.opcua.stack.core.security.CertificateValidator that validates"
                            + " the certificates of the OPC UA clients, instead of the validators of the certificate groups"
                            + " of certificateManager. Requires certificateManager, which holds the certificate of the"
                            + " server. Cannot be used together with defaultCertificateValidator.")
    private CertificateValidator certificateValidator;
    @Metadata(label = "security",
              description = "The certificate of the server, as a java.security.cert.X509Certificate, which the endpoints of"
                            + " the server announce.")
    private X509Certificate certificate;

    // FIXME - extract CertificateQuarantine
    @Metadata(label = "security")
    private CertificateQuarantine certificateQuarantine;
    // FIXME - migration to CertificateGroup
    @Metadata(label = "security")
    private CertificateGroup certificateGroup;
    // the validator of the file based trust list of defaultCertificateValidator
    private CertificateValidator trustListCertificateValidator;
    // the key pair and certificate chain of loadServerCertificate, for the certificate group of
    // defaultCertificateValidator, which can be set before or after it
    private KeyPair serverKeyPair;
    private X509Certificate[] serverCertificateChain;

    public MiloServerComponent() {
        this.opcServerConfig = null;
    }

    public MiloServerComponent(final OpcUaServerConfig serverConfig) {
        this.opcServerConfig = OpcUaServerConfig.copy(serverConfig);
    }

    public CamelNamespace getNamespace() {
        return namespace;
    }

    @Override
    protected void doStart() throws Exception {
        // https://github.com/eclipse-milo/milo/blob/1.0/milo-examples/server-examples/src/main/java/org/eclipse/milo/examples/server/ExampleServer.java
        OpcUaServerConfig serverConfig = buildServerConfig();
        this.server = new OpcUaServer(
                serverConfig,
                transportProfile -> {
                    if (transportProfile == TransportProfile.TCP_UASC_UABINARY
                            || transportProfile == TransportProfile.HTTPS_UABINARY) {
                        OpcTcpServerTransportConfig transportConfig = OpcTcpServerTransportConfig.newBuilder().build();
                        return new OpcTcpServerTransport(transportConfig);
                    }
                    throw new UnsupportedOperationException("Unsupported transport profile: " + transportProfile);
                });

        this.namespace = new CamelNamespace(this.namespaceUri, this.server);
        this.namespace.startup();

        super.doStart();
        this.server.startup().get();
    }

    /**
     * Build the final server configuration, apply all complex configuration
     *
     * @return the new server configuration, never returns {@code null}
     */
    private OpcUaServerConfig buildServerConfig() {

        //        this.certificateGroup = createCertificateGroup();

        if (certificateValidator != null && defaultCertificateValidator != null) {
            throw new IllegalArgumentException(
                    "The options certificateValidator and defaultCertificateValidator of the milo-server component cannot"
                                               + " be used together. Use certificateValidator with certificateManager,"
                                               + " or defaultCertificateValidator alone.");
        }

        OpcUaServerConfigBuilder serverConfig
                = this.opcServerConfig != null ? this.opcServerConfig : createDefaultConfiguration();

        this.securityPolicies = createSecurityPolicies();

        Map<String, String> userMap = createUserMap();
        if (!userMap.isEmpty() || enableAnonymousAuthentication != null) {
            // set identity validator
            final boolean allowAnonymous = Boolean.TRUE.equals(this.enableAnonymousAuthentication);
            final IdentityValidator usernameValidator = new UsernameIdentityValidator(challenge -> {
                final String pwd = userMap.get(challenge.getUsername());
                if (pwd == null) {
                    return false;
                }
                return pwd.equals(challenge.getPassword());
            });
            final IdentityValidator identityValidator;
            if (allowAnonymous && userMap.isEmpty()) {
                identityValidator = AnonymousIdentityValidator.INSTANCE;
            } else if (allowAnonymous) {
                identityValidator = new CompositeValidator(AnonymousIdentityValidator.INSTANCE, usernameValidator);
            } else {
                identityValidator = usernameValidator;
            }
            serverConfig.setIdentityValidator(identityValidator);

            // add token policies
            final List<UserTokenPolicy> tokenPolicies = new LinkedList<>();
            if (allowAnonymous) {
                tokenPolicies.add(OpcUaServerConfig.USER_TOKEN_POLICY_ANONYMOUS);
            }
            if (!userMap.isEmpty()) {
                tokenPolicies.add(getUsernamePolicy());
            }
            serverConfig.setEndpoints(createEndpointConfigs(tokenPolicies));
        } else {
            serverConfig.setEndpoints(createEndpointConfigs(null, securityPolicies));
        }

        if (trustListCertificateValidator != null) {
            // the file based trust list of defaultCertificateValidator
            LOG.debug("Using validator: {}", trustListCertificateValidator);
            closeOnStop(trustListCertificateValidator);
            serverConfig.setCertificateManager(
                    new DefaultCertificateManager(this.certificateGroup));
        }

        // build final configuration
        final OpcUaServerConfig config = serverConfig.build();

        if (certificateValidator == null) {
            return config;
        }

        // with Milo 1.x, the server validates the certificate of a client with the validator of the certificate
        // group of the server certificate, so the certificate groups of the certificate manager use the custom
        // validator
        final CertificateManager baseCertificateManager = config.getCertificateManager();
        if (baseCertificateManager == null) {
            throw new IllegalArgumentException(
                    "The option certificateValidator of the milo-server component requires the option certificateManager,"
                                               + " which holds the certificate of the server.");
        }
        LOG.debug("Using validator: {}", certificateValidator);
        closeOnStop(certificateValidator);
        final CertificateManager validatingCertificateManager
                = new CertificateValidatorCertificateManager(baseCertificateManager, certificateValidator);
        return OpcUaServerConfig.copy(config, builder -> builder.setCertificateManager(validatingCertificateManager));
    }

    private void closeOnStop(final CertificateValidator validator) {
        if (validator instanceof Closeable closeable) {
            runOnStop(() -> {
                try {
                    LOG.debug("Closing: {}", validator);
                    closeable.close();
                } catch (IOException e) {
                    LOG.debug("Failed to close. This exception is ignored.", e);
                }
            });
        }
    }

    private OpcUaServerConfigBuilder createDefaultConfiguration() {
        final OpcUaServerConfigBuilder cfg = OpcUaServerConfig.builder();

        //        cfg.setCertificateManager(new DefaultCertificateManager()); // TODO there is already der CertificateManager initialization below
        //        cfg.setCertificateValidator(DenyAllCertificateValidator.INSTANCE); // TODO moved to createCertificateGroup
        cfg.setEndpoints(createEndpointConfigs(null));
        cfg.setApplicationName(LocalizedText.english(applicationName == null ? "Apache Camel Milo Server" : applicationName));
        cfg.setApplicationUri("urn:org:apache:camel:milo:server");
        cfg.setProductUri("urn:org:apache:camel:milo");
        cfg.setCertificateManager(certificateManager);

        if (productUri != null) {
            cfg.setProductUri(productUri);
        }
        if (applicationUri != null) {
            cfg.setApplicationUri(applicationUri);
        }
        if (buildInfo != null) {
            cfg.setBuildInfo(buildInfo);
        }

        if (Boolean.getBoolean("org.apache.camel.milo.server.default.enableAnonymous")) {
            cfg.setIdentityValidator(AnonymousIdentityValidator.INSTANCE);
        }

        return cfg;
    }

    private Set<EndpointConfig> createEndpointConfigs(List<UserTokenPolicy> userTokenPolicies) {
        return createEndpointConfigs(userTokenPolicies, securityPolicies);
    }

    // package private for testing
    Set<EndpointConfig> createEndpointConfigs(
            List<UserTokenPolicy> userTokenPolicies, Set<SecurityPolicy> securityPolicies) {
        Set<EndpointConfig> endpointConfigs = new LinkedHashSet<>();

        //if address is not defined, use localhost as default
        if (bindAddresses == null) {
            bindAddresses = Arrays.asList("localhost");
        }

        for (String bindAddress : bindAddresses) {
            Set<String> hostnames = new LinkedHashSet<>();
            hostnames.add(HostnameUtil.getHostname());
            hostnames.addAll(HostnameUtil.getHostnames(bindAddress));

            boolean anonymous = this.enableAnonymousAuthentication != null && this.enableAnonymousAuthentication
                    || Boolean.getBoolean("org.apache.camel.milo.server.default.enableAnonymous");

            UserTokenPolicy[] tokenPolicies
                    = userTokenPolicies != null ? userTokenPolicies.toArray(new UserTokenPolicy[userTokenPolicies.size()])
                            : anonymous
                                    ? new UserTokenPolicy[] {
                                            OpcUaServerConfig.USER_TOKEN_POLICY_ANONYMOUS,
                                            OpcUaServerConfig.USER_TOKEN_POLICY_USERNAME,
                                            OpcUaServerConfig.USER_TOKEN_POLICY_X509
                                    }
                            : new UserTokenPolicy[] {
                                    OpcUaServerConfig.USER_TOKEN_POLICY_USERNAME, OpcUaServerConfig.USER_TOKEN_POLICY_X509 };

            for (String hostname : hostnames) {
                EndpointConfig.Builder builder = EndpointConfig.newBuilder()
                        .setBindAddress(bindAddress)
                        .setHostname(hostname)
                        .setCertificate(certificate)
                        .setPath(this.path == null ? "" : this.path)
                        .addTokenPolicies(tokenPolicies);

                if (securityPolicies == null || securityPolicies.contains(SecurityPolicy.None)) {
                    EndpointConfig.Builder noSecurityBuilder = builder.copy()
                            .setSecurityPolicy(SecurityPolicy.None)
                            .setSecurityMode(MessageSecurityMode.None);

                    endpointConfigs.add(buildTcpEndpoint(noSecurityBuilder));
                    endpointConfigs.add(buildHttpsEndpoint(noSecurityBuilder));
                }

                if (securityPolicies != null) {
                    // in the order of the enum, so that the endpoints have a stable order
                    for (SecurityPolicy securityPolicy : SecurityPolicy.values()) {
                        if (securityPolicy == SecurityPolicy.None || !securityPolicies.contains(securityPolicy)) {
                            continue;
                        }
                        // TCP with the security mode SignAndEncrypt
                        endpointConfigs.add(buildTcpEndpoint(
                                builder.copy()
                                        .setSecurityPolicy(securityPolicy)
                                        .setSecurityMode(MessageSecurityMode.SignAndEncrypt)));

                        // HTTPS with the security mode Sign (SignAndEncrypt is not allowed for HTTPS)
                        endpointConfigs.add(buildHttpsEndpoint(
                                builder.copy()
                                        .setSecurityPolicy(securityPolicy)
                                        .setSecurityMode(MessageSecurityMode.Sign)));
                    }
                }

                /*
                 * It's good practice to provide a discovery-specific endpoint with no security.
                 * It's required practice if all regular endpoints have security configured.
                 *
                 * Usage of the  "/discovery" suffix is defined by OPC UA Part 6:
                 *
                 * Each OPC UA Server Application implements the Discovery Service Set. If the OPC UA Server requires a
                 * different address for this Endpoint it shall create the address by appending the path "/discovery" to
                 * its base address.
                 */
                EndpointConfig.Builder discoveryBuilder = builder.copy()
                        .setPath("/discovery")
                        .setSecurityPolicy(SecurityPolicy.None)
                        .setSecurityMode(MessageSecurityMode.None);

                endpointConfigs.add(buildTcpEndpoint(discoveryBuilder));
                endpointConfigs.add(buildHttpsEndpoint(discoveryBuilder));
            }
        }

        return endpointConfigs;
    }

    private EndpointConfig buildTcpEndpoint(EndpointConfig.Builder base) {
        return base.copy()
                .setTransportProfile(TransportProfile.TCP_UASC_UABINARY)
                .setBindPort(this.port)
                .build();
    }

    private EndpointConfig buildHttpsEndpoint(EndpointConfig.Builder base) {
        return base.copy()
                .setTransportProfile(TransportProfile.HTTPS_UABINARY)
                .setBindPort(this.port)
                .build();
    }

    // May be useful in the future although unused now.
    @SuppressWarnings("unused")
    private static final class DenyAllCertificateValidator implements CertificateValidator {
        @SuppressWarnings("unused")
        public static final CertificateValidator INSTANCE = new DenyAllCertificateValidator();

        private DenyAllCertificateValidator() {
        }

        @Override
        public void validateCertificateChain(
                List<X509Certificate> certificateChain, @Nullable String applicationUri, @Nullable String[] validHostnames)
                throws UaException {
            throw new UaException(StatusCodes.Bad_CertificateUseNotAllowed);
        }
    }

    /**
     * Get the user token policy for using with username authentication
     *
     * @return the user token policy to use for username authentication
     */
    private UserTokenPolicy getUsernamePolicy() {
        if (this.usernameSecurityPolicyUri == null || this.usernameSecurityPolicyUri.isEmpty()) {
            return OpcUaServerConfig.USER_TOKEN_POLICY_USERNAME;
        }
        return new UserTokenPolicy("username", UserTokenType.UserName, null, null, this.usernameSecurityPolicyUri);
    }

    private void runOnStop(final Runnable runnable) {
        this.runOnStop.add(runnable);
    }

    private Map<String, String> createUserMap() {
        Map<String, String> userMap = null;
        if (userAuthenticationCredentials != null) {
            userMap = new HashMap<>();

            for (final String creds : userAuthenticationCredentials.split(",")) {
                final String[] toks = creds.split(":", 2);
                if (toks.length == 2) {
                    try {
                        userMap.put(URLDecoder.decode(toks[0], URL_CHARSET), URLDecoder.decode(toks[1], URL_CHARSET));
                    } catch (final UnsupportedEncodingException e) {
                        LOG.warn("Failed to decode user map entry", e);
                    }
                }
            }
        }
        return userMap != null ? userMap : Collections.emptyMap();
    }

    @Override
    protected void doStop() throws Exception {
        if (this.server != null) {
            this.server.shutdown();
        }
        super.doStop();

        this.runOnStop.forEach(runnable -> {
            try {
                runnable.run();
            } catch (final Exception e) {
                LOG.warn("Failed to run on stop", e);
            }
        });
        this.runOnStop.clear();
    }

    @Override
    protected Endpoint createEndpoint(final String uri, final String remaining, final Map<String, Object> parameters)
            throws Exception {
        Endpoint endpoint = new MiloServerEndpoint(uri, remaining, this);
        setProperties(endpoint, parameters);
        return endpoint;
    }

    /**
     * Server certificate
     */
    public void loadServerCertificate(final KeyStoreLoader.Result result) {
        /*
         * We are not implicitly deactivating the server certificate manager. If
         * the key could not be found by the KeyStoreLoader, it will return
         * "null" from the load() method. So if someone calls
         * setServerCertificate ( loader.load () ); he may, by accident, disable
         * the server certificate. If disabling the server certificate is
         * desired, do it explicitly.
         */
        Objects.requireNonNull(result, "Setting a null is not supported. call setCertificateManager(null) instead.)");
        loadServerCertificate(result.getKeyPair(), result.getCertificate(), result.getCertificateChain());
    }

    /**
     * Server certificate
     */
    public void loadServerCertificate(final KeyPair keyPair, final X509Certificate certificate) {
        loadServerCertificate(keyPair, certificate, new X509Certificate[] { certificate });
    }

    /**
     * Server certificate with full certificate chain
     */
    public void loadServerCertificate(
            final KeyPair keyPair, final X509Certificate certificate, final X509Certificate[] certificateChain) {
        this.certificate = certificate;
        this.serverKeyPair = keyPair;
        this.serverCertificateChain = certificateChain;
        if (this.certificateGroup != null) {
            updateServerCertificate(this.certificateGroup);
        }
    }

    private void updateServerCertificate(final CertificateGroup group) {
        // the group holds the key pair with the certificate type of its key, an EC key pair is not an RSA one
        final NodeId certificateTypeId = serverCertificateTypeId(serverCertificateChain[0]);
        try {
            group.updateCertificate(certificateTypeId, serverKeyPair, serverCertificateChain);
        } catch (Exception e) {
            throw new RuntimeCamelException(e);
        }
    }

    private static NodeId serverCertificateTypeId(final X509Certificate certificate) {
        final NodeId certificateTypeId = CertificateCompatibility.inferCertificateTypeId(certificate)
                .filter(SERVER_CERTIFICATE_TYPE_IDS::contains)
                .orElse(null);
        if (certificateTypeId == null) {
            final String message = "The option defaultCertificateValidator of the milo-server component cannot use the"
                                   + " certificate of the server: Eclipse Milo has no application certificate type for its "
                                   + certificate.getPublicKey().getAlgorithm()
                                   + " key. Use an RSA key, an EC key of the curve P-256, P-384, brainpoolP256r1 or"
                                   + " brainpoolP384r1, or an Ed25519 or Ed448 key.";
            throw new IllegalArgumentException(message);
        }
        return certificateTypeId;
    }

    /**
     * The certificate of the server, as a java.security.cert.X509Certificate, which the endpoints of the server
     * announce.
     */
    public void setCertificate(X509Certificate certificate) {
        this.certificate = certificate;
    }

    private Set<SecurityPolicy> createSecurityPolicies() {
        if (securityPoliciesById != null) {
            String[] ids = securityPoliciesById.split(",");
            final EnumSet<SecurityPolicy> policies = EnumSet.noneOf(SecurityPolicy.class);

            for (final String policyName : ids) {
                final SecurityPolicy policy
                        = SecurityPolicy.fromUriSafe(policyName).orElseGet(() -> SecurityPolicy.valueOf(policyName));
                policies.add(policy);
            }

            if (this.securityPolicies == null) {
                this.securityPolicies = new HashSet<>();
            }
            this.securityPolicies.addAll(policies);
        }
        return this.securityPolicies;
    }

    /**
     * The URI of the namespace that holds the items of the milo-server endpoints. A client addresses an item with this
     * URI and the item ID, for example nsu=urn:org:apache:camel;s=myItem.
     */
    public void setNamespaceUri(final String namespaceUri) {
        this.namespaceUri = namespaceUri;
    }

    /**
     * The application name of the server.
     */
    public void setApplicationName(final String applicationName) {
        Objects.requireNonNull(applicationName);
        this.applicationName = applicationName;
    }

    /**
     * The path of the endpoint URLs of the server, after the host and the port. It does not need to start with a slash.
     * The discovery endpoint always has the path /discovery.
     */
    public void setPath(final String path) {
        Objects.requireNonNull(path);
        this.path = path;
    }

    /**
     * The application URI of the server.
     */
    public void setApplicationUri(final String applicationUri) {
        Objects.requireNonNull(applicationUri);
        this.applicationUri = applicationUri;
    }

    /**
     * The product URI of the server.
     */
    public void setProductUri(final String productUri) {
        Objects.requireNonNull(productUri);
        this.productUri = productUri;
    }

    /**
     * The TCP port that the server listens on.
     */
    public void setPort(final int port) {
        this.port = port;
    }

    /**
     * The security policies of the endpoints of the server, as a Set of
     * org.eclipse.milo.opcua.stack.core.security.SecurityPolicy. Each policy other than None gets a TCP endpoint with
     * the security mode SignAndEncrypt and an HTTPS endpoint with the security mode Sign. If neither this option nor
     * securityPoliciesById is set, the endpoints use None.
     */
    public void setSecurityPolicies(final Set<SecurityPolicy> securityPolicies) {
        if (securityPolicies == null || securityPolicies.isEmpty()) {
            this.securityPolicies = EnumSet.noneOf(SecurityPolicy.class);
        } else {
            this.securityPolicies = EnumSet.copyOf(securityPolicies);
        }
        // clear id as we set explicit these policies
        this.securityPoliciesById = null;
    }

    /**
     * A comma-separated list of the security policies of the endpoints of the server, as URIs or as names of
     * org.eclipse.milo.opcua.stack.core.security.SecurityPolicy. They are added to the securityPolicies option.
     */
    public void setSecurityPoliciesById(String securityPoliciesById) {
        this.securityPoliciesById = securityPoliciesById;
    }

    public String getSecurityPoliciesById() {
        return securityPoliciesById;
    }

    /**
     * The users that the server accepts, as comma-separated user:password pairs, for example user1:pwd1,user2:pwd2. The
     * user names and passwords are URL decoded: URL encode a comma, a percent sign or a plus sign in them, and a colon
     * in a user name.
     */
    public void setUserAuthenticationCredentials(final String userAuthenticationCredentials) {
        this.userAuthenticationCredentials = userAuthenticationCredentials;
    }

    public String getUserAuthenticationCredentials() {
        return userAuthenticationCredentials;
    }

    /**
     * Whether the endpoints of the server offer the Anonymous user token policy, for clients that connect without a
     * user name.
     */
    public void setEnableAnonymousAuthentication(final boolean enableAnonymousAuthentication) {
        this.enableAnonymousAuthentication = enableAnonymousAuthentication;
    }

    /**
     * The security policy of the UserName user token policy, which the client uses to encrypt the password, as a name
     * of org.eclipse.milo.opcua.stack.core.security.SecurityPolicy. If not set, Basic256Sha256 is used. Only used when
     * userAuthenticationCredentials is set.
     */
    public void setUsernameSecurityPolicyUri(final SecurityPolicy usernameSecurityPolicy) {
        this.usernameSecurityPolicyUri = usernameSecurityPolicy.getUri();
    }

    /**
     * The security policy of the UserName user token policy, which the client uses to encrypt the password, as a name
     * of org.eclipse.milo.opcua.stack.core.security.SecurityPolicy. If not set, Basic256Sha256 is used. Only used when
     * userAuthenticationCredentials is set.
     */
    public void setUsernameSecurityPolicyUri(String usernameSecurityPolicyUri) {
        this.usernameSecurityPolicyUri = usernameSecurityPolicyUri;
    }

    /**
     * A comma-separated list of the local addresses that the server binds to. If not set, it binds to localhost. For
     * each address, the server has endpoints for the host name of the machine and for the host names of that address.
     */
    public void setBindAddresses(final String bindAddresses) {
        if (bindAddresses != null) {
            this.bindAddresses = Arrays.asList(bindAddresses.split(","));
        } else {
            this.bindAddresses = null;
        }
    }

    /**
     * The build information of the server, as an org.eclipse.milo.opcua.stack.core.types.structured.BuildInfo, which
     * clients can read from the Server object.
     */
    public void setBuildInfo(final BuildInfo buildInfo) {
        this.buildInfo = buildInfo;
    }

    /**
     * To use a custom org.eclipse.milo.opcua.stack.core.security.CertificateManager that holds the certificate and the
     * key pair of the server. Not used when defaultCertificateValidator is set. When certificateValidator is set, the
     * certificate groups of this certificate manager validate the certificates of the clients with that validator.
     */
    public void setCertificateManager(final CertificateManager certificateManager) {
        this.certificateManager
                = certificateManager != null ? certificateManager : new DefaultCertificateManager();
    }

    /**
     * To use a custom org.eclipse.milo.opcua.stack.core.security.CertificateValidator that validates the certificates
     * of the OPC UA clients, instead of the validators of the certificate groups of certificateManager. Requires
     * certificateManager, which holds the certificate of the server. Cannot be used together with
     * defaultCertificateValidator.
     */
    public void setCertificateValidator(final CertificateValidator certificateValidator) {
        this.certificateValidator = certificateValidator;
    }

    /**
     * The directory of a file based trust list for the certificates of the OPC UA clients, in the layout used by
     * Eclipse Milo: trusted certificates in trusted/certs, their CRLs in trusted/crl, certificates of issuing CAs in
     * issuer/certs and their CRLs in issuer/crl. Rejected certificates are put in rejected/certs. The directories are
     * created if they do not exist.
     */
    public void setDefaultCertificateValidator(final String defaultCertificateValidator) {
        this.defaultCertificateValidator = defaultCertificateValidator;
        try {
            final Path certificateConfigurationPath = new File(defaultCertificateValidator).toPath();
            TrustListManager trustListManager = FileBasedTrustListManager.createAndInitialize(certificateConfigurationPath);

            this.certificateQuarantine = this.createCertificateQuarantine(certificateConfigurationPath);

            this.trustListCertificateValidator
                    = new DefaultServerCertificateValidator(trustListManager, certificateQuarantine);

            // the group holds the key pair and certificate chain of loadServerCertificate, it does not create one
            this.certificateGroup = new DefaultCertificateGroup(
                    trustListManager,
                    new MemoryCertificateStore(), // alternative is KeyStoreCertificateStore
                    certificateQuarantine,
                    trustListCertificateValidator,
                    SERVER_CERTIFICATE_TYPE_IDS);
        } catch (Exception e) {
            throw new RuntimeCamelException(e);
        }
        if (serverKeyPair != null) {
            updateServerCertificate(this.certificateGroup);
        }
    }

    private CertificateQuarantine createCertificateQuarantine(Path certificateConfigurationPath)
            throws IOException {
        var certificateQuarantineDir = certificateConfigurationPath.resolve("rejected").resolve("certs");
        var certificateQuarantine = FileBasedCertificateQuarantine.create(certificateQuarantineDir);
        if (!Files.exists(certificateConfigurationPath)) {
            Files.createDirectories(certificateConfigurationPath);
        }

        return certificateQuarantine;
    }

    public String getDefaultCertificateValidator() {
        return defaultCertificateValidator;
    }

    public int getPort() {
        return port;
    }

    public String getNamespaceUri() {
        return namespaceUri;
    }

    public OpcUaServer getServer() {
        return server;
    }

    public Boolean isEnableAnonymousAuthentication() {
        return enableAnonymousAuthentication;
    }

    public CertificateManager getCertificateManager() {
        return certificateManager;
    }

    public Set<SecurityPolicy> getSecurityPolicies() {
        return securityPolicies;
    }

    public String getUsernameSecurityPolicyUri() {
        return usernameSecurityPolicyUri;
    }

    public List<String> getBindAddresses() {
        return bindAddresses;
    }

    public CertificateValidator getCertificateValidator() {
        return certificateValidator;
    }

    public X509Certificate getCertificate() {
        return certificate;
    }

    public String getProductUri() {
        return productUri;
    }

    public String getApplicationUri() {
        return applicationUri;
    }

    public String getApplicationName() {
        return applicationName;
    }

    public String getPath() {
        return path;
    }

    public BuildInfo getBuildInfo() {
        return buildInfo;
    }
}
