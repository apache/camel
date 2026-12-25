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
package org.apache.camel.component.stringtemplate;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class StringTemplateViaHeaderTest extends CamelTestSupport {

    private static final String TEMPLATE_URI
            = "string-template:org/apache/camel/component/stringtemplate/template.tm?allowTemplateFromHeader=true&allowContextMapAll=true";

    @Test
    public void testByHeaderTemplate() {
        Exchange response = template.request("direct:b", exchange -> {
            exchange.getIn().setHeader("name", "Sheldon");
            exchange.getIn().setHeader(StringTemplateConstants.STRINGTEMPLATE_TEMPLATE,
                    "Hi <headers.name>.");
        });

        assertEquals("Hi Sheldon.", response.getMessage().getBody());
        assertEquals("dummy",
                response.getMessage().getHeader(StringTemplateConstants.STRINGTEMPLATE_RESOURCE_URI));
        assertEquals("Sheldon", response.getMessage().getHeader("name"));
    }

    @Test
    public void testByHeaderUri() {
        Exchange response = template.request("direct:a", exchange -> {
            exchange.getIn().setBody("Monday");
            exchange.getIn().setHeader("name", "Christian");
            exchange.getIn().setHeader(StringTemplateConstants.STRINGTEMPLATE_RESOURCE_URI,
                    "org/apache/camel/component/stringtemplate/template.tm");
            exchange.setProperty("item", "7");
        });

        assertEquals("Dear Christian. You ordered item 7 on Monday.", response.getMessage().getBody());
        assertEquals("org/apache/camel/component/stringtemplate/template.tm",
                response.getMessage().getHeader(StringTemplateConstants.STRINGTEMPLATE_RESOURCE_URI));
        assertEquals("Christian", response.getMessage().getHeader("name"));
    }

    @Test
    public void testByHeaderUriKeepsSharedEndpointStarted() {
        // the endpoint that route c sends to
        StringTemplateEndpoint shared = context.getEndpoint(TEMPLATE_URI, StringTemplateEndpoint.class);
        assertTrue(shared.isStarted());

        Exchange response = template.request("direct:a", exchange -> {
            exchange.getIn().setBody("Monday");
            exchange.getIn().setHeader("name", "Christian");
            exchange.getIn().setHeader(StringTemplateConstants.STRINGTEMPLATE_RESOURCE_URI,
                    "org/apache/camel/component/stringtemplate/template.tm");
            exchange.setProperty("item", "7");
        });
        assertEquals("Dear Christian. You ordered item 7 on Monday.", response.getMessage().getBody());

        // the endpoint of the resource uri header is the one of route c, and it must still be started
        assertSame(shared, context.getEndpoint(TEMPLATE_URI));
        assertTrue(shared.isStarted());

        response = template.request("direct:c", exchange -> {
            exchange.getIn().setBody("Tuesday");
            exchange.getIn().setHeader("name", "Willem");
            exchange.setProperty("item", "8");
        });
        assertEquals("Dear Willem. You ordered item 8 on Tuesday.", response.getMessage().getBody());
    }

    @Test
    public void testByHeaderUriKeepsTheOptions() {
        Exchange response = template.request("direct:d", exchange -> {
            exchange.getIn().setBody("Monday");
            exchange.getIn().setHeader("name", "Christian");
            exchange.getIn().setHeader(StringTemplateConstants.STRINGTEMPLATE_RESOURCE_URI,
                    "org/apache/camel/component/stringtemplate/template.tm");
            exchange.setProperty("item", "7");
        });
        assertEquals("Dear Christian. You ordered item 7 on Monday.", response.getMessage().getBody());

        StringTemplateEndpoint endpoint = context.getEndpoint(
                "string-template:true?allowTemplateFromHeader=true&allowContextMapAll=true",
                StringTemplateEndpoint.class);
        StringTemplateEndpoint other = endpoint.findOrCreateEndpoint(endpoint.getEndpointUri(),
                "org/apache/camel/component/stringtemplate/template.tm");
        assertEquals("org/apache/camel/component/stringtemplate/template.tm", other.getResourceUri());
        assertTrue(other.isAllowTemplateFromHeader());
        assertTrue(other.isAllowContextMapAll());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("direct:a").to(
                        "string-template:dummy?allowTemplateFromHeader=true&allowContextMapAll=true");
                from("direct:b").to(
                        "string-template:dummy?allowTemplateFromHeader=true");
                from("direct:c").to(TEMPLATE_URI);
                from("direct:d").to("string-template:true?allowTemplateFromHeader=true&allowContextMapAll=true");
            }
        };
    }
}
