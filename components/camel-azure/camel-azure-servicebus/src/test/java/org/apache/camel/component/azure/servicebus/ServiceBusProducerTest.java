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
package org.apache.camel.component.azure.servicebus;

import java.net.URI;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.azure.messaging.servicebus.ServiceBusMessage;
import com.azure.messaging.servicebus.ServiceBusSenderClient;
import com.azure.messaging.servicebus.ServiceBusTransactionContext;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.DefaultHeaderFilterStrategy;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ServiceBusProducerTest extends CamelTestSupport {

    private static final OffsetDateTime TIME = OffsetDateTime.parse("2027-01-18T22:00:00Z");

    @BindToRegistry("client")
    private final ServiceBusSenderClient client = mock();

    @Test
    void scheduleMessageSetsTheSequenceNumber() {
        when(client.scheduleMessage(any(), eq(TIME))).thenReturn(42L);

        Exchange out = send("&producerOperation=scheduleMessages", "hello",
                Map.of(ServiceBusConstants.SCHEDULED_ENQUEUE_TIME, TIME));

        assertThat(out.getMessage().getHeader(ServiceBusConstants.SCHEDULED_SEQUENCE_NUMBERS)).isEqualTo(List.of(42L));
        assertThat(out.getMessage().getBody()).isEqualTo("hello");
    }

    @Test
    void scheduleMessagesSetsTheSequenceNumberOfEachMessage() {
        when(client.scheduleMessages(any(), eq(TIME))).thenReturn(List.of(42L, 43L));

        Exchange out = send("&producerOperation=scheduleMessages", List.of("a", "b"),
                Map.of(ServiceBusConstants.SCHEDULED_ENQUEUE_TIME, TIME));

        assertThat(out.getMessage().getHeader(ServiceBusConstants.SCHEDULED_SEQUENCE_NUMBERS)).isEqualTo(List.of(42L, 43L));
    }

    @Test
    void scheduleMessagesInTransactionSetsTheSequenceNumbers() {
        ServiceBusTransactionContext transaction = mock();
        when(client.scheduleMessage(any(), eq(TIME), eq(transaction))).thenReturn(44L);

        Exchange out = send("&producerOperation=scheduleMessages", "hello",
                Map.of(ServiceBusConstants.SCHEDULED_ENQUEUE_TIME, TIME,
                        ServiceBusConstants.SERVICE_BUS_TRANSACTION_CONTEXT, transaction));

        assertThat(out.getMessage().getHeader(ServiceBusConstants.SCHEDULED_SEQUENCE_NUMBERS)).isEqualTo(List.of(44L));
    }

    @Test
    void scheduledMessageIsCancelledFromTheRoute() throws Exception {
        when(client.scheduleMessage(any(), eq(TIME))).thenReturn(42L);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .to("azure-servicebus:orders?senderClient=#client&producerOperation=scheduleMessages"
                            + "&scheduledEnqueueTime=" + TIME)
                        .bean("client", "cancelScheduledMessages(${header.CamelAzureServiceBusScheduledSequenceNumbers})");
            }
        });

        template.sendBody("direct:start", "hello");

        verify(client).cancelScheduledMessages(List.of(42L));
    }

    @ParameterizedTest
    @EnumSource(ServiceBusProducerOperationDefinition.class)
    void sessionIdHeaderOverridesTheOption(ServiceBusProducerOperationDefinition operation) {
        Map<String, Object> headers = Map.of(ServiceBusConstants.SCHEDULED_ENQUEUE_TIME, TIME,
                ServiceBusConstants.SESSION_ID, "from-header");

        send("&sessionId=from-option&producerOperation=" + operation, "hello", headers);

        assertThat(sentMessage(operation).getSessionId()).isEqualTo("from-header");
    }

    @Test
    void sessionIdHeaderIsSetOnEachMessageOfAList() {
        send("", List.of("a", "b"), Map.of(ServiceBusConstants.SESSION_ID, "from-header"));

        ArgumentCaptor<Iterable<ServiceBusMessage>> messages = ArgumentCaptor.captor();
        verify(client).sendMessages(messages.capture());
        assertThat(messages.getValue()).hasSize(2)
                .allSatisfy(message -> assertThat(message.getSessionId()).isEqualTo("from-header"));
    }

    @Test
    void sessionIdOptionIsUsedWithoutTheHeader() {
        send("&sessionId=from-option", "hello", Map.of());

        assertThat(sentMessage(ServiceBusProducerOperationDefinition.sendMessages).getSessionId()).isEqualTo("from-option");
    }

    @ParameterizedTest
    @EnumSource(ServiceBusProducerOperationDefinition.class)
    void applicationPropertiesHeaderIsFiltered(ServiceBusProducerOperationDefinition operation) {
        Map<String, Object> properties = Map.of("tenant", "acme", "CamelFileName", "../secret.txt");

        send("&producerOperation=" + operation, "hello",
                Map.of(ServiceBusConstants.SCHEDULED_ENQUEUE_TIME, TIME,
                        ServiceBusConstants.APPLICATION_PROPERTIES, properties, "color", "red"));

        assertThat(sentMessage(operation).getApplicationProperties())
                .containsOnly(Map.entry("tenant", "acme"), Map.entry("color", "red"));
    }

    @Test
    void applicationPropertiesHeaderKeepsValuesThatAreNotSentAsHeaders() {
        // the SDK sends these types, and the consumer gives them in the map: only a header of such a type is left out
        Map<String, Object> properties
                = Map.of("time", TIME, "duration", Duration.ofMinutes(5), "uri", URI.create("https://camel.apache.org"));

        send("", "hello", Map.of(ServiceBusConstants.APPLICATION_PROPERTIES, properties, "headerTime", TIME));

        assertThat(sentMessage(ServiceBusProducerOperationDefinition.sendMessages).getApplicationProperties())
                .containsExactlyInAnyOrderEntriesOf(properties);
    }

    @Test
    void applicationPropertiesHeaderIsFilteredByACustomStrategy() {
        DefaultHeaderFilterStrategy strategy = new DefaultHeaderFilterStrategy();
        strategy.getOutFilter().add("internal");
        context.getRegistry().bind("strategy", strategy);

        send("&headerFilterStrategy=#strategy", "hello",
                Map.of(ServiceBusConstants.APPLICATION_PROPERTIES, Map.of("tenant", "acme", "internal", "x")));

        assertThat(sentMessage(ServiceBusProducerOperationDefinition.sendMessages).getApplicationProperties())
                .containsOnly(Map.entry("tenant", "acme"));
    }

    private Exchange send(String options, Object body, Map<String, Object> headers) {
        Exchange out = template.request("azure-servicebus:orders?senderClient=#client" + options, exchange -> {
            exchange.getIn().setBody(body);
            exchange.getIn().setHeaders(new HashMap<>(headers));
        });
        assertThat(out.getException()).isNull();
        return out;
    }

    private ServiceBusMessage sentMessage(ServiceBusProducerOperationDefinition operation) {
        ArgumentCaptor<ServiceBusMessage> message = ArgumentCaptor.captor();
        if (operation == ServiceBusProducerOperationDefinition.scheduleMessages) {
            verify(client).scheduleMessage(message.capture(), eq(TIME));
        } else {
            verify(client).sendMessage(message.capture());
        }
        return message.getValue();
    }
}
