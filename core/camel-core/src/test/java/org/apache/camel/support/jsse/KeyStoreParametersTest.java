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
package org.apache.camel.support.jsse;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchProviderException;
import java.security.UnrecoverableKeyException;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPrivateCrtKey;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.X509KeyManager;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.PropertiesFunction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

@Isolated("This test is regularly flaky")
public class KeyStoreParametersTest extends AbstractJsseParametersTest {

    protected KeyStoreParameters createMinimalKeyStoreParameters() {
        KeyStoreParameters ksp = new KeyStoreParameters();

        ksp.setResource("org/apache/camel/support/jsse/localhost.p12");
        ksp.setPassword("changeit");

        return ksp;
    }

    @Test
    public void testPropertyPlaceholders() throws Exception {

        CamelContext context = this.createPropertiesPlaceholderAwareContext();

        KeyStoreParameters ksp = new KeyStoreParameters();
        ksp.setCamelContext(context);

        ksp.setType("{{keyStoreParameters.type}}");
        ksp.setProvider("{{keyStoreParameters.provider}}");
        ksp.setResource("{{keyStoreParameters.resource}}");
        ksp.setPassword("{{keyStoreParameters.password}}");

        KeyStore ks = ksp.createKeyStore();
        assertNotNull(ks.getCertificate("localhost"));
    }

    private String base64KeyStore() throws IOException {
        try (InputStream is = getClass().getResourceAsStream("/org/apache/camel/support/jsse/localhost.p12")) {
            assertNotNull(is);
            return Base64.getEncoder().encodeToString(is.readAllBytes());
        }
    }

    @Test
    public void testBase64Resource() throws Exception {
        String encoded = base64KeyStore();

        KeyStoreParameters ksp = new KeyStoreParameters();
        ksp.setCamelContext(new DefaultCamelContext());
        ksp.setType(KeyStore.getDefaultType());
        ksp.setPassword("changeit");
        ksp.setResource("base64:" + encoded);

        KeyStore ks = ksp.createKeyStore();
        assertNotNull(ks.getCertificate("localhost"));
        // The resolved Base64 value is not retained by KeyStoreParameters or exposed by toString().
        assertFalse(ksp.toString().contains(encoded));
        assertTrue(ksp.toString().contains("base64:********"));
    }

    @Test
    public void testBase64ResourceSupportsJksAndPkcs12() throws Exception {
        KeyStore fixture = loadPemFixtureKeyStore();
        char[] password = "changeit".toCharArray();

        for (String type : new String[] { "JKS", "PKCS12" }) {
            KeyStore source = KeyStore.getInstance(type);
            source.load(null, password);
            source.setKeyEntry("localhost", fixture.getKey(PemKeyStoreParser.KEY_ALIAS, password), password,
                    fixture.getCertificateChain(PemKeyStoreParser.KEY_ALIAS));

            ByteArrayOutputStream output = new ByteArrayOutputStream();
            source.store(output, password);
            String encoded = Base64.getEncoder().encodeToString(output.toByteArray());

            KeyStoreParameters parameters = new KeyStoreParameters();
            parameters.setCamelContext(new DefaultCamelContext());
            parameters.setType(type);
            parameters.setPassword("changeit");
            parameters.setResource("base64:" + encoded);

            KeyStore loaded = parameters.createKeyStore();
            assertTrue(loaded.isKeyEntry("localhost"), type + " must retain the private-key entry");
            assertNotNull(loaded.getKey("localhost", password), type + " must load the private key");
            assertNotNull(loaded.getCertificate("localhost"), type + " must load the certificate");
            assertFalse(parameters.toString().contains(encoded), type + " material must not appear in diagnostics");
        }
    }

    @Test
    public void testBase64ResourceFromPropertyPlaceholder() throws Exception {
        Properties properties = new Properties();
        properties.setProperty("keyStoreParameters.resourceBase64", base64KeyStore());
        CamelContext context = createPropertiesPlaceholderAwareContext(properties);

        KeyStoreParameters ksp = new KeyStoreParameters();
        ksp.setCamelContext(context);
        ksp.setType(KeyStore.getDefaultType());
        ksp.setPassword("changeit");
        ksp.setResource("base64:{{keyStoreParameters.resourceBase64}}");

        KeyStore ks = ksp.createKeyStore();
        assertNotNull(ks.getCertificate("localhost"));
        assertFalse(ksp.toString().contains(properties.getProperty("keyStoreParameters.resourceBase64")));
    }

    @Test
    public void testInvalidBase64ResourceDoesNotExposeValue() throws Exception {
        KeyStoreParameters ksp = new KeyStoreParameters();
        ksp.setResource("base64:not-valid-base64!");

        try {
            ksp.createKeyStore();
            fail("Expected invalid Base64 content to fail");
        } catch (IOException e) {
            assertFalse(e.getMessage().contains("not-valid-base64"));
        }
    }

    private KeyStore loadPemFixtureKeyStore() throws Exception {
        String pem;
        try (InputStream input = getClass().getResourceAsStream(
                "/org/apache/camel/support/jsse/pem-test-identity.pem")) {
            assertNotNull(input);
            pem = new String(input.readAllBytes(), StandardCharsets.US_ASCII);
        }

        KeyStoreParameters parameters = new KeyStoreParameters();
        parameters.setCamelContext(new DefaultCamelContext());
        parameters.setType("PKCS12");
        parameters.setPassword("changeit");
        parameters.setResource("pem:" + pem);
        return parameters.createKeyStore();
    }

    private String pemBlock(String type, byte[] content) {
        String encoded = Base64.getMimeEncoder(64, new byte[] { '\n' }).encodeToString(content);
        return "-----BEGIN " + type + "-----\n" + encoded + "\n-----END " + type + "-----\n";
    }

    private String pemIdentity() throws Exception {
        KeyStore fixture = loadPemFixtureKeyStore();
        Key key = fixture.getKey(PemKeyStoreParser.KEY_ALIAS, "changeit".toCharArray());
        assertNotNull(key);
        return pemIdentity(fixture, "PRIVATE KEY", key.getEncoded());
    }

    private String pemIdentity(KeyStore fixture, String keyBlockType, byte[] encodedKey) throws Exception {
        StringBuilder pem = new StringBuilder(pemBlock(keyBlockType, encodedKey));
        Certificate[] chain = fixture.getCertificateChain(PemKeyStoreParser.KEY_ALIAS);
        assertNotNull(chain);
        for (Certificate certificate : chain) {
            pem.append(pemBlock("CERTIFICATE", certificate.getEncoded()));
        }
        return pem.toString();
    }

    private byte[] rsaPkcs1(RSAPrivateCrtKey key) {
        return derSequence(
                derInteger(BigInteger.ZERO), derInteger(key.getModulus()), derInteger(key.getPublicExponent()),
                derInteger(key.getPrivateExponent()), derInteger(key.getPrimeP()), derInteger(key.getPrimeQ()),
                derInteger(key.getPrimeExponentP()), derInteger(key.getPrimeExponentQ()),
                derInteger(key.getCrtCoefficient()));
    }

    private byte[] derInteger(BigInteger value) {
        return derValue(0x02, value.toByteArray());
    }

    private byte[] derSequence(byte[]... values) {
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        for (byte[] value : values) {
            content.writeBytes(value);
        }
        return derValue(0x30, content.toByteArray());
    }

    private byte[] derValue(int tag, byte[] value) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        output.write(tag);
        int length = value.length;
        if (length < 128) {
            output.write(length);
        } else {
            int count = 0;
            for (int remaining = length; remaining != 0; remaining >>>= 8) {
                count++;
            }
            output.write(0x80 | count);
            for (int shift = (count - 1) * 8; shift >= 0; shift -= 8) {
                output.write((length >>> shift) & 0xff);
            }
        }
        output.writeBytes(value);
        return output.toByteArray();
    }

    @Test
    public void testPemResourceWithPrivateKeyAndCertificateChain() throws Exception {
        String pem = pemIdentity();
        KeyStoreParameters parameters = new KeyStoreParameters();
        parameters.setCamelContext(new DefaultCamelContext());
        parameters.setType("PKCS12");
        parameters.setPassword("changeit");
        parameters.setResource("pem:" + pem);

        KeyStore keyStore = parameters.createKeyStore();
        assertTrue(keyStore.isKeyEntry(PemKeyStoreParser.KEY_ALIAS));
        assertNotNull(keyStore.getCertificate(PemKeyStoreParser.KEY_ALIAS));
        assertNotNull(keyStore.getKey(PemKeyStoreParser.KEY_ALIAS, "changeit".toCharArray()));
        assertFalse(parameters.toString().contains(pem));
        assertTrue(parameters.toString().contains("pem:********"));
    }

    @Test
    public void testPemCertificateChainIsPreservedAndPresentedDuringTlsHandshake() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        String identityPem = readTestPem("mtls-intermediate-chain-identity.pem");

        // Verify that KeyStoreParameters preserves the leaf/intermediate chain.
        KeyStoreParameters identityStore = new KeyStoreParameters();
        identityStore.setCamelContext(context);
        identityStore.setType("PKCS12");
        identityStore.setPassword("keystore-password");
        identityStore.setResource("pem:" + identityPem);

        KeyStore loadedIdentity = identityStore.createKeyStore();
        Certificate[] configuredChain = loadedIdentity.getCertificateChain(PemKeyStoreParser.KEY_ALIAS);

        assertNotNull(configuredChain);
        assertEquals(2, configuredChain.length,
                "The key entry must contain leaf and intermediate certificates");

        assertEquals(
                BigInteger.valueOf(0x1003),
                ((X509Certificate) configuredChain[0]).getSerialNumber(),
                "The leaf certificate must be first");

        assertEquals(
                BigInteger.valueOf(0x1002),
                ((X509Certificate) configuredChain[1]).getSerialNumber(),
                "The intermediate certificate must be second");

        // Trust the root CA and retain the existing client test certificates.
        String trustPem = readTestPem("mtls-trust.pem") + readTestPem("mtls-root-ca.pem");

        Map<String, String> vaultSecrets = new HashMap<>();
        vaultSecrets.put("client-identity", fixtureAsBase64("mtls-identity-one.pem"));
        vaultSecrets.put(
                "server-identity",
                Base64.getEncoder().encodeToString(
                        identityPem.getBytes(StandardCharsets.UTF_8)));
        vaultSecrets.put(
                "trust",
                Base64.getEncoder().encodeToString(
                        trustPem.getBytes(StandardCharsets.UTF_8)));

        context.getPropertiesComponent().addPropertiesFunction(
                new InMemoryVaultPropertiesFunction(vaultSecrets));

        SSLContext clientContext = mutualTlsContext(
                context, "{{vault:client-identity}}", "{{vault:trust}}");

        SSLContext serverContext = mutualTlsContext(
                context, "{{vault:server-identity}}", "{{vault:trust}}");

        // The handshake verifies trust to the root CA and proves that the
        // intermediate certificate is actually presented by the TLS server.
        X509Certificate[] peerChain = completeMutualTlsHandshakeAndGetServerChain(serverContext, clientContext);

        assertEquals(2, peerChain.length,
                "The TLS peer must receive leaf and intermediate certificates");

        assertEquals(
                BigInteger.valueOf(0x1003),
                peerChain[0].getSerialNumber(),
                "The TLS peer must receive the leaf certificate first");

        assertEquals(
                BigInteger.valueOf(0x1002),
                peerChain[1].getSerialNumber(),
                "The TLS peer must receive the intermediate certificate second");
    }

    @Test
    public void testPemCertificateOnlyCreatesTrustStore() throws Exception {
        KeyStore fixture = loadPemFixtureKeyStore();
        Certificate certificate = fixture.getCertificate(PemKeyStoreParser.KEY_ALIAS);
        String pem = pemBlock("CERTIFICATE", certificate.getEncoded());

        KeyStoreParameters parameters = new KeyStoreParameters();
        parameters.setCamelContext(new DefaultCamelContext());
        parameters.setType("PKCS12");
        parameters.setPassword("changeit");
        parameters.setResource("pem:" + pem);

        KeyStore trustStore = parameters.createKeyStore();
        assertTrue(trustStore.isCertificateEntry("certificate-1"));
        assertNotNull(trustStore.getCertificate("certificate-1"));
    }

    @Test
    public void testPemResourceFromPropertyPlaceholder() throws Exception {
        Properties properties = new Properties();
        properties.setProperty("keyStoreParameters.pemMaterial", pemIdentity());
        CamelContext context = createPropertiesPlaceholderAwareContext(properties);

        KeyStoreParameters parameters = new KeyStoreParameters();
        parameters.setCamelContext(context);
        parameters.setType("PKCS12");
        parameters.setPassword("changeit");
        parameters.setResource("pem:{{keyStoreParameters.pemMaterial}}");

        KeyStore keyStore = parameters.createKeyStore();
        assertTrue(keyStore.isKeyEntry(PemKeyStoreParser.KEY_ALIAS));
        assertFalse(parameters.toString().contains(properties.getProperty("keyStoreParameters.pemMaterial")));
    }

    private String encryptedPkcs8Identity() throws IOException {
        try (InputStream input = getClass().getResourceAsStream(
                "/org/apache/camel/support/jsse/encrypted-pkcs8-identity.pem")) {
            assertNotNull(input);
            return new String(input.readAllBytes(), StandardCharsets.US_ASCII);
        }
    }

    @Test
    public void testPemEncryptedPkcs8PrivateKey() throws Exception {
        String pem = encryptedPkcs8Identity();
        KeyStoreParameters parameters = new KeyStoreParameters();
        parameters.setCamelContext(new DefaultCamelContext());
        parameters.setType("PKCS12");
        parameters.setPassword("changeit");
        parameters.setResource("pem:" + pem);

        KeyStore loaded = parameters.createKeyStore();
        assertTrue(loaded.isKeyEntry(PemKeyStoreParser.KEY_ALIAS));
        assertNotNull(loaded.getKey(PemKeyStoreParser.KEY_ALIAS, "changeit".toCharArray()));
        assertFalse(parameters.toString().contains(pem));
    }

    @Test
    public void testPemEncryptedPkcs8RequiresPassword() throws Exception {
        String pem = encryptedPkcs8Identity();
        KeyStoreParameters parameters = new KeyStoreParameters();
        parameters.setType("PKCS12");
        parameters.setResource("pem:" + pem);

        try {
            parameters.createKeyStore();
            fail("Expected encrypted PKCS#8 PEM without a password to fail");
        } catch (GeneralSecurityException e) {
            assertTrue(e.getMessage().contains("key password"), e.getMessage());
            assertFalse(e.getMessage().contains(pem));
        }
    }

    @Test
    public void testPemResourceWithPkcs1RsaPrivateKey() throws Exception {
        KeyStore fixture = loadPemFixtureKeyStore();
        RSAPrivateCrtKey key = (RSAPrivateCrtKey) fixture.getKey(PemKeyStoreParser.KEY_ALIAS, "changeit".toCharArray());
        String pem = pemIdentity(fixture, "RSA PRIVATE KEY", rsaPkcs1(key));
        KeyStoreParameters parameters = new KeyStoreParameters();
        parameters.setCamelContext(new DefaultCamelContext());
        parameters.setType("PKCS12");
        parameters.setPassword("changeit");
        parameters.setResource("pem:" + pem);

        KeyStore loaded = parameters.createKeyStore();
        assertTrue(loaded.isKeyEntry(PemKeyStoreParser.KEY_ALIAS));
        assertNotNull(loaded.getKey(PemKeyStoreParser.KEY_ALIAS, "changeit".toCharArray()));
    }

    @Test
    public void testPemResourceWithSec1EcPrivateKey() throws Exception {
        String pem;
        try (InputStream input = getClass().getResourceAsStream("/org/apache/camel/support/jsse/ec-sec1-identity.pem")) {
            assertNotNull(input);
            pem = new String(input.readAllBytes(), StandardCharsets.US_ASCII);
        }
        KeyStoreParameters parameters = new KeyStoreParameters();
        parameters.setCamelContext(new DefaultCamelContext());
        parameters.setType("PKCS12");
        parameters.setPassword("changeit");
        parameters.setResource("pem:" + pem);

        KeyStore loaded = parameters.createKeyStore();
        assertTrue(loaded.isKeyEntry(PemKeyStoreParser.KEY_ALIAS));
        assertNotNull(loaded.getKey(PemKeyStoreParser.KEY_ALIAS, "changeit".toCharArray()));
    }

    @Test
    public void testPemPrivateKeyRequiresCertificate() throws Exception {
        KeyStore fixture = loadPemFixtureKeyStore();
        Key key = fixture.getKey(PemKeyStoreParser.KEY_ALIAS, "changeit".toCharArray());
        String pem = pemBlock("PRIVATE KEY", key.getEncoded());

        KeyStoreParameters parameters = new KeyStoreParameters();
        parameters.setType("PKCS12");
        parameters.setPassword("changeit");
        parameters.setResource("pem:" + pem);

        try {
            parameters.createKeyStore();
            fail("Expected PEM private key without certificate to fail");
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("certificate"));
            assertFalse(e.getMessage().contains(pem));
        }
    }

    @Test
    public void testPemPrivateKeyMustMatchLeafCertificate() throws Exception {
        KeyStore fixture = loadPemFixtureKeyStore();
        Key key = fixture.getKey(PemKeyStoreParser.KEY_ALIAS, "changeit".toCharArray());
        String pem = pemBlock("PRIVATE KEY", key.getEncoded()) + mismatchedCertificate();

        KeyStoreParameters parameters = new KeyStoreParameters();
        parameters.setType("PKCS12");
        parameters.setPassword("changeit");
        parameters.setResource("pem:" + pem);

        try {
            parameters.createKeyStore();
            fail("Expected a private key that does not match the leaf certificate to be rejected");
        } catch (GeneralSecurityException e) {
            assertTrue(e.getMessage().contains("does not match"));
            assertFalse(e.getMessage().contains(pem));
        }
    }

    @Test
    public void testPemCertificateChainMustBeOrderedLeafToIssuer() throws Exception {
        String pem = pemIdentity() + mismatchedCertificate();
        KeyStoreParameters parameters = new KeyStoreParameters();
        parameters.setType("PKCS12");
        parameters.setPassword("changeit");
        parameters.setResource("pem:" + pem);

        try {
            parameters.createKeyStore();
            fail("Expected an incorrectly ordered PEM certificate chain to be rejected");
        } catch (GeneralSecurityException e) {
            assertTrue(e.getMessage().contains("not ordered"));
            assertFalse(e.getMessage().contains(pem));
        }
    }

    private String mismatchedCertificate() throws IOException {
        try (InputStream input = getClass().getResourceAsStream(
                "/org/apache/camel/support/jsse/mismatched-certificate.pem")) {
            assertNotNull(input);
            return new String(input.readAllBytes(), StandardCharsets.US_ASCII);
        }
    }

    @Test
    public void testPemBase64ResourceFromPropertyPlaceholder() throws Exception {
        String pem = pemIdentity();
        String encoded = Base64.getEncoder().encodeToString(pem.getBytes(StandardCharsets.UTF_8));
        Properties properties = new Properties();
        properties.setProperty("vault.pem", encoded);
        CamelContext context = createPropertiesPlaceholderAwareContext(properties);

        KeyStoreParameters parameters = new KeyStoreParameters();
        parameters.setCamelContext(context);
        parameters.setType("JKS");
        parameters.setPassword("store-password");
        parameters.setResource("pem-base64:{{vault.pem}}");

        KeyStore loaded = parameters.createKeyStore();
        assertTrue(loaded.isKeyEntry(PemKeyStoreParser.KEY_ALIAS));
        assertNotNull(loaded.getKey(PemKeyStoreParser.KEY_ALIAS, "store-password".toCharArray()));
        assertFalse(parameters.toString().contains(encoded));
        assertTrue(parameters.toString().contains("pem-base64:********"));
    }

    @Test
    public void testEmptyKeyPasswordOverridesKeystorePasswordFallback() throws Exception {
        KeyStore fixture = loadPemFixtureKeyStore();
        char[] fixturePassword = "changeit".toCharArray();

        Key fixtureKey = fixture.getKey(PemKeyStoreParser.KEY_ALIAS, fixturePassword);
        Certificate[] certificateChain = fixture.getCertificateChain(PemKeyStoreParser.KEY_ALIAS);

        assertNotNull(fixtureKey);
        assertNotNull(certificateChain);

        String storePassword = "store-password";
        char[] storePasswordChars = storePassword.toCharArray();

        for (String type : new String[] { "JKS", "PKCS12" }) {
            // The store has its own password, but the private-key entry has an empty password.
            KeyStore source = KeyStore.getInstance(type);
            source.load(null, storePasswordChars);
            source.setKeyEntry("server", fixtureKey, new char[0], certificateChain);

            ByteArrayOutputStream output = new ByteArrayOutputStream();
            source.store(output, storePasswordChars);

            KeyStoreParameters parameters = new KeyStoreParameters();
            parameters.setType(type);
            parameters.setPassword(storePassword);
            parameters.setResource(
                    "base64:" + Base64.getEncoder().encodeToString(output.toByteArray()));

            KeyManagersParameters keyManagersParameters = new KeyManagersParameters();
            keyManagersParameters.setKeyStore(parameters);

            // Without an explicit keyPassword, the store-password fallback is used.
            try {
                keyManagersParameters.createKeyManagers();
                fail(type + " must not recover an empty-password key using the store password");
            } catch (UnrecoverableKeyException expected) {
                // Expected: the key entry is protected with an empty password.
            }

            // An explicit empty keyPassword must override the store-password fallback.
            keyManagersParameters.setKeyPassword("");
            KeyManager[] managers = keyManagersParameters.createKeyManagers();

            assertEquals(1, managers.length);
            assertTrue(managers[0] instanceof X509KeyManager);
            assertNotNull(
                    ((X509KeyManager) managers[0]).getPrivateKey("server"),
                    type + " must recover the private key with an explicit empty keyPassword");
        }
    }

    @Test
    public void testPemEncryptedPrivateKeyPasswordIsIndependentFromStorePassword() throws Exception {
        KeyStoreParameters store = new KeyStoreParameters();
        DefaultCamelContext context = new DefaultCamelContext();
        store.setCamelContext(context);
        store.setType("JKS");
        store.setPassword("different-store-password");
        store.setResource("pem:" + encryptedPkcs8Identity());

        KeyManagersParameters keyManagers = new KeyManagersParameters();
        keyManagers.setCamelContext(context);
        keyManagers.setKeyStore(store);
        keyManagers.setKeyPassword("changeit");

        assertTrue(keyManagers.createKeyManagers().length > 0,
                "KeyManagersParameters.keyPassword must decrypt and protect the PEM key independently");
        KeyStore loaded = store.createKeyStore("changeit".toCharArray());
        assertNotNull(loaded.getKey(PemKeyStoreParser.KEY_ALIAS, "changeit".toCharArray()));
    }

    private String readTestPem(String name) throws IOException {
        try (InputStream input = getClass().getResourceAsStream("/org/apache/camel/support/jsse/" + name)) {
            assertNotNull(input, "missing PEM fixture " + name);
            return new String(input.readAllBytes(), StandardCharsets.US_ASCII);
        }
    }

    @Test
    public void testPemCertificateOnlyLoadsExpiredTrustCertificate() throws Exception {
        KeyStoreParameters parameters = new KeyStoreParameters();
        parameters.setType("JKS");
        parameters.setResource("pem:" + readTestPem("expired-trust-certificate.pem"));
        KeyStore keyStore = parameters.createKeyStore();
        assertTrue(keyStore.containsAlias("certificate-1"));
    }

    @Test
    public void testPemCertificateOnlyLoadsNotYetValidTrustCertificate() throws Exception {
        KeyStoreParameters parameters = new KeyStoreParameters();
        parameters.setType("JKS");
        parameters.setResource("pem:" + readTestPem("not-yet-valid-trust-certificate.pem"));
        KeyStore keyStore = parameters.createKeyStore();
        assertTrue(keyStore.containsAlias("certificate-1"));
    }

    private String fixtureAsBase64(String name) throws IOException {
        try (InputStream input = getClass().getResourceAsStream("/org/apache/camel/support/jsse/" + name)) {
            assertNotNull(input, "missing PEM fixture " + name);
            return Base64.getEncoder().encodeToString(input.readAllBytes());
        }
    }

    private SSLContext mutualTlsContext(CamelContext context, String identityPlaceholder, String trustPlaceholder)
            throws Exception {
        KeyStoreParameters identityStore = new KeyStoreParameters();
        identityStore.setType("JKS");
        identityStore.setPassword("keystore-password");
        identityStore.setResource("pem-base64:" + identityPlaceholder);

        KeyManagersParameters keyManagers = new KeyManagersParameters();
        keyManagers.setKeyStore(identityStore);
        keyManagers.setKeyPassword("private-key-password");

        KeyStoreParameters trustStore = new KeyStoreParameters();
        trustStore.setType("JKS");
        trustStore.setPassword("truststore-password");
        trustStore.setResource("pem-base64:" + trustPlaceholder);

        TrustManagersParameters trustManagers = new TrustManagersParameters();
        trustManagers.setKeyStore(trustStore);

        SSLContextParameters parameters = new SSLContextParameters();
        parameters.setSecureSocketProtocol("TLS");
        parameters.setKeyManagers(keyManagers);
        parameters.setTrustManagers(trustManagers);
        return parameters.createSSLContext(context);
    }

    private X509Certificate[] completeMutualTlsHandshakeAndGetServerChain(
            SSLContext serverContext, SSLContext clientContext)
            throws Exception {
        try (SSLServerSocket server = (SSLServerSocket) serverContext
                .getServerSocketFactory().createServerSocket(0)) {
            server.setNeedClientAuth(true);
            server.setSoTimeout(10000);

            ExecutorService executor = Executors.newSingleThreadExecutor();
            try {
                Future<Boolean> accepted = executor.submit(() -> {
                    try (SSLSocket socket = (SSLSocket) server.accept()) {
                        socket.setSoTimeout(10000);
                        socket.startHandshake();
                        return socket.getSession().getPeerCertificates().length > 0;
                    }
                });

                X509Certificate[] peerChain;
                try (SSLSocket client = (SSLSocket) clientContext.getSocketFactory()
                        .createSocket("localhost", server.getLocalPort())) {
                    client.setSoTimeout(10000);
                    client.startHandshake();

                    Certificate[] peerCertificates = client.getSession().getPeerCertificates();
                    peerChain = new X509Certificate[peerCertificates.length];

                    for (int i = 0; i < peerCertificates.length; i++) {
                        peerChain[i] = (X509Certificate) peerCertificates[i];
                    }
                }

                assertTrue(
                        accepted.get(10, TimeUnit.SECONDS),
                        "the server must authenticate the mTLS client");

                return peerChain;
            } finally {
                executor.shutdownNow();
                assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
            }
        }
    }

    private BigInteger completeMutualTlsHandshake(SSLContext serverContext, SSLContext clientContext)
            throws Exception {
        X509Certificate[] serverChain = completeMutualTlsHandshakeAndGetServerChain(
                serverContext, clientContext);
        return serverChain[0].getSerialNumber();
    }

    @Test
    public void testVaultResolvedPemMaterialCompletesMtlsAndRotatedMaterialIsUsedForNextConnection() throws Exception {
        Map<String, String> vaultSecrets = new HashMap<>();
        String identityOne = fixtureAsBase64("mtls-identity-one.pem");
        vaultSecrets.put("client-identity", identityOne);
        vaultSecrets.put("server-identity", identityOne);
        vaultSecrets.put("trust", fixtureAsBase64("mtls-trust.pem"));

        DefaultCamelContext context = new DefaultCamelContext();
        context.getPropertiesComponent().addPropertiesFunction(new InMemoryVaultPropertiesFunction(vaultSecrets));

        SSLContext client = mutualTlsContext(context, "{{vault:client-identity}}", "{{vault:trust}}");
        SSLContext serverBeforeRotation = mutualTlsContext(context, "{{vault:server-identity}}", "{{vault:trust}}");
        assertEquals(BigInteger.valueOf(101),
                completeMutualTlsHandshake(serverBeforeRotation, client),
                "the initial Vault-resolved server certificate must be presented "
                                                                          + "in a mutually authenticated handshake");

        // The next SSLContext must use the rotated PEM for the next connection.
        vaultSecrets.put("server-identity", fixtureAsBase64("mtls-identity-two.pem"));
        SSLContext serverAfterRotation = mutualTlsContext(context, "{{vault:server-identity}}", "{{vault:trust}}");
        assertEquals(BigInteger.valueOf(202),
                completeMutualTlsHandshake(serverAfterRotation, client),
                "the next connection must present the rotated Vault certificate");
    }

    @Test
    public void testValidParameters() throws GeneralSecurityException, IOException, URISyntaxException {
        KeyStoreParameters ksp = this.createMinimalKeyStoreParameters();
        ksp.setCamelContext(new DefaultCamelContext());

        KeyStore ks = ksp.createKeyStore();
        assertNotNull(ks.getCertificate("localhost"));

        URL resourceUrl = this.getClass().getResource("/org/apache/camel/support/jsse/localhost.p12");
        ksp.setResource(resourceUrl.toExternalForm());
        ks = ksp.createKeyStore();
        assertNotNull(ks.getCertificate("localhost"));

        resourceUrl = this.getClass().getResource("/org/apache/camel/support/jsse/localhost.p12");
        File file = new File(resourceUrl.toURI());
        ksp.setResource("file:" + file.getAbsolutePath());
        ks = ksp.createKeyStore();
        assertNotNull(ks.getCertificate("localhost"));
    }

    @Test
    public void testExplicitType() throws Exception {
        KeyStoreParameters ksp = this.createMinimalKeyStoreParameters();
        ksp.setCamelContext(new DefaultCamelContext());
        ksp.setType("jks");

        KeyStore ks = ksp.createKeyStore();
        assertNotNull(ks.getCertificate("localhost"));
    }

    @Test
    public void testExplicitProvider() throws Exception {
        KeyStoreParameters ksp = this.createMinimalKeyStoreParameters();
        ksp.setCamelContext(new DefaultCamelContext());
        ksp.setProvider(ksp.createKeyStore().getProvider().getName());

        KeyStore ks = ksp.createKeyStore();
        assertNotNull(ks.getCertificate("localhost"));
    }

    @Test
    public void testExplicitInvalidProvider() throws Exception {
        KeyStoreParameters ksp = this.createMinimalKeyStoreParameters();
        ksp.setProvider("sdfdsfgfdsgdsfg");

        try {
            ksp.createKeyStore();
            fail();
        } catch (NoSuchProviderException e) {
            // expected
        }
    }

    @Test
    public void testExplicitInvalidType() throws Exception {
        KeyStoreParameters ksp = this.createMinimalKeyStoreParameters();
        ksp.setType("1234");

        try {
            ksp.createKeyStore();
            fail();
        } catch (KeyStoreException e) {
            // expected
        }
    }

    @Test
    public void testIncorrectPassword() throws Exception {
        KeyStoreParameters ksp = this.createMinimalKeyStoreParameters();
        ksp.setCamelContext(new DefaultCamelContext());
        ksp.setPassword("");

        try {
            ksp.createKeyStore();
            fail();
        } catch (IOException e) {
            // expected
        }
    }

    @Test
    public void testIncorrectResource() throws Exception {
        KeyStoreParameters ksp = this.createMinimalKeyStoreParameters();
        ksp.setCamelContext(new DefaultCamelContext());
        ksp.setResource("");

        try {
            ksp.createKeyStore();
            fail();
        } catch (IOException e) {
            // expected
        }
    }

    /**
     * An in-memory stand-in for a Vault properties function. The test deliberately avoids a Vault server because this
     * test exercises placeholder resolution and the TLS material consumed by KeyStoreParameters.
     */
    private static final class InMemoryVaultPropertiesFunction implements PropertiesFunction {

        private final Map<String, String> secrets;

        private InMemoryVaultPropertiesFunction(Map<String, String> secrets) {
            this.secrets = secrets;
        }

        @Override
        public String getName() {
            return "vault";
        }

        @Override
        public String apply(String remainder) {
            return secrets.get(remainder);
        }

        @Override
        public boolean isSensitive() {
            return true;
        }
    }

}
