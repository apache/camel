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

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.console.DevConsole;
import org.apache.camel.impl.console.SendDevConsole;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * camel cmd send to a Rest DSL route by its id: the message is sent as an HTTP request to the HTTP server of the
 * integration, as the rest:verb:path endpoint of the route is an HTTP client without a host (CAMEL-28917).
 */
public class VertxPlatformHttpSendDevConsoleRestTest {

    private CamelContext context;
    private SendDevConsole console;
    private int port;

    @BeforeEach
    public void setUp() throws Exception {
        // port 0: the server binds a free port, which the console must find out
        context = VertxPlatformHttpEngineTest.createCamelContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                restConfiguration().contextPath("/api");

                rest("/users")
                        .get("/{id}").routeId("getUser").to("direct:getUser")
                        .post().routeId("addUser").consumes("application/json").produces("application/json")
                        .clientRequestValidation(true).to("direct:addUser");

                from("direct:getUser")
                        .setBody(simple("User ${header.id} by ${header.CamelHttpMethod} ${header.CamelHttpUri}"));
                from("direct:addUser")
                        .setBody(simple("Added ${body} as ${header.Content-Type} by ${header.CamelHttpMethod}"));
            }
        });
        VertxPlatformHttpEngineTest.startCamelContext(context);
        port = context.hasService(VertxPlatformHttpServer.class).getPort();

        console = new SendDevConsole();
        console.setCamelContext(context);
        ServiceHelper.startService(console);
    }

    @AfterEach
    public void tearDown() {
        ServiceHelper.stopService(console);
        if (context != null) {
            context.stop();
        }
    }

    @Test
    public void testSendToRestRouteByIdIsAnHttpCall() {
        Map<String, Object> options = options("getUser", "");
        options.put("id", "123");
        JsonObject out = call(options);

        assertThat(out.getString("status")).as(out.toJson()).isEqualTo("success");
        // the host can be URL encoded in the endpoint URI
        assertThat(URLDecoder.decode(out.getString("endpoint"), StandardCharsets.UTF_8)).as(out.toJson())
                .contains("host=http://localhost:" + port + "/api");
        assertThat(replyBody(out)).as(out.toJson()).isEqualTo("User 123 by GET /api/users/123");
    }

    @Test
    public void testSendToRestRouteGoesThroughTheRestLayer() {
        // the client request validation of the route answers 415 for a Content-Type it does not consume
        Map<String, Object> options = options("addUser", "{\"name\":\"Jack\"}");
        options.put(Exchange.CONTENT_TYPE, "text/plain");
        JsonObject out = call(options);

        assertThat(out.getString("status")).as(out.toJson()).isEqualTo("error");
        assertThat(((Map<?, ?>) out.get("exception")).get("message").toString()).as(out.toJson()).contains("415");
    }

    @Test
    public void testSendToRestRouteUsesTheVerbAndTheContentTypeOfTheRoute() {
        // no Content-Type given: the one the route consumes is sent
        JsonObject out = call(options("addUser", "{\"name\":\"Jack\"}"));

        assertThat(out.getString("status")).as(out.toJson()).isEqualTo("success");
        assertThat(replyBody(out)).as(out.toJson())
                .isEqualTo("Added {\"name\":\"Jack\"} as application/json by POST");
    }

    @Test
    public void testSendToRestRouteWithoutPathParameter() {
        JsonObject out = call(options("getUser", ""));

        assertThat(out.getString("status")).as(out.toJson()).isEqualTo("error");
        assertThat(((Map<?, ?>) out.get("exception")).get("message").toString()).as(out.toJson())
                .contains("{id}")
                .contains("header id")
                .doesNotContain("Hostname must be configured");
    }

    @Test
    public void testSendToRestRouteText() {
        Map<String, Object> options = options("getUser", "");
        options.put("id", "7");
        String out = (String) console.call(DevConsole.MediaType.TEXT, options);

        assertThat(out).contains("Status: success").contains("User 7 by GET");
    }

    private static Map<String, Object> options(String endpoint, String body) {
        Map<String, Object> options = new HashMap<>();
        options.put(SendDevConsole.ENDPOINT, endpoint);
        options.put(SendDevConsole.BODY, body);
        options.put(SendDevConsole.EXCHANGE_PATTERN, "InOut");
        return options;
    }

    private JsonObject call(Map<String, Object> options) {
        return (JsonObject) console.call(DevConsole.MediaType.JSON, options);
    }

    private static String replyBody(JsonObject out) {
        Map<?, ?> message = (Map<?, ?>) out.get("message");
        assertThat(message).as(out.toJson()).isNotNull();
        // the body is JSON escaped in the dump of the message
        return ((Map<?, ?>) message.get("body")).get("value").toString().replace("\\/", "/").replace("\\\"", "\"");
    }
}
