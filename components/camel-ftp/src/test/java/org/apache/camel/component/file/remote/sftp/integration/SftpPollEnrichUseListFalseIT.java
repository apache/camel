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

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

/**
 * The fileName of a pollEnrich that gets the file without listing the directory can use the message being enriched.
 */
@EnabledIf(value = "org.apache.camel.test.infra.ftp.services.embedded.SftpUtil#hasRequiredAlgorithms('src/test/resources/hostkey.pem')")
class SftpPollEnrichUseListFalseIT extends SftpServerTestSupport {

    @Test
    void fileNameFromTheBody() throws Exception {
        sendPrice("direct:body", "mug", null);
    }

    @Test
    void fileNameFromAHeader() throws Exception {
        sendPrice("direct:header", "ignored", "mug");
    }

    private void sendPrice(String endpoint, String body, String item) throws Exception {
        template.sendBodyAndHeader("file://" + service.getFtpRootDir(), "12 EUR", Exchange.FILE_NAME, "mug.txt");

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("12 EUR");

        template.sendBodyAndHeader(endpoint, body, "item", item);

        MockEndpoint.assertIsSatisfied(context);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                String uri = "sftp://localhost:{{ftp.server.port}}/{{ftp.root.dir}}?username=admin&password=admin"
                             + "&useList=false&noop=true&idempotent=false&knownHostsFile=" + service.getKnownHostsFile();

                from("direct:body").pollEnrich().simple(uri + "&fileName=${body}.txt").timeout(5000)
                        .convertBodyTo(String.class).to("mock:result");
                from("direct:header").pollEnrich().simple(uri + "&fileName=${header.item}.txt").timeout(5000)
                        .convertBodyTo(String.class).to("mock:result");
            }
        };
    }
}
