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
package org.apache.camel.component.aws2.sqs;

import org.apache.camel.CamelContext;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.health.AbstractHealthCheck;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesResponse;
import software.amazon.awssdk.services.sqs.model.ListQueuesRequest;
import software.amazon.awssdk.services.sqs.model.ListQueuesResponse;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;
import software.amazon.awssdk.services.sqs.model.QueueDoesNotExistException;
import software.amazon.awssdk.services.sqs.model.SqsException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class Sqs2ProducerHealthCheckTest {

    private static final String QUEUE_URL = "https://sqs.eu-west-1.amazonaws.com/123456789012/MyQueue";

    @Mock
    private SqsClient sqsClient;

    private CamelContext context;

    @BeforeEach
    public void setup() {
        context = new DefaultCamelContext();
        context.getRegistry().bind("sqsClient", sqsClient);
        context.start();
    }

    @AfterEach
    public void teardown() {
        context.stop();
    }

    private HealthCheck.Result call(String uri) {
        Sqs2Endpoint endpoint = context.getEndpoint(uri, Sqs2Endpoint.class);
        endpoint.start();
        // only the calls of the health check count
        clearInvocations(sqsClient);
        return new Sqs2ProducerHealthCheck(endpoint, "test").call();
    }

    @Test
    public void upWhenTheQueueAttributesCanBeRead() {
        when(sqsClient.getQueueAttributes(any(GetQueueAttributesRequest.class)))
                .thenReturn(GetQueueAttributesResponse.builder().build());

        HealthCheck.Result result
                = call("aws2-sqs://MyQueue?amazonSQSClient=#sqsClient&region=eu-west-1&queueUrl=RAW(" + QUEUE_URL + ")");

        assertEquals(HealthCheck.State.UP, result.getState());
        ArgumentCaptor<GetQueueAttributesRequest> captor = ArgumentCaptor.forClass(GetQueueAttributesRequest.class);
        verify(sqsClient).getQueueAttributes(captor.capture());
        assertEquals(QUEUE_URL, captor.getValue().queueUrl());
        assertEquals(QueueAttributeName.QUEUE_ARN, captor.getValue().attributeNames().get(0));
    }

    @Test
    public void downOnAwsServiceException() {
        when(sqsClient.getQueueAttributes(any(GetQueueAttributesRequest.class)))
                .thenThrow(QueueDoesNotExistException.builder()
                        .message("The specified queue does not exist")
                        .statusCode(400)
                        .awsErrorDetails(AwsErrorDetails.builder()
                                .errorCode("AWS.SimpleQueueService.NonExistentQueue").build())
                        .build());

        HealthCheck.Result result
                = call("aws2-sqs://MyQueue?amazonSQSClient=#sqsClient&region=eu-west-1&queueUrl=RAW(" + QUEUE_URL + ")");

        assertEquals(HealthCheck.State.DOWN, result.getState());
        assertTrue(result.getMessage().orElse("").contains("The specified queue does not exist"),
                "the health check message carries the SQS error message");
        assertEquals(400, result.getDetails().get(AbstractHealthCheck.SERVICE_STATUS_CODE));
        assertEquals("AWS.SimpleQueueService.NonExistentQueue",
                result.getDetails().get(AbstractHealthCheck.SERVICE_ERROR_CODE));
    }

    @Test
    public void checksTheAccountWhenEachMessageNamesItsQueue() {
        // the endpoint that an optimised toD uses for all its queues
        when(sqsClient.listQueues(any(ListQueuesRequest.class))).thenReturn(ListQueuesResponse.builder().build());

        HealthCheck.Result result = call("aws2-sqs://${header.queue}?amazonSQSClient=#sqsClient&region=eu-west-1");

        assertEquals(HealthCheck.State.UP, result.getState());
        ArgumentCaptor<ListQueuesRequest> captor = ArgumentCaptor.forClass(ListQueuesRequest.class);
        verify(sqsClient).listQueues(captor.capture());
        assertNull(captor.getValue().queueNamePrefix());
        verify(sqsClient, never()).getQueueAttributes(any(GetQueueAttributesRequest.class));
    }

    @Test
    public void downWhenTheQueueIsNotFound() {
        // the endpoint looks the queue up by name, and it does not exist (autoCreateQueue is false)
        when(sqsClient.listQueues(any(ListQueuesRequest.class))).thenReturn(ListQueuesResponse.builder().build());

        HealthCheck.Result result = call("aws2-sqs://MyQueue?amazonSQSClient=#sqsClient&region=eu-west-1");

        assertEquals(HealthCheck.State.DOWN, result.getState());
        assertEquals("The queue MyQueue does not exist", result.getMessage().orElse(""));
    }

    @Test
    public void listQueuesProducerChecksTheAccountNotTheQueue() {
        // the queue of the URI does not exist (autoCreateQueue is false), which a listQueues producer does not need
        when(sqsClient.listQueues(any(ListQueuesRequest.class))).thenReturn(ListQueuesResponse.builder().build());

        HealthCheck.Result result
                = call("aws2-sqs://anything?amazonSQSClient=#sqsClient&region=eu-west-1&operation=listQueues");

        assertEquals(HealthCheck.State.UP, result.getState());
        ArgumentCaptor<ListQueuesRequest> captor = ArgumentCaptor.forClass(ListQueuesRequest.class);
        verify(sqsClient).listQueues(captor.capture());
        assertEquals(1, captor.getValue().maxResults());
        assertNull(captor.getValue().queueNamePrefix(), "the check does not look up the queue of the URI");
        verify(sqsClient, never()).getQueueAttributes(any(GetQueueAttributesRequest.class));
    }

    @Test
    public void listQueuesProducerDownOnAwsServiceException() {
        when(sqsClient.listQueues(any(ListQueuesRequest.class)))
                .thenReturn(ListQueuesResponse.builder().build())
                .thenThrow(SqsException.builder()
                        .message("Access to the resource is denied")
                        .statusCode(403)
                        .awsErrorDetails(AwsErrorDetails.builder().errorCode("AccessDenied").build())
                        .build());

        HealthCheck.Result result
                = call("aws2-sqs://anything?amazonSQSClient=#sqsClient&region=eu-west-1&operation=listQueues");

        assertEquals(HealthCheck.State.DOWN, result.getState());
        assertEquals(403, result.getDetails().get(AbstractHealthCheck.SERVICE_STATUS_CODE));
        assertEquals("AccessDenied", result.getDetails().get(AbstractHealthCheck.SERVICE_ERROR_CODE));
    }

    @Test
    public void deleteQueueProducerChecksTheAccountNotTheQueue() {
        // the queue is gone once the producer has deleted it, and the check must not stay DOWN then
        lenient().when(sqsClient.getQueueAttributes(any(GetQueueAttributesRequest.class)))
                .thenThrow(QueueDoesNotExistException.builder().message("The specified queue does not exist").build());
        when(sqsClient.listQueues(any(ListQueuesRequest.class))).thenReturn(ListQueuesResponse.builder().build());

        HealthCheck.Result result
                = call("aws2-sqs://MyQueue?amazonSQSClient=#sqsClient&region=eu-west-1&operation=deleteQueue&queueUrl=RAW("
                       + QUEUE_URL + ")");

        assertEquals(HealthCheck.State.UP, result.getState());
        verify(sqsClient).listQueues(any(ListQueuesRequest.class));
        verify(sqsClient, never()).getQueueAttributes(any(GetQueueAttributesRequest.class));
    }

    @Test
    public void purgeQueueProducerDownWhenTheQueueIsNotFound() {
        when(sqsClient.listQueues(any(ListQueuesRequest.class))).thenReturn(ListQueuesResponse.builder().build());

        HealthCheck.Result result
                = call("aws2-sqs://MyQueue?amazonSQSClient=#sqsClient&region=eu-west-1&operation=purgeQueue");

        assertEquals(HealthCheck.State.DOWN, result.getState());
        assertEquals("The queue MyQueue does not exist", result.getMessage().orElse(""));
    }

    @Test
    public void upWithAClientAndARegionTheSdkDoesNotList() {
        when(sqsClient.getQueueAttributes(any(GetQueueAttributesRequest.class)))
                .thenReturn(GetQueueAttributesResponse.builder().build());

        HealthCheck.Result result
                = call("aws2-sqs://MyQueue?amazonSQSClient=#sqsClient&region=l&queueUrl=RAW(" + QUEUE_URL + ")");

        assertEquals(HealthCheck.State.UP, result.getState());
    }

    @Test
    public void downWhenTheRegionIsNotSupported() {
        Sqs2Endpoint endpoint = context.getEndpoint(
                "aws2-sqs://MyQueue?amazonSQSClient=#sqsClient&region=l&queueUrl=RAW(" + QUEUE_URL + ")", Sqs2Endpoint.class);
        endpoint.start();
        // without a client, the client would be built for the region
        endpoint.getConfiguration().setAmazonSQSClient(null);

        HealthCheck.Result result = new Sqs2ProducerHealthCheck(endpoint, "test").call();

        assertEquals(HealthCheck.State.DOWN, result.getState());
        assertEquals("The service is not supported in this region", result.getMessage().orElse(""));
    }
}
