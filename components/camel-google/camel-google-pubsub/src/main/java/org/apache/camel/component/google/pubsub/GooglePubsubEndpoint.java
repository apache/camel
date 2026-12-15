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
package org.apache.camel.component.google.pubsub;

import java.util.Map;
import java.util.concurrent.ExecutorService;

import com.google.api.gax.retrying.RetrySettings;
import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.ExchangePattern;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.google.common.GoogleCommonConfiguration;
import org.apache.camel.component.google.pubsub.serializer.DefaultGooglePubsubSerializer;
import org.apache.camel.component.google.pubsub.serializer.GooglePubsubSerializer;
import org.apache.camel.spi.*;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Send messages to Google Cloud Pub/Sub topics and receive messages from Pub/Sub subscriptions.
 * <p/>
 * Built on top of the Google Cloud Pub/Sub libraries.
 */
@UriEndpoint(firstVersion = "2.19.0", scheme = "google-pubsub", title = "Google Pubsub",
             syntax = "google-pubsub:projectId:destinationName", category = { Category.CLOUD, Category.MESSAGING },
             headersClass = GooglePubsubConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.BYTES, javaType = "byte[]",
                                   description = "The data of the Pub/Sub message as a byte array, with its attributes in"
                                                 + " headers: convert or unmarshal it"),
           producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  dependsOn = "serializer",
                                  description = "Text is sent as UTF-8 and bytes as they are; a List of the exchanges of a"
                                                + " grouped aggregation is sent as one message per exchange. A body that"
                                                + " converts to bytes, such as a stream or a file, is sent as its content. Any"
                                                + " other body goes to the serializer, by default Java serialization, so a Map"
                                                + " or a POJO is sent as Java-serialized bytes: marshal it first. No body"
                                                + " fails"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   description = "Unchanged, with the id of the published message in a header"))
public class GooglePubsubEndpoint extends DefaultEndpoint
        implements EndpointServiceLocation, HeaderFilterStrategyAware, GoogleCommonConfiguration {

    private Logger log;

    @UriPath(label = "common", description = "The ID of the Google Cloud project of the topic or subscription.")
    @Metadata(required = true)
    private String projectId;
    @UriPath(label = "common",
             description = "The name of the topic for the producer, or of the subscription for the consumer. It is the"
                           + " short name, such as my-topic or my-subscription, not the full resource name that starts with projects/.")
    @Metadata(required = true)
    private String destinationName;
    @UriParam(label = "security",
              description = "Whether to send credentials to Pub/Sub. Set it to false to connect without credentials, as"
                            + " the Pub/Sub emulator expects.",
              defaultValue = "true")
    private boolean authenticate = true;
    @UriParam(label = "security",
              description = "The service account key (JSON key file) to use as credentials for the publisher and the"
                            + " subscriber. It is loaded from the classpath by default, but you can prefix it with"
                            + " classpath:, file:, or http: to load the resource from different systems. When not set,"
                            + " the Application Default Credentials are used.")
    private String serviceAccountKey;
    @Deprecated
    @UriParam(label = "advanced",
              description = "The name of the logger that the endpoint, the producer and the consumer log with, instead"
                            + " of their class names.")
    private String loggerId;
    @UriParam(label = "consumer,advanced", name = "concurrentConsumers",
              description = "The number of subscribers that get messages from the subscription in parallel. Each one"
                            + " opens its own streaming pull, or with synchronousPull, sends its own pull requests.",
              defaultValue = "1")
    private Integer concurrentConsumers = 1;
    @UriParam(label = "consumer,advanced", name = "maxMessagesPerPoll",
              description = "The maximum number of messages that a pull request returns (Pub/Sub may return fewer)."
                            + " Must be a positive number. Only used with synchronousPull.",
              defaultValue = "1")
    private Integer maxMessagesPerPoll = 1;
    @UriParam(label = "consumer,advanced", name = "synchronousPull",
              description = "Whether to get the messages with pull requests of up to maxMessagesPerPoll messages each,"
                            + " instead of with the streaming pull of the asynchronous subscriber. The synchronous pull"
                            + " does not extend the ack deadline of the messages.",
              defaultValue = "false")
    private boolean synchronousPull;
    @UriParam(label = "consumer", defaultValue = "AUTO", enums = "AUTO,NONE",
              description = "How the consumer acknowledges the messages it receives. AUTO acknowledges (acks) a message"
                            + " when its exchange completes, and negatively acknowledges (nacks) it when the exchange"
                            + " fails. NONE leaves it to the route, which calls ack or nack on the GooglePubsubAcknowledge"
                            + " in the CamelGooglePubsubAcknowledge header.")
    private GooglePubsubConstants.AckMode ackMode = GooglePubsubConstants.AckMode.AUTO;
    @UriParam(label = "consumer,advanced", name = "maxAckExtensionPeriod",
              description = "The maximum period, in seconds, for which the subscriber extends the ack deadline of a"
                            + " message that is not acknowledged yet. After it, Pub/Sub may deliver the message again."
                            + " 0 disables the extension, and a negative value is rejected. Not used with"
                            + " synchronousPull.",
              defaultValue = "3600")
    private int maxAckExtensionPeriod = 3600;
    @UriParam(label = "consumer,advanced", name = "maxDeliveryAttempts",
              description = "The maximum number of delivery attempts for each message. "
                            + "When set to a positive value, the consumer will automatically nack any message whose delivery attempt count "
                            + "is greater than or equal to this value, allowing Pub/Sub to route it to the dead-letter topic "
                            + "without processing it. This prevents infinite redelivery loops when short retry delays are configured. "
                            + "If not explicitly set and the subscription has a dead-letter policy, "
                            + "the value is automatically fetched from the subscription configuration at consumer startup. "
                            + "Set to 0 to disable enforcement.",
              defaultValue = "0")
    private int maxDeliveryAttempts;
    private boolean maxDeliveryAttemptsExplicitlySet;
    @UriParam(label = "producer,advanced",
              description = "Whether the publisher publishes the messages that have the same ordering key (the"
                            + " CamelGooglePubsubOrderingKey header) in order. When disabled, publishing a message with an"
                            + " ordering key fails. The subscription must have message ordering enabled to deliver them"
                            + " in order.")
    private boolean messageOrderingEnabled;
    @UriParam(label = "producer,advanced",
              description = "The Pub/Sub service endpoint that the producer publishes to, as host:port, such as the"
                            + " regional endpoint us-east1-pubsub.googleapis.com:443. With messageOrderingEnabled, set it"
                            + " to a regional endpoint, as Pub/Sub keeps the order only of the messages published to the"
                            + " same region; a warning is logged when it is not set. When not set, the global endpoint of"
                            + " the Pub/Sub client library is used.")
    private String pubsubEndpoint;
    @UriParam(label = "producer,advanced",
              description = "A custom GooglePubsubSerializer to use for serializing message payloads in the producer. It"
                            + " is used only for a body that is not a String or a byte array and that the type converter"
                            + " cannot convert to a byte array. By default, Java serialization is used.")
    @Metadata(autowired = true)
    private GooglePubsubSerializer serializer;
    @UriParam(label = "producer,advanced",
              description = "The RetrySettings (com.google.api.gax.retrying.RetrySettings) of the publisher, which"
                            + " control how it retries a publish request that failed with a retryable error. When not set,"
                            + " the default retry settings of the Pub/Sub client library are used.")
    private RetrySettings retry;
    @UriParam(label = "advanced",
              description = "Whether to include all Google headers when mapping between the Pub/Sub message attributes"
                            + " and the Camel message headers. Setting this to true includes properties such as x-goog."
                            + " Not used when a custom headerFilterStrategy is set.")
    private boolean includeAllGoogleProperties;
    @UriParam(label = "advanced",
              description = "To use a custom HeaderFilterStrategy to filter headers to and from Camel message.")
    private HeaderFilterStrategy headerFilterStrategy;

    public GooglePubsubEndpoint(String uri, Component component) {
        super(uri, component);

        if (!(component instanceof GooglePubsubComponent)) {
            throw new IllegalArgumentException(
                    "The component provided is not GooglePubsubComponent : " + component.getClass().getName());
        }
    }

    @Override
    public GooglePubsubComponent getComponent() {
        return (GooglePubsubComponent) super.getComponent();
    }

    public void afterPropertiesSet() {
        if (ObjectHelper.isEmpty(loggerId)) {
            log = LoggerFactory.getLogger(this.getClass().getName());
        } else {
            log = LoggerFactory.getLogger(loggerId);
        }

        // Default pubsub connection.
        // With the publisher endpoints - the main publisher
        // with the consumer endpoints - the ack client

        log.trace("Project ID: {}", this.projectId);
        log.trace("Destination Name: {}", this.destinationName);

        if (headerFilterStrategy == null) {
            headerFilterStrategy = new GooglePubsubHeaderFilterStrategy(includeAllGoogleProperties);
        }
    }

    @Override
    public Producer createProducer() throws Exception {
        afterPropertiesSet();
        if (ObjectHelper.isEmpty(serializer)) {
            serializer = new DefaultGooglePubsubSerializer();
        }
        return new GooglePubsubProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        afterPropertiesSet();
        setExchangePattern(ExchangePattern.InOnly);
        GooglePubsubConsumer consumer = new GooglePubsubConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    public ExecutorService createExecutor(Object source) {
        return getCamelContext().getExecutorServiceManager().newFixedThreadPool(source,
                "GooglePubsubConsumer[" + getDestinationName() + "]", concurrentConsumers);
    }

    public String getProjectId() {
        return projectId;
    }

    /**
     * The ID of the Google Cloud project of the topic or subscription.
     */
    public void setProjectId(String projectId) {
        this.projectId = projectId;
    }

    public String getLoggerId() {
        return loggerId;
    }

    /**
     * The name of the logger that the endpoint, the producer and the consumer log with, instead of their class names.
     */
    public void setLoggerId(String loggerId) {
        this.loggerId = loggerId;
    }

    @Override
    public boolean isAuthenticate() {
        return authenticate;
    }

    /**
     * Whether to send credentials to Pub/Sub. Set it to false to connect without credentials, as the Pub/Sub emulator
     * expects.
     */
    public void setAuthenticate(boolean authenticate) {
        this.authenticate = authenticate;
    }

    @Override
    public String getServiceAccountKey() {
        return serviceAccountKey;
    }

    /**
     * The service account key (JSON key file) to use as credentials for the publisher and the subscriber. It is loaded
     * from the classpath by default, but you can prefix it with classpath:, file:, or http: to load the resource from
     * different systems. When not set, the Application Default Credentials are used.
     */
    public void setServiceAccountKey(String serviceAccountKey) {
        this.serviceAccountKey = serviceAccountKey;
    }

    public String getDestinationName() {
        return destinationName;
    }

    /**
     * The name of the topic for the producer, or of the subscription for the consumer. It is the short name, such as
     * my-topic or my-subscription, not the full resource name that starts with projects/.
     */
    public void setDestinationName(String destinationName) {
        this.destinationName = destinationName;
    }

    public Integer getConcurrentConsumers() {
        return concurrentConsumers;
    }

    /**
     * The number of subscribers that get messages from the subscription in parallel. Each one opens its own streaming
     * pull, or with synchronousPull, sends its own pull requests.
     */
    public void setConcurrentConsumers(Integer concurrentConsumers) {
        this.concurrentConsumers = concurrentConsumers;
    }

    public Integer getMaxMessagesPerPoll() {
        return maxMessagesPerPoll;
    }

    /**
     * The maximum number of messages that a pull request returns (Pub/Sub may return fewer). Must be a positive number.
     * Only used with synchronousPull.
     */
    public void setMaxMessagesPerPoll(Integer maxMessagesPerPoll) {
        this.maxMessagesPerPoll = maxMessagesPerPoll;
    }

    public boolean isIncludeAllGoogleProperties() {
        return includeAllGoogleProperties;
    }

    /**
     * Whether to include all Google headers when mapping between the Pub/Sub message attributes and the Camel message
     * headers. Setting this to true includes properties such as x-goog. Not used when a custom headerFilterStrategy is
     * set.
     */
    public void setIncludeAllGoogleProperties(Boolean includeAllGoogleProperties) {
        this.includeAllGoogleProperties = includeAllGoogleProperties;
    }

    public GooglePubsubConstants.AckMode getAckMode() {
        return ackMode;
    }

    /**
     * How the consumer acknowledges the messages it receives. AUTO acknowledges (acks) a message when its exchange
     * completes, and negatively acknowledges (nacks) it when the exchange fails. NONE leaves it to the route, which
     * calls ack or nack on the GooglePubsubAcknowledge in the CamelGooglePubsubAcknowledge header.
     */
    public void setAckMode(GooglePubsubConstants.AckMode ackMode) {
        this.ackMode = ackMode;
    }

    public int getMaxAckExtensionPeriod() {
        return maxAckExtensionPeriod;
    }

    /**
     * The maximum period, in seconds, for which the subscriber extends the ack deadline of a message that is not
     * acknowledged yet. After it, Pub/Sub may deliver the message again. 0 disables the extension, and a negative value
     * is rejected. Not used with synchronousPull.
     */
    public void setMaxAckExtensionPeriod(int maxAckExtensionPeriod) {
        this.maxAckExtensionPeriod = maxAckExtensionPeriod;
    }

    public int getMaxDeliveryAttempts() {
        return maxDeliveryAttempts;
    }

    /**
     * The maximum number of delivery attempts for each message. When set to a positive value, the consumer will
     * automatically nack any message whose delivery attempt count is greater than or equal to this value, allowing
     * Pub/Sub to route it to the dead-letter topic without processing it. This prevents infinite redelivery loops when
     * short retry delays are configured. If not explicitly set and the subscription has a dead-letter policy, the value
     * is automatically fetched from the subscription configuration at consumer startup. Set to 0 to disable
     * enforcement.
     */
    public void setMaxDeliveryAttempts(int maxDeliveryAttempts) {
        this.maxDeliveryAttempts = maxDeliveryAttempts;
        this.maxDeliveryAttemptsExplicitlySet = true;
    }

    public boolean isMaxDeliveryAttemptsExplicitlySet() {
        return maxDeliveryAttemptsExplicitlySet;
    }

    public GooglePubsubSerializer getSerializer() {
        return serializer;
    }

    /**
     * A custom GooglePubsubSerializer to use for serializing message payloads in the producer. It is used only for a
     * body that is not a String or a byte array and that the type converter cannot convert to a byte array. By default,
     * Java serialization is used.
     */
    public void setSerializer(GooglePubsubSerializer serializer) {
        this.serializer = serializer;
    }

    public boolean isMessageOrderingEnabled() {
        return this.messageOrderingEnabled;
    }

    /**
     * Whether the publisher publishes the messages that have the same ordering key (the CamelGooglePubsubOrderingKey
     * header) in order. When disabled, publishing a message with an ordering key fails. The subscription must have
     * message ordering enabled to deliver them in order.
     */
    public void setMessageOrderingEnabled(boolean messageOrderingEnabled) {
        this.messageOrderingEnabled = messageOrderingEnabled;
    }

    public RetrySettings getRetry() {
        return retry;
    }

    /**
     * The RetrySettings (com.google.api.gax.retrying.RetrySettings) of the publisher, which control how it retries a
     * publish request that failed with a retryable error. When not set, the default retry settings of the Pub/Sub
     * client library are used.
     */
    public void setRetry(RetrySettings retry) {
        this.retry = retry;
    }

    public boolean isSynchronousPull() {
        return synchronousPull;
    }

    /**
     * Whether to get the messages with pull requests of up to maxMessagesPerPoll messages each, instead of with the
     * streaming pull of the asynchronous subscriber. The synchronous pull does not extend the ack deadline of the
     * messages.
     */
    public void setSynchronousPull(Boolean synchronousPull) {
        this.synchronousPull = synchronousPull;
    }

    public String getPubsubEndpoint() {
        return this.pubsubEndpoint;
    }

    /**
     * The Pub/Sub service endpoint that the producer publishes to, as host:port, such as the regional endpoint
     * us-east1-pubsub.googleapis.com:443. With messageOrderingEnabled, set it to a regional endpoint, as Pub/Sub keeps
     * the order only of the messages published to the same region; a warning is logged when it is not set. When not
     * set, the global endpoint of the Pub/Sub client library is used.
     */
    public void setPubsubEndpoint(String pubsubEndpoint) {
        this.pubsubEndpoint = pubsubEndpoint;
    }

    @Override
    public String getServiceUrl() {
        if (ObjectHelper.isNotEmpty(getPubsubEndpoint())) {
            return getServiceProtocol() + ":" + getPubsubEndpoint();
        }
        return null;
    }

    @Override
    public String getServiceProtocol() {
        return "pubsub";
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (getDestinationName() != null) {
            return Map.of("destinationName", getDestinationName());
        }
        return null;
    }

    @Override
    public HeaderFilterStrategy getHeaderFilterStrategy() {
        return headerFilterStrategy;
    }

    /**
     * To use a custom HeaderFilterStrategy to filter headers to and from Camel message.
     */
    @Override
    public void setHeaderFilterStrategy(HeaderFilterStrategy headerFilterStrategy) {
        this.headerFilterStrategy = headerFilterStrategy;
    }
}
