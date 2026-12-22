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
package org.apache.camel.component.mongodb;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Stream;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.result.InsertOneResult;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.converter.stream.ByteArrayInputStreamCache;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.bson.BsonInvalidOperationException;
import org.bson.BsonObjectId;
import org.bson.Document;
import org.bson.json.JsonParseException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * An insert reads a text body (String, byte[] or stream) by its JSON: an object is one document, an array is a batch. A
 * save takes one document.
 */
class MongoDbProducerInsertBodyTest extends CamelTestSupport {

    private final MongoCollection<Document> collection = mock(MongoCollection.class);

    @Test
    void testInsertByteArrayBodyAsOneDocument() {
        template.requestBody("direct:insert", "{\"name\": \"order-1\", \"qty\": 2}".getBytes(StandardCharsets.UTF_8));

        ArgumentCaptor<Document> inserted = ArgumentCaptor.forClass(Document.class);
        verify(collection).insertOne(inserted.capture());
        assertEquals("order-1", inserted.getValue().getString("name"));
        assertEquals(2, inserted.getValue().getInteger("qty"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testInsertObjectArrayBodyAsBatch() {
        Object[] batch = { new Document("name", "a"), new Document("name", "b") };
        template.requestBody("direct:insert", batch);

        ArgumentCaptor<List<Document>> inserted = ArgumentCaptor.forClass(List.class);
        verify(collection).insertMany(inserted.capture());
        assertEquals(2, inserted.getValue().size());
        assertEquals("b", inserted.getValue().get(1).getString("name"));
    }

    static Stream<Object> jsonArrays() {
        String json = "[{\"_id\": 1, \"name\": \"a\"}, {\"_id\": 2, \"name\": \"b\", \"tags\": [\"x\"]}]\n";
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        return Stream.of(json, bytes, new ByteArrayInputStream(bytes),
                new ByteArrayInputStreamCache(new ByteArrayInputStream(bytes)));
    }

    @ParameterizedTest
    @MethodSource("jsonArrays")
    @SuppressWarnings("unchecked")
    void testInsertJsonArrayTextAsBatch(Object body) {
        Object oids = template.request("direct:insert", e -> e.getIn().setBody(body)).getMessage()
                .getHeader(MongoDbConstants.OID);

        ArgumentCaptor<List<Document>> inserted = ArgumentCaptor.forClass(List.class);
        verify(collection).insertMany(inserted.capture());
        // Java values, not BSON values, as for a single document
        assertEquals(List.of(new Document("_id", 1).append("name", "a"),
                new Document("_id", 2).append("name", "b").append("tags", List.of("x"))), inserted.getValue());
        assertEquals(List.of(1, 2), oids);
    }

    @Test
    void testInsertStreamBodyAsOneDocument() {
        template.requestBody("direct:insert",
                new ByteArrayInputStream("{\"name\": \"order-1\"}".getBytes(StandardCharsets.UTF_8)));

        verify(collection).insertOne(new Document("name", "order-1"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "[{\"name\": }]", "{\"name\": }" })
    void testInsertMalformedTextKeepsTheParseError(String body) {
        CamelMongoDbException e = assertFails("direct:insert", body);

        assertEquals("MongoDB operation = insert, Body is not conversible to type Document nor List<Document>",
                e.getMessage());
        assertInstanceOf(InvalidPayloadException.class, e.getCause());
        assertInstanceOf(JsonParseException.class, rootCause(e));
    }

    @Test
    void testInsertJsonArrayOfValuesFails() {
        assertInstanceOf(BsonInvalidOperationException.class, rootCause(assertFails("direct:insert", "[1, 2]")));
    }

    static Stream<Arguments> lists() {
        String json = "[{\"name\": \"a\"}]";
        return Stream.of(Arguments.of(json), Arguments.of(json.getBytes(StandardCharsets.UTF_8)),
                Arguments.of(List.of(new Document("name", "a"))),
                Arguments.of((Object) new Object[] { new Document("name", "a") }));
    }

    @ParameterizedTest
    @MethodSource("lists")
    void testSaveOfAListSaysToUseInsert(Object body) {
        assertEquals("MongoDB operation = save, save takes one document; use operation=insert for a list",
                assertFails("direct:save", body).getMessage());
    }

    @Test
    void testSaveByteArrayBody() {
        when(collection.insertOne(any())).thenReturn(InsertOneResult.acknowledged(new BsonObjectId()));
        template.requestBody("direct:save", "{\"name\": \"order-1\"}".getBytes(StandardCharsets.UTF_8));

        verify(collection).insertOne(new Document("name", "order-1"));
    }

    private CamelMongoDbException assertFails(String uri, Object body) {
        CamelExecutionException e = assertThrows(CamelExecutionException.class, () -> template.requestBody(uri, body));
        return assertInstanceOf(CamelMongoDbException.class, e.getCause());
    }

    private static Throwable rootCause(Throwable e) {
        return e.getCause() == null ? e : rootCause(e.getCause());
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        final CamelContext context = super.createCamelContext();

        when(collection.withWriteConcern(any())).thenReturn(collection);

        final MongoDatabase database = mock(MongoDatabase.class);
        when(database.getCollection(anyString(), eq(Document.class))).thenReturn(collection);

        final MongoClient client = mock(MongoClient.class);
        when(client.getDatabase(anyString())).thenReturn(database);
        when(client.listDatabaseNames()).thenReturn(mock(com.mongodb.client.MongoIterable.class));

        context.getRegistry().bind("mongoClient", client);
        return context;
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:insert")
                        .to("mongodb:mongoClient?database=test&collection=c&operation=insert&dynamicity=false");
                from("direct:save")
                        .to("mongodb:mongoClient?database=test&collection=c&operation=save&dynamicity=false");
            }
        };
    }
}
