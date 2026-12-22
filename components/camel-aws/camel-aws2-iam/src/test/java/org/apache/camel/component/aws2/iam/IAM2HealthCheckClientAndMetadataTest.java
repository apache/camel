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
package org.apache.camel.component.aws2.iam;

import org.apache.camel.CatalogCamelContext;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The producer health check with a custom IAM client, the error message when no client or credentials are configured,
 * and the label of the iamClient option.
 */
public class IAM2HealthCheckClientAndMetadataTest extends CamelTestSupport {

    @Test
    public void healthCheckUpWithCustomClientAndUnsupportedRegion() throws Exception {
        context.getRegistry().bind("myIamClient", new AmazonIAMClientMock());
        IAM2Endpoint endpoint = context.getEndpoint("aws2-iam://test?operation=listAccessKeys&iamClient=#myIamClient&region=l",
                IAM2Endpoint.class);
        endpoint.start();
        try {
            HealthCheck.Result result = new IAM2ProducerHealthCheck(endpoint, "test").call();

            assertEquals(HealthCheck.State.UP, result.getState(),
                    () -> "health check: " + result.getMessage().orElse(""));
        } finally {
            endpoint.stop();
        }
    }

    @Test
    public void healthCheckDownWithUnsupportedRegion() {
        IAM2Endpoint endpoint = context.getEndpoint("aws2-iam://test?operation=listAccessKeys&region=l&accessKey=k&secretKey=s",
                IAM2Endpoint.class);

        HealthCheck.Result result = new IAM2ProducerHealthCheck(endpoint, "test").call();

        assertEquals(HealthCheck.State.DOWN, result.getState());
        assertTrue(result.getMessage().orElse("").contains("region"));
    }

    @Test
    public void errorMessageNamesUseDefaultCredentialsProvider() {
        IAM2Component component = context.getComponent("aws2-iam", IAM2Component.class);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> component.createEndpoint("aws2-iam://test?useDefaultCredentialsProvider=false"));

        assertTrue(e.getMessage().startsWith("useDefaultCredentialsProvider is set to false"), e.getMessage());
    }

    @Test
    public void clientOptionIsAdvanced() throws Exception {
        String json = ((CatalogCamelContext) context).getComponentParameterJsonSchema("aws2-iam");
        JsonObject schema = (JsonObject) Jsoner.deserialize(json);
        for (String kind : new String[] { "componentProperties", "properties" }) {
            JsonObject options = schema.getMap(kind);
            JsonObject client = options.getMap("iamClient");
            assertEquals("advanced", client.getString("label"), kind);
            assertEquals("advanced", client.getString("group"), kind);
        }
    }
}
