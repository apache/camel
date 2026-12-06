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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import com.aliyun.eventbridge.EventBridgeClient;
import com.aliyun.eventbridge.models.CloudEvent;
import com.aliyun.eventbridge.models.Config;
import com.aliyun.eventbridge.models.EventBusEntry;
import com.aliyun.eventbridge.models.EventRuleDTO;
import com.aliyun.eventbridge.models.ListEventBusesRequest;
import com.aliyun.eventbridge.models.ListEventBusesResponse;
import com.aliyun.eventbridge.models.ListRulesRequest;
import com.aliyun.eventbridge.models.ListRulesResponse;
import com.aliyun.eventbridge.models.PutEventsResponse;
import com.aliyun.eventbridge.models.PutEventsResponseEntry;
import com.aliyun.tea.TeaRequest;
import com.aliyun.tea.TeaUnretryableException;
import com.google.gson.JsonElement;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.eventbridge.constants.AlibabaEventBridgeConstants;
import org.apache.camel.component.alibaba.eventbridge.constants.AlibabaEventBridgeHeaders;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * How the producer reads SDK network errors, headers, exchange properties, the keys of a Map body and the
 * allowedEventSources option. No test sends a request: each client is a mock, or a real client whose doRequest returns
 * a fixed map.
 */
class PutEventsChecksTest extends CamelTestSupport {

    private static final String JSON = "{\"orderId\":\"123\"}";
    private static final String HOST = "12345.eventbridge.cn-hangzhou.aliyuncs.com";
    private static final String BUS = "test-bus";
    private static final String SOURCE = "camel.test";

    private final String putUri = "alibaba-eventbridge:putEvents?eventBusName=" + BUS + "&eventSource=" + SOURCE
                                  + "&eventType=TestEvent&eventBridgeClient=#eventBridgeClient";

    @BindToRegistry("eventBridgeClient")
    EventBridgeClient eventBridgeClient = mock(EventBridgeClient.class);

    @BindToRegistry("clientThatSendsNothing")
    EventBridgeClient clientThatSendsNothing = clientThatSendsNothing();

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:put").to(putUri);

                from("direct:putWithTheSdk")
                        .to("alibaba-eventbridge:putEvents?eventBusName=" + BUS + "&eventBridgeClient=#clientThatSendsNothing");
            }
        };
    }

    @Test
    void aNetworkErrorOfPutEventsNamesTheOperationAndTheHost() {
        TeaUnretryableException sdkException = new TeaUnretryableException(lastRequestTo(HOST));
        when(eventBridgeClient.putEvents(anyList())).thenThrow(sdkException);

        Exchange exchange = template.send("direct:put", e -> e.getIn().setBody(JSON));

        assertThat(exchange.getException())
                .isInstanceOf(IOException.class)
                .hasMessage("The putEvents request to " + HOST
                            + " failed before a response arrived, and the SDK gives no cause")
                .hasCause(sdkException);
    }

    @Test
    void aNetworkErrorOfListEventBusesNamesTheOperationAndTheHost() {
        when(eventBridgeClient.listEventBuses(any(ListEventBusesRequest.class)))
                .thenThrow(new TeaUnretryableException(lastRequestTo(HOST)));

        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody(JSON);
            e.getIn().setHeader(AlibabaEventBridgeHeaders.VALIDATE_EVENT_SOURCE, true);
        });

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Failed to verify event bus 'test-bus' existence via Alibaba Cloud EventBridge API: The"
                            + " listEventBuses request to " + HOST
                            + " failed before a response arrived, and the SDK gives no cause");
    }

    @Test
    void aNetworkErrorOfListRulesNamesTheOperationAndTheHost() {
        mockEventBus();
        when(eventBridgeClient.listRules(any(ListRulesRequest.class)))
                .thenThrow(new TeaUnretryableException(lastRequestTo(HOST)));

        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody(JSON);
            e.getIn().setHeader(AlibabaEventBridgeHeaders.VALIDATE_EVENT_SOURCE, true);
        });

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Failed to query rules for event bus 'test-bus' via Alibaba Cloud EventBridge API: The"
                            + " listRules request to " + HOST
                            + " failed before a response arrived, and the SDK gives no cause");
    }

    @Test
    void theProducerIgnoresACacheTtlHeaderWithoutValidation() {
        when(eventBridgeClient.putEvents(anyList())).thenReturn(response());

        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody(JSON);
            e.getIn().setHeader(AlibabaEventBridgeHeaders.EVENT_SOURCE_CACHE_TTL, "abc");
        });

        assertThat(exchange.getException()).isNull();
    }

    @Test
    void aCacheTtlHeaderCanBeADuration() {
        mockEventBus();
        mockRules();
        when(eventBridgeClient.putEvents(anyList())).thenReturn(response());

        long before = System.currentTimeMillis();
        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody(JSON);
            e.getIn().setHeader(AlibabaEventBridgeHeaders.VALIDATE_EVENT_SOURCE, true);
            e.getIn().setHeader(AlibabaEventBridgeHeaders.EVENT_SOURCE_CACHE_TTL, "2m");
        });
        long after = System.currentTimeMillis();

        assertThat(exchange.getException()).isNull();
        EventSourceCache cache = context.getEndpoint(putUri, AlibabaEventBridgeEndpoint.class).getEventSourceCache();
        assertThat(cache.getCachedEntry(BUS).expiryTime()).isBetween(before + 120000, after + 120000);
    }

    @Test
    void aCacheTtlHeaderThatIsNoNumberNamesTheHeader() {
        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody(JSON);
            e.getIn().setHeader(AlibabaEventBridgeHeaders.VALIDATE_EVENT_SOURCE, true);
            e.getIn().setHeader(AlibabaEventBridgeHeaders.EVENT_SOURCE_CACHE_TTL, "abc");
        });

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The CamelAlibabaEventBridgeEventSourceCacheTtl header must be a number of milliseconds or a"
                            + " duration such as 5m, but it is abc");
    }

    @Test
    void anEmptyCacheTtlHeaderNamesTheHeader() {
        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody(JSON);
            e.getIn().setHeader(AlibabaEventBridgeHeaders.VALIDATE_EVENT_SOURCE, true);
            e.getIn().setHeader(AlibabaEventBridgeHeaders.EVENT_SOURCE_CACHE_TTL, "");
        });

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The CamelAlibabaEventBridgeEventSourceCacheTtl header must be a number of milliseconds or a"
                            + " duration such as 5m, but it is ");
    }

    @Test
    void aCacheTtlExchangePropertyThatIsNoNumberNamesTheExchangeProperty() {
        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody(JSON);
            e.getIn().setHeader(AlibabaEventBridgeHeaders.VALIDATE_EVENT_TYPE, true);
            e.setProperty(AlibabaEventBridgeHeaders.EVENT_SOURCE_CACHE_TTL, "abc");
        });

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The CamelAlibabaEventBridgeEventSourceCacheTtl exchange property must be a number of"
                            + " milliseconds or a duration such as 5m, but it is abc");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            AlibabaEventBridgeHeaders.VALIDATE_EVENT_SOURCE, AlibabaEventBridgeHeaders.VALIDATE_EVENT_TYPE,
            AlibabaEventBridgeHeaders.VALIDATE_EVENT_SPEC })
    void aBooleanHeaderOtherThanTrueOrFalseNamesTheHeader(String header) {
        when(eventBridgeClient.putEvents(anyList())).thenReturn(response());

        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody(JSON);
            e.getIn().setHeader(header, "yes");
        });

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The " + header + " header must be true or false, but it is yes");
    }

    @Test
    void anEmptyBooleanHeaderNamesTheHeader() {
        when(eventBridgeClient.putEvents(anyList())).thenReturn(response());

        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody(JSON);
            e.getIn().setHeader(AlibabaEventBridgeHeaders.VALIDATE_EVENT_SOURCE, "");
        });

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The CamelAlibabaEventBridgeValidateEventSource header must be true or false, but it is ");
    }

    @Test
    void aBooleanExchangePropertyOtherThanTrueOrFalseNamesTheExchangeProperty() {
        when(eventBridgeClient.putEvents(anyList())).thenReturn(response());

        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody(JSON);
            e.setProperty(AlibabaEventBridgeHeaders.VALIDATE_EVENT_SOURCE, "yes");
        });

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The CamelAlibabaEventBridgeValidateEventSource exchange property must be true or false,"
                            + " but it is yes");
    }

    @Test
    void anAllowedEventSourcesOptionWithInvalidJsonFailsTheStartOfTheEndpoint() {
        String uri = "alibaba-eventbridge:putEvents?eventBridgeClient=#eventBridgeClient"
                     + "&allowedEventSources=RAW({\"orders-bus\":{)";

        assertThatThrownBy(() -> context.getEndpoint(uri))
                .isInstanceOf(ResolveEndpointFailedException.class)
                .cause()
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid JSON format for allowedEventSources: {\"orders-bus\":{");
    }

    @Test
    void aTimeOfAnotherTypeNamesTheType() {
        when(eventBridgeClient.putEvents(anyList())).thenReturn(response());

        Exchange exchange = template.send("direct:put",
                e -> e.getIn().setBody(Map.of("time", LocalDateTime.of(2026, 8, 23, 10, 15, 30), "eventData", JSON)));

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event 'time' must be a String, a Date, an Instant or a Number, but it is a"
                            + " java.time.LocalDateTime");
    }

    @Test
    void aTimeTextWithoutAnOffsetFailsOnTheFormat() {
        when(eventBridgeClient.putEvents(anyList())).thenReturn(response());

        Exchange exchange = template.send("direct:put",
                e -> e.getIn().setBody(Map.of("time", "2026-08-23T10:15:30", "eventData", JSON)));

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event 'time' must be in RFC 3339 / ISO-8601 format: 2026-08-23T10:15:30")
                .hasCauseInstanceOf(DateTimeException.class);
    }

    @Test
    void aBlankAlibabaKeyLetsTheProducerReadTheCloudEventsKey() {
        when(eventBridgeClient.putEvents(anyList())).thenReturn(response());

        Exchange exchange = template.send("direct:put", e -> e.getIn().setBody(Map.of(
                "eventSource", " ", "source", "app.orders",
                "eventType", "", "type", "order:created:v1",
                "eventSubject", " ", "subject", "order/123",
                "eventData", " ", "data", JSON)));

        assertThat(exchange.getException()).isNull();
        CloudEvent event = sentEvent();
        assertThat(event.getSource()).isEqualTo("app.orders");
        assertThat(event.getType()).isEqualTo("order:created:v1");
        assertThat(event.getSubject()).isEqualTo("order/123");
        assertThat(new String(event.getData(), StandardCharsets.UTF_8)).isEqualTo(JSON);
    }

    @Test
    void theProducerEncodesTheDataInTheCharsetOfTheDataContentType() {
        Exchange exchange = template.send("direct:putWithTheSdk", e -> e.getIn().setBody(Map.of(
                "source", "app.orders", "type", "order:created:v1",
                "datacontenttype", "application/json; charset=ISO-8859-1",
                "data", "{\"name\":\"Caf\u00e9\"}")));

        assertThat(exchange.getException()).isNull();
        JsonElement data = (JsonElement) serializedEvent().get("data");
        assertThat(data.getAsJsonObject().get("name").getAsString()).isEqualTo("Caf\u00e9");
    }

    @Test
    void aCharsetThatJavaDoesNotKnowNamesTheCharset() {
        when(eventBridgeClient.putEvents(anyList())).thenReturn(response());

        Exchange exchange = template.send("direct:put", e -> e.getIn().setBody(Map.of(
                "datacontenttype", "application/json; charset=x-no-such-charset",
                "eventData", JSON)));

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event 'datacontenttype' has a charset that Java does not support: x-no-such-charset");
    }

    @Test
    void aCharsetThatJavaCannotEncodeNamesTheCharset() {
        when(eventBridgeClient.putEvents(anyList())).thenReturn(response());

        Exchange exchange = template.send("direct:put", e -> e.getIn().setBody(Map.of(
                "datacontenttype", "application/json; charset=x-JISAutoDetect",
                "eventData", JSON)));

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event 'datacontenttype' has a charset that Java cannot encode: x-JISAutoDetect");
    }

    @Test
    @SuppressWarnings("unchecked")
    void eachEntryMapHasTheTraceId() {
        PutEventsResponseEntry entry = new PutEventsResponseEntry();
        entry.setEventId("event-1");
        entry.setTraceId("trace-1");
        PutEventsResponse response = response();
        response.setEntryList(List.of(entry));
        when(eventBridgeClient.putEvents(anyList())).thenReturn(response);

        Exchange exchange = template.send("direct:put", e -> e.getIn().setBody(JSON));

        assertThat(exchange.getException()).isNull();
        Map<String, Object> body = exchange.getMessage().getBody(Map.class);
        List<Map<String, Object>> entryList
                = (List<Map<String, Object>>) body.get(AlibabaEventBridgeConstants.EVENT_RESPONSE_ENTRY_LIST);
        assertThat(entryList).hasSize(1);
        assertThat(entryList.get(0))
                .containsEntry(AlibabaEventBridgeConstants.EVENT_RESPONSE_ID, "event-1")
                .containsEntry(AlibabaEventBridgeConstants.EVENT_RESPONSE_TRACE_ID, "trace-1");
    }

    @Test
    void aNetworkErrorWithoutAHostNamesTheOperation() {
        TeaUnretryableException sdkException = new TeaUnretryableException(new TeaRequest());
        when(eventBridgeClient.putEvents(anyList())).thenThrow(sdkException);

        Exchange exchange = template.send("direct:put", e -> e.getIn().setBody(JSON));

        assertThat(exchange.getException())
                .isInstanceOf(IOException.class)
                .hasMessage("The putEvents request failed before a response arrived, and the SDK gives no cause")
                .hasCause(sdkException);
    }

    @Test
    void theProducerReplacesACharacterThatTheCharsetCannotEncode() {
        Exchange exchange = template.send("direct:putWithTheSdk", e -> e.getIn().setBody(Map.of(
                "source", "app.orders", "type", "order:created:v1",
                "datacontenttype", "application/json; charset=ISO-8859-1",
                "data", "{\"price\":\"5 €\"}")));

        assertThat(exchange.getException()).isNull();
        JsonElement data = (JsonElement) serializedEvent().get("data");
        // ISO-8859-1 has no euro sign, so Java writes ? in its place
        assertThat(data.getAsJsonObject().get("price").getAsString()).isEqualTo("5 ?");
    }

    @Test
    void theProducerSendsAByteArrayDataValueAsItIs() {
        byte[] data = "{\"name\":\"Caf\u00e9\"}".getBytes(StandardCharsets.ISO_8859_1);

        Exchange exchange = template.send("direct:putWithTheSdk", e -> e.getIn().setBody(Map.of(
                "source", "app.orders", "type", "order:created:v1",
                "datacontenttype", "application/json; charset=ISO-8859-1",
                "data", data)));

        assertThat(exchange.getException()).isNull();
        // ISO-8859-1 writes the e with an acute accent as the byte 0xE9
        assertThat(eventGivenToTheSdk().getData()).inHexadecimal().isEqualTo(data);
        JsonElement sent = (JsonElement) serializedEvent().get("data");
        assertThat(sent.getAsJsonObject().get("name").getAsString()).isEqualTo("Caf\u00e9");
    }

    @Test
    void theProducerSendsBytesThatAreNoUtf8AsTheyAreWithAContentTypeThatIsNoJson() {
        // no UTF-8: 0x28 cannot follow 0xC3, 0xFF never occurs, and 0x80 cannot start a character
        byte[] data = { (byte) 0xC3, 0x28, (byte) 0xFF, 0x00, (byte) 0x80, 0x41 };

        Exchange exchange = template.send("direct:putWithTheSdk", e -> e.getIn().setBody(Map.of(
                "source", "app.orders", "type", "order:created:v1",
                "datacontenttype", "application/octet-stream",
                "data", data)));

        assertThat(exchange.getException()).isNull();
        // the SDK sends the data of a content type that is no JSON as data_base64
        String sent = (String) serializedEvent().get("data_base64");
        assertThat(Base64.getDecoder().decode(sent)).inHexadecimal().isEqualTo(data);
    }

    private void mockEventBus() {
        EventBusEntry bus = new EventBusEntry();
        bus.setEventBusName(BUS);
        ListEventBusesResponse buses = new ListEventBusesResponse();
        buses.setEventBuses(List.of(bus));
        when(eventBridgeClient.listEventBuses(any(ListEventBusesRequest.class))).thenReturn(buses);
    }

    private void mockRules() {
        EventRuleDTO rule = new EventRuleDTO();
        rule.setFilterPattern("{\"source\":[\"" + SOURCE + "\"]}");
        ListRulesResponse rules = new ListRulesResponse();
        rules.setRules(List.of(rule));
        when(eventBridgeClient.listRules(any(ListRulesRequest.class))).thenReturn(rules);
    }

    private static PutEventsResponse response() {
        PutEventsResponse response = new PutEventsResponse();
        response.setRequestId("req-eb-1");
        response.setFailedEntryCount(0);
        return response;
    }

    /**
     * The last request as the SDK keeps it: doRequest sets the host header to the endpoint of the client.
     */
    private static TeaRequest lastRequestTo(String host) {
        TeaRequest request = new TeaRequest();
        request.headers.put("host", host);
        return request;
    }

    @SuppressWarnings("unchecked")
    private CloudEvent sentEvent() {
        ArgumentCaptor<List<CloudEvent>> events = ArgumentCaptor.forClass(List.class);
        verify(eventBridgeClient).putEvents(events.capture());
        assertThat(events.getValue()).hasSize(1);
        return events.getValue().get(0);
    }

    /**
     * The event that the producer gives to the client that sends nothing.
     */
    @SuppressWarnings("unchecked")
    private CloudEvent eventGivenToTheSdk() {
        ArgumentCaptor<List<CloudEvent>> events = ArgumentCaptor.forClass(List.class);
        verify(clientThatSendsNothing).putEvents(events.capture());
        assertThat(events.getValue()).hasSize(1);
        return events.getValue().get(0);
    }

    /**
     * The event as the SDK serializes it for the request. The SDK decodes JSON data in the charset of its content type.
     */
    private Map<?, ?> serializedEvent() {
        ArgumentCaptor<Object> body = ArgumentCaptor.forClass(Object.class);
        verify(clientThatSendsNothing).doRequest(eq("putEvents"), any(), any(), any(), any(), body.capture(), any());
        assertThat(body.getValue()).isInstanceOf(List.class);
        List<?> events = (List<?>) body.getValue();
        assertThat(events).hasSize(1);
        return (Map<?, ?>) events.get(0);
    }

    /**
     * A real client, so that putEvents serializes the events as it does in production. This method stubs only
     * doRequest, which would send the request, so no request reaches the endpoint below.
     */
    private EventBridgeClient clientThatSendsNothing() {
        Config config = new Config();
        config.setAccessKeyId("accessKey");
        config.setAccessKeySecret("secretKey");
        config.setEndpoint("eventbridge.invalid");
        EventBridgeClient client = spy(new EventBridgeClient(config));
        doReturn(Map.of("RequestId", "req-eb-2", "FailedEntryCount", 0))
                .when(client).doRequest(any(), any(), any(), any(), any(), any(), any());
        return client;
    }
}
