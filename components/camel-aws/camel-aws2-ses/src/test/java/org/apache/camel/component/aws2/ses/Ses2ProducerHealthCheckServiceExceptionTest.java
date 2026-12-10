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

import org.apache.camel.CamelContext;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.impl.health.AbstractHealthCheck;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.services.ses.model.GetSendStatisticsResponse;

/**
 * The producer health check must report DOWN when SES answers with a service error, and must carry the status and error
 * code as details.
 */
public class Ses2ProducerHealthCheckServiceExceptionTest extends CamelTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getRegistry().bind("failingClient", new ThrottlingSesClientMock());
        return context;
    }

    @Test
    public void shouldBeDownOnAwsServiceException() throws Exception {
        Ses2Endpoint endpoint = context.getEndpoint(
                "aws2-ses://from@example.com?region=eu-west-1&amazonSESClient=#failingClient", Ses2Endpoint.class);
        endpoint.start();

        HealthCheck.Result result = new Ses2ProducerHealthCheck(endpoint, "test").call();

        Assertions.assertEquals(HealthCheck.State.DOWN, result.getState());
        Assertions.assertTrue(result.getMessage().orElse("").contains("Maximum sending rate exceeded"),
                "the health check message carries the SES error message");
        Assertions.assertEquals(429, result.getDetails().get(AbstractHealthCheck.SERVICE_STATUS_CODE));
        Assertions.assertEquals("ThrottlingException", result.getDetails().get(AbstractHealthCheck.SERVICE_ERROR_CODE));
    }

    private static class ThrottlingSesClientMock extends AmazonSESClientMock {

        @Override
        public GetSendStatisticsResponse getSendStatistics() {
            throw AwsServiceException.builder()
                    .message("Maximum sending rate exceeded")
                    .statusCode(429)
                    .awsErrorDetails(AwsErrorDetails.builder().errorCode("ThrottlingException").build())
                    .build();
        }
    }
}
