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
package org.apache.camel.component.aws.config;

import org.apache.camel.health.HealthCheck;
import org.apache.camel.impl.health.AbstractHealthCheck;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.services.config.ConfigClient;
import software.amazon.awssdk.services.config.model.ConfigException;
import software.amazon.awssdk.services.config.model.DescribeConfigRulesRequest;
import software.amazon.awssdk.services.config.model.DescribeConfigRulesResponse;
import software.amazon.awssdk.services.config.model.ListDiscoveredResourcesRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class AWSConfigProducerHealthCheckCallTest {

    private final ConfigClient configClient = mock(ConfigClient.class);

    @Test
    public void healthCheckUsesACallWithoutRequiredInput() {
        // like the AWS Config service: listDiscoveredResources without a resource type is rejected
        when(configClient.listDiscoveredResources(any(ListDiscoveredResourcesRequest.class)))
                .thenThrow(validationException());
        when(configClient.describeConfigRules(any(DescribeConfigRulesRequest.class)))
                .thenReturn(DescribeConfigRulesResponse.builder().build());

        HealthCheck.Result result = healthCheck().call();

        assertEquals(HealthCheck.State.UP, result.getState());
        verify(configClient).describeConfigRules(any(DescribeConfigRulesRequest.class));
        verify(configClient, never()).listDiscoveredResources(any(ListDiscoveredResourcesRequest.class));
    }

    @Test
    public void healthCheckIsDownWhenTheServiceRejectsTheCall() {
        when(configClient.describeConfigRules(any(DescribeConfigRulesRequest.class)))
                .thenThrow(validationException());

        HealthCheck.Result result = healthCheck().call();

        assertEquals(HealthCheck.State.DOWN, result.getState());
        assertEquals("ValidationException", result.getDetails().get(AbstractHealthCheck.SERVICE_ERROR_CODE));
        assertEquals(400, result.getDetails().get(AbstractHealthCheck.SERVICE_STATUS_CODE));
    }

    private AWSConfigProducerHealthCheck healthCheck() {
        AWSConfigConfiguration configuration = new AWSConfigConfiguration();
        configuration.setConfigClient(configClient);
        AWSConfigEndpoint endpoint = mock(AWSConfigEndpoint.class);
        when(endpoint.getConfiguration()).thenReturn(configuration);
        when(endpoint.getConfigClient()).thenReturn(configClient);
        return new AWSConfigProducerHealthCheck(endpoint, "test");
    }

    private static ConfigException validationException() {
        return (ConfigException) ConfigException.builder()
                .message("1 validation error detected: Value null at 'resourceType' failed to satisfy constraint")
                .statusCode(400)
                .awsErrorDetails(AwsErrorDetails.builder().errorCode("ValidationException").build())
                .build();
    }
}
