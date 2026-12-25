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
 * The batch resequencer with an xpath expression without a result type, so the values are NodeList objects.
 */
public class BatchResequencerXPathTest extends ContextTestSupport {

    @Test
    public void testResequenceByTheTextOfTheNodeList() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived(order("A"), order("B"), order("C"), order("D"));

        template.sendBody("direct:start", order("C"));
        template.sendBody("direct:start", order("A"));
        template.sendBody("direct:start", order("D"));
        template.sendBody("direct:start", order("B"));

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testNodeListWithTheSameTextIsADuplicate() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived(order("A"), order("B"), order("C"));

        template.sendBody("direct:start", order("C"));
        template.sendBody("direct:start", order("A"));
        template.sendBody("direct:start", order("B"));
        template.sendBody("direct:start", order("A"));

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testResequenceByTheTextContentOfAnElement() throws Exception {
        String a1 = orderWithIdElement("A1");
        String a10 = orderWithIdElement("A10");
        String a2 = orderWithIdElement("A2");
        String b = orderWithIdElement("B");

        MockEndpoint mock = getMockEndpoint("mock:result");
        // with its tags, <id>A1</id> comes after <id>A10</id>, as the character < comes after the character 0
        mock.expectedBodiesReceived(a1, a10, a2, b);

        template.sendBody("direct:element", a2);
        template.sendBody("direct:element", b);
        template.sendBody("direct:element", a10);
        template.sendBody("direct:element", a1);

        assertMockEndpointsSatisfied();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // the fourth message completes the batch, so the test does not wait for the timeout
                from("direct:start")
                        .resequence(xpath("/order/@id")).batch().size(4).timeout(60000)
                        .to("mock:result");

                from("direct:element")
                        .resequence(xpath("/order/id")).batch().size(4).timeout(60000)
                        .to("mock:result");
            }
        };
    }

    private static String order(String id) {
        return "<order id=\"" + id + "\"/>";
    }

    private static String orderWithIdElement(String id) {
        return "<order><id>" + id + "</id></order>";
    }
}
