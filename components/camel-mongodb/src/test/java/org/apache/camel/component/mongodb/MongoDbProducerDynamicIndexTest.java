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

import java.util.List;
import java.util.Map;

import com.mongodb.MongoClientSettings;
import com.mongodb.MongoNamespace;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Indexes;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.Exchange;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The producer creates the indexes of the collection of the CamelMongoDbCollection header once, and not on every
 * exchange.
 */
@SuppressWarnings("unchecked")
class MongoDbProducerDynamicIndexTest extends CamelTestSupport {

    private final MongoCollection<Document> one = mock(MongoCollection.class);
    private final MongoCollection<Document> two = mock(MongoCollection.class);
    private final MongoCollection<Document> oneOfOtherDb = mock(MongoCollection.class);

    private void send(Map<String, Object> headers) {
        template.requestBodyAndHeaders("direct:dynamic", "{\"a\": 1}", headers);
    }

    @Test
    void collectionIndexIsCreatedOncePerCollection() {
        send(Map.of(MongoDbConstants.COLLECTION, "one"));
        send(Map.of(MongoDbConstants.COLLECTION, "one"));
        send(Map.of(MongoDbConstants.COLLECTION, "two"));
        send(Map.of(MongoDbConstants.COLLECTION, "one", MongoDbConstants.DATABASE, "other"));

        verify(one, times(1)).createIndex(new Document("a", 1));
        verify(one, times(2)).insertOne(any());
        verify(two, times(1)).createIndex(new Document("a", 1));
        verify(oneOfOtherDb, times(1)).createIndex(new Document("a", 1));
    }

    @Test
    void eachIndexOfTheHeaderIsCreatedOnce() {
        Bson ascending = Indexes.ascending("b");
        Bson descending = Indexes.descending("b");
        send(Map.of(MongoDbConstants.COLLECTION, "one", MongoDbConstants.COLLECTION_INDEX, List.of(ascending)));
        // an equal index, and one on the same field that differs
        send(Map.of(MongoDbConstants.COLLECTION, "one",
                MongoDbConstants.COLLECTION_INDEX, List.of(Indexes.ascending("b"), descending)));

        verify(one, times(1)).createIndex(ascending);
        verify(one, times(1)).createIndex(descending);
    }

    @Test
    void anIndexThatFailedIsTriedAgain() {
        when(one.createIndex(any())).thenThrow(new IllegalStateException("simulated")).thenReturn("a_1");
        Map<String, Object> headers = Map.of(MongoDbConstants.COLLECTION, "one");

        assertThrows(CamelExecutionException.class, () -> send(headers));
        send(headers);
        send(headers);

        verify(one, times(2)).createIndex(new Document("a", 1));
    }

    @Test
    void collectionIndexIsParsedOnceWhenTheProducerStarts() throws Exception {
        MongoDbEndpoint endpoint
                = spy(context.getEndpoints().stream().filter(MongoDbEndpoint.class::isInstance).map(MongoDbEndpoint.class::cast)
                        .findFirst().orElseThrow());
        MongoDbProducer producer = new MongoDbProducer(endpoint);
        producer.start();
        try {
            for (String collection : List.of("one", "one", "two")) {
                Exchange exchange = endpoint.createExchange();
                exchange.getIn().setHeader(MongoDbConstants.COLLECTION, collection);
                exchange.getIn().setBody("{\"a\": 1}");
                producer.process(exchange);
            }
        } finally {
            producer.stop();
        }

        verify(endpoint, times(1)).createIndex();
        verify(one, times(1)).createIndex(new Document("a", 1));
        verify(two, times(1)).createIndex(new Document("a", 1));
    }

    @Test
    void theIndexesAreCreatedAgainAfterARestartOfTheRoute() throws Exception {
        send(Map.of(MongoDbConstants.COLLECTION, "one"));
        context.getRouteController().stopRoute("dynamic");
        context.getRouteController().startRoute("dynamic");
        send(Map.of(MongoDbConstants.COLLECTION, "one"));

        verify(one, times(2)).createIndex(new Document("a", 1));
    }

    private static void stub(MongoCollection<Document> collection, MongoDatabase database, String db, String name) {
        when(collection.getNamespace()).thenReturn(new MongoNamespace(db, name));
        when(collection.getCodecRegistry()).thenReturn(MongoClientSettings.getDefaultCodecRegistry());
        when(database.getCollection(eq(name), eq(Document.class))).thenReturn(collection);
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();

        MongoDatabase database = mock(MongoDatabase.class);
        MongoDatabase other = mock(MongoDatabase.class);
        MongoCollection<Document> collection = mock(MongoCollection.class);
        stub(collection, database, "test", "c");
        stub(one, database, "test", "one");
        stub(two, database, "test", "two");
        stub(oneOfOtherDb, other, "other", "one");

        MongoClient client = mock(MongoClient.class);
        when(client.getDatabase(anyString())).thenReturn(database);
        when(client.getDatabase(eq("other"))).thenReturn(other);

        context.getRegistry().bind("mongoClient", client);
        return context;
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:dynamic").routeId("dynamic")
                        .toF("mongodb:mongoClient?database=test&collection=c&operation=insert&dynamicity=true&collectionIndex=%s",
                                "RAW({\"a\": 1})");
            }
        };
    }
}
