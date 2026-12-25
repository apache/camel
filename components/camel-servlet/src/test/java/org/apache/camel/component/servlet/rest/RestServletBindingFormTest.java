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
package org.apache.camel.component.servlet.rest;

import java.io.ByteArrayInputStream;
import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.servlet.ServletCamelRouterTestSupport;
import org.apache.camel.model.rest.RestBindingMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-28673: a form request is not json or xml, so the Rest DSL binding leaves its body as the consumer set it, and
 * still binds the answer.
 */
public class RestServletBindingFormTest extends ServletCamelRouterTestSupport {

    private static final String MULTIPART = "--x\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\n1\r\n--x--\r\n";

    @ParameterizedTest
    @ValueSource(strings = { "auto", "json" })
    public void testMultipart(String mode) throws Exception {
        WebResponse response = post(mode, MULTIPART, "multipart/form-data; boundary=x");

        assertEquals(200, response.getResponseCode());
        assertTrue(response.getContentType().contains("application/json"), response.getContentType());
        assertTrue(response.getText().contains("form-data; name="), response.getText());
    }

    @ParameterizedTest
    @ValueSource(strings = { "auto", "json" })
    public void testUrlEncoded(String mode) throws Exception {
        WebResponse response = post(mode, "a=1&b=2", "application/x-www-form-urlencoded");

        assertEquals(200, response.getResponseCode());
        assertTrue(response.getContentType().contains("application/json"), response.getContentType());
        assertTrue(response.getText().contains("\"a\":\"1\""), response.getText());
    }

    @ParameterizedTest
    @ValueSource(strings = { "auto", "json" })
    public void testJsonSentAsFormIsNotParsed(String mode) throws Exception {
        WebResponse response = post(mode, "{\"id\":123}", "application/x-www-form-urlencoded");

        assertEquals(200, response.getResponseCode());
        assertTrue(response.getText().contains("{\\\"id\\\":123}"), response.getText());
    }

    @Test
    public void testAnswerIsXmlWithXmlBinding() throws Exception {
        WebResponse response = post("xml", MULTIPART, "multipart/form-data; boundary=x");

        assertEquals(200, response.getResponseCode());
        assertTrue(response.getContentType().contains("application/xml"), response.getContentType());
        assertTrue(response.getText().contains("name=\"Donald Duck\""), response.getText());
    }

    private WebResponse post(String mode, String body, String contentType) throws Exception {
        return query(new PostMethodWebRequest(
                contextUrl + "/services/" + mode, new ByteArrayInputStream(body.getBytes()), contentType), false);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                restConfiguration().component("servlet");
                rest("/auto").bindingMode(RestBindingMode.auto).post().to("direct:describe");
                rest("/json").bindingMode(RestBindingMode.json).post().to("direct:describe");
                rest("/xml").bindingMode(RestBindingMode.xml).post().type(UserJaxbPojo.class).to("direct:user");
                from("direct:user").process(e -> {
                    UserJaxbPojo user = new UserJaxbPojo();
                    user.setId(123);
                    user.setName("Donald Duck");
                    e.getMessage().setBody(user);
                });
                from("direct:describe").process(RestServletBindingFormTest::describe);
            }
        };
    }

    private static void describe(Exchange exchange) {
        Object body = exchange.getMessage().getBody();
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("type", body == null ? "null" : body.getClass().getSimpleName());
        answer.put("body", exchange.getMessage().getBody(String.class));
        answer.put("a", exchange.getMessage().getHeader("a"));
        exchange.getMessage().setBody(answer);
    }
}
