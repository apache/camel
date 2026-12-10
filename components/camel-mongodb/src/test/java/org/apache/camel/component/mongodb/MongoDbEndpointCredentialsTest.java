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

import com.mongodb.MongoClientSettings;
import com.mongodb.MongoCredential;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * The username and password of an endpoint with hosts reach the driver as they are, whatever characters they hold.
 */
class MongoDbEndpointCredentialsTest {

    @Test
    void usernameAndPasswordWithReservedCharactersAreKept() {
        MongoDbEndpoint endpoint = new MongoDbEndpoint("mongodb:test", new MongoDbComponent());
        endpoint.setHosts("localhost:27017");
        endpoint.setUsername("us@er:name/1");
        endpoint.setPassword("p@ss:w/o%rd ?+#");

        MongoClientSettings settings = endpoint.createMongoClientSettings();

        MongoCredential credential = settings.getCredential();
        assertNotNull(credential);
        assertEquals("us@er:name/1", credential.getUserName());
        assertArrayEquals("p@ss:w/o%rd ?+#".toCharArray(), credential.getPassword());
    }
}
