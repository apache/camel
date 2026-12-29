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
package org.apache.camel.impl.debugger;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.BacklogTracer;
import org.apache.camel.spi.BacklogTracerEventMessage;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.ProcessorEndpoint;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The calls to external systems that the traces of a route have while the tracer is enabled (CAMEL-29022).
 */
public class BacklogTracerCallsTest extends ContextTestSupport {

    private final CountDownLatch latch = new CountDownLatch(1);
    private BacklogTracer tracer;

    @BeforeEach
    void tracer() {
        tracer = context.getCamelContextExtension().getContextPlugin(BacklogTracer.class);
        tracer.setRemoveOnDump(false);
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.setBacklogTracing(true);
        return context;
    }

    /** An external system: it answers with its name, fails, waits, or gives nothing back. */
    private static final class External extends DefaultComponent {
        private final CountDownLatch latch;

        private External(CountDownLatch latch) {
            this.latch = latch;
        }

        @Override
        protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) {
            parameters.clear();
            return new ProcessorEndpoint(uri, this, e -> {
                switch (remaining) {
                    case "fail" -> throw new IllegalStateException("no", new IOException("refused"));
                    case "slow" -> assertTrue(latch.await(20, TimeUnit.SECONDS));
                    case "queue" -> e.getMessage().setHeader("messageId", "M1");
                    default -> e.getMessage().setBody(remaining + " of " + e.getMessage().getBody(String.class));
                }
            });
        }
    }

    @SuppressWarnings("unchecked")
    private List<JsonObject> events(String route) {
        List<JsonObject> answer = new ArrayList<>();
        for (BacklogTracerEventMessage event : tracer.dumpAllTracedMessages()) {
            JsonObject jo = (JsonObject) event.asJSon();
            if (route.equals(jo.getString("routeId"))) {
                answer.add(jo);
            }
        }
        return answer;
    }

    /** The calls of the last event of the route. */
    private List<JsonObject> calls(String route) {
        List<JsonObject> last = events(route).stream().filter(e -> e.getBoolean("last")).toList();
        assertEquals(1, last.size());
        List<JsonObject> answer = new ArrayList<>();
        if (last.get(0).get("calls") instanceof JsonArray calls) {
            calls.forEach(c -> answer.add((JsonObject) c));
        }
        return answer;
    }

    private static String text(JsonObject call, String message) {
        JsonObject body = call.<JsonObject> getMap(message).getMap("body");
        return body != null ? body.getString("value") : null;
    }

    @Test
    void theCallsOfEachKindOfStep() {
        template.sendBody("direct:start", "in");

        List<JsonObject> calls = calls("start");
        // also those in the route it calls; not the calls to direct and mock
        assertEquals(List.of("ext://a", "ext://b", "ext://c", "ext://d", "ext://queue", "ext://e"),
                calls.stream().map(c -> c.getString("endpointUri")).toList());
        assertEquals("in", text(calls.get(0), "request"));
        assertEquals("a of in", text(calls.get(0), "answer"));
        assertEquals("a", calls.get(0).getString("nodeId"));
        // the answer of the enrich itself, before its aggregation strategy
        assertEquals("b of a of in", text(calls.get(1), "answer"));
        assertTrue(calls.get(0).getLong("elapsed") >= 0);
        // a system that gives no body
        assertNull(text(calls.get(4), "answer"));
        assertTrue(calls.get(4).get("answer").toString().contains("messageId"));
        // the route it calls has its own
        assertEquals(List.of("ext://e"), calls("sub").stream().map(c -> c.getString("endpointUri")).toList());
    }

    @Test
    void theExceptionAndItsCause() {
        assertThrows(Exception.class, () -> template.sendBody("direct:fail", "in"));

        JsonObject exception = calls("fail").get(0).getMap("exception");
        assertEquals("java.lang.IllegalStateException", exception.getString("type"));
        assertEquals("no", exception.getString("message"));
        assertFalse(exception.containsKey("stackTrace"));
        assertEquals("java.io.IOException", exception.<JsonObject> getMap("cause").getString("type"));
    }

    @Test
    void noPasswordInTheEndpoint() {
        template.sendBody("direct:secret", "in");

        assertEquals("ext://a?password=xxxxxx", calls("secret").get(0).getString("endpointUri"));
    }

    @Test
    void theCopiesOfASplit() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:split");
        mock.expectedMessageCount(3);

        template.sendBody("direct:split", List.of("1", "2", "3"));

        assertMockEndpointsSatisfied();
        assertEquals(List.of("a of 1", "a of 2", "a of 3"),
                calls("split").stream().map(c -> text(c, "answer")).sorted().toList());
    }

    /** The route is done before the call of the wire tap is: without an answer, and not as a call that is not there. */
    @Test
    void aCallTheRouteDoesNotWaitFor() {
        template.sendBody("direct:tap", "in");

        List<JsonObject> calls = calls("tap");
        assertEquals(1, calls.size());
        assertEquals("ext://slow", calls.get(0).getString("endpointUri"));
        assertNull(calls.get(0).get("answer"));
        latch.countDown();
    }

    /** The traces are read at any time: the endpoint of the route is there before the route is done. */
    @Test
    void theEndpointWhileTheRouteRuns() throws Exception {
        Future<Exchange> running = template.asyncSend("direct:slow", e -> e.getMessage().setBody("in"));
        List<JsonObject> events = new ArrayList<>();
        await().atMost(20, TimeUnit.SECONDS).until(() -> {
            events.addAll(events("slow"));
            return !events.isEmpty();
        });

        assertEquals("direct://slow", events.get(0).getString("endpointUri"));
        latch.countDown();
        assertNull(running.get(20, TimeUnit.SECONDS).getException());
    }

    @Test
    void nothingWhileTheTracerIsOff() {
        assertNotNull(context.getCamelContextExtension().getSendHook());
        tracer.setEnabled(false);
        assertNull(context.getCamelContextExtension().getSendHook());

        Exchange exchange = template.send("direct:start", e -> e.getMessage().setBody("in"));

        assertNull(BacklogTracerCalls.get(exchange));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                context.addComponent("ext", new External(latch));

                from("direct:start").routeId("start").to("ext:a").id("a")
                        .enrich("ext:b", (oldExchange, newExchange) -> oldExchange)
                        .multicast().to("ext:c", "ext:d").end()
                        .recipientList(constant("ext:queue")).to("mock:done").to("direct:sub");
                from("direct:sub").routeId("sub").toD("ext:${body.substring(0,0)}e");
                from("direct:secret").routeId("secret").to("ext:a?password=abc");
                from("direct:fail").routeId("fail").errorHandler(noErrorHandler()).to("ext:fail");
                from("direct:split").routeId("split").split(body()).parallelProcessing().to("ext:a").to("mock:split");
                from("direct:tap").routeId("tap").process(e -> {
                    // as a wire tap, whose call runs already
                    Exchange copy = e.copy();
                    context.createProducerTemplate().asyncSend("ext:slow", copy);
                    await().atMost(20, TimeUnit.SECONDS)
                            .until(() -> BacklogTracerCalls.since(e, 0) != null);
                });
                from("direct:slow").routeId("slow").to("ext:slow");
            }
        };
    }
}
