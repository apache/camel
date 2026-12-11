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
package org.apache.camel.component.as2.api;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;

import javax.net.ssl.SSLContext;

import org.apache.hc.client5.http.io.ManagedHttpClientConnection;
import org.apache.hc.core5.http.HttpConnection;
import org.apache.hc.core5.http.io.HttpConnectionFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Tests for CAMEL-27943: verifies that targetPortNumber=-1 resolves to the default port for the scheme (80 for HTTP,
 * 443 for HTTPS) without requiring an actual server on those ports.
 */
class AS2ClientConnectionPortResolutionTest {

    /**
     * ThreadLocal holding the stub ServerSocket port to use in createTestConnection. This avoids the "field not yet set
     * when super() calls overridden method" problem: the port is registered before the constructor runs, so the
     * overridden method can read it even before the subclass field initializers execute.
     */
    private static final ThreadLocal<Integer> STUB_PORT = new ThreadLocal<>();

    /**
     * Subclass of AS2ClientConnection that overrides createTestConnection to avoid actually connecting to the target
     * host. This allows testing port resolution logic (targetPortNumber=-1 → 80/443) in a unit-test environment where
     * no server is running on port 80 or 443.
     * <p>
     * The stub port is passed via STUB_PORT ThreadLocal rather than an instance field because createTestConnection is
     * invoked from the super() constructor, before this class's own fields are initialized.
     */
    private static class PortResolutionTestConnection extends AS2ClientConnection {

        PortResolutionTestConnection(
                                     String as2Version, String userAgent, String clientFqdn,
                                     String targetHostName, Integer targetPortNumber,
                                     Duration socketTimeout, Duration connectionTimeout,
                                     Integer connectionPoolMaxSize, Duration connectionPoolTtl,
                                     SSLContext sslContext)
                                                            throws IOException {
            super(as2Version, userAgent, clientFqdn, targetHostName, targetPortNumber,
                  socketTimeout, connectionTimeout, connectionPoolMaxSize, connectionPoolTtl,
                  sslContext, null, false, null, null, null, null);
        }

        @Override
        HttpConnection createTestConnection(
                SSLContext sslContext, HttpConnectionFactory<ManagedHttpClientConnection> connFactory)
                throws IOException {
            // Connect to the local stub acceptor (registered via STUB_PORT before this constructor ran).
            // This validates that the constructor completes without an error, while port resolution
            // (targetPortNumber=-1 → 80/443) has already happened before this point.
            int stubPort = STUB_PORT.get();
            Socket socket = new Socket(InetAddress.getLoopbackAddress(), stubPort);
            return connFactory.createConnection(socket);
        }
    }

    @Test
    void testTargetPortNumberMinusOneResolvesToHttpPort() throws Exception {
        // ServerSocket(0, 1, ...) lets the connect from createTestConnection complete without an explicit accept():
        // the OS queues the connection in the backlog. No accept thread needed.
        try (ServerSocket acceptor = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            STUB_PORT.set(acceptor.getLocalPort());
            try {
                AS2ClientConnection conn = new PortResolutionTestConnection(
                        "1.1", "Test Client", "client.example.com",
                        "localhost", -1,
                        Duration.ofSeconds(5), Duration.ofSeconds(5),
                        5, Duration.ofMinutes(15),
                        null /* no SSL → HTTP */);

                // targetPortNumber=-1 with no SSLContext must resolve to port 80 (default HTTP port)
                assertEquals(80, conn.getTargetHost().getPort(),
                        "HTTP scheme: port -1 should resolve to 80");
            } finally {
                STUB_PORT.remove();
            }
        }
    }

    @Test
    void testTargetPortNumberMinusOneResolvesToHttpsPort() throws Exception {
        // ServerSocket(0, 1, ...) lets the connect from createTestConnection complete without an explicit accept().
        try (ServerSocket acceptor = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            STUB_PORT.set(acceptor.getLocalPort());
            try {
                SSLContext sslContext = SSLContext.getDefault();
                AS2ClientConnection conn = new PortResolutionTestConnection(
                        "1.1", "Test Client", "client.example.com",
                        "localhost", -1,
                        Duration.ofSeconds(5), Duration.ofSeconds(5),
                        5, Duration.ofMinutes(15),
                        sslContext /* SSL → HTTPS */);

                // targetPortNumber=-1 with an SSLContext must resolve to port 443 (default HTTPS port)
                assertEquals(443, conn.getTargetHost().getPort(),
                        "HTTPS scheme: port -1 should resolve to 443");
            } finally {
                STUB_PORT.remove();
            }
        }
    }

    /**
     * Tests that httpConnectionPoolSize above the default of 5 is effective: both setMaxTotal() and
     * setDefaultMaxPerRoute() must be set, otherwise the per-route cap of 5 (the HttpClient 5 pool default) limits
     * concurrency regardless of the total pool size.
     */
    @Test
    void testConnectionPoolSizeAboveFiveIsEffective() throws Exception {
        try (ServerSocket acceptor = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            STUB_PORT.set(acceptor.getLocalPort());
            try {
                AS2ClientConnection conn = new PortResolutionTestConnection(
                        "1.1", "Test Client", "client.example.com",
                        "localhost", acceptor.getLocalPort(),
                        Duration.ofSeconds(5), Duration.ofSeconds(5),
                        10, Duration.ofMinutes(15),
                        null);

                assertNotNull(conn);
                assertEquals(10, conn.getConnectionPoolManager().getDefaultMaxPerRoute(),
                        "setDefaultMaxPerRoute must reflect the configured pool size");
                assertEquals(10, conn.getConnectionPoolManager().getMaxTotal(),
                        "setMaxTotal must reflect the configured pool size");
            } finally {
                STUB_PORT.remove();
            }
        }
    }
}
