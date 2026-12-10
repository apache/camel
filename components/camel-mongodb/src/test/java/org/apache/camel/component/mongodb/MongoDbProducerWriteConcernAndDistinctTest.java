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

import java.util.Date;
import java.util.List;
import java.util.UUID;

import com.mongodb.MongoClientSettings;
import com.mongodb.WriteConcern;
import com.mongodb.client.DistinctIterable;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoCursor;
import com.mongodb.client.MongoDatabase;
import org.apache.camel.CamelContext;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.bson.BsonBinary;
import org.bson.BsonDateTime;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.bson.BsonValue;
import org.bson.Document;
import org.bson.UuidRepresentation;
import org.bson.codecs.configuration.CodecRegistries;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The producer applies the writeConcern option only when it is set, to whichever collection the exchange uses, and
 * findDistinct reads fields of any type.
 */
class MongoDbProducerWriteConcernAndDistinctTest extends CamelTestSupport {

    private final MongoCollection<Document> collection = mock(MongoCollection.class);
    private final MongoCollection<Document> otherCollection = mock(MongoCollection.class);

    @Test
    void writeConcernOfTheClientIsKeptWhenTheOptionIsNotSet() {
        template.requestBody("direct:default", "{\"a\": 1}");

        verify(collection, never()).withWriteConcern(any());
        verify(collection).insertOne(any());
    }

    @Test
    void writeConcernOptionIsApplied() {
        template.requestBody("direct:majority", "{\"a\": 1}");

        verify(collection).withWriteConcern(WriteConcern.MAJORITY);
    }

    @Test
    void writeConcernOptionIsAppliedToTheCollectionOfTheHeader() {
        template.requestBodyAndHeader("direct:dynamic", "{\"a\": 1}", MongoDbConstants.COLLECTION, "other");

        verify(otherCollection).withWriteConcern(WriteConcern.MAJORITY);
        verify(otherCollection).insertOne(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void distinctReadsValuesOfAnyType() {
        MongoCursor<BsonValue> cursor = mock(MongoCursor.class);
        when(cursor.hasNext()).thenReturn(true, true, true, false);
        when(cursor.next()).thenReturn(new BsonInt32(5), new BsonDateTime(1000L), new BsonString("text"));
        doCallRealMethod().when(cursor).forEachRemaining(any());
        DistinctIterable<BsonValue> distinct = mock(DistinctIterable.class);
        when(distinct.iterator()).thenReturn(cursor);
        when(collection.distinct(eq("field"), eq(BsonValue.class))).thenReturn(distinct);

        Object result = template.requestBodyAndHeader("direct:distinct", null,
                MongoDbConstants.DISTINCT_QUERY_FIELD, "field");

        assertEquals(List.of(5, new Date(1000L), "text"), result);
    }

    /**
     * The values are decoded with the codecs of the collection, as its documents are: here a UUID with the standard
     * representation of the client, which the default codecs read as a Binary.
     */
    @Test
    @SuppressWarnings("unchecked")
    void distinctUsesTheCodecsOfTheCollection() {
        UUID uuid = UUID.randomUUID();
        when(collection.getCodecRegistry()).thenReturn(CodecRegistries.withUuidRepresentation(
                MongoClientSettings.getDefaultCodecRegistry(), UuidRepresentation.STANDARD));
        MongoCursor<BsonValue> cursor = mock(MongoCursor.class);
        when(cursor.hasNext()).thenReturn(true, false);
        when(cursor.next()).thenReturn(new BsonBinary(uuid, UuidRepresentation.STANDARD));
        doCallRealMethod().when(cursor).forEachRemaining(any());
        DistinctIterable<BsonValue> distinct = mock(DistinctIterable.class);
        when(distinct.iterator()).thenReturn(cursor);
        when(collection.distinct(eq("field"), eq(BsonValue.class))).thenReturn(distinct);

        Object result = template.requestBodyAndHeader("direct:distinct", null,
                MongoDbConstants.DISTINCT_QUERY_FIELD, "field");

        assertEquals(List.of(uuid), result);
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();

        when(collection.withWriteConcern(any())).thenReturn(collection);
        when(collection.getCodecRegistry()).thenReturn(MongoClientSettings.getDefaultCodecRegistry());
        when(otherCollection.withWriteConcern(any())).thenReturn(otherCollection);

        MongoDatabase database = mock(MongoDatabase.class);
        when(database.getCollection(eq("c"), eq(Document.class))).thenReturn(collection);
        when(database.getCollection(eq("other"), eq(Document.class))).thenReturn(otherCollection);

        MongoClient client = mock(MongoClient.class);
        when(client.getDatabase(anyString())).thenReturn(database);

        context.getRegistry().bind("mongoClient", client);
        return context;
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:default").to("mongodb:mongoClient?database=test&collection=c&operation=insert");
                from("direct:majority")
                        .to("mongodb:mongoClient?database=test&collection=c&operation=insert&writeConcern=MAJORITY");
                from("direct:dynamic").to(
                        "mongodb:mongoClient?database=test&collection=c&operation=insert&writeConcern=MAJORITY&dynamicity=true");
                from("direct:distinct").to("mongodb:mongoClient?database=test&collection=c&operation=findDistinct");
            }
        };
    }
}
