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

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.clock.Clock;
import org.apache.camel.component.aws2.sqs.client.Sqs2ClientFactory;
import org.apache.camel.spi.*;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.support.LRUCacheFactory;
import org.apache.camel.support.LanguageSupport;
import org.apache.camel.support.MonotonicClock;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.support.ScheduledPollEndpoint;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.ObjectHelper;
import org.apache.commons.io.IOUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.CreateQueueRequest;
import software.amazon.awssdk.services.sqs.model.CreateQueueResponse;
import software.amazon.awssdk.services.sqs.model.GetQueueUrlRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueUrlResponse;
import software.amazon.awssdk.services.sqs.model.ListQueuesRequest;
import software.amazon.awssdk.services.sqs.model.ListQueuesResponse;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;
import software.amazon.awssdk.services.sqs.model.QueueDoesNotExistException;
import software.amazon.awssdk.services.sqs.model.SetQueueAttributesRequest;
import software.amazon.awssdk.services.sqs.model.SqsException;

/**
 * Send messages to and receive messages from a queue of Amazon Simple Queue Service (SQS).
 */
@UriEndpoint(firstVersion = "3.1.0", scheme = "aws2-sqs", title = "AWS Simple Queue Service (SQS)",
             syntax = "aws2-sqs:queueNameOrArn", category = { Category.CLOUD, Category.MESSAGING },
             headersClass = Sqs2Constants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String",
                                   description = "The body of the SQS message"),
           producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  byOption = @BodyType.When(option = "operation", value = "sendBatchMessage",
                                                            carriers = { Carrier.LIST, Carrier.TEXT, Carrier.POJO }),
                                  description = "The body of the message to send, as text: bytes, a stream or a file are read"
                                                + " as text, and a Map or a POJO is sent as its toString(): marshal it first."
                                                + " sendBatchMessage takes a List of text, text that batchSeparator splits, or"
                                                + " a SendMessageBatchRequest"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "sendBatchMessage",
                                                          carriers = Carrier.POJO,
                                                          javaType = "software.amazon.awssdk.services.sqs.model.SendMessageBatchResponse"),
                                           @BodyType.When(option = "operation", value = "deleteMessage",
                                                          carriers = Carrier.POJO,
                                                          javaType = "software.amazon.awssdk.services.sqs.model.DeleteMessageResponse"),
                                           @BodyType.When(option = "operation", value = "listQueues", carriers = Carrier.POJO,
                                                          javaType = "software.amazon.awssdk.services.sqs.model.ListQueuesResponse"),
                                           @BodyType.When(option = "operation", value = "purgeQueue", carriers = Carrier.POJO,
                                                          javaType = "software.amazon.awssdk.services.sqs.model.PurgeQueueResponse"),
                                           @BodyType.When(option = "operation", value = "deleteQueue", carriers = Carrier.POJO,
                                                          javaType = "software.amazon.awssdk.services.sqs.model.DeleteQueueResponse") },
                                   description = "Unchanged for a send, with the id of the message in a header; the response"
                                                 + " of the AWS SDK for the other operations"))
public class Sqs2Endpoint extends ScheduledPollEndpoint implements HeaderFilterStrategyAware, EndpointServiceLocation {

    private static final Logger LOG = LoggerFactory.getLogger(Sqs2Endpoint.class);

    private SqsClient client;
    private final Lock queueUrlLock = new ReentrantLock();
    private volatile String queueUrl;
    // the URLs of the queues that messages name with the CamelAwsSqsOverrideQueueName header, by the queue name
    private final Map<String, String> overrideQueueUrls = LRUCacheFactory.newLRUCache(1000);
    private Clock clock = new MonotonicClock();

    @UriPath(description = "The name of the queue, or its ARN in the form arn:aws:sqs:region:account:name, which also sets"
                           + " the region and queueOwnerAWSAccountId options. For a name, the endpoint looks up the URL of the"
                           + " queue when it starts, unless queueUrl is set, and creates the queue if autoCreateQueue is true"
                           + " and none exists. A queue whose name ends with .fifo is a FIFO queue.")
    @Metadata(required = true)
    private String queueNameOrArn; // to support component docs
    @UriParam
    private Sqs2Configuration configuration;
    @UriParam(label = "consumer", defaultValue = "10",
              description = "The maximum number of messages to receive in each poll. A receive request returns at most 10"
                            + " messages, so a value above 10 is split into several receive requests of at most 10 messages"
                            + " each, of which up to concurrentRequestLimit run at the same time, and 0 or a negative value"
                            + " receives one message per poll. The messages of a poll are routed one after the other, and the"
                            + " visibility timeout of each one runs from its receive: with a slow route, enable"
                            + " extendMessageVisibility together with visibilityTimeout, or use a visibility timeout that"
                            + " covers the whole poll.")
    private int maxMessagesPerPoll = 10;
    @UriParam(description = "To use a custom HeaderFilterStrategy to choose which headers the producer sends as message"
                            + " attributes, and which received message attributes the consumer sets as headers. The default"
                            + " skips the names that start with Camel or camel, and the breadcrumbId header when sending. The"
                            + " producer sends a header only if its value is a non-empty String, a Number, Boolean, Date,"
                            + " byte[] or ByteBuffer.")
    private HeaderFilterStrategy headerFilterStrategy;

    public Sqs2Endpoint(String uri, Sqs2Component component, Sqs2Configuration configuration) {
        super(uri, component);
        this.configuration = configuration;
    }

    @Override
    public HeaderFilterStrategy getHeaderFilterStrategy() {
        return headerFilterStrategy;
    }

    /**
     * To use a custom HeaderFilterStrategy to choose which headers the producer sends as message attributes, and which
     * received message attributes the consumer sets as headers. The default skips the names that start with Camel or
     * camel, and the breadcrumbId header when sending. The producer sends a header only if its value is a non-empty
     * String, a Number, Boolean, Date, byte[] or ByteBuffer.
     */
    @Override
    public void setHeaderFilterStrategy(HeaderFilterStrategy strategy) {
        this.headerFilterStrategy = strategy;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new Sqs2Producer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        if (isQueueNameExpression()) {
            throw new IllegalArgumentException(
                    "The consumer needs the name of a queue, not an expression: " + configuration.getQueueName());
        }
        Sqs2Consumer consumer = new Sqs2Consumer(this, processor);
        configureConsumer(consumer);
        consumer.setMaxMessagesPerPoll(maxMessagesPerPoll);
        return consumer;
    }

    @Override
    public Sqs2Component getComponent() {
        return (Sqs2Component) super.getComponent();
    }

    private boolean isDefaultAwsHost() {
        return configuration.getAmazonAWSHost().equals("amazonaws.com");
    }

    /*
     * If using a different AWS host, do not assume specific parts of the AWS
     * host and, instead, just return whatever is provided as the host.
     */
    private String getFullyQualifiedAWSHost() {
        String host = configuration.getAmazonAWSHost();
        host = FileUtil.stripTrailingSeparator(host);

        if (isDefaultAwsHost()) {
            return "sqs." + Region.of(configuration.getRegion()).id() + "." + host;
        }

        return host;
    }

    /*
     * Gets the base endpoint for AWS (ie.: http(s)://host:port.
     *
     * Do not confuse with other Camel endpoint methods: this one is named after AWS'
     * own endpoint terminology and can also be used for the endpoint override in the
     * client builder.
     */
    private String getAwsEndpointUri() {
        return configuration.getProtocol() + "://" + getFullyQualifiedAWSHost();
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        client = ObjectHelper.isNotEmpty(configuration.getAmazonSQSClient())
                ? configuration.getAmazonSQSClient() : Sqs2ClientFactory.getSqsClient(configuration);

        // check the setting the headerFilterStrategy
        if (ObjectHelper.isEmpty(headerFilterStrategy)) {
            headerFilterStrategy = new Sqs2HeaderFilterStrategy();
        }

        if (ObjectHelper.isNotEmpty(configuration.getQueueUrl())) {
            queueUrl = configuration.getQueueUrl();
            LOG.debug("Using Amazon SQS queue url: {}", queueUrl);
            updateQueueAttributes(client, configuration.getQueueName(), queueUrl);
        } else if (isQueueNameExpression()) {
            LOG.debug("Queue name [{}] is an expression, so each message names its queue", configuration.getQueueName());
        } else {
            queueUrl = initQueue(configuration.getQueueName());
        }
    }

    /**
     * Whether the queue name is the text of an expression, such as <tt>${header.queue}</tt>, as it is for the endpoint
     * that an optimised toD uses for all its queues. Such an endpoint has no queue of its own.
     */
    boolean isQueueNameExpression() {
        return ObjectHelper.isEmpty(configuration.getQueueUrl())
                && LanguageSupport.hasSimpleFunction(configuration.getQueueName());
    }

    /**
     * Finds the URL of the queue, creates the queue if it does not exist and autoCreateQueue is true, or else updates
     * the attributes of the queue that are set as options.
     *
     * @return the URL of the queue, or <tt>null</tt> if the queue does not exist
     */
    private String initQueue(String queueName) throws IOException {
        String url;
        // If both region and Account ID is provided the queue URL can be
        // built manually.
        // This allows accessing queues where you don't have permission to
        // list queues or query queues
        if (ObjectHelper.isNotEmpty(configuration.getRegion())
                && ObjectHelper.isNotEmpty(configuration.getQueueOwnerAWSAccountId())) {
            url = getAwsEndpointUri() + "/" + configuration.getQueueOwnerAWSAccountId() + "/" + queueName;
        } else if (ObjectHelper.isNotEmpty(configuration.getQueueOwnerAWSAccountId())) {
            GetQueueUrlRequest.Builder getQueueUrlRequest = GetQueueUrlRequest.builder();
            getQueueUrlRequest.queueName(queueName);
            getQueueUrlRequest.queueOwnerAWSAccountId(configuration.getQueueOwnerAWSAccountId());
            GetQueueUrlResponse getQueueUrlResult = client.getQueueUrl(getQueueUrlRequest.build());
            url = getQueueUrlResult.queueUrl();
        } else {
            url = findQueueUrl(queueName);
        }

        if (ObjectHelper.isEmpty(url) && configuration.isAutoCreateQueue()) {
            url = createQueue(client, queueName);
        } else {
            LOG.debug("Using Amazon SQS queue url: {}", url);
            updateQueueAttributes(client, queueName, url);
        }
        return url;
    }

    private String findQueueUrl(String queueName) {
        // check whether the queue already exists
        String queueNamePath = "/" + queueName;
        ListQueuesRequest.Builder listQueuesRequestBuilder
                = ListQueuesRequest.builder().maxResults(1000).queueNamePrefix(queueName);

        for (;;) {
            ListQueuesResponse listQueuesResult = client.listQueues(listQueuesRequestBuilder.build());
            for (String url : listQueuesResult.queueUrls()) {
                if (url.endsWith(queueNamePath)) {
                    LOG.trace("Queue available at '{}'.", url);
                    return url;
                }
            }

            String token = listQueuesResult.nextToken();
            if (ObjectHelper.isEmpty(token)) {
                return null;
            }

            listQueuesRequestBuilder = listQueuesRequestBuilder.nextToken(token);
        }
    }

    private static String existingQueueUrl(SqsClient client, String queueName) {
        LOG.trace("Checking if queue '{}' exists", queueName);

        GetQueueUrlRequest getQueueUrlRequest = GetQueueUrlRequest.builder()
                .queueName(queueName)
                .build();
        try {
            String url = client.getQueueUrl(getQueueUrlRequest).queueUrl();
            LOG.trace("Queue '{}' exists and its URL is '{}'", queueName, url);

            return url;

        } catch (QueueDoesNotExistException e) {
            LOG.trace("Queue '{}' does not exist", queueName);

            return null;
        }
    }

    protected void createQueue(SqsClient client) throws IOException {
        queueUrl = createQueue(client, configuration.getQueueName());
    }

    private String createQueue(SqsClient client, String queueName) throws IOException {
        String url = existingQueueUrl(client, queueName);
        if (url != null) {
            return url;
        }

        LOG.trace("Creating the a queue named '{}'", queueName);

        // creates a new queue, or returns the URL of an existing one
        CreateQueueRequest.Builder request = CreateQueueRequest.builder().queueName(queueName);
        Map<QueueAttributeName, String> attributes = new EnumMap<>(QueueAttributeName.class);
        if (Sqs2Configuration.isFifoQueue(queueName)) {
            attributes.put(QueueAttributeName.FIFO_QUEUE, String.valueOf(true));
            boolean useContentBasedDeduplication
                    = getConfiguration().getMessageDeduplicationIdStrategy() instanceof NullMessageDeduplicationIdStrategy;
            attributes.put(QueueAttributeName.CONTENT_BASED_DEDUPLICATION, String.valueOf(useContentBasedDeduplication));
        }
        if (ObjectHelper.isNotEmpty(getConfiguration().getDefaultVisibilityTimeout())) {
            attributes.put(QueueAttributeName.VISIBILITY_TIMEOUT,
                    String.valueOf(getConfiguration().getDefaultVisibilityTimeout()));
        }
        if (ObjectHelper.isNotEmpty(getConfiguration().getMaximumMessageSize())) {
            attributes.put(QueueAttributeName.MAXIMUM_MESSAGE_SIZE, String.valueOf(getConfiguration().getMaximumMessageSize()));
        }
        if (ObjectHelper.isNotEmpty(getConfiguration().getMessageRetentionPeriod())) {
            attributes.put(QueueAttributeName.MESSAGE_RETENTION_PERIOD,
                    String.valueOf(getConfiguration().getMessageRetentionPeriod()));
        }
        if (ObjectHelper.isNotEmpty(getConfiguration().getPolicy())) {
            InputStream s = ResourceHelper.resolveMandatoryResourceAsInputStream(this.getCamelContext(),
                    getConfiguration().getPolicy());
            String policy = IOUtils.toString(s, Charset.defaultCharset());
            attributes.put(QueueAttributeName.POLICY, policy);
        }
        if (ObjectHelper.isNotEmpty(getConfiguration().getReceiveMessageWaitTimeSeconds())) {
            attributes.put(QueueAttributeName.RECEIVE_MESSAGE_WAIT_TIME_SECONDS,
                    String.valueOf(getConfiguration().getReceiveMessageWaitTimeSeconds()));
        }
        if (ObjectHelper.isNotEmpty(getConfiguration().getDelaySeconds()) && getConfiguration().isDelayQueue()) {
            attributes.put(QueueAttributeName.DELAY_SECONDS, String.valueOf(getConfiguration().getDelaySeconds()));
        }
        if (ObjectHelper.isNotEmpty(getConfiguration().getRedrivePolicy())) {
            attributes.put(QueueAttributeName.REDRIVE_POLICY, getConfiguration().getRedrivePolicy());
        }
        if (getConfiguration().isServerSideEncryptionEnabled()) {
            if (ObjectHelper.isNotEmpty(getConfiguration().getKmsMasterKeyId())) {
                attributes.put(QueueAttributeName.KMS_MASTER_KEY_ID, getConfiguration().getKmsMasterKeyId());
            }
            if (ObjectHelper.isNotEmpty(getConfiguration().getKmsDataKeyReusePeriodSeconds())) {
                attributes.put(QueueAttributeName.KMS_DATA_KEY_REUSE_PERIOD_SECONDS,
                        String.valueOf(getConfiguration().getKmsDataKeyReusePeriodSeconds()));
            }
        }
        LOG.trace("Trying to create queue [{}] with request [{}]...", queueName, request);
        request.attributes(attributes);

        try {
            CreateQueueResponse queueResult = client.createQueue(request.build());
            url = queueResult.queueUrl();
        } catch (SqsException e) {
            url = existingQueueUrl(client, queueName);
            if (url != null) {
                LOG.warn("The queue may have been created since last check and could not be created");
                LOG.debug("AWS SDK error preventing queue creation: {}", e.getMessage(), e);
            } else {
                throw e;
            }
        }

        LOG.trace("Queue created and available at: {}", url);
        return url;
    }

    private void updateQueueAttributes(SqsClient client, String queueName, String queueUrl) throws IOException {
        SetQueueAttributesRequest.Builder request = SetQueueAttributesRequest.builder().queueUrl(queueUrl);
        Map<QueueAttributeName, String> attributes = new EnumMap<>(QueueAttributeName.class);
        if (ObjectHelper.isNotEmpty(getConfiguration().getDefaultVisibilityTimeout())) {
            attributes.put(QueueAttributeName.VISIBILITY_TIMEOUT,
                    String.valueOf(getConfiguration().getDefaultVisibilityTimeout()));
        }
        if (ObjectHelper.isNotEmpty(getConfiguration().getMaximumMessageSize())) {
            attributes.put(QueueAttributeName.MAXIMUM_MESSAGE_SIZE, String.valueOf(getConfiguration().getMaximumMessageSize()));
        }
        if (ObjectHelper.isNotEmpty(getConfiguration().getMessageRetentionPeriod())) {
            attributes.put(QueueAttributeName.MESSAGE_RETENTION_PERIOD,
                    String.valueOf(getConfiguration().getMessageRetentionPeriod()));
        }
        if (ObjectHelper.isNotEmpty(getConfiguration().getPolicy())) {
            InputStream s = ResourceHelper.resolveMandatoryResourceAsInputStream(this.getCamelContext(),
                    getConfiguration().getPolicy());
            String policy = IOUtils.toString(s, Charset.defaultCharset());
            attributes.put(QueueAttributeName.POLICY, policy);
        }
        if (ObjectHelper.isNotEmpty(getConfiguration().getReceiveMessageWaitTimeSeconds())) {
            attributes.put(QueueAttributeName.RECEIVE_MESSAGE_WAIT_TIME_SECONDS,
                    String.valueOf(getConfiguration().getReceiveMessageWaitTimeSeconds()));
        }
        if (ObjectHelper.isNotEmpty(getConfiguration().getDelaySeconds()) && getConfiguration().isDelayQueue()) {
            attributes.put(QueueAttributeName.DELAY_SECONDS, String.valueOf(getConfiguration().getDelaySeconds()));
        }
        if (ObjectHelper.isNotEmpty(getConfiguration().getRedrivePolicy())) {
            attributes.put(QueueAttributeName.REDRIVE_POLICY, getConfiguration().getRedrivePolicy());
        }
        if (getConfiguration().isServerSideEncryptionEnabled()) {
            if (ObjectHelper.isNotEmpty(getConfiguration().getKmsMasterKeyId())) {
                attributes.put(QueueAttributeName.KMS_MASTER_KEY_ID, getConfiguration().getKmsMasterKeyId());
            }
            if (ObjectHelper.isNotEmpty(getConfiguration().getKmsDataKeyReusePeriodSeconds())) {
                attributes.put(QueueAttributeName.KMS_DATA_KEY_REUSE_PERIOD_SECONDS,
                        String.valueOf(getConfiguration().getKmsDataKeyReusePeriodSeconds()));
            }
        }
        if (!attributes.isEmpty()) {
            if (ObjectHelper.isEmpty(queueUrl)) {
                throw new IllegalStateException(
                        "Cannot set the queue attributes of the queue " + queueName
                                                + ": no queue with this name was found. Create the queue, set autoCreateQueue=true,"
                                                + " or set queueUrl.");
            }
            request.attributes(attributes);
            LOG.trace("Updating queue '{}' with the provided queue attributes...", queueName);
            client.setQueueAttributes(request.build());
            LOG.trace("Queue '{}' updated and available at {}'", queueName, queueUrl);
        }
    }

    @Override
    public void doStop() throws Exception {
        if (ObjectHelper.isEmpty(configuration.getAmazonSQSClient())) {
            if (ObjectHelper.isNotEmpty(client)) {
                client.close();
            }
        }
        super.doStop();
    }

    public Sqs2Configuration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(Sqs2Configuration configuration) {
        this.configuration = configuration;
    }

    public SqsClient getClient() {
        return client;
    }

    public void setClient(SqsClient client) {
        this.client = client;
    }

    /**
     * If queue does not exist during endpoint initialization, the queueUrl has to be initialized again. See
     * https://issues.apache.org/jira/browse/CAMEL-18968 for more details.
     */
    protected String getQueueUrl() {
        String url = queueUrl;
        if (url == null && !isQueueNameExpression()) {
            queueUrlLock.lock();
            try {
                url = queueUrl;
                if (url == null) {
                    LOG.trace("Queue url was not initialized during the start of the component. Initializing again.");
                    url = findQueueUrl(configuration.getQueueName());
                    queueUrl = url;
                }
            } finally {
                queueUrlLock.unlock();
            }
        }
        return url;
    }

    /**
     * The URL of another queue than the one of this endpoint, which is set up as if it was the queue of an endpoint
     * with the same options: it is looked up, and created or updated, the first time it is used.
     *
     * @throws QueueDoesNotExistException if there is no queue with this name
     */
    String getQueueUrl(String queueName) {
        String url = overrideQueueUrls.get(queueName);
        if (url == null) {
            queueUrlLock.lock();
            try {
                url = overrideQueueUrls.get(queueName);
                if (url == null) {
                    url = initQueue(queueName);
                    if (ObjectHelper.isEmpty(url)) {
                        // not remembered, as the queue can be created later
                        throw QueueDoesNotExistException.builder()
                                .message("The queue " + queueName + " does not exist").build();
                    }
                    overrideQueueUrls.put(queueName, url);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            } finally {
                queueUrlLock.unlock();
            }
        }
        return url;
    }

    public int getMaxMessagesPerPoll() {
        return maxMessagesPerPoll;
    }

    /**
     * The maximum number of messages to receive in each poll. A receive request returns at most 10 messages, so a value
     * above 10 is split into several receive requests of at most 10 messages each, of which up to
     * concurrentRequestLimit run at the same time, and 0 or a negative value receives one message per poll. The
     * messages of a poll are routed one after the other, and the visibility timeout of each one runs from its receive:
     * with a slow route, enable extendMessageVisibility together with visibilityTimeout, or use a visibility timeout
     * that covers the whole poll.
     */
    public void setMaxMessagesPerPoll(int maxMessagesPerPoll) {
        this.maxMessagesPerPoll = maxMessagesPerPoll;
    }

    @Override
    public String getServiceUrl() {
        if (!configuration.isOverrideEndpoint()) {
            if (ObjectHelper.isNotEmpty(configuration.getRegion())) {
                return configuration.getRegion();
            }
        } else if (ObjectHelper.isNotEmpty(configuration.getUriEndpointOverride())) {
            return configuration.getUriEndpointOverride();
        } else if (ObjectHelper.isNotEmpty(configuration.getQueueUrl())) {
            return configuration.getQueueUrl();
        }
        return null;
    }

    @Override
    public String getServiceProtocol() {
        return "sqs";
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        HashMap<String, String> metadata = new HashMap<>();
        if (ObjectHelper.isNotEmpty(configuration.getQueueName())) {
            metadata.put("queueName", configuration.getQueueName());
        }
        return metadata;
    }

    Clock getClock() {
        return clock;
    }

    void setClock(Clock clock) {
        this.clock = Objects.requireNonNull(clock);
    }
}
