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
package org.apache.camel.component.file.remote;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.component.file.GenericFileOperationFailedException;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * maximumReconnectAttempts is the number of attempts after the first one: 3 means up to 4 connections. The server
 * accepts each connection and closes it at once, so each attempt fails before the login.
 */
class RemoteFileReconnectAttemptsTest extends CamelTestSupport {

    private static final String SCHEME = "ftp";

    private ServerSocket server;
    private final AtomicInteger connections = new AtomicInteger();

    @BeforeEach
    void startServer() throws IOException {
        server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        Thread acceptor = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket socket = server.accept()) {
                    connections.incrementAndGet();
                } catch (IOException e) {
                    if (!server.isClosed()) {
                        throw new UncheckedIOException(e);
                    }
                }
            }
        }, "closing-server");
        acceptor.setDaemon(true);
        acceptor.start();
    }

    @AfterEach
    void stopServer() throws IOException {
        server.close();
    }

    @ParameterizedTest
    @CsvSource({ "ftp,0,1", "ftp,2,3", "ftp,-1,1", "sftp,0,1", "sftp,2,3", "sftp,-1,1" })
    void connectionAttempts(String scheme, int maximumReconnectAttempts, int expectedConnections) throws Exception {
        String options = "sftp".equals(scheme) ? "&useUserKnownHostsFile=false" : "";
        RemoteFileEndpoint<?> endpoint = context.getEndpoint(scheme + "://admin@localhost:" + server.getLocalPort()
                                                             + "/dir?password=admin" + options
                                                             + "&maximumReconnectAttempts=" + maximumReconnectAttempts
                                                             + "&reconnectDelay=10",
                RemoteFileEndpoint.class);
        RemoteFileOperations<?> operations = endpoint.createRemoteFileOperations();
        try {
            assertThrows(GenericFileOperationFailedException.class,
                    () -> operations.connect((RemoteFileConfiguration) endpoint.getConfiguration(), null));
        } finally {
            // the ftp client fails to log out a connection that is not open
            if (operations.isConnected()) {
                operations.disconnect();
            }
        }

        // the server accepts the connections in order: once it accepted one more of its own, it counted all those of
        // the client, so an attempt too many is seen too
        try (Socket sentinel = new Socket(InetAddress.getLoopbackAddress(), server.getLocalPort())) {
            await().atMost(10, TimeUnit.SECONDS).until(() -> connections.get() >= expectedConnections + 1);
        }
        assertEquals(expectedConnections + 1, connections.get());
    }

    @ParameterizedTest
    @CsvSource({ "3,4", "0,1", "-1,1", "2147483647,2147483647" })
    void maximumConnectAttempts(int maximumReconnectAttempts, int expectedAttempts) {
        // the first attempt and maximumReconnectAttempts more, without overflowing for a huge value
        RemoteFileEndpoint<?> endpoint = context.getEndpoint(
                "%s://localhost/dir?maximumReconnectAttempts=%d".formatted(SCHEME, maximumReconnectAttempts),
                RemoteFileEndpoint.class);

        assertEquals(expectedAttempts, endpoint.maximumConnectAttempts());
    }
}
