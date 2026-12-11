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
import java.net.URISyntaxException;
import java.net.URL;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchProviderException;
import java.security.cert.Certificate;
import java.util.Base64;
import java.util.Properties;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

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
            source.setKeyEntry("localhost", fixture.getKey("localhost", password), password,
                    fixture.getCertificateChain("localhost"));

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
        KeyStoreParameters parameters = createMinimalKeyStoreParameters();
        parameters.setType("PKCS12");
        parameters.setCamelContext(new DefaultCamelContext());
        return parameters.createKeyStore();
    }

    private String pemBlock(String type, byte[] content) {
        String encoded = Base64.getMimeEncoder(64, new byte[] { '\n' }).encodeToString(content);
        return "-----BEGIN " + type + "-----\n" + encoded + "\n-----END " + type + "-----\n";
    }

    private String pemIdentity() throws Exception {
        KeyStore fixture = loadPemFixtureKeyStore();
        Key key = fixture.getKey("localhost", "changeit".toCharArray());
        assertNotNull(key);
        StringBuilder pem = new StringBuilder(pemBlock("PRIVATE KEY", key.getEncoded()));
        Certificate[] chain = fixture.getCertificateChain("localhost");
        assertNotNull(chain);
        for (Certificate certificate : chain) {
            pem.append(pemBlock("CERTIFICATE", certificate.getEncoded()));
        }
        return pem.toString();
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
    public void testPemCertificateOnlyCreatesTrustStore() throws Exception {
        KeyStore fixture = loadPemFixtureKeyStore();
        Certificate certificate = fixture.getCertificate("localhost");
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

    @Test
    public void testPemPrivateKeyRequiresCertificate() throws Exception {
        KeyStore fixture = loadPemFixtureKeyStore();
        Key key = fixture.getKey("localhost", "changeit".toCharArray());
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
        Key key = fixture.getKey("localhost", "changeit".toCharArray());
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
            return new String(input.readAllBytes(), java.nio.charset.StandardCharsets.US_ASCII);
        }
    }

    @Test
    public void testEncryptedPemPrivateKeyIsRejectedWithoutExposingContent() throws Exception {
        String pem = "-----BEGIN ENCRYPTED PRIVATE KEY-----\nYWJjZA==\n-----END ENCRYPTED PRIVATE KEY-----\n"
                     + pemBlock("CERTIFICATE", loadPemFixtureKeyStore().getCertificate("localhost").getEncoded());
        KeyStoreParameters parameters = new KeyStoreParameters();
        parameters.setType("PKCS12");
        parameters.setPassword("changeit");
        parameters.setResource("pem:" + pem);

        try {
            parameters.createKeyStore();
            fail("Expected encrypted PEM private key to be rejected");
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("Encrypted PKCS#8"));
            assertFalse(e.getMessage().contains("YWJjZA=="));
        }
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
}
