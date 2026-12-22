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
package org.apache.camel.component.mongodb.gridfs;

import com.mongodb.ReadPreference;
import com.mongodb.WriteConcern;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.gridfs.model.GridFSFile;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The endpoint against a mocked MongoClient: the writeConcern and readPreference options apply to the database of the
 * bucket, and the endpoint does not close the client of the registry.
 */
class GridFsEndpointTest {

    private final MongoClient client = mock(MongoClient.class);
    private final MongoDatabase database = mock(MongoDatabase.class, RETURNS_DEEP_STUBS);
    private CamelContext context;

    @BeforeEach
    void setUp() {
        when(client.getDatabase("test")).thenReturn(database);
        context = new DefaultCamelContext();
        context.getRegistry().bind("myClient", client);
        context.start();
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    @Test
    void writeConcernAppliesToTheDatabaseOfTheBucket() throws Exception {
        MongoDatabase withWriteConcern = mock(MongoDatabase.class, RETURNS_DEEP_STUBS);
        when(database.withWriteConcern(WriteConcern.MAJORITY)).thenReturn(withWriteConcern);

        GridFsEndpoint endpoint
                = context.getEndpoint("mongodb-gridfs:myClient?database=test&writeConcern=MAJORITY", GridFsEndpoint.class);
        endpoint.createProducer();

        assertSame(withWriteConcern, endpoint.getDB());
        verify(withWriteConcern, atLeastOnce()).getCollection("fs.files", GridFSFile.class);
    }

    @Test
    void readPreferenceAppliesToTheDatabaseOfTheBucket() throws Exception {
        MongoDatabase withReadPreference = mock(MongoDatabase.class, RETURNS_DEEP_STUBS);
        when(database.withReadPreference(ReadPreference.secondary())).thenReturn(withReadPreference);

        GridFsEndpoint endpoint = context.getEndpoint(
                "mongodb-gridfs:myClient?database=test&bucket=reports&readPreference=secondary", GridFsEndpoint.class);
        endpoint.createProducer();

        assertSame(withReadPreference, endpoint.getDB());
        verify(withReadPreference, atLeastOnce()).getCollection("reports.files", GridFSFile.class);
    }

    @Test
    void endpointDoesNotCloseTheClientOfTheRegistry() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to("mongodb-gridfs:myClient?database=test");
            }
        });

        // shutting down the context shuts down the endpoint
        context.shutdown();

        verify(client, never()).close();
    }
}
