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
package org.apache.camel.component.platform.http.vertx;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.rest.RestBindingMode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;

/**
 * CAMEL-28673: a form request is not json or xml, so the Rest DSL binding leaves its body as the consumer set it, and
 * still binds the answer.
 */
public class VertxPlatformHttpRestBindingFormTest {

    private CamelContext context;

    @BeforeEach
    public void startCamel() throws Exception {
        context = VertxPlatformHttpEngineTest.createCamelContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                rest("/auto").bindingMode(RestBindingMode.auto)
                        .post().to("direct:describe");
                rest("/json").bindingMode(RestBindingMode.json)
                        .post().consumes("multipart/form-data,application/x-www-form-urlencoded,application/json")
                        .to("direct:describe");
                from("direct:describe").process(VertxPlatformHttpRestBindingFormTest::describe);
            }
        });
        VertxPlatformHttpEngineTest.startCamelContext(context);
    }

    @AfterEach
    public void stopCamel() {
        context.stop();
    }

    @ParameterizedTest
    @ValueSource(strings = { "/auto", "/json" })
    public void testMultipartFields(String path) {
        given().multiPart("a", "1").multiPart("b", "2")
                .when().post(path)
                .then().statusCode(200)
                .header("Content-Type", containsString("application/json"))
                .body("type", equalTo("Map"))
                .body("a", equalTo("1"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "/auto", "/json" })
    public void testUrlEncodedFields(String path) {
        given().contentType("application/x-www-form-urlencoded").body("a=1&b=2")
                .when().post(path)
                .then().statusCode(200)
                .header("Content-Type", containsString("application/json"))
                .body("type", equalTo("Map"))
                .body("a", equalTo("1"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "/auto", "/json" })
    public void testUploadedFileIsNotParsed(String path) {
        for (String content : new String[] { "hello", "{\"id\":123}", "<user id=\"123\"/>" }) {
            given().multiPart("a", "1").multiPart("file", "upload.dat", content.getBytes())
                    .when().post(path)
                    .then().statusCode(200)
                    .header("Content-Type", containsString("application/json"))
                    .body("type", equalTo("File"))
                    .body("content", equalTo(content))
                    .body("a", equalTo("1"));
        }
    }

    @Test
    public void testJsonIsStillBound() {
        for (String path : new String[] { "/auto", "/json" }) {
            given().contentType("application/json").body("{\"id\":123}")
                    .when().post(path)
                    .then().statusCode(200)
                    .body("type", equalTo("Map"))
                    .body("content", containsString("id=123"));
        }
    }

    private static void describe(Exchange exchange) {
        Object body = exchange.getMessage().getBody();
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("type", body instanceof Map ? "Map" : body instanceof File ? "File" : body.getClass().getName());
        answer.put("content", body instanceof File ? exchange.getMessage().getBody(String.class) : body.toString());
        answer.put("a", exchange.getMessage().getHeader("a"));
        exchange.getMessage().setBody(answer);
    }
}
