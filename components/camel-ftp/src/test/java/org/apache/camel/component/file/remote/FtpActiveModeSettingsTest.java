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
import java.net.UnknownHostException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.BindToRegistry;
import org.apache.camel.component.file.GenericFileOperationFailedException;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.commons.net.ftp.FTPClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Connecting resets the active mode settings of the FTPClient of Apache Commons Net (its initDefaults), so the
 * activePortRange option and the ftpClient.activeExternalIPAddress and ftpClient.reportActiveExternalIPAddress
 * parameters must be applied after each connect, or the client uses a port and an address of its own choosing.
 */
class FtpActiveModeSettingsTest extends CamelTestSupport {

    private static final Set<String> ACTIVE_MODE_SETTINGS = Set.of(
            "activePortRange 10000-19999", "activeExternalIPAddress 127.0.0.2", "reportActiveExternalIPAddress 127.0.0.3");

    @BindToRegistry("client")
    private final RecordingFtpClient client = new RecordingFtpClient();

    private final FakeFtpServer server;

    FtpActiveModeSettingsTest() throws IOException {
        server = new FakeFtpServer();
    }

    @AfterEach
    void closeServer() throws IOException {
        server.close();
    }

    @Test
    void activeModeSettingsAreAppliedAfterEachConnect() throws Exception {
        RemoteFileOperations<?> operations = operations("&ftpClient.activeExternalIPAddress=127.0.0.2"
                                                        + "&ftpClient.reportActiveExternalIPAddress=127.0.0.3");
        try {
            operations.connect(configuration(), null);
            assertEquals(ACTIVE_MODE_SETTINGS, client.settingsAfterLastConnect());

            // connecting again (disconnect also resets the settings) applies them again
            operations.disconnect();
            operations.connect(configuration(), null);
            assertEquals(ACTIVE_MODE_SETTINGS, client.settingsAfterLastConnect());
        } finally {
            operations.disconnect();
        }
    }

    @Test
    void addressParametersAreFoundWhateverTheirCase() throws Exception {
        // the ftpClient.* parameters are bound to the client ignoring case, so they must be read again the same way
        RemoteFileOperations<?> operations = operations("&ftpClient.activeexternalipaddress=127.0.0.2"
                                                        + "&ftpClient.ReportActiveExternalIpAddress=127.0.0.3");
        try {
            operations.connect(configuration(), null);
            assertEquals(ACTIVE_MODE_SETTINGS, client.settingsAfterLastConnect());
        } finally {
            operations.disconnect();
        }
    }

    @Test
    void addressThatNoLongerResolvesFailsTheConnectAndDisconnects() throws Exception {
        RemoteFileOperations<?> operations = operations("&ftpClient.activeExternalIPAddress=127.0.0.2");
        // the address resolved when the operations were created, but not after connecting
        client.failToResolveAfterConnect = true;

        GenericFileOperationFailedException e = assertThrows(GenericFileOperationFailedException.class,
                () -> operations.connect(configuration(), null));

        assertTrue(e.getMessage().startsWith("Cannot resolve the address of ftpClient.activeExternalIPAddress"),
                e.getMessage());
        assertNotNull(ObjectHelper.getException(UnknownHostException.class, e));
        assertFalse(client.isConnected(), "The connection must be closed, as the client is not logged in");
    }

    @ParameterizedTest
    @ValueSource(strings = { "5000-1000", "0-2000", "60000-70000" })
    void invalidActivePortRangeFails(String range) {
        // the FTP client silently ignored such a range, or failed at the first data connection
        FtpEndpoint<?> endpoint = context.getEndpoint("ftp://localhost/dir?activePortRange=" + range, FtpEndpoint.class);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, endpoint::createRemoteFileOperations);
        assertEquals("The option activePortRange must be min-max with 1 <= min <= max <= 65535, was: " + range,
                e.getMessage());
    }

    @Test
    void ftpsUsesActivePortRange() throws Exception {
        // ftps did not read the option at all (FtpsOperations connects through FtpOperations.doConnect)
        FtpsEndpoint endpoint = context.getEndpoint("ftps://localhost/dir?activePortRange=10000-19999"
                                                    + "&ftpClient.activeExternalIPAddress=127.0.0.2",
                FtpsEndpoint.class);
        endpoint.createRemoteFileOperations();

        RecordingFtpClient other = new RecordingFtpClient();
        endpoint.applyActiveModeSettings(other);

        assertEquals(Set.of("activePortRange 10000-19999", "activeExternalIPAddress 127.0.0.2"), Set.copyOf(other.events));
    }

    private RemoteFileOperations<?> operations(String parameters) throws Exception {
        return endpoint(parameters).createRemoteFileOperations();
    }

    private FtpEndpoint<?> endpoint(String parameters) {
        return context.getEndpoint("ftp://admin@localhost:" + server.port() + "/dir?password=admin"
                                   + "&activePortRange=10000-19999&ftpClient=#client" + parameters,
                FtpEndpoint.class);
    }

    private RemoteFileConfiguration configuration() {
        return endpoint("").getConfiguration();
    }

    static final class RecordingFtpClient extends FTPClient {

        final List<String> events = new CopyOnWriteArrayList<>();
        volatile boolean failToResolveAfterConnect;

        @Override
        protected void _connectAction_() throws IOException {
            super._connectAction_();
            events.add("connected");
        }

        @Override
        public void setActivePortRange(int minPort, int maxPort) {
            super.setActivePortRange(minPort, maxPort);
            events.add("activePortRange " + minPort + "-" + maxPort);
        }

        @Override
        public void setActiveExternalIPAddress(String ipAddress) throws UnknownHostException {
            if (failToResolveAfterConnect && events.contains("connected")) {
                throw new UnknownHostException(ipAddress);
            }
            super.setActiveExternalIPAddress(ipAddress);
            events.add("activeExternalIPAddress " + ipAddress);
        }

        @Override
        public void setReportActiveExternalIPAddress(String ipAddress) throws UnknownHostException {
            super.setReportActiveExternalIPAddress(ipAddress);
            events.add("reportActiveExternalIPAddress " + ipAddress);
        }

        Set<String> settingsAfterLastConnect() {
            List<String> after = events.subList(events.lastIndexOf("connected") + 1, events.size());
            assertEquals(Set.copyOf(after).size(), after.size(), "Each setting is applied once: " + after);
            return Set.copyOf(after);
        }
    }
}
