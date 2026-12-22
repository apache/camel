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
package org.apache.camel.component.aws2.mq;

import java.util.Map;

import org.apache.camel.BindToRegistry;
import org.apache.camel.CatalogCamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.mq.model.ListBrokersResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * The operation can come from the CamelAwsMQOperation header alone, and every header names the operations that use it
 * in its label.
 */
public class MQ2OperationHeaderMetadataTest extends CamelTestSupport {

    @BindToRegistry("amazonMqClient")
    AmazonMQClientMock clientMock = new AmazonMQClientMock();

    @Test
    void operationOptionIsNotRequired() throws Exception {
        JsonObject properties = schema().getMap("properties");
        JsonObject operation = properties.getMap("operation");
        assertFalse(operation.getBoolean("required"), "operation must not be required, the header can replace it");
    }

    @Test
    void operationFromHeaderOnly() {
        Exchange exchange = template.request("aws2-mq://test?amazonMqClient=#amazonMqClient",
                e -> e.getIn().setHeader(MQ2Constants.OPERATION, MQ2Operations.listBrokers));

        assertInstanceOf(ListBrokersResponse.class, exchange.getMessage().getBody());
    }

    @Test
    void everyHeaderHasTheOperationsAsLabel() throws Exception {
        Map<String, String> expected = Map.ofEntries(
                Map.entry(MQ2Constants.OPERATION, "all"),
                Map.entry(MQ2Constants.MAX_RESULTS, "listBrokers"),
                Map.entry(MQ2Constants.BROKER_NAME, "createBroker"),
                Map.entry(MQ2Constants.BROKER_ENGINE, "createBroker"),
                Map.entry(MQ2Constants.BROKER_ENGINE_VERSION, "createBroker"),
                Map.entry(MQ2Constants.BROKER_ID, "createBroker deleteBroker rebootBroker updateBroker describeBroker"),
                Map.entry(MQ2Constants.CONFIGURATION_ID, "updateBroker"),
                Map.entry(MQ2Constants.BROKER_DEPLOYMENT_MODE, "createBroker"),
                Map.entry(MQ2Constants.BROKER_INSTANCE_TYPE, "createBroker"),
                Map.entry(MQ2Constants.BROKER_USERS, "createBroker"),
                Map.entry(MQ2Constants.BROKER_PUBLICLY_ACCESSIBLE, "createBroker"),
                Map.entry(MQ2Constants.NEXT_TOKEN, "listBrokers"),
                Map.entry(MQ2Constants.IS_TRUNCATED, "listBrokers"),
                Map.entry(MQ2Constants.BROKER_ARN, "createBroker describeBroker"),
                Map.entry(MQ2Constants.BROKER_STATE, "describeBroker"));

        JsonObject headers = schema().getMap("headers");
        assertEquals(expected.keySet(), headers.keySet());
        for (Map.Entry<String, String> entry : expected.entrySet()) {
            JsonObject header = headers.getMap(entry.getKey());
            assertEquals(entry.getValue(), header.getString("label"), entry.getKey());
        }
    }

    private JsonObject schema() throws Exception {
        String json = ((CatalogCamelContext) context).getComponentParameterJsonSchema("aws2-mq");
        return (JsonObject) Jsoner.deserialize(json);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // no routes, the tests send to the endpoint
            }
        };
    }
}
