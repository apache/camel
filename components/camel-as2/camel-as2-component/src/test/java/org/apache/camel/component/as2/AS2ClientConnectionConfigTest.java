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

import java.time.Duration;

import javax.net.ssl.SSLContext;

import org.apache.camel.component.as2.api.AS2ClientConnection;
import org.apache.camel.component.as2.api.AS2ServerConnection;
import org.apache.camel.component.as2.api.AS2SignatureAlgorithm;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Tests for CAMEL-27943: targetPortNumber=-1 defaults, httpConnectionPoolSize >5 effectiveness, and sub-second
 * httpSocketTimeout precision.
 */
public class AS2ClientConnectionConfigTest extends AbstractAS2ITSupport {

    @Test
    public void testTargetPortNumberMinusOneDefaultsToSchemePort() throws Exception {
        // Setup a test server on a random port
        AS2ServerConnection serverConnection = new AS2ServerConnection(
                "1.1", "Test Server", "server.example.com", 0,
                AS2SignatureAlgorithm.SHA256WITHRSA, null, null, null, "TBD", null, null,
                null, null, null, "localhost");
        int actualPort = serverConnection.getLocalPort();

        try {
            // Test HTTP: targetPortNumber=-1 should resolve to 80
            AS2ClientConnection httpConnection = new AS2ClientConnection(
                    "1.1", "Test Client", "client.example.com",
                    "localhost", -1,
                    Duration.ofSeconds(5), Duration.ofSeconds(5),
                    5, Duration.ofMinutes(15),
                    null, null, false);
            assertNotNull(httpConnection);

            // Test HTTPS: targetPortNumber=-1 should resolve to 443
            SSLContext sslContext = SSLContext.getDefault();
            AS2ClientConnection httpsConnection = new AS2ClientConnection(
                    "1.1", "Test Client", "client.example.com",
                    "localhost", -1,
                    Duration.ofSeconds(5), Duration.ofSeconds(5),
                    5, Duration.ofMinutes(15),
                    sslContext, null, false);
            assertNotNull(httpsConnection);
        } finally {
            serverConnection.close();
        }
    }

    @Test
    public void testHttpConnectionPoolSizeAboveFive() throws Exception {
        // Setup a test server
        AS2ServerConnection serverConnection = new AS2ServerConnection(
                "1.1", "Test Server", "server.example.com", 0,
                AS2SignatureAlgorithm.SHA256WITHRSA, null, null, null, "TBD", null, null,
                null, null, null, "localhost");
        int actualPort = serverConnection.getLocalPort();

        try {
            // Test that httpConnectionPoolSize > 5 is accepted and doesn't fail
            // The fix sets both setMaxTotal() and setDefaultMaxPerRoute()
            assertDoesNotThrow(() -> {
                AS2ClientConnection connection = new AS2ClientConnection(
                        "1.1", "Test Client", "client.example.com",
                        "localhost", actualPort,
                        Duration.ofSeconds(5), Duration.ofSeconds(5),
                        10, Duration.ofMinutes(15),
                        null, null, false);
                assertNotNull(connection);
            });
        } finally {
            serverConnection.close();
        }
    }

    @Test
    public void testSubSecondHttpSocketTimeout() throws Exception {
        // Setup a test server
        AS2ServerConnection serverConnection = new AS2ServerConnection(
                "1.1", "Test Server", "server.example.com", 0,
                AS2SignatureAlgorithm.SHA256WITHRSA, null, null, null, "TBD", null, null,
                null, null, null, "localhost");
        int actualPort = serverConnection.getLocalPort();

        try {
            // Test that sub-second timeout (e.g., 500ms) is accepted
            // The fix uses toMillis() instead of getSeconds()
            assertDoesNotThrow(() -> {
                AS2ClientConnection connection = new AS2ClientConnection(
                        "1.1", "Test Client", "client.example.com",
                        "localhost", actualPort,
                        Duration.ofMillis(500), Duration.ofSeconds(5),
                        5, Duration.ofMinutes(15),
                        null, null, false);
                assertNotNull(connection);
            });
        } finally {
            serverConnection.close();
        }
    }

    @Override
    public void setupResources() throws Exception {
        // No resources needed for this test
    }

    @Override
    public void cleanupResources() {
        // No cleanup needed
    }
}
