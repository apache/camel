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
package org.apache.camel.component.alibaba.eventbridge;

import java.util.List;
import java.util.Map;

import com.aliyun.eventbridge.EventBridgeClient;
import com.aliyun.eventbridge.models.CloudEvent;
import com.aliyun.eventbridge.models.EventBusEntry;
import com.aliyun.eventbridge.models.EventRuleDTO;
import com.aliyun.eventbridge.models.ListEventBusesRequest;
import com.aliyun.eventbridge.models.ListEventBusesResponse;
import com.aliyun.eventbridge.models.ListRulesRequest;
import com.aliyun.eventbridge.models.ListRulesResponse;
import com.aliyun.eventbridge.models.PutEventsResponse;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.Producer;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.eventbridge.constants.AlibabaEventBridgeHeaders;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * What the producer checks against the rules for each message, and when it lists the event buses and the rules. The
 * tests also check which source the event carries. No test sends a request: the client is a mock.
 */
class PutEventsRuleCacheTest extends CamelTestSupport {

    private static final String JSON = "{\"orderId\":\"123\"}";
    private static final String BUS = "test-bus";
    private static final String SOURCE = "app.caf\u00e9";
    private static final String ENCODED_SOURCE = "app.caf%C3%A9";

    private final String putUri = "alibaba-eventbridge:putEvents?eventBusName=" + BUS
                                  + "&eventType=order:created&eventBridgeClient=#eventBridgeClient";

    @BindToRegistry("eventBridgeClient")
    EventBridgeClient eventBridgeClient = mock(EventBridgeClient.class);

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:put").to(putUri);

                from("direct:putWithoutCache")
                        .to(putUri + "&validateEventSource=true&validateEventType=true&eventSourceCacheTtl=0");
            }
        };
    }

    @Test
    void eachMessageChecksTheSourcesOfAllowedEventSourcesAlsoOnACacheHit() {
        rules(rule("{\"source\":[\"app.orders\"]}"));

        assertThat(sendWithAllowedEventSources("app.orders", "app.orders", AlibabaEventBridgeHeaders.VALIDATE_EVENT_SOURCE)
                .getException()).isNull();
        Exchange exchange = sendWithAllowedEventSources("app.orders", "app.orders; app.payments",
                AlibabaEventBridgeHeaders.VALIDATE_EVENT_SOURCE);

        assertThat(exchange.getException())
                .as("the exception for the allowed source app.payments")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event source 'app.payments' is not registered in Alibaba Cloud rules for event bus '" + BUS
                            + "'. Known sources: [\"app.orders\"]");
        verify(eventBridgeClient, times(1)).listRules(any(ListRulesRequest.class));
    }

    @Test
    void eachMessageChecksTheTypesOfAllowedEventSourcesAlsoOnACacheHit() {
        rules(rule("{\"source\":[\"app.orders\"],\"type\":[\"order:created\"]}"));

        assertThat(sendWithAllowedEventSources("app.orders", "app.orders = order:created",
                AlibabaEventBridgeHeaders.VALIDATE_EVENT_TYPE).getException()).isNull();
        Exchange exchange = sendWithAllowedEventSources("app.orders", "app.orders = order:created, order:deleted",
                AlibabaEventBridgeHeaders.VALIDATE_EVENT_TYPE);

        assertThat(exchange.getException())
                .as("the exception for the allowed type order:deleted")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event type 'order:deleted' is not registered in Alibaba Cloud rules for source 'app.orders' on"
                            + " bus '" + BUS + "'. Allowed in Cloud: [\"order:created\"]");
        verify(eventBridgeClient, times(1)).listRules(any(ListRulesRequest.class));
    }

    @Test
    void withACacheTtlOfZeroTheProducerListsTheBusesAndTheRulesOnceForAnEvent() {
        rules(rule("{\"source\":[\"app.orders\"],\"type\":[\"order:created\"]}"));

        Exchange exchange = template.send("direct:putWithoutCache", e -> {
            e.getIn().setBody(JSON);
            e.getIn().setHeader(AlibabaEventBridgeHeaders.EVENT_SOURCE, "app.orders");
        });

        assertThat(exchange.getException()).isNull();
        verify(eventBridgeClient, times(1)).listEventBuses(any(ListEventBusesRequest.class));
        verify(eventBridgeClient, times(1)).listRules(any(ListRulesRequest.class));
    }

    @Test
    void aProducerOfAStoppedEndpointStillChecksEachEventAndCachesNothing() throws Exception {
        rules(rule("{\"source\":[\"app.orders\"]}"));
        AlibabaEventBridgeEndpoint endpoint
                = context.getEndpoint(putUri + "&validateEventSource=true", AlibabaEventBridgeEndpoint.class);
        Producer producer = endpoint.createProducer();
        producer.start();
        try {
            context.removeEndpoint(endpoint);

            Exchange known = endpoint.createExchange();
            known.getIn().setBody(JSON);
            known.getIn().setHeader(AlibabaEventBridgeHeaders.EVENT_SOURCE, "app.orders");
            producer.process(known);

            Exchange unknown = endpoint.createExchange();
            unknown.getIn().setBody(JSON);
            unknown.getIn().setHeader(AlibabaEventBridgeHeaders.EVENT_SOURCE, "app.payments");
            assertThatThrownBy(() -> producer.process(unknown))
                    .as("the exception for the source app.payments")
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Event source 'app.payments' is not registered on event bus '" + BUS
                                + "' in Alibaba Cloud EventBridge");
            assertThat(endpoint.getEventSourceCache()).isNull();
            verify(eventBridgeClient, times(2)).listRules(any(ListRulesRequest.class));
        } finally {
            producer.stop();
        }
    }

    @ParameterizedTest
    @EnumSource(Body.class)
    void theEventCarriesTheEncodedSourceThatAllowedEventSourcesAndTheRulesName(Body body) {
        rules(rule("{\"source\":[\"" + ENCODED_SOURCE + "\"]}"));

        Exchange exchange = sendWithSource(body, ENCODED_SOURCE, true);

        assertThat(exchange.getException()).isNull();
        assertThat(sentEvent().getSource()).isEqualTo(ENCODED_SOURCE);
    }

    @ParameterizedTest
    @EnumSource(Body.class)
    void withTheChecksOffAllowedEventSourcesChecksTheEncodedSource(Body body) {
        rules();

        Exchange exchange = sendWithSource(body, SOURCE, false);

        assertThat(exchange.getException())
                .as("the exception for the source %s", SOURCE)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event source '" + ENCODED_SOURCE + "' is not in the allowed sources list for bus '" + BUS
                            + "'. Allowed: [" + SOURCE + "]");
    }

    @ParameterizedTest
    @EnumSource(Body.class)
    void validateEventSourceChecksTheEncodedSource(Body body) {
        rules(rule("{\"source\":[\"" + SOURCE + "\"]}"));

        Exchange exchange = sendWithSource(body, null, true);

        assertThat(exchange.getException())
                .as("the exception for the source %s", SOURCE)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event source '" + ENCODED_SOURCE + "' is not registered on event bus '" + BUS
                            + "' in Alibaba Cloud EventBridge");
    }

    /**
     * The kinds of body for which the producer builds the event itself.
     */
    enum Body {
        MAP,
        JSON_TEXT
    }

    private Exchange sendWithSource(Body body, String allowedEventSources, boolean validateEventSource) {
        return template.send("direct:put", e -> {
            if (body == Body.MAP) {
                e.getIn().setBody(Map.of("source", SOURCE, "data", JSON));
            } else {
                e.getIn().setBody(JSON);
                e.getIn().setHeader(AlibabaEventBridgeHeaders.EVENT_SOURCE, SOURCE);
            }
            if (allowedEventSources != null) {
                e.getIn().setHeader(AlibabaEventBridgeHeaders.ALLOWED_EVENT_SOURCES, allowedEventSources);
            }
            if (validateEventSource) {
                e.getIn().setHeader(AlibabaEventBridgeHeaders.VALIDATE_EVENT_SOURCE, true);
            }
        });
    }

    private Exchange sendWithAllowedEventSources(String source, String allowedEventSources, String validateHeader) {
        return template.send("direct:put", e -> {
            e.getIn().setBody(JSON);
            e.getIn().setHeader(AlibabaEventBridgeHeaders.EVENT_SOURCE, source);
            e.getIn().setHeader(AlibabaEventBridgeHeaders.ALLOWED_EVENT_SOURCES, allowedEventSources);
            e.getIn().setHeader(validateHeader, true);
        });
    }

    private void rules(EventRuleDTO... rules) {
        EventBusEntry bus = new EventBusEntry();
        bus.setEventBusName(BUS);
        ListEventBusesResponse buses = new ListEventBusesResponse();
        buses.setEventBuses(List.of(bus));
        when(eventBridgeClient.listEventBuses(any(ListEventBusesRequest.class))).thenReturn(buses);

        ListRulesResponse response = new ListRulesResponse();
        response.setRules(List.of(rules));
        when(eventBridgeClient.listRules(any(ListRulesRequest.class))).thenReturn(response);

        PutEventsResponse putEventsResponse = new PutEventsResponse();
        putEventsResponse.setRequestId("req-eb-1");
        putEventsResponse.setFailedEntryCount(0);
        when(eventBridgeClient.putEvents(anyList())).thenReturn(putEventsResponse);
    }

    private static EventRuleDTO rule(String filterPattern) {
        return new EventRuleDTO().setFilterPattern(filterPattern);
    }

    @SuppressWarnings("unchecked")
    private CloudEvent sentEvent() {
        ArgumentCaptor<List<CloudEvent>> events = ArgumentCaptor.forClass(List.class);
        verify(eventBridgeClient).putEvents(events.capture());
        assertThat(events.getValue()).hasSize(1);
        return events.getValue().get(0);
    }
}
