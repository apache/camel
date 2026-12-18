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
package org.apache.camel.component.file;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;

public class FileRecursiveDepthTest extends ContextTestSupport {
    // write through a temp file in a hidden sub directory (skipped by the consumer) and rename it, so the consumer never
    // polls a partly written (empty) file
    private static final String PRODUCER_OPTIONS = "?tempFileName=.tmp/${file:name}";

    @Test
    public void testDepth() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceivedInAnyOrder("a2", "b2");

        template.sendBodyAndHeader(fileUri("depth" + PRODUCER_OPTIONS), "a", Exchange.FILE_NAME, "a.txt");
        template.sendBodyAndHeader(fileUri("depth" + PRODUCER_OPTIONS), "b", Exchange.FILE_NAME, "b.txt");
        template.sendBodyAndHeader(fileUri("depth/foo" + PRODUCER_OPTIONS), "a2", Exchange.FILE_NAME, "a2.txt");
        template.sendBodyAndHeader(fileUri("depth/foo/bar" + PRODUCER_OPTIONS), "a3", Exchange.FILE_NAME, "a.txt");
        template.sendBodyAndHeader(fileUri("depth/bar" + PRODUCER_OPTIONS), "b2", Exchange.FILE_NAME, "b2.txt");
        template.sendBodyAndHeader(fileUri("depth/bar/foo" + PRODUCER_OPTIONS), "b3", Exchange.FILE_NAME, "b.txt");

        // only expect 2 of the 6 sent, those at depth 2
        assertMockEndpointsSatisfied();
    }

    @Test
    public void testDepthMin2Max99() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");

        mock.expectedBodiesReceivedInAnyOrder("a2", "b2", "a3", "b3");

        template.sendBodyAndHeader(fileUri("depth2" + PRODUCER_OPTIONS), "a", Exchange.FILE_NAME, "a.txt");
        template.sendBodyAndHeader(fileUri("depth2" + PRODUCER_OPTIONS), "b", Exchange.FILE_NAME, "b.txt");
        template.sendBodyAndHeader(fileUri("depth2/bar" + PRODUCER_OPTIONS), "b2", Exchange.FILE_NAME, "b2.txt");
        template.sendBodyAndHeader(fileUri("depth2/foo" + PRODUCER_OPTIONS), "a2", Exchange.FILE_NAME, "a2.txt");
        template.sendBodyAndHeader(fileUri("depth2/foo/bar" + PRODUCER_OPTIONS), "a3", Exchange.FILE_NAME, "a3.txt");
        template.sendBodyAndHeader(fileUri("depth2/bar/foo" + PRODUCER_OPTIONS), "b3", Exchange.FILE_NAME, "b3.txt");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testMin1Max1() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");

        mock.expectedBodiesReceivedInAnyOrder("a", "b");

        template.sendBodyAndHeader(fileUri("depth3" + PRODUCER_OPTIONS), "a", Exchange.FILE_NAME, "a.txt");
        template.sendBodyAndHeader(fileUri("depth3" + PRODUCER_OPTIONS), "b", Exchange.FILE_NAME, "b.txt");
        template.sendBodyAndHeader(fileUri("depth3/foo" + PRODUCER_OPTIONS), "a2", Exchange.FILE_NAME, "a.txt");
        template.sendBodyAndHeader(fileUri("depth3/foo/bar" + PRODUCER_OPTIONS), "a3", Exchange.FILE_NAME, "a.txt");
        template.sendBodyAndHeader(fileUri("depth3/bar" + PRODUCER_OPTIONS), "b2", Exchange.FILE_NAME, "b.txt");
        template.sendBodyAndHeader(fileUri("depth3/bar/foo" + PRODUCER_OPTIONS), "b3", Exchange.FILE_NAME, "b.txt");

        assertMockEndpointsSatisfied();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {

                from(fileUri("depth?initialDelay=0&delay=10&recursive=true&minDepth=2&maxDepth=2"))
                        .convertBodyTo(String.class).to("mock:result");

                from(fileUri("depth2?initialDelay=0&delay=10&recursive=true&minDepth=2&maxDepth=99"))
                        .convertBodyTo(String.class).to("mock:result");

                from(fileUri("depth3?initialDelay=0&delay=10&recursive=true&minDepth=1&maxDepth=1"))
                        .convertBodyTo(String.class).to("mock:result");
            }
        };
    }
}
