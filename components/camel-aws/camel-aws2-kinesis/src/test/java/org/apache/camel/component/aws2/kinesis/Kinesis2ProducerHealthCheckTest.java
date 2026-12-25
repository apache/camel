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
package org.apache.camel.component.aws2.kinesis;

import org.apache.camel.CamelContext;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.health.AbstractHealthCheck;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.services.kinesis.KinesisClient;
import software.amazon.awssdk.services.kinesis.model.DescribeStreamSummaryRequest;
import software.amazon.awssdk.services.kinesis.model.DescribeStreamSummaryResponse;
import software.amazon.awssdk.services.kinesis.model.ResourceNotFoundException;
import software.amazon.awssdk.services.kinesis.model.StreamDescriptionSummary;
import software.amazon.awssdk.services.kinesis.model.StreamStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class Kinesis2ProducerHealthCheckTest {

    @Mock
    private KinesisClient kinesisClient;

    private final CamelContext context = new DefaultCamelContext();
    private Kinesis2Component component;
    private Kinesis2Endpoint endpoint;
    private Kinesis2Producer producer;

    @BeforeEach
    public void setup() throws Exception {
        context.start();
        component = context.getComponent("aws2-kinesis", Kinesis2Component.class);

        Kinesis2Configuration configuration = new Kinesis2Configuration();
        configuration.setAmazonKinesisClient(kinesisClient);
        configuration.setStreamName("testStream");
        configuration.setRegion("eu-west-1");
        endpoint = new Kinesis2Endpoint("aws2-kinesis:testStream", configuration, component);
        endpoint.start();
        // the connection of the endpoint, which the producer writes with
        producer = (Kinesis2Producer) endpoint.createProducer();
    }

    @AfterEach
    public void teardown() {
        endpoint.stop();
        context.stop();
    }

    private HealthCheck.Result call() {
        return new Kinesis2ProducerHealthCheck(endpoint, producer.getConnection(), "test").call();
    }

    private void streamStatus(StreamStatus status) {
        when(kinesisClient.describeStreamSummary(any(DescribeStreamSummaryRequest.class)))
                .thenReturn(DescribeStreamSummaryResponse.builder()
                        .streamDescriptionSummary(StreamDescriptionSummary.builder().streamStatus(status).build())
                        .build());
    }

    @ParameterizedTest
    @EnumSource(value = StreamStatus.class, names = { "ACTIVE", "UPDATING" })
    public void upWhenTheStreamAcceptsRecords(StreamStatus status) {
        streamStatus(status);

        HealthCheck.Result result = call();

        assertEquals(HealthCheck.State.UP, result.getState());
        assertEquals(status.toString(), result.getDetails().get(Kinesis2ProducerHealthCheck.STREAM_STATUS));
        ArgumentCaptor<DescribeStreamSummaryRequest> captor = ArgumentCaptor.forClass(DescribeStreamSummaryRequest.class);
        verify(kinesisClient).describeStreamSummary(captor.capture());
        assertEquals("testStream", captor.getValue().streamName());
    }

    @ParameterizedTest
    @EnumSource(value = StreamStatus.class, names = { "CREATING", "DELETING" })
    public void downWhileTheStreamIsCreatedOrDeleted(StreamStatus status) {
        streamStatus(status);

        HealthCheck.Result result = call();

        assertEquals(HealthCheck.State.DOWN, result.getState());
        assertEquals("The stream testStream is " + status, result.getMessage().orElse(""));
        assertEquals(status.toString(), result.getDetails().get(Kinesis2ProducerHealthCheck.STREAM_STATUS));
    }

    @Test
    public void downOnAwsServiceException() {
        when(kinesisClient.describeStreamSummary(any(DescribeStreamSummaryRequest.class)))
                .thenThrow(ResourceNotFoundException.builder()
                        .message("Stream testStream under account 123456789012 not found.")
                        .statusCode(400)
                        .awsErrorDetails(AwsErrorDetails.builder().errorCode("ResourceNotFoundException").build())
                        .build());

        HealthCheck.Result result = call();

        assertEquals(HealthCheck.State.DOWN, result.getState());
        assertTrue(result.getMessage().orElse("").contains("Stream testStream under account 123456789012 not found."),
                "the health check message carries the Kinesis error message");
        assertEquals(400, result.getDetails().get(AbstractHealthCheck.SERVICE_STATUS_CODE));
        assertEquals("ResourceNotFoundException", result.getDetails().get(AbstractHealthCheck.SERVICE_ERROR_CODE));
    }

    @Test
    public void upWithAClientAndARegionTheSdkDoesNotList() {
        streamStatus(StreamStatus.ACTIVE);
        endpoint.getConfiguration().setRegion("l");

        HealthCheck.Result result = call();

        assertEquals(HealthCheck.State.UP, result.getState());
    }

    @Test
    public void downWhenTheRegionIsNotSupported() {
        endpoint.getConfiguration().setRegion("l");
        // without a client, the client would be built for the region
        endpoint.getConfiguration().setAmazonKinesisClient(null);

        HealthCheck.Result result = call();

        assertEquals(HealthCheck.State.DOWN, result.getState());
        assertEquals("The service is not supported in this region", result.getMessage().orElse(""));
    }
}
