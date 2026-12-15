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
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Date;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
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

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The client, server and receipt endpoints of an AS2 component use the sslContextParameters of the component, or the
 * global ones with useGlobalSslContextParameters, when the endpoint has no sslContext of its own.
 */
public class AS2ComponentSslContextParametersTest extends CamelTestSupport {

    private static final String EDI_MESSAGE
            = "UNB+UNOA:1+005435656:1+006415160:1+060515:1434+00000000000778'UNZ+1+00000000000778'";
    private static final String PASSWORD = "changeit";

    @TempDir
    static Path dir;

    @RegisterExtension
    static AvailablePortFinder.Port clientPort = AvailablePortFinder.find();
    @RegisterExtension
    static AvailablePortFinder.Port serverPort = AvailablePortFinder.find();
    @RegisterExtension
    static AvailablePortFinder.Port globalPort = AvailablePortFinder.find();
    @RegisterExtension
    static AvailablePortFinder.Port receiptPort = AvailablePortFinder.find();

    @BeforeAll
    public static void createKeyStores() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keys = generator.generateKeyPair();
        X509Certificate certificate = certificate(keys);

        KeyStore server = emptyStore();
        server.setKeyEntry("server", keys.getPrivate(), PASSWORD.toCharArray(), new Certificate[] { certificate });
        save(server, "server-keys.p12");
        KeyStore trust = emptyStore();
        trust.setCertificateEntry("server", certificate);
        save(trust, "trust.p12");
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();

        // an SSLContext set on the endpoint, for the other side of each exchange
        context.getRegistry().bind("serverSslContext",
                sslContextParameters("server-keys.p12", null).createSSLContext(context));
        context.getRegistry().bind("clientSslContext", sslContextParameters(null, "trust.p12").createSSLContext(context));

        AS2Component client = new AS2Component(context);
        client.setSslContextParameters(sslContextParameters(null, "trust.p12"));
        context.addComponent("as2client", client);

        AS2Component server = new AS2Component(context);
        server.setSslContextParameters(sslContextParameters("server-keys.p12", null));
        context.addComponent("as2server", server);

        context.setSSLContextParameters(sslContextParameters("server-keys.p12", null));
        AS2Component global = new AS2Component(context);
        global.setUseGlobalSslContextParameters(true);
        context.addComponent("as2global", global);

        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // a server that accepts only TLS, and a client whose only TLS setting is on its component
                from(listenUri("as2", clientPort.getPort()) + "&sslContext=#serverSslContext")
                        .convertBodyTo(String.class)
                        .to("mock:client");
                from("direct:client")
                        .to(sendUri("as2client", clientPort.getPort()));

                // a server whose only TLS setting is on its component, and a client that uses TLS
                from(listenUri("as2server", serverPort.getPort()))
                        .convertBodyTo(String.class)
                        .to("mock:server");
                from("direct:server")
                        .to(sendUri("as2", serverPort.getPort()) + "&sslContext=#clientSslContext");

                // a server of a component with useGlobalSslContextParameters, and a client that uses TLS
                from(listenUri("as2global", globalPort.getPort()))
                        .convertBodyTo(String.class)
                        .to("mock:global");
                from("direct:global")
                        .to(sendUri("as2", globalPort.getPort()) + "&sslContext=#clientSslContext");

                // a receipt listener of a component with useGlobalSslContextParameters
                from("as2global://receipt/receive?requestUriPattern=/receipts&asyncMdnPortNumber="
                     + receiptPort.getPort())
                        .to("mock:receipt");
            }
        };
    }

    @Test
    public void clientSendsWithTheSslContextParametersOfTheComponent() throws Exception {
        assertRoundTrip("direct:client", "mock:client");
    }

    @Test
    public void serverListensWithTheSslContextParametersOfTheComponent() throws Exception {
        assertRoundTrip("direct:server", "mock:server");
    }

    @Test
    public void serverListensWithTheGlobalSslContextParameters() throws Exception {
        assertRoundTrip("direct:global", "mock:global");
    }

    @Test
    public void receiptListensWithTheGlobalSslContextParameters() throws Exception {
        SSLContext sslContext = context.getRegistry().lookupByNameAndType("clientSslContext", SSLContext.class);
        try (SSLSocket socket = (SSLSocket) sslContext.getSocketFactory().createSocket("localhost",
                receiptPort.getPort())) {
            socket.setSoTimeout(10000);
            socket.startHandshake();
            assertEquals("CN=localhost", socket.getSession().getPeerPrincipal().getName());
        }
    }

    private void assertRoundTrip(String uri, String mock) throws Exception {
        MockEndpoint received = getMockEndpoint(mock);
        received.expectedBodiesReceived(EDI_MESSAGE);

        template.requestBody(uri, EDI_MESSAGE);

        received.assertIsSatisfied();
    }

    private static String listenUri(String scheme, int port) {
        return scheme + "://server/listen?serverPortNumber=" + port + "&requestUriPattern=/receiver";
    }

    private static String sendUri(String scheme, int port) {
        return scheme + "://client/send?inBody=ediMessage&targetHostname=localhost&targetPortNumber=" + port
               + "&requestUri=/receiver&subject=Test&from=client@example.org&as2From=client&as2To=server"
               + "&ediMessageContentType=application/edifact&as2MessageStructure=PLAIN";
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
        parameters.setResource("file:" + dir.resolve(name).toAbsolutePath());
        parameters.setType("PKCS12");
        parameters.setPassword(PASSWORD);
        return parameters;
    }

    private static X509Certificate certificate(KeyPair keys) throws Exception {
        long now = System.currentTimeMillis();
        X500Name name = new X500Name("CN=localhost");
        JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                name, BigInteger.ONE, new Date(now - 60_000), new Date(now + 86_400_000L), name, keys.getPublic());
        builder.addExtension(Extension.subjectAlternativeName, false,
                new GeneralNames(new GeneralName(GeneralName.dNSName, "localhost")));
        return new JcaX509CertificateConverter().getCertificate(
                builder.build(new JcaContentSignerBuilder("SHA256withRSA").build(keys.getPrivate())));
    }

    private static KeyStore emptyStore() throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        store.load(null, null);
        return store;
    }

    private static void save(KeyStore store, String name) throws Exception {
        try (OutputStream os = Files.newOutputStream(dir.resolve(name))) {
            store.store(os, PASSWORD.toCharArray());
        }
    }
}
