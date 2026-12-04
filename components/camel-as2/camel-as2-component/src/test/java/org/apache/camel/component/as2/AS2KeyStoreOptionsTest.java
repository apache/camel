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
package org.apache.camel.component.as2;

import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.Date;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.camel.CamelContext;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.as2.api.entity.MultipartSignedEntity;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.Registry;
import org.apache.camel.support.jsse.KeyManagersParameters;
import org.apache.camel.support.jsse.KeyStoreParameters;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.jsse.TrustManagersParameters;
import org.apache.camel.test.AvailablePortFinder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The keys and certificates of an AS2 endpoint configured with text options only (keystore, truststore and PEM files),
 * as in YAML, XML or properties, and the sslContextParameters of the endpoint and of the component (CAMEL-21863).
 */
public class AS2KeyStoreOptionsTest extends CamelTestSupport {

    private static final String EDI_MESSAGE
            = "UNB+UNOA:1+005435656:1+006415160:1+060515:1434+00000000000778'UNZ+1+00000000000778'";
    private static final String PASSWORD = "changeit";
    private static final AtomicLong SERIAL = new AtomicLong();

    @TempDir
    static Path dir;

    @RegisterExtension
    static AvailablePortFinder.Port port = AvailablePortFinder.find();
    @RegisterExtension
    static AvailablePortFinder.Port tlsPort = AvailablePortFinder.find();

    private static KeyPair clientKeys;
    private static X509Certificate clientCert;
    private static KeyPair serverKeys;
    private static X509Certificate serverCert;
    private static KeyPair otherKeys;
    private static X509Certificate otherCert;

    @BeforeAll
    public static void createKeysAndCertificates() throws Exception {
        clientKeys = keyPair();
        clientCert = certificate(clientKeys, "CN=client");
        serverKeys = keyPair();
        serverCert = certificate(serverKeys, "CN=localhost");
        otherKeys = keyPair();
        otherCert = certificate(otherKeys, "CN=other");

        // the own keys of each party
        KeyStore client = emptyStore("PKCS12");
        client.setKeyEntry("client", clientKeys.getPrivate(), PASSWORD.toCharArray(), new Certificate[] { clientCert });
        save(client, "client-keys.p12", PASSWORD);
        KeyStore server = emptyStore("PKCS12");
        server.setKeyEntry("server", serverKeys.getPrivate(), PASSWORD.toCharArray(), new Certificate[] { serverCert });
        save(server, "server-keys.p12", PASSWORD);

        // a JKS keystore whose key entries have their own password
        KeyStore jks = emptyStore("JKS");
        jks.setKeyEntry("sign", clientKeys.getPrivate(), "signpass".toCharArray(), new Certificate[] { clientCert });
        jks.setKeyEntry("decrypt", otherKeys.getPrivate(), "signpass".toCharArray(), new Certificate[] { otherCert });
        save(jks, "keys.jks", "storepass");

        // the certificate of the partner, in a truststore and as PEM
        KeyStore clientTrust = emptyStore("PKCS12");
        clientTrust.setCertificateEntry("partner", serverCert);
        save(clientTrust, "client-trust.p12", PASSWORD);
        writePem("server.pem", serverCert);
        writePem("client.pem", clientCert);
        writePem("two.pem", serverCert, otherCert);
    }

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("otherKey", otherKeys.getPrivate());
        registry.bind("serverSsl", sslContextParameters("server-keys.p12", null));
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        // a component whose sslContextParameters are used by the endpoints that have none
        AS2Component tls = new AS2Component(context);
        tls.setSslContextParameters(sslContextParameters(null, "client-trust.p12"));
        context.addComponent("as2tls", tls);
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("as2://server/listen?serverPortNumber=" + port.getPort() + "&requestUriPattern=/receiver"
                     + "&keyStore=file:" + file("server-keys.p12") + "&keyStorePassword=" + PASSWORD
                     + "&signingKeyAlias=server&signingAlgorithm=SHA256WITHRSA"
                     + "&validateSigningCertificateResource=file:" + file("client.pem")
                     + "&signatureVerificationRequired=true")
                        .convertBodyTo(String.class)
                        .to("mock:received");

                from("direct:truststore")
                        .to(clientUri("as2", port.getPort(), "SIGNED_ENCRYPTED")
                            + "&trustStore=file:" + file("client-trust.p12") + "&trustStorePassword=" + PASSWORD
                            + "&encryptingCertificateAlias=partner");

                from("direct:pem")
                        .to(clientUri("as2", port.getPort(), "SIGNED_ENCRYPTED")
                            + "&encryptingCertificateResource=file:" + file("server.pem"));

                // TLS: the server endpoint has its own sslContextParameters, the client uses those of its component
                from("as2://server/listen?serverPortNumber=" + tlsPort.getPort() + "&requestUriPattern=/receiver"
                     + "&sslContextParameters=#serverSsl")
                        .convertBodyTo(String.class)
                        .to("mock:receivedTls");

                from("direct:tls")
                        .to("as2tls://client/send?inBody=ediMessage&targetHostname=localhost&targetPortNumber="
                            + tlsPort.getPort() + "&requestUri=/receiver&subject=Test&from=client@example.org"
                            + "&as2From=client&as2To=server&ediMessageContentType=application/edifact"
                            + "&as2MessageStructure=PLAIN");
            }
        };
    }

    @Test
    public void signedAndEncryptedWithTrustStore() throws Exception {
        assertSignedAndEncryptedRoundTrip("direct:truststore");
    }

    @Test
    public void signedAndEncryptedWithPemCertificate() throws Exception {
        assertSignedAndEncryptedRoundTrip("direct:pem");
    }

    private void assertSignedAndEncryptedRoundTrip(String uri) throws Exception {
        MockEndpoint received = getMockEndpoint("mock:received");
        received.expectedBodiesReceived(EDI_MESSAGE);

        // the server signs the receipt with its key from the keyStore
        Object receipt = template.requestBody(uri, EDI_MESSAGE);

        received.assertIsSatisfied();
        assertInstanceOf(MultipartSignedEntity.class, receipt);
    }

    @Test
    public void componentAndEndpointSslContextParameters() throws Exception {
        MockEndpoint received = getMockEndpoint("mock:receivedTls");
        received.expectedBodiesReceived(EDI_MESSAGE);

        // the server accepts only TLS, so the client must use the sslContextParameters of its component
        template.requestBody("direct:tls", EDI_MESSAGE);

        received.assertIsSatisfied();
    }

    @Test
    public void keysAndCertificatesOfTheOptions() {
        AS2Endpoint server = context.getEndpoint("as2://server/listen?serverPortNumber=" + port.getPort()
                                                 + "&requestUriPattern=/receiver&keyStore=file:" + file("server-keys.p12")
                                                 + "&keyStorePassword=" + PASSWORD + "&signingKeyAlias=server",
                AS2Endpoint.class);
        assertArrayEquals(serverKeys.getPrivate().getEncoded(), server.getSigningPrivateKey().getEncoded());
        assertArrayEquals(new Certificate[] { serverCert }, server.getSigningCertificateChain());
        // decryptingKeyAlias defaults to signingKeyAlias
        assertArrayEquals(serverKeys.getPrivate().getEncoded(), server.getDecryptingPrivateKey().getEncoded());
        assertNull(server.getValidateSigningCertificateChain());

        AS2Endpoint client = context.getEndpoint(clientUri("as2", port.getPort(), "PLAIN")
                                                 + "&encryptingCertificateResource=file:" + file("two.pem"),
                AS2Endpoint.class);
        assertArrayEquals(new Certificate[] { serverCert, otherCert }, client.getEncryptingCertificateChain());
    }

    @Test
    public void jksKeyStoreWithKeyPassword() {
        AS2Endpoint endpoint = context.getEndpoint("as2://server/listen?serverPortNumber=" + port.getPort()
                                                   + "&requestUriPattern=/jks&keyStore=file:" + file("keys.jks")
                                                   + "&keyStoreType=JKS&keyStorePassword=storepass&keyPassword=signpass"
                                                   + "&signingKeyAlias=sign&decryptingKeyAlias=decrypt",
                AS2Endpoint.class);

        assertArrayEquals(clientKeys.getPrivate().getEncoded(), endpoint.getSigningPrivateKey().getEncoded());
        assertArrayEquals(otherKeys.getPrivate().getEncoded(), endpoint.getDecryptingPrivateKey().getEncoded());
    }

    @Test
    public void aKeyObjectTakesPrecedence() {
        AS2Endpoint endpoint = context.getEndpoint(clientUri("as2", port.getPort(), "SIGNED")
                                                   + "&signingPrivateKey=#otherKey",
                AS2Endpoint.class);

        assertSame(otherKeys.getPrivate(), endpoint.getSigningPrivateKey());
        // the chain still comes from the keyStore
        assertArrayEquals(new Certificate[] { clientCert }, endpoint.getSigningCertificateChain());
    }

    @Test
    public void wrongConfigurationFailsTheEndpoint() {
        String keyStore = "&keyStore=file:" + file("client-keys.p12") + "&keyStorePassword=" + PASSWORD;
        String base = "as2://client/send?inBody=ediMessage&targetHostname=localhost&targetPortNumber=" + port.getPort();

        assertEndpointFails(base + keyStore + "&signingKeyAlias=unknown",
                "The keyStore has no private key entry unknown (signingKeyAlias). Its entries are: client");
        assertEndpointFails(base + keyStore,
                "The keyStore option needs signingKeyAlias or decryptingKeyAlias to choose its key entry");
        assertEndpointFails(base + "&signingKeyAlias=client",
                "signingKeyAlias and decryptingKeyAlias need the keyStore option");
        assertEndpointFails(base + "&keyStore=file:" + file("client-keys.p12") + "&keyStorePassword=wrong"
                            + "&signingKeyAlias=client",
                "Cannot load the keyStore file:" + file("client-keys.p12"));
        assertEndpointFails(base + "&encryptingCertificateAlias=partner",
                "encryptingCertificateAlias and validateSigningCertificateAlias need the trustStore option");
        assertEndpointFails(base + "&trustStore=file:" + file("client-trust.p12") + "&trustStorePassword=" + PASSWORD
                            + "&encryptingCertificateAlias=partner&encryptingCertificateResource=file:" + file("server.pem"),
                "Set either encryptingCertificateAlias or encryptingCertificateResource, not both");
        assertEndpointFails(base + "&encryptingCertificateResource=file:" + file("missing.pem"),
                "Cannot load the certificates of encryptingCertificateResource file:" + file("missing.pem"));
    }

    private void assertEndpointFails(String uri, String message) {
        ResolveEndpointFailedException e
                = assertThrows(ResolveEndpointFailedException.class, () -> context.getEndpoint(uri));
        for (Throwable cause = e.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof IllegalArgumentException && cause.getMessage().startsWith(message)) {
                return;
            }
        }
        fail("No IllegalArgumentException starting with \"" + message + "\" in the causes of: " + e);
    }

    private static String clientUri(String scheme, int targetPort, String structure) {
        return scheme + "://client/send?inBody=ediMessage&targetHostname=localhost&targetPortNumber=" + targetPort
               + "&requestUri=/receiver&subject=Test&from=client@example.org&as2From=client&as2To=server"
               + "&ediMessageContentType=application/edifact&as2MessageStructure=" + structure
               + "&signingAlgorithm=SHA256WITHRSA&encryptingAlgorithm=AES128_CBC"
               + "&keyStore=file:" + file("client-keys.p12") + "&keyStorePassword=" + PASSWORD + "&signingKeyAlias=client"
               + "&dispositionNotificationTo=client@example.org&signedReceiptMicAlgorithms=sha-256";
    }

    private static SSLContextParameters sslContextParameters(String keyStore, String trustStore) {
        SSLContextParameters parameters = new SSLContextParameters();
        if (keyStore != null) {
            KeyManagersParameters keyManagers = new KeyManagersParameters();
            keyManagers.setKeyStore(keyStoreParameters(keyStore));
            keyManagers.setKeyPassword(PASSWORD);
            parameters.setKeyManagers(keyManagers);
        }
        if (trustStore != null) {
            TrustManagersParameters trustManagers = new TrustManagersParameters();
            trustManagers.setKeyStore(keyStoreParameters(trustStore));
            parameters.setTrustManagers(trustManagers);
        }
        return parameters;
    }

    private static KeyStoreParameters keyStoreParameters(String name) {
        KeyStoreParameters parameters = new KeyStoreParameters();
        parameters.setResource("file:" + file(name));
        parameters.setType("PKCS12");
        parameters.setPassword(PASSWORD);
        return parameters;
    }

    private static String file(String name) {
        return dir.resolve(name).toAbsolutePath().toString();
    }

    private static KeyPair keyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    private static X509Certificate certificate(KeyPair keys, String dn) throws Exception {
        long now = System.currentTimeMillis();
        JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                new X500Name(dn), BigInteger.valueOf(SERIAL.incrementAndGet()), new Date(now - 60_000),
                new Date(now + 86_400_000L),
                new X500Name(dn), keys.getPublic());
        builder.addExtension(Extension.subjectAlternativeName, false,
                new GeneralNames(new GeneralName(GeneralName.dNSName, "localhost")));
        return new JcaX509CertificateConverter().getCertificate(
                builder.build(new JcaContentSignerBuilder("SHA256withRSA").build(keys.getPrivate())));
    }

    private static KeyStore emptyStore(String type) throws Exception {
        KeyStore store = KeyStore.getInstance(type);
        store.load(null, null);
        return store;
    }

    private static void save(KeyStore store, String name, String password) throws Exception {
        try (OutputStream os = Files.newOutputStream(dir.resolve(name))) {
            store.store(os, password.toCharArray());
        }
    }

    private static void writePem(String name, X509Certificate... certificates) throws Exception {
        StringBuilder pem = new StringBuilder();
        Base64.Encoder encoder = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII));
        for (X509Certificate certificate : certificates) {
            pem.append("-----BEGIN CERTIFICATE-----\n")
                    .append(encoder.encodeToString(certificate.getEncoded()))
                    .append("\n-----END CERTIFICATE-----\n");
        }
        Files.writeString(dir.resolve(name), pem.toString(), StandardCharsets.US_ASCII);
    }
}
