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
package org.apache.camel.component.mongodb.processor.keyvalue.integration;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.mongodb.integration.AbstractMongoDbITSupport;
import org.apache.camel.component.mongodb.processor.keyvalue.MongoDbKeyValueRepository;
import org.apache.camel.processor.aggregate.UseLatestAggregationStrategy;
import org.apache.camel.support.KeyValueAggregationRepository;
import org.apache.camel.support.KeyValueIdempotentRepository;
import org.bson.Document;
import org.bson.types.Binary;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.awaitility.Awaitility.await;

public class MongoDbKeyValueRepositoryIT extends AbstractMongoDbITSupport {

    private MongoDbKeyValueRepository repository;

    @BeforeEach
    public void startRepository() {
        repository = new MongoDbKeyValueRepository(mongo, dbName, testCollectionName);
        repository.start();
        repository.clear();
    }

    @AfterEach
    public void stopRepository() {
        repository.stop();
    }

    @Test
    public void putGetAndDelete() {
        assertThat(repository.get("key")).isNull();
        assertThat(repository.put("key", "first")).isNull();
        assertThat(repository.put("key", "second")).isEqualTo("first");
        assertThat(repository.get("key")).isEqualTo("second");
        assertThat(repository.contains("key")).isTrue();
        assertThat(repository.delete("key")).isEqualTo("second");
        assertThat(repository.delete("key")).isNull();
        assertThat(repository.contains("key")).isFalse();
    }

    @Test
    public void keysSizeAndClear() {
        repository.put("a", "1");
        repository.put("b", "2", Duration.ofHours(1));
        repository.put("c", "3", Duration.ofMillis(1));

        await().atMost(10, TimeUnit.SECONDS)
                .untilAsserted(() -> assertThat(repository.keys()).containsExactlyInAnyOrder("a", "b"));
        assertThat(repository.size()).isEqualTo(2);

        repository.clear();
        assertThat(repository.keys()).isEmpty();
        assertThat(repository.size()).isZero();
    }

    @Test
    public void valuesKeepTheirType() {
        byte[] bytes = { 0, (byte) 0xAC, (byte) 0xED };
        repository.put("text", "Zoë");
        repository.put("binary", bytes);
        repository.put("null", null);

        assertThat(repository.get("text")).isEqualTo("Zoë");
        assertThat(repository.get("binary")).isInstanceOf(byte[].class).isEqualTo(bytes);
        assertThat(repository.get("null")).isNull();
        assertThat(repository.contains("null")).isTrue();

        // what another application reads
        assertThat(stored("text").get("value")).isEqualTo("Zoë");
        assertThat(stored("binary").get("value")).isEqualTo(new Binary(bytes));
        assertThat(stored("null")).containsEntry("value", null);
    }

    @Test
    public void otherValueTypesAreRejected() {
        assertThatIllegalArgumentException().isThrownBy(() -> repository.put("key", 42));
        assertThat(repository.contains("key")).isFalse();
    }

    @Test
    public void putIfAbsent() {
        assertThat(repository.putIfAbsent("key", "first")).isNull();
        assertThat(repository.putIfAbsent("key", "second")).isEqualTo("first");
        assertThat(repository.get("key")).isEqualTo("first");
    }

    @Test
    public void putIfAbsentKeepsAStoredNull() {
        repository.put("key", null);

        assertThat(repository.putIfAbsent("key", "value")).isNull();
        assertThat(repository.get("key")).isNull();
    }

    @Test
    public void putIfAbsentKeepsAnEntryWithATtl() {
        repository.put("key", "first", Duration.ofHours(1));

        assertThat(repository.putIfAbsent("key", "second", null)).isEqualTo("first");
        assertThat(repository.get("key")).isEqualTo("first");
        assertThat(stored("key")).containsKey("expiresAt");
    }

    @Test
    public void anExpiredEntryIsAbsent() {
        // MongoDB removes the expired entries once a minute, so this one is still in the collection
        insertExpired("get");
        assertThat(repository.get("get")).isNull();
        assertThat(repository.contains("get")).isFalse();
        assertThat(repository.keys()).isEmpty();
        assertThat(repository.size()).isZero();

        insertExpired("delete");
        assertThat(repository.delete("delete")).isNull();

        insertExpired("cas");
        assertThat(repository.replace("cas", "old", "new", null)).isFalse();
        assertThat(repository.delete("cas", "old")).isFalse();

        insertExpired("put");
        assertThat(repository.put("put", "new")).isNull();
        assertThat(repository.get("put")).isEqualTo("new");

        insertExpired("absent");
        assertThat(repository.putIfAbsent("absent", "new")).isNull();
        assertThat(repository.get("absent")).isEqualTo("new");
        assertThat(stored("absent")).doesNotContainKey("expiresAt");
    }

    @Test
    public void entryExpires() {
        repository.put("key", "value", Duration.ofSeconds(2));
        assertThat(repository.get("key")).isEqualTo("value");

        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> assertThat(repository.get("key")).isNull());
    }

    @Test
    public void putWithoutATtlRemovesTheTtl() {
        repository.put("key", "value", Duration.ofHours(1));
        repository.put("key", "value");

        assertThat(stored("key")).doesNotContainKey("expiresAt");
    }

    @Test
    public void replace() {
        assertThat(repository.replace("missing", null, "new", null)).isFalse();
        assertThat(repository.contains("missing")).isFalse();

        repository.put("key", "old");
        assertThat(repository.replace("key", "wrong", "new", null)).isFalse();
        assertThat(repository.replace("key", "old".getBytes(), "new", null)).isFalse();
        assertThat(repository.replace("key", "old", new byte[] { 1, 2 }, Duration.ofHours(1))).isTrue();
        assertThat(stored("key")).containsKey("expiresAt");
        assertThat(repository.replace("key", new byte[] { 1, 2 }, null, null)).isTrue();
        assertThat(stored("key")).doesNotContainKey("expiresAt");
        assertThat(repository.replace("key", null, "new", null)).isTrue();
        assertThat(repository.get("key")).isEqualTo("new");
    }

    @Test
    public void deleteExpectedValue() {
        assertThat(repository.delete("missing", null)).isFalse();

        repository.put("key", new byte[] { 1, 2 });
        assertThat(repository.delete("key", new byte[] { 1 })).isFalse();
        assertThat(repository.delete("key", new byte[] { 1, 2 })).isTrue();

        repository.put("null", null);
        assertThat(repository.delete("null", "null")).isFalse();
        assertThat(repository.delete("null", null)).isTrue();
        assertThat(repository.keys()).isEmpty();
    }

    @Test
    public void oneClientWinsPutIfAbsent() throws Exception {
        for (int round = 0; round < 20; round++) {
            String key = "key-" + round;
            // half of the rounds race for a new key, and the others for an expired one
            if (round % 2 == 0) {
                insertExpired(key);
            }
            List<Object> results = concurrently(i -> repository.putIfAbsent(key, "client-" + i));

            assertThat(results).filteredOn(r -> r == null).hasSize(1);
            assertThat(results).filteredOn(r -> r != null).containsOnly(repository.get(key));
        }
    }

    @Test
    public void concurrentPutsReplaceEachOther() throws Exception {
        for (int round = 0; round < 20; round++) {
            String key = "key-" + round;
            List<Object> results = concurrently(i -> repository.put(key, "client-" + i));

            // each client replaced the value of another one, except the first
            assertThat(results).filteredOn(r -> r == null).hasSize(1);
            assertThat(results).doesNotHaveDuplicates().doesNotContain(repository.get(key));
        }
    }

    @Test
    public void oneClientWinsReplace() throws Exception {
        repository.put("key", "old");

        List<Object> results = concurrently(i -> repository.replace("key", "old", "client-" + i, null));

        assertThat(results).filteredOn(Boolean.TRUE::equals).hasSize(1);
    }

    @Test
    public void theTtlIndexIsCreated() {
        assertThat(testCollection.listIndexes())
                .anySatisfy(index -> {
                    assertThat(index.get("key")).isEqualTo(new Document("expiresAt", 1));
                    assertThat(((Number) index.get("expireAfterSeconds")).longValue()).isZero();
                });
    }

    @Test
    public void startsAgain() {
        repository.put("key", "value");
        repository.stop();
        repository.start();

        assertThat(repository.get("key")).isEqualTo("value");
    }

    @Test
    public void idempotentConsumer() throws Exception {
        KeyValueIdempotentRepository idempotent = new KeyValueIdempotentRepository(repository);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:idempotent").routeId("idempotent")
                        .idempotentConsumer(header("id"), idempotent)
                        .to("mock:idempotent");
            }
        });
        MockEndpoint mock = context.getEndpoint("mock:idempotent", MockEndpoint.class);
        mock.expectedBodiesReceived("first", "other");

        template.sendBodyAndHeader("direct:idempotent", "first", "id", "1");
        template.sendBodyAndHeader("direct:idempotent", "again", "id", "1");
        template.sendBodyAndHeader("direct:idempotent", "other", "id", "2");

        mock.assertIsSatisfied();
    }

    @Test
    public void aggregator() throws Exception {
        KeyValueAggregationRepository aggregation = new KeyValueAggregationRepository(repository);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:aggregate").routeId("aggregate")
                        .aggregate(header("id"), new UseLatestAggregationStrategy())
                        .aggregationRepository(aggregation)
                        .completionSize(2)
                        .to("mock:aggregated");
            }
        });
        MockEndpoint mock = context.getEndpoint("mock:aggregated", MockEndpoint.class);
        mock.expectedBodiesReceived("second");

        template.sendBodyAndHeader("direct:aggregate", "first", "id", "1");
        // the group is in MongoDB until it completes
        assertThat(repository.size()).isEqualTo(1);
        template.sendBodyAndHeader("direct:aggregate", "second", "id", "1");

        mock.assertIsSatisfied();
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> assertThat(repository.size()).isZero());
    }

    private static Document stored(String key) {
        return testCollection.find(new Document("_id", key)).first();
    }

    private static void insertExpired(String key) {
        testCollection.insertOne(new Document("_id", key).append("value", "old").append("expiresAt", new Date(1)));
    }

    private interface Action {
        Object run(int client);
    }

    private static List<Object> concurrently(Action action) throws Exception {
        int clients = 10;
        ExecutorService pool = Executors.newFixedThreadPool(clients);
        try {
            List<Callable<Object>> tasks = new ArrayList<>();
            for (int i = 0; i < clients; i++) {
                int client = i;
                tasks.add(() -> action.run(client));
            }
            List<Object> results = new ArrayList<>();
            for (Future<Object> future : pool.invokeAll(tasks)) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
