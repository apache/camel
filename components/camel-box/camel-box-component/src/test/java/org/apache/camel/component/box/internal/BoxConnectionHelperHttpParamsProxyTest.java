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
package org.apache.camel.component.box.internal;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.box.sdk.BoxAPIConnection;
import com.box.sdk.BoxAPIException;
import com.box.sdk.BoxAPIRequest;
import com.box.sdk.EncryptionAlgorithm;
import org.apache.camel.CamelContext;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.box.BoxConfiguration;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.hc.core5.http.HttpHost;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BoxConnectionHelperHttpParamsProxyTest {

    private static final Logger LOG = LoggerFactory.getLogger(BoxConnectionHelperHttpParamsProxyTest.class);

    @TempDir
    Path tempDir;

    @Test
    void createProxyReadsHttpAndSocksSettings() {
        BoxConfiguration emptyConfig = new BoxConfiguration();
        assertNull(BoxConnectionHelper.createProxy(emptyConfig));

        BoxConfiguration httpConfig = new BoxConfiguration();
        httpConfig.setHttpParams(Map.of("http.route.default-proxy", new HttpHost("127.0.0.1", 8888)));
        Proxy httpProxy = BoxConnectionHelper.createProxy(httpConfig);
        assertEquals(Proxy.Type.HTTP, httpProxy.type());
        assertEquals(new InetSocketAddress("127.0.0.1", 8888), httpProxy.address());

        BoxConfiguration socksConfig = new BoxConfiguration();
        socksConfig.setHttpParams(Map.of(
                "http.route.default-proxy", new HttpHost("127.0.0.1", 1080),
                "http.route.socks-proxy", Boolean.TRUE));
        Proxy socksProxy = BoxConnectionHelper.createProxy(socksConfig);
        assertEquals(Proxy.Type.SOCKS, socksProxy.type());
        assertEquals(new InetSocketAddress("127.0.0.1", 1080), socksProxy.address());

        BoxConfiguration stringConfig = new BoxConfiguration();
        stringConfig.setHttpParams(Map.of(
                "http.route.default-proxy", "127.0.0.1:9999",
                "http.route.socks-proxy", "true"));
        Proxy stringProxy = BoxConnectionHelper.createProxy(stringConfig);
        assertEquals(Proxy.Type.SOCKS, stringProxy.type());
        assertEquals(new InetSocketAddress("127.0.0.1", 9999), stringProxy.address());
    }

    @Test
    void createProxyRejectsInvalidHttpParamsWithIllegalArgumentException() throws Exception {
        BoxConfiguration wrongProxyType = new BoxConfiguration();
        wrongProxyType.setHttpParams(Map.of("http.route.default-proxy", 12345));
        IllegalArgumentException typeEx = assertThrows(IllegalArgumentException.class,
                () -> BoxConnectionHelper.createProxy(wrongProxyType));
        assertTrue(typeEx.getMessage().contains("http.route.default-proxy"), typeEx.getMessage());

        BoxConfiguration missingPort = new BoxConfiguration();
        missingPort.setHttpParams(Map.of("http.route.default-proxy", "127.0.0.1"));
        IllegalArgumentException portEx = assertThrows(IllegalArgumentException.class,
                () -> BoxConnectionHelper.createProxy(missingPort));
        assertTrue(portEx.getMessage().contains("port"), portEx.getMessage());

        BoxConfiguration invalidSocks = new BoxConfiguration();
        invalidSocks.setHttpParams(Map.of(
                "http.route.default-proxy", "127.0.0.1:8888",
                "http.route.socks-proxy", "maybe"));
        IllegalArgumentException socksEx = assertThrows(IllegalArgumentException.class,
                () -> BoxConnectionHelper.createProxy(invalidSocks));
        assertTrue(socksEx.getMessage().contains("http.route.socks-proxy"), socksEx.getMessage());

        Path keyFile = writeTestPrivateKeyPem(tempDir.resolve("invalid_proxy_key.pem"));
        try (CamelContext camelContext = new DefaultCamelContext()) {
            camelContext.start();
            BoxConfiguration jwtConfig = new BoxConfiguration();
            jwtConfig.setAuthenticationType(BoxConfiguration.APP_USER_AUTHENTICATION);
            jwtConfig.setUserId("12345");
            jwtConfig.setClientId("client-id");
            jwtConfig.setClientSecret("client-secret");
            jwtConfig.setPublicKeyId("public-key-id");
            jwtConfig.setPrivateKeyFile(keyFile.toString());
            jwtConfig.setEncryptionAlgorithm(EncryptionAlgorithm.RSA_SHA_256);
            jwtConfig.setHttpParams(Map.of("http.route.default-proxy", 12345));

            assertThrows(IllegalArgumentException.class,
                    () -> BoxConnectionHelper.createConnection(camelContext, jwtConfig));
        }
    }

    @Test
    void configureAppliesHttpProxyToBoxApiConnectionRequests() throws Exception {
        try (RecordingProxyServer proxyServer = new RecordingProxyServer(
                "HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")) {
            BoxConfiguration configuration = new BoxConfiguration();
            configuration.setHttpParams(Map.of(
                    "http.route.default-proxy", new HttpHost("127.0.0.1", proxyServer.port())));

            BoxAPIConnection connection = new BoxAPIConnection("test-token");
            connection.setMaxRetryAttempts(0);
            connection.setConnectTimeout((int) TimeUnit.SECONDS.toMillis(10));
            connection.setReadTimeout((int) TimeUnit.SECONDS.toMillis(10));
            BoxConnectionHelper.configure(connection, null, BoxConnectionHelper.createProxy(configuration));

            assertEquals(Proxy.Type.HTTP, connection.getProxy().type());
            BoxAPIRequest request = new BoxAPIRequest(
                    connection, URI.create("https://box.invalid/2.0/users/me").toURL(), "GET");
            assertThrows(BoxAPIException.class, request::send);

            assertTrue(proxyServer.awaitRequest(10, TimeUnit.SECONDS));
            assertTrue(proxyServer.requests().get(0).startsWith("CONNECT box.invalid:443"),
                    "Expected HTTPS CONNECT tunnel request via proxy, got: " + proxyServer.requests());
        }
    }

    @Test
    void appUserAndAppEnterpriseConnectionsRouteTokenRequestsThroughHttpParamsProxy() throws Exception {
        Path keyFile = writeTestPrivateKeyPem(tempDir.resolve("private_key.pem"));

        try (CamelContext camelContext = new DefaultCamelContext()) {
            camelContext.start();

            assertJwtConnectionUsesProxy(camelContext, keyFile, BoxConfiguration.APP_USER_AUTHENTICATION);
            assertJwtConnectionUsesProxy(camelContext, keyFile, BoxConfiguration.APP_ENTERPRISE_AUTHENTICATION);
        }
    }

    private static void assertJwtConnectionUsesProxy(
            CamelContext camelContext, Path keyFile, String authType)
            throws Exception {
        try (RecordingProxyServer proxyServer = new RecordingProxyServer(
                "HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")) {
            BoxConfiguration configuration = new BoxConfiguration();
            configuration.setAuthenticationType(authType);
            configuration.setUserId("12345");
            configuration.setEnterpriseId("67890");
            configuration.setClientId("client-id");
            configuration.setClientSecret("client-secret");
            configuration.setPublicKeyId("public-key-id");
            configuration.setPrivateKeyFile(keyFile.toString());
            configuration.setEncryptionAlgorithm(EncryptionAlgorithm.RSA_SHA_256);
            configuration.setHttpParams(Map.of(
                    "http.route.default-proxy", new HttpHost("127.0.0.1", proxyServer.port())));

            assertThrows(RuntimeCamelException.class,
                    () -> BoxConnectionHelper.createConnection(camelContext, configuration));

            assertTrue(proxyServer.awaitRequest(10, TimeUnit.SECONDS),
                    "Expected " + authType + " token request to use httpParams proxy");
            assertTrue(proxyServer.requests().get(0).startsWith("CONNECT "),
                    "Expected HTTPS CONNECT tunnel request via proxy for " + authType + ", got: " + proxyServer.requests());
        }
    }

    private static Path writeTestPrivateKeyPem(Path target) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        String base64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(keyPair.getPrivate().getEncoded());
        String pem = "-----BEGIN PRIVATE KEY-----\n" + base64 + "\n-----END PRIVATE KEY-----\n";
        return Files.writeString(target, pem, StandardCharsets.US_ASCII);
    }

    private static final class RecordingProxyServer implements AutoCloseable {
        private final ServerSocket serverSocket;
        private final ExecutorService executor = Executors.newSingleThreadExecutor();
        private final List<String> requests = Collections.synchronizedList(new ArrayList<>());
        private final CountDownLatch requestReceived = new CountDownLatch(1);

        RecordingProxyServer(String rawResponse) throws IOException {
            this.serverSocket = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
            executor.submit(() -> {
                while (!serverSocket.isClosed()) {
                    try (Socket socket = serverSocket.accept()) {
                        BufferedReader reader = new BufferedReader(
                                new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                        String requestLine = reader.readLine();
                        if (requestLine != null) {
                            requests.add(requestLine);
                            requestReceived.countDown();
                        }
                        String line;
                        while ((line = reader.readLine()) != null && !line.isEmpty()) {
                            // drain headers
                        }
                        OutputStream out = socket.getOutputStream();
                        out.write(rawResponse.getBytes(StandardCharsets.US_ASCII));
                        out.flush();
                    } catch (IOException e) {
                        if (!serverSocket.isClosed()) {
                            LOG.debug("Ignoring transient proxy server accept error", e);
                        }
                    }
                }
            });
        }

        int port() {
            return serverSocket.getLocalPort();
        }

        boolean awaitRequest(long timeout, TimeUnit unit) throws InterruptedException {
            return requestReceived.await(timeout, unit);
        }

        List<String> requests() {
            return requests;
        }

        @Override
        public void close() throws IOException {
            serverSocket.close();
            executor.shutdownNow();
        }
    }
}
