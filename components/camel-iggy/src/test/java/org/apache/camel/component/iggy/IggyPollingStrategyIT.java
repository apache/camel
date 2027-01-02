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
package org.apache.camel.component.iggy;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.test.infra.iggy.services.IggyService;
import org.apache.camel.test.infra.iggy.services.IggyServiceFactory;
import org.apache.iggy.client.blocking.IggyBaseClient;
import org.apache.iggy.client.blocking.tcp.IggyTcpClient;
import org.apache.iggy.identifier.StreamId;
import org.apache.iggy.identifier.TopicId;
import org.apache.iggy.message.Message;
import org.apache.iggy.message.Partitioning;
import org.apache.iggy.topic.CompressionAlgorithm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The pollingStrategy option says where a consumer group without a stored offset starts. After that, each message is
 * routed once.
 */
@DisabledIfSystemProperty(named = "ci.env.name", matches = ".*",
                          disabledReason = "Iggy 0.6.0+ requires io_uring which is not available on CI environments")
class IggyPollingStrategyIT {

    @RegisterExtension
    static IggyService service = IggyServiceFactory.createSingletonService();

    private final String stream = "strategy-" + UUID.randomUUID();
    private final List<String> received = new CopyOnWriteArrayList<>();
    private IggyBaseClient client;

    @BeforeEach
    void createStream() {
        client = IggyTcpClient.builder().host(service.host()).port(service.port())
                .credentials(service.username(), service.password())
                .buildAndLogin();
        client.streams().createStream(stream);
    }

    @Test
    void firstRoutesEachMessageOnce() throws Exception {
        createTopic(1);
        send(0, "old", 5);

        try (CamelContext context = consume("first", 2)) {
            awaitLast("old-4");
            send(0, "new", 5);
            awaitLast("new-4");
        }
        send(0, "stopped", 5);
        try (CamelContext context = consume("first", 2)) {
            awaitLast("stopped-4");
        }

        assertThat(received).containsExactlyElementsOf(names("old", 0, "new", 0, "stopped", 0));
    }

    @Test
    void lastStartsWithTheLastMessagesAndRoutesEachMessageOnce() throws Exception {
        createTopic(1);
        send(0, "old", 5);

        try (CamelContext context = consume("last", 2)) {
            awaitLast("old-4");
            // more than one poll returns: none of them is skipped
            send(0, "new", 5);
            awaitLast("new-4");
        }
        send(0, "stopped", 5);
        try (CamelContext context = consume("last", 2)) {
            awaitLast("stopped-4");
        }

        assertThat(received).containsExactlyElementsOf(names("old", 3, "new", 0, "stopped", 0));
    }

    @Test
    void lastOnAnEmptyTopicSkipsNothing() throws Exception {
        createTopic(1);

        try (CamelContext context = consume("last", 2)) {
            send(0, "warmup", 1);
            awaitLast("warmup-0");
            send(0, "new", 5);
            awaitLast("new-4");
        }

        assertThat(received).startsWith("warmup-0").endsWith("new-0", "new-1", "new-2", "new-3", "new-4").hasSize(6);
    }

    @Test
    void lastStartsWithTheLastMessagesOfEachPartition() throws Exception {
        createTopic(3);
        send(0, "a", 5);
        send(2, "c", 5);

        try (CamelContext context = consume("last", 2)) {
            await().atMost(20, TimeUnit.SECONDS).until(() -> received.containsAll(List.of("a-4", "c-4")));
            // partition 1 was empty at the start
            send(1, "b", 5);
            send(2, "d", 5);
            await().atMost(20, TimeUnit.SECONDS).until(() -> received.containsAll(List.of("b-4", "d-4")));
        }

        assertThat(received).containsExactlyInAnyOrderElementsOf(names("a", 3, "b", 0, "c", 3, "d", 0));
    }

    @Test
    void lastOfOnePartition() throws Exception {
        createTopic(2);
        send(0, "other", 5);
        send(1, "old", 5);

        try (CamelContext context = consume("last", 2, "partitionId=1")) {
            awaitLast("old-4");
            send(0, "other", 5);
            send(1, "new", 5);
            awaitLast("new-4");
        }

        assertThat(received).containsExactlyElementsOf(names("old", 3, "new", 0));
    }

    @Test
    void lastWithTwoConsumersOfTheGroup() throws Exception {
        createTopic(2);
        send(0, "a", 5);
        send(1, "b", 5);

        try (CamelContext one = consume("last", 2);
             CamelContext two = consume("last", 2)) {
            await().atMost(20, TimeUnit.SECONDS).until(() -> received.containsAll(List.of("a-4", "b-4")));
            send(0, "c", 5);
            send(1, "d", 5);
            await().atMost(20, TimeUnit.SECONDS)
                    .until(() -> received.containsAll(names("c", 0, "d", 0)));
        }

        // a partition that moves to the other consumer may be routed again, but not from its start
        assertThat(received).doesNotContain("a-0", "a-1", "a-2", "b-0", "b-1", "b-2");
    }

    private void createTopic(long partitions) {
        client.topics().createTopic(StreamId.of(stream), partitions, CompressionAlgorithm.None, BigInteger.ZERO,
                BigInteger.ZERO, "topic", Map.of());
    }

    private void send(long partition, String prefix, int count) {
        client.messages().sendMessages(StreamId.of(stream), TopicId.of("topic"), Partitioning.partitionId(partition),
                IntStream.range(0, count).mapToObj(i -> Message.of(prefix + "-" + i)).toList());
    }

    private void awaitLast(String body) {
        await().atMost(20, TimeUnit.SECONDS).until(() -> received.contains(body));
    }

    /** The names of five messages for each prefix, from the given index on. */
    private static List<String> names(Object... prefixAndFrom) {
        List<String> answer = new ArrayList<>();
        for (int i = 0; i < prefixAndFrom.length; i += 2) {
            for (int n = (int) prefixAndFrom[i + 1]; n < 5; n++) {
                answer.add(prefixAndFrom[i] + "-" + n);
            }
        }
        return answer;
    }

    private CamelContext consume(String strategy, int batch, String... options) throws Exception {
        CamelContext context = new DefaultCamelContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                fromF("iggy:topic?username=%s&password=%s&streamName=%s&host=%s&port=%d&consumerGroupName=group"
                      + "&autoCreateStream=false&autoCreateTopic=false&pollingStrategy=%s&pollBatchSize=%d%s",
                        service.username(), service.password(), stream, service.host(), service.port(), strategy, batch,
                        Optional.of(String.join("&", options)).filter(o -> !o.isEmpty()).map(o -> "&" + o).orElse(""))
                        .process(e -> received.add(e.getMessage().getBody(String.class)));
            }
        });
        context.start();
        return context;
    }
}
