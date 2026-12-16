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

import java.util.Map;
import java.util.concurrent.ExecutorService;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.ScheduledPollEndpoint;
import org.apache.camel.util.ObjectHelper;
import software.amazon.awssdk.services.kinesis.KinesisAsyncClient;
import software.amazon.awssdk.services.kinesis.KinesisClient;
import software.amazon.awssdk.services.kinesis.model.ShardIteratorType;

import static software.amazon.awssdk.core.SdkSystemSetting.CBOR_ENABLED;

/**
 * Send records to and receive records from Amazon Kinesis Data Streams.
 */
@UriEndpoint(firstVersion = "3.2.0", scheme = "aws2-kinesis", title = "AWS Kinesis", syntax = "aws2-kinesis:streamName",
             category = { Category.CLOUD, Category.MESSAGING }, headersClass = Kinesis2Constants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.BYTES, javaType = "byte[]",
                                   byOption = @BodyType.When(option = "useKclConsumers", value = "true",
                                                             carriers = Carrier.POJO, javaType = "java.nio.ByteBuffer"),
                                   description = "The data of the record as a byte array, one message per record, with its"
                                                 + " partition key, sequence number and shard id in headers. With"
                                                 + " useKclConsumers=true a java.nio.ByteBuffer: convert it to a String or"
                                                 + " bytes for the steps that read text"),
           producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.LIST },
                                  description = "The data of the record: text, bytes, a stream or a file. A List or another"
                                                + " Iterable is sent as a batch, one record per element, and each element"
                                                + " must be text, bytes, a ByteBuffer or a stream. A Map or a POJO fails:"
                                                + " marshal it first"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   description = "Unchanged, with the sequence number and the shard id of the record in"
                                                 + " headers, or the number of records of a batch"))
public class Kinesis2Endpoint extends ScheduledPollEndpoint implements EndpointServiceLocation {

    @UriParam
    private Kinesis2Configuration configuration;

    // the clients of this endpoint: a client created from the configuration of another endpoint has another region or
    // other credentials, and stopping another endpoint must not close the client of this one
    private final KinesisConnection kinesisConnection = new KinesisConnection();
    private KinesisClient kinesisClient;
    private KinesisAsyncClient kinesisAsyncClient;

    public Kinesis2Endpoint(String uri, Kinesis2Configuration configuration, Kinesis2Component component) {
        super(uri, component);
        this.configuration = configuration;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        if (!configuration.isCborEnabled()) {
            System.setProperty(CBOR_ENABLED.property(), "false");
        }

        // Create the async client only when useKclConsumers=true or asyncClient=true.
        // KinesisConnection.getAsyncClient() returns the provided amazonKinesisAsyncClient when it is set, or creates a
        // new one otherwise, so kinesisAsyncClient always holds the client the endpoint uses.
        if (configuration.isUseKclConsumers() || configuration.isAsyncClient()) {
            kinesisAsyncClient = kinesisConnection.getAsyncClient(this);
        }
        // Create the sync client only when needed by producer or non-KCL consumer without asyncClient.
        // KinesisConnection.getClient() returns the provided amazonKinesisClient when it is set, or creates a new one.
        if (!configuration.isUseKclConsumers() && !configuration.isAsyncClient()) {
            kinesisClient = kinesisConnection.getClient(this);
        }

        if ((configuration.getIteratorType().equals(ShardIteratorType.AFTER_SEQUENCE_NUMBER)
                || configuration.getIteratorType().equals(ShardIteratorType.AT_SEQUENCE_NUMBER))
                && configuration.getSequenceNumber().isEmpty()) {
            throw new IllegalArgumentException(
                    "Sequence Number must be specified with iterator Types AFTER_SEQUENCE_NUMBER or AT_SEQUENCE_NUMBER");
        }
    }

    @Override
    public void doStop() throws Exception {
        // closes only the clients this endpoint created, not a client given with amazonKinesisClient or
        // amazonKinesisAsyncClient
        kinesisConnection.close();
        kinesisClient = null;
        kinesisAsyncClient = null;
        if (!configuration.isCborEnabled()) {
            System.clearProperty(CBOR_ENABLED.property());
        }
        super.doStop();
    }

    @Override
    public Producer createProducer() throws Exception {
        Kinesis2Producer producer = new Kinesis2Producer(this);
        producer.setConnection(kinesisConnection);
        return producer;
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        if (!getConfiguration().isUseKclConsumers()) {
            final Kinesis2Consumer consumer = new Kinesis2Consumer(this, processor);
            consumer.setConnection(kinesisConnection);
            consumer.setSchedulerProperties(getSchedulerProperties());
            configureConsumer(consumer);
            return consumer;
        } else {
            final KclKinesis2Consumer consumer = new KclKinesis2Consumer(this, processor);
            configureConsumer(consumer);
            return consumer;
        }
    }

    @Override
    public Kinesis2Component getComponent() {
        return (Kinesis2Component) super.getComponent();
    }

    public KinesisClient getClient() {
        return kinesisClient;
    }

    public KinesisAsyncClient getAsyncClient() {
        return kinesisAsyncClient;
    }

    public Kinesis2Configuration getConfiguration() {
        return configuration;
    }

    @Override
    public String getServiceUrl() {
        if (!configuration.isOverrideEndpoint()) {
            if (ObjectHelper.isNotEmpty(configuration.getRegion())) {
                return configuration.getRegion();
            }
        } else if (ObjectHelper.isNotEmpty(configuration.getUriEndpointOverride())) {
            return configuration.getUriEndpointOverride();
        }
        return null;
    }

    @Override
    public String getServiceProtocol() {
        return "kinesis";
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (ObjectHelper.isNotEmpty(configuration.getStreamName())) {
            return Map.of("stream", configuration.getStreamName());
        }
        return null;
    }

    public ExecutorService createExecutor(Object source) {
        return getCamelContext().getExecutorServiceManager().newFixedThreadPool(source,
                "KinesisStream[" + configuration.getStreamName() + "]", 1);
    }
}
