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

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.time.Instant;

import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.cloudwatch.CloudWatchAsyncClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbAsyncClient;
import software.amazon.awssdk.services.kinesis.KinesisAsyncClient;
import software.amazon.awssdk.services.kinesis.KinesisClient;
import software.amazon.awssdk.services.kinesis.model.Record;
import software.amazon.awssdk.services.kinesis.model.Shard;
import software.amazon.kinesis.retrieval.KinesisClientRecord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Tests for the bug fixes in CAMEL-27942: timestamp precision, conditional client creation, and KCL consumer auxiliary
 * client lifecycle.
 */
@ExtendWith(MockitoExtension.class)
class Kinesis2ClientLifecycleTest {

    private DefaultCamelContext context;

    @BeforeEach
    void setUp() {
        context = new DefaultCamelContext();
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    // ---- Timestamp precision ----

    /**
     * The CamelMessageTimestamp header must carry the full millisecond-precision arrival time, not truncated to whole
     * seconds.
     */
    @Nested
    class TimestampPrecision {

        @Test
        void pollingConsumerTimestampCarriesMilliseconds() {
            Kinesis2Component component = new Kinesis2Component(context);
            component.start();
            Kinesis2Configuration configuration = new Kinesis2Configuration();
            configuration.setStreamName("stream");
            configuration.setAmazonKinesisClient(mock(KinesisClient.class));
            Kinesis2Endpoint endpoint = new Kinesis2Endpoint("aws2-kinesis:stream", configuration, component);
            endpoint.start();

            Kinesis2Consumer consumer = new Kinesis2Consumer(endpoint, exchange -> {
            });

            // A timestamp with 456 milliseconds: truncating to seconds would lose those
            Instant arrival = Instant.ofEpochSecond(1_700_000_000L, 456_000_000L); // .456 seconds
            Shard shard = Shard.builder().shardId("shardId-0").build();
            Record record = Record.builder()
                    .sequenceNumber("1")
                    .partitionKey("pk")
                    .data(SdkBytes.fromUtf8String("hello"))
                    .approximateArrivalTimestamp(arrival)
                    .build();

            Exchange exchange = consumer.createExchange(shard, record);

            long ts = exchange.getIn().getHeader(Kinesis2Constants.MESSAGE_TIMESTAMP, Long.class);
            // toEpochMilli = 1_700_000_000_456, getEpochSecond()*1000 = 1_700_000_000_000
            assertEquals(1_700_000_000_456L, ts,
                    "CamelMessageTimestamp must carry millisecond precision, not truncated to seconds");
        }

        @Test
        void kclConsumerTimestampCarriesMilliseconds() {
            Kinesis2Component component = new Kinesis2Component(context);
            component.start();
            Kinesis2Configuration configuration = new Kinesis2Configuration();
            configuration.setStreamName("stream");
            configuration.setApplicationName("app");
            configuration.setAmazonKinesisClient(mock(KinesisClient.class));
            Kinesis2Endpoint endpoint = new Kinesis2Endpoint("aws2-kinesis:stream", configuration, component);
            endpoint.start();

            Processor noOp = exchange -> {
            };
            KclKinesis2Consumer consumer = new KclKinesis2Consumer(endpoint, noOp);
            KclKinesis2Consumer.CamelKinesisRecordProcessor recordProcessor
                    = consumer.new CamelKinesisRecordProcessor(endpoint);

            Instant arrival = Instant.ofEpochSecond(1_700_000_000L, 789_000_000L); // .789 seconds
            KinesisClientRecord record = KinesisClientRecord.builder()
                    .sequenceNumber("1")
                    .partitionKey("pk")
                    .data(ByteBuffer.wrap("hello".getBytes()))
                    .approximateArrivalTimestamp(arrival)
                    .build();

            Exchange exchange = recordProcessor.createExchange(record, "shardId-0");

            long ts = exchange.getMessage().getHeader(Kinesis2Constants.MESSAGE_TIMESTAMP, Long.class);
            assertEquals(1_700_000_000_789L, ts,
                    "KCL CamelMessageTimestamp must carry millisecond precision, not truncated to seconds");
        }
    }

    // ---- Kinesis2Endpoint conditional client creation ----

    @Nested
    @ExtendWith(KeepAsyncClientOpenExtension.class)
    class EndpointClientCreation {

        private static final String NO_SERVER = "&overrideEndpoint=true&uriEndpointOverride=http://localhost:1";

        @Test
        void useKclConsumersCreatesAsyncClientOnly() throws Exception {
            String uri = "aws2-kinesis:stream?accessKey=a&secretKey=a&region=us-east-1&useKclConsumers=true" + NO_SERVER;
            context.start();

            Kinesis2Endpoint endpoint = context.getEndpoint(uri, Kinesis2Endpoint.class);
            assertNotNull(endpoint.getAsyncClient(), "useKclConsumers=true should create an async client");
            assertNull(endpoint.getClient(), "useKclConsumers=true should not create a sync client");
        }

        @Test
        void defaultConfigCreatesSyncClientOnly() throws Exception {
            String uri = "aws2-kinesis:stream?accessKey=a&secretKey=a&region=us-east-1" + NO_SERVER;
            context.start();

            Kinesis2Endpoint endpoint = context.getEndpoint(uri, Kinesis2Endpoint.class);
            assertNotNull(endpoint.getClient(), "default config should create a sync client");
            assertNull(endpoint.getAsyncClient(), "default config should not create an async client");
        }

        @Test
        void providedAsyncClientIsUsedWithKcl() throws Exception {
            KinesisAsyncClient providedAsync = mock(KinesisAsyncClient.class);
            context.getRegistry().bind("myAsyncClient", providedAsync);

            String uri = "aws2-kinesis:stream?useKclConsumers=true&amazonKinesisAsyncClient=#myAsyncClient";
            context.start();

            Kinesis2Endpoint endpoint = context.getEndpoint(uri, Kinesis2Endpoint.class);
            // The endpoint uses the provided client (KinesisConnection returns it and does not close it)
            assertEquals(providedAsync, endpoint.getAsyncClient(),
                    "endpoint should use the provided async client");
        }

        @Test
        void providedSyncClientIsUsedWithDefaultConfig() throws Exception {
            KinesisClient providedSync = mock(KinesisClient.class);
            context.getRegistry().bind("mySyncClient", providedSync);

            String uri = "aws2-kinesis:stream?amazonKinesisClient=#mySyncClient";
            context.start();

            Kinesis2Endpoint endpoint = context.getEndpoint(uri, Kinesis2Endpoint.class);
            // The endpoint uses the provided client (KinesisConnection returns it and does not close it)
            assertEquals(providedSync, endpoint.getClient(),
                    "endpoint should use the provided sync client");
        }
    }

    // ---- KCL consumer auxiliary client lifecycle ----

    @Nested
    class KclAuxiliaryClientLifecycle {

        @Mock
        private Processor processor;
        @Mock
        private KinesisClient kinesisClient;

        @Test
        void createdAuxiliaryClientsAreClosedOnStop() throws Exception {
            Kinesis2Component component = new Kinesis2Component(context);
            component.start();
            Kinesis2Configuration configuration = new Kinesis2Configuration();
            configuration.setStreamName("stream");
            configuration.setApplicationName("app");
            configuration.setAmazonKinesisClient(kinesisClient);
            Kinesis2Endpoint endpoint = new Kinesis2Endpoint("aws2-kinesis:stream", configuration, component);
            endpoint.start();

            KclKinesis2Consumer consumer = new KclKinesis2Consumer(endpoint, processor);

            // Simulate that doStart() created DynamoDB and CloudWatch clients by injecting them via reflection
            DynamoDbAsyncClient mockDynamo = mock(DynamoDbAsyncClient.class);
            CloudWatchAsyncClient mockCW = mock(CloudWatchAsyncClient.class);
            setField(consumer, "createdDynamoDbClient", mockDynamo);
            setField(consumer, "createdCloudWatchClient", mockCW);

            // doStop() with executor=null and schedulerKcl=null just skips to client cleanup
            consumer.doStop();

            verify(mockDynamo).close();
            verify(mockCW).close();
        }

        @Test
        void providedAuxiliaryClientsAreNotClosedOnStop() throws Exception {
            Kinesis2Component component = new Kinesis2Component(context);
            component.start();
            Kinesis2Configuration configuration = new Kinesis2Configuration();
            configuration.setStreamName("stream");
            configuration.setApplicationName("app");
            configuration.setAmazonKinesisClient(kinesisClient);
            configuration.setUseKclConsumers(true);

            // Provide DynamoDB and CloudWatch clients on the configuration
            DynamoDbAsyncClient providedDynamo = mock(DynamoDbAsyncClient.class);
            CloudWatchAsyncClient providedCW = mock(CloudWatchAsyncClient.class);
            configuration.setDynamoDbAsyncClient(providedDynamo);
            configuration.setCloudWatchAsyncClient(providedCW);

            // Provide an async Kinesis client so the endpoint exposes one
            configuration.setAmazonKinesisAsyncClient(mock(KinesisAsyncClient.class));

            Kinesis2Endpoint endpoint = new Kinesis2Endpoint("aws2-kinesis:stream", configuration, component);
            endpoint.start();

            KclKinesis2Consumer consumer = new KclKinesis2Consumer(endpoint, processor);

            // Actually start the consumer so doStart() exercises the auxiliary-client branches
            consumer.doStart();

            // Because DynamoDB and CloudWatch clients were provided, doStart() must NOT
            // have created its own — the createdDynamoDbClient / createdCloudWatchClient
            // fields must remain null.
            Field createdDynamo = KclKinesis2Consumer.class.getDeclaredField("createdDynamoDbClient");
            createdDynamo.setAccessible(true);
            assertNull(createdDynamo.get(consumer),
                    "createdDynamoDbClient must be null when a DynamoDB client is provided");

            Field createdCW = KclKinesis2Consumer.class.getDeclaredField("createdCloudWatchClient");
            createdCW.setAccessible(true);
            assertNull(createdCW.get(consumer),
                    "createdCloudWatchClient must be null when a CloudWatch client is provided");

            // Stop the consumer — provided clients must NOT be closed
            consumer.doStop();

            verify(providedDynamo, never()).close();
            verify(providedCW, never()).close();
        }
    }

    private static void setField(Object target, String fieldName, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
    }
}
