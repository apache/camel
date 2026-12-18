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
package org.apache.camel.coap;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.ServerSocket;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Finds test ports for the CoAP servers, which bind a UDP socket (CoAP over UDP and DTLS) or a TCP socket (CoAP over
 * TCP and TLS) on all interfaces.
 * <p>
 * The ports come from a range below the ephemeral port range of the operating system (32768-60999 on Linux, 49152-65535
 * on Windows and BSD). {@code AvailablePortFinder} gets its ports from the ephemeral range, where the operating system
 * also picks the local port of every outgoing connection. A port found there is free when it is probed but not
 * reserved, so a connection that another test opens in the meantime can take it, and then the server cannot bind it
 * ("None of the server endpoints could be started").
 */
final class CoAPTestPorts {

    private static final int FROM_PORT = 15000;
    private static final int TO_PORT = 32000;

    private static final Set<Integer> RESERVED = ConcurrentHashMap.newKeySet();

    private CoAPTestPorts() {
    }

    /**
     * Finds a port that is free for both UDP and TCP and not used by another test of this JVM. A test that finds a port
     * must release it ({@link Port#release()}, or by registering it as a JUnit extension).
     */
    static Port findUdpPort() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < 1000; i++) {
            int port = random.nextInt(FROM_PORT, TO_PORT + 1);
            if (RESERVED.add(port)) {
                if (isTcpPortFree(port) && isUdpPortFree(port)) {
                    return new Port(port);
                }
                RESERVED.remove(port);
            }
        }
        throw new IllegalStateException("Could not find a port that is free for both TCP and UDP");
    }

    private static boolean isTcpPortFree(int port) {
        try (ServerSocket socket = new ServerSocket(port)) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean isUdpPortFree(int port) {
        try (DatagramSocket socket = new DatagramSocket(port)) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * A reserved test port. As a {@code @RegisterExtension} field it is released after all tests of the class when the
     * field is static, and after each test when it is not.
     */
    static final class Port implements BeforeAllCallback, AfterEachCallback, AfterAllCallback, AutoCloseable {

        private final int port;
        private volatile boolean classScoped;

        private Port(int port) {
            this.port = port;
        }

        int getPort() {
            return port;
        }

        void release() {
            RESERVED.remove(port);
        }

        @Override
        public void beforeAll(ExtensionContext context) {
            // beforeAll only fires for a static @RegisterExtension field
            classScoped = true;
        }

        @Override
        public void afterEach(ExtensionContext context) {
            if (!classScoped) {
                release();
            }
        }

        @Override
        public void afterAll(ExtensionContext context) {
            release();
        }

        @Override
        public void close() {
            release();
        }

        @Override
        public String toString() {
            return Integer.toString(port);
        }
    }
}
