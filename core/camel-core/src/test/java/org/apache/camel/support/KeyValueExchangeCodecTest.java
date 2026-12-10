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
package org.apache.camel.support;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.Serializable;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.RuntimeExchangeException;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KeyValueExchangeCodecTest {

    private CamelContext context;

    @BeforeEach
    void setUp() {
        context = new DefaultCamelContext();
        context.start();
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    @Test
    void testValuesAreReadBackWithTheirJavaType() {
        // a JSON number does not tell an Integer from a Long and cannot hold NaN, and generic readers lose the scale of
        // a BigDecimal
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody("body");
        exchange.getIn().setHeader("int", 42);
        exchange.getIn().setHeader("long", 42L);
        exchange.getIn().setHeader("short", (short) 7);
        exchange.getIn().setHeader("byte", (byte) 3);
        exchange.getIn().setHeader("double", Double.NaN);
        exchange.getIn().setHeader("float", 1.5f);
        exchange.getIn().setHeader("bigInteger", new BigInteger("123456789012345678901234567890"));
        exchange.getIn().setHeader("bigDecimal", new BigDecimal("1.50"));
        exchange.getIn().setHeader("char", 'x');
        exchange.getIn().setHeader("boolean", true);
        exchange.getIn().setHeader("date", new Date(1700000000000L));
        exchange.getIn().setHeader("builder", new StringBuilder("text"));

        Exchange decoded = roundTrip(exchange);

        Map<String, Object> headers = decoded.getIn().getHeaders();
        assertThat(headers.get("int")).isEqualTo(42);
        assertThat(headers.get("long")).isEqualTo(42L);
        assertThat(headers.get("short")).isEqualTo((short) 7);
        assertThat(headers.get("byte")).isEqualTo((byte) 3);
        assertThat(headers.get("double")).isEqualTo(Double.NaN);
        assertThat(headers.get("float")).isEqualTo(1.5f);
        assertThat(headers.get("bigInteger")).isEqualTo(new BigInteger("123456789012345678901234567890"));
        assertThat(headers.get("bigDecimal")).isEqualTo(new BigDecimal("1.50"));
        assertThat(headers.get("char")).isEqualTo('x');
        assertThat(headers.get("boolean")).isEqualTo(true);
        assertThat(headers.get("date")).isEqualTo(new Date(1700000000000L));
        assertThat(headers.get("builder")).isEqualTo("text");
    }

    @Test
    void testExchangeIdPropertiesAndVariablesAreKept() {
        // the aggregator reads its own properties back from the stored exchange, such as the size of the group
        Exchange exchange = new DefaultExchange(context);
        exchange.setProperty(ExchangePropertyKey.AGGREGATED_SIZE, 3);
        exchange.setProperty(ExchangePropertyKey.AGGREGATED_CORRELATION_KEY, "order-1");
        exchange.setProperty("custom", "value");
        exchange.setVariable("myVar", 5L);

        Exchange decoded = roundTrip(exchange);

        assertThat(decoded.getExchangeId()).isEqualTo(exchange.getExchangeId());
        assertThat(decoded.getProperty(ExchangePropertyKey.AGGREGATED_SIZE)).isEqualTo(3);
        assertThat(decoded.getProperty(ExchangePropertyKey.AGGREGATED_CORRELATION_KEY)).isEqualTo("order-1");
        assertThat(decoded.getProperty("custom")).isEqualTo("value");
        assertThat(decoded.getVariable("myVar")).isEqualTo(5L);
        assertThat(decoded.getIn().getBody()).isNull();
    }

    @Test
    void testBinaryAndCollectionBodiesAreKept() {
        // an aggregation strategy often collects the bodies in a list
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("bytes", new byte[] { 0, 1, (byte) 0xFF });
        nested.put("missing", null);
        nested.put("numbers", List.of(1, 2L));
        List<Object> body = new ArrayList<>(List.of("a", nested));
        body.add(null);

        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(body);

        Object decoded = roundTrip(exchange).getIn().getBody();

        assertThat(decoded).isInstanceOf(ArrayList.class);
        List<?> list = (List<?>) decoded;
        assertThat(list).hasSize(3);
        assertThat(list.get(0)).isEqualTo("a");
        assertThat(list.get(2)).isNull();
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) list.get(1);
        assertThat(map).isInstanceOf(LinkedHashMap.class);
        assertThat(map.keySet()).containsExactly("bytes", "missing", "numbers");
        assertThat((byte[]) map.get("bytes")).containsExactly(0, 1, 0xFF);
        assertThat(map.get("missing")).isNull();
        assertThat(map.get("numbers")).isEqualTo(List.of(1, 2L));
    }

    @Test
    void testSetBodyIsReadBackAsASet() {
        // a strategy that adds to a Set body must get a Set back, not a copy converted from a List
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(new LinkedHashSet<>(List.of("b", "a")));

        Object decoded = roundTrip(exchange).getIn().getBody();

        assertThat(decoded).isInstanceOf(LinkedHashSet.class);
        @SuppressWarnings("unchecked")
        Set<Object> set = (Set<Object>) decoded;
        assertThat(set).containsExactly("b", "a");
    }

    @Test
    void testStreamBodyIsStoredAsItsBytes() {
        // a stream can be read only once, so its content is stored
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(new ByteArrayInputStream("stream".getBytes(StandardCharsets.UTF_8)));

        assertThat((byte[]) roundTrip(exchange).getIn().getBody())
                .isEqualTo("stream".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void testPojoBodyFailsWithItsType() {
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(new Order("A-1"));

        assertThatThrownBy(() -> KeyValueExchangeCodec.encode(exchange, false))
                .isInstanceOf(RuntimeExchangeException.class)
                .hasMessageContaining("The message body of type " + Order.class.getCanonicalName())
                .hasMessageContaining("MemoryKeyValueRepository");
    }

    @Test
    void testPojoInsideACollectionBodyFailsWithItsType() {
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(List.of("a", new Order("A-1")));

        assertThatThrownBy(() -> KeyValueExchangeCodec.encode(exchange, false))
                .isInstanceOf(RuntimeExchangeException.class)
                .hasMessageContaining("List containing " + Order.class.getCanonicalName());

        exchange.getIn().setBody(Map.of(1, "a"));
        assertThatThrownBy(() -> KeyValueExchangeCodec.encode(exchange, false))
                .isInstanceOf(RuntimeExchangeException.class)
                .hasMessageContaining("Map with a key of type java.lang.Integer");
    }

    @Test
    void testFileBodyFails() {
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(new File("target/some-file.txt"));

        assertThatThrownBy(() -> KeyValueExchangeCodec.encode(exchange, false))
                .isInstanceOf(RuntimeExchangeException.class)
                .hasMessageContaining("java.io.File");
    }

    @Test
    void testPojoHeaderIsSkippedEvenWhenSerializedHeadersAreAllowed() {
        // allowSerializedHeaders lets the header pass the filter of DefaultExchangeHolder, but JSON cannot hold it
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody("body");
        exchange.getIn().setHeader("order", new Order("A-1"));
        exchange.getIn().setHeader("kept", "yes");

        Exchange decoded = KeyValueExchangeCodec.decode(context, KeyValueExchangeCodec.encode(exchange, true), "key");

        assertThat(decoded.getIn().getHeaders()).containsOnlyKeys("kept");
    }

    @Test
    void testCollectionPropertyIsKeptOnlyWithSerializedHeadersAllowed() {
        // GroupedBodyAggregationStrategy keeps its group in an exchange property until the group completes
        Exchange exchange = new DefaultExchange(context);
        exchange.setProperty(Exchange.GROUPED_EXCHANGE, new ArrayList<>(List.of("A", "B")));
        exchange.setProperty("order", new Order("A-1"));

        Exchange allowed
                = KeyValueExchangeCodec.decode(context, KeyValueExchangeCodec.encode(exchange, true), "key");

        assertThat(allowed.getProperty(Exchange.GROUPED_EXCHANGE)).isEqualTo(List.of("A", "B"));
        assertThat(allowed.getProperty("order")).isNull();
    }

    @Test
    void testGroupedExchangeRejectedByTheFilterFailsInsteadOfLosingTheGroup() {
        // the property is the aggregate itself: skipping it would start a new group at the next message
        Exchange exchange = new DefaultExchange(context);
        exchange.setProperty(Exchange.GROUPED_EXCHANGE, new ArrayList<>(List.of("A", "B")));

        assertThatThrownBy(() -> KeyValueExchangeCodec.encode(exchange, false))
                .isInstanceOf(RuntimeExchangeException.class)
                .hasMessageContaining(Exchange.GROUPED_EXCHANGE)
                .hasMessageContaining("allowSerializedHeaders")
                .hasMessageContaining("the group of the aggregation strategy would be lost");
    }

    @Test
    void testGroupedExchangeWithoutJsonFormFailsInsteadOfLosingTheGroup() {
        // GroupedExchangeAggregationStrategy keeps a List<Exchange>, which has no JSON form
        Exchange exchange = new DefaultExchange(context);
        exchange.setProperty(Exchange.GROUPED_EXCHANGE, new ArrayList<>(List.of(new DefaultExchange(context))));

        assertThatThrownBy(() -> KeyValueExchangeCodec.encode(exchange, true))
                .isInstanceOf(RuntimeExchangeException.class)
                .hasMessageContaining(Exchange.GROUPED_EXCHANGE)
                .hasMessageContaining("has no JSON form")
                .hasMessageContaining(DefaultExchange.class.getCanonicalName());
    }

    @Test
    void testVariablesAreRestoredOnTheExchangeItself() {
        // setVariable would send a name with a repository prefix to that repository, which may not exist
        Exchange exchange = new DefaultExchange(context);
        exchange.getVariables().put("myapp:token", "secret-ref");

        Exchange decoded = roundTrip(exchange);

        assertThat(decoded.getVariables()).containsEntry("myapp:token", "secret-ref");
    }

    @Test
    void testExceptionsAreKeptAsTheirTypeAndMessage() {
        Exchange exchange = new DefaultExchange(context);
        exchange.setException(new IllegalStateException("boom"));
        exchange.setProperty(Exchange.EXCEPTION_CAUGHT, new IllegalArgumentException("caught"));

        Exchange decoded = roundTrip(exchange);

        assertThat(decoded.getException())
                .isExactlyInstanceOf(RuntimeCamelException.class)
                .hasMessage("java.lang.IllegalStateException: boom");
        assertThat(decoded.getProperty(Exchange.EXCEPTION_CAUGHT, Exception.class))
                .isExactlyInstanceOf(RuntimeCamelException.class)
                .hasMessage("java.lang.IllegalArgumentException: caught");
    }

    @Test
    void testExceptionWithoutMessageIsKeptAsItsTypeOnly() {
        Exchange exchange = new DefaultExchange(context);
        exchange.setException(new IllegalStateException());

        assertThat(roundTrip(exchange).getException()).hasMessage("java.lang.IllegalStateException");
    }

    @Test
    void testPojoInsideASetBodyIsReportedAsACollection() {
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(Set.of(new Order("A-1")));

        assertThatThrownBy(() -> KeyValueExchangeCodec.encode(exchange, false))
                .isInstanceOf(RuntimeExchangeException.class)
                .hasMessageContaining("Collection containing " + Order.class.getCanonicalName());
    }

    @Test
    void testStoredTextIsJsonReadableWithoutCamel() throws Exception {
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody("Hello");
        exchange.getIn().setHeader("count", 2);

        JsonObject json = (JsonObject) Jsoner.deserialize(KeyValueExchangeCodec.encode(exchange, false));

        assertThat(json.getInteger("version")).isEqualTo(KeyValueExchangeCodec.VERSION);
        assertThat(json.getString("exchangeId")).isEqualTo(exchange.getExchangeId());
        JsonObject body = json.getMap("body");
        assertThat(body).containsEntry("type", "string").containsEntry("value", "Hello");
        JsonObject headers = json.getMap("headers");
        JsonObject count = headers.getMap("count");
        assertThat(count).containsEntry("type", "int").containsEntry("value", "2");
    }

    @Test
    void testTextThatIsNotAStoredExchangeFailsWithItsKey() {
        assertThatThrownBy(() -> KeyValueExchangeCodec.decode(context, "not json", "aggregate:k1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'aggregate:k1'")
                .hasMessageContaining("Camel 4.25 upgrade guide");
        assertThatThrownBy(() -> KeyValueExchangeCodec.decode(context, "{\"exchangeId\":\"x\"}", "aggregate:k2"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'aggregate:k2'");
        assertThatThrownBy(() -> KeyValueExchangeCodec.decode(context, "[1]", "aggregate:k3"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'aggregate:k3'");
        assertThatThrownBy(() -> KeyValueExchangeCodec.decode(context,
                "{\"version\":1,\"body\":{\"type\":\"pojo\",\"value\":\"x\"}}", "aggregate:k4"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'aggregate:k4'");
    }

    @Test
    void testNewerFormatVersionIsNotReportedAsAnOlderCamel() {
        assertThatThrownBy(() -> KeyValueExchangeCodec.decode(context, "{\"version\":2}", "aggregate:k"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'aggregate:k'")
                .hasMessageContaining("format version 2")
                .hasMessageNotContaining("older version");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"version\":1,\"headers\":{\"h\":\"not a value\"}}",
            "{\"version\":1,\"headers\":{\"h\":{\"value\":\"no type\"}}}",
            "{\"version\":1,\"headers\":{\"h\":{\"type\":\"int\",\"value\":\"x\"}}}",
            "{\"version\":1,\"headers\":{\"h\":{\"type\":\"boolean\",\"value\":\"true\"}}}",
            "{\"version\":1,\"headers\":{\"h\":{\"type\":\"char\",\"value\":\"ab\"}}}",
            "{\"version\":1,\"headers\":{\"h\":{\"type\":\"bytes\",\"value\":\"%%%\"}}}",
            "{\"version\":1,\"body\":{\"type\":\"list\",\"value\":\"not an array\"}}" })
    void testMalformedValuesInAValidEnvelopeFailWithTheKey(String json) {
        assertThatThrownBy(() -> KeyValueExchangeCodec.decode(context, json, "aggregate:bad"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'aggregate:bad'")
                .hasCauseInstanceOf(RuntimeException.class);
    }

    private Exchange roundTrip(Exchange exchange) {
        return KeyValueExchangeCodec.decode(context, KeyValueExchangeCodec.encode(exchange, false), "key");
    }

    record Order(String id) implements Serializable {
    }
}
