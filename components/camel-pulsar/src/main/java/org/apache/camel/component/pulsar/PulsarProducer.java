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
package org.apache.camel.component.pulsar;

import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.camel.AsyncCallback;
import org.apache.camel.CamelExchangeException;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.component.pulsar.utils.message.PulsarMessageHeaders;
import org.apache.camel.component.pulsar.utils.message.PulsarMessageUtils;
import org.apache.camel.support.DefaultAsyncProducer;
import org.apache.camel.util.CastUtils;
import org.apache.camel.util.ObjectHelper;
import org.apache.pulsar.client.api.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PulsarProducer extends DefaultAsyncProducer {

    private static final Logger LOG = LoggerFactory.getLogger(PulsarProducer.class);

    private final PulsarEndpoint pulsarEndpoint;
    private volatile Producer<byte[]> producer;

    public PulsarProducer(PulsarEndpoint pulsarEndpoint) {
        super(pulsarEndpoint);
        this.pulsarEndpoint = pulsarEndpoint;
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        try {
            final Message message = exchange.getIn();
            byte[] body = serialize(exchange, message.getBody());
            TypedMessageBuilder<byte[]> messageBuilder = producer.newMessage();
            messageBuilder.value(body);

            String key = exchange.getIn().getHeader(PulsarMessageHeaders.KEY_OUT, String.class);
            if (ObjectHelper.isNotEmpty(key)) {
                messageBuilder.key(key);
            }

            Map<String, String> properties
                    = CastUtils.cast(exchange.getIn().getHeader(PulsarMessageHeaders.PROPERTIES_OUT, Map.class));
            if (ObjectHelper.isNotEmpty(properties)) {
                messageBuilder.properties(properties);
            }

            Long eventTime = exchange.getIn().getHeader(PulsarMessageHeaders.EVENT_TIME_OUT, Long.class);
            if (eventTime != null) {
                messageBuilder.eventTime(eventTime);
            }

            Long deliverAt = exchange.getIn().getHeader(PulsarMessageHeaders.DELIVER_AT_OUT, Long.class);
            if (deliverAt != null) {
                messageBuilder.deliverAt(deliverAt);
            }

            Long deliverAfter = exchange.getIn().getHeader(PulsarMessageHeaders.DELIVER_AFTER, Long.class);
            if (deliverAfter != null) {
                messageBuilder.deliverAfter(deliverAfter, TimeUnit.MILLISECONDS);
            }

            messageBuilder.sendAsync()
                    .thenAccept(r -> exchange.getIn().setHeader(PulsarMessageHeaders.PRODUCER_MESSAGE_ID, r))
                    .whenComplete(
                            (r, e) -> {
                                try {
                                    if (e != null) {
                                        exchange.setException(new CamelExchangeException(
                                                "An error occurred while sending a message to pulsar", exchange, e));
                                    }
                                } finally {
                                    callback.done(false);
                                }
                            });
        } catch (Exception e) {
            exchange.setException(e);
            callback.done(true);
            return true;
        }
        return false;
    }

    /**
     * The payload of the message: the body converted to a byte array. A body that does not convert, such as a Map or a
     * POJO, and no body, fail unless allowJavaSerializedObject is enabled, which sends them with Java serialization.
     */
    private byte[] serialize(Exchange exchange, Object content) throws Exception {
        if (content != null) {
            byte[] result = exchange.getContext().getTypeConverter().tryConvertTo(byte[].class, exchange, content);
            if (result != null) {
                return result;
            }
        }
        if (pulsarEndpoint.getPulsarConfiguration().isAllowJavaSerializedObject()) {
            return PulsarMessageUtils.serialize(content);
        }
        String hint = content == null
                ? "the pulsar producer does not send a message without a body"
                : "the pulsar producer sends the body as a byte array: marshal it first, for example with marshal().json()";
        throw new InvalidPayloadException(exchange, byte[].class, exchange.getIn(), hint);
    }

    private void createProducer() throws PulsarClientException {
        lock.lock();
        try {
            if (producer == null) {
                final String topicUri = pulsarEndpoint.getUri();
                PulsarConfiguration configuration = pulsarEndpoint.getPulsarConfiguration();
                String producerName = configuration.getProducerName();
                final ProducerBuilder<byte[]> producerBuilder = pulsarEndpoint.getPulsarClient().newProducer().topic(topicUri)
                        .sendTimeout(configuration.getSendTimeoutMs(), TimeUnit.MILLISECONDS)
                        .blockIfQueueFull(configuration.isBlockIfQueueFull())
                        .maxPendingMessages(configuration.getMaxPendingMessages())
                        // the Pulsar client rejects a value below maxPendingMessages, which may be raised alone
                        .maxPendingMessagesAcrossPartitions(Math.max(configuration.getMaxPendingMessagesAcrossPartitions(),
                                configuration.getMaxPendingMessages()))
                        .batchingMaxMessages(configuration.getBatchingMaxMessages())
                        .enableBatching(configuration.isBatchingEnabled()).batcherBuilder(configuration.getBatcherBuilder())
                        .compressionType(configuration.getCompressionType())
                        .hashingScheme(HashingScheme.valueOf(configuration.getHashingScheme()))
                        .enableChunking(configuration.isChunkingEnabled());
                if (configuration.isBatchingEnabled()) {
                    // only used for batching, and the Pulsar client rejects a delay below 1 millisecond
                    producerBuilder.batchingMaxPublishDelay(configuration.getBatchingMaxPublishDelayMicros(),
                            TimeUnit.MICROSECONDS);
                }
                if (ObjectHelper.isNotEmpty(configuration.getMessageRouter())) {
                    producerBuilder.messageRouter(configuration.getMessageRouter());
                } else {
                    producerBuilder.messageRoutingMode(configuration.getMessageRoutingMode());
                }
                if (producerName != null) {
                    producerBuilder.producerName(producerName);
                }
                // with a negative value (the default -1) the initial sequence id is not set, so the Pulsar client
                // continues after the last sequence id the broker has for the producer name. Passing -1 would make
                // every start begin again at sequence id 0, and with deduplication enabled the broker would drop the
                // messages of the new run as duplicates of the previous one
                if (configuration.getInitialSequenceId() >= 0) {
                    producerBuilder.initialSequenceId(configuration.getInitialSequenceId());
                }
                producer = producerBuilder.create();
            }
        } finally {
            lock.unlock();
        }
    }

    @Override
    protected void doStart() throws Exception {
        LOG.debug("Starting the pulsar producer: {}", this);
        if (producer == null) {
            createProducer();
        }
    }

    @Override
    protected void doStop() throws Exception {
        LOG.debug("Stopping the pulsar producer: {}", this);
        if (producer != null) {
            producer.close();
            producer = null;
        }
    }
}
