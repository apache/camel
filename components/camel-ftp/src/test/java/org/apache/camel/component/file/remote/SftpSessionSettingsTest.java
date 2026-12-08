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
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.atomic.AtomicInteger;

import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Logger;
import com.jcraft.jsch.Session;
import org.apache.camel.component.file.GenericFileOperationFailedException;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.ObjectHelper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The settings of the JSch session that an sftp endpoint creates: they must apply to that endpoint only, and as
 * configured.
 */
class SftpSessionSettingsTest extends CamelTestSupport {

    @Test
    void jschLoggingLevelAppliesToTheEndpointOnly() throws Exception {
        // JSch.setLogger is JVM-wide: the endpoint that connected last set the logging level of every JSch session
        Logger global = JSch.getLogger();

        Session errors = createSession("sftp://localhost/a?useUserKnownHostsFile=false&jschLoggingLevel=ERROR");
        Session silent = createSession("sftp://localhost/b?useUserKnownHostsFile=false&jschLoggingLevel=OFF");

        assertSame(global, JSch.getLogger());
        assertTrue(errors.getLogger().isEnabled(Logger.ERROR));
        assertFalse(errors.getLogger().isEnabled(Logger.WARN));
        assertFalse(silent.getLogger().isEnabled(Logger.ERROR));
    }

    @Test
    void bindAddressSocketUsesConnectTimeout() throws Exception {
        // JSch applies its connect timeout only to the sockets it creates itself, so the socket factory for bindAddress
        // must use connectTimeout, not the session timeout (soTimeout, 5 minutes by default, or serverAliveInterval)
        SftpEndpoint endpoint = context.getEndpoint("sftp://localhost/dir?useUserKnownHostsFile=false"
                                                    + "&bindAddress=127.0.0.1&connectTimeout=1234&soTimeout=5000",
                SftpEndpoint.class);
        AtomicInteger timeout = new AtomicInteger(-1);
        SftpOperations operations = new SftpOperations() {
            @Override
            Socket createBindAddressSocket(String host, int port, String bindAddress, int connectTimeout)
                    throws IOException {
                timeout.set(connectTimeout);
                throw new IOException("not connecting in this test");
            }
        };
        operations.setEndpoint(endpoint);
        Session session = operations.createSession(endpoint.getConfiguration());

        // JSch wraps the IOException of the socket factory
        assertThrows(JSchException.class, session::connect);
        assertEquals(1234, timeout.get());
    }

    @Test
    void bindAddressConnectFailureIsRetriedAndKeepsItsCause() {
        // a RuntimeException of the socket factory went through JSch as is, so the connection was not retried, and the
        // exception said "Cannot connect" without the cause
        SftpEndpoint endpoint = context.getEndpoint("sftp://localhost/dir?useUserKnownHostsFile=false"
                                                    + "&bindAddress=127.0.0.1&maximumReconnectAttempts=2&reconnectDelay=10",
                SftpEndpoint.class);
        AtomicInteger attempts = new AtomicInteger();
        SftpOperations operations = new SftpOperations() {
            @Override
            Socket createBindAddressSocket(String host, int port, String bindAddress, int connectTimeout)
                    throws IOException {
                attempts.incrementAndGet();
                throw new IOException("network is unreachable in this test");
            }
        };
        operations.setEndpoint(endpoint);

        GenericFileOperationFailedException e = assertThrows(GenericFileOperationFailedException.class,
                () -> operations.connect(endpoint.getConfiguration(), null));

        assertEquals(3, attempts.get());
        assertNotNull(ObjectHelper.getException(JSchException.class, e), "Expected the JSchException as cause: " + e);
        assertTrue(ObjectHelper.getException(IOException.class, e).getMessage().contains("network is unreachable"));
    }

    @Test
    void bindAddressSocketIsBoundAndConnected() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
             Socket socket = SftpOperations.createSocketUtil("127.0.0.1", server.getLocalPort(), "127.0.0.1", -1)) {
            // 0 or less means no connect timeout, as for the sockets that JSch creates
            assertTrue(socket.isConnected());
            assertEquals(InetAddress.getLoopbackAddress(), socket.getLocalAddress());
        }
    }

    @Test
    void bindAddressSocketFailureNamesTheAddresses() throws Exception {
        // 192.0.2.1 (TEST-NET-1) is never a local address, so binding to it fails at once
        try (ServerSocket server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
            int port = server.getLocalPort();

            IOException e = assertThrows(IOException.class,
                    () -> SftpOperations.createSocketUtil("127.0.0.1", port, "192.0.2.1", 2000));

            assertTrue(e.getMessage().startsWith("Cannot connect to 127.0.0.1:" + port + " from bindAddress 192.0.2.1"),
                    e.getMessage());
        }
    }

    @ParameterizedTest
    @ValueSource(ints = { 10, -1 })
    void compressionOutsideOfTheLevelsFailsWhenTheEndpointIsCreated(int compression) {
        // JSch only accepts zlib levels up to 9, and failed the session once the server agreed on compression
        Exception e = assertThrows(Exception.class,
                () -> context.getEndpoint("sftp://localhost/dir?compression=" + compression));

        Throwable cause = ObjectHelper.getException(IllegalArgumentException.class, e);
        assertNotNull(cause, "Expected an IllegalArgumentException, got: " + e);
        assertEquals("The option compression must be a level from 1 to 9 (or 0 to turn compression off), was: "
                     + compression,
                cause.getMessage());
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 9 })
    void compressionLevelsAreAccepted(int compression) {
        SftpEndpoint endpoint = context.getEndpoint("sftp://localhost/dir?compression=" + compression, SftpEndpoint.class);

        assertEquals(compression, endpoint.getConfiguration().getCompression());
    }

    private Session createSession(String uri) throws Exception {
        SftpEndpoint endpoint = context.getEndpoint(uri, SftpEndpoint.class);
        SftpOperations operations = new SftpOperations();
        operations.setEndpoint(endpoint);
        return operations.createSession(endpoint.getConfiguration());
    }
}
