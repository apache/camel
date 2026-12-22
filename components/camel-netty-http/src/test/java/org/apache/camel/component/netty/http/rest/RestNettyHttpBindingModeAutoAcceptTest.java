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
package org.apache.camel.component.netty.http.rest;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.netty.http.BaseNettyTestSupport;
import org.apache.camel.model.rest.RestBindingMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Binding mode auto answers in a format the service has and produces, for the Accept header of a browser too.
 */
public class RestNettyHttpBindingModeAutoAcceptTest extends BaseNettyTestSupport {

    private static final String BROWSER = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8";
    private static final String JSON_CLIENT = "application/json, text/plain, */*";
    private static final String JSON = "{\"id\":123,\"name\":\"Donald Duck\"}";

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @ParameterizedTest
    @ValueSource(strings = { BROWSER, "application/xml, application/*;q=0.5", "*/*", "application/json" })
    public void jsonOnlyServiceAnswersJson(String accept) throws Exception {
        start(null, "noSuchXml");

        assertJson(get("/users/pojo", accept));
        assertJson(get("/users/json", accept));
    }

    @ParameterizedTest
    @ValueSource(strings = { BROWSER, "application/xml", "application/json, application/xml", "*/*" })
    public void operationThatProducesJsonAnswersJson(String accept) throws Exception {
        start(null, null);

        assertJson(get("/users/json", accept));
        // a class with the JAXB annotations was written as xml, with the Content-Type application/json
        assertJson(get("/users/jaxb-json", accept));
    }

    @ParameterizedTest
    @ValueSource(strings = { JSON_CLIENT, "*/*", "application/xml" })
    public void xmlOnlyServiceAnswersXml(String accept) throws Exception {
        start("noSuchJson", null);

        assertXml(get("/users/jaxb", accept));
        assertXml(get("/users/jaxb-xml", accept));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            BROWSER + "|xml", "application/xml|xml", "application/json|json", JSON_CLIENT + "|json", "*/*|json" })
    public void serviceWithBothFormatsAnswersTheNamedOne(String accept, String format) throws Exception {
        start(null, null);

        HttpResponse<String> response = get("/users/jaxb", accept);
        if ("xml".equals(format)) {
            assertXml(response);
        } else {
            assertJson(response);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "json", "json_xml" })
    public void otherBindingModesAnswerJsonToABrowser(String mode) throws Exception {
        start(RestBindingMode.valueOf(mode), null, null);

        assertJson(get("/users/json", BROWSER));
        assertJson(get("/users/jaxb-json", BROWSER));
    }

    @Test
    public void bindingModeXmlAnswersXml() throws Exception {
        // the validation creates the json data format too, but the mode allows only xml
        context.getRestConfiguration().setClientRequestValidation(true);
        start(RestBindingMode.xml, null, null);

        assertTrue(get("/users/jaxb-json", "application/json").body().contains("<user "));
    }

    @Test
    public void textBodyIsAnsweredAsTheRouteWroteIt() throws Exception {
        start(null, "noSuchXml");

        HttpResponse<String> response = get("/users/text", BROWSER);
        assertEquals(200, response.statusCode());
        assertEquals("<user/>", response.body());
        assertEquals("application/xml", contentType(response));
    }

    private void start(String json, String xml) throws Exception {
        start(RestBindingMode.auto, json, xml);
    }

    private void start(RestBindingMode mode, String json, String xml) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                restConfiguration().component("netty-http").host("localhost").port(getPort())
                        .bindingMode(mode).jsonDataFormat(json).xmlDataFormat(xml);

                rest("/users")
                        .get("/pojo").to("direct:pojo")
                        .get("/json").produces("application/json").to("direct:pojo-json")
                        .get("/jaxb").outType(UserJaxbPojo.class).to("direct:jaxb")
                        .get("/jaxb-json").outType(UserJaxbPojo.class).produces("application/json").to("direct:jaxb-json")
                        .get("/jaxb-xml").outType(UserJaxbPojo.class).produces("application/xml").to("direct:jaxb-xml")
                        .get("/text").to("direct:text");

                for (String name : new String[] { "pojo", "pojo-json" }) {
                    from("direct:" + name).process(e -> {
                        UserPojo user = new UserPojo();
                        user.setId(123);
                        user.setName("Donald Duck");
                        e.getMessage().setBody(user);
                    });
                }
                for (String name : new String[] { "jaxb", "jaxb-json", "jaxb-xml" }) {
                    from("direct:" + name).process(e -> {
                        UserJaxbPojo user = new UserJaxbPojo();
                        user.setId(123);
                        user.setName("Donald Duck");
                        e.getMessage().setBody(user);
                    });
                }
                from("direct:text").setBody(constant("<user/>"));
            }
        });
        context.start();
    }

    private HttpResponse<String> get(String path, String accept) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + getPort() + path))
                .header("Accept", accept).build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static String contentType(HttpResponse<String> response) {
        return response.headers().firstValue("Content-Type").orElse(null);
    }

    private static void assertJson(HttpResponse<String> response) {
        assertEquals(200, response.statusCode());
        assertEquals("application/json", contentType(response));
        assertEquals(JSON, response.body());
    }

    private static void assertXml(HttpResponse<String> response) {
        assertEquals(200, response.statusCode());
        assertEquals("application/xml", contentType(response));
        assertTrue(response.body().contains("<user name=\"Donald Duck\" id=\"123\"/>")
                || response.body().contains("<user id=\"123\" name=\"Donald Duck\"/>"), response.body());
    }
}
