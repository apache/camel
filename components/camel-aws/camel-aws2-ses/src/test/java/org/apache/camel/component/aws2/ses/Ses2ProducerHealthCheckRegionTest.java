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
package org.apache.camel.component.aws2.ses;

import org.apache.camel.health.HealthCheck;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.ses.model.GetSendStatisticsResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The producer health check checks the region option against the regions of the AWS SDK only when the option is set and
 * Camel builds the client: with no region the SDK finds the region itself, and a custom client does not use the option.
 */
public class Ses2ProducerHealthCheckRegionTest extends CamelTestSupport {

    @Test
    public void healthCheckUpWithCustomClientAndNoRegion() throws Exception {
        assertHealthCheckUp("aws2-ses://from@example.com?amazonSESClient=#myClient");
    }

    @Test
    public void healthCheckUpWithCustomClientAndUnsupportedRegion() throws Exception {
        assertHealthCheckUp("aws2-ses://from@example.com?amazonSESClient=#myClient&region=l");
    }

    @Test
    public void healthCheckDownWithUnsupportedRegion() {
        Ses2Endpoint endpoint = context.getEndpoint(
                "aws2-ses://from@example.com?region=l&accessKey=k&secretKey=s", Ses2Endpoint.class);

        HealthCheck.Result result = new Ses2ProducerHealthCheck(endpoint, "test").call();

        assertEquals(HealthCheck.State.DOWN, result.getState());
        assertTrue(result.getMessage().orElse("").contains("region"));
    }

    private void assertHealthCheckUp(String uri) throws Exception {
        context.getRegistry().bind("myClient", new AmazonSESClientMock() {
            @Override
            public GetSendStatisticsResponse getSendStatistics() {
                return GetSendStatisticsResponse.builder().build();
            }
        });
        Ses2Endpoint endpoint = context.getEndpoint(uri, Ses2Endpoint.class);
        endpoint.start();
        try {
            HealthCheck.Result result = new Ses2ProducerHealthCheck(endpoint, "test").call();

            assertEquals(HealthCheck.State.UP, result.getState(),
                    () -> "health check: " + result.getMessage().orElse("") + " " + result.getError().orElse(null));
        } finally {
            endpoint.stop();
        }
    }
}
