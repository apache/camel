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
package org.apache.camel.cli.connector;

import java.io.IOException;
import java.net.ConnectException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.stub.StubComponent;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.CliConnectorFactory;
import org.apache.camel.util.StopWatch;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The stubs with the answers of a recording, for any message (camel run --stub-answers, CAMEL-29094).
 */
class StubAnswersTest {

    @TempDir
    Path dir;

    private CamelContext context;

    @BeforeEach
    void start() {
        context = new DefaultCamelContext();
        // as --stub does
        for (String scheme : List.of("sql", "http", "kafka")) {
            context.addComponent(scheme, new StubComponent());
        }
    }

    @AfterEach
    void stop() {
        context.stop();
    }

    private void route(String uri) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").toD(uri);
            }
        });
        context.start();
    }

    private void record(String file, String... calls) throws IOException {
        Path path = dir.resolve(file);
        Files.createDirectories(path.getParent());
        Files.writeString(path, "[" + String.join(",", calls) + "]");
    }

    private StubAnswers use(double delay) throws IOException {
        StubAnswers answers = StubAnswers.read(dir, delay);
        context.getCamelContextExtension().addSendHook(answers);
        return answers;
    }

    private static String call(String endpoint, String body, String id, String answer) {
        return """
                {"endpoint": "%s", "request": {"headers": {"id": "%s", "other": "x"}, "changedHeaders": ["id"], "body": "%s"},
                 "elapsed": 0, "answer": {"body": "%s", "types": {"body": "java.lang.String"}}}"""
                .formatted(endpoint, id, body, answer);
    }

    private Exchange send(String body, Map<String, Object> headers) {
        Exchange exchange = context.getEndpoint("direct:start").createExchange(ExchangePattern.InOut);
        exchange.getMessage().setBody(body);
        exchange.getMessage().setHeaders(new HashMap<>(headers));
        return context.createProducerTemplate().send("direct:start", exchange);
    }

    private String ask(String body, String id) {
        Exchange answer = send(body, Map.of("id", id));
        assertThat(answer.getException()).isNull();
        return answer.getMessage().getBody(String.class);
    }

    @Test
    void theAnswerOfTheParameterInTheEndpoint() throws Exception {
        String sql = "sql:select * from customer where id = :#id";
        record("001.calls.json", call(sql, "order 1", "7", "Ann"));
        record("002.calls.json", call(sql, "order 2", "8", "Bob"));
        use(1);
        route(sql);

        // another order than the recorded ones, and the same customer again
        assertThat(ask("order 9", "8")).isEqualTo("Bob");
        assertThat(ask("order 9", "7")).isEqualTo("Ann");
        assertThat(ask("order 9", "8")).isEqualTo("Bob");
        // the parameter says more than the body
        assertThat(ask("order 1", "8")).isEqualTo("Bob");
        // a customer that was not recorded gets the closest: the body is the one of order 2
        assertThat(ask("order 2", "99")).isEqualTo("Bob");
    }

    @Test
    void theAnswerOfTheBodyAndThenOfTheHeadersOfTheRoute() throws Exception {
        record("orders/001.calls.json", call("http://pay/charge", "one", "7", "paid 1"));
        record("orders/002.calls.json", call("http://pay/charge", "two", "8", "paid 2"));
        // no recorded calls
        record("orders/001.json");
        assertThat(use(1).size()).isEqualTo(2);
        route("http://pay/charge");

        assertThat(ask("two", "7")).isEqualTo("paid 2");
        assertThat(ask("three", "8")).isEqualTo("paid 2");
        assertThat(ask("three", "7")).isEqualTo("paid 1");
    }

    @Test
    void theSameCallTakesTurns() throws Exception {
        String uri = "http://jobs/status";
        record("001.calls.json", call(uri, "a", "7", "pending"), call(uri, "a", "7", "done"));
        use(1);
        route(uri);

        assertThat(List.of(ask("a", "7"), ask("a", "7"), ask("a", "7"))).containsExactly("pending", "done", "pending");
    }

    @Test
    void aDynamicAddressHasItsOwnAnswer() throws Exception {
        record("001.calls.json", call("http://stock/items/MUG", "a", "7", "12"), call("http://stock/items/CAP", "a", "7", "3"));
        use(1);
        route("http://stock/items/${header.item}");

        assertThat(send("x", Map.of("item", "CAP")).getMessage().getBody(String.class)).isEqualTo("3");
        // not recorded: as a stub without answers
        Exchange other = send("x", Map.of("item", "TSHIRT"));
        assertThat(other.getException()).isNull();
        assertThat(other.getMessage().getBody()).isEqualTo("x");
    }

    @Test
    void theAddressOfHttpHasThePathAndTheQueryOfTheHeaders() throws Exception {
        // toD calls http://stock, with the rest of the address in headers
        String call = """
                {"endpoint": "http://stock", "answer": {"body": "%s"}, "request": {"body": "a",
                 "headers": {"CamelHttpPath": "/items/%s", "CamelHttpQuery": "b=2&a=1"}}}""";
        record("001.calls.json", call.formatted("12", "MUG"), call.formatted("3", "CAP"));
        use(1);
        route("http://stock");

        Map<String, Object> cap = Map.of("CamelHttpPath", "items/CAP", "CamelHttpQuery", "a=1&b=2");
        assertThat(send("a", cap).getMessage().getBody(String.class)).isEqualTo("3");
        for (Map<String, Object> other : List.<Map<String, Object>> of(
                Map.of("CamelHttpPath", "/items/HAT", "CamelHttpQuery", "a=1&b=2"),
                Map.of("CamelHttpPath", "/items/CAP", "CamelHttpQuery", "a=1&b=3"), Map.of())) {
            assertThat(send("a", other).getMessage().getBody(String.class)).as("not recorded: " + other).isEqualTo("a");
        }
    }

    @Test
    void anotherEndpointHasNoHttpAddress() throws Exception {
        // the headers are the ones of an HTTP request that the route got
        record("001.calls.json", """
                {"endpoint": "sql:select 1", "answer": {"body": "Ann"}, "request": {"body": "a",
                 "headers": {"CamelHttpPath": "/orders/1"}}}""");
        use(1);
        route("sql:select 1");

        assertThat(send("a", Map.of("CamelHttpPath", "/orders/2")).getMessage().getBody(String.class)).isEqualTo("Ann");
    }

    @Test
    void anExceptionAndTheTime() throws Exception {
        record("001.calls.json", """
                {"endpoint": "http://pay/charge", "request": {"body": "a"}, "elapsed": 100,
                 "exception": {"type": "java.net.ConnectException", "message": "Connection refused"}}""");
        use(3);
        route("http://pay/charge");

        StopWatch watch = new StopWatch();
        Exchange answer = send("a", Map.of());

        assertThat(answer.getException()).isInstanceOf(ConnectException.class).hasMessage("Connection refused");
        assertThat(watch.taken()).isGreaterThanOrEqualTo(290);
    }

    @Test
    void aRealSystemAndAReplayDoNotGetThem() throws Exception {
        record("001.calls.json", call("direct:real", "a", "7", "recorded"), call("http://pay/charge", "a", "7", "recorded"));
        use(1);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:real").setBody(constant("real"));
                from("direct:other").to("direct:real");
            }
        });
        route("http://pay/charge");

        assertThat(context.createProducerTemplate().requestBody("direct:other", "a")).isEqualTo("real");

        ReplayedCalls calls = new ReplayedCalls(
                (JsonArray) Jsoner.deserialize("[" + call("http://pay/charge", "a", "7", "replayed") + "]"), 0);
        Exchange replay = context.getEndpoint("direct:start").createExchange(ExchangePattern.InOut);
        replay.getMessage().setBody("a");
        calls.start(replay);
        context.createProducerTemplate().send("direct:start", replay);
        assertThat(replay.getMessage().getBody()).isEqualTo("replayed");
    }

    @Test
    void theConnectorReadsThem() throws Exception {
        record("001.calls.json", call("http://pay/charge", "a", "7", "paid"));
        // only the connector of this test
        var disabled = new DefaultCliConnectorFactory();
        disabled.setEnabled(false);
        context.getCamelContextExtension().addContextPlugin(CliConnectorFactory.class, disabled);
        context.getPropertiesComponent().addInitialProperty("camel.jbang.stubAnswers", dir.toString());
        context.getPropertiesComponent().addInitialProperty("camel.jbang.stubDelay", "none");
        LocalCliConnector connector = new LocalCliConnector(new DefaultCliConnectorFactory()) {
            @Override
            protected CliConnectorTransport createTransport(String name) {
                return new CliConnectorTransport() {
                    @Override
                    public void configure(
                            CamelContext camelContext, CliActionDispatcher dispatcher, CliSnapshotProducer snapshots,
                            Runnable shutdown) {
                    }

                    @Override
                    public void start() {
                    }

                    @Override
                    public void stop() {
                    }
                };
            }
        };
        connector.setCamelContext(context);
        // before the routes, as camel run does
        connector.start();
        route("http://pay/charge");

        assertThat(ask("b", "1")).isEqualTo("paid");

        connector.stop();
        assertThat(context.getCamelContextExtension().getSendHooks()).isEmpty();
    }

    @Test
    void theFilesAndTheDelay() throws Exception {
        record("a/002.calls.json");
        record("a/001.calls.json");
        record("001.calls.json");
        record("001.source.json");
        assertThat(StubAnswers.files(dir)).extracting(f -> dir.relativize(f).toString().replace('\\', '/'))
                .containsExactly("001.calls.json", "a/001.calls.json", "a/002.calls.json");

        assertThat(StubAnswers.delay(null)).isEqualTo(1);
        assertThat(StubAnswers.delay("recorded")).isEqualTo(1);
        assertThat(StubAnswers.delay("none")).isZero();
        assertThat(StubAnswers.delay("0.5")).isEqualTo(0.5);
        assertThatThrownBy(() -> StubAnswers.delay("fast")).isInstanceOf(IllegalArgumentException.class);

        Files.writeString(dir.resolve("003.calls.json"), "{}");
        assertThatThrownBy(() -> StubAnswers.read(dir, 1)).isInstanceOf(IOException.class)
                .hasMessageContaining("003.calls.json");
    }
}
