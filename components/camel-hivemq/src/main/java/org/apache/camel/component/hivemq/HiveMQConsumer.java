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

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import com.hivemq.client.mqtt.datatypes.MqttQos;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.spi.ExecutorServiceManager;
import org.apache.camel.support.DefaultConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class HiveMQConsumer extends DefaultConsumer {

    private static final Logger LOG = LoggerFactory.getLogger(HiveMQConsumer.class);
    private final HiveMQEndpoint endpoint;
    private HiveMQClientAdapter client;
    private ExecutorService executor;
    private volatile boolean parallel;

    public HiveMQConsumer(HiveMQEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
        this.endpoint = endpoint;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        int concurrentConsumers = endpoint.getConfiguration().getConcurrentConsumers();
        if (concurrentConsumers < 1) {
            throw new IllegalArgumentException(
                    "concurrentConsumers must be 1 or higher, was: " + concurrentConsumers);
        }
        ExecutorServiceManager manager = endpoint.getCamelContext().getExecutorServiceManager();
        Executor callbackExecutor;
        if (concurrentConsumers == 1) {
            // the client calls back on this thread one message at a time, so the route processes the messages in the
            // order they arrive, without blocking the threads the client shares with other clients
            executor = manager.newSingleThreadExecutor(this, "HiveMQConsumer");
            callbackExecutor = executor;
            parallel = false;
        } else {
            // the client calls back on its own threads, which hand each message over to the pool
            executor = manager.newFixedThreadPool(this, "HiveMQConsumer", concurrentConsumers);
            callbackExecutor = null;
            parallel = true;
        }
        client = endpoint.createClient();
        String topic = endpoint.getTopic();
        MqttQos qos = endpoint.getConfiguration().getQos();
        CompletableFuture<?> subscribed;
        if (endpoint.isSessionKept()) {
            // the broker sends the messages that arrived while this consumer was stopped as soon as it is connected
            client.receive(topic, this::onMessage, callbackExecutor);
            endpoint.connect(client);
            subscribed = client.subscribe(topic, qos);
        } else {
            endpoint.connect(client);
            subscribed = client.subscribe(topic, qos, this::onMessage, callbackExecutor);
        }
        subscribed.orTimeout(HiveMQConstants.DEFAULT_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS).join();
    }

    @Override
    protected void doStop() throws Exception {
        // without the subscription, the broker stores no messages for the session that it keeps
        if (client != null && client.isConnected() && !endpoint.isSessionKept()) {
            try {
                client.unsubscribe(endpoint.getTopic())
                        .orTimeout(5, TimeUnit.SECONDS).join();
            } catch (Exception e) {
                // Best-effort unsubscribe before cancelling reconnect / disconnect
                LOG.debug("Failed to unsubscribe from topic {} during shutdown", endpoint.getTopic(), e);
            }
        }
        if (client != null) {
            client.stop();
        }
        client = null;
        if (executor != null) {
            // the client acknowledged the messages that are queued or being processed, so let them complete
            endpoint.getCamelContext().getExecutorServiceManager().shutdownGraceful(executor);
            executor = null;
        }
        super.doStop();
    }

    /**
     * Gives direct access to the underlying HiveMQ MQTT Client library client (e.g. {@code Mqtt5AsyncClient} or
     * {@code Mqtt3AsyncClient}, depending on the {@code mqttVersion} this consumer is connected with) for use cases
     * this component does not cover. Empty before the consumer has started, or if {@code clazz} does not match the
     * protocol version in use.
     */
    public <T> Optional<T> getClient(Class<T> clazz) {
        return client == null ? Optional.empty() : client.getClient(clazz);
    }

    private void onMessage(HiveMQMessage message) {
        Exchange exchange = createExchange(false);
        exchange.getIn().setBody(message.payload());
        exchange.getIn().setHeader(HiveMQConstants.MQTT_TOPIC, message.topic());
        exchange.getIn().setHeader(HiveMQConstants.MQTT_QOS, message.qos());
        exchange.getIn().setHeader(HiveMQConstants.MQTT_RETAINED, message.retained());

        ExecutorService worker = executor;
        if (!parallel || worker == null) {
            // concurrentConsumers 1: this is the single thread of the consumer, which routes in arrival order
            processExchange(exchange);
            return;
        }
        worker.submit(() -> processExchange(exchange));
    }

    private void processExchange(Exchange exchange) {
        AtomicBoolean released = new AtomicBoolean();
        try {
            getAsyncProcessor().process(exchange, doneSync -> finishExchange(exchange, released, exchange.getException()));
        } catch (Exception e) {
            finishExchange(exchange, released, e);
        }
    }

    private void finishExchange(Exchange exchange, AtomicBoolean released, Exception error) {
        if (!released.compareAndSet(false, true)) {
            return;
        }
        if (error != null) {
            getExceptionHandler().handleException("Error processing HiveMQ message", exchange, error);
        }
        releaseExchange(exchange, false);
    }
}
