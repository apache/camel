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
package org.apache.camel.component.jcache.processor.aggregate;

import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.AggregationStrategy;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.processor.aggregate.GroupedBodyAggregationStrategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-29126: routes with {@code optimisticLocking()} and the repository with {@code optimistic=true}. The strategy
 * and the aggregator change the exchange that was read, so the repository must tell in another way if the stored group
 * is still the one that it read.
 */
@Timeout(30)
class JCacheAggregationRepositoryOptimisticRoutesTest extends JCacheAggregationRepositoryTestSupport {

    @Override
    public boolean isUseAdviceWith() {
        // each test adds its routes, and starts the context
        return true;
    }

    @Test
    void groupedBody() throws Exception {
        List<Object> bodies = sendSix(new GroupedBodyAggregationStrategy(), createRepository(true));

        assertEquals(List.of(List.of("m1", "m2", "m3"), List.of("m4", "m5", "m6")), bodies);
    }

    @Test
    void strategyThatChangesTheOldExchange() throws Exception {
        List<Object> bodies
                = sendSix(JCacheAggregationRepositoryOptimisticRoutesTest::changeOld, createRepository(true));

        assertEquals(List.of("m1+m2+m3", "m4+m5+m6"), bodies);
    }

    @Test
    void strategyThatChangesTheNewExchange() throws Exception {
        List<Object> bodies
                = sendSix(JCacheAggregationRepositoryOptimisticRoutesTest::changeNew, createRepository(true));

        assertEquals(List.of("m1+m2+m3", "m4+m5+m6"), bodies);
    }

    /**
     * The map is created with room for more entries than it gets. It is read from the store with another capacity,
     * which is part of its serialized form.
     */
    @Test
    void mapWithMoreRoomThanEntries() throws Exception {
        List<Object> bodies
                = sendSix(JCacheAggregationRepositoryOptimisticRoutesTest::mapStrategy, createRepository(true));

        assertEquals(List.of(Map.of("m1", "m1", "m2", "m2", "m3", "m3"), Map.of("m4", "m4", "m5", "m5", "m6", "m6")), bodies);
    }

    /**
     * The items have no {@code hashCode} of their own, so the set is serialized in another order after each read.
     */
    @Test
    void setOfItemsWithoutHashCode() throws Exception {
        List<Object> bodies = sendSix(JCacheAggregationRepositoryOptimisticRoutesTest::setStrategy, createRepository(true));

        assertEquals(List.of(60, 60), bodies.stream().map(b -> ((Set<?>) b).size()).toList());
    }

    @Test
    void noMessageIsLostWithManyThreadsAndTwoRepositories() throws Exception {
        sendFromManyThreads(createRepository(true), createRepository(true));
    }

    private static Exchange mapStrategy(Exchange oldExchange, Exchange newExchange) {
        Map<String, Object> group = new HashMap<>(256);
        if (oldExchange != null) {
            group.putAll(oldExchange.getMessage().getBody(Map.class));
        }
        String body = newExchange.getMessage().getBody(String.class);
        group.put(body, body);
        Exchange answer = oldExchange == null ? newExchange : oldExchange;
        answer.getMessage().setBody(group);
        return answer;
    }

    private static Exchange setStrategy(Exchange oldExchange, Exchange newExchange) {
        Set<Object> group = new HashSet<>();
        if (oldExchange != null) {
            group.addAll(oldExchange.getMessage().getBody(Set.class));
        }
        for (int i = 0; i < 20; i++) {
            group.add(new Item(newExchange.getMessage().getBody(String.class) + "-" + i));
        }
        newExchange.getMessage().setBody(group);
        return newExchange;
    }

    private static Exchange changeOld(Exchange oldExchange, Exchange newExchange) {
        if (oldExchange == null) {
            return newExchange;
        }
        oldExchange.getMessage().setBody(join(oldExchange, newExchange));
        return oldExchange;
    }

    private static Exchange changeNew(Exchange oldExchange, Exchange newExchange) {
        if (oldExchange == null) {
            return newExchange;
        }
        newExchange.getMessage().setBody(join(oldExchange, newExchange));
        return newExchange;
    }

    private static String join(Exchange oldExchange, Exchange newExchange) {
        return oldExchange.getMessage().getBody(String.class) + "+" + newExchange.getMessage().getBody(String.class);
    }

    private void addRoute(String from, AggregationStrategy strategy, JCacheAggregationRepository repository, int size)
            throws Exception {
        context().addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(from)
                        .aggregate(header("id"), strategy)
                        .aggregationRepository(repository)
                        .optimisticLocking()
                        .completionSize(size)
                        .to("mock:result");
            }
        });
    }

    private List<Object> sendSix(AggregationStrategy strategy, JCacheAggregationRepository repository) throws Exception {
        addRoute("direct:one", strategy, repository, 3);
        context().start();

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(2);
        for (int i = 1; i <= 6; i++) {
            template().sendBodyAndHeader("direct:one", "m" + i, "id", "g");
        }
        mock.assertIsSatisfied();
        assertTrue(repository.getKeys().isEmpty(), "the completed groups must be removed");
        return mock.getReceivedExchanges().stream().map(e -> e.getMessage().getBody()).toList();
    }

    private void send(String uri, CyclicBarrier barrier, int count, AtomicReference<Exception> failure) {
        // one template per sender thread, created before the threads start sending together
        try (ProducerTemplate producer = context().createProducerTemplate()) {
            barrier.await(10, TimeUnit.SECONDS);
            for (int i = 0; i < count; i++) {
                producer.sendBodyAndHeader(uri, 1, "id", "g");
            }
        } catch (Exception e) {
            failure.compareAndSet(null, e);
        }
    }

    private void sendFromManyThreads(JCacheAggregationRepository one, JCacheAggregationRepository two) throws Exception {
        int threads = 4;
        int perThread = 50;
        AggregationStrategy sum = (oldExchange, newExchange) -> {
            if (oldExchange == null) {
                return newExchange;
            }
            oldExchange.getMessage().setBody(
                    oldExchange.getMessage().getBody(Integer.class) + newExchange.getMessage().getBody(Integer.class));
            return oldExchange;
        };
        addRoute("direct:one", sum, one, threads * perThread);
        addRoute("direct:two", sum, two, threads * perThread);
        context().start();

        // exactly one aggregate, with every message of every thread
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived(threads * perThread);
        mock.setAssertPeriod(500);

        CyclicBarrier barrier = new CyclicBarrier(threads);
        AtomicReference<Exception> failure = new AtomicReference<>();
        List<Thread> senders = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            String uri = i % 2 == 0 ? "direct:one" : "direct:two";
            Thread sender = new Thread(() -> send(uri, barrier, perThread, failure));
            senders.add(sender);
            sender.start();
        }
        for (Thread sender : senders) {
            sender.join(TimeUnit.SECONDS.toMillis(40));
            assertFalse(sender.isAlive());
        }
        assertNull(failure.get());

        mock.assertIsSatisfied();
        assertTrue(one.getKeys().isEmpty());
    }

    private static final class Item implements Serializable {

        private static final @Serial long serialVersionUID = 1L;

        private final String name;

        private Item(String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }
    }
}
