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
package org.apache.camel.component.aws2.sns;

import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.HashMap;
import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.aws.common.AwsExceptionUtil;
import org.apache.camel.component.aws2.sns.client.Sns2ClientFactory;
import org.apache.camel.spi.*;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.commons.io.IOUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.CreateTopicRequest;
import software.amazon.awssdk.services.sns.model.CreateTopicResponse;
import software.amazon.awssdk.services.sns.model.ListTopicsRequest;
import software.amazon.awssdk.services.sns.model.ListTopicsResponse;
import software.amazon.awssdk.services.sns.model.SetTopicAttributesRequest;
import software.amazon.awssdk.services.sns.model.SubscribeRequest;
import software.amazon.awssdk.services.sns.model.SubscribeResponse;
import software.amazon.awssdk.services.sns.model.Topic;

/**
 * Publish messages to a topic of Amazon Simple Notification Service (SNS).
 */
@UriEndpoint(firstVersion = "3.1.0", scheme = "aws2-sns", title = "AWS Simple Notification System (SNS)",
             syntax = "aws2-sns:topicNameOrArn", producerOnly = true,
             category = { Category.CLOUD, Category.MESSAGING, Category.MOBILE }, headersClass = Sns2Constants.class)
@BodyTypes(producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  byOption = @BodyType.When(option = "batchEnabled", value = "true", carriers = Carrier.LIST),
                                  description = "The message to publish, as text: bytes, a stream or a file are read as text,"
                                                + " and a Map or a POJO is sent as its toString(): marshal it first. With"
                                                + " messageStructure=json, a JSON object with a message per protocol; with"
                                                + " batchEnabled=true, a List of the PublishBatchRequestEntry of the AWS SDK"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   byOption = @BodyType.When(option = "batchEnabled", value = "true", carriers = Carrier.POJO,
                                                             javaType = "software.amazon.awssdk.services.sns.model.PublishBatchResponse"),
                                   description = "Unchanged after a publish, with the id of the message in a header. With"
                                                 + " batchEnabled=true, the PublishBatchResponse of the AWS SDK"))
public class Sns2Endpoint extends DefaultEndpoint implements HeaderFilterStrategyAware, EndpointServiceLocation {

    private static final Logger LOG = LoggerFactory.getLogger(Sns2Endpoint.class);

    private SnsClient snsClient;

    @UriPath(description = "The name of the topic, or its ARN in the form arn:aws:sns:region:account:name. For a name, the"
                           + " endpoint looks up the ARN of the topic in the region when it starts, and creates the topic if"
                           + " autoCreateTopic is true and none exists. A topic whose name ends with .fifo is a FIFO topic.")
    @Metadata(required = true)
    private String topicNameOrArn; // to support component docs
    @UriParam
    private final Sns2Configuration configuration;
    @UriParam(description = "To use a custom HeaderFilterStrategy to choose which headers the producer sends as message"
                            + " attributes. The default skips the headers that start with Camel or camel, and breadcrumbId."
                            + " A header is sent only if its value is a String, Number, Date, byte[], ByteBuffer or List.")
    private HeaderFilterStrategy headerFilterStrategy;

    public Sns2Endpoint(String uri, Component component, Sns2Configuration configuration) {
        super(uri, component);
        this.configuration = configuration;
    }

    @Override
    public HeaderFilterStrategy getHeaderFilterStrategy() {
        return headerFilterStrategy;
    }

    /**
     * To use a custom HeaderFilterStrategy to choose which headers the producer sends as message attributes. The
     * default skips the headers that start with Camel or camel, and breadcrumbId. A header is sent only if its value is
     * a String, Number, Date, byte[], ByteBuffer or List.
     */
    @Override
    public void setHeaderFilterStrategy(HeaderFilterStrategy strategy) {
        this.headerFilterStrategy = strategy;
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("You cannot receive messages from this endpoint");
    }

    @Override
    public Producer createProducer() throws Exception {
        return new Sns2Producer(this);
    }

    @Override
    public Sns2Component getComponent() {
        return (Sns2Component) super.getComponent();
    }

    @Override
    public void doInit() throws Exception {
        super.doInit();
        snsClient = ObjectHelper.isNotEmpty(configuration.getAmazonSNSClient())
                ? configuration.getAmazonSNSClient() : Sns2ClientFactory.getSnsClient(configuration);

        // check the setting the headerFilterStrategy
        if (ObjectHelper.isEmpty(headerFilterStrategy)) {
            headerFilterStrategy = new Sns2HeaderFilterStrategy();
        }

        if (ObjectHelper.isEmpty(configuration.getTopicArn())) {
            try {
                String nextToken = null;
                final String arnSuffix = ":" + configuration.getTopicName();
                do {
                    ListTopicsRequest request = ListTopicsRequest.builder().nextToken(nextToken).build();
                    final ListTopicsResponse response = snsClient.listTopics(request);
                    nextToken = response.nextToken();

                    for (final Topic topic : response.topics()) {
                        if (topic.topicArn().endsWith(arnSuffix)) {
                            configuration.setTopicArn(topic.topicArn());
                            break;
                        }
                    }
                    // stop listing the next pages once the topic is found
                } while (ObjectHelper.isEmpty(configuration.getTopicArn()) && ObjectHelper.isNotEmpty(nextToken));
            } catch (final AwsServiceException ase) {
                LOG.trace("The list topics operation return the following error code {}", AwsExceptionUtil.errorCode(ase));
                throw ase;
            }
        }

        if (ObjectHelper.isEmpty(configuration.getTopicArn()) && configuration.isAutoCreateTopic()) {
            // creates a new topic, or returns the URL of an existing one
            CreateTopicRequest.Builder builder = CreateTopicRequest.builder().name(configuration.getTopicName());

            Map<String, String> attributes = new HashMap<>();

            if (configuration.isServerSideEncryptionEnabled()) {
                if (ObjectHelper.isNotEmpty(configuration.getKmsMasterKeyId())) {
                    attributes.put("KmsMasterKeyId", configuration.getKmsMasterKeyId());
                } else {
                    throw new IllegalArgumentException(
                            "The option kmsMasterKeyId is required when serverSideEncryptionEnabled is true");
                }
                builder.attributes(attributes);
            }

            if (configuration.isFifoTopic()) {
                attributes.put("FifoTopic", "true");
                if (configuration.getMessageDeduplicationIdStrategy() instanceof NullMessageDeduplicationIdStrategy) {
                    attributes.put("ContentBasedDeduplication", "true");
                }
                builder.attributes(attributes);
            }

            LOG.trace("Creating topic [{}] with request [{}]...", configuration.getTopicName(), builder);

            CreateTopicResponse result = snsClient.createTopic(builder.build());
            configuration.setTopicArn(result.topicArn());

            LOG.trace("Topic created with Amazon resource name: {}", configuration.getTopicArn());
        }

        if (ObjectHelper.isEmpty(configuration.getTopicArn())) {
            throw new IllegalArgumentException(
                    "The topic " + configuration.getTopicName() + " does not exist"
                                               + (ObjectHelper.isNotEmpty(configuration.getRegion())
                                                       ? " in the region " + configuration.getRegion() : "")
                                               + ". Create the topic, or set autoCreateTopic=true to let the endpoint create it.");
        }

        if (ObjectHelper.isNotEmpty(configuration.getPolicy())) {
            LOG.trace("Updating topic [{}] with policy [{}]", configuration.getTopicArn(), configuration.getPolicy());

            try (InputStream s = ResourceHelper.resolveMandatoryResourceAsInputStream(this.getCamelContext(),
                    getConfiguration().getPolicy())) {
                String policy = IOUtils.toString(s, Charset.defaultCharset());

                snsClient.setTopicAttributes(SetTopicAttributesRequest.builder().topicArn(configuration.getTopicArn())
                        .attributeName("Policy").attributeValue(policy)
                        .build());

                LOG.trace("Topic policy updated");
            }
        }

        if (configuration.isSubscribeSNStoSQS()) {
            if (ObjectHelper.isNotEmpty(configuration.getQueueArn())) {
                SubscribeResponse resp = snsClient.subscribe(SubscribeRequest.builder().topicArn(configuration.getTopicArn())
                        .protocol("sqs").endpoint(configuration.getQueueArn())
                        .returnSubscriptionArn(true).build());
                LOG.trace("Subscription of SQS Queue to SNS Topic done with Amazon resource name: {}", resp.subscriptionArn());
            } else {
                throw new IllegalArgumentException(
                        "Using the SubscribeSNStoSQS option requires the queueArn option to be set");
            }
        }

    }

    @Override
    public void doStop() throws Exception {
        if (ObjectHelper.isEmpty(configuration.getAmazonSNSClient())) {
            if (ObjectHelper.isNotEmpty(snsClient)) {
                snsClient.close();
            }
        }

        super.doStop();
    }

    public Sns2Configuration getConfiguration() {
        return configuration;
    }

    public void setSNSClient(SnsClient snsClient) {
        this.snsClient = snsClient;
    }

    public SnsClient getSNSClient() {
        return snsClient;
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
        return "sns";
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        HashMap<String, String> metadata = new HashMap<>();
        if (ObjectHelper.isNotEmpty(configuration.getQueueArn())) {
            metadata.put("queueArn", configuration.getQueueArn());
        }
        if (ObjectHelper.isNotEmpty(configuration.getTopicArn())) {
            metadata.put("topicArn", configuration.getTopicArn());
        }
        return metadata;
    }
}
