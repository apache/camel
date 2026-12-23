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
package org.apache.camel.component.aws2.cw;

import org.apache.camel.health.HealthCheck;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.cloudwatch.model.ListDashboardsRequest;
import software.amazon.awssdk.services.cloudwatch.model.ListDashboardsResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The producer health check does not check the region option against the regions of the AWS SDK when a custom client is
 * used, as the region option is not used then.
 */
public class Cw2ProducerHealthCheckCustomClientTest extends CamelTestSupport {

    @Test
    public void healthCheckUpWithCustomClientAndUnsupportedRegion() throws Exception {
        context.getRegistry().bind("myClient", new CloudWatchClientMock() {
            @Override
            public ListDashboardsResponse listDashboards(ListDashboardsRequest request) {
                return ListDashboardsResponse.builder().build();
            }
        });
        Cw2Endpoint endpoint = context.getEndpoint("aws2-cw://test?amazonCwClient=#myClient&region=l", Cw2Endpoint.class);
        endpoint.start();
        try {
            HealthCheck.Result result = new Cw2ProducerHealthCheck(endpoint, "test").call();

            assertEquals(HealthCheck.State.UP, result.getState(),
                    () -> "health check: " + result.getMessage().orElse(""));
        } finally {
            endpoint.stop();
        }
    }

    @Test
    public void healthCheckDownWithUnsupportedRegion() {
        Cw2Endpoint endpoint = context.getEndpoint("aws2-cw://test?region=l&accessKey=k&secretKey=s", Cw2Endpoint.class);

        HealthCheck.Result result = new Cw2ProducerHealthCheck(endpoint, "test").call();

        assertEquals(HealthCheck.State.DOWN, result.getState());
        assertTrue(result.getMessage().orElse("").contains("region"));
    }
}
