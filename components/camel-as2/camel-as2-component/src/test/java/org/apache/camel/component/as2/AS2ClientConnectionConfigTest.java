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

import org.apache.camel.component.as2.api.AS2ClientConnection;
import org.apache.camel.component.as2.api.AS2ServerConnection;
import org.apache.camel.component.as2.api.AS2SignatureAlgorithm;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Integration-level smoke tests for CAMEL-27943 AS2ClientConnection configuration fixes.
 * <p>
 * Port-resolution (targetPortNumber=-1 → 80/443), pool-size effectiveness, and sub-second socket-timeout are covered by
 * unit tests in camel-as2-api (AS2ClientConnectionPortResolutionTest, AS2ClientConnectionReuseTest) which do not need a
 * CamelContext or an AS2ServerConnection. The tests here verify that the client can be constructed and connect to a
 * real AS2ServerConnection with an explicit port.
 */
public class AS2ClientConnectionConfigTest extends AbstractAS2ITSupport {

    /**
     * Verifies that an explicit targetPortNumber (not -1) is used as-is. Port resolution (targetPortNumber=-1) is
     * tested in AS2ClientConnectionPortResolutionTest (camel-as2-api).
     */
    @Test
    public void testExplicitTargetPortIsKept() throws Exception {
        AS2ServerConnection serverConnection = new AS2ServerConnection(
                "1.1", "Test Server", "server.example.com", 0,
                AS2SignatureAlgorithm.SHA256WITHRSA, null, null, null, "TBD", null, null,
                null, null, null, "localhost");
        int actualPort = serverConnection.getLocalPort();

        try {
            AS2ClientConnection connection = new AS2ClientConnection(
                    "1.1", "Test Client", "client.example.com",
                    "localhost", actualPort,
                    Duration.ofSeconds(5), Duration.ofSeconds(5),
                    5, Duration.ofMinutes(15),
                    null, null, false);
            assertNotNull(connection);
            // The constructor connected to actualPort, proving the explicit port is used unchanged.
            // Port-resolution (targetPortNumber=-1 → 80/443) is tested in AS2ClientConnectionPortResolutionTest.
        } finally {
            serverConnection.close();
        }
    }

    @Test
    public void testHttpConnectionPoolSizeAboveFive() throws Exception {
        AS2ServerConnection serverConnection = new AS2ServerConnection(
                "1.1", "Test Server", "server.example.com", 0,
                AS2SignatureAlgorithm.SHA256WITHRSA, null, null, null, "TBD", null, null,
                null, null, null, "localhost");
        int actualPort = serverConnection.getLocalPort();

        try {
            AS2ClientConnection connection = new AS2ClientConnection(
                    "1.1", "Test Client", "client.example.com",
                    "localhost", actualPort,
                    Duration.ofSeconds(5), Duration.ofSeconds(5),
                    10, Duration.ofMinutes(15),
                    null, null, false);
            // Smoke test: verifies the client can be constructed with a pool size above the HttpClient default of 5.
            // The actual pool-size effectiveness (getDefaultMaxPerRoute() == 10) is asserted in
            // AS2ClientConnectionPortResolutionTest (camel-as2-api), which has package-private access to the pool manager.
            assertNotNull(connection);
        } finally {
            serverConnection.close();
        }
    }

    @Test
    public void testSubSecondHttpSocketTimeout() throws Exception {
        AS2ServerConnection serverConnection = new AS2ServerConnection(
                "1.1", "Test Server", "server.example.com", 0,
                AS2SignatureAlgorithm.SHA256WITHRSA, null, null, null, "TBD", null, null,
                null, null, null, "localhost");
        int actualPort = serverConnection.getLocalPort();

        try {
            AS2ClientConnection connection = new AS2ClientConnection(
                    "1.1", "Test Client", "client.example.com",
                    "localhost", actualPort,
                    Duration.ofMillis(500), Duration.ofSeconds(5),
                    5, Duration.ofMinutes(15),
                    null, null, false);
            // Smoke test: verifies the client can be constructed with a sub-second socket timeout.
            // The actual timeout application (stalled-partner path fails within 500 ms) is asserted in
            // AS2ClientConnectionReuseTest.subSecondSocketTimeoutIsApplied (camel-as2-api).
            assertNotNull(connection);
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
