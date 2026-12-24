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
package org.apache.camel.component.xj;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

/**
 * allowStAX is not an option of xj (xj always uses StAX), but a URI that still sets it creates the endpoint, and the
 * transformation works as without it.
 */
public class XJAllowStAXTest extends CamelTestSupport {

    @Test
    public void testXml2JsonWithAllowStAXFalse() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:x2j");
        mock.expectedBodiesReceived("{\"#text\":\"world!\"}");

        template.sendBody("direct:x2j", "<hello>world!</hello>");

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testJson2XmlWithAllowStAXFalse() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:j2x");
        mock.expectedMessageCount(1);
        mock.message(0).body(String.class).contains("world!");

        template.sendBody("direct:j2x", "{\"hello\": \"world!\"}");

        MockEndpoint.assertIsSatisfied(context);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:x2j")
                        .to("xj:identity?transformDirection=XML2JSON&allowStAX=false")
                        .to("mock:x2j");

                from("direct:j2x")
                        .to("xj:identity?transformDirection=JSON2XML&allowStAX=false")
                        .to("mock:j2x");
            }
        };
    }
}
