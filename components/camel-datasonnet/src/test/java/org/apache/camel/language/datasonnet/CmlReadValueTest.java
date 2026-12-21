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
package org.apache.camel.language.datasonnet;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.converter.stream.ByteArrayInputStreamCache;
import org.apache.camel.converter.stream.InputStreamCache;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * cml.header(), cml.variable() and cml.exchangeProperty() with a media type read the value as structured data.
 */
public class CmlReadValueTest extends CamelTestSupport {

    private static final String JSON = "{\"name\":\"bob\",\"tags\":[\"a\",\"b\"]}";
    private static final String XML = "<order id=\"42\"><customer>bob</customer></order>";

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:variable-json")
                        .transform(datasonnet("cml.variable('other', 'application/json').tags[1]", String.class));
                from("direct:variable-xml")
                        .transform(datasonnet(
                                "local o = cml.variable('other', 'application/xml').order; o['@id'] + ':' + o.customer['$']",
                                String.class));
                from("direct:variable-map")
                        .transform(datasonnet("cml.variable('other', 'application/json').name", String.class));
                from("direct:header-json")
                        .transform(datasonnet("cml.header('other', 'application/json').name", String.class));
                from("direct:property-json")
                        .transform(datasonnet("cml.exchangeProperty('other', 'application/json').name", String.class));
                from("direct:variable-plain")
                        .transform(datasonnet("cml.variable('other')", String.class));
                from("direct:variable-null")
                        .transform(datasonnet("cml.typeOf(cml.variable('other', 'application/json'))", String.class));
                from("direct:variable-mediatype-null")
                        .transform(datasonnet("cml.variable('other', null)", String.class));
                from("direct:variable-invalid")
                        .transform(datasonnet("cml.variable('other', 'not a media type')", String.class));
                from("direct:variable-list")
                        .transform(datasonnet("cml.variable('other', 'application/json')[1]", String.class));
                from("direct:variable-named")
                        .transform(datasonnet("cml.variable(mediaType='application/json', key='other').name", String.class));

                // join the body with the result of an enrich stored in a variable
                from("direct:join")
                        .enrich().constant("direct:customer").variableReceive("customer")
                        .transform(datasonnet(
                                "{ orderId: body.orderId, customer: cml.variable('customer', 'application/json').name }",
                                String.class, "application/json", "application/json"));
                from("direct:customer")
                        .setBody(constant("{\"id\":7,\"name\":\"bob\"}"));
            }
        };
    }

    @Test
    public void testVariableJson() {
        assertEquals("b", send("direct:variable-json", JSON));
    }

    @Test
    public void testVariableXml() {
        assertEquals("42:bob", send("direct:variable-xml", XML));
    }

    @Test
    public void testVariableBytes() {
        assertEquals("b", send("direct:variable-json", JSON.getBytes(StandardCharsets.UTF_8)));
        assertEquals("42:bob", send("direct:variable-xml", XML.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void testVariableStreamCacheCanBeReadAgain() {
        InputStreamCache cache = new InputStreamCache(JSON.getBytes(StandardCharsets.UTF_8));
        assertEquals("b", send("direct:variable-json", cache));
        assertEquals("b", send("direct:variable-json", cache));
    }

    @Test
    public void testVariableInputStream() {
        ByteArrayInputStreamCache cache
                = new ByteArrayInputStreamCache(new ByteArrayInputStream(XML.getBytes(StandardCharsets.UTF_8)));
        assertEquals("42:bob", send("direct:variable-xml", cache));
    }

    @Test
    public void testHeaderJson() {
        assertEquals("bob", template.requestBodyAndHeader("direct:header-json", null, "other", JSON, String.class));
    }

    @Test
    public void testExchangePropertyJson() {
        String out = template.send("direct:property-json", e -> e.setProperty("other", JSON))
                .getMessage().getBody(String.class);
        assertEquals("bob", out);
    }

    @Test
    public void testWithoutMediaTypeKeepsTheString() {
        assertEquals(JSON, send("direct:variable-plain", JSON));
        assertEquals(JSON, send("direct:variable-mediatype-null", JSON));
    }

    @Test
    public void testNullValue() {
        assertEquals("null", send("direct:variable-null", null));
    }

    @Test
    public void testStructuredValueIsKept() {
        // a Map or a List (for example from an unmarshal) has no text to parse, the media type does not change it
        assertEquals("bob", send("direct:variable-map", Map.of("name", "bob")));
        assertEquals("b", send("direct:variable-list", List.of("a", "b")));
    }

    @Test
    public void testNamedArguments() {
        assertEquals("bob", send("direct:variable-named", JSON));
    }

    @Test
    public void testInvalidMediaType() {
        Exception e = template.send("direct:variable-invalid", ex -> ex.setVariable("other", JSON)).getException();
        assertNotNull(e);
        assertTrue(rootMessage(e).contains("Invalid mediaType: not a media type"), rootMessage(e));
    }

    @Test
    public void testJoinWithEnrichVariable() {
        String out = template.requestBody("direct:join", "{\"orderId\":1}", String.class);
        assertEquals("{\"orderId\":1,\"customer\":\"bob\"}", out.replaceAll("\\s", ""));
    }

    private String send(String uri, Object variable) {
        return template.send(uri, e -> e.setVariable("other", variable)).getMessage().getBody(String.class);
    }

    private static String rootMessage(Throwable t) {
        StringBuilder sb = new StringBuilder();
        while (t != null) {
            sb.append(t.getMessage()).append(" / ");
            t = t.getCause();
        }
        return sb.toString();
    }
}
