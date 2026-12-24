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
package org.apache.camel.component.solr.transform;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.spi.TransformerKey;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.apache.solr.common.SolrInputDocument;
import org.apache.solr.common.util.NamedList;
import org.apache.solr.common.util.SimpleOrderedMap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SolrJsonDataTypeTransformerTest {

    private static final String TRANSFORMER_NAME = "solr:application-json";

    private static final Date CREATED = new Date(1768473000000L); // 2026-01-15T10:30:00Z

    private final DefaultCamelContext camelContext = new DefaultCamelContext();

    private final SolrJsonDataTypeTransformer transformer = new SolrJsonDataTypeTransformer();

    @Test
    void shouldTransformSolrDocument() throws Exception {
        SolrDocument document = new SolrDocument();
        document.setField("id", "book-1");
        document.setField("title", "Apache Camel in Action");
        document.setField("price", 39.95);
        document.setField("inStock", true);
        document.setField("copies", 12);
        document.setField("categories", List.of("integration", "java"));
        document.setField("created", CREATED);
        Exchange exchange = transform(document);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals("book-1", json.get("id"));
        assertEquals("Apache Camel in Action", json.get("title"));
        assertEquals(39.95, ((Number) json.get("price")).doubleValue());
        assertTrue((Boolean) json.get("inStock"));
        assertEquals(12, ((Number) json.get("copies")).intValue());
        assertEquals(List.of("integration", "java"), json.get("categories"));
        assertEquals("2026-01-15T10:30:00Z", json.get("created"));
        assertEquals(7, json.size());
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformSolrDocumentWithEmptyFields() {
        Exchange exchange = transform(new SolrDocument());

        assertEquals("{}", exchange.getMessage().getBody());
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformDatesAsIso8601() throws Exception {
        SolrDocument document = new SolrDocument();
        document.setField("utilDate", CREATED);
        // java.sql.Date and java.sql.Timestamp are Date subclasses whose toInstant() throws or differs
        document.setField("sqlDate", new java.sql.Date(1768473000000L));
        Timestamp timestamp = new Timestamp(1768473000000L);
        timestamp.setNanos(123456789);
        document.setField("timestamp", timestamp);
        document.setField("instant", Instant.parse("2026-02-20T14:45:30.123Z"));
        Exchange exchange = transform(document);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals("2026-01-15T10:30:00Z", json.get("utilDate"));
        assertEquals("2026-01-15T10:30:00Z", json.get("sqlDate"));
        assertEquals("2026-01-15T10:30:00.123456789Z", json.get("timestamp"));
        assertEquals("2026-02-20T14:45:30.123Z", json.get("instant"));
    }

    @Test
    void shouldTransformNullFieldValue() throws Exception {
        SolrDocument document = new SolrDocument();
        document.setField("id", "1");
        document.setField("empty", null);
        Exchange exchange = transform(document);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals("1", json.get("id"));
        assertTrue(json.containsKey("empty"));
        assertNull(json.get("empty"));
    }

    @Test
    void shouldTransformNestedNamedListWithNullKey() throws Exception {
        NamedList<Object> namedList = new NamedList<>();
        namedList.add(null, "unnamed");
        namedList.add("named", "value");
        SolrDocument document = new SolrDocument();
        document.setField("nested", namedList);
        Exchange exchange = transform(document);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        JsonObject nested = (JsonObject) json.get("nested");
        assertEquals("unnamed", nested.get("null"));
        assertEquals("value", nested.get("named"));
    }

    @Test
    void shouldTransformBinaryFieldAsBase64() throws Exception {
        byte[] bytes = { 0, 1, 2, (byte) 0xfe, (byte) 0xff };
        SolrDocument document = new SolrDocument();
        document.setField("signature", bytes);
        Exchange exchange = transform(document);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(Base64.getEncoder().encodeToString(bytes), json.get("signature"));
    }

    @Test
    void shouldTransformNestedValues() throws Exception {
        SolrDocument child = new SolrDocument();
        child.setField("name", "child");
        NamedList<Object> namedList = new NamedList<>();
        namedList.add("first", 1);
        namedList.add("second", "two");
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("key", "value");
        map.put("when", CREATED);

        SolrDocument document = new SolrDocument();
        document.setField("child", child);
        document.setField("namedList", namedList);
        document.setField("map", map);
        document.setField("dates", List.of(CREATED, Instant.parse("2026-02-20T14:45:30.123Z")));
        document.setField("counts", new int[] { 1, 2, 3 });
        document.setField("uri", URI.create("https://solr.apache.org/"));
        Exchange exchange = transform(document);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(Map.of("name", "child"), json.get("child"));
        JsonObject namedListJson = (JsonObject) json.get("namedList");
        assertEquals(1, ((Number) namedListJson.get("first")).intValue());
        assertEquals("two", namedListJson.get("second"));
        assertEquals(Map.of("key", "value", "when", "2026-01-15T10:30:00Z"), json.get("map"));
        assertEquals(List.of("2026-01-15T10:30:00Z", "2026-02-20T14:45:30.123Z"), json.get("dates"));
        JsonArray counts = (JsonArray) json.get("counts");
        assertEquals(List.of(1, 2, 3), counts.stream().map(value -> ((Number) value).intValue()).toList());
        assertEquals("https://solr.apache.org/", json.get("uri"));
    }

    @Test
    void shouldTransformSolrDocumentList() throws Exception {
        SolrDocumentList documentList = new SolrDocumentList();
        documentList.setNumFound(42);
        documentList.setStart(10);
        documentList.setMaxScore(1.5f);
        documentList.add(document("1", "First"));
        documentList.add(document("2", "Second"));
        Exchange exchange = transform(documentList);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(42L, ((Number) json.get("numFound")).longValue());
        assertEquals(10L, ((Number) json.get("start")).longValue());
        assertEquals(1.5, ((Number) json.get("maxScore")).doubleValue());
        assertTrue((Boolean) json.get("numFoundExact"));
        JsonArray docs = (JsonArray) json.get("docs");
        assertEquals(2, docs.size());
        assertEquals("1", ((JsonObject) docs.get(0)).get("id"));
        assertEquals("First", ((JsonObject) docs.get(0)).get("title"));
        assertEquals("2", ((JsonObject) docs.get(1)).get("id"));
        assertEquals("Second", ((JsonObject) docs.get(1)).get("title"));
        assertEquals(List.of("numFound", "start", "maxScore", "numFoundExact", "docs"), List.copyOf(json.keySet()));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformSolrDocumentListWithoutMaxScore() throws Exception {
        SolrDocumentList documentList = new SolrDocumentList();
        documentList.setNumFound(0);
        Exchange exchange = transform(documentList);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertTrue(json.containsKey("numFound"));
        assertTrue(json.containsKey("start"));
        assertTrue(json.containsKey("numFoundExact"));
        assertTrue(json.containsKey("docs"));
        assertFalse(json.containsKey("maxScore"));
        assertEquals(List.of(), json.get("docs"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformSolrDocumentListWithNullNumFoundExact() throws Exception {
        SolrDocumentList documentList = new SolrDocumentList();
        documentList.setNumFound(1);
        documentList.setNumFoundExact(null);
        documentList.add(document("1", "First"));
        Exchange exchange = transform(documentList);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertFalse(json.containsKey("numFoundExact"));
        assertFalse(json.containsKey("maxScore"));
        assertEquals(1, ((JsonArray) json.get("docs")).size());
    }

    @Test
    void shouldTransformQueryResponse() throws Exception {
        SolrDocumentList documentList = new SolrDocumentList();
        documentList.setNumFound(1);
        documentList.add(document("1", "First"));
        NamedList<Object> header = new NamedList<>();
        header.add("status", 0);
        header.add("QTime", 5);
        NamedList<Object> facetCounts = new NamedList<>();
        facetCounts.add("facet_fields", new NamedList<>());
        NamedList<Object> response = new NamedList<>();
        response.add("responseHeader", header);
        response.add("response", documentList);
        response.add("facet_counts", facetCounts);
        QueryResponse queryResponse = new QueryResponse(response);
        Exchange exchange = transform(queryResponse);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(1L, ((Number) json.get("numFound")).longValue());
        assertEquals(0L, ((Number) json.get("start")).longValue());
        assertTrue((Boolean) json.get("numFoundExact"));
        assertEquals(1, ((JsonArray) json.get("docs")).size());
        assertEquals("1", ((JsonObject) ((JsonArray) json.get("docs")).get(0)).get("id"));
        // only the document list: no responseHeader, facets or other parts of the response
        assertEquals(List.of("numFound", "start", "numFoundExact", "docs"), List.copyOf(json.keySet()));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLeaveQueryResponseWithoutResultsUnchanged() {
        NamedList<Object> header = new NamedList<>();
        header.add("status", 0);
        NamedList<Object> response = new NamedList<>();
        response.add("responseHeader", header);
        QueryResponse queryResponse = new QueryResponse(response);
        Exchange exchange = transform(queryResponse);

        assertSame(queryResponse, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformProducerNamedListResponse() throws Exception {
        // what the Solr producer returns for a SEARCH: a SimpleOrderedMap with responseHeader and response
        SolrDocumentList documentList = new SolrDocumentList();
        documentList.setNumFound(1);
        documentList.add(document("1", "First"));
        NamedList<Object> header = new NamedList<>();
        header.add("status", 0);
        SimpleOrderedMap<Object> response = new SimpleOrderedMap<>();
        response.add("responseHeader", header);
        response.add("response", documentList);
        Exchange exchange = transform(response);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(1L, ((Number) json.get("numFound")).longValue());
        assertEquals(1, ((JsonArray) json.get("docs")).size());
        assertEquals("First", ((JsonObject) ((JsonArray) json.get("docs")).get(0)).get("title"));
        assertEquals(List.of("numFound", "start", "numFoundExact", "docs"), List.copyOf(json.keySet()));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLeaveNamedListWithoutDocumentListUnchanged() {
        // what the Solr producer returns for a PING or an INSERT/DELETE: no response document list
        NamedList<Object> header = new NamedList<>();
        header.add("status", 0);
        SimpleOrderedMap<Object> response = new SimpleOrderedMap<>();
        response.add("responseHeader", header);
        response.add("status", "OK");
        Exchange exchange = transform(response);

        assertSame(response, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformListOfSolrDocumentsToArray() throws Exception {
        Exchange exchange = transform(List.of(document("1", "First"), document("2", "Second")));

        JsonArray json = (JsonArray) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(2, json.size());
        assertEquals("1", ((JsonObject) json.get(0)).get("id"));
        assertEquals("First", ((JsonObject) json.get(0)).get("title"));
        assertEquals("2", ((JsonObject) json.get(1)).get("id"));
        assertEquals("Second", ((JsonObject) json.get(1)).get("title"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLeaveSingleUseIterableUnconsumed() {
        // an Iterable that is not a Collection may only be walked once (a cursor, an SdkIterable that fetches pages):
        // the type check must not consume it
        Iterator<SolrDocument> iterator = List.of(document("1", "First"), document("2", "Second")).iterator();
        Iterable<SolrDocument> singleUse = () -> iterator;
        Exchange exchange = transform(singleUse);

        assertSame(singleUse, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
        assertTrue(iterator.hasNext());
    }

    @Test
    void shouldLeavePathUnchanged() {
        // a Path is an Iterable<Path> that iterates nothing: it must not become an empty JSON array
        Path path = Path.of("/");
        Exchange exchange = transform(path);

        assertSame(path, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformChildDocuments() throws Exception {
        SolrDocument parent = new SolrDocument();
        parent.setField("id", "parent");
        SolrDocument child = new SolrDocument();
        child.setField("id", "child-1");
        child.setField("name", "first");
        parent.addChildDocument(child);

        Exchange exchange = transform(parent);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals("parent", json.get("id"));
        JsonArray children = json.getJsonArray("_childDocuments_");
        assertEquals(1, children.size());
        assertEquals("child-1", children.getJsonObject(0).getString("id"));
        assertEquals("first", children.getJsonObject(0).getString("name"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldNotWriteChildDocumentsWhenThereAreNone() throws Exception {
        Exchange exchange = transform(document("1", "First"));

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertFalse(json.containsKey("_childDocuments_"));
    }

    @Test
    void shouldTransformEmptyListToEmptyArray() {
        Exchange exchange = transform(List.of());

        assertEquals("[]", exchange.getMessage().getBody());
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldEscapeSpecialCharacters() throws Exception {
        String title = "Says \"hi\" \\ back\nand Grüße 日本";
        SolrDocument document = new SolrDocument();
        document.setField("title", title);
        Exchange exchange = transform(document);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(title, json.get("title"));
    }

    @Test
    void shouldPassThroughString() {
        String body = "{\"id\":\"1\"}";
        Exchange exchange = transform(body);

        assertSame(body, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughBytes() {
        byte[] body = "{\"id\":\"1\"}".getBytes(StandardCharsets.UTF_8);
        Exchange exchange = transform(body);

        assertSame(body, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughNullBody() {
        Exchange exchange = transform(null);

        assertNull(exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLeaveListWithMixedElementsUnchanged() {
        List<Object> body = List.of(document("1", "First"), "not a document");
        Exchange exchange = transform(body);

        assertSame(body, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLeaveListOfStringsUnchanged() {
        List<String> body = List.of("1", "2");
        Exchange exchange = transform(body);

        assertSame(body, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLeaveSolrInputDocumentUnchanged() {
        // the body of an INSERT, not a search result
        SolrInputDocument body = new SolrInputDocument();
        body.setField("id", "1");
        Exchange exchange = transform(body);

        assertSame(body, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLeaveEmptySolrInputDocumentUnchanged() {
        // an empty SolrInputDocument is an Iterable with no elements, which must not become an empty JSON array
        SolrInputDocument body = new SolrInputDocument();
        Exchange exchange = transform(body);

        assertSame(body, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLeaveMapUnchanged() {
        Map<String, Object> body = Map.of("id", "1");
        Exchange exchange = transform(body);

        assertSame(body, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLeaveOtherBodyUnchanged() {
        Integer body = 42;
        Exchange exchange = transform(body);

        assertSame(body, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLookupDataType() {
        Transformer resolved = camelContext.getTransformerRegistry()
                .resolveTransformer(new TransformerKey(DataType.ANY, new DataType(TRANSFORMER_NAME)));
        assertNotNull(resolved);
        assertInstanceOf(SolrJsonDataTypeTransformer.class, resolved);
    }

    private Exchange transform(Object body) {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(body);
        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));
        return exchange;
    }

    private static SolrDocument document(String id, String title) {
        SolrDocument document = new SolrDocument();
        document.setField("id", id);
        document.setField("title", title);
        return document;
    }
}
