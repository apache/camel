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
package org.apache.camel.component.docker;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.exception.DockerClientException;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.openssl.jcajce.JcaPEMWriter;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * With secure or tlsVerify, the Docker client connects with TLS and needs ca.pem, cert.pem and key.pem in certPath.
 * <p>
 * The client is built for real with the default cmdExecFactory, and a local server on a free port sees the first byte
 * that the client sends: 0x16 opens a TLS handshake, and 'G' a plain HTTP request. No Docker daemon is needed.
 */
class DockerClientFactoryTlsTest {

    private static final int TLS_HANDSHAKE = 0x16;
    private static final int PLAIN_HTTP = 'G';
    private static final long TIMEOUT_SECONDS = 30;

    @TempDir
    Path certPath;

    private ExecutorService executor;
    private DockerClient client;

    @BeforeEach
    void createExecutor() {
        executor = Executors.newCachedThreadPool();
    }

    @AfterEach
    void closeClient() throws IOException {
        try {
            if (client != null) {
                client.close();
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void secureWithoutKeyPemFailsToCreateClient() throws Exception {
        writeCertificates(certPath);
        Files.delete(certPath.resolve("key.pem"));

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> createClient(secure(certPath.toString(), 2376)));

        assertTrue(e.getMessage().contains("key.pem"), e.getMessage());
    }

    @Test
    void secureWithMissingCertPathDirectoryFailsToCreateClient() {
        String missing = certPath.resolve("does-not-exist").toString();

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> createClient(secure(missing, 2376)));

        assertTrue(e.getMessage().contains(missing), e.getMessage());
    }

    @Test
    void tlsVerifyWithoutCertPathFailsToCreateClient() {
        DockerConfiguration configuration = configuration(2376);
        configuration.setTlsVerify(true);

        assertThrows(IllegalArgumentException.class, () -> createClient(configuration));
    }

    @Test
    void withoutSecureConnectsWithoutTls() throws Exception {
        try (DaemonProbe daemon = new DaemonProbe()) {
            client = createClient(configuration(daemon.port()));

            assertEquals(PLAIN_HTTP, daemon.firstByteAfterPing());
        }
    }

    @Test
    void secureWithCompleteCertPathConnectsWithTls() throws Exception {
        writeCertificates(certPath);

        try (DaemonProbe daemon = new DaemonProbe()) {
            client = createClient(secure(certPath.toString(), daemon.port()));

            assertEquals(TLS_HANDSHAKE, daemon.firstByteAfterPing(), "The client did not start a TLS handshake");
        }
    }

    @Test
    void tlsVerifyWithoutSecureConnectsWithTls() throws Exception {
        writeCertificates(certPath);

        try (DaemonProbe daemon = new DaemonProbe()) {
            DockerConfiguration configuration = configuration(daemon.port());
            configuration.setTlsVerify(true);
            configuration.setCertPath(certPath.toString());
            client = createClient(configuration);

            assertEquals(TLS_HANDSHAKE, daemon.firstByteAfterPing(), "The client did not start a TLS handshake");
        }
    }

    @Test
    void secureConnectionFailsWhenKeyPemIsRemovedAfterTheClientIsCreated() throws Exception {
        writeCertificates(certPath);

        try (DaemonProbe daemon = new DaemonProbe()) {
            client = createClient(secure(certPath.toString(), daemon.port()));
            Files.delete(certPath.resolve("key.pem"));

            CompletableFuture<Void> ping = CompletableFuture.runAsync(() -> client.pingCmd().exec(), executor);

            // the ping fails, or the probe reads what the client sent instead
            CompletableFuture.anyOf(ping, daemon.firstByte).exceptionally(e -> null)
                    .get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertFalse(daemon.firstByte.isDone() && daemon.firstByte.join() == PLAIN_HTTP,
                    "The client sent a plain HTTP request");
            ExecutionException e = assertThrows(ExecutionException.class,
                    () -> ping.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            assertNotNull(findCause(e, DockerClientException.class), "The connection did not fail on the TLS setup");
        }
    }

    private DockerClient createClient(DockerConfiguration configuration) {
        return DockerClientFactory.getDockerClient(new DockerComponent(), configuration, null);
    }

    private static DockerConfiguration secure(String certPath, int port) {
        DockerConfiguration configuration = configuration(port);
        configuration.setSecure(true);
        configuration.setCertPath(certPath);
        return configuration;
    }

    private static DockerConfiguration configuration(int port) {
        DockerConfiguration configuration = new DockerConfiguration();
        configuration.setHost(InetAddress.getLoopbackAddress().getHostAddress());
        configuration.setPort(port);
        configuration.setRequestTimeout((int) TimeUnit.SECONDS.toMillis(TIMEOUT_SECONDS));
        return configuration;
    }

    private static <T extends Throwable> T findCause(Throwable throwable, Class<T> type) {
        for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return type.cast(cause);
            }
        }
        return null;
    }

    // a CA certificate that is also the certificate of the client, as ca.pem, cert.pem and key.pem
    private static void writeCertificates(Path dir) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();

        X500Name name = new X500Name("CN=localhost");
        Instant now = Instant.now();
        X509CertificateHolder certificate = new JcaX509v3CertificateBuilder(
                name, BigInteger.ONE, Date.from(now.minus(1, ChronoUnit.DAYS)), Date.from(now.plus(1, ChronoUnit.DAYS)),
                name, keyPair.getPublic())
                .build(new JcaContentSignerBuilder("SHA256withRSA").build(keyPair.getPrivate()));

        writePem(dir.resolve("ca.pem"), certificate);
        writePem(dir.resolve("cert.pem"), certificate);
        writePem(dir.resolve("key.pem"), keyPair.getPrivate());
    }

    private static void writePem(Path file, Object object) throws IOException {
        try (JcaPEMWriter writer = new JcaPEMWriter(Files.newBufferedWriter(file))) {
            writer.writeObject(object);
        }
    }

    /**
     * A local server in place of the Docker daemon, which reads the first byte of the first connection.
     */
    private final class DaemonProbe implements AutoCloseable {

        private final ServerSocket server;
        private final CompletableFuture<Integer> firstByte;

        DaemonProbe() throws IOException {
            server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
            server.setSoTimeout((int) TimeUnit.SECONDS.toMillis(TIMEOUT_SECONDS));
            firstByte = CompletableFuture.supplyAsync(this::readFirstByte, executor);
        }

        private int readFirstByte() {
            try (Socket socket = server.accept()) {
                socket.setSoTimeout((int) TimeUnit.SECONDS.toMillis(TIMEOUT_SECONDS));
                return socket.getInputStream().read();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        int port() {
            return server.getLocalPort();
        }

        // pings in the background, as the call fails or waits once the probe closes the connection
        int firstByteAfterPing() throws Exception {
            executor.submit(() -> client.pingCmd().exec());
            return firstByte.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }

        @Override
        public void close() throws IOException {
            server.close();
        }
    }
}
