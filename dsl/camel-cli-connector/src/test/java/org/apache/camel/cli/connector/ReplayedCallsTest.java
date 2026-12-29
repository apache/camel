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

import java.net.ConnectException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelExchangeException;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.stub.StubComponent;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.ProcessorEndpoint;
import org.apache.camel.util.StopWatch;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The recorded calls to external systems, played back by the stubs of these systems (CAMEL-29022).
 */
class ReplayedCallsTest {

    private final List<Object> received = new CopyOnWriteArrayList<>();
    private CamelContext context;

    @BeforeEach
    void start() {
        context = new DefaultCamelContext();
        // as --stub does
        for (String scheme : List.of("sql", "http", "kafka", "ftp")) {
            context.addComponent(scheme, new StubComponent());
        }
    }

    @AfterEach
    void stop() {
        context.stop();
    }

    private void route(RouteBuilder route) throws Exception {
        context.addRoutes(route);
        context.start();
    }

    private static ReplayedCalls calls(double delay, String... calls) throws Exception {
        return new ReplayedCalls((Collection<?>) Jsoner.deserialize("[" + String.join(",", calls) + "]"), delay);
    }

    private Exchange send(ReplayedCalls calls, Object body) {
        Exchange exchange = context.getEndpoint("direct:start").createExchange(ExchangePattern.InOut);
        exchange.getMessage().setBody(body);
        exchange.getMessage().setHeader("id", body);
        calls.start(exchange);
        return context.createProducerTemplate().send("direct:start", exchange);
    }

    private static String call(String endpoint, String request, String answer) {
        return """
                {"endpoint": "%s", "request": {"headers": {"id": "%s"}, "body": "%s"}, "elapsed": 0,
                 "answer": {"body": "%s", "types": {"body": "java.lang.String"}}}""".formatted(endpoint, request, request,
                answer);
    }

    @Test
    void anAnswerWithItsTypesAndHeaders() throws Exception {
        route(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").setHeader("old", constant("x"))
                        .to("sql:select * from customer where id = :#id?dataSource=#ds")
                        .process(e -> received.add(e.getMessage().getBody()))
                        .setBody(simple("${body[0][name]} ${header.CamelSqlRowCount} ${header.old}"));
            }
        });
        ReplayedCalls calls = calls(1, """
                {"endpoint": "sql://select%20*%20from%20customer%20where%20id%20=%20:%23id?dataSource=%23ds",
                 "request": {"headers": {"id": "7", "old": "x"}, "body": "7"}, "elapsed": 1,
                 "answer": {"headers": {"CamelSqlRowCount": 1}, "removed": ["old"], "body": [{"ID": 7, "NAME": "Ann"}],
                            "types": {"header/CamelSqlRowCount": "java.lang.Integer", "body": "List",
                                      "body/*": "CaseInsensitiveMap", "body/*/ID": "java.lang.Long"}}}""");

        Exchange answer = send(calls, "7");

        assertThat(answer.getException()).isNull();
        assertThat(answer.getMessage().getBody()).isEqualTo("Ann 1 ");
        assertThat(((Map<?, ?>) ((List<?>) received.get(0)).get(0)).get("id")).isEqualTo(7L);
        assertThat(calls.report(null)).isEmpty();
    }

    /** A copy of the message asks the same recorded calls, and gets the answer to what it asks. */
    @Test
    void theAnswerToWhatIsSentInASplit() throws Exception {
        route(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").split(body()).parallelProcessing().to("direct:lookup").end();
                from("direct:lookup").setHeader("id", body()).to("sql:lookup")
                        .process(e -> received.add(e.getMessage().getHeader("id") + "=" + e.getMessage().getBody()));
            }
        });
        ReplayedCalls calls = calls(1, call("sql:lookup", "7", "Ann"), call("sql:lookup", "8", "Bob"),
                call("sql:lookup", "9", "Cid"));

        send(calls, List.of("9", "7", "8"));

        assertThat(received).containsExactlyInAnyOrder("7=Ann", "8=Bob", "9=Cid");
        assertThat(calls.report(null)).isEmpty();
    }

    @Test
    void aCallWithSomethingElseThanRecordedAndOneThatWasNotRecorded() throws Exception {
        route(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to("sql:lookup").to("sql:other").to("sql:lookup");
            }
        });
        ReplayedCalls calls = calls(1, call("sql:lookup", "7", "Ann"));

        Exchange answer = send(calls, "8");

        assertThat(answer.getMessage().getBody()).isEqualTo("Ann");
        JsonObject report = calls.report(null);
        JsonObject changed = (JsonObject) ((JsonArray) report.get("changed")).get(0);
        assertThat(changed.getInteger("call")).isZero();
        assertThat(changed.<JsonObject> getMap("body").getString("value")).isEqualTo("8");
        // the header came with the message, so it is not the route that sends another one
        assertThat(changed).doesNotContainKey("headers");
        assertThat(report.get("notRecorded")).isEqualTo(new JsonArray(
                List.of(new JsonObject(Map.of("endpoint", "sql://other")),
                        new JsonObject(Map.of("endpoint", "sql://lookup", "again", true)))));
    }

    /** Only the headers that the route sets, changes or removes are its own (CAMEL-29029). */
    @Test
    void theHeadersTheRouteSends() throws Exception {
        route(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").setHeader("country", constant("SE")).setHeader("new", constant("1"))
                        .setHeader("same", constant("2")).to("sql:lookup");
            }
        });
        ReplayedCalls calls = calls(1, """
                {"endpoint": "sql:lookup", "answer": {},
                 "request": {"headers": {"Host": "a", "country": "DK", "same": "2", "old": "3"}, "body": "7",
                             "changedHeaders": ["country", "same", "old", "id"]}}""");

        send(calls, "7");

        JsonArray headers = (JsonArray) ((JsonObject) ((JsonArray) calls.report(null).get("changed")).get(0)).get("headers");
        assertThat(headers.stream().map(h -> ((JsonObject) h).getString("key") + "=" + ((JsonObject) h).get("value")))
                // id was removed when it was recorded, and old is not set anymore
                .containsExactly("country=SE", "id=7", "new=1", "old=null");
    }

    /** The calls that are missing are told, and a call that the route does not wait for is given a moment. */
    @Test
    void theCallsThatAreNotMade() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        route(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").wireTap("direct:tap").to("sql:lookup");
                from("direct:tap").process(e -> assertThat(latch.await(20, TimeUnit.SECONDS)).isTrue()).to("sql:audit");
            }
        });
        ReplayedCalls calls = calls(1, call("sql:audit", "7", "ok"), call("sql:gone", "7", "Ann"),
                call("sql:lookup", "7", "Ann"));

        send(calls, "7");
        assertThat(calls.report(List.of("sql:audit", "sql:gone")).get("notCalled")).isEqualTo(new JsonArray(List.of(0, 1)));
        latch.countDown();
        await().atMost(20, TimeUnit.SECONDS)
                .until(() -> new JsonArray(List.of(1)).equals(calls.report(null).get("notCalled")));
    }

    /** A real system gives its own answer, and what is sent to it is compared as well. */
    @Test
    void aRealSystem() throws Exception {
        context.addComponent("real", new DefaultComponent() {
            @Override
            protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) {
                return new ProcessorEndpoint(uri, this, e -> e.getMessage().setBody("real"));
            }
        });
        route(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to("real:a").to("real:b");
            }
        });
        ReplayedCalls calls = calls(1, call("real:a", "7", "Ann"));

        Exchange answer = send(calls, "8");

        assertThat(answer.getMessage().getBody()).isEqualTo("real");
        JsonObject report = calls.report(null);
        assertThat((JsonArray) report.get("changed")).hasSize(1);
        assertThat(report.get("notRecorded"))
                .isEqualTo(new JsonArray(List.of(new JsonObject(Map.of("endpoint", "real://b")))));
    }

    /** The recorded endpoint of a dynamic call is shorter than the one that its stub gets. */
    @Test
    void theEndpointsOfDynamicCalls() throws Exception {
        route(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .toD("http://shop:8080/orders/${header.id}?user=me&x=1&password=secret").transform(body().append("+"))
                        .toD("kafka:orders-${header.id}?brokers=a:9092").transform(body().append("+"))
                        .toD("ftp:shop/out?fileName=${header.id}.txt");
            }
        });
        ReplayedCalls calls = calls(1, """
                {"endpoint": "http://shop:8080?password=xxxxxx&user=me", "elapsed": 0,
                 "request": {"headers": {"CamelHttpPath": "/orders/7", "CamelHttpQuery": "x=1"}},
                 "answer": {"body": "order", "types": {"body": "java.lang.String"}}}""", """
                {"endpoint": "kafka://orders-$%7Bheader.id%7D?brokers=a:9092", "request": {}, "elapsed": 0, "answer": {}}""",
                """
                        {"endpoint": "ftp://shop/out", "request": {}, "elapsed": 0,
                         "answer": {"headers": {"CamelFileNameProduced": "out/7.txt"}}}""");

        Exchange answer = send(calls, "7");

        assertThat(answer.getException()).isNull();
        assertThat(calls.report(null)).isEmpty();
        assertThat(answer.getMessage().getBody()).isEqualTo("order++");
        assertThat(answer.getMessage().getHeader("CamelFileNameProduced")).isEqualTo("out/7.txt");
    }

    @Test
    void theStubWaitsAsLongAsTheRealSystemTook() throws Exception {
        route(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to("sql:lookup");
            }
        });
        String call = "{\"endpoint\": \"sql:lookup\", \"elapsed\": 300, \"answer\": {}}";

        StopWatch watch = new StopWatch();
        send(calls(1, call), "7");
        assertThat(watch.takenAndRestart()).isGreaterThanOrEqualTo(290);
        send(calls(2, call), "7");
        assertThat(watch.taken()).isGreaterThanOrEqualTo(590);
        // an hour, which it does not wait for
        assertThat(send(calls(0, call.replace("300", "3600000")), "7").getException()).isNull();
    }

    private Exchange fail(ReplayedCalls calls) throws Exception {
        route(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to("sql:lookup");
            }
        });
        return send(calls, "7");
    }

    @Test
    void anExceptionWithItsCause() throws Exception {
        ReplayedCalls calls = calls(1, """
                {"endpoint": "sql:lookup", "elapsed": 1,
                 "exception": {"type": "java.lang.IllegalStateException", "message": "no connection",
                               "cause": {"type": "java.net.ConnectException", "message": "refused"}}}""");

        Exception exception = fail(calls).getException();

        assertThat(exception).isExactlyInstanceOf(IllegalStateException.class).hasMessage("no connection");
        assertThat(exception.getCause()).isExactlyInstanceOf(ConnectException.class).hasMessage("refused");
        assertThat(calls.report(null)).isEmpty();
    }

    /** No constructor with a message only: the class it extends. */
    @Test
    void anExceptionOfTheNearestClass() throws Exception {
        ReplayedCalls calls = calls(1, """
                {"endpoint": "sql:lookup", "exception": {"type": "%s", "message": "bad"}}""".formatted(
                NoMessageException.class.getName()));

        assertThat(fail(calls).getException()).isExactlyInstanceOf(RuntimeCamelException.class).hasMessage("bad");
        assertThat(calls.report(null).get("notRestored")).asString().contains("NoMessageException");
    }

    /** Only an exception is made by the name of its class. */
    @Test
    void aClassThatIsNoException() throws Exception {
        ReplayedCalls calls = calls(1, """
                {"endpoint": "sql:lookup", "exception": {"type": "java.io.FileOutputStream", "message": "target/no.txt"}}""");

        assertThat(fail(calls).getException()).isExactlyInstanceOf(RuntimeCamelException.class)
                .hasMessage("java.io.FileOutputStream: target/no.txt");
    }

    /** An attempt of the error handler is a call of its own. */
    @Test
    void aRedelivery() throws Exception {
        route(new RouteBuilder() {
            @Override
            public void configure() {
                onException(ConnectException.class).maximumRedeliveries(3).redeliveryDelay(0);
                from("direct:start").to("sql:lookup");
            }
        });
        String refused = """
                {"endpoint": "sql:lookup", "exception": {"type": "java.net.ConnectException", "message": "refused"}}""";

        Exchange answer = send(calls(1, refused, refused, call("sql:lookup", "7", "Ann")), "7");

        assertThat(answer.getException()).isNull();
        assertThat(answer.getMessage().getBody()).isEqualTo("Ann");
    }

    /** An HTTP request cannot carry the calls: they are for the next exchange of the route. */
    @Test
    void theNextExchangeOfTheRoute() throws Exception {
        route(new RouteBuilder() {
            @Override
            public void configure() {
                from("seda:other").routeId("other").to("sql:lookup");
                from("seda:requests").routeId("requests").to("sql:lookup");
            }
        });
        ReplayedCalls calls = calls(1, call("sql:lookup", "7", "Ann"));
        ReplayedCalls.Start start = calls.startNext(context, "requests");

        assertThat(context.createProducerTemplate().requestBodyAndHeader("seda:other", "7", "id", "7")).isEqualTo("7");
        assertThat(context.createProducerTemplate().requestBodyAndHeader("seda:requests", "7", "id", "7")).isEqualTo("Ann");
        assertThat(context.createProducerTemplate().requestBodyAndHeader("seda:requests", "7", "id", "7")).isEqualTo("7");
        assertThat(start.stop(context, null)).isEmpty();
        assertThat(context.getManagementStrategy().getEventNotifiers()).doesNotContain(start);
    }

    @Test
    void aStubWithoutAReplayWorksAsBefore() throws Exception {
        route(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to("sql:lookup");
            }
        });
        send(calls(1, call("sql:lookup", "7", "Ann")), "7");

        assertThat(context.createProducerTemplate().requestBody("direct:start", "7")).isEqualTo("7");
    }

    @Test
    void anAnswerThatWasNotRecordedInFull() throws Exception {
        ReplayedCalls calls = calls(1, """
                {"endpoint": "sql:lookup", "answer": {"missing": "the tracer cut its body"}}""");

        assertThat(fail(calls).getMessage().getBody()).isEqualTo("7");
        assertThat(calls.report(null)).isEqualTo(new JsonObject(
                Map.of("notRestored", new JsonArray(List.of("the answer of sql://lookup (the tracer cut its body)")))));
    }

    public static class NoMessageException extends RuntimeCamelException {
        public NoMessageException(CamelExchangeException cause) {
            super(cause);
        }
    }
}
