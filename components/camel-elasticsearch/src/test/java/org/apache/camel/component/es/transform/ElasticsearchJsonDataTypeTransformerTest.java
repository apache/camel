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
package org.apache.camel.component.es.transform;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import co.elastic.clients.elasticsearch._types.Result;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.GetResponse;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.elasticsearch.core.bulk.OperationType;
import co.elastic.clients.elasticsearch.core.search.HitsMetadata;
import co.elastic.clients.elasticsearch.core.search.TotalHitsRelation;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.spi.TransformerKey;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class ElasticsearchJsonDataTypeTransformerTest {

    private static final String TRANSFORMER_NAME = "elasticsearch:application-json";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final DefaultCamelContext camelContext = new DefaultCamelContext();

    private final ElasticsearchJsonDataTypeTransformer transformer = new ElasticsearchJsonDataTypeTransformer();

    @Test
    void shouldTransformSearchResponse() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        SearchResponse<Map> response = SearchResponse.of(b -> b
                .took(5)
                .timedOut(false)
                .shards(s -> s.total(1).successful(1).failed(0))
                .hits(h -> h
                        .total(t -> t.value(1).relation(TotalHitsRelation.Eq))
                        .hits(hit -> hit.index("test").id("1").source(Map.of("name", "Camel")))));
        exchange.getMessage().setBody(response);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonNode root = JSON.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals(5, root.get("took").asInt());
        Assertions.assertFalse(root.get("timed_out").asBoolean());
        Assertions.assertEquals("Camel", root.get("hits").get("hits").get(0).get("_source").get("name").asText());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformHitsMetadata() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        HitsMetadata<Map> hits = HitsMetadata.of(b -> b
                .total(t -> t.value(2).relation(TotalHitsRelation.Eq))
                .hits(hit -> hit.index("test").id("1").source(Map.of("name", "Alpha")))
                .hits(hit -> hit.index("test").id("2").source(Map.of("name", "Beta"))));
        exchange.getMessage().setBody(hits);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonNode root = JSON.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals(2, root.get("total").get("value").asInt());
        Assertions.assertEquals("Alpha", root.get("hits").get(0).get("_source").get("name").asText());
        Assertions.assertEquals("Beta", root.get("hits").get(1).get("_source").get("name").asText());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformGetResponse() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        GetResponse<Map> response = GetResponse.of(b -> b
                .index("test")
                .id("1")
                .found(true)
                .version(1L)
                .source(Map.of("name", "Camel", "version", 4)));
        exchange.getMessage().setBody(response);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonNode root = JSON.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals("1", root.get("_id").asText());
        Assertions.assertEquals("Camel", root.get("_source").get("name").asText());
        Assertions.assertTrue(root.get("found").asBoolean());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformBulkResponse() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        BulkResponse response = BulkResponse.of(b -> b
                .took(10)
                .errors(false)
                .items(i -> i.index("test").id("1").status(201).operationType(OperationType.Index)
                        .result(Result.Created.jsonValue())
                        .shards(s -> s.total(2).successful(1).failed(0))));
        exchange.getMessage().setBody(response);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonNode root = JSON.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals(10, root.get("took").asInt());
        Assertions.assertFalse(root.get("errors").asBoolean());
        Assertions.assertEquals("1", root.get("items").get(0).get("index").get("_id").asText());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformListOfJsonpSerializable() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        List<BulkResponseItem> items = List.of(
                BulkResponseItem.of(i -> i.index("test").id("1").status(201).operationType(OperationType.Index)
                        .result(Result.Created.jsonValue())
                        .shards(s -> s.total(2).successful(1).failed(0))),
                BulkResponseItem.of(i -> i.index("test").id("2").status(201).operationType(OperationType.Index)
                        .result(Result.Created.jsonValue())
                        .shards(s -> s.total(2).successful(1).failed(0))));
        exchange.getMessage().setBody(items);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonNode root = JSON.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertTrue(root.isArray());
        Assertions.assertEquals(2, root.size());
        Assertions.assertEquals("1", root.get(0).get("index").get("_id").asText());
        Assertions.assertEquals("2", root.get(1).get("index").get("_id").asText());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformIterable() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        List<BulkResponseItem> items = List.of(
                BulkResponseItem.of(i -> i.index("test").id("1").status(200).operationType(OperationType.Index)
                        .result(Result.Updated.jsonValue())
                        .shards(s -> s.total(2).successful(1).failed(0))));
        Iterable<BulkResponseItem> iterable = items::iterator;
        exchange.getMessage().setBody(iterable);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonNode root = JSON.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertTrue(root.isArray());
        Assertions.assertEquals(1, root.size());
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
    void shouldPassThroughJsonEnum() {
        Exchange exchange = new DefaultExchange(camelContext);
        Result result = Result.Deleted;
        exchange.getMessage().setBody(result);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertSame(result, exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughNonSerializableBody() {
        Exchange exchange = new DefaultExchange(camelContext);
        Boolean value = Boolean.TRUE;
        exchange.getMessage().setBody(value);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertSame(value, exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldSerializeMixedListWithNonJsonpSerializableElement() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        BulkResponseItem item = BulkResponseItem.of(i -> i.index("test").id("1").status(201).operationType(OperationType.Index)
                .result(Result.Created.jsonValue())
                .shards(s -> s.total(2).successful(1).failed(0)));
        // Mix a JsonpSerializable and a plain Java string; the string goes through Jackson's ObjectMapper
        List<Object> mixed = List.of(item, "plain-string");
        exchange.getMessage().setBody(mixed);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonNode root = JSON.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertTrue(root.isArray());
        Assertions.assertEquals(2, root.size());
        Assertions.assertEquals("1", root.get(0).get("index").get("_id").asText());
        Assertions.assertEquals("plain-string", root.get(1).asText());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLookupDataType() throws Exception {
        Transformer transformer = camelContext.getTransformerRegistry()
                .resolveTransformer(new TransformerKey(DataType.ANY, new DataType(TRANSFORMER_NAME)));
        Assertions.assertNotNull(transformer);
    }
}
