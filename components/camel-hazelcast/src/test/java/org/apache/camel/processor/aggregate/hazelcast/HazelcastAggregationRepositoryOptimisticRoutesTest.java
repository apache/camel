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
package org.apache.camel.processor.aggregate.hazelcast;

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

import com.hazelcast.config.MapConfig;
import com.hazelcast.config.NearCacheConfig;
import com.hazelcast.core.HazelcastInstance;
import org.apache.camel.AggregationStrategy;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.processor.aggregate.GroupedBodyAggregationStrategy;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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
class HazelcastAggregationRepositoryOptimisticRoutesTest extends HazelcastAggregationRepositoryCamelTestSupport {

    @Override
    public boolean isUseAdviceWith() {
        // each test adds its routes, and starts the context
        return true;
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void groupedBody(boolean useRecovery) throws Exception {
        List<Object> bodies = sendSix(new GroupedBodyAggregationStrategy(),
                repository(nameGenerator.getName(), useRecovery, getFirstInstance()));

        assertEquals(List.of(List.of("m1", "m2", "m3"), List.of("m4", "m5", "m6")), bodies);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void strategyThatChangesTheOldExchange(boolean useRecovery) throws Exception {
        List<Object> bodies
                = sendSix(HazelcastAggregationRepositoryOptimisticRoutesTest::changeOld,
                        repository(nameGenerator.getName(), useRecovery, getFirstInstance()));

        assertEquals(List.of("m1+m2+m3", "m4+m5+m6"), bodies);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void strategyThatChangesTheNewExchange(boolean useRecovery) throws Exception {
        List<Object> bodies
                = sendSix(HazelcastAggregationRepositoryOptimisticRoutesTest::changeNew,
                        repository(nameGenerator.getName(), useRecovery, getFirstInstance()));

        assertEquals(List.of("m1+m2+m3", "m4+m5+m6"), bodies);
    }

    /**
     * The map is created with room for more entries than it gets. It is read from the store with another capacity,
     * which is part of its serialized form.
     */
    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void mapWithMoreRoomThanEntries(boolean useRecovery) throws Exception {
        List<Object> bodies
                = sendSix(HazelcastAggregationRepositoryOptimisticRoutesTest::mapStrategy,
                        repository(nameGenerator.getName(), useRecovery, getFirstInstance()));

        assertEquals(List.of(Map.of("m1", "m1", "m2", "m2", "m3", "m3"), Map.of("m4", "m4", "m5", "m5", "m6", "m6")), bodies);
    }

    /**
     * The items have no {@code hashCode} of their own, so the set is serialized in another order after each read.
     */
    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void setOfItemsWithoutHashCode(boolean useRecovery) throws Exception {
        List<Object> bodies = sendSix(HazelcastAggregationRepositoryOptimisticRoutesTest::setStrategy,
                repository(nameGenerator.getName(), useRecovery, getFirstInstance()));

        assertEquals(List.of(60, 60), bodies.stream().map(b -> ((Set<?>) b).size()).toList());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void noMessageIsLostWithManyThreadsAndTwoRepositories(boolean useRecovery) throws Exception {
        String name = nameGenerator.getName();
        sendFromManyThreads(repository(name, useRecovery, getFirstInstance()),
                repository(name, useRecovery, getSecondInstance()));
    }

    /**
     * A near cache can still have an older version of the group, so the repository must not use it to tell if the
     * stored group is the one that it read.
     */
    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void noMessageIsLostWithNearCache(boolean useRecovery) throws Exception {
        String name = nameGenerator.getName();
        NearCacheConfig nearCache = new NearCacheConfig().setCacheLocalEntries(true);
        getFirstInstance().getConfig().addMapConfig(new MapConfig(name).setNearCacheConfig(nearCache));
        sendFromManyThreads(repository(name, useRecovery, getFirstInstance()),
                repository(name, useRecovery, getSecondInstance()));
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

    private void addRoute(String from, AggregationStrategy strategy, HazelcastAggregationRepository repository, int size)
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

    private List<Object> sendSix(AggregationStrategy strategy, HazelcastAggregationRepository repository) throws Exception {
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

    private void sendFromManyThreads(HazelcastAggregationRepository one, HazelcastAggregationRepository two) throws Exception {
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

    private static HazelcastAggregationRepository repository(String name, boolean useRecovery, HazelcastInstance instance) {
        HazelcastAggregationRepository repository = new HazelcastAggregationRepository(name, true, instance);
        repository.setUseRecovery(useRecovery);
        return repository;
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
