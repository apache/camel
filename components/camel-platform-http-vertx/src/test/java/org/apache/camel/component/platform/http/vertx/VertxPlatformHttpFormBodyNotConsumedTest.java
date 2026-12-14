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

import java.nio.charset.StandardCharsets;
import java.util.Map;

import io.vertx.ext.web.handler.BodyHandler;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.platform.http.PlatformHttpComponent;
import org.apache.camel.model.rest.RestBindingMode;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.is;

/**
 * A form body sent to a consumer whose consumes accepts no form content type is not decoded as a form, so the limits of
 * the form decoder of Vert.x (1024 bytes of a field name, 256 fields, 8192 bytes of a field value) do not apply, and
 * the request reaches Camel whatever its size. With serverRequestValidation=false the REST client request validation
 * then answers 415 for every size, not 415 for 1024 bytes and a plain 400 from Vert.x for 1025 bytes.
 */
public class VertxPlatformHttpFormBodyNotConsumedTest {

    private static final String FORM = "application/x-www-form-urlencoded";
    private static final String MULTIPART = "multipart/form-data; boundary=x";
    private static final String NOT_DECODED = ", a=null, attachments=null";
    private static final String DECODED = "body=form{a=1, b=2}, a=1, attachments=null";

    public static class Order {
        public String id;
    }

    private static String chars(int length) {
        return "x".repeat(length);
    }

    private static String fields(int count) {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= count; i++) {
            sb.append(i > 1 ? "&" : "").append('f').append(i).append("=1");
        }
        return sb.toString();
    }

    /**
     * Sets the body to what the route sees of the request: its body, the header of the form field a, and the number of
     * attachments.
     */
    private static void describe(Exchange exchange) {
        Message message = exchange.getMessage();
        Object body = message.getBody();
        String text;
        if (body == null) {
            text = "null";
        } else if (body instanceof Map) {
            text = "form" + body;
        } else {
            text = "'" + message.getBody(String.class) + "'";
        }
        message.setBody("body=" + text + ", a=" + message.getHeader("a")
                        + ", attachments=" + message.getHeader(Exchange.ATTACHMENTS_SIZE));
    }

    private static CamelContext startCamel(RoutesBuilder routes) throws Exception {
        return startCamel(VertxPlatformHttpEngineTest.createCamelContext(), routes);
    }

    private static CamelContext startCamel(CamelContext context, RoutesBuilder routes) throws Exception {
        context.getComponent("platform-http", PlatformHttpComponent.class).setServerRequestValidation(false);
        context.addRoutes(routes);
        VertxPlatformHttpEngineTest.startCamelContext(context);
        return context;
    }

    private static void postForm(String path, String body, String expected) {
        given().contentType(FORM).body(body)
                .post(path)
                .then().statusCode(200).body(is(expected));
    }

    private static void postMultipart(String path, String expected) {
        given().multiPart("a", "1")
                .post(path)
                .then().statusCode(200).body(is(expected));
    }

    @Test
    void testRestOperationThatConsumesJsonAnswers415ForAFormBodyOfAnySize() throws Exception {
        CamelContext context = startCamel(new RouteBuilder() {
            @Override
            public void configure() {
                restConfiguration().clientRequestValidation(true);
                rest("/orders")
                        .put().consumes("application/json").produces("application/json").to("direct:order");
                from("direct:order").setBody(constant("{\"ok\":true}"));
            }
        });
        try {
            for (String body : new String[] { chars(1024), chars(1025), chars(1024 * 1024), fields(257) }) {
                given().contentType(FORM).body(body)
                        .put("/orders")
                        .then().statusCode(415);
            }
            given().contentType(MULTIPART).body(chars(2048).getBytes(StandardCharsets.US_ASCII))
                    .put("/orders")
                    .then().statusCode(415);
        } finally {
            context.stop();
        }
    }

    @Test
    void testRestOperationWithConsumesDerivedFromJsonBindingAnswers415ForALargeFormBody() throws Exception {
        CamelContext context = startCamel(new RouteBuilder() {
            @Override
            public void configure() {
                restConfiguration().clientRequestValidation(true);
                rest("/orders").bindingMode(RestBindingMode.json)
                        .post().type(Order.class).to("direct:order");
                from("direct:order").setBody(constant("{\"ok\":true}"));
            }
        });
        try {
            given().contentType(FORM).body(chars(1025))
                    .post("/orders")
                    .then().statusCode(415);
        } finally {
            context.stop();
        }
    }

    @Test
    void testRouteThatConsumesJsonGetsAFormBodyAsItIs() throws Exception {
        CamelContext context = startCamel(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/json?consumes=application/json")
                        .process(VertxPlatformHttpFormBodyNotConsumedTest::describe);
            }
        });
        try {
            postForm("/json", "a=1&b=2", "body='a=1&b=2'" + NOT_DECODED);
            postForm("/json", chars(1025), "body='" + chars(1025) + "'" + NOT_DECODED);
            // Vert.x does not keep the raw body of a multipart request, so the body is empty
            postMultipart("/json", "body=''" + NOT_DECODED);
        } finally {
            context.stop();
        }
    }

    @Test
    void testRouteThatConsumesJsonGetsNoMultipartBodyWithoutPreallocatedBodyBuffer() throws Exception {
        CamelContext context = startCamel(VertxPlatformHttpEngineTest.createCamelContext(0, configuration -> {
            VertxPlatformHttpServerConfiguration.BodyHandler bodyHandler
                    = new VertxPlatformHttpServerConfiguration.BodyHandler();
            bodyHandler.setPreallocateBodyBuffer(false);
            configuration.setBodyHandler(bodyHandler);
        }), new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/json?consumes=application/json")
                        .process(VertxPlatformHttpFormBodyNotConsumedTest::describe);
            }
        });
        try {
            postMultipart("/json", "body=null" + NOT_DECODED);
        } finally {
            context.stop();
        }
    }

    @Test
    void testRouteWithoutConsumesOrWithAFormInConsumesDecodesTheForm() throws Exception {
        CamelContext context = startCamel(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/none")
                        .process(VertxPlatformHttpFormBodyNotConsumedTest::describe);
                from("platform-http:/comma?consumes=application/json,application/x-www-form-urlencoded")
                        .process(VertxPlatformHttpFormBodyNotConsumedTest::describe);
                from("platform-http:/semicolon?consumes=application/json;application/x-www-form-urlencoded")
                        .process(VertxPlatformHttpFormBodyNotConsumedTest::describe);
            }
        });
        try {
            for (String path : new String[] { "/none", "/comma", "/semicolon" }) {
                postForm(path, "a=1&b=2", DECODED);
                given().contentType(FORM).body(chars(1025))
                        .post(path)
                        .then().statusCode(400);
            }
        } finally {
            context.stop();
        }
    }

    @Test
    void testRouteWithAWildcardOrOnlyMultipartInConsumesDecodesTheForm() throws Exception {
        CamelContext context = startCamel(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/application?consumes=application/*")
                        .process(VertxPlatformHttpFormBodyNotConsumedTest::describe);
                from("platform-http:/any?consumes=*/*")
                        .process(VertxPlatformHttpFormBodyNotConsumedTest::describe);
                from("platform-http:/multipart?consumes=multipart/form-data")
                        .process(VertxPlatformHttpFormBodyNotConsumedTest::describe);
            }
        });
        try {
            for (String path : new String[] { "/application", "/any", "/multipart" }) {
                postForm(path, "a=1&b=2", DECODED);
                given().contentType(FORM).body(chars(1025))
                        .post(path)
                        .then().statusCode(400);
            }
        } finally {
            context.stop();
        }
    }

    @Test
    void testFormDecodedByABodyHandlerThatRanBeforeIsKept() throws Exception {
        CamelContext context = startCamel(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/json?consumes=application/json")
                        .process(VertxPlatformHttpFormBodyNotConsumedTest::describe);
            }
        });
        try {
            // the server listens on a free port (bind port 0)
            VertxPlatformHttpRouter router
                    = VertxPlatformHttpRouter.lookup(context, VertxPlatformHttpRouter.PLATFORM_HTTP_ROUTER_NAME_ZERO);
            router.route().order(-1).handler(BodyHandler.create());

            postForm("/json", "a=1&b=2", DECODED);
        } finally {
            context.stop();
        }
    }

    @Test
    void testStreamingRouteThatConsumesJsonStreamsAFormBodyAsItIs() throws Exception {
        CamelContext context = startCamel(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/json?consumes=application/json&useStreaming=true")
                        .process(VertxPlatformHttpFormBodyNotConsumedTest::describe);
            }
        });
        try {
            postForm("/json", "a=1&b=2", "body='a=1&b=2'" + NOT_DECODED);
            postForm("/json", chars(1025), "body='" + chars(1025) + "'" + NOT_DECODED);
            // not streamed part by part, as a multipart request to a streaming route that accepts a form is
            given().multiPart("a", "1")
                    .post("/json")
                    .then().statusCode(200)
                    .body(allOf(containsString("Content-Disposition: form-data; name=\"a\""), endsWith(NOT_DECODED)));
        } finally {
            context.stop();
        }
    }

    @Test
    void testContractFirstOperationThatConsumesJsonAnswers415ForAFormBodyOfAnySize() throws Exception {
        CamelContext context = startCamel(new RouteBuilder() {
            @Override
            public void configure() {
                rest().clientRequestValidation(true).openApi().specification("openapi-v3.json").missingOperation("ignore");
                from("direct:createUsersWithListInput").setBody(constant("[]"));
                from("direct:createUser").process(VertxPlatformHttpFormBodyNotConsumedTest::describe);
            }
        });
        try {
            // consumes application/json
            for (String body : new String[] { chars(1024), chars(1025) }) {
                given().contentType(FORM).body(body)
                        .post("/api/v3/user/createWithList")
                        .then().statusCode(415);
            }
            given().contentType(MULTIPART).body(chars(2048).getBytes(StandardCharsets.US_ASCII))
                    .post("/api/v3/user/createWithList")
                    .then().statusCode(415);
            // consumes application/json, application/xml and application/x-www-form-urlencoded
            given().contentType(FORM).body(chars(1025))
                    .post("/api/v3/user")
                    .then().statusCode(400);
        } finally {
            context.stop();
        }
    }

    @Test
    void testContractFirstWithStreamingDecodesTheFormOnlyForTheOperationThatConsumesIt() throws Exception {
        CamelContext context = startCamel(new RouteBuilder() {
            @Override
            public void configure() {
                restConfiguration().endpointProperty("useStreaming", "true");
                rest().openApi().specification("openapi-v3.json").missingOperation("ignore");
                from("direct:createUsersWithListInput").process(VertxPlatformHttpFormBodyNotConsumedTest::describe);
                from("direct:createUser").process(VertxPlatformHttpFormBodyNotConsumedTest::describe);
            }
        });
        try {
            postForm("/api/v3/user/createWithList", "a=1&b=2", "body='a=1&b=2'" + NOT_DECODED);
            postForm("/api/v3/user", "a=1&b=2", DECODED);
        } finally {
            context.stop();
        }
    }
}
