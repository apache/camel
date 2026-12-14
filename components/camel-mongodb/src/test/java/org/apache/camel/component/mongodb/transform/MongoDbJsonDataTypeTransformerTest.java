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
package org.apache.camel.component.mongodb.transform;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.spi.TransformerKey;
import org.apache.camel.support.DefaultExchange;
import org.bson.BsonDocument;
import org.bson.Document;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class MongoDbJsonDataTypeTransformerTest {

    private static final String TRANSFORMER_NAME = "mongodb:application-json";

    private final DefaultCamelContext camelContext = new DefaultCamelContext();

    private final MongoDbJsonDataTypeTransformer transformer = new MongoDbJsonDataTypeTransformer();

    @Test
    void shouldTransformDocument() {
        Exchange exchange = new DefaultExchange(camelContext);
        Document document = new Document("name", "Camel").append("version", 4);
        exchange.getMessage().setBody(document);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        String json = exchange.getMessage().getBody(String.class);
        Assertions.assertTrue(json.contains("\"name\""));
        Assertions.assertTrue(json.contains("\"Camel\""));
        Assertions.assertTrue(json.contains("\"version\""));
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformBsonDocument() {
        Exchange exchange = new DefaultExchange(camelContext);
        BsonDocument bsonDocument = BsonDocument.parse("{\"name\": \"Camel\", \"active\": true}");
        exchange.getMessage().setBody(bsonDocument);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        String json = exchange.getMessage().getBody(String.class);
        Assertions.assertTrue(json.contains("\"name\""));
        Assertions.assertTrue(json.contains("\"Camel\""));
        Assertions.assertTrue(json.contains("\"active\""));
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformDocumentList() {
        Exchange exchange = new DefaultExchange(camelContext);
        List<Document> documents = List.of(
                new Document("name", "Alpha"),
                new Document("name", "Beta"));
        exchange.getMessage().setBody(documents);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        String json = exchange.getMessage().getBody(String.class);
        Assertions.assertTrue(json.startsWith("["));
        Assertions.assertTrue(json.endsWith("]"));
        Assertions.assertTrue(json.contains("\"Alpha\""));
        Assertions.assertTrue(json.contains("\"Beta\""));
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughString() {
        Exchange exchange = new DefaultExchange(camelContext);
        String json = "{\"name\": \"Camel\"}";
        exchange.getMessage().setBody(json);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertSame(json, exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughBytes() {
        Exchange exchange = new DefaultExchange(camelContext);
        byte[] bytes = "{\"name\": \"Camel\"}".getBytes(StandardCharsets.UTF_8);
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
    void shouldLookupDataType() throws Exception {
        Transformer transformer = camelContext.getTransformerRegistry()
                .resolveTransformer(new TransformerKey(DataType.ANY, new DataType(TRANSFORMER_NAME)));
        Assertions.assertNotNull(transformer);
    }
}
