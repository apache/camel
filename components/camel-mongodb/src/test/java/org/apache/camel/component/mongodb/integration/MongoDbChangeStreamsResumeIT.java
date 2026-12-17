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
package org.apache.camel.component.mongodb.integration;

import java.util.concurrent.TimeUnit;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.CreateCollectionOptions;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.resume.Resumable;
import org.apache.camel.support.processor.state.MemoryStateRepository;
import org.apache.camel.test.infra.core.annotations.RouteFixture;
import org.apache.camel.test.infra.core.api.ConfigurableRoute;
import org.bson.BsonDocument;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

public class MongoDbChangeStreamsResumeIT extends AbstractMongoDbITSupport implements ConfigurableRoute {

    private final MemoryStateRepository resumeTokenRepository = new MemoryStateRepository();
    private static final String ROUTE_ID = "resumeChangeStreamConsumer";
    private MongoCollection<Document> mongoCollection;

    @AfterEach
    @Override
    protected void doPostSetup() {
        super.doPostSetup();

        mongoCollection = db.getCollection(AbstractMongoDbITSupport.testCollectionName, Document.class);
        mongoCollection.drop();

        CreateCollectionOptions collectionOptions = new CreateCollectionOptions();
        db.createCollection(AbstractMongoDbITSupport.testCollectionName, collectionOptions);
        mongoCollection = db.getCollection(AbstractMongoDbITSupport.testCollectionName, Document.class);
    }

    @Test
    public void shouldResumeAfterRestartFromStoredResumeToken() throws Exception {
        mongoCollection = db.getCollection(AbstractMongoDbITSupport.testCollectionName, Document.class);
        resumeTokenRepository.start();

        MockEndpoint mock = contextExtension.getMockEndpoint("mock:test");
        mock.expectedMessageCount(2);

        String key = ROUTE_ID + '/' + AbstractMongoDbITSupport.testCollectionName;

        context.getRouteController().startRoute(ROUTE_ID);

        mongoCollection.insertOne(new Document("increasing", 0).append("string", "value0"));
        mongoCollection.insertOne(new Document("increasing", 1).append("string", "value1"));

        mock.assertIsSatisfied();
        // the consumer stores the resume token of an event once its exchange completed, which is after the mock received
        // it: stopping the route before fails the exchange in flight, and the event is consumed again on restart.
        // The stored token may also be past the event, as the consumer stores the post batch resume token too
        Resumable lastResumable = mock.getExchanges().get(1).getIn().getHeader(Exchange.OFFSET, Resumable.class);
        String lastData = tokenData(String.valueOf(lastResumable.getLastOffset().getValue()));
        await().atMost(30, TimeUnit.SECONDS).until(() -> {
            String stored = resumeTokenRepository.getState(key);
            return stored != null && tokenData(stored).compareTo(lastData) >= 0;
        });
        context.getRouteController().stopRoute(ROUTE_ID);

        String storedToken = resumeTokenRepository.getState(key);
        assertNotNull(storedToken);

        // Insert while the route is stopped. The resume token should make these consumable on restart.
        mongoCollection.insertOne(new Document("increasing", 2).append("string", "value2"));
        mongoCollection.insertOne(new Document("increasing", 3).append("string", "value3"));

        mock.reset();
        mock.expectedMessageCount(2);

        context.getRouteController().startRoute(ROUTE_ID);
        mock.assertIsSatisfied();
        context.getRouteController().stopRoute(ROUTE_ID);

        assertEquals("value2", mock.getExchanges().get(0).getIn().getBody(Document.class).getString("string"));
        assertEquals("value3", mock.getExchanges().get(1).getIn().getBody(Document.class).getString("string"));
    }

    private static String tokenData(String resumeToken) {
        return BsonDocument.parse(resumeToken).getString("_data").getValue();
    }

    @RouteFixture
    @Override
    public void createRouteBuilder(CamelContext context) throws Exception {
        context.getRegistry().bind("changeStreamTokenRepo", resumeTokenRepository);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("mongodb:myDb?consumerType=changeStreams&database={{mongodb.testDb}}"
                     + "&collection={{mongodb.testCollection}}&changeStreamTokenRepository=#changeStreamTokenRepo")
                        .id(ROUTE_ID)
                        .autoStartup(false)
                        .to("mock:test");
            }
        });
    }
}
