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
package org.apache.camel.component.xchange.transform;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.spi.TransformerKey;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.knowm.xchange.currency.Currency;
import org.knowm.xchange.currency.CurrencyPair;
import org.knowm.xchange.dto.account.Balance;
import org.knowm.xchange.dto.account.Wallet;
import org.knowm.xchange.dto.marketdata.Ticker;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class XChangeJsonDataTypeTransformerTest {

    private static final String TRANSFORMER_NAME = "xchange:application-json";

    private final DefaultCamelContext camelContext = new DefaultCamelContext();

    private final XChangeJsonDataTypeTransformer transformer = new XChangeJsonDataTypeTransformer();

    private final ObjectMapper objectMapper = JsonMapper.builderWithJackson2Defaults().build();

    private static Ticker ticker() {
        return new Ticker.Builder()
                .instrument(CurrencyPair.BTC_USDT)
                .last(new BigDecimal("100000.50"))
                .bid(new BigDecimal("99999.00"))
                .ask(new BigDecimal("100001.00"))
                .timestamp(new Date(1_700_000_000_000L))
                .build();
    }

    @Test
    void shouldTransformTicker() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(ticker());

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals(0, new BigDecimal("100000.50").compareTo(parsed.get("last").decimalValue()));
        Assertions.assertEquals("BTC/USDT", parsed.get("instrument").asText());
        Assertions.assertFalse(parsed.has("currencyPair"));
        Assertions.assertEquals(1_700_000_000_000L, parsed.get("timestamp").asLong());
        Assertions.assertTrue(parsed.get("open").isNull());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformBalanceList() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(List.of(
                new Balance(Currency.BTC, new BigDecimal("1.5"), new BigDecimal("1.0")),
                new Balance(Currency.USDT, new BigDecimal("250.25"), new BigDecimal("200.00"))));

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertTrue(parsed.isArray());
        Assertions.assertEquals(2, parsed.size());
        Assertions.assertEquals("BTC", parsed.get(0).get("currency").asText());
        Assertions.assertEquals(0, new BigDecimal("1.5").compareTo(parsed.get(0).get("total").decimalValue()));
        Assertions.assertEquals(0, new BigDecimal("1.0").compareTo(parsed.get(0).get("available").decimalValue()));
        Assertions.assertEquals(0, new BigDecimal("0.5").compareTo(parsed.get(0).get("frozen").decimalValue()));
        Assertions.assertEquals("USDT", parsed.get(1).get("currency").asText());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformWalletList() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        Wallet wallet = new Wallet(
                "wallet-1", "spot",
                List.of(new Balance(Currency.BTC, new BigDecimal("1.5"), new BigDecimal("1.0"))),
                Set.of(), null, null);
        exchange.getMessage().setBody(List.of(wallet));

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertTrue(parsed.isArray());
        Assertions.assertEquals(1, parsed.size());
        Assertions.assertEquals("wallet-1", parsed.get(0).get("id").asText());
        Assertions.assertEquals("spot", parsed.get(0).get("name").asText());
        JsonNode balances = parsed.get(0).get("balances");
        Assertions.assertTrue(balances.isArray());
        Assertions.assertEquals(1, balances.size());
        Assertions.assertEquals("BTC", balances.get(0).get("currency").asText());
        Assertions.assertEquals(0, new BigDecimal("1.5").compareTo(balances.get(0).get("total").decimalValue()));
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformCurrencyList() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(List.of(Currency.BTC, Currency.USDT));

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertTrue(parsed.isArray());
        Assertions.assertEquals("BTC", parsed.get(0).asText());
        Assertions.assertEquals("USDT", parsed.get(1).asText());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformDtoList() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(List.of(ticker(), ticker()));

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertTrue(parsed.isArray());
        Assertions.assertEquals(2, parsed.size());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformIterable() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        List<Ticker> tickers = List.of(ticker());
        Iterable<Ticker> iterable = tickers::iterator;
        exchange.getMessage().setBody(iterable);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertTrue(parsed.isArray());
        Assertions.assertEquals(1, parsed.size());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformMap() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(Map.of("symbol", "BTC/USDT", "last", new BigDecimal("100000.50")));

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertTrue(parsed.isObject());
        Assertions.assertEquals("BTC/USDT", parsed.get("symbol").asText());
        Assertions.assertEquals(0, new BigDecimal("100000.50").compareTo(parsed.get("last").decimalValue()));
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformEmptyMap() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(Map.of());

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertEquals("{}", exchange.getMessage().getBody(String.class));
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformMapWithNestedDto() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(Map.of("ticker", ticker()));

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertTrue(parsed.isObject());
        Assertions.assertEquals(0, new BigDecimal("100000.50").compareTo(parsed.get("ticker").get("last").decimalValue()));
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformPlainValueList() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(List.of("BTC", "ETH"));

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertTrue(parsed.isArray());
        Assertions.assertEquals("BTC", parsed.get(0).asText());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformEmptyList() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(List.of());

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertEquals("[]", exchange.getMessage().getBody(String.class));
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformMixedCollection() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(List.of(ticker(), "BTC", 42));

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertTrue(parsed.isArray());
        Assertions.assertEquals(3, parsed.size());
        Assertions.assertEquals("BTC", parsed.get(1).asText());
        Assertions.assertEquals(42, parsed.get(2).asInt());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPreserveContentTypeOnPassThrough() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody("already text");
        exchange.getMessage().setHeader(Exchange.CONTENT_TYPE, "text/plain");

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertEquals("already text", exchange.getMessage().getBody());
        Assertions.assertEquals("text/plain", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldFailOnUnserializableBody() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        Map<String, Object> cyclic = new HashMap<>();
        cyclic.put("self", cyclic);
        exchange.getMessage().setBody(cyclic);

        Assertions.assertThrows(JacksonException.class,
                () -> transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME)));
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughString() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        String json = "{\"last\": 100000.50}";
        exchange.getMessage().setBody(json);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertSame(json, exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughBytes() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        byte[] bytes = "{\"last\": 100000.50}".getBytes(StandardCharsets.UTF_8);
        exchange.getMessage().setBody(bytes);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertSame(bytes, exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughNullBody() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(null);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertNull(exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughOtherBodyTypes() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(42L);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertEquals(42L, exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLookupDataType() throws Exception {
        Transformer transformer = camelContext.getTransformerRegistry()
                .resolveTransformer(new TransformerKey(DataType.ANY, new DataType(TRANSFORMER_NAME)));
        Assertions.assertInstanceOf(XChangeJsonDataTypeTransformer.class, transformer);
    }
}
