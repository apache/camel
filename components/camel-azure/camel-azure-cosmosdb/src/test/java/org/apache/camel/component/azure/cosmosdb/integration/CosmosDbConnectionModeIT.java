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
package org.apache.camel.component.azure.cosmosdb.integration;

import com.azure.cosmos.ConnectionMode;
import com.azure.cosmos.CosmosAsyncClient;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.azure.cosmosdb.CosmosDbComponent;
import org.apache.camel.component.azure.cosmosdb.CosmosDbConstants;
import org.apache.camel.component.azure.cosmosdb.CosmosDbTestUtils;
import org.apache.camel.test.infra.azure.cosmosdb.common.AzureCosmosDbProperties;
import org.apache.camel.test.infra.azure.cosmosdb.services.AzureCosmosDbService;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.commons.lang3.RandomStringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The component builds its own client, from the endpoint and the key of the account, in the gateway mode. Floci AZ
 * serves the gateway mode only: a client in the direct mode fails there on the addresses of the replicas.
 */
class CosmosDbConnectionModeIT extends CamelTestSupport {

    @RegisterExtension
    static AzureCosmosDbService service = CosmosDbTestUtils.createService();

    private final String databaseName = RandomStringUtils.secure().nextAlphabetic(10).toLowerCase();

    // the client of the checks; for Floci AZ, building it also has the SDK trust the certificate of the emulator, which
    // applies to the client that the component builds afterwards
    private CosmosAsyncClient client;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        client = CosmosDbTestUtils.createAsyncClient();

        CamelContext context = super.createCamelContext();
        CosmosDbComponent component = new CosmosDbComponent(context);
        component.init();
        component.getConfiguration().setDatabaseEndpoint(System.getProperty(AzureCosmosDbProperties.ENDPOINT));
        component.getConfiguration().setAccountKey(System.getProperty(AzureCosmosDbProperties.ACCESS_KEY));
        component.getConfiguration().setConnectionMode(ConnectionMode.GATEWAY);
        context.addComponent("azure-cosmosdb", component);
        return context;
    }

    @AfterEach
    void deleteDatabase() {
        client.getDatabase(databaseName).delete().onErrorComplete().block();
        client.close();
    }

    @Test
    void createsADatabaseThroughTheGateway() {
        template.sendBodyAndHeader("direct:createDatabase", null, CosmosDbConstants.DATABASE_NAME, databaseName);

        assertEquals(databaseName, client.getDatabase(databaseName).read().block().getProperties().getId());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:createDatabase").to("azure-cosmosdb://?operation=createDatabase");
            }
        };
    }
}
