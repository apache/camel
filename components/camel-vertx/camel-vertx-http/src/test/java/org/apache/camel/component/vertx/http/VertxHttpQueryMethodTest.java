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
package org.apache.camel.component.vertx.http;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerRequest;
import org.apache.camel.Exchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The QUERY method (RFC 10008): a safe and idempotent request with a body.
 */
public class VertxHttpQueryMethodTest extends CamelTestSupport {

    private static final String BODY = "{\"name\":\"camel\"}";

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private Vertx vertx;
    private String baseUrl;

    @Override
    protected void setupResources() throws Exception {
        vertx = Vertx.vertx();
        HttpServer server = vertx.createHttpServer().requestHandler(this::handle).listen(0).toCompletionStage()
                .toCompletableFuture().get(20, TimeUnit.SECONDS);
        baseUrl = "vertx-http:http://localhost:" + server.actualPort();
    }

    @Override
    protected void cleanupResources() throws Exception {
        if (vertx != null) {
            vertx.close().toCompletionStage().toCompletableFuture().get(20, TimeUnit.SECONDS);
        }
    }

    private void handle(HttpServerRequest request) {
        request.body().onSuccess(body -> {
            String answer = request.method() + " " + request.uri()
                            + (body.length() > 0 ? " " + request.getHeader("Content-Type") + " " + body : "");
            requests.add(answer);
            if (request.path().startsWith("/redirect/")) {
                request.response().setStatusCode(Integer.parseInt(request.path().substring("/redirect/".length())))
                        .putHeader("Location", "/orders");
            }
            request.response().end(answer);
        });
    }

    @Test
    void method() {
        assertReply("QUERY /orders application/json " + BODY, send("/orders?httpMethod=QUERY", BODY, null));
        assertReply("QUERY /orders application/json " + BODY, send("/orders", BODY, "QUERY"));
        assertReply("QUERY /orders?limit=1 application/json " + BODY, send("/orders?limit=1", BODY, "QUERY"));
        // the header does not override the option
        assertReply("QUERY /orders application/json " + BODY, send("/orders?httpMethod=QUERY", BODY, "POST"));
        // QUERY is not the default
        assertReply("POST /orders application/json " + BODY, send("/orders", BODY, null));
        assertReply("GET /orders", send("/orders", null, null));
    }

    @ParameterizedTest
    @ValueSource(ints = { 301, 302, 307, 308 })
    void redirectRepeatsTheQuery(int code) {
        assertReply("QUERY /orders application/json " + BODY, send("/redirect/" + code + "?httpMethod=QUERY", BODY, null));
        assertEquals(2, requests.size());
    }

    @Test
    void redirectSeeOtherIsAGet() {
        assertReply("GET /orders", send("/redirect/303?httpMethod=QUERY", BODY, null));
        assertEquals(2, requests.size());
    }

    private Exchange send(String path, Object body, String method) {
        return template.request(baseUrl + path, exchange -> {
            exchange.getIn().setBody(body);
            if (body != null) {
                exchange.getIn().setHeader(Exchange.CONTENT_TYPE, "application/json");
            }
            exchange.getIn().setHeader(Exchange.HTTP_METHOD, method);
        });
    }

    private static void assertReply(String expected, Exchange out) {
        assertNull(out.getException());
        assertEquals(expected, out.getMessage().getBody(String.class));
    }
}
