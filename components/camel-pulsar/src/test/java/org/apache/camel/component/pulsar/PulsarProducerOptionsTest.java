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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.apache.camel.CamelContext;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.pulsar.client.api.MessageId;
import org.apache.pulsar.client.api.Producer;
import org.apache.pulsar.client.api.PulsarClient;
import org.apache.pulsar.client.api.Schema;
import org.apache.pulsar.client.api.TypedMessageBuilder;
import org.apache.pulsar.shade.org.apache.pulsar.client.impl.ProducerBuilderImpl;
import org.apache.pulsar.shade.org.apache.pulsar.client.impl.conf.ProducerConfigurationData;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Answers.RETURNS_SELF;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

/**
 * The options the producer passes to the Pulsar client. The builder is the real one of the Pulsar client, which
 * validates the values as they are set, so a value it rejects makes the producer fail to start.
 */
public class PulsarProducerOptionsTest extends CamelTestSupport {

    private static final String BATCHING_TOPIC = "persistent://public/default/camel-options-batching";
    private static final String PENDING_TOPIC = "persistent://public/default/camel-options-pending";
    private static final String NO_BATCHING_TOPIC = "persistent://public/default/camel-options-no-batching";

    private final List<ProducerBuilderImpl<byte[]>> builders = new ArrayList<>();

    private ProducerConfigurationData conf(String topic) {
        List<ProducerBuilderImpl<byte[]>> matching
                = builders.stream().filter(builder -> topic.equals(builder.getConf().getTopicName())).toList();
        assertEquals(1, matching.size(), "the producer must have been created once");
        return matching.get(0).getConf();
    }

    @Test
    public void testBatchingMaxMessagesIsPassed() {
        template.sendBody("direct:batching", "Hello");

        ProducerConfigurationData conf = conf(BATCHING_TOPIC);
        assertEquals(7, conf.getBatchingMaxMessages(), "batchingMaxMessages, and not maxPendingMessages");
        assertEquals(500, conf.getMaxPendingMessages());
    }

    /**
     * maxPendingMessages above the default 50000 of maxPendingMessagesAcrossPartitions, which the Pulsar client rejects
     * when it is lower than maxPendingMessages.
     */
    @Test
    public void testMaxPendingMessagesAboveTheAcrossPartitionsDefault() {
        template.sendBody("direct:pending", "Hello");

        ProducerConfigurationData conf = conf(PENDING_TOPIC);
        assertEquals(60000, conf.getMaxPendingMessages());
        assertEquals(60000, conf.getMaxPendingMessagesAcrossPartitions());
    }

    /**
     * The batching delay is only used for batching: a delay below 1 millisecond, which the Pulsar client rejects, does
     * not matter when batching is disabled.
     */
    @Test
    public void testBatchingDelayIsNotPassedWithoutBatching() {
        template.sendBody("direct:noBatching", "Hello");

        ProducerConfigurationData conf = conf(NO_BATCHING_TOPIC);
        assertFalse(conf.isBatchingEnabled());
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        final CamelContext context = super.createCamelContext();

        final TypedMessageBuilder<byte[]> messageBuilder = mock(TypedMessageBuilder.class, RETURNS_SELF);
        when(messageBuilder.sendAsync()).thenReturn(CompletableFuture.completedFuture(mock(MessageId.class)));
        final Producer<byte[]> pulsarProducer = mock(Producer.class);
        when(pulsarProducer.newMessage()).thenReturn(messageBuilder);

        final PulsarClient pulsarClient = mock(PulsarClient.class);
        when(pulsarClient.newProducer()).thenAnswer(invocation -> {
            // the real builder of the Pulsar client, which validates and keeps the configuration
            final ProducerBuilderImpl<byte[]> builder = spy(new ProducerBuilderImpl<>(null, Schema.BYTES));
            doReturn(pulsarProducer).when(builder).create();
            builders.add(builder);
            return builder;
        });

        final PulsarComponent component = new PulsarComponent(context);
        component.setPulsarClient(pulsarClient);
        context.addComponent("pulsar", component);
        return context;
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:batching")
                        .to("pulsar:" + BATCHING_TOPIC + "?batchingMaxMessages=7&maxPendingMessages=500");
                from("direct:pending")
                        .to("pulsar:" + PENDING_TOPIC + "?maxPendingMessages=60000");
                from("direct:noBatching")
                        .to("pulsar:" + NO_BATCHING_TOPIC + "?batchingEnabled=false&batchingMaxPublishDelayMicros=100");
            }
        };
    }
}
