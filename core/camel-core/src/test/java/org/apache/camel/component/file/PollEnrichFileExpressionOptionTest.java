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

import java.util.Map;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * pollEnrich with a dynamic file uri keeps the uri text of the options that the file consumer evaluates.
 */
public class PollEnrichFileExpressionOptionTest extends ContextTestSupport {

    @Test
    public void testFilterWithHeaderValue() throws Exception {
        getMockEndpoint("mock:result").expectedBodiesReceived("Hello World");

        template.sendBodyAndHeader(fileUri(), "Hello World", Exchange.FILE_NAME, "hello.txt");

        template.sendBodyAndHeader("direct:start", "Trigger", "wanted", "hello.txt");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testFilterHeaderTextIsUsedAsGiven() throws Exception {
        // the header is compared as text with the file name, so no file matches
        getMockEndpoint("mock:result").expectedMessageCount(1);
        getMockEndpoint("mock:result").message(0).body().isNull();

        template.sendBodyAndHeader(fileUri(), "Hello World", Exchange.FILE_NAME, "hello.txt");

        template.sendBodyAndHeaders("direct:start", "Trigger", Map.of("wanted", "${header.other}", "other", "hello.txt"));

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testOptionNotInUriIsRejected() {
        template.sendBodyAndHeader(fileUri(), "Hello World", Exchange.FILE_NAME, "hello.txt");

        Map<String, Object> headers = Map.of("name", "hello.txt&move=${header.other}", "other", "done");
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeaders("direct:name", "Trigger", headers));
        assertInstanceOf(ResolveEndpointFailedException.class, e.getCause());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("direct:start")
                        .pollEnrich().simple(fileUri() + "?initialDelay=0&filterFile=${file:name} == ${header.wanted}")
                        .timeout(1000).end()
                        .to("mock:result");

                from("direct:name")
                        .pollEnrich().simple(fileUri() + "?initialDelay=0&fileName=${header.name}").timeout(1000).end()
                        .to("mock:result");
            }
        };
    }

}
