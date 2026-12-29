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

import java.util.List;
import java.util.Map;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28994: the external systems a route calls for real, which a replay must not do by accident.
 */
class ExternalCallsTest {

    private static final CamelCatalog CATALOG = new DefaultCamelCatalog();

    /** A step with an endpoint, or with an expression in its code, as the route-structure console has them. */
    static JsonObject step(String type, String code, String uri) {
        JsonObject jo = new JsonObject();
        jo.put("type", type);
        jo.put("code", Jsoner.escape(type + "[" + code + "]"));
        if (uri != null) {
            jo.put("uri", Jsoner.escape(uri));
        }
        return jo;
    }

    static JsonObject to(String uri) {
        return step("to", uri, uri);
    }

    static JsonObject route(String id, String from, JsonObject... steps) {
        JsonObject jo = new JsonObject();
        jo.put("routeId", id);
        jo.put("from", from);
        JsonArray code = new JsonArray();
        code.add(step("route", id, null));
        code.add(step("from", from, from));
        code.addAll(List.of(steps));
        jo.put("code", code);
        return jo;
    }

    static JsonObject structure(JsonObject... routes) {
        JsonObject jo = new JsonObject();
        jo.put("routes", new JsonArray(List.of(routes)));
        return jo;
    }

    /** A status with the endpoints (true for a stub), and the properties of the integration. */
    static JsonObject status(Map<String, Boolean> endpoints, Map<String, String> properties) {
        JsonArray list = new JsonArray();
        endpoints.forEach((uri, stub) -> {
            JsonObject e = new JsonObject();
            e.put("uri", uri);
            e.put("stub", stub);
            e.put("remote", !stub);
            list.add(e);
        });
        JsonArray props = new JsonArray();
        properties.forEach((k, v) -> {
            JsonObject p = new JsonObject();
            p.put("key", k);
            p.put("value", v);
            props.add(p);
        });
        JsonObject jo = new JsonObject();
        jo.put("endpoints", new JsonObject(Map.of("endpoints", list)));
        jo.put("properties", new JsonObject(Map.of("properties", props)));
        return jo;
    }

    private static List<String> calls(JsonObject status, String route, JsonObject... routes) {
        return new ExternalCalls(CATALOG, structure(routes), status).of(route).stream()
                .map(ExternalCalls.Call::text).toList();
    }

    private static JsonObject nothingStubbed() {
        return status(Map.of(), Map.of());
    }

    @Test
    void theCallsOfTheRouteAndOfTheRoutesItCalls() {
        JsonObject failing = route("total", "direct://total", to("smtp:mail?password=secret"), to("direct:orders"));
        failing.put("errorHandler", new JsonObject(Map.of("type", "deadLetterChannel", "deadLetterUri", "jms:queue:dead")));

        assertThat(calls(nothingStubbed(), "orders",
                route("orders", "direct:orders", to("log:x"), to("direct:total?timeout=5"), to("sql:insert into t"),
                        to("sql:insert into t")),
                failing,
                route("other", "direct:other", to("kafka:not-called"))))
                .containsExactly("sql:insert into t", "smtp:mail?password=xxxxxx", "jms:queue:dead");
    }

    @Test
    void stepsWithAnExpression() {
        assertThat(calls(nothingStubbed(), "orders",
                route("orders", "direct:orders",
                        step("toD", "http:host/${header.id}", null),
                        step("wireTap", "seda:audit", null),
                        step("enrich", "constant{ftp:host}", null),
                        step("recipientList", "simple{direct:a,aws2-s3:bucket}", null),
                        step("toD", "${header.where}", null),
                        step("dynamicRouter", "header{slip}", null),
                        step("setBody", "simple{http:not-a-call}", null))))
                .containsExactly("http:host/${header.id}", "ftp:host", "aws2-s3:bucket",
                        "toD[${header.where}] (computed while the route runs)",
                        "dynamicRouter[header{slip}] (computed while the route runs)");
    }

    @Test
    void stubsAreNotCalledForReal() {
        JsonObject[] routes = {
                route("orders", "direct:orders", to("sql:insert into t"), step("toD", "https:host/${header.id}", null),
                        step("toD", "${header.where}", null), to("exec:ls")) };

        // sql by its endpoint, and https by the pattern, as a toD has no endpoint before it is called
        assertThat(calls(status(Map.of("sql://insert", true), Map.of("camel.jbang.stub", "component:sql*,component:http*")),
                "orders", routes))
                .containsExactly("toD[${header.where}] (computed while the route runs)", "exec:ls");
        // a program is run also when everything remote is stubbed
        assertThat(calls(status(Map.of(), Map.of("camel.jbang.stub", "component:remote")), "orders", routes))
                .containsExactly("exec:ls");
        assertThat(calls(status(Map.of(), Map.of("camel.jbang.stub", "component:*")), "orders", routes)).isEmpty();
        // the endpoint that is there says more than the pattern
        assertThat(calls(status(Map.of("sql://insert", false), Map.of("camel.jbang.stub", "component:remote")), "orders",
                routes)).containsExactly("sql:insert into t", "exec:ls");
    }

    @Test
    void theStepsOfAKamelet() {
        JsonObject orders = route("orders", "direct:orders", to("kamelet:log-sink?x=1"), to("kamelet:store-sink"));

        assertThat(calls(nothingStubbed(), "orders", orders,
                route("log-sink-1", "kamelet://source?routeId=log-sink-1", to("log:x")),
                route("store-sink-2", "kamelet://source?routeId=store-sink-2", to("mongodb:x"), to("kamelet:sink"))))
                .containsExactly("mongodb:x");
        // a Kamelet whose steps are not known
        assertThat(calls(nothingStubbed(), "orders", orders)).containsExactly("kamelet:log-sink?x=1", "kamelet:store-sink");
    }

    @Test
    void aSchemeFromAPropertyOrOfAnotherComponent() {
        JsonObject orders = route("orders", "direct:orders", to("{{target}}"), to("{{unknown}}"), to("{{?no:seda:x}}"),
                to("acme:x"), to("acme-local:x"));
        JsonObject status = status(Map.of("acme-local://x", false), Map.of("target", "kafka:orders"));
        List<JsonObject> endpoints = status.<JsonObject> getMap("endpoints").getCollection("endpoints");
        endpoints.get(0).put("remote", false);

        assertThat(calls(status, "orders", orders)).containsExactly("{{target}}",
                "{{unknown}} (computed while the route runs)", "acme:x");
    }

    @Test
    void whetherARouteCanBeSentTo() {
        ExternalCalls calls = new ExternalCalls(
                CATALOG, structure(route("mem", "direct:mem"), route("api", "rest:post:/api:/orders"), route("tick", "timer:t"),
                        route("web", "platform-http:/web"), route("topic", "kafka:orders?groupId=a"),
                        route("queue", "jms:queue:orders"), route("k-1", "kamelet://source")),
                status(Map.of("jms://queue:orders", true), Map.of()));

        assertThat(calls.cannotSendTo("mem")).isNull();
        assertThat(calls.cannotSendTo("api")).isNull();
        assertThat(calls.cannotSendTo("queue")).isNull();
        assertThat(calls.cannotSendTo("tick")).contains("makes its own messages");
        assertThat(calls.cannotSendTo("web")).contains("only takes HTTP requests");
        assertThat(calls.cannotSendTo("topic")).contains("starts from kafka:orders").endsWith("--stub=kafka");
        assertThat(calls.findRoute("topic")).isEqualTo("topic");
        assertThat(calls.findRoute("kafka://orders")).isEqualTo("topic");
        assertThat(calls.findRoute("top")).isNull();
        assertThat(calls.routeIds()).containsExactly("mem", "api", "tick", "web", "topic", "queue");
    }
}
