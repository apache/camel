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
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.eventbridge.constants.AlibabaEventBridgeHeaders;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * How validateEventSource and validateEventType read a rule. They skip a disabled rule, and read the filter pattern as
 * the EventBridge page on event patterns describes. An element that the page does not describe never matches. No test
 * sends a request: the client is a mock.
 */
class PutEventsRulePatternTest extends CamelTestSupport {

    private static final String JSON = "{\"orderId\":\"123\"}";
    private static final String BUS = "test-bus";

    @BindToRegistry("eventBridgeClient")
    EventBridgeClient eventBridgeClient = mock(EventBridgeClient.class);

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:put")
                        .to("alibaba-eventbridge:putEvents?eventBusName=" + BUS + "&eventBridgeClient=#eventBridgeClient");
            }
        };
    }

    @Test
    void aRuleWithAnythingButAndAPrefixExcludesTheSourcesWithThatPrefix() {
        rules(rule("{\"source\":[{\"anything-but\":{\"prefix\":\"acs.\"}}]}"));

        assertAccepted(sendWithSourceCheck("app.orders"));
        assertSourceRejected(sendWithSourceCheck("acs.oss"), "acs.oss");
    }

    @Test
    void aRuleWithSuffixMatchesTheSourcesWithThatSuffix() {
        rules(rule("{\"source\":[{\"suffix\":\".orders\"}]}"));

        assertAccepted(sendWithSourceCheck("app.orders"));
        assertSourceRejected(sendWithSourceCheck("app.payments"), "app.payments");
    }

    @Test
    void aRuleWithContainsMatchesTheTypesThatContainTheText() {
        rules(rule("{\"source\":[\"app.orders\"],\"type\":[{\"contains\":\"created\"}]}"));

        assertAccepted(sendWithTypeCheck("app.orders", "order:created:v1"));
        assertTypeRejected(sendWithTypeCheck("app.orders", "order:deleted:v1"), "app.orders", "order:deleted:v1");
    }

    @Test
    void aRuleWithAnythingButATextExcludesThatSource() {
        rules(rule("{\"source\":[{\"anything-but\":\"app.payments\"}]}"));

        assertAccepted(sendWithSourceCheck("app.orders"));
        assertSourceRejected(sendWithSourceCheck("app.payments"), "app.payments");
    }

    @Test
    void aRuleWithAnythingButANumberExcludesTheTypeWithItsText() {
        rules(rule("{\"source\":[\"app.orders\"],\"type\":[{\"anything-but\":404}]}"));

        assertAccepted(sendWithTypeCheck("app.orders", "200"));
        assertTypeRejected(sendWithTypeCheck("app.orders", "404"), "app.orders", "404");
    }

    @Test
    void aRuleWithAnythingButAnArrayExcludesEachSourceOfTheArray() {
        rules(rule("{\"source\":[{\"anything-but\":[\"app.payments\",\"app.refunds\"]}]}"));

        assertAccepted(sendWithSourceCheck("app.orders"));
        assertSourceRejected(sendWithSourceCheck("app.refunds"), "app.refunds");
        assertSourceRejected(sendWithSourceCheck("app.payments"), "app.payments");
    }

    @Test
    void aRuleWithCidrMatchesTheSourcesThatAreIpv4AddressesInsideTheBlock() {
        rules(rule("{\"source\":[{\"cidr\":\"10.0.0.0/24\"}]}"));

        assertAccepted(sendWithSourceCheck("10.0.0.123"));
        assertSourceRejected(sendWithSourceCheck("10.0.1.5"), "10.0.1.5");
        assertSourceRejected(sendWithSourceCheck("app.orders"), "app.orders");
    }

    @Test
    void aCidrBlockOfLengthZeroMatchesEveryAddress() {
        rules(rule("{\"source\":[{\"cidr\":\"0.0.0.0/0\"}]}"));

        assertAccepted(sendWithSourceCheck("0.0.0.0"));
        assertAccepted(sendWithSourceCheck("10.1.2.3"));
        assertAccepted(sendWithSourceCheck("255.255.255.255"));
    }

    @Test
    void aCidrBlockOfLength32MatchesOnlyItsAddress() {
        rules(rule("{\"source\":[{\"cidr\":\"10.0.0.5/32\"}]}"));

        assertAccepted(sendWithSourceCheck("10.0.0.5"));
        assertSourceRejected(sendWithSourceCheck("10.0.0.4"), "10.0.0.4");
        assertSourceRejected(sendWithSourceCheck("10.0.0.6"), "10.0.0.6");
    }

    @Test
    void aCidrBlockMatchesItsFirstAndItsLastAddress() {
        rules(rule("{\"source\":[{\"cidr\":\"10.0.0.0/24\"}]}"));

        assertAccepted(sendWithSourceCheck("10.0.0.0"));
        assertAccepted(sendWithSourceCheck("10.0.0.255"));
        assertSourceRejected(sendWithSourceCheck("9.255.255.255"), "9.255.255.255");
        assertSourceRejected(sendWithSourceCheck("10.0.1.0"), "10.0.1.0");
    }

    @ParameterizedTest
    @ValueSource(strings = { "256.0.0.0/24", "10.0.0/24", "10.0.0.0/33", "10.0.0.a/24" })
    void aCidrBlockThatIsNotValidMatchesNoSource(String block) {
        rules(rule("{\"source\":[{\"cidr\":\"" + block + "\"}]}"));

        assertSourceRejected(sendWithSourceCheck("0.0.0.0"), "0.0.0.0");
        assertSourceRejected(sendWithSourceCheck("10.0.0.0"), "10.0.0.0");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "010.0.0.0/24 | 10.0.0.5", "10.0.0.0/08 | 10.1.2.3" })
    void aCidrBlockWithALeadingZeroMatchesNoSource(String block, String source) {
        rules(rule("{\"source\":[{\"cidr\":\"" + block + "\"}]}"));

        assertSourceRejected(sendWithSourceCheck(source), source);
    }

    @Test
    void aSourceWithALeadingZeroMatchesNoCidrBlock() {
        rules(rule("{\"source\":[{\"cidr\":\"10.0.0.0/24\"}]}"));

        assertSourceRejected(sendWithSourceCheck("010.0.0.5"), "010.0.0.5");
    }

    @Test
    void aRuleWithExistsTrueMatchesEverySource() {
        rules(rule("{\"source\":[\"app.orders\",{\"exists\":true}]}"));

        assertAccepted(sendWithSourceCheck("app.payments"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"source\":[{\"exists\":false}]}",
            "{\"source\":[{\"numeric\":[\">\",0]}]}",
            "{\"source\":[null]}" })
    void nullNumericAndExistsFalseMatchNoSource(String filterPattern) {
        rules(rule(filterPattern));

        assertSourceRejected(sendWithSourceCheck("app.orders"), "app.orders");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"source\":[{\"wildcard\":\"app.*\"}]}",
            "{\"source\":[{\"prefix\":\"app.\",\"suffix\":\".orders\"}]}",
            "{\"source\":[{\"anything-but\":true}]}",
            "{\"source\":[{\"anything-but\":[]}]}",
            "{\"source\":[[\"app.orders\"]]}" })
    void anElementThatThePageDoesNotDescribeMatchesNoSource(String filterPattern) {
        rules(rule(filterPattern));

        assertSourceRejected(sendWithSourceCheck("app.orders"), "app.orders");
    }

    @Test
    void aPrefixObjectOutsideAnArrayMatchesNoSource() {
        rules(rule("{\"source\":{\"prefix\":\"acs.\"}}"));

        assertSourceRejected(sendWithSourceCheck("acs.oss"), "acs.oss");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "\"app.orders\" | app.orders", "404 | 404", "true | true" })
    void aValueOutsideAnArrayMatchesNoSource(String value, String source) {
        rules(rule("{\"source\":" + value + "}"));

        assertSourceRejected(sendWithSourceCheck(source), source);
    }

    @Test
    void aNumberInAnArrayDoesNotMatchTheTypeWithItsText() {
        rules(rule("{\"source\":[\"app.orders\"],\"type\":[404]}"));

        assertTypeRejected(sendWithTypeCheck("app.orders", "404"), "app.orders", "404");
    }

    @Test
    void aBooleanInAnArrayDoesNotMatchTheSourceWithItsText() {
        rules(rule("{\"source\":[true]}"));

        assertSourceRejected(sendWithSourceCheck("true"), "true");
    }

    @Test
    void anAsteriskInARuleIsALiteralCharacter() {
        rules(rule("{\"source\":[\"*\"]}"));

        assertAccepted(sendWithSourceCheck("*"));
        assertSourceRejected(sendWithSourceCheck("app.orders"), "app.orders");
    }

    @Test
    void aRuleWithTheStatusDisableMatchesNoSource() {
        rules(rule("{\"source\":[\"app.payments\"]}").setStatus("ENABLE"),
                rule("{\"source\":[\"app.orders\"]}").setStatus("DISABLE"));

        assertAccepted(sendWithSourceCheck("app.payments"));
        assertSourceRejected(sendWithSourceCheck("app.orders"), "app.orders");
    }

    @Test
    void theExactSourceOfARuleIsNoPrefixOfTheSourceOfAnEvent() {
        rules(rule("{\"source\":[\"app.orders\"],\"type\":[\"order:created\"]}"),
                rule("{\"source\":[{\"prefix\":\"app.payments\"}],\"type\":[\"payment:captured\"]}"));

        assertAccepted(sendWithTypeCheck("app.payments-eu", "payment:captured"));
        assertTypeRejected(sendWithTypeCheck("app.orders-test", "order:created"), "app.orders-test", "order:created");
    }

    @Test
    void eachRuleOfASourceMatchesTheTypesOnItsOwn() {
        rules(rule("{\"source\":[\"s\"]}"),
                rule("{\"source\":[\"s\"],\"type\":[\"t1\"]}"));

        assertAccepted(sendWithTypeCheck("s", "t2"));
    }

    @Test
    void eachRuleWithoutASourceMatchesTheTypesOnItsOwn() {
        rules(rule("{\"subject\":[{\"prefix\":\"orders/\"}]}"),
                rule("{\"type\":[\"t1\"]}"));

        assertAccepted(sendWithTypeCheck("app.orders", "t2"));
    }

    @Test
    void aTypeThatEndsWithASpaceDoesNotPassARuleForTheTypeWithoutTheSpace() {
        rules(rule("{\"source\":[\"app.orders\"],\"type\":[\"order:created\"]}"));

        Exchange exchange = sendCloudEvent("app.orders", "order:created ", AlibabaEventBridgeHeaders.VALIDATE_EVENT_TYPE);

        assertTypeRejected(exchange, "app.orders", "order:created ");
    }

    @Test
    void aSourceThatStartsWithASpaceDoesNotPassARuleForTheSourceWithoutTheSpace() {
        rules(rule("{\"source\":[\"app.orders\"]}"));

        Exchange exchange = sendCloudEvent(" app.orders", "order:created", AlibabaEventBridgeHeaders.VALIDATE_EVENT_SOURCE);

        assertSourceRejected(exchange, " app.orders");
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

    private Exchange sendWithSourceCheck(String source) {
        return template.send("direct:put", e -> {
            e.getIn().setBody(JSON);
            e.getIn().setHeader(AlibabaEventBridgeHeaders.EVENT_SOURCE, source);
            e.getIn().setHeader(AlibabaEventBridgeHeaders.EVENT_TYPE, "order:created");
            e.getIn().setHeader(AlibabaEventBridgeHeaders.VALIDATE_EVENT_SOURCE, true);
        });
    }

    private Exchange sendWithTypeCheck(String source, String type) {
        return template.send("direct:put", e -> {
            e.getIn().setBody(JSON);
            e.getIn().setHeader(AlibabaEventBridgeHeaders.EVENT_SOURCE, source);
            e.getIn().setHeader(AlibabaEventBridgeHeaders.EVENT_TYPE, type);
            e.getIn().setHeader(AlibabaEventBridgeHeaders.VALIDATE_EVENT_TYPE, true);
        });
    }

    /**
     * Sends a CloudEvent body, which carries its source and its type to the checks as they are.
     */
    private Exchange sendCloudEvent(String source, String type, String validateHeader) {
        return template.send("direct:put", e -> {
            e.getIn().setBody(new CloudEvent().setId("event-1").setSource(source).setType(type));
            e.getIn().setHeader(validateHeader, true);
        });
    }

    private static void assertAccepted(Exchange exchange) {
        assertThat(exchange.getException()).isNull();
    }

    private static void assertSourceRejected(Exchange exchange, String source) {
        assertThat(exchange.getException())
                .as("the exception for the source %s", source)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event source '" + source + "' is not registered on event bus '" + BUS
                            + "' in Alibaba Cloud EventBridge");
    }

    private static void assertTypeRejected(Exchange exchange, String source, String type) {
        assertThat(exchange.getException())
                .as("the exception for the source %s and the type %s", source, type)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event type '" + type + "' is not valid for event source '" + source + "' on event bus '" + BUS
                            + "' in Alibaba Cloud EventBridge");
    }
}
