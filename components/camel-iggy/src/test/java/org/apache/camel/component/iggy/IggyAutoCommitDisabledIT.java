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
 * With autoCommit=false the consumer keeps the offset of each partition itself, from startingOffset on.
 */
@DisabledIfSystemProperty(named = "ci.env.name", matches = ".*",
                          disabledReason = "Iggy 0.6.0+ requires io_uring which is not available on CI environments")
class IggyAutoCommitDisabledIT {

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
    void routesAllMessagesOfAllPartitions() throws Exception {
        createTopic(3);
        send(0, "a", 5);
        send(1, "b", 5);

        try (CamelContext context = consume(0)) {
            awaitReceived(names("a", 0, "b", 0));
            send(2, "c", 5);
            send(0, "d", 5);
            awaitReceived(names("a", 0, "b", 0, "c", 0, "d", 0));
        }
    }

    @Test
    void startingOffsetAppliesToEachPartition() throws Exception {
        createTopic(2);
        send(0, "a", 5);
        send(1, "b", 5);

        try (CamelContext context = consume(3)) {
            awaitReceived(names("a", 3, "b", 3));
        }
        received.clear();
        // the offsets are in memory only
        try (CamelContext context = consume(3)) {
            awaitReceived(names("a", 3, "b", 3));
        }
    }

    @Test
    void routesOnlyThePartitionOfTheEndpoint() throws Exception {
        createTopic(2);
        send(0, "a", 5);
        send(1, "b", 5);

        try (CamelContext context = consume(0, "partitionId=1")) {
            awaitReceived(names("b", 0));
            send(0, "c", 5);
            send(1, "d", 5);
            awaitReceived(names("b", 0, "d", 0));
        }
    }

    @Test
    void twoConsumersOfTheGroupRouteAllMessages() throws Exception {
        createTopic(2);

        try (CamelContext one = consume(0);
             CamelContext two = consume(0)) {
            send(0, "a", 5);
            send(1, "b", 5);
            // a partition that moves to the other consumer is routed from startingOffset again
            await().atMost(30, TimeUnit.SECONDS).until(() -> received.containsAll(names("a", 0, "b", 0)));
        }
    }

    private void createTopic(long partitions) {
        client.topics().createTopic(StreamId.of(stream), partitions, CompressionAlgorithm.None, BigInteger.ZERO,
                BigInteger.ZERO, "topic", Map.of());
    }

    private void send(long partition, String prefix, int count) {
        client.messages().sendMessages(StreamId.of(stream), TopicId.of("topic"), Partitioning.partitionId(partition),
                IntStream.range(0, count).mapToObj(i -> Message.of(prefix + "-" + i)).toList());
    }

    private void awaitReceived(List<String> bodies) {
        await().atMost(20, TimeUnit.SECONDS)
                .untilAsserted(() -> assertThat(received).containsExactlyInAnyOrderElementsOf(bodies));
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

    private CamelContext consume(int startingOffset, String... options) throws Exception {
        CamelContext context = new DefaultCamelContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                fromF("iggy:topic?username=%s&password=%s&streamName=%s&host=%s&port=%d&consumerGroupName=group"
                      + "&autoCreateStream=false&autoCreateTopic=false&autoCommit=false&pollBatchSize=2&startingOffset=%d%s",
                        service.username(), service.password(), stream, service.host(), service.port(), startingOffset,
                        Optional.of(String.join("&", options)).filter(o -> !o.isEmpty()).map(o -> "&" + o).orElse(""))
                        .process(e -> received.add(e.getMessage().getBody(String.class)));
            }
        });
        context.start();
        return context;
    }
}
