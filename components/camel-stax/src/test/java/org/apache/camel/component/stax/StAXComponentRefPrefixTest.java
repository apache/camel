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
package org.apache.camel.component.stax;

import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * The contentHandlerClass accepts the #bean:, #type: and #class: prefixes of a reference, not only #name.
 */
public class StAXComponentRefPrefixTest extends CamelTestSupport {

    private static final String XML = "<records><record key=\"1\">a</record><record key=\"2\">b</record></records>";

    @BindToRegistry("myHandler")
    private final CountingHandler handler = new CountingHandler();

    @Override
    public RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:name").to("stax:#myHandler");
                from("direct:bean").to("stax:#bean:myHandler");
                from("direct:type").to("stax:#type:" + CountingHandler.class.getName());
                from("direct:class").to("stax:#class:" + CountingHandler.class.getName());
            }
        };
    }

    @Test
    public void testName() {
        assertSame(handler, template.requestBody("direct:name", XML));
    }

    @Test
    public void testBeanPrefix() {
        assertSame(handler, template.requestBody("direct:bean", XML));
    }

    @Test
    public void testTypePrefix() {
        assertSame(handler, template.requestBody("direct:type", XML));
    }

    @Test
    public void testClassPrefix() {
        Object body = template.requestBody("direct:class", XML);
        CountingHandler created = assertInstanceOf(CountingHandler.class, body);
        assertNotSame(handler, created);
        assertEquals(3, created.getNumber());
    }
}
