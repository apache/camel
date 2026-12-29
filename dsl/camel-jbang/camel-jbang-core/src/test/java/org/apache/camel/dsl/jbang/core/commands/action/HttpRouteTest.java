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
package org.apache.camel.dsl.jbang.core.commands.action;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-29019: a recorded HTTP request is only sent to the route it was recorded of.
 */
class HttpRouteTest {

    /** The status of an integration with the address of its HTTP server, and its routes with where they start from. */
    static JsonObject status(String server, String platform, Map<String, String> routes) {
        JsonArray list = new JsonArray();
        routes.forEach((id, from) -> list.add(new JsonObject(Map.of("routeId", id, "from", from))));
        JsonObject status = new JsonObject();
        status.put("routes", list);
        status.put("runtime", new JsonObject(Map.of("platform", platform)));
        if (server != null) {
            status.put("platform-http", new JsonObject(Map.of("server", server)));
        }
        return status;
    }

    private static HttpRoute route(String server, String platform, String from) {
        return HttpRoute.of(status(server, platform, Map.of("orders", from)), "orders");
    }

    private static boolean serves(HttpRoute route, String method, String path) {
        return route.serves(new TraceRecorder.Request(method, path, null));
    }

    @Test
    void thePathAndTheMethodsOfTheRoute() {
        HttpRoute route = route("http://0.0.0.0:8080", "Camel",
                "platform-http:///orders/%7Bid%7D/a%20b?httpMethodRestrict=GET%2CPUT");

        assertThat(route.isPlatformHttp()).isTrue();
        assertThat(route.server()).isEqualTo("http://localhost:8080");
        assertThat(route.describe()).isEqualTo("GET,PUT /orders/{id}/a b");
        assertThat(serves(route, "GET", "/orders/1/a%20b")).isTrue();
        assertThat(serves(route, "put", "/orders/x%2Fy/a%20b/")).isTrue();
        assertThat(serves(route, "POST", "/orders/1/a%20b")).isFalse();
        assertThat(serves(route, "GET", "/orders/1")).isFalse();
        assertThat(serves(route, "GET", "/orders/1/a%20b/more")).isFalse();
        assertThat(serves(route, "GET", "/api/orders/1/a%20b")).isFalse();
        // the server resolves these to another path
        assertThat(serves(route, "GET", "/orders/../a%20b")).isFalse();
        // would be another host
        assertThat(serves(route, "GET", ".example.com/orders/1/a%20b")).isFalse();
    }

    @Test
    void aPrefixServesWhatIsBelowIt() {
        for (String from : List.of("platform-http:///orders?matchOnUriPrefix=true", "platform-http:///orders*",
                "platform-http:orders/*")) {
            HttpRoute route = route("http://127.0.0.1:8080", "Camel", from);

            assertThat(route.server()).isEqualTo("http://127.0.0.1:8080");
            assertThat(serves(route, "GET", "/orders/1/lines")).as(from).isTrue();
            assertThat(serves(route, "DELETE", "/orders")).as(from).isTrue();
            assertThat(serves(route, "GET", "/shipping/1")).as(from).isFalse();
        }
    }

    @Test
    void thePathOfTheServer() {
        HttpRoute route = route("https://[::]:8443/srv", "Camel", "platform-http:///orders");

        assertThat(route.server()).isEqualTo("https://localhost:8443");
        assertThat(serves(route, "GET", "/srv/orders")).isTrue();
        assertThat(serves(route, "GET", "/orders")).isFalse();

        // these do not tell the context path of their server
        assertThat(serves(route("http://0.0.0.0:8080", "Spring Boot", "platform-http:///orders"), "GET", "/ctx/orders"))
                .isTrue();
        assertThat(serves(route("http://0.0.0.0:8080", "Spring Boot", "platform-http:///orders"), "GET", "/orders/1"))
                .isFalse();
    }

    @Test
    void aRouteOfTheRestDsl() {
        JsonObject status = status("http://0.0.0.0:8080", "Camel", Map.of("hello", "rest://get:/api:/hello/%7Bname%7D"));
        status.put("rests", new JsonObject(
                Map.of("rests", new JsonArray(
                        List.of(new JsonObject(
                                Map.of("url", "http://0.0.0.0/ctx/api/hello/{name}", "method", "get", "routeId", "hello")))))));

        HttpRoute route = HttpRoute.of(status, "hello");

        assertThat(route.isPlatformHttp()).isFalse();
        assertThat(route.describe()).isEqualTo("GET /ctx/api/hello/{name}");
        assertThat(serves(route, "GET", "/ctx/api/hello/jack")).isTrue();
        assertThat(serves(route, "POST", "/ctx/api/hello/jack")).isFalse();
    }

    @Test
    void otherRoutes() {
        assertThat(route("http://0.0.0.0:8080", "Camel", "direct:orders")).isNull();
        assertThat(route(null, "Camel", "platform-http:///orders")).isNull();
        // the port is not known
        assertThat(route("http://0.0.0.0", "Spring Boot", "platform-http:///orders")).isNull();
        assertThat(HttpRoute.of(new JsonObject(), "orders")).isNull();
        assertThat(HttpRoute.of(null, "orders")).isNull();
    }

    @Test
    void theHeadersTheClientSent() {
        HttpRoute route = route("http://0.0.0.0:8080", "Camel", "platform-http:///orders/%7Bid%7D");
        Map<String, String> recorded = new LinkedHashMap<>();
        for (String name : List.of("Accept", "Host", "Content-Length", "Accept-Encoding", "id", "full", "a b", "name", "X-A")) {
            recorded.put(name, "x");
        }
        recorded.put("Content-Type", "application/x-www-form-urlencoded");

        assertThat(route.requestHeaders(new TraceRecorder.Request("POST", "/orders/1", "full=true&a+b=c"), recorded,
                "name=Bo&city=K".getBytes())).containsOnlyKeys("Accept", "X-A", "Content-Type");
    }
}
