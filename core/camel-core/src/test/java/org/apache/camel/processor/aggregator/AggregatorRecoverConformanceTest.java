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
package org.apache.camel.processor.aggregator;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.processor.BodyInAggregatingStrategy;
import org.apache.camel.spi.RecoverableAggregationRepository;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.DefaultExchangeHolder;
import org.apache.camel.support.service.ServiceSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Conformance tests of the aggregator model of camel verify (see {@code design/verify.adoc}, CAMEL-28215) for the
 * recovery of a recoverable aggregation repository after the send of a completed group failed: what a restart can
 * recover depends on whether the group was ever stored. The aggregator adds a group to the repository only when a
 * message does not complete it, and removes it (which moves it to the completed store of a recoverable repository) only
 * when the group was stored. A group that its first message completes (completionSize=1, for instance) is never stored,
 * so when its send fails before the confirm there is nothing in the repository to recover. When one of the tests fails
 * after a change to the aggregator, the aggregator model needs the same change.
 * <p>
 * The crash is modelled in one JVM: the step after the aggregator fails in a first CamelContext, so the aggregator does
 * not confirm the group, which is the state a crash during the send leaves in a persistent repository. The repository
 * of that context has recovery on, as the repository of the application would (some repositories move a removed group
 * to their completed store only then), but its scan finds nothing, as a crashed JVM recovers nothing. Then a second
 * CamelContext starts the same route on a new repository instance over the same store, as a restart on a persistent
 * repository does. One JVM is enough here, unlike the crash tests that halt a child JVM: what the recover task of the
 * restart finds depends only on the store, which outlives the first context as a database outlives a crashed JVM, and
 * the new context starts without the state the first aggregator kept in memory. The store belongs to the test instance,
 * so tests do not share it.
 */
class AggregatorRecoverConformanceTest {

    private static final Duration WAIT = Duration.ofSeconds(20);

    private final Store store = new Store();
    private final List<String> failed = new CopyOnWriteArrayList<>();
    private final List<String> delivered = new CopyOnWriteArrayList<>();
    private final List<CamelContext> contexts = new CopyOnWriteArrayList<>();

    @AfterEach
    void tearDown() {
        contexts.forEach(CamelContext::stop);
    }

    /**
     * Aggregator model, recover: a group of two messages is stored when the first arrives and is moved to the completed
     * store when the second completes it. Its send fails, so it is not confirmed; after the restart the recover task
     * finds it in the completed store and sends it again, marked as redelivered, and then confirms it.
     */
    @Test
    void storedGroupIsRecoveredAfterAFailedSend() throws Exception {
        Repository first = new Repository(store, true);
        start(first, 2, true);
        send(contextOf(first), "A", "B");

        assertEquals(List.of("A+B"), failed);
        assertEquals(1, first.adds.get(), "the group should be stored when A arrives");
        assertEquals(1, first.removes.get(), "the group should be removed when B completes it");
        assertEquals(Set.of(), store.groups.keySet());
        assertEquals(List.of("A+B"), store.completedBodies(contextOf(first)), "the group should wait in the completed store");
        contextOf(first).stop();
        assertEquals(0, first.confirms.get(), "the failed group should not be confirmed, also not by the stop");

        Repository second = new Repository(store, false);
        start(second, 2, false);

        await().atMost(WAIT).until(() -> delivered.equals(List.of("A+B redelivered")));
        await().atMost(WAIT).until(store.completed::isEmpty);
        assertEquals(1, second.confirms.get(), "the recovered group should be confirmed");
    }

    /**
     * Aggregator model, recover: a group that its first message completes is never added to the repository, so it is
     * never removed into the completed store either. Its send fails, and the sender of the message still completes
     * normally (a consumer in front would commit it), so with a recoverable repository it is lost all the same. The
     * restart is there for symmetry with the stored group: it shows that the recover task runs and finds nothing, so
     * the group is never sent.
     */
    @Test
    void groupCompletedByItsFirstMessageIsNotRecoveredAfterAFailedSend() throws Exception {
        Repository first = new Repository(store, true);
        start(first, 1, true);
        send(contextOf(first), "A");

        assertEquals(List.of("A"), failed);
        assertEquals(0, first.adds.get(), "the group should never be stored");
        assertEquals(0, first.removes.get());
        assertTrue(store.groups.isEmpty());
        assertTrue(store.completed.isEmpty(), "there should be nothing to recover");
        contextOf(first).stop();
        assertEquals(0, first.confirms.get(), "the group should never be confirmed, also not by the stop");

        Repository second = new Repository(store, false);
        start(second, 1, false);

        // two scans: the first recover check has ended (checks do not overlap)
        await().atMost(WAIT).until(() -> second.scans.get() >= 2);
        assertEquals(List.of(), delivered, "the group should never be sent again");
    }

    private void start(Repository repository, int completionSize, boolean fail) throws Exception {
        CamelContext context = new DefaultCamelContext();
        // a graceful stop that does not end is a failure of the test, not a wait of 45 seconds
        context.getShutdownStrategy().setTimeout(10);
        repository.context = context;
        contexts.add(context);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:in").routeId("aggRoute")
                        .aggregate(header("id"), new BodyInAggregatingStrategy()).id("agg")
                        .aggregationRepository(repository).completionSize(completionSize)
                        .process(e -> {
                            String body = e.getMessage().getBody(String.class);
                            if (fail) {
                                failed.add(body);
                                throw new IllegalStateException("the send of the group fails");
                            }
                            boolean redelivered = e.getMessage().getHeader(Exchange.REDELIVERED, false, Boolean.class);
                            delivered.add(body + (redelivered ? " redelivered" : ""));
                        });
            }
        });
        context.start();
    }

    private static CamelContext contextOf(Repository repository) {
        return repository.context;
    }

    private void send(CamelContext context, String... bodies) throws Exception {
        try (ProducerTemplate template = context.createProducerTemplate()) {
            for (String body : bodies) {
                Exchange sent = template.send("direct:in", e -> {
                    e.getMessage().setBody(body);
                    e.getMessage().setHeader("id", "k");
                });
                assertNull(sent.getException(), "the failure of the send of the group should not reach the sender");
            }
        }
        await().atMost(WAIT).until(() -> failed.size() == 1);
    }

    /**
     * The data of a persistent repository, which outlives a CamelContext: the groups by correlation key, and the
     * completed store by exchange id.
     */
    private static final class Store {
        private final Map<String, DefaultExchangeHolder> groups = new ConcurrentHashMap<>();
        private final Map<String, DefaultExchangeHolder> completed = new ConcurrentHashMap<>();

        List<String> completedBodies(CamelContext context) {
            return completed.values().stream()
                    .map(h -> Repository.unmarshal(context, h).getMessage().getBody(String.class)).toList();
        }
    }

    /**
     * A recoverable repository over a store, which moves a removed group to the completed store and deletes it from
     * there on confirm, as JdbcAggregationRepository (camel-sql) does. Its recovery is always on; an instance that
     * stands for a crashed JVM scans nothing, so it never recovers. It counts its calls.
     */
    private static final class Repository extends ServiceSupport implements RecoverableAggregationRepository {

        private final Store store;
        private final boolean crashed;
        private final AtomicInteger adds = new AtomicInteger();
        private final AtomicInteger removes = new AtomicInteger();
        private final AtomicInteger confirms = new AtomicInteger();
        private final AtomicInteger scans = new AtomicInteger();
        private volatile CamelContext context;

        Repository(Store store, boolean crashed) {
            this.store = store;
            this.crashed = crashed;
        }

        @Override
        public Exchange add(CamelContext camelContext, String key, Exchange exchange) {
            adds.incrementAndGet();
            DefaultExchangeHolder old = store.groups.put(key, DefaultExchangeHolder.marshal(exchange, true));
            return old != null ? unmarshal(camelContext, old) : null;
        }

        @Override
        public Exchange get(CamelContext camelContext, String key) {
            DefaultExchangeHolder holder = store.groups.get(key);
            return holder != null ? unmarshal(camelContext, holder) : null;
        }

        @Override
        public void remove(CamelContext camelContext, String key, Exchange exchange) {
            removes.incrementAndGet();
            store.groups.remove(key);
            store.completed.put(exchange.getExchangeId(), DefaultExchangeHolder.marshal(exchange, true));
        }

        @Override
        public void confirm(CamelContext camelContext, String exchangeId) {
            confirms.incrementAndGet();
            store.completed.remove(exchangeId);
        }

        @Override
        public Set<String> getKeys() {
            return Set.copyOf(store.groups.keySet());
        }

        @Override
        public Set<String> scan(CamelContext camelContext) {
            scans.incrementAndGet();
            return crashed ? Set.of() : Set.copyOf(store.completed.keySet());
        }

        @Override
        public Exchange recover(CamelContext camelContext, String exchangeId) {
            DefaultExchangeHolder holder = store.completed.get(exchangeId);
            return holder != null ? unmarshal(camelContext, holder) : null;
        }

        private static Exchange unmarshal(CamelContext camelContext, DefaultExchangeHolder holder) {
            Exchange answer = new DefaultExchange(camelContext);
            DefaultExchangeHolder.unmarshal(answer, holder);
            return answer;
        }

        @Override
        public void setRecoveryInterval(long interval, TimeUnit timeUnit) {
        }

        @Override
        public void setRecoveryInterval(long interval) {
        }

        @Override
        public long getRecoveryInterval() {
            return 100;
        }

        @Override
        public void setUseRecovery(boolean useRecovery) {
        }

        @Override
        public boolean isUseRecovery() {
            return true;
        }

        @Override
        public void setDeadLetterUri(String deadLetterUri) {
        }

        @Override
        public String getDeadLetterUri() {
            return null;
        }

        @Override
        public void setMaximumRedeliveries(int maximumRedeliveries) {
        }

        @Override
        public int getMaximumRedeliveries() {
            return 0;
        }
    }
}
