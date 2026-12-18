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
package org.apache.camel.component.couchdb.transform;

import java.nio.charset.StandardCharsets;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.ibm.cloud.cloudant.v1.model.Document;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.spi.TransformerKey;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class CouchDbJsonDataTypeTransformerTest {

    private static final String TRANSFORMER_NAME = "couchdb:application-json";

    private final DefaultCamelContext camelContext = new DefaultCamelContext();

    private final CouchDbJsonDataTypeTransformer transformer = new CouchDbJsonDataTypeTransformer();

    @Test
    void shouldTransformJsonObject() {
        Exchange exchange = new DefaultExchange(camelContext);
        JsonObject jsonObject = new JsonObject();
        jsonObject.addProperty("name", "Camel");
        jsonObject.addProperty("version", 4);
        exchange.getMessage().setBody(jsonObject);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonObject parsed = JsonParser.parseString(exchange.getMessage().getBody(String.class)).getAsJsonObject();
        Assertions.assertEquals("Camel", parsed.get("name").getAsString());
        Assertions.assertEquals(4, parsed.get("version").getAsInt());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformJsonArray() {
        Exchange exchange = new DefaultExchange(camelContext);
        JsonArray jsonArray = new JsonArray();
        JsonObject first = new JsonObject();
        first.addProperty("name", "Alpha");
        JsonObject second = new JsonObject();
        second.addProperty("name", "Beta");
        jsonArray.add(first);
        jsonArray.add(second);
        exchange.getMessage().setBody(jsonArray);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonArray parsed = JsonParser.parseString(exchange.getMessage().getBody(String.class)).getAsJsonArray();
        Assertions.assertEquals(2, parsed.size());
        Assertions.assertEquals("Alpha", parsed.get(0).getAsJsonObject().get("name").getAsString());
        Assertions.assertEquals("Beta", parsed.get(1).getAsJsonObject().get("name").getAsString());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformNestedJsonObject() {
        Exchange exchange = new DefaultExchange(camelContext);
        JsonObject nested = new JsonObject();
        nested.addProperty("city", "Berlin");
        JsonObject jsonObject = new JsonObject();
        jsonObject.addProperty("name", "Camel");
        jsonObject.add("address", nested);
        exchange.getMessage().setBody(jsonObject);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonObject parsed = JsonParser.parseString(exchange.getMessage().getBody(String.class)).getAsJsonObject();
        Assertions.assertEquals("Camel", parsed.get("name").getAsString());
        Assertions.assertEquals("Berlin", parsed.get("address").getAsJsonObject().get("city").getAsString());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformCloudantDocument() {
        Exchange exchange = new DefaultExchange(camelContext);
        Document document = new Document.Builder()
                .id("doc1")
                .rev("1-abc")
                .add("name", "Camel")
                .build();
        exchange.getMessage().setBody(document);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonObject parsed = JsonParser.parseString(exchange.getMessage().getBody(String.class)).getAsJsonObject();
        Assertions.assertEquals("doc1", parsed.get("_id").getAsString());
        Assertions.assertEquals("1-abc", parsed.get("_rev").getAsString());
        Assertions.assertEquals("Camel", parsed.get("name").getAsString());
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
    void shouldLookupDataType() {
        Transformer transformer = camelContext.getTransformerRegistry()
                .resolveTransformer(new TransformerKey(DataType.ANY, new DataType(TRANSFORMER_NAME)));
        Assertions.assertNotNull(transformer);
    }
}
