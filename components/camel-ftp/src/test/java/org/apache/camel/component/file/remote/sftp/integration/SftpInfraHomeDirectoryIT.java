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
package org.apache.camel.component.file.remote.sftp.integration;

import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.test.infra.ftp.services.embedded.SftpEmbeddedInfraService;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The SFTP server that camel infra run sftp starts (the no-arg service) prints the folder in which it resolves relative
 * paths (homeDirectory), and its endpointUri and connectionBase use the sftp scheme.
 */
public class SftpInfraHomeDirectoryIT extends CamelTestSupport {

    private final SftpEmbeddedInfraService service = new SftpEmbeddedInfraService();

    @BeforeEach
    void startServer() {
        service.initialize();
    }

    @AfterEach
    void stopServer() {
        service.shutdown();
    }

    @Test
    public void testHomeDirectoryIsWhereRelativePathsAre() throws Exception {
        assertEquals("sftp:localhost:" + service.port(), service.connectionBase());
        assertTrue(service.endpointUri().startsWith("sftp:localhost:" + service.port() + "/"), service.endpointUri());

        // a file put into the printed folder is found with a relative directory name
        Path inbox = Path.of(service.homeDirectory(), "target", "sftp-home-directory-it", "inbox");
        Files.createDirectories(inbox);
        Files.writeString(inbox.resolve("hello.txt"), "Hello World");

        String body = consumer.receiveBody("sftp:localhost:" + service.port() + "/target/sftp-home-directory-it/inbox"
                                           + "?username=admin&password=admin&useUserKnownHostsFile=false"
                                           + "&strictHostKeyChecking=no&noop=true&initialDelay=0",
                10000, String.class);
        assertEquals("Hello World", body);
    }
}
