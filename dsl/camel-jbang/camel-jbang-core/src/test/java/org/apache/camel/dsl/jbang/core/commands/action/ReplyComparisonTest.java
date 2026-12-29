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

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CAMEL-28994: what a route answers now, compared with the recorded answer.
 */
class ReplyComparisonTest {

    private static TraceRecorder.Reply body(String body) {
        return body(body, Map.of());
    }

    private static TraceRecorder.Reply body(String body, Map<String, String> headers) {
        return new TraceRecorder.Reply(body, headers, null, null, null);
    }

    private static TraceRecorder.Reply failed(String type, String message) {
        return new TraceRecorder.Reply(null, Map.of(), type, message, null);
    }

    private static List<ReplyComparison.Difference> compare(String recorded, String now, String... ignore) {
        return new ReplyComparison(List.of(ignore)).compare(body(recorded), body(now), false);
    }

    @Test
    void jsonIsComparedByItsStructure() {
        assertThat(compare("{\"a\": 1, \"b\": [1, {\"c\": null}]}", "{ \"b\":[1.0,{\"c\":null}],\n \"a\":1 }")).isEmpty();
        assertThat(compare("{\"total\": 120.50, \"a\": {\"b\": \"x\"}}", "{\"total\": 99.00, \"a\": {\"b\": 1}}"))
                .extracting(ReplyComparison.Difference::where).containsExactly("body /total", "body /a/b");
        // a number is not the same as its text
        assertThat(compare("{\"n\": 1}", "{\"n\": \"1\"}"))
                .containsExactly(new ReplyComparison.Difference("body /n", "1", "\"1\""));
    }

    @Test
    void aValueThatCameOrWent() {
        assertThat(compare("{\"a\": 1, \"gone\": 2}", "{\"a\": 1, \"new\": null}")).containsExactly(
                new ReplyComparison.Difference("body /gone", "2", "(none)"),
                new ReplyComparison.Difference("body /new", "(none)", "null"));
        assertThat(compare("[1, 2]", "[1]")).containsExactly(new ReplyComparison.Difference("body /1", "2", "(none)"));
    }

    @Test
    void ignoredValues() {
        String recorded
                = "{\"at\": 1, \"items\": [{\"id\": 1, \"n\": 1}, {\"id\": 2, \"n\": 2}], \"meta\": {\"x\": 1}, \"a/b\": 1}";
        String now = "{\"items\": [{\"id\": 8, \"n\": 1}, {\"id\": 9, \"n\": 3}], \"meta\": {\"x\": 2}, \"a/b\": 2}";

        assertThat(compare(recorded, now, "/at", "/items/*/id", "/meta", "/a~1b"))
                .containsExactly(new ReplyComparison.Difference("body /items/1/n", "2", "3"));
        assertThatThrownBy(() -> new ReplyComparison(List.of("createdAt"))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("such as /createdAt").hasMessageContaining("was: createdAt");
    }

    @Test
    void whatToIgnoreToLeaveADifferenceOut() {
        assertThat(new ReplyComparison.Difference("body /items/0/id", "1", "2").ignore()).isEqualTo("/items/*/id");
        assertThat(new ReplyComparison.Difference("header region", "EU", "US").ignore()).isEqualTo("header:region");
        // no value of its own
        assertThat(new ReplyComparison.Difference("body", "a", "b").ignore()).isNull();
        assertThat(new ReplyComparison.Difference("body /", "a", "b").ignore()).isNull();
        assertThat(new ReplyComparison.Difference("status code", "200", "500").ignore()).isNull();

        ReplyComparison comparison = new ReplyComparison(List.of("/items/*", "header:region"));
        assertThat(comparison.isIgnored(new ReplyComparison.Difference("body /items/0/id", "1", "2"))).isTrue();
        assertThat(comparison.isIgnored(new ReplyComparison.Difference("body /item", "1", "2"))).isFalse();
        assertThat(comparison.isIgnored(new ReplyComparison.Difference("header region", "EU", "US"))).isTrue();
        assertThat(comparison.isIgnored(new ReplyComparison.Difference("status code", "200", "500"))).isFalse();
    }

    @Test
    void otherBodiesAreComparedAsText() {
        assertThat(compare("one\r\ntwo\n", "one\ntwo")).isEmpty();
        assertThat(compare("<a/>", "<b/>")).containsExactly(new ReplyComparison.Difference("body", "<a/>", "<b/>"));
        assertThat(compare("{\"a\": 1}", ""))
                .containsExactly(new ReplyComparison.Difference("body", "{\"a\": 1}", "(an empty body)"));
    }

    @Test
    void headersThatAreAPartOfTheAnswer() {
        ReplyComparison comparison = new ReplyComparison(List.of());
        TraceRecorder.Reply recorded
                = body("x", Map.of("Content-Type", "text/plain", "CamelHttpResponseCode", "201", "id", "1"));

        assertThat(comparison.compare(recorded,
                body("x", Map.of("content-type", "text/plain", "CamelHttpResponseCode", "201", "id", "2")), false)).isEmpty();
        assertThat(comparison.compare(recorded, body("x", Map.of("content-type", "text/xml")), false)).containsExactly(
                new ReplyComparison.Difference("header Content-Type", "text/plain", "text/xml"),
                new ReplyComparison.Difference("header CamelHttpResponseCode", "201", "(none)"));
        // a header that was not recorded, such as one an HTTP server adds
        assertThat(comparison.compare(body("x"), recorded, false)).isEmpty();
    }

    @Test
    void anExceptionIsAnAnswerToo() {
        ReplyComparison comparison = new ReplyComparison(List.of());
        TraceRecorder.Reply recorded = failed("java.lang.IllegalArgumentException", "No quantity");

        assertThat(comparison.compare(recorded, failed("java.lang.IllegalArgumentException", "No quantity"), false)).isEmpty();
        assertThat(comparison.compare(recorded, body("ok"), false))
                .containsExactly(new ReplyComparison.Difference("answer", "IllegalArgumentException: No quantity", "ok"));
        assertThat(comparison.compare(body("ok"), failed("a.B", null), false))
                .containsExactly(new ReplyComparison.Difference("answer", "ok", "B"));
    }

    @Test
    void anErrorOverHttpIsComparedByItsStatusCode() {
        ReplyComparison comparison = new ReplyComparison(List.of());
        String type = "org.apache.camel.http.base.HttpOperationFailedException";
        TraceRecorder.Reply e422 = failed(type, "HTTP operation failed invoking http://localhost/api with statusCode: 422");
        TraceRecorder.Reply e500 = failed(type, "HTTP operation failed invoking http://localhost/api with statusCode: 500");
        TraceRecorder.Reply recorded = body("wrong", Map.of("CamelHttpResponseCode", "422"));

        assertThat(comparison.compare(recorded, e422, true)).isEmpty();
        assertThat(comparison.compare(recorded, e500, true))
                .containsExactly(new ReplyComparison.Difference("status code", "422", "500"));
        // an exception of the route is a 500 to the client
        assertThat(comparison.compare(failed("a.B", "x"), e500, true)).isEmpty();
        assertThat(comparison.compare(body("ok"), e500, true))
                .containsExactly(new ReplyComparison.Difference("status code", "200", "500"));
        // the route itself failed on a call to a service
        assertThat(comparison.compare(recorded, e422, false)).hasSize(1);
    }

    private static List<ReplyComparison.Difference> response(
            TraceRecorder.Reply recorded, int code, String body, String contentType, String method) {
        Map<String, String> headers = contentType != null
                ? Map.of("CamelHttpResponseCode", "" + code, "Content-Type", contentType)
                : Map.of("CamelHttpResponseCode", "" + code);
        return new ReplyComparison(List.of("/at")).compareResponse(recorded, body(body, headers), method);
    }

    @Test
    void anHttpResponse() {
        TraceRecorder.Reply json = body("{\"id\": 1, \"at\": 1}", Map.of("Content-Type", "application/json"));

        assertThat(response(json, 200, "{\"at\":2,\"id\":1}", "application/json;charset=UTF-8", "GET")).isEmpty();
        assertThat(response(json, 200, "{\"id\":2}", "text/plain", "GET")).containsExactly(
                new ReplyComparison.Difference("header Content-Type", "application/json", "text/plain"),
                new ReplyComparison.Difference("body /id", "1", "2"));
        assertThat(response(json, 200, "{\"id\":1}", null, "GET")).containsExactly(
                new ReplyComparison.Difference("header Content-Type", "application/json", "(none)"));
        // an error is another answer as a whole
        assertThat(response(json, 400, "{\"error\":1}", "application/json", "GET")).containsExactly(
                new ReplyComparison.Difference("status code", "200", "400"),
                new ReplyComparison.Difference("body", "{\"id\": 1, \"at\": 1}", "{\"error\":1}"));
        // the body of an answer with an error status is compared too
        TraceRecorder.Reply error = body("no", Map.of("CamelHttpResponseCode", "422"));
        assertThat(response(error, 422, "no", null, "GET")).isEmpty();
        assertThat(response(error, 422, "yes", null, "GET"))
                .containsExactly(new ReplyComparison.Difference("body", "no", "yes"));
        assertThat(response(json, 200, "", "application/json", "HEAD")).isEmpty();
    }

    @Test
    void anHttpResponseWithoutABody() {
        TraceRecorder.Reply empty = body("", Map.of("Content-Type", "application/json"));

        assertThat(response(empty, 204, "", null, "DELETE")).isEmpty();
        assertThat(response(empty, 200, "", null, "DELETE")).isEmpty();
        assertThat(response(empty, 200, "x", null, "DELETE"))
                .containsExactly(new ReplyComparison.Difference("body", "(an empty body)", "x"));
        assertThat(response(body("x"), 204, "", null, "DELETE")).extracting(ReplyComparison.Difference::where)
                .containsExactly("status code", "body");
    }

    @Test
    void anHttpResponseOfAnException() {
        assertThat(response(failed("a.B", "boom"), 500, "a stack trace", "text/plain", "GET")).isEmpty();
        assertThat(response(failed("a.B", "boom"), 200, "ok", null, "GET"))
                .containsExactly(new ReplyComparison.Difference("status code", "500", "200"));
    }

    @Test
    void theBindingOfTheRestDslWritesTheAnswer() {
        assertThat(response(body("Order \"3\""), 200, "\"Order \\\"3\\\"\"", "application/json", "GET")).isEmpty();
        assertThat(response(body("Order 3"), 200, "\"Order 4\"", "application/json", "GET")).hasSize(1);
    }
}
