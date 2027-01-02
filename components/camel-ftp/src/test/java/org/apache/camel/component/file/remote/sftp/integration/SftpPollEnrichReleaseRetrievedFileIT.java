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

import java.io.InputStream;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.file.remote.FtpConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The download stream is closed when the file is completed by the original exchange, which does not have the header
 * with the stream.
 */
@EnabledIf(value = "org.apache.camel.test.infra.ftp.services.embedded.SftpUtil#hasRequiredAlgorithms('src/test/resources/hostkey.pem')")
class SftpPollEnrichReleaseRetrievedFileIT extends SftpServerTestSupport {

    private final List<InputStream> streams = new CopyOnWriteArrayList<>();

    @Test
    void streamWhenTheOriginalIsReturned() throws Exception {
        template.sendBodyAndHeader("file://" + service.getFtpRootDir(), "Hello", Exchange.FILE_NAME, "a.txt");

        Exchange out = template.request("direct:original", e -> e.getIn().setBody("Order"));

        assertNull(out.getException());
        assertEquals("Order", out.getMessage().getBody(String.class));
        assertEquals(1, streams.size());
        // nothing has read the stream, so it only has no content when it is closed
        assertEquals(-1, streams.get(0).read(), "The download stream should be closed");
        assertTrue(ftpFile("done/a.txt").toFile().exists(), "The file should be moved");
        assertFalse(ftpFile("a.txt").toFile().exists(), "The file should not be left to be polled again");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:original")
                        .pollEnrich("sftp://localhost:{{ftp.server.port}}/{{ftp.root.dir}}"
                                    + "?username=admin&password=admin&streamDownload=true&move=done&knownHostsFile="
                                    + service.getKnownHostsFile(),
                                10000, (oldExchange, newExchange) -> {
                                    streams.add(newExchange.getIn().getHeader(FtpConstants.REMOTE_FILE_INPUT_STREAM,
                                            InputStream.class));
                                    return oldExchange;
                                });
            }
        };
    }
}
