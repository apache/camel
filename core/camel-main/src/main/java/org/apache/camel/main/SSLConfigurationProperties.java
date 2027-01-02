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
package org.apache.camel.main;

import org.apache.camel.spi.BootstrapCloseable;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;

/**
 * Global configuration for SSL.
 */
@Configurer(extended = true)
public class SSLConfigurationProperties implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    @Metadata(description = "Whether to create the global SSL configuration of the CamelContext from the camel.ssl options."
                            + " Components and the embedded HTTP servers use it when their useGlobalSslContextParameters"
                            + " option is enabled. It needs keyStore, selfSigned, trustStore, trustAllCertificates or"
                            + " endpointIdentificationAlgorithm; when none is set, a warning is logged and no SSL"
                            + " configuration is created.")
    private boolean enabled;

    @Metadata(label = "advanced", description = "The name of the security provider used to create the SSLContext, one of"
                                                + " java.security.Security.getProviders(). When not set, the highest-priority provider that"
                                                + " supports the secure socket protocol is used.")
    private String provider;

    @Metadata(label = "advanced", defaultValue = "TLSv1.3",
              description = "The protocol for the secure sockets created by the SSLContext. See"
                            + " https://docs.oracle.com/en/java/javase/21/docs/specs/security/standard-names.html")
    private String secureSocketProtocol;

    @Metadata(label = "advanced",
              description = "An optional certificate alias to use. This is useful when the keystore has multiple"
                            + " certificates.")
    private String certAlias;

    @Metadata(label = "advanced", defaultValue = "86400",
              description = "Timeout in seconds to use for SSLContext. The default is 24 hours.")
    private int sessionTimeout;

    @Metadata(label = "advanced",
              description = "List of TLS/SSL cipher suite algorithm names. Multiple names can be separated by comma.")
    private String cipherSuites;

    @Metadata(label = "advanced",
              description = "Regular expressions, separated by comma, of the TLS cipher suite names to enable. Not used when"
                            + " cipherSuites is set.")
    private String cipherSuitesInclude;

    @Metadata(label = "advanced",
              description = "Regular expressions, separated by comma, of the TLS cipher suite names to disable. Not used"
                            + " when cipherSuites is set.")
    private String cipherSuitesExclude;

    @Metadata(label = "advanced",
              description = "List of TLS/SSL named groups (key exchange groups). Multiple names can be separated by comma."
                            + " Named groups control which key exchange algorithms are available during the TLS handshake,"
                            + " including post-quantum hybrid groups such as X25519MLKEM768.")
    private String namedGroups;

    @Metadata(label = "advanced",
              description = "Regular expressions, separated by comma, of the TLS named groups to enable. Not used when"
                            + " namedGroups is set.")
    private String namedGroupsInclude;

    @Metadata(label = "advanced",
              description = "Regular expressions, separated by comma, of the TLS named groups to disable. Not used when"
                            + " namedGroups is set.")
    private String namedGroupsExclude;

    @Metadata(label = "advanced",
              description = "List of TLS/SSL signature schemes. Multiple names can be separated by comma. Signature schemes"
                            + " control which signature algorithms are available during the TLS handshake, including"
                            + " post-quantum signature algorithms such as ML-DSA.")
    private String signatureSchemes;

    @Metadata(label = "advanced",
              description = "Regular expressions, separated by comma, of the TLS signature schemes to enable. Not used when"
                            + " signatureSchemes is set.")
    private String signatureSchemesInclude;

    @Metadata(label = "advanced",
              description = "Regular expressions, separated by comma, of the TLS signature schemes to disable. Not used when"
                            + " signatureSchemes is set.")
    private String signatureSchemesExclude;

    @Metadata(description = "The key store with the private key and certificate of this application, as a resource:"
                            + " classpath:name (the default when there is no prefix), file:name, http:url, or ref:name to use"
                            + " a KeyStore bean from the registry.")
    private String keyStore;

    @Metadata(label = "advanced",
              description = "The type of the key store, such as PKCS12 or JKS. When not set, the default type of the JVM"
                            + " (KeyStore.getDefaultType(), PKCS12) is used. See"
                            + " https://docs.oracle.com/en/java/javase/21/docs/specs/security/standard-names.html")
    private String keyStoreType;

    @Metadata(label = "advanced", description = "The name of the security provider used to create the KeyStore, one of"
                                                + " java.security.Security.getProviders(). When not set, the highest-priority provider that"
                                                + " supports the key store type is used.")
    private String keyStoreProvider;

    @Metadata(security = "secret",
              description = "The password of the key store (keyStore), also used as the password of its private key.")
    private String keystorePassword;

    @Metadata(description = "The trust store with the trusted certificates, as a resource: classpath:name (the default when"
                            + " there is no prefix), file:name, http:url, or ref:name or #bean:name to use a KeyStore bean"
                            + " from the registry. It is loaded with the default key store type of the JVM.")
    private String trustStore;

    @Metadata(security = "secret", description = "The password of the trust store (trustStore).")
    private String trustStorePassword;

    @Metadata(security = "insecure:ssl",
              description = "Allows to trust all SSL certificates without performing certificate validation. This can be"
                            + " used in development environment but may expose the system to security risks. Notice that if"
                            + " the trustAllCertificates option is set to true then the trustStore/trustStorePassword options"
                            + " are not in use.")
    private boolean trustAllCertificates;

    @Metadata(description = "Whether to generate a self-signed certificate for development use when no keystore is"
                            + " configured. This can be used in development environment to easily enable HTTPS without"
                            + " providing a keystore. Do NOT use this in production as the certificate is not trusted and is"
                            + " regenerated on each restart.")
    private boolean selfSigned;

    @Metadata(label = "advanced", defaultValue = "EC", enums = "EC,RSA",
              description = "The key algorithm to use when generating the self-signed certificate for development use"
                            + " (requires selfSigned to be enabled). Supported values are EC (default, NIST P-256) and RSA"
                            + " (2048-bit).")
    private String selfSignedKeyType = "EC";

    @Metadata(label = "advanced",
              description = "The algorithm of the KeyManagerFactory, such as PKIX or SunX509. When not set, the default of"
                            + " the JVM (KeyManagerFactory.getDefaultAlgorithm()) is used. See"
                            + " https://docs.oracle.com/en/java/javase/21/docs/specs/security/standard-names.html")
    private String keyManagerAlgorithm;

    @Metadata(label = "advanced", description = "The name of the security provider used to create the KeyManagerFactory, one of"
                                                + " java.security.Security.getProviders(). When not set, the highest-priority provider that"
                                                + " supports the key manager algorithm is used.")
    private String keyManagerProvider;

    @Metadata(label = "advanced",
              description = "The algorithm of the SecureRandom that the SSLContext uses, such as DRBG or SHA1PRNG. When not"
                            + " set, the default SecureRandom of the JVM is used. See"
                            + " https://docs.oracle.com/en/java/javase/21/docs/specs/security/standard-names.html")
    private String secureRandomAlgorithm;

    @Metadata(label = "advanced", description = "The name of the security provider used to create the SecureRandom, one of"
                                                + " java.security.Security.getProviders(), used together with secureRandomAlgorithm, which must be"
                                                + " set too. When not set, the highest-priority provider that supports the algorithm is used.")
    private String secureRandomProvider;

    @Metadata(defaultValue = "NONE", enums = "NONE,WANT,REQUIRE",
              description = "Whether a server that uses the global SSL configuration asks the client for a certificate: NONE"
                            + " (default) does not ask, WANT asks but accepts a client without one, and REQUIRE rejects a"
                            + " client without a valid certificate.")
    private String clientAuthentication = "NONE";

    @Metadata(description = "The endpoint identification algorithm, such as HTTPS or LDAPS, that client sockets use to check"
                            + " that the certificate of the server matches the host they connect to (host name verification)."
                            + " Unset by default, in which case the TLS layer does not check the host name; components such as"
                            + " camel-http may still verify it on their own. Connecting to an IP address fails the handshake"
                            + " unless the certificate lists that address. It is a client side option, so it is enough to"
                            + " create the global SSL configuration without a key store, as trustStore is.")
    private String endpointIdentificationAlgorithm;

    public SSLConfigurationProperties(MainConfigurationProperties parent) {
        this.parent = parent;
    }

    public MainConfigurationProperties end() {
        return parent;
    }

    @Override
    public void close() {
        parent = null;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Whether to create the global SSL configuration of the CamelContext from the camel.ssl options. Components and the
     * embedded HTTP servers use it when their useGlobalSslContextParameters option is enabled. It needs keyStore,
     * selfSigned, trustStore, trustAllCertificates or endpointIdentificationAlgorithm; when none is set, a warning is
     * logged and no SSL configuration is created.
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getProvider() {
        return provider;
    }

    /**
     * The name of the security provider used to create the SSLContext, one of java.security.Security.getProviders().
     * When not set, the highest-priority provider that supports the secure socket protocol is used.
     */
    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getSecureSocketProtocol() {
        return secureSocketProtocol;
    }

    /**
     * The protocol for the secure sockets created by the SSLContext. See
     * https://docs.oracle.com/en/java/javase/21/docs/specs/security/standard-names.html
     */
    public void setSecureSocketProtocol(String secureSocketProtocol) {
        this.secureSocketProtocol = secureSocketProtocol;
    }

    public String getCertAlias() {
        return certAlias;
    }

    /**
     * An optional certificate alias to use. This is useful when the keystore has multiple certificates.
     */
    public void setCertAlias(String certAlias) {
        this.certAlias = certAlias;
    }

    public int getSessionTimeout() {
        return sessionTimeout;
    }

    /**
     * Timeout in seconds to use for SSLContext. The default is 24 hours.
     */
    public void setSessionTimeout(int sessionTimeout) {
        this.sessionTimeout = sessionTimeout;
    }

    public String getCipherSuites() {
        return cipherSuites;
    }

    /**
     * List of TLS/SSL cipher suite algorithm names. Multiple names can be separated by comma.
     */
    public void setCipherSuites(String cipherSuites) {
        this.cipherSuites = cipherSuites;
    }

    public String getCipherSuitesInclude() {
        return cipherSuitesInclude;
    }

    /**
     * Regular expressions, separated by comma, of the TLS cipher suite names to enable. Not used when cipherSuites is
     * set.
     */
    public void setCipherSuitesInclude(String cipherSuitesInclude) {
        this.cipherSuitesInclude = cipherSuitesInclude;
    }

    public String getCipherSuitesExclude() {
        return cipherSuitesExclude;
    }

    /**
     * Regular expressions, separated by comma, of the TLS cipher suite names to disable. Not used when cipherSuites is
     * set.
     */
    public void setCipherSuitesExclude(String cipherSuitesExclude) {
        this.cipherSuitesExclude = cipherSuitesExclude;
    }

    public String getNamedGroups() {
        return namedGroups;
    }

    /**
     * List of TLS/SSL named groups (key exchange groups). Multiple names can be separated by comma. Named groups
     * control which key exchange algorithms are available during the TLS handshake, including post-quantum hybrid
     * groups such as X25519MLKEM768.
     */
    public void setNamedGroups(String namedGroups) {
        this.namedGroups = namedGroups;
    }

    public String getNamedGroupsInclude() {
        return namedGroupsInclude;
    }

    /**
     * Regular expressions, separated by comma, of the TLS named groups to enable. Not used when namedGroups is set.
     */
    public void setNamedGroupsInclude(String namedGroupsInclude) {
        this.namedGroupsInclude = namedGroupsInclude;
    }

    public String getNamedGroupsExclude() {
        return namedGroupsExclude;
    }

    /**
     * Regular expressions, separated by comma, of the TLS named groups to disable. Not used when namedGroups is set.
     */
    public void setNamedGroupsExclude(String namedGroupsExclude) {
        this.namedGroupsExclude = namedGroupsExclude;
    }

    public String getSignatureSchemes() {
        return signatureSchemes;
    }

    /**
     * List of TLS/SSL signature schemes. Multiple names can be separated by comma. Signature schemes control which
     * signature algorithms are available during the TLS handshake, including post-quantum signature algorithms such as
     * ML-DSA.
     */
    public void setSignatureSchemes(String signatureSchemes) {
        this.signatureSchemes = signatureSchemes;
    }

    public String getSignatureSchemesInclude() {
        return signatureSchemesInclude;
    }

    /**
     * Regular expressions, separated by comma, of the TLS signature schemes to enable. Not used when signatureSchemes
     * is set.
     */
    public void setSignatureSchemesInclude(String signatureSchemesInclude) {
        this.signatureSchemesInclude = signatureSchemesInclude;
    }

    public String getSignatureSchemesExclude() {
        return signatureSchemesExclude;
    }

    /**
     * Regular expressions, separated by comma, of the TLS signature schemes to disable. Not used when signatureSchemes
     * is set.
     */
    public void setSignatureSchemesExclude(String signatureSchemesExclude) {
        this.signatureSchemesExclude = signatureSchemesExclude;
    }

    public String getKeyStore() {
        return keyStore;
    }

    /**
     * The key store with the private key and certificate of this application, as a resource: classpath:name (the
     * default when there is no prefix), file:name, http:url, or ref:name to use a KeyStore bean from the registry.
     */
    public void setKeyStore(String keyStore) {
        this.keyStore = keyStore;
    }

    public String getKeyStoreType() {
        return keyStoreType;
    }

    /**
     * The type of the key store, such as PKCS12 or JKS. When not set, the default type of the JVM
     * (KeyStore.getDefaultType(), PKCS12) is used. See
     * https://docs.oracle.com/en/java/javase/21/docs/specs/security/standard-names.html
     */
    public void setKeyStoreType(String keyStoreType) {
        this.keyStoreType = keyStoreType;
    }

    public String getKeyStoreProvider() {
        return keyStoreProvider;
    }

    /**
     * The name of the security provider used to create the KeyStore, one of java.security.Security.getProviders(). When
     * not set, the highest-priority provider that supports the key store type is used.
     */
    public void setKeyStoreProvider(String keyStoreProvider) {
        this.keyStoreProvider = keyStoreProvider;
    }

    public String getKeystorePassword() {
        return keystorePassword;
    }

    /**
     * The password of the key store (keyStore), also used as the password of its private key.
     */
    public void setKeystorePassword(String keystorePassword) {
        this.keystorePassword = keystorePassword;
    }

    public String getTrustStore() {
        return trustStore;
    }

    /**
     * The trust store with the trusted certificates, as a resource: classpath:name (the default when there is no
     * prefix), file:name, http:url, or ref:name or #bean:name to use a KeyStore bean from the registry. It is loaded
     * with the default key store type of the JVM.
     */
    public void setTrustStore(String trustStore) {
        this.trustStore = trustStore;
    }

    public String getTrustStorePassword() {
        return trustStorePassword;
    }

    /**
     * The password of the trust store (trustStore).
     */
    public void setTrustStorePassword(String trustStorePassword) {
        this.trustStorePassword = trustStorePassword;
    }

    public boolean isTrustAllCertificates() {
        return trustAllCertificates;
    }

    /**
     * Allows to trust all SSL certificates without performing certificate validation. This can be used in development
     * environment but may expose the system to security risks. Notice that if the trustAllCertificates option is set to
     * true then the trustStore/trustStorePassword options are not in use.
     */
    public void setTrustAllCertificates(boolean trustAllCertificates) {
        this.trustAllCertificates = trustAllCertificates;
    }

    public boolean isSelfSigned() {
        return selfSigned;
    }

    /**
     * Whether to generate a self-signed certificate for development use when no keystore is configured. This can be
     * used in development environment to easily enable HTTPS without providing a keystore. Do NOT use this in
     * production as the certificate is not trusted and is regenerated on each restart.
     */
    public void setSelfSigned(boolean selfSigned) {
        this.selfSigned = selfSigned;
    }

    public String getSelfSignedKeyType() {
        return selfSignedKeyType;
    }

    /**
     * The key algorithm to use when generating the self-signed certificate for development use (requires selfSigned to
     * be enabled). Supported values are EC (default, NIST P-256) and RSA (2048-bit).
     */
    public void setSelfSignedKeyType(String selfSignedKeyType) {
        this.selfSignedKeyType = selfSignedKeyType;
    }

    public String getKeyManagerAlgorithm() {
        return keyManagerAlgorithm;
    }

    /**
     * The algorithm of the KeyManagerFactory, such as PKIX or SunX509. When not set, the default of the JVM
     * (KeyManagerFactory.getDefaultAlgorithm()) is used. See
     * https://docs.oracle.com/en/java/javase/21/docs/specs/security/standard-names.html
     */
    public void setKeyManagerAlgorithm(String keyManagerAlgorithm) {
        this.keyManagerAlgorithm = keyManagerAlgorithm;
    }

    public String getKeyManagerProvider() {
        return keyManagerProvider;
    }

    /**
     * The name of the security provider used to create the KeyManagerFactory, one of
     * java.security.Security.getProviders(). When not set, the highest-priority provider that supports the key manager
     * algorithm is used.
     */
    public void setKeyManagerProvider(String keyManagerProvider) {
        this.keyManagerProvider = keyManagerProvider;
    }

    public String getSecureRandomAlgorithm() {
        return secureRandomAlgorithm;
    }

    /**
     * The algorithm of the SecureRandom that the SSLContext uses, such as DRBG or SHA1PRNG. When not set, the default
     * SecureRandom of the JVM is used. See
     * https://docs.oracle.com/en/java/javase/21/docs/specs/security/standard-names.html
     */
    public void setSecureRandomAlgorithm(String secureRandomAlgorithm) {
        this.secureRandomAlgorithm = secureRandomAlgorithm;
    }

    public String getSecureRandomProvider() {
        return secureRandomProvider;
    }

    /**
     * The name of the security provider used to create the SecureRandom, one of java.security.Security.getProviders(),
     * used together with secureRandomAlgorithm, which must be set too. When not set, the highest-priority provider that
     * supports the algorithm is used.
     */
    public void setSecureRandomProvider(String secureRandomProvider) {
        this.secureRandomProvider = secureRandomProvider;
    }

    public String getClientAuthentication() {
        return clientAuthentication;
    }

    /**
     * Whether a server that uses the global SSL configuration asks the client for a certificate: NONE (default) does
     * not ask, WANT asks but accepts a client without one, and REQUIRE rejects a client without a valid certificate.
     */
    public void setClientAuthentication(String clientAuthentication) {
        this.clientAuthentication = clientAuthentication;
    }

    public String getEndpointIdentificationAlgorithm() {
        return endpointIdentificationAlgorithm;
    }

    /**
     * The endpoint identification algorithm, such as HTTPS or LDAPS, that client sockets use to check that the
     * certificate of the server matches the host they connect to (host name verification). Unset by default, in which
     * case the TLS layer does not check the host name; components such as camel-http may still verify it on their own.
     * Connecting to an IP address fails the handshake unless the certificate lists that address. It is a client side
     * option, so it is enough to create the global SSL configuration without a key store, as trustStore is.
     */
    public void setEndpointIdentificationAlgorithm(String endpointIdentificationAlgorithm) {
        this.endpointIdentificationAlgorithm = endpointIdentificationAlgorithm;
    }

    /**
     * Whether to create the global SSL configuration of the CamelContext from the camel.ssl options. Components and the
     * embedded HTTP servers use it when their useGlobalSslContextParameters option is enabled. It needs keyStore,
     * selfSigned, trustStore, trustAllCertificates or endpointIdentificationAlgorithm; when none is set, a warning is
     * logged and no SSL configuration is created.
     */
    public SSLConfigurationProperties withEnabled(boolean enabled) {
        this.enabled = enabled;
        return this;
    }

    /**
     * The name of the security provider used to create the SSLContext, one of java.security.Security.getProviders().
     * When not set, the highest-priority provider that supports the secure socket protocol is used.
     */
    public SSLConfigurationProperties withProvider(String provider) {
        this.provider = provider;
        return this;
    }

    /**
     * The protocol for the secure sockets created by the SSLContext. See
     * https://docs.oracle.com/en/java/javase/21/docs/specs/security/standard-names.html
     */
    public SSLConfigurationProperties withSecureSocketProtocol(String secureSocketProtocol) {
        this.secureSocketProtocol = secureSocketProtocol;
        return this;
    }

    /**
     * An optional certificate alias to use. This is useful when the keystore has multiple certificates.
     */
    public SSLConfigurationProperties withCertAlias(String certAlias) {
        this.certAlias = certAlias;
        return this;
    }

    /**
     * Timeout in seconds to use for SSLContext. The default is 24 hours.
     */
    public SSLConfigurationProperties withSessionTimeoutCertAlias(int sessionTimeout) {
        this.sessionTimeout = sessionTimeout;
        return this;
    }

    /**
     * List of TLS/SSL cipher suite algorithm names. Multiple names can be separated by comma.
     */
    public SSLConfigurationProperties withCipherSuites(String cipherSuites) {
        this.cipherSuites = cipherSuites;
        return this;
    }

    /**
     * Regular expressions, separated by comma, of the TLS cipher suite names to enable. Not used when cipherSuites is
     * set.
     */
    public SSLConfigurationProperties withCipherSuitesInclude(String cipherSuitesInclude) {
        this.cipherSuitesInclude = cipherSuitesInclude;
        return this;
    }

    /**
     * Regular expressions, separated by comma, of the TLS cipher suite names to disable. Not used when cipherSuites is
     * set.
     */
    public SSLConfigurationProperties withCipherSuitesExclude(String cipherSuitesExclude) {
        this.cipherSuitesExclude = cipherSuitesExclude;
        return this;
    }

    /**
     * List of TLS/SSL named groups (key exchange groups). Multiple names can be separated by comma. Named groups
     * control which key exchange algorithms are available during the TLS handshake, including post-quantum hybrid
     * groups such as X25519MLKEM768.
     */
    public SSLConfigurationProperties withNamedGroups(String namedGroups) {
        this.namedGroups = namedGroups;
        return this;
    }

    /**
     * Regular expressions, separated by comma, of the TLS named groups to enable. Not used when namedGroups is set.
     */
    public SSLConfigurationProperties withNamedGroupsInclude(String namedGroupsInclude) {
        this.namedGroupsInclude = namedGroupsInclude;
        return this;
    }

    /**
     * Regular expressions, separated by comma, of the TLS named groups to disable. Not used when namedGroups is set.
     */
    public SSLConfigurationProperties withNamedGroupsExclude(String namedGroupsExclude) {
        this.namedGroupsExclude = namedGroupsExclude;
        return this;
    }

    /**
     * List of TLS/SSL signature schemes. Multiple names can be separated by comma. Signature schemes control which
     * signature algorithms are available during the TLS handshake, including post-quantum signature algorithms such as
     * ML-DSA.
     */
    public SSLConfigurationProperties withSignatureSchemes(String signatureSchemes) {
        this.signatureSchemes = signatureSchemes;
        return this;
    }

    /**
     * Regular expressions, separated by comma, of the TLS signature schemes to enable. Not used when signatureSchemes
     * is set.
     */
    public SSLConfigurationProperties withSignatureSchemesInclude(String signatureSchemesInclude) {
        this.signatureSchemesInclude = signatureSchemesInclude;
        return this;
    }

    /**
     * Regular expressions, separated by comma, of the TLS signature schemes to disable. Not used when signatureSchemes
     * is set.
     */
    public SSLConfigurationProperties withSignatureSchemesExclude(String signatureSchemesExclude) {
        this.signatureSchemesExclude = signatureSchemesExclude;
        return this;
    }

    /**
     * The key store with the private key and certificate of this application, as a resource: classpath:name (the
     * default when there is no prefix), file:name, http:url, or ref:name to use a KeyStore bean from the registry.
     */
    public SSLConfigurationProperties withKeyStore(String keyStore) {
        this.keyStore = keyStore;
        return this;
    }

    /**
     * The type of the key store, such as PKCS12 or JKS. When not set, the default type of the JVM
     * (KeyStore.getDefaultType(), PKCS12) is used. See
     * https://docs.oracle.com/en/java/javase/21/docs/specs/security/standard-names.html
     */
    public SSLConfigurationProperties withKeyStoreType(String keyStoreType) {
        this.keyStoreType = keyStoreType;
        return this;
    }

    /**
     * The name of the security provider used to create the KeyStore, one of java.security.Security.getProviders(). When
     * not set, the highest-priority provider that supports the key store type is used.
     */
    public SSLConfigurationProperties withKeyStoreProvider(String keyStoreProvider) {
        this.keyStoreProvider = keyStoreProvider;
        return this;
    }

    /**
     * The password of the key store (keyStore), also used as the password of its private key.
     */
    public SSLConfigurationProperties withKeystorePassword(String keystorePassword) {
        this.keystorePassword = keystorePassword;
        return this;
    }

    /**
     * The trust store with the trusted certificates, as a resource: classpath:name (the default when there is no
     * prefix), file:name, http:url, or ref:name or #bean:name to use a KeyStore bean from the registry. It is loaded
     * with the default key store type of the JVM.
     */
    public SSLConfigurationProperties withTrustStore(String trustStore) {
        this.trustStore = trustStore;
        return this;
    }

    /**
     * The password of the trust store (trustStore).
     */
    public SSLConfigurationProperties withTrustStorePassword(String trustStorePassword) {
        this.trustStorePassword = trustStorePassword;
        return this;
    }

    /**
     * Allows to trust all SSL certificates without performing certificate validation. This can be used in development
     * environment but may expose the system to security risks. Notice that if the trustAllCertificates option is set to
     * true then the trustStore/trustStorePassword options are not in use.
     */
    public SSLConfigurationProperties withTrustAllCertificates(boolean trustAllCertificates) {
        this.trustAllCertificates = trustAllCertificates;
        return this;
    }

    /**
     * Whether to generate a self-signed certificate for development use when no keystore is configured. This can be
     * used in development environment to easily enable HTTPS without providing a keystore. Do NOT use this in
     * production as the certificate is not trusted and is regenerated on each restart.
     */
    public SSLConfigurationProperties withSelfSigned(boolean selfSigned) {
        this.selfSigned = selfSigned;
        return this;
    }

    /**
     * The key algorithm to use when generating the self-signed certificate for development use (requires selfSigned to
     * be enabled). Supported values are EC (default, NIST P-256) and RSA (2048-bit).
     */
    public SSLConfigurationProperties withSelfSignedKeyType(String selfSignedKeyType) {
        this.selfSignedKeyType = selfSignedKeyType;
        return this;
    }

    /**
     * The algorithm of the KeyManagerFactory, such as PKIX or SunX509. When not set, the default of the JVM
     * (KeyManagerFactory.getDefaultAlgorithm()) is used. See
     * https://docs.oracle.com/en/java/javase/21/docs/specs/security/standard-names.html
     */
    public SSLConfigurationProperties withKeyManagerAlgorithm(String keyManagerAlgorithm) {
        this.keyManagerAlgorithm = keyManagerAlgorithm;
        return this;
    }

    /**
     * The name of the security provider used to create the KeyManagerFactory, one of
     * java.security.Security.getProviders(). When not set, the highest-priority provider that supports the key manager
     * algorithm is used.
     */
    public SSLConfigurationProperties withKeyManagerProvider(String keyManagerProvider) {
        this.keyManagerProvider = keyManagerProvider;
        return this;
    }

    /**
     * The algorithm of the SecureRandom that the SSLContext uses, such as DRBG or SHA1PRNG. When not set, the default
     * SecureRandom of the JVM is used. See
     * https://docs.oracle.com/en/java/javase/21/docs/specs/security/standard-names.html
     */
    public SSLConfigurationProperties withSecureRandomAlgorithm(String secureRandomAlgorithm) {
        this.secureRandomAlgorithm = secureRandomAlgorithm;
        return this;
    }

    /**
     * The name of the security provider used to create the SecureRandom, one of java.security.Security.getProviders(),
     * used together with secureRandomAlgorithm, which must be set too. When not set, the highest-priority provider that
     * supports the algorithm is used.
     */
    public SSLConfigurationProperties withSecureRandomProvider(String secureRandomProvider) {
        this.secureRandomProvider = secureRandomProvider;
        return this;
    }

    /**
     * Whether a server that uses the global SSL configuration asks the client for a certificate: NONE (default) does
     * not ask, WANT asks but accepts a client without one, and REQUIRE rejects a client without a valid certificate.
     */
    public SSLConfigurationProperties withClientAuthentication(String clientAuthentication) {
        this.clientAuthentication = clientAuthentication;
        return this;
    }

    /**
     * The endpoint identification algorithm, such as HTTPS or LDAPS, that client sockets use to check that the
     * certificate of the server matches the host they connect to (host name verification). Unset by default, in which
     * case the TLS layer does not check the host name; components such as camel-http may still verify it on their own.
     * Connecting to an IP address fails the handshake unless the certificate lists that address. It is a client side
     * option, so it is enough to create the global SSL configuration without a key store, as trustStore is.
     */
    public SSLConfigurationProperties withEndpointIdentificationAlgorithm(String endpointIdentificationAlgorithm) {
        this.endpointIdentificationAlgorithm = endpointIdentificationAlgorithm;
        return this;
    }

}
