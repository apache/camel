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
package org.apache.camel.component.aws2.kms;

import java.util.Optional;

import org.apache.camel.CamelContext;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.health.HealthCheckRegistry;
import org.apache.camel.health.WritableHealthCheckRepository;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.services.kms.KmsClient;
import software.amazon.awssdk.services.kms.model.KmsException;
import software.amazon.awssdk.services.kms.model.ListKeysRequest;
import software.amazon.awssdk.services.kms.model.ListKeysResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class KMSProducerHealthCheckTest {

    @Test
    public void healthCheckIsUpWhenListKeysWorks() {
        KmsClient kmsClient = mock(KmsClient.class);
        when(kmsClient.listKeys(any(ListKeysRequest.class))).thenReturn(ListKeysResponse.builder().build());
        KMS2Configuration configuration = new KMS2Configuration();
        configuration.setKmsClient(kmsClient);
        KMS2Endpoint endpoint = mock(KMS2Endpoint.class);
        when(endpoint.getConfiguration()).thenReturn(configuration);
        when(endpoint.getKmsClient()).thenReturn(kmsClient);

        HealthCheck.Result result = new KMS2ProducerHealthCheck(endpoint, "test").call();

        assertEquals(HealthCheck.State.UP, result.getState());
    }

    @Test
    public void healthCheckIsDownWhenListKeysFails() {
        KmsClient kmsClient = mock(KmsClient.class);
        when(kmsClient.listKeys(any(ListKeysRequest.class))).thenThrow(KmsException.builder()
                .message("User is not authorized to perform: kms:ListKeys").statusCode(400)
                .awsErrorDetails(AwsErrorDetails.builder().errorCode("AccessDeniedException").build()).build());
        KMS2Configuration configuration = new KMS2Configuration();
        configuration.setKmsClient(kmsClient);
        KMS2Endpoint endpoint = mock(KMS2Endpoint.class);
        when(endpoint.getConfiguration()).thenReturn(configuration);
        when(endpoint.getKmsClient()).thenReturn(kmsClient);

        HealthCheck.Result result = new KMS2ProducerHealthCheck(endpoint, "test").call();

        assertEquals(HealthCheck.State.DOWN, result.getState());
        assertEquals(400, result.getDetails().get("service.status.code"));
        assertEquals("AccessDeniedException", result.getDetails().get("service.error.code"));
    }

    @Test
    public void producerRegistersAndRemovesHealthCheck() throws Exception {
        WritableHealthCheckRepository repository = mock(WritableHealthCheckRepository.class);
        HealthCheckRegistry registry = mock(HealthCheckRegistry.class);
        when(registry.isEnabled()).thenReturn(true);
        when(registry.getRepository("producers")).thenReturn(Optional.of(repository));
        CamelContext context = new DefaultCamelContext();
        context.getCamelContextExtension().addContextPlugin(HealthCheckRegistry.class, registry);
        KMS2Component component = new KMS2Component();
        component.setCamelContext(context);
        KMS2Endpoint endpoint = new KMS2Endpoint("aws2-kms://test", component, new KMS2Configuration());
        endpoint.setCamelContext(context);
        KMS2Producer producer = new KMS2Producer(endpoint);

        producer.start();
        verify(repository).addHealthCheck(any(HealthCheck.class));
        producer.stop();
        verify(repository).removeHealthCheck(any(HealthCheck.class));
    }
}
