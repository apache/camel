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
package org.apache.camel.component.hivemq;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import com.hivemq.client.mqtt.datatypes.MqttQos;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * With concurrentConsumers 1 (the default) the consumer routes the messages one at a time in the order they arrive,
 * with a higher value it routes up to that many messages in parallel.
 */
class HiveMQConsumerConcurrencyTest {

    private final FakeClient client = new FakeClient();
    private final Set<String> threads = ConcurrentHashMap.newKeySet();
    private DefaultCamelContext camelContext;
    private HiveMQEndpoint endpoint;

    @BeforeEach
    void setUp() {
        camelContext = new DefaultCamelContext();
        HiveMQComponent component = new HiveMQComponent();
        component.setCamelContext(camelContext);
        endpoint = new HiveMQEndpoint("hivemq:test", component, new HiveMQConfiguration(), "test") {
            @Override
            HiveMQClientAdapter createClient() {
                return client;
            }
        };
        endpoint.setCamelContext(camelContext);
    }

    @AfterEach
    void tearDown() {
        camelContext.stop();
    }

    @Test
    void routesMessagesOneAtATimeInArrivalOrderByDefault() throws Exception {
        CountDownLatch allDelivered = new CountDownLatch(1);
        camelContext.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(endpoint)
                        .process(exchange -> {
                            threads.add(Thread.currentThread().getName());
                            if ("1".equals(exchange.getIn().getBody(String.class))) {
                                // the other messages arrive while the first one is routed
                                assertThat(allDelivered.await(20, TimeUnit.SECONDS)).isTrue();
                            }
                        })
                        .to("mock:result");
            }
        });
        camelContext.start();
        MockEndpoint mock = camelContext.getEndpoint("mock:result", MockEndpoint.class);
        String[] bodies = IntStream.rangeClosed(1, 20).mapToObj(String::valueOf).toArray(String[]::new);
        mock.expectedBodiesReceived((Object[]) bodies);

        for (String body : bodies) {
            client.deliver(body);
        }
        allDelivered.countDown();

        MockEndpoint.assertIsSatisfied(camelContext, 20, TimeUnit.SECONDS);
        assertThat(threads).hasSize(1);
    }

    @Test
    void routesMessagesInParallelWithConcurrentConsumers() throws Exception {
        endpoint.getConfiguration().setConcurrentConsumers(3);
        CountDownLatch allStarted = new CountDownLatch(3);
        camelContext.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(endpoint)
                        .process(exchange -> {
                            threads.add(Thread.currentThread().getName());
                            allStarted.countDown();
                            // only completes when the three messages are routed at the same time
                            assertThat(allStarted.await(20, TimeUnit.SECONDS)).isTrue();
                        })
                        .to("mock:result");
            }
        });
        camelContext.start();
        MockEndpoint mock = camelContext.getEndpoint("mock:result", MockEndpoint.class);
        mock.expectedMessageCount(3);

        client.deliver("1");
        client.deliver("2");
        client.deliver("3");

        MockEndpoint.assertIsSatisfied(camelContext, 20, TimeUnit.SECONDS);
        assertThat(threads).hasSize(3);
    }

    @Test
    void concurrentConsumersIsAnEndpointOption() {
        HiveMQEndpoint fromUri = camelContext.getEndpoint("hivemq:test?concurrentConsumers=3", HiveMQEndpoint.class);

        assertThat(fromUri.getConfiguration().getConcurrentConsumers()).isEqualTo(3);
    }

    @Test
    void rejectsConcurrentConsumersBelowOne() throws Exception {
        endpoint.getConfiguration().setConcurrentConsumers(0);
        camelContext.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(endpoint).to("mock:result");
            }
        });

        assertThatThrownBy(() -> camelContext.start())
                .rootCause()
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("concurrentConsumers");
    }

    private static final class FakeClient implements HiveMQClientAdapter {

        private volatile Consumer<HiveMQMessage> callback;
        private volatile Executor executor;

        void deliver(String payload) {
            HiveMQMessage message = new HiveMQMessage(
                    "test", payload.getBytes(StandardCharsets.UTF_8), MqttQos.AT_LEAST_ONCE, false);
            // like the client: the callback runs on the executor of the consumer, if it gives one
            if (executor != null) {
                executor.execute(() -> callback.accept(message));
            } else {
                callback.accept(message);
            }
        }

        @Override
        public CompletableFuture<?> connect(boolean cleanStart) {
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public void stop() {
            // noop
        }

        @Override
        public boolean isConnected() {
            return true;
        }

        @Override
        public boolean isConnectedOrReconnecting() {
            return true;
        }

        @Override
        public CompletableFuture<?> subscribe(
                String topicFilter, MqttQos qos, Consumer<HiveMQMessage> callback, Executor executor) {
            this.callback = callback;
            this.executor = executor;
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public void receive(String topicFilter, Consumer<HiveMQMessage> callback, Executor executor) {
            // noop
        }

        @Override
        public CompletableFuture<?> subscribe(String topicFilter, MqttQos qos) {
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletableFuture<?> unsubscribe(String topicFilter) {
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletableFuture<?> publish(String topic, byte[] payload, MqttQos qos, boolean retained) {
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public <T> Optional<T> getClient(Class<T> clazz) {
            return Optional.empty();
        }
    }
}
