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

import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MongoDbEndpointCreateIndexTest {

    @Test
    void invalidCollectionIndexFailsWithMongoDbException() {
        MongoDbEndpoint endpoint = new MongoDbEndpoint("mongodb:test", new MongoDbComponent());
        endpoint.setCollectionIndex("not json");

        assertThrows(CamelMongoDbException.class, endpoint::createIndex);
    }

    @Test
    void indexesKeepTheOrderOfTheJsonObject() {
        MongoDbEndpoint endpoint = new MongoDbEndpoint("mongodb:test", new MongoDbComponent());
        // a HashMap iterates "a" before "b", whatever the order of the JSON object
        endpoint.setCollectionIndex("{\"b\": 1, \"a\": -1}");

        List<Bson> indexes = endpoint.createIndex();

        assertEquals(List.of(new Document("b", 1), new Document("a", -1)), indexes);
    }
}
