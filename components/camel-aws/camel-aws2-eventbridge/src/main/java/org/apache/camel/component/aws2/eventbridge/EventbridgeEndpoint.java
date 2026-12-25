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
package org.apache.camel.component.aws2.eventbridge;

import java.net.URI;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.aws.common.AwsClientBuilderUtil;
import org.apache.camel.component.aws2.eventbridge.client.EventbridgeClientFactory;
import org.apache.camel.spi.*;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.support.ScheduledPollEndpoint;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.identity.spi.AwsCredentialsIdentity;
import software.amazon.awssdk.identity.spi.IdentityProvider;
import software.amazon.awssdk.identity.spi.ResolveIdentityRequest;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.eventbridge.EventBridgeServiceClientConfiguration;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.SqsClientBuilder;

/**
 * Send events to AWS EventBridge, manage the rules and targets of an event bus, and receive the events of a rule
 * through an Amazon SQS queue.
 */
@UriEndpoint(firstVersion = "3.6.0", scheme = "aws2-eventbridge", title = "AWS Eventbridge",
             syntax = "aws2-eventbridge://eventbusNameOrArn", category = {
                     Category.CLOUD,
                     Category.MANAGEMENT },
             headersClass = EventbridgeConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String",
                                   description = "The event as JSON text, one message per event the rule sends to the SQS queue"
                                                 + " of the consumer: the envelope of EventBridge, with the data of the event"
                                                 + " in its detail field, and the id of the SQS message in a header"),
           producerIn = @BodyType(value = Carrier.ANY,
                                  byOption = @BodyType.When(option = "operation", value = "putEvent",
                                                            carriers = {
                                                                    Carrier.TEXT, Carrier.BYTES, Carrier.STREAM,
                                                                    Carrier.FILE }),
                                  description = "Not used by putRule, the default, and the other operations, which take their"
                                                + " input from headers and the eventPatternFile option. putEvent sends the body"
                                                + " as the detail of the event, which must be a JSON object as text: bytes, a"
                                                + " stream or a file are read as text, a Map or a POJO is sent as its"
                                                + " toString(), so marshal it first, and no body fails. With pojoRequest=true"
                                                + " the request of the AWS SDK, such as a PutEventsRequest"),
           producerOut = @BodyType(value = Carrier.POJO,
                                   description = "The response of the AWS SDK for the operation: a PutRuleResponse for putRule,"
                                                 + " the default, and a PutEventsResponse for putEvent. An event that AWS"
                                                 + " rejects, such as one whose detail is not a JSON object, fails the exchange"
                                                 + " with the error code and message of the rejected event"))
public class EventbridgeEndpoint extends ScheduledPollEndpoint implements EndpointServiceLocation {

    private static final Logger LOG = LoggerFactory.getLogger(EventbridgeEndpoint.class);

    private final ReentrantLock lock = new ReentrantLock();
    private EventBridgeClient eventbridgeClient;
    private SqsClient sqsClient;

    @UriPath(description = "The name or ARN of the event bus, for example default for the default event bus of the AWS"
                           + " account. The producer uses it for every operation, except with pojoRequest, and the consumer"
                           + " for its rule.")
    @Metadata(required = true)
    private String eventbusNameOrArn; // to support component docs
    @UriParam
    private EventbridgeConfiguration configuration;

    public EventbridgeEndpoint(String uri, Component component, EventbridgeConfiguration configuration) {
        super(uri, component);
        this.configuration = configuration;
    }

    @Override
    public EventbridgeComponent getComponent() {
        return (EventbridgeComponent) super.getComponent();
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        if (ObjectHelper.isEmpty(configuration.getRuleName())) {
            throw new IllegalArgumentException("ruleName is required for EventBridge consumer");
        }
        EventbridgeConsumer consumer = new EventbridgeConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new EventbridgeProducer(this);
    }

    @Override
    public void doStart() throws Exception {
        super.doStart();

        eventbridgeClient = ObjectHelper.isNotEmpty(configuration.getEventbridgeClient())
                ? configuration.getEventbridgeClient()
                : EventbridgeClientFactory.getEventbridgeClient(configuration);
    }

    @Override
    public void doStop() throws Exception {
        if (ObjectHelper.isEmpty(configuration.getEventbridgeClient())) {
            if (ObjectHelper.isNotEmpty(eventbridgeClient)) {
                eventbridgeClient.close();
            }
        }
        if (sqsClient != null) {
            sqsClient.close();
            sqsClient = null;
        }
        super.doStop();
    }

    public EventbridgeConfiguration getConfiguration() {
        return configuration;
    }

    public EventBridgeClient getEventbridgeClient() {
        return eventbridgeClient;
    }

    /**
     * Returns the SQS client used by the consumer, creating one if necessary. It is built from the options, like the
     * EventBridge client. With a custom eventbridgeClient, the SQS client takes the region and the credentials of that
     * client, unless the region option or the credentials options are set, so the queue is in the region and the
     * account of the EventBridge rule. With overrideEndpoint, the SQS client sends its requests to the URI of the
     * sqsUriEndpointOverride option, or else to the URI of uriEndpointOverride.
     */
    public SqsClient getSqsClient() {
        lock.lock();
        try {
            if (sqsClient == null) {
                EventBridgeClient customClient = configuration.getEventbridgeClient();
                sqsClient = AwsClientBuilderUtil.buildClient(configuration, SqsClient::builder, builder -> {
                    if (customClient != null) {
                        configureFromEventbridgeClient(customClient, builder);
                    }
                    if (configuration.isOverrideEndpoint()
                            && ObjectHelper.isNotEmpty(configuration.getSqsUriEndpointOverride())) {
                        builder.endpointOverride(URI.create(configuration.getSqsUriEndpointOverride()));
                    }
                });
            }
            return sqsClient;
        } finally {
            lock.unlock();
        }
    }

    private void configureFromEventbridgeClient(EventBridgeClient client, SqsClientBuilder builder) {
        EventBridgeServiceClientConfiguration clientConfiguration;
        try {
            clientConfiguration = client.serviceClientConfiguration();
        } catch (UnsupportedOperationException e) {
            // a client implementation that does not expose its configuration
            LOG.debug("The custom EventBridge client does not expose its configuration, the SQS client uses the options");
            return;
        }
        if (clientConfiguration == null) {
            return;
        }
        if (ObjectHelper.isEmpty(configuration.getRegion()) && clientConfiguration.region() != null) {
            builder.region(clientConfiguration.region());
        }
        if (!hasCredentialsOptions() && clientConfiguration.credentialsProvider() != null) {
            builder.credentialsProvider(new SharedCredentialsProvider(clientConfiguration.credentialsProvider()));
        }
    }

    private boolean hasCredentialsOptions() {
        return configuration.isUseDefaultCredentialsProvider() || configuration.isUseProfileCredentialsProvider()
                || configuration.isUseSessionCredentials() || ObjectHelper.isNotEmpty(configuration.getAccessKey())
                || ObjectHelper.isNotEmpty(configuration.getSecretKey());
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
        return "eventbridge";
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (ObjectHelper.isNotEmpty(configuration.getEventbusName())) {
            return Map.of("eventbus", configuration.getEventbusName());
        }
        return null;
    }

    /**
     * The credentials provider of the custom EventBridge client, for the SQS client of the consumer. It is not
     * closeable, so closing the SQS client does not close the credentials provider of the EventBridge client, which the
     * endpoint does not own.
     */
    private static final class SharedCredentialsProvider implements IdentityProvider<AwsCredentialsIdentity> {

        private final IdentityProvider<? extends AwsCredentialsIdentity> delegate;

        private SharedCredentialsProvider(IdentityProvider<? extends AwsCredentialsIdentity> delegate) {
            this.delegate = delegate;
        }

        @Override
        public Class<AwsCredentialsIdentity> identityType() {
            return AwsCredentialsIdentity.class;
        }

        @Override
        public CompletableFuture<? extends AwsCredentialsIdentity> resolveIdentity(ResolveIdentityRequest request) {
            return delegate.resolveIdentity(request);
        }
    }
}
