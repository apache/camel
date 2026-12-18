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
package org.apache.camel.component.telegram.transform;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.component.telegram.model.IncomingCallbackQuery;
import org.apache.camel.component.telegram.model.IncomingInlineQuery;
import org.apache.camel.component.telegram.model.IncomingMessage;
import org.apache.camel.component.telegram.model.MessageResult;
import org.apache.camel.component.telegram.model.MessageResultString;
import org.apache.camel.component.telegram.model.Update;
import org.apache.camel.component.telegram.model.payments.PreCheckoutQuery;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.spi.TransformerKey;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class TelegramJsonDataTypeTransformerTest {

    private static final String TRANSFORMER_NAME = "telegram:application-json";

    private static final ObjectMapper MAPPER = JsonMapper.builderWithJackson2Defaults().build();

    private static final String MESSAGE = """
            {
              "message_id": 425,
              "from": { "id": 1585844777, "is_bot": false, "first_name": "John", "username": "JohnDoe" },
              "chat": { "id": 1585844777, "first_name": "John", "type": "private" },
              "date": 1743080362,
              "text": "Hello Camel"
            }
            """;

    private final DefaultCamelContext camelContext = new DefaultCamelContext();

    private final TelegramJsonDataTypeTransformer transformer = new TelegramJsonDataTypeTransformer();

    @Test
    void shouldTransformIncomingMessage() {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(MAPPER.readValue(MESSAGE, IncomingMessage.class));

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonNode parsed = MAPPER.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals(425, parsed.get("message_id").asLong());
        Assertions.assertEquals(1743080362L, parsed.get("date").asLong());
        Assertions.assertEquals("Hello Camel", parsed.get("text").asString());
        Assertions.assertEquals(1585844777L, parsed.get("chat").get("id").asLong());
        Assertions.assertEquals("JohnDoe", parsed.get("from").get("username").asString());
        Assertions.assertEquals("John", parsed.get("from").get("first_name").asString());
        Assertions.assertFalse(parsed.get("from").get("is_bot").asBoolean());
        // a getter that does not match the name of its field does not add the value a second time
        Assertions.assertFalse(parsed.get("from").has("bot"));
        // the fields that are not set are left out
        Assertions.assertFalse(parsed.has("photo"));
        Assertions.assertFalse(parsed.has("caption"));
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldRoundTripIncomingMessage() {
        Exchange exchange = new DefaultExchange(camelContext);
        IncomingMessage message = MAPPER.readValue(MESSAGE, IncomingMessage.class);
        exchange.getMessage().setBody(message);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        IncomingMessage parsed = MAPPER.readValue(exchange.getMessage().getBody(String.class), IncomingMessage.class);
        Assertions.assertEquals(message.getMessageId(), parsed.getMessageId());
        Assertions.assertEquals(message.getDate(), parsed.getDate());
        Assertions.assertEquals(message.getText(), parsed.getText());
        Assertions.assertEquals(message.getChat().getId(), parsed.getChat().getId());
    }

    @Test
    void shouldTransformCallbackQuery() {
        Exchange exchange = new DefaultExchange(camelContext);
        IncomingCallbackQuery callbackQuery = MAPPER.readValue("""
                {
                  "id": "746025497253340930",
                  "from": { "id": 1585844777, "is_bot": false, "first_name": "John" },
                  "chat_instance": "-4383659244659329437",
                  "data": "test data"
                }
                """, IncomingCallbackQuery.class);
        exchange.getMessage().setBody(callbackQuery);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonNode parsed = MAPPER.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals("746025497253340930", parsed.get("id").asString());
        Assertions.assertEquals("-4383659244659329437", parsed.get("chat_instance").asString());
        Assertions.assertEquals("test data", parsed.get("data").asString());
        Assertions.assertEquals(1585844777L, parsed.get("from").get("id").asLong());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformInlineQuery() {
        Exchange exchange = new DefaultExchange(camelContext);
        IncomingInlineQuery inlineQuery = MAPPER.readValue("""
                {
                  "id": "1234",
                  "from": { "id": 1585844777, "is_bot": false, "first_name": "John" },
                  "query": "camel",
                  "offset": ""
                }
                """, IncomingInlineQuery.class);
        exchange.getMessage().setBody(inlineQuery);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonNode parsed = MAPPER.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals("1234", parsed.get("id").asString());
        Assertions.assertEquals("camel", parsed.get("query").asString());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformUpdate() {
        Exchange exchange = new DefaultExchange(camelContext);
        Update update = MAPPER.readValue("{\"update_id\": 375228826, \"message\": " + MESSAGE + "}", Update.class);
        exchange.getMessage().setBody(update);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonNode parsed = MAPPER.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals(375228826L, parsed.get("update_id").asLong());
        Assertions.assertEquals("Hello Camel", parsed.get("message").get("text").asString());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformUpdateWithTelegramFieldNamesOnly() {
        Exchange exchange = new DefaultExchange(camelContext);
        Update update = MAPPER.readValue("""
                {
                  "update_id": 219398823,
                  "inline_query": {
                    "id": "67",
                    "from": { "id": 1585844777, "is_bot": false, "first_name": "John" },
                    "query": "test"
                  }
                }
                """, Update.class);
        exchange.getMessage().setBody(update);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        JsonNode parsed = MAPPER.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals(2, parsed.size());
        Assertions.assertEquals(219398823L, parsed.get("update_id").asLong());
        Assertions.assertEquals("test", parsed.get("inline_query").get("query").asString());
        // the getIncomingInlineQuery() getter does not add the inline query a second time
        Assertions.assertFalse(parsed.has("incomingInlineQuery"));
    }

    @Test
    void shouldTransformPaymentModel() {
        Exchange exchange = new DefaultExchange(camelContext);
        PreCheckoutQuery preCheckoutQuery = MAPPER.readValue("""
                {
                  "id": "query-1",
                  "from": { "id": 1585844777, "is_bot": false, "first_name": "John" },
                  "currency": "XTR",
                  "total_amount": 50,
                  "invoice_payload": "order-42"
                }
                """, PreCheckoutQuery.class);
        exchange.getMessage().setBody(preCheckoutQuery);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonNode parsed = MAPPER.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals("query-1", parsed.get("id").asString());
        Assertions.assertEquals(50, parsed.get("total_amount").asInt());
        Assertions.assertEquals("order-42", parsed.get("invoice_payload").asString());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformMessageResultWithTheStructureOfTheModel() {
        Exchange exchange = new DefaultExchange(camelContext);
        MessageResult messageResult = MAPPER.readValue("{\"ok\": true, \"result\": " + MESSAGE + "}", MessageResult.class);
        exchange.getMessage().setBody(messageResult);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        // the sent message is in the message field of the model, and the boolean result is always written
        JsonNode parsed = MAPPER.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals(3, parsed.size());
        Assertions.assertTrue(parsed.get("ok").asBoolean());
        Assertions.assertFalse(parsed.get("result").asBoolean());
        Assertions.assertEquals(425, parsed.get("message").get("message_id").asLong());
        Assertions.assertEquals("Hello Camel", parsed.get("message").get("text").asString());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformMessageResultString() {
        Exchange exchange = new DefaultExchange(camelContext);
        MessageResultString messageResult
                = MAPPER.readValue("{\"ok\": true, \"result\": \"https://t.me/invoice/abc\"}", MessageResultString.class);
        exchange.getMessage().setBody(messageResult);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        // the result field of the subclass replaces the boolean result field of MessageResult
        JsonNode parsed = MAPPER.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals(2, parsed.size());
        Assertions.assertTrue(parsed.get("ok").asBoolean());
        Assertions.assertEquals("https://t.me/invoice/abc", parsed.get("result").asString());
    }

    @Test
    void shouldPassThroughString() {
        Exchange exchange = new DefaultExchange(camelContext);
        String json = "{\"text\": \"Hello Camel\"}";
        exchange.getMessage().setBody(json);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertSame(json, exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughBytes() {
        Exchange exchange = new DefaultExchange(camelContext);
        byte[] bytes = "{\"text\": \"Hello Camel\"}".getBytes(StandardCharsets.UTF_8);
        exchange.getMessage().setBody(bytes);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertSame(bytes, exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughNullBody() {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(null);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertNull(exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughOtherBody() {
        Exchange exchange = new DefaultExchange(camelContext);
        Map<String, String> body = Map.of("text", "Hello Camel");
        exchange.getMessage().setBody(body);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertSame(body, exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLookupDataType() throws Exception {
        Transformer transformer = camelContext.getTransformerRegistry()
                .resolveTransformer(new TransformerKey(DataType.ANY, new DataType(TRANSFORMER_NAME)));
        Assertions.assertInstanceOf(TelegramJsonDataTypeTransformer.class, transformer);
    }
}
