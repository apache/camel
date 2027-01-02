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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import com.hivemq.client.mqtt.MqttClient;
import com.hivemq.client.mqtt.MqttGlobalPublishFilter;
import com.hivemq.client.mqtt.datatypes.MqttQos;
import com.hivemq.client.mqtt.datatypes.MqttTopicFilter;
import com.hivemq.client.mqtt.mqtt5.Mqtt5AsyncClient;
import com.hivemq.client.mqtt.mqtt5.Mqtt5ClientBuilder;
import com.hivemq.client.mqtt.mqtt5.message.auth.Mqtt5SimpleAuth;
import com.hivemq.client.mqtt.mqtt5.message.auth.Mqtt5SimpleAuthBuilder;
import com.hivemq.client.mqtt.mqtt5.message.connect.Mqtt5Connect;
import com.hivemq.client.mqtt.mqtt5.message.publish.Mqtt5Publish;
import io.reactivex.Flowable;
import io.reactivex.disposables.Disposable;
import io.reactivex.schedulers.Schedulers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class Mqtt5ClientAdapter implements HiveMQClientAdapter {

    private static final Logger LOG = LoggerFactory.getLogger(Mqtt5ClientAdapter.class);

    private final Mqtt5AsyncClient client;
    private final AtomicBoolean cancelReconnect = new AtomicBoolean();
    private final AtomicBoolean otherTopicLogged = new AtomicBoolean();
    private volatile Disposable receiver;
    private final long sessionExpiryInterval;

    Mqtt5ClientAdapter(HiveMQConfiguration configuration) {
        sessionExpiryInterval = configuration.getSessionExpiryInterval();
        AtomicReference<Mqtt5AsyncClient> clientRef = new AtomicReference<>();
        Mqtt5ClientBuilder builder = MqttReconnectCancellation.apply(
                MqttClient.builder()
                        .serverHost(configuration.getHost())
                        .serverPort(configuration.getPort())
                        .automaticReconnectWithDefaultConfig(),
                cancelReconnect, clientRef::get, () -> clientRef.get().disconnect())
                .useMqttVersion5();

        if (configuration.getClientId() != null) {
            builder.identifier(configuration.getClientId());
        }

        if (configuration.isSsl()) {
            builder.sslWithDefaultConfig();
        }

        if (configuration.getUsername() != null) {
            Mqtt5SimpleAuthBuilder.Complete authBuilder
                    = Mqtt5SimpleAuth.builder().username(configuration.getUsername());
            if (configuration.getPassword() != null) {
                authBuilder.password(configuration.getPassword().getBytes(StandardCharsets.UTF_8));
            }
            builder.simpleAuth(authBuilder.build());
        }

        client = builder.buildAsync();
        clientRef.set(client);
    }

    @Override
    public CompletableFuture<?> connect(boolean cleanStart) {
        return client.connect(connectMessage(cleanStart));
    }

    Mqtt5Connect connectMessage(boolean cleanStart) {
        return Mqtt5Connect.builder()
                .cleanStart(cleanStart)
                .sessionExpiryInterval(sessionExpiryInterval)
                .build();
    }

    @Override
    public void receive(String topicFilter, Consumer<HiveMQMessage> callback, Executor executor) {
        MqttTopicFilter filter = MqttTopicFilter.of(topicFilter);
        Flowable<Mqtt5Publish> publishes = client.toRx().publishes(MqttGlobalPublishFilter.ALL, true);
        if (executor != null) {
            publishes = publishes.observeOn(Schedulers.from(executor), true);
        }
        receiver = publishes.subscribe(
                publish -> onPublish(filter, publish, callback),
                e -> LOG.debug("The HiveMQ MQTT client no longer receives messages", e));
    }

    private void onPublish(MqttTopicFilter filter, Mqtt5Publish publish, Consumer<HiveMQMessage> callback) {
        if (cancelReconnect.get()) {
            // stopping: not acknowledged, so the broker sends the message again when the client connects again
            return;
        }
        publish.acknowledge();
        if (filter.matches(publish.getTopic())) {
            callback.accept(toMessage(publish));
        } else if (otherTopicLogged.compareAndSet(false, true)) {
            LOG.warn("Ignoring messages from topic {}, which does not match {}: the broker has kept a session of this"
                     + " client identifier with a subscription to another topic. Connect once with cleanStart=true to"
                     + " remove it.",
                    publish.getTopic(), filter);
        }
    }

    @Override
    public void stop() {
        cancelReconnect.set(true);
        try {
            if (client.getState().isConnected()) {
                client.disconnect().orTimeout(5, TimeUnit.SECONDS).join();
            }
        } catch (Exception e) {
            // Not connected, already disconnecting, or reconnecting: the disconnected listener cancels reconnect.
            LOG.debug("Failed to disconnect HiveMQ MQTT 5 client during shutdown", e);
        }
        // after the disconnect: the client acknowledges the messages that wait for a receiver when the receiver is gone
        Disposable current = receiver;
        if (current != null) {
            current.dispose();
        }
    }

    @Override
    public boolean isConnected() {
        return client.getState().isConnected();
    }

    @Override
    public boolean isConnectedOrReconnecting() {
        return client.getState().isConnectedOrReconnect();
    }

    @Override
    public CompletableFuture<?> subscribe(
            String topicFilter, MqttQos qos, Consumer<HiveMQMessage> callback, Executor executor) {
        if (executor == null) {
            return client.subscribeWith()
                    .topicFilter(topicFilter)
                    .qos(qos)
                    .callback(publish -> callback.accept(toMessage(publish)))
                    .send();
        }
        return client.subscribeWith()
                .topicFilter(topicFilter)
                .qos(qos)
                .callback(publish -> callback.accept(toMessage(publish)))
                .executor(executor)
                .send();
    }

    @Override
    public CompletableFuture<?> subscribe(String topicFilter, MqttQos qos) {
        return client.subscribeWith().topicFilter(topicFilter).qos(qos).send();
    }

    @Override
    public CompletableFuture<?> unsubscribe(String topicFilter) {
        return client.unsubscribeWith().topicFilter(topicFilter).send();
    }

    @Override
    public CompletableFuture<?> publish(String topic, byte[] payload, MqttQos qos, boolean retained) {
        return client.publish(Mqtt5Publish.builder()
                .topic(topic)
                .qos(qos)
                .retain(retained)
                .payload(payload)
                .build());
    }

    private static HiveMQMessage toMessage(Mqtt5Publish publish) {
        return new HiveMQMessage(
                publish.getTopic().toString(), publish.getPayloadAsBytes(), publish.getQos(), publish.isRetain());
    }

    @Override
    public <T> Optional<T> getClient(Class<T> clazz) {
        return clazz.isInstance(client) ? Optional.of(clazz.cast(client)) : Optional.empty();
    }
}
