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
package org.apache.camel.component.aws2.sqs.transform;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.spi.TransformerKey;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.MessageAttributeValue;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchResponse;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchResultEntry;
import software.amazon.awssdk.services.sqs.model.SendMessageResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class AWS2SQSJsonDataTypeTransformerTest {

    private static final String TRANSFORMER_NAME = "aws2-sqs:application-json";

    private final DefaultCamelContext camelContext = new DefaultCamelContext();

    private final AWS2SQSJsonDataTypeTransformer transformer = new AWS2SQSJsonDataTypeTransformer();

    private Exchange transform(Object body) {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(body);
        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));
        return exchange;
    }

    @Test
    void shouldTransformSendMessageResponse() throws Exception {
        SendMessageResponse response = SendMessageResponse.builder()
                .messageId("msg-1")
                .md5OfMessageBody("md5-1")
                .sequenceNumber("seq-1")
                .build();

        Exchange exchange = transform(response);

        assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals("msg-1", json.getString("MessageId"));
        assertEquals("md5-1", json.getString("MD5OfMessageBody"));
        assertEquals("seq-1", json.getString("SequenceNumber"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformListOfMessages() throws Exception {
        List<Message> messages = List.of(
                Message.builder().messageId("m-1").receiptHandle("rh-1").md5OfBody("md5-1").body("hello").build(),
                Message.builder().messageId("m-2").receiptHandle("rh-2").md5OfBody("md5-2").body("world").build());

        Exchange exchange = transform(messages);

        assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonArray json = (JsonArray) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(2, json.size());
        assertEquals("m-1", json.getJsonObject(0).getString("MessageId"));
        assertEquals("rh-1", json.getJsonObject(0).getString("ReceiptHandle"));
        assertEquals("hello", json.getJsonObject(0).getString("Body"));
        assertEquals("m-2", json.getJsonObject(1).getString("MessageId"));
        assertEquals("world", json.getJsonObject(1).getString("Body"));
        // the SDK leaves Attributes and MessageAttributes unset: auto-construct maps are omitted
        assertFalse(json.getJsonObject(0).containsKey("Attributes"));
        assertFalse(json.getJsonObject(0).containsKey("MessageAttributes"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformSendMessageBatchResponse() throws Exception {
        SendMessageBatchResponse response = SendMessageBatchResponse.builder()
                .successful(List.of(SendMessageBatchResultEntry.builder()
                        .id("1").messageId("m-1").md5OfMessageBody("md5-1").build()))
                .failed(List.of())
                .build();

        Exchange exchange = transform(response);

        assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        JsonArray successful = json.getJsonArray("Successful");
        assertEquals(1, successful.size());
        assertEquals("1", successful.getJsonObject(0).getString("Id"));
        assertEquals("m-1", successful.getJsonObject(0).getString("MessageId"));
        // Failed is set to an empty list, not left unset: it is written as []
        assertEquals(0, json.getJsonArray("Failed").size());
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldSerializeBinaryMessageAttributesAsBase64() throws Exception {
        Message message = Message.builder()
                .messageId("m-1")
                .messageAttributes(Map.of("bin", MessageAttributeValue.builder()
                        .dataType("Binary")
                        .binaryValue(SdkBytes.fromUtf8String("abc"))
                        .build()))
                .build();

        Exchange exchange = transform(message);

        assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        JsonObject attribute = json.getJsonObject("MessageAttributes").getJsonObject("bin");
        assertEquals("Binary", attribute.getString("DataType"));
        assertEquals("YWJj", attribute.getString("BinaryValue"));
        assertFalse(attribute.containsKey("StringListValues"));
        assertFalse(attribute.containsKey("BinaryListValues"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughString() {
        String body = "hello";

        Exchange exchange = transform(body);

        assertSame(body, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughBytes() {
        byte[] bytes = "hello".getBytes(StandardCharsets.UTF_8);

        Exchange exchange = transform(bytes);

        assertSame(bytes, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughInputStream() {
        ByteArrayInputStream stream = new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8));

        Exchange exchange = transform(stream);

        assertSame(stream, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldKeepContentTypeOnPassThrough() {
        ByteArrayInputStream stream = new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8));
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setHeader(Exchange.CONTENT_TYPE, "text/plain");
        exchange.getMessage().setBody(stream);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        assertSame(stream, exchange.getMessage().getBody());
        assertEquals("text/plain", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughNullBody() {
        Exchange exchange = transform(null);

        assertNull(exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughOtherBody() {
        for (Object body : List.of(Map.of("key", "value"), 42)) {
            Exchange exchange = transform(body);

            assertSame(body, exchange.getMessage().getBody());
            assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
        }
    }

    @Test
    void shouldLookupDataTypeTransformer() {
        Transformer resolved = camelContext.getTransformerRegistry().resolveTransformer(new TransformerKey(TRANSFORMER_NAME));

        assertNotNull(resolved);
        assertEquals(AWS2SQSJsonDataTypeTransformer.class, resolved.getClass());
    }

    @Test
    void theBodyTypesSayTheBody() {
        BodyTypes bodyTypes = AWS2SQSJsonDataTypeTransformer.class.getAnnotation(BodyTypes.class);
        assertEquals(List.of(Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.LIST, Carrier.POJO),
                List.of(bodyTypes.transformerIn().value()));
        assertEquals(Carrier.TEXT, bodyTypes.transformerOut().value()[0]);
        assertEquals(String.class.getCanonicalName(), bodyTypes.transformerOut().javaType());
        assertEquals("json", bodyTypes.transformerOut().format());

        SendMessageResponse response = SendMessageResponse.builder().messageId("msg-1").build();
        List<Message> messages = List.of(Message.builder().messageId("m-1").body("hello").build());
        String text = "hello";
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        ByteArrayInputStream stream = new ByteArrayInputStream(bytes);
        Map<String, String> map = Map.of("key", "value");

        for (Object body : List.of(response, messages, text, bytes, stream, map)) {
            Exchange exchange = transform(body);
            if (body == text || body == bytes || body == stream || body == map) {
                assertSame(body, exchange.getMessage().getBody(), body.getClass().getName());
                assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
            } else {
                assertInstanceOf(String.class, exchange.getMessage().getBody(), body.getClass().getName());
                assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
            }
        }

        Exchange exchange = transform(null);
        assertNull(exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }
}
