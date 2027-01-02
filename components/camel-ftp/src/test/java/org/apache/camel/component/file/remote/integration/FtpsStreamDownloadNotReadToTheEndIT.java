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
package org.apache.camel.component.file.remote.integration;

import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * As {@link FtpStreamDownloadNotReadToTheEndIT}, where the data connection that is closed early uses TLS.
 */
@EnabledIf(value = "org.apache.camel.test.infra.ftp.services.embedded.FtpsUtil#hasRequiredAlgorithms")
class FtpsStreamDownloadNotReadToTheEndIT extends FtpsServerExplicitSSLWithoutClientAuthTestSupport {

    @Test
    void unreadFileIsMoved() throws Exception {
        Path dir = Files.createDirectories(service.ftpFile("move"));
        for (String name : new String[] { "a.bin", "b.bin" }) {
            try (RandomAccessFile file = new RandomAccessFile(dir.resolve(name).toFile(), "rw")) {
                file.setLength(50 * 1024 * 1024L);
            }
        }

        context.getRouteController().startRoute("move");

        for (String name : new String[] { "a.bin", "b.bin" }) {
            await().atMost(30, TimeUnit.SECONDS).until(() -> Files.exists(dir.resolve("done").resolve(name)));
            assertFalse(Files.exists(dir.resolve(name)), "The file should not be left to be polled again");
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("ftps://admin@localhost:" + service.getPort() + "/move?password=admin&stepwise=false"
                     + "&streamDownload=true&sortBy=file:name&initialDelay=0&delay=60000&move=done"
                     + "&disableSecureDataChannelDefaults=true&securityProtocol=TLSv1.2&implicit=false"
                     + TRUST_STORE_OPTIONS)
                        .routeId("move").autoStartup(false).noStreamCaching()
                        .log("got ${file:name}");
            }
        };
    }
}
