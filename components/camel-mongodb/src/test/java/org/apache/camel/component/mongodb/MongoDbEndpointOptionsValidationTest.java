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

import com.mongodb.client.MongoClient;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * The consumer and producer options are validated when the endpoint creates its consumer or producer, before it
 * connects.
 */
class MongoDbEndpointOptionsValidationTest extends CamelTestSupport {

    private MongoDbEndpoint endpoint(String options) {
        context.getRegistry().bind("mongoClient", mock(MongoClient.class));
        return context.getEndpoint("mongodb:mongoClient?database=test&collection=c" + options, MongoDbEndpoint.class);
    }

    @Test
    void tailableConsumerNeedsTailTrackIncreasingField() {
        MongoDbEndpoint endpoint = endpoint("");

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> endpoint.createConsumer(exchange -> {
                }));
        assertTrue(e.getMessage().contains("tailTrackIncreasingField"), e.getMessage());
    }

    @Test
    void explicitTailableConsumerNeedsTailTrackIncreasingField() {
        MongoDbEndpoint endpoint = endpoint("&consumerType=tailable");

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> endpoint.createConsumer(exchange -> {
                }));
        assertTrue(e.getMessage().contains("tailTrackIncreasingField"), e.getMessage());
    }

    @Test
    void persistentTailTrackingNeedsPersistentId() {
        MongoDbEndpoint endpoint = endpoint("&tailTrackIncreasingField=increasing&persistentTailTracking=true");

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> endpoint.createConsumer(exchange -> {
                }));
        assertTrue(e.getMessage().contains("persistentId"), e.getMessage());
    }

    @Test
    void producerRejectsTheConsumerType() {
        MongoDbEndpoint endpoint = endpoint("&operation=findAll&consumerType=tailable");

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, endpoint::createProducer);
        assertTrue(e.getMessage().contains("consumerType"), e.getMessage());
    }
}
