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
package org.apache.camel.component.debezium.mongodb.integration;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoCollection;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.debezium.DebeziumConstants;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.test.infra.mongodb.services.MongoDBService;
import org.apache.camel.test.infra.mongodb.services.MongoDBServiceFactory;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

/**
 * A MongoDB without a login needs neither the option mongodbUser nor mongodbPassword (CAMEL-29147).
 */
class DebeziumMongodbWithoutLoginIT {

    @RegisterExtension
    static final MongoDBService SERVICE = MongoDBServiceFactory.createService();

    @TempDir
    Path dir;

    @Test
    void readsTheChanges() throws Exception {
        String url = SERVICE.getReplicaSetUrl() + "/?replicaSet=docker-rs&directConnection=true";
        String database = "db" + UUID.randomUUID().toString().replace("-", "");

        try (MongoClient client = MongoClients.create(url);
             CamelContext context = new DefaultCamelContext()) {
            MongoCollection<Document> orders = client.getDatabase(database).getCollection("orders");
            orders.insertOne(new Document("name", "before"));

            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    fromF("debezium-mongodb:orders?mongodbConnectionString=RAW(%s)&topicPrefix=shop&databaseIncludeList=%s"
                          + "&offsetStorageFileName=RAW(%s)", url, database, dir.resolve("offsets.dat"))
                            .to("mock:changes");
                }
            });
            MockEndpoint changes = context.getEndpoint("mock:changes", MockEndpoint.class);
            changes.expectedMessageCount(1);
            context.start();
            // the snapshot
            MockEndpoint.assertIsSatisfied(context, 60, TimeUnit.SECONDS);

            changes.reset();
            changes.expectedHeaderValuesReceivedInAnyOrder(DebeziumConstants.HEADER_OPERATION, List.of("c"));
            orders.insertOne(new Document("name", "after"));
            MockEndpoint.assertIsSatisfied(context, 60, TimeUnit.SECONDS);
        }
    }
}
