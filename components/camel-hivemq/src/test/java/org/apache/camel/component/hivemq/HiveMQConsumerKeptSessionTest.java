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

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import com.hivemq.client.mqtt.datatypes.MqttQos;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-29173: a consumer whose session is kept by the broker can receive before it connects, and keeps its
 * subscription when it stops.
 */
class HiveMQConsumerKeptSessionTest {

    private final List<String> calls = new CopyOnWriteArrayList<>();

    @ParameterizedTest
    @ValueSource(strings = {
            "clientId=a&cleanStart=false&sessionExpiryInterval=60",
            "clientId=a&cleanStart=false&mqttVersion=MQTT_3_1_1" })
    void keptSession(String options) throws Exception {
        startAndStop(options);

        assertThat(calls).containsExactly("receive", "connect", "subscribe", "stop");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "clientId=a",
            "clientId=a&sessionExpiryInterval=60",
            // the session ends with the connection
            "clientId=a&cleanStart=false",
            // the broker assigns another client identifier the next time, so the session would only be left behind
            "cleanStart=false&sessionExpiryInterval=60" })
    void otherSession(String options) throws Exception {
        startAndStop(options);

        assertThat(calls).containsExactly("connect", "subscribe with callback", "unsubscribe", "stop");
    }

    private void startAndStop(String options) throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            HiveMQConfiguration configuration
                    = context.getEndpoint("hivemq:test?" + options, HiveMQEndpoint.class).getConfiguration();
            HiveMQEndpoint endpoint = new HiveMQEndpoint(
                    "hivemq:fake", context.getComponent("hivemq", HiveMQComponent.class), configuration, "test") {
                @Override
                HiveMQClientAdapter createClient() {
                    return new RecordingClient();
                }
            };
            endpoint.setCamelContext(context);
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(endpoint).to("mock:result");
                }
            });
            context.start();
        }
    }

    private final class RecordingClient implements HiveMQClientAdapter {

        private CompletableFuture<?> call(String name) {
            calls.add(name);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletableFuture<?> connect(boolean cleanStart) {
            return call("connect");
        }

        @Override
        public void receive(String topicFilter, Consumer<HiveMQMessage> callback, Executor executor) {
            call("receive");
        }

        @Override
        public void stop() {
            call("stop");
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
            return call("subscribe with callback");
        }

        @Override
        public CompletableFuture<?> subscribe(String topicFilter, MqttQos qos) {
            return call("subscribe");
        }

        @Override
        public CompletableFuture<?> unsubscribe(String topicFilter) {
            return call("unsubscribe");
        }

        @Override
        public CompletableFuture<?> publish(String topic, byte[] payload, MqttQos qos, boolean retained) {
            return call("publish");
        }

        @Override
        public <T> Optional<T> getClient(Class<T> clazz) {
            return Optional.empty();
        }
    }
}
