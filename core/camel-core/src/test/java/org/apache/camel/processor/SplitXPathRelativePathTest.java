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
import org.apache.camel.support.builder.Namespaces;
import org.junit.jupiter.api.Test;

/**
 * An xpath inside a split that splits with xpath evaluates each part as a document of its own, with the node as its
 * root element: a relative path starts at that document, above the root element, and finds nothing (CAMEL-28886). The
 * XPath Language and Split EIP docs say so.
 */
public class SplitXPathRelativePathTest extends ContextTestSupport {

    private static final String STOCK = "<stock xmlns=\"urn:acme:stock\">"
                                        + "<item sku=\"CAMEL-MUG\"><available>42</available></item>"
                                        + "<item sku=\"CAMEL-CAP\"><available>7</available></item>"
                                        + "</stock>";

    @Test
    public void testPathsInsideSplit() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:split");
        mock.expectedMessageCount(2);
        // from the root element of the part
        mock.expectedHeaderValuesReceivedInAnyOrder("sku", "CAMEL-MUG", "CAMEL-CAP");
        mock.expectedHeaderValuesReceivedInAnyOrder("available", "42", "7");
        mock.expectedHeaderValuesReceivedInAnyOrder("line", "Stock CAMEL-MUG: 42", "Stock CAMEL-CAP: 7");
        // a relative path starts at the document, which has no attribute sku and no child element available
        mock.allMessages().header("relativeSku").isEqualTo("");
        mock.allMessages().header("relativeAvailable").isEqualTo("");
        mock.allMessages().header("relativeLine").isEqualTo("Stock : ");

        template.sendBody("direct:start", STOCK);

        assertMockEndpointsSatisfied();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                Namespaces ns = new Namespaces("s", "urn:acme:stock");

                from("direct:start")
                        .split(xpath("//s:item", ns))
                        .setHeader("sku", xpath("/*/@sku", String.class, ns))
                        .setHeader("available", xpath("/s:item/s:available", String.class, ns))
                        .setHeader("line", xpath("concat('Stock ', /*/@sku, ': ', /*/s:available)", String.class, ns))
                        .setHeader("relativeSku", xpath("@sku", String.class, ns))
                        .setHeader("relativeAvailable", xpath("s:available", String.class, ns))
                        .setHeader("relativeLine", xpath("concat('Stock ', @sku, ': ', s:available)", String.class, ns))
                        .to("mock:split");
            }
        };
    }
}
