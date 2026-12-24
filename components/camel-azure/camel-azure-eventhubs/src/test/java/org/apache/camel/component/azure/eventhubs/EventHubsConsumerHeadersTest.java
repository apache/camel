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
package org.apache.camel.component.azure.eventhubs;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import com.azure.messaging.eventhubs.EventData;
import com.azure.messaging.eventhubs.models.EventContext;
import com.azure.messaging.eventhubs.models.PartitionContext;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The headers that the azure-eventhubs consumer sets from the received event.
 */
class EventHubsConsumerHeadersTest extends CamelTestSupport {

    private static final String CONSUMER = "azure-eventhubs:namespace/hub?connectionString=RAW(Endpoint=sb://"
                                           + "namespace.servicebus.windows.net/;SharedAccessKeyName=name;SharedAccessKey=a2V5;EntityPath=hub)";

    @Test
    void messageTimestampKeepsTheMilliseconds() {
        Instant enqueued = Instant.parse("2026-12-24T10:15:30.123Z");

        Message message = received(enqueued, 42L).getMessage();

        assertEquals(enqueued.toEpochMilli(), message.getHeader(Exchange.MESSAGE_TIMESTAMP));
        assertEquals(enqueued, message.getHeader(EventHubsConstants.ENQUEUED_TIME));
    }

    @Test
    void offsetIsLong() {
        Message message = received(Instant.now(), 42L).getMessage();

        assertEquals(Long.valueOf(42L), message.getHeader(EventHubsConstants.OFFSET));
    }

    @SuppressWarnings("deprecation")
    private Exchange received(Instant enqueuedTime, Long offset) {
        EventData eventData = mock(EventData.class);
        when(eventData.getBody()).thenReturn("event".getBytes(StandardCharsets.UTF_8));
        when(eventData.getEnqueuedTime()).thenReturn(enqueuedTime);
        when(eventData.getOffset()).thenReturn(offset);
        PartitionContext partitionContext = mock(PartitionContext.class);
        when(partitionContext.getPartitionId()).thenReturn("0");
        EventContext eventContext = mock(EventContext.class);
        when(eventContext.getEventData()).thenReturn(eventData);
        when(eventContext.getPartitionContext()).thenReturn(partitionContext);

        EventHubsConsumer consumer = new EventHubsConsumer(
                context.getEndpoint(CONSUMER, EventHubsEndpoint.class),
                exchange -> {
                });
        return consumer.createAzureEventHubExchange(eventContext);
    }
}
