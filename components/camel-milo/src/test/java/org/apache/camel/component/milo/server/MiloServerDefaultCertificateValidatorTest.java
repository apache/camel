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

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.cert.X509Certificate;
import java.util.EnumSet;
import java.util.List;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.test.AvailablePortFinder;
import org.eclipse.milo.opcua.sdk.client.OpcUaClient;
import org.eclipse.milo.opcua.sdk.client.identity.UsernameProvider;
import org.eclipse.milo.opcua.stack.core.NodeIds;
import org.eclipse.milo.opcua.stack.core.security.CertificateGroup;
import org.eclipse.milo.opcua.stack.core.security.CertificateValidator;
import org.eclipse.milo.opcua.stack.core.security.SecurityPolicy;
import org.eclipse.milo.opcua.stack.core.types.builtin.NodeId;
import org.eclipse.milo.opcua.stack.core.types.structured.EndpointDescription;
import org.eclipse.milo.opcua.stack.core.util.SelfSignedCertificateBuilder;
import org.eclipse.milo.opcua.stack.core.util.SelfSignedCertificateGenerator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The defaultCertificateValidator option of the milo-server component holds the certificate of loadServerCertificate
 * with the certificate type of its key, so the server can use an RSA or an ECC certificate.
 */
class MiloServerDefaultCertificateValidatorTest {

    private static final String SERVER_APPLICATION_URI = "urn:org:apache:camel:milo:server";
    private static final String CLIENT_APPLICATION_URI = "urn:org:apache:camel:milo:test:client";

    @RegisterExtension
    AvailablePortFinder.Port port = AvailablePortFinder.find();

    @TempDir
    Path trustList;

    private CamelContext context;
    private OpcUaClient client;

    @AfterEach
    void stop() throws Exception {
        if (client != null) {
            client.disconnect();
        }
        if (context != null) {
            context.stop();
        }
    }

    @Test
    void eccServerCertificate() throws Exception {
        final KeyPair serverKeyPair = SelfSignedCertificateGenerator.generateNistP256KeyPair();
        final X509Certificate serverCertificate = eccCertificate(serverKeyPair, SERVER_APPLICATION_URI);
        final KeyPair clientKeyPair = SelfSignedCertificateGenerator.generateNistP256KeyPair();
        final X509Certificate clientCertificate = eccCertificate(clientKeyPair, CLIENT_APPLICATION_URI);

        // the server trusts the certificate of the client
        final Path trustedCerts = Files.createDirectories(trustList.resolve("trusted").resolve("certs"));
        Files.write(trustedCerts.resolve("client.der"), clientCertificate.getEncoded());

        final MiloServerComponent server = createServer(SecurityPolicy.ECC_nistP256_AesGcm);
        server.setUserAuthenticationCredentials("user:pwd");
        // a user name token of an ECC secure channel uses an ECC security policy
        server.setUsernameSecurityPolicyUri(SecurityPolicy.ECC_nistP256_AesGcm);
        server.setDefaultCertificateValidator(trustList.toString());
        server.loadServerCertificate(serverKeyPair, serverCertificate);
        startServer(server);

        assertCertificateType(server, NodeIds.EccNistP256ApplicationCertificateType);

        // a client with an ECC certificate connects over the ECC endpoint, with a user name token
        client = OpcUaClient.create(
                "opc.tcp://localhost:" + port.getPort() + "/discovery",
                endpoints -> endpoints.stream()
                        .filter(e -> SecurityPolicy.ECC_nistP256_AesGcm.getUri().equals(e.getSecurityPolicyUri()))
                        .filter(e -> e.getEndpointUrl().startsWith("opc.tcp://localhost:"))
                        .findFirst(),
                transport -> {
                },
                config -> config
                        .setApplicationUri(CLIENT_APPLICATION_URI)
                        .setCertificateIdentity(clientKeyPair, clientCertificate)
                        .setCertificateValidator(new CertificateValidator.InsecureCertificateValidator())
                        .setIdentityProvider(new UsernameProvider("user", "pwd")));
        client.connect();

        final EndpointDescription endpoint = client.getConfig().getEndpoint();
        assertEquals(SecurityPolicy.ECC_nistP256_AesGcm.getUri(), endpoint.getSecurityPolicyUri());
        assertNotNull(client.getSession().getSessionId(), "The client should have a session");
    }

    @Test
    void rsaServerCertificateLoadedBeforeTheTrustList() throws Exception {
        final KeyPair serverKeyPair = SelfSignedCertificateGenerator.generateRsaKeyPair(2048);
        final X509Certificate serverCertificate = new SelfSignedCertificateBuilder(serverKeyPair)
                .setCommonName("Apache Camel Milo Server")
                .setApplicationUri(SERVER_APPLICATION_URI)
                .addDnsName("localhost")
                .build();

        final MiloServerComponent server = createServer(SecurityPolicy.Basic256Sha256);
        server.loadServerCertificate(serverKeyPair, serverCertificate);
        server.setDefaultCertificateValidator(trustList.toString());
        startServer(server);

        assertCertificateType(server, NodeIds.RsaSha256ApplicationCertificateType);
    }

    @Test
    void certificateOfAnUnsupportedKeyIsRejected() throws Exception {
        // Milo has no application certificate type for the curve P-521
        final KeyPair serverKeyPair = SelfSignedCertificateGenerator.generateEcKeyPair("secp521r1");
        final X509Certificate serverCertificate = eccCertificate(serverKeyPair, SERVER_APPLICATION_URI);

        final MiloServerComponent server = createServer(SecurityPolicy.ECC_nistP384_AesGcm);
        server.setDefaultCertificateValidator(trustList.toString());

        final IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> server.loadServerCertificate(serverKeyPair, serverCertificate));
        assertTrue(e.getMessage().contains("defaultCertificateValidator"), e.getMessage());

        // also when the certificate is loaded first
        final MiloServerComponent other = createServer(SecurityPolicy.ECC_nistP384_AesGcm);
        other.loadServerCertificate(serverKeyPair, serverCertificate);
        final String directory = trustList.toString();
        assertThrows(IllegalArgumentException.class, () -> other.setDefaultCertificateValidator(directory));
    }

    private MiloServerComponent createServer(final SecurityPolicy securityPolicy) {
        final MiloServerComponent server = new MiloServerComponent();
        server.setBindAddresses("localhost");
        server.setPort(port.getPort());
        server.setApplicationUri(SERVER_APPLICATION_URI);
        server.setSecurityPolicies(EnumSet.of(securityPolicy));
        return server;
    }

    private void startServer(final MiloServerComponent server) {
        context = new DefaultCamelContext();
        context.addComponent("milo-server", server);
        context.start();
        server.start();
    }

    private static void assertCertificateType(final MiloServerComponent server, final NodeId expectedType) {
        final List<CertificateGroup> groups = server.getServer().getConfig().getCertificateManager().getCertificateGroups();
        assertEquals(1, groups.size());
        final List<CertificateGroup.Entry> entries = groups.get(0).getCertificateEntries();
        assertEquals(1, entries.size());
        assertEquals(expectedType, entries.get(0).certificateTypeId());
    }

    private static X509Certificate eccCertificate(final KeyPair keyPair, final String applicationUri) throws Exception {
        return SelfSignedCertificateBuilder.forEccApplicationCertificate(keyPair)
                .setCommonName("Apache Camel Milo Test")
                .setApplicationUri(applicationUri)
                .addDnsName("localhost")
                .addIpAddress("127.0.0.1")
                .build();
    }
}
