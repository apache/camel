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
package org.apache.camel.processor;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;

/**
 * The batch resequencer with values that have decimals.
 */
public class BatchResequencerDecimalsTest extends ContextTestSupport {

    @Test
    public void testResequenceNumbersWithDecimals() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("1.2", "1.5", "1.9", "2.9");

        // 1.9, 1.2 and 1.5 convert to the same Long value
        sendWithPrice("direct:start", 1.9);
        sendWithPrice("direct:start", 1.2);
        sendWithPrice("direct:start", 2.9);
        sendWithPrice("direct:start", 1.5);

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testNumbersWithTheSameValueAreDuplicates() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        // 2 and 2.0 have the same value, so the batch keeps the first of them
        mock.expectedBodiesReceived("1.5", "2", "2.5");

        sendWithPrice("direct:start", 2.5);
        sendWithPrice("direct:start", 2);
        sendWithPrice("direct:start", 2.0);
        sendWithPrice("direct:start", 1.5);

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testResequenceNumbersWithDecimalsAndAllowDuplicates() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        // the two messages with 1.9 keep their order of arrival
        mock.expectedBodiesReceived("1.2", "1.9 first", "1.9 second");

        template.sendBodyAndHeader("direct:duplicates", "1.9 first", "price", 1.9);
        template.sendBodyAndHeader("direct:duplicates", "1.2", "price", 1.2);
        template.sendBodyAndHeader("direct:duplicates", "1.9 second", "price", 1.9);

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testStringsWithDecimalsAreResequencedAsText() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        // as texts, 10.5 comes first, as the character 1 comes before the character 9
        mock.expectedBodiesReceived("10.5", "9.25", "9.5");

        sendWithPrice("direct:text", "9.5");
        sendWithPrice("direct:text", "10.5");
        sendWithPrice("direct:text", "9.25");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testStringsAreResequencedAsNumbersWithConvertTo() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("9.25", "9.5", "10.5");

        // as numbers, 9.5 and 9.25 convert to the same Long value
        sendWithPrice("direct:convert", "9.5");
        sendWithPrice("direct:convert", "10.5");
        sendWithPrice("direct:convert", "9.25");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testNumbersAreResequencedWithoutTheirDecimalsWithConvertTo() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        // as Long values, 1.9 and 1.2 are both 1, so the batch keeps the first of them
        mock.expectedBodiesReceived("1.9", "2.5");

        sendWithPrice("direct:long", 2.5);
        sendWithPrice("direct:long", 1.9);
        sendWithPrice("direct:long", 1.2);

        assertMockEndpointsSatisfied();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // the last message of a test completes the batch, so the test does not wait for the timeout
                from("direct:start")
                        .resequence(header("price")).batch().size(4).timeout(60000)
                        .to("mock:result");

                from("direct:duplicates")
                        .resequence(header("price")).batch().size(3).timeout(60000).allowDuplicates()
                        .to("mock:result");

                from("direct:text")
                        .resequence(header("price")).batch().size(3).timeout(60000)
                        .to("mock:result");

                from("direct:convert")
                        .resequence(header("price").convertTo(Double.class)).batch().size(3).timeout(60000)
                        .to("mock:result");

                from("direct:long")
                        .resequence(header("price").convertTo(Long.class)).batch().size(3).timeout(60000)
                        .to("mock:result");
            }
        };
    }

    private void sendWithPrice(String uri, Object price) {
        // the body is the text of the price, so the expected bodies show the order
        template.sendBodyAndHeader(uri, String.valueOf(price), "price", price);
    }
}
