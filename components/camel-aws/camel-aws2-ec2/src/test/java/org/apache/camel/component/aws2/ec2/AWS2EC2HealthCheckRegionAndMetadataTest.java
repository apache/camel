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
package org.apache.camel.component.aws2.ec2;

import org.apache.camel.BindToRegistry;
import org.apache.camel.CatalogCamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.ec2.model.DescribeInstancesResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The producer health check without the region option, the operation from the header alone, and the label of the
 * amazonEc2Client option.
 */
public class AWS2EC2HealthCheckRegionAndMetadataTest extends CamelTestSupport {

    @BindToRegistry("amazonEc2Client")
    AmazonEC2ClientMock clientMock = new AmazonEC2ClientMock();

    @Test
    public void healthCheckUpWithoutRegion() {
        AWS2EC2Endpoint endpoint = context.getEndpoint("aws2-ec2://test?operation=describeInstances",
                AWS2EC2Endpoint.class);

        HealthCheck.Result result = new AWS2EC2ProducerHealthCheck(endpoint, "test").call();

        assertEquals(HealthCheck.State.UP, result.getState(), () -> "health check: " + result.getMessage().orElse(""));
    }

    @Test
    public void healthCheckUpWithClientAndUnsupportedRegion() {
        AWS2EC2Endpoint endpoint = context.getEndpoint("aws2-ec2://client?operation=describeInstances&region=nowhere",
                AWS2EC2Endpoint.class);

        HealthCheck.Result result = new AWS2EC2ProducerHealthCheck(endpoint, "test").call();

        assertEquals(HealthCheck.State.UP, result.getState(), () -> "health check: " + result.getMessage().orElse(""));
    }

    @Test
    public void healthCheckDownWithUnsupportedRegion() {
        AWS2EC2Endpoint endpoint = context.getEndpoint("aws2-ec2://test?operation=describeInstances&region=nowhere",
                AWS2EC2Endpoint.class);
        // without a client, the client would be built for the region
        endpoint.getConfiguration().setAmazonEc2Client(null);

        HealthCheck.Result result = new AWS2EC2ProducerHealthCheck(endpoint, "test").call();

        assertEquals(HealthCheck.State.DOWN, result.getState());
        assertTrue(result.getMessage().orElse("").contains("region"));
    }

    @Test
    public void operationOptionIsNotRequired() throws Exception {
        JsonObject properties = schema().getMap("properties");
        JsonObject operation = properties.getMap("operation");
        assertFalse(operation.getBoolean("required"), "operation must not be required, the header can replace it");
    }

    @Test
    public void operationFromHeaderOnly() {
        Exchange exchange = template.request("aws2-ec2://test",
                e -> e.getIn().setHeader(AWS2EC2Constants.OPERATION, AWS2EC2Operations.describeInstances));

        assertInstanceOf(DescribeInstancesResponse.class, exchange.getMessage().getBody());
    }

    @Test
    public void clientOptionIsAdvanced() throws Exception {
        JsonObject schema = schema();
        for (String kind : new String[] { "componentProperties", "properties" }) {
            JsonObject options = schema.getMap(kind);
            JsonObject client = options.getMap("amazonEc2Client");
            assertEquals("producer,advanced", client.getString("label"), kind);
            assertEquals("producer (advanced)", client.getString("group"), kind);
        }
    }

    private JsonObject schema() throws Exception {
        String json = ((CatalogCamelContext) context).getComponentParameterJsonSchema("aws2-ec2");
        return (JsonObject) Jsoner.deserialize(json);
    }
}
