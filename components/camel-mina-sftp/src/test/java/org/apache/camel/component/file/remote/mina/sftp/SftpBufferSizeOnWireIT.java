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
package org.apache.camel.component.file.remote.mina.sftp;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.infra.ftp.services.embedded.SftpEmbeddedService;
import org.apache.sshd.server.session.ServerSession;
import org.apache.sshd.sftp.server.FileHandle;
import org.apache.sshd.sftp.server.SftpEventListener;
import org.apache.sshd.sftp.server.SftpSubsystemFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * On-the-wire integration test proving that readBufferSize and writeBufferSize are actually honoured by the SFTP
 * transfer (CAMEL-27915). A custom {@link SftpEmbeddedService} subclass records the maximum {@code dataLen} seen in
 * {@link SftpEventListener#reading} and {@link SftpEventListener#writing} callbacks.
 */
@EnabledIf(value = "org.apache.camel.test.infra.ftp.services.embedded.SftpUtil#hasRequiredAlgorithms('src/test/resources/sftp/hostkey.pem')")
public class SftpBufferSizeOnWireIT extends BaseServerTestSupport {

    private static final int BUFFER_SIZE = 4096;
    private static final int FILE_SIZE = 300 * 1024; // 300 KB

    @RegisterExtension
    RecordingDataLenSftpService service = new RecordingDataLenSftpService();

    @Test
    void writeBufferSizeHonouredOnWire() throws Exception {
        byte[] payload = new byte[FILE_SIZE];
        for (int i = 0; i < payload.length; i++) {
            payload[i] = (byte) (i & 0xFF);
        }

        String uri = "mina-sftp://localhost:" + service.getPort() + "/" + service.getFtpRootDir()
                     + "?username=admin&password=admin&disconnect=true&knownHostsFile="
                     + service.getKnownHostsFile()
                     + "&writeBufferSize=" + BUFFER_SIZE;

        template.sendBodyAndHeader(uri, payload, Exchange.FILE_NAME, "write-test.bin");

        int maxWrite = service.getMaxWriteDataLen();
        assertTrue(maxWrite > 0, "Server should have observed at least one write");
        // MINA SSHD prepends a 5-byte SSH packet header to each write, so the data payload
        // seen in the SftpEventListener is slightly smaller than writeBufferSize.
        assertTrue(maxWrite <= BUFFER_SIZE,
                "Max write chunk on the wire (" + maxWrite + ") should not exceed writeBufferSize=" + BUFFER_SIZE);
        assertTrue(maxWrite >= BUFFER_SIZE - 64,
                "Max write chunk on the wire (" + maxWrite + ") should be close to writeBufferSize=" + BUFFER_SIZE
                                                 + " (within 64 bytes for SSH packet header overhead)");
    }

    @Test
    void readBufferSizeHonouredOnWire() throws Exception {
        // Write a 300KB file into the SFTP root directory
        Path targetFile = service.getFtpRootDir().resolve("read-test.bin");
        byte[] payload = new byte[FILE_SIZE];
        for (int i = 0; i < payload.length; i++) {
            payload[i] = (byte) (i & 0xFF);
        }
        Files.write(targetFile, payload);

        service.resetMaxReadDataLen();

        MockEndpoint mock = getMockEndpoint("mock:read-result");
        mock.expectedMessageCount(1);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("mina-sftp://localhost:" + service.getPort() + "/" + service.getFtpRootDir()
                     + "?username=admin&password=admin&disconnect=true&knownHostsFile="
                     + service.getKnownHostsFile()
                     + "&readBufferSize=" + BUFFER_SIZE
                     + "&noop=true")
                        .routeId("read-route").to("mock:read-result");
            }
        });

        // a stall of the first SSH connection (connect timeout is 10s) is retried by the next poll,
        // so give it more than the default 10 seconds when the build machine is loaded
        MockEndpoint.assertIsSatisfied(context, 30, TimeUnit.SECONDS);

        int maxRead = service.getMaxReadDataLen();
        assertTrue(maxRead > 0, "Server should have observed at least one read");
        // For reads, MINA SSHD sends the full readBufferSize as the requested data length in each
        // SSH_FXP_READ packet; the server records exactly that value in the SftpEventListener callback.
        assertEquals(BUFFER_SIZE, maxRead,
                "Max read chunk on the wire should be exactly readBufferSize=" + BUFFER_SIZE);
    }

    /**
     * Embedded SFTP service that records the maximum {@code dataLen} observed in writing and reading callbacks.
     */
    static class RecordingDataLenSftpService extends SftpEmbeddedService {

        private final AtomicInteger maxWriteDataLen = new AtomicInteger(0);
        private final AtomicInteger maxReadDataLen = new AtomicInteger(0);

        @Override
        public void setUpServer() throws Exception {
            super.setUpServer();
            SftpSubsystemFactory factory = (SftpSubsystemFactory) sshd.getSubsystemFactories().get(0);
            factory.addSftpEventListener(new SftpEventListener() {
                @Override
                public void writing(
                        ServerSession session, String remoteHandle, FileHandle localHandle,
                        long offset, byte[] data, int dataOffset, int dataLen) {
                    maxWriteDataLen.accumulateAndGet(dataLen, Math::max);
                }

                @Override
                public void reading(
                        ServerSession session, String remoteHandle, FileHandle localHandle,
                        long offset, byte[] data, int dataOffset, int dataLen) {
                    maxReadDataLen.accumulateAndGet(dataLen, Math::max);
                }
            });
        }

        int getMaxWriteDataLen() {
            return maxWriteDataLen.get();
        }

        int getMaxReadDataLen() {
            return maxReadDataLen.get();
        }

        void resetMaxReadDataLen() {
            maxReadDataLen.set(0);
        }
    }
}
