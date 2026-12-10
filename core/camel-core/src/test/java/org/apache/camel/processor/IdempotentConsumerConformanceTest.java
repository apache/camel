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
package org.apache.camel.processor;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.IdempotentRepository;
import org.apache.camel.support.KeyValueIdempotentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Conformance tests of the idempotent consumer model of {@code camel verify} (design/verify.adoc, CAMEL-28215). Each
 * test pins one step of the model on the real EIP, so that a change of the idempotent consumer that breaks one of them
 * names the part of the model to update: "ack" (when the key is stored or removed) or "drops" (when a message ends
 * without its effect on purpose). The call of a route is a step of the block ({@code mock:call}), and a test records
 * whether the repository has the key when a step runs. What a crash does is pinned by
 * {@link IdempotentConsumerCrashConformanceTest}.
 */
class IdempotentConsumerConformanceTest extends ContextTestSupport {

    private final IdempotentRepository repository = new KeyValueIdempotentRepository();
    // whether the repository has the key when the step of that name runs
    private final Map<String, Boolean> stored = new ConcurrentHashMap<>();
    private final AtomicInteger failures = new AtomicInteger();

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:default")
                        .idempotentConsumer(header("messageId"), repository)
                            .process(e -> record(e, "block"))
                            .to("mock:call")
                        .end()
                        .process(e -> record(e, "after"))
                        .to("mock:after");

                from("direct:notEager")
                        .idempotentConsumer(header("messageId"), repository).eager(false)
                            .process(e -> record(e, "block"))
                            .to("mock:call")
                        .end()
                        .process(e -> record(e, "after"));

                from("direct:completionEager")
                        .idempotentConsumer(header("messageId"), repository).eager(false).completionEager(true)
                            .process(e -> record(e, "block"))
                            .to("mock:call")
                        .end()
                        .process(e -> record(e, "after"));

                for (boolean eager : new boolean[] { true, false }) {
                    for (boolean removeOnFailure : new boolean[] { true, false }) {
                        from("direct:failed-" + eager + "-" + removeOnFailure)
                                .idempotentConsumer(header("messageId"), repository)
                                    .eager(eager).removeOnFailure(removeOnFailure)
                                    .process(e -> failFirstAttempts())
                                    .to("mock:call")
                                .end();
                    }
                }
            }
        };
    }

    private void record(Exchange exchange, String step) {
        stored.put(step, repository.contains(exchange.getIn().getHeader("messageId", String.class)));
    }

    private void failFirstAttempts() {
        if (failures.getAndDecrement() > 0) {
            throw new IllegalStateException("Forced failure");
        }
    }

    private Exchange send(String uri, String messageId) {
        return template.send(uri, exchange -> {
            exchange.getIn().setBody("body-" + messageId);
            exchange.getIn().setHeader("messageId", messageId);
        });
    }

    /**
     * Model: idempotent consumer, ack. Step: with no option set, eager is true and the key is stored before the steps
     * of the block run (so before the call).
     */
    @Test
    void eagerIsTheDefaultAndStoresTheKeyBeforeTheBlock() throws Exception {
        getMockEndpoint("mock:call").expectedBodiesReceived("body-1");

        Exchange out = send("direct:default", "1");

        assertMockEndpointsSatisfied();
        assertNull(out.getException());
        assertTrue(stored.get("block"), "The key should be stored before the steps of the block run");
    }

    /**
     * Model: idempotent consumer, ack. Step: with eager=false the key is stored when the exchange completes, after the
     * last step of the route, not when the block ends.
     */
    @Test
    void notEagerStoresTheKeyWhenTheExchangeCompletes() throws Exception {
        getMockEndpoint("mock:call").expectedBodiesReceived("body-1");

        Exchange out = send("direct:notEager", "1");

        assertMockEndpointsSatisfied();
        assertNull(out.getException());
        assertFalse(stored.get("block"), "The key should not be stored while the block runs");
        assertFalse(stored.get("after"), "The key should not be stored when the block ends");
        assertTrue(repository.contains("1"), "The key should be stored when the exchange completes");
    }

    /**
     * Model: idempotent consumer, ack. Step: with completionEager=true (and eager=false) the key is stored when the
     * block ends, before the steps after the block run.
     */
    @Test
    void completionEagerStoresTheKeyWhenTheBlockEnds() throws Exception {
        getMockEndpoint("mock:call").expectedBodiesReceived("body-1");

        Exchange out = send("direct:completionEager", "1");

        assertMockEndpointsSatisfied();
        assertNull(out.getException());
        assertFalse(stored.get("block"), "The key should not be stored while the block runs");
        assertTrue(stored.get("after"), "The key should be stored when the block ends");
    }

    /**
     * Model: idempotent consumer, ack and drops. Step: an exchange fails in the block before the call. The key stays in
     * the repository only with eager=true and removeOnFailure=false; with eager=false it was never stored, so
     * removeOnFailure changes nothing. The same message sent again is processed again when the key is gone. When the
     * key stayed, it is skipped exactly as a real duplicate is: the duplicate property, no exception, and no call. The
     * repository cannot tell the two apart, so the model counts this skip as an intended drop only when the message
     * that stored the key produced its effect. E1 is the same skip after a crash, which runs no on completion, so there
     * removeOnFailure=true does not remove the key either.
     */
    @ParameterizedTest(name = "eager={0}, removeOnFailure={1}")
    @CsvSource({ "true, true, false", "true, false, true", "false, true, false", "false, false, false" })
    void failedExchangeKeepsTheKeyOnlyWhenEagerAndNotRemoveOnFailure(
            boolean eager, boolean removeOnFailure, boolean keyStays)
            throws Exception {
        String uri = "direct:failed-" + eager + "-" + removeOnFailure;
        failures.set(1);
        getMockEndpoint("mock:call").expectedMessageCount(keyStays ? 0 : 1);

        Exchange failed = send(uri, "1");
        assertNotNull(failed.getException());
        assertEquals(keyStays, repository.contains("1"));

        Exchange again = send(uri, "1");

        assertMockEndpointsSatisfied();
        assertNull(again.getException());
        assertEquals(keyStays, again.getProperty(Exchange.DUPLICATE_MESSAGE) != null);
        assertTrue(repository.contains("1"), "The key should be stored after the second message");
    }

    /**
     * Model: idempotent consumer, drops. Step: a message whose key is stored is skipped as a duplicate: the steps of
     * the block do not run, the exchange gets the duplicate property and completes without an exception (so its
     * consumer commits it, as for a message that was processed), and the key stays. The skip ends the block only: the
     * steps after the block run for the duplicate too.
     */
    @Test
    void duplicateIsSkippedAndTheStepsAfterTheBlockRun() throws Exception {
        getMockEndpoint("mock:call").expectedBodiesReceived("body-1");
        getMockEndpoint("mock:after").expectedBodiesReceived("body-1", "body-1");

        Exchange first = send("direct:default", "1");
        Exchange duplicate = send("direct:default", "1");

        assertMockEndpointsSatisfied();
        assertNull(first.getProperty(Exchange.DUPLICATE_MESSAGE));
        assertEquals(Boolean.TRUE, duplicate.getProperty(Exchange.DUPLICATE_MESSAGE));
        assertFalse(duplicate.isFailed());
        assertTrue(repository.contains("1"));
    }
}
