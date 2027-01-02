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

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.UUID;
import java.util.regex.Pattern;

import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.NoTypeConversionAvailableException;
import org.apache.camel.StreamCache;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.health.HealthCheckHelper;
import org.apache.camel.health.WritableHealthCheckRepository;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.URISupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.BatchResultErrorEntry;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.DeleteMessageResponse;
import software.amazon.awssdk.services.sqs.model.DeleteQueueRequest;
import software.amazon.awssdk.services.sqs.model.DeleteQueueResponse;
import software.amazon.awssdk.services.sqs.model.ListQueuesRequest;
import software.amazon.awssdk.services.sqs.model.ListQueuesResponse;
import software.amazon.awssdk.services.sqs.model.MessageAttributeValue;
import software.amazon.awssdk.services.sqs.model.PurgeQueueRequest;
import software.amazon.awssdk.services.sqs.model.PurgeQueueResponse;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequestEntry;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchResponse;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchResultEntry;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageResponse;

/**
 * A Producer which sends messages to the Amazon Web Service Simple Queue Service
 * <a href="http://aws.amazon.com/sqs/">AWS SQS</a>
 */
public class Sqs2Producer extends DefaultProducer {

    private static final Logger LOG = LoggerFactory.getLogger(Sqs2Producer.class);

    private static final int MAX_ATTRIBUTES = 10;
    private static final int MAX_BATCH_ENTRIES = 10;
    private static final String MAX_MESSAGE
            = "Number of message headers exceeded. At most " + MAX_ATTRIBUTES + " headers is allowed when sending to AWS SQS.";

    private transient String sqsProducerToString;
    private HealthCheck producerHealthCheck;
    private WritableHealthCheckRepository healthCheckRepository;

    public Sqs2Producer(Sqs2Endpoint endpoint) {
        super(endpoint);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        // health-check is optional so discover and resolve
        healthCheckRepository = HealthCheckHelper.getHealthCheckRepository(
                getEndpoint().getCamelContext(),
                "producers",
                WritableHealthCheckRepository.class);

        if (ObjectHelper.isNotEmpty(healthCheckRepository)) {
            String id = getEndpoint().getId();
            producerHealthCheck = new Sqs2ProducerHealthCheck(getEndpoint(), id);
            producerHealthCheck.setEnabled(getEndpoint().getComponent().isHealthCheckProducerEnabled());
            healthCheckRepository.addHealthCheck(producerHealthCheck);
        }
    }

    @Override
    protected void doStop() throws Exception {
        if (ObjectHelper.isNotEmpty(healthCheckRepository) && ObjectHelper.isNotEmpty(producerHealthCheck)) {
            healthCheckRepository.removeHealthCheck(producerHealthCheck);
            producerHealthCheck = null;
        }
        super.doStop();
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        Sqs2Operations operation = determineOperation(exchange);
        if (ObjectHelper.isEmpty(operation)) {
            processSingleMessage(exchange);
        } else {
            switch (operation) {
                case sendBatchMessage:
                    sendBatchMessage(getClient(), exchange);
                    break;
                case deleteMessage:
                    deleteMessage(getClient(), exchange);
                    break;
                case listQueues:
                    listQueues(getClient(), exchange);
                    break;
                case purgeQueue:
                    purgeQueue(getClient(), exchange);
                    break;
                case deleteQueue:
                    deleteQueue(getClient(), exchange);
                    break;
                default:
                    throw new IllegalArgumentException("Unsupported operation");
            }
        }
    }

    public void processSingleMessage(final Exchange exchange) {
        if (isFifoQueue(exchange) && ObjectHelper.isEmpty(getEndpoint().getConfiguration().getMessageGroupIdStrategy())) {
            throw new IllegalArgumentException("messageGroupIdStrategy must be set for FIFO queues.");
        }
        String body = exchange.getIn().getBody(String.class);
        SendMessageRequest.Builder request = SendMessageRequest.builder().queueUrl(getQueueUrl(exchange)).messageBody(body);
        request.messageAttributes(translateAttributes(exchange.getIn().getHeaders(), exchange));
        addDelay(request, exchange);
        configureFifoAttributes(request, exchange);

        LOG.trace("Sending request [{}] from exchange [{}]...", request, exchange);

        SendMessageResponse result = getClient().sendMessage(request.build());

        LOG.trace("Received result [{}]", result);

        Message message = getMessageForResponse(exchange);
        message.setHeader(Sqs2Constants.MESSAGE_ID, result.messageId());
        message.setHeader(Sqs2Constants.MD5_OF_BODY, result.md5OfMessageBody());
        message.setHeader(Sqs2Constants.SEQUENCE_NUMBER, result.sequenceNumber());
    }

    private void sendBatchMessage(SqsClient amazonSQS, Exchange exchange)
            throws NoTypeConversionAvailableException, InvalidPayloadException {
        if (isFifoQueue(exchange) && ObjectHelper.isEmpty(getEndpoint().getConfiguration().getMessageGroupIdStrategy())) {
            throw new IllegalArgumentException("messageGroupIdStrategy must be set for FIFO queues.");
        }
        if (exchange.getIn().getBody() instanceof Iterable) {
            Iterable<?> c = exchange.getIn().getBody(Iterable.class);
            List<SendMessageBatchRequestEntry> entries = new ArrayList<>();
            int index = 0;
            for (Object o : c) {
                SendMessageBatchRequestEntry.Builder entry = SendMessageBatchRequestEntry.builder();
                entry.id(UUID.randomUUID().toString());
                entry.messageAttributes(translateAttributes(exchange.getIn().getHeaders(), exchange));
                entry.messageBody(o instanceof String str
                        ? str : exchange.getContext().getTypeConverter().mandatoryConvertTo(String.class, exchange, o));
                addDelay(entry, exchange);
                configureFifoAttributes(entry, exchange, index++);
                entries.add(entry.build());
            }
            sendBatchEntries(amazonSQS, exchange, entries);
        } else if (isTextBody(exchange.getIn().getBody())) {
            String c = exchange.getIn().getMandatoryBody(String.class);
            // the separator is a plain string, not a regular expression
            String[] elements = c.split(Pattern.quote(getConfiguration().getBatchSeparator()));
            List<SendMessageBatchRequestEntry> entries = new ArrayList<>();
            int index = 0;
            for (String o : elements) {
                SendMessageBatchRequestEntry.Builder entry = SendMessageBatchRequestEntry.builder();
                entry.id(UUID.randomUUID().toString());
                entry.messageAttributes(translateAttributes(exchange.getIn().getHeaders(), exchange));
                entry.messageBody(o);
                addDelay(entry, exchange);
                configureFifoAttributes(entry, exchange, index++);
                entries.add(entry.build());
            }
            sendBatchEntries(amazonSQS, exchange, entries);
        } else {
            // a request built by the user is sent as it is, only the queue URL of the endpoint is filled in when it has none
            SendMessageBatchRequest req = exchange.getIn().getMandatoryBody(SendMessageBatchRequest.class);
            if (ObjectHelper.isEmpty(req.queueUrl())) {
                req = req.toBuilder().queueUrl(getQueueUrl(exchange)).build();
            }
            SendMessageBatchResponse result = amazonSQS.sendMessageBatch(req);
            Message message = getMessageForResponse(exchange);
            message.setBody(result);
            message.setHeader(Sqs2Constants.FAILED_MESSAGE_COUNT,
                    ObjectHelper.isNotEmpty(result.failed()) ? result.failed().size() : 0);
            message.setHeader(Sqs2Constants.SUCCESSFUL_MESSAGE_COUNT,
                    ObjectHelper.isNotEmpty(result.successful()) ? result.successful().size() : 0);
        }
    }

    private static boolean isTextBody(Object body) {
        // a String body, or a body that holds text (bytes or a stream), is split with the batchSeparator
        return body instanceof String || body instanceof byte[] || body instanceof InputStream
                || body instanceof StreamCache;
    }

    private void sendBatchEntries(SqsClient amazonSQS, Exchange exchange, List<SendMessageBatchRequestEntry> entries) {
        if (entries.isEmpty()) {
            return;
        }
        // the entries are sent in requests of 10, and the body holds the results of all the requests
        List<SendMessageBatchResultEntry> successful = new ArrayList<>();
        List<BatchResultErrorEntry> failed = new ArrayList<>();
        for (int i = 0; i < entries.size(); i += MAX_BATCH_ENTRIES) {
            List<SendMessageBatchRequestEntry> chunk = entries.subList(i, Math.min(i + MAX_BATCH_ENTRIES, entries.size()));
            SendMessageBatchRequest request = SendMessageBatchRequest.builder()
                    .queueUrl(getQueueUrl(exchange))
                    .entries(chunk)
                    .build();
            SendMessageBatchResponse result = amazonSQS.sendMessageBatch(request);
            if (ObjectHelper.isNotEmpty(result.successful())) {
                successful.addAll(result.successful());
            }
            if (ObjectHelper.isNotEmpty(result.failed())) {
                failed.addAll(result.failed());
            }
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(SendMessageBatchResponse.builder().successful(successful).failed(failed).build());
        message.setHeader(Sqs2Constants.FAILED_MESSAGE_COUNT, failed.size());
        message.setHeader(Sqs2Constants.SUCCESSFUL_MESSAGE_COUNT, successful.size());
    }

    private void deleteMessage(SqsClient amazonSQS, Exchange exchange) {
        String receiptHandle = exchange.getIn().getHeader(Sqs2Constants.RECEIPT_HANDLE, String.class);
        DeleteMessageRequest.Builder request = DeleteMessageRequest.builder();
        request.queueUrl(getQueueUrl(exchange));
        if (ObjectHelper.isEmpty(receiptHandle)) {
            throw new IllegalArgumentException("Receipt Handle must be specified for the operation deleteMessage");
        }
        request.receiptHandle(receiptHandle);
        DeleteMessageResponse result = amazonSQS.deleteMessage(request.build());
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    private void listQueues(SqsClient amazonSQS, Exchange exchange) {
        ListQueuesRequest.Builder request = ListQueuesRequest.builder();
        String prefix = exchange.getIn().getHeader(Sqs2Constants.SQS_QUEUE_PREFIX, String.class);
        if (ObjectHelper.isNotEmpty(prefix)) {
            request.queueNamePrefix(prefix);
        }
        String nextToken = exchange.getIn().getHeader(Sqs2Constants.NEXT_TOKEN, String.class);
        if (ObjectHelper.isNotEmpty(nextToken)) {
            request.nextToken(nextToken);
        }
        Integer maxResults = exchange.getIn().getHeader(Sqs2Constants.MAX_RESULTS, Integer.class);
        if (ObjectHelper.isNotEmpty(maxResults)) {
            request.maxResults(maxResults);
        }
        ListQueuesResponse result = amazonSQS.listQueues(request.build());
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
        message.setHeader(Sqs2Constants.NEXT_TOKEN, result.nextToken());
        message.setHeader(Sqs2Constants.IS_TRUNCATED, ObjectHelper.isNotEmpty(result.nextToken()));
    }

    private void purgeQueue(SqsClient amazonSQS, Exchange exchange) {
        PurgeQueueRequest.Builder request = PurgeQueueRequest.builder();
        request.queueUrl(getQueueUrl(exchange));
        PurgeQueueResponse result = amazonSQS.purgeQueue(request.build());
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    private void deleteQueue(SqsClient amazonSQS, Exchange exchange) {
        DeleteQueueRequest.Builder request = DeleteQueueRequest.builder();
        request.queueUrl(getQueueUrl(exchange));
        DeleteQueueResponse result = amazonSQS.deleteQueue(request.build());
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    private void configureFifoAttributes(SendMessageRequest.Builder request, Exchange exchange) {
        if (isFifoQueue(exchange)) {
            // use strategies
            if (ObjectHelper.isNotEmpty(getEndpoint().getConfiguration().getMessageGroupIdStrategy())) {
                MessageGroupIdStrategy messageGroupIdStrategy = getEndpoint().getConfiguration().getMessageGroupIdStrategy();
                String messageGroupId = messageGroupIdStrategy.getMessageGroupId(exchange);
                request.messageGroupId(messageGroupId);
            }

            if (ObjectHelper.isNotEmpty(getEndpoint().getConfiguration().getMessageDeduplicationIdStrategy())) {
                MessageDeduplicationIdStrategy messageDeduplicationIdStrategy
                        = getEndpoint().getConfiguration().getMessageDeduplicationIdStrategy();
                String messageDeduplicationId = messageDeduplicationIdStrategy.getMessageDeduplicationId(exchange);
                request.messageDeduplicationId(messageDeduplicationId);
            }

        }
    }

    private void configureFifoAttributes(SendMessageBatchRequestEntry.Builder request, Exchange exchange, int index) {
        if (isFifoQueue(exchange)) {
            // use strategies
            if (ObjectHelper.isNotEmpty(getEndpoint().getConfiguration().getMessageGroupIdStrategy())) {
                MessageGroupIdStrategy messageGroupIdStrategy = getEndpoint().getConfiguration().getMessageGroupIdStrategy();
                String messageGroupId = messageGroupIdStrategy.getMessageGroupId(exchange);
                request.messageGroupId(messageGroupId);
            }

            if (ObjectHelper.isNotEmpty(getEndpoint().getConfiguration().getMessageDeduplicationIdStrategy())) {
                MessageDeduplicationIdStrategy messageDeduplicationIdStrategy
                        = getEndpoint().getConfiguration().getMessageDeduplicationIdStrategy();
                String messageDeduplicationId = messageDeduplicationIdStrategy.getMessageDeduplicationId(exchange);
                // Every entry of a batch is built from the same Exchange, so the strategy returns the
                // same id for all of them. Append the entry position to give each message in the batch a
                // distinct, deterministic deduplication id; otherwise a FIFO queue drops all but the
                // first. A null id (e.g. content-based deduplication) is left unset.
                if (messageDeduplicationId != null) {
                    request.messageDeduplicationId(messageDeduplicationId + "-" + index);
                }
            }

        }
    }

    private void addDelay(SendMessageRequest.Builder request, Exchange exchange) {
        if (getEndpoint().getConfiguration().isDelayQueue() || isFifoQueue(exchange)) {
            return;
        }
        Integer headerValue = exchange.getIn().getHeader(Sqs2Constants.DELAY_HEADER, Integer.class);
        Integer delayValue;
        if (ObjectHelper.isEmpty(headerValue)) {
            LOG.trace("Using the config delay");
            delayValue = getEndpoint().getConfiguration().getDelaySeconds();
        } else {
            LOG.trace("Using the header delay");
            delayValue = headerValue;
        }
        LOG.trace("found delay: {}", delayValue);
        if (ObjectHelper.isNotEmpty(delayValue)) {
            request.delaySeconds(delayValue);
        }
    }

    private void addDelay(SendMessageBatchRequestEntry.Builder request, Exchange exchange) {
        if (getEndpoint().getConfiguration().isDelayQueue() || isFifoQueue(exchange)) {
            return;
        }
        Integer headerValue = exchange.getIn().getHeader(Sqs2Constants.DELAY_HEADER, Integer.class);
        Integer delayValue;
        if (ObjectHelper.isEmpty(headerValue)) {
            LOG.trace("Using the config delay");
            delayValue = getEndpoint().getConfiguration().getDelaySeconds();
        } else {
            LOG.trace("Using the header delay");
            delayValue = headerValue;
        }
        LOG.trace("found delay: {}", delayValue);
        if (ObjectHelper.isNotEmpty(delayValue)) {
            request.delaySeconds(delayValue);
        }
    }

    protected SqsClient getClient() {
        return getEndpoint().getClient();
    }

    protected String getQueueUrl() {
        return getEndpoint().getQueueUrl();
    }

    /**
     * The URL of the queue for this message: the queue of the CamelAwsSqsOverrideQueueName header, else the queue of
     * the endpoint.
     */
    private String getQueueUrl(Exchange exchange) {
        String queueName = getOverrideQueueName(exchange);
        if (queueName != null) {
            return getEndpoint().getQueueUrl(queueName);
        }
        if (getEndpoint().isQueueNameExpression()) {
            throw new IllegalArgumentException(
                    "The queue name " + getConfiguration().getQueueName() + " is an expression, which to does not evaluate:"
                                               + " use toD, or set the " + Sqs2Constants.OVERRIDE_QUEUE_NAME + " header");
        }
        return getQueueUrl();
    }

    private static String getOverrideQueueName(Exchange exchange) {
        String queueName = exchange.getIn().getHeader(Sqs2Constants.OVERRIDE_QUEUE_NAME, String.class);
        return ObjectHelper.isNotEmpty(queueName) ? queueName : null;
    }

    private boolean isFifoQueue(Exchange exchange) {
        String queueName = getOverrideQueueName(exchange);
        return queueName != null ? Sqs2Configuration.isFifoQueue(queueName) : getConfiguration().isFifoQueue();
    }

    protected Sqs2Configuration getConfiguration() {
        return getEndpoint().getConfiguration();
    }

    @Override
    public Sqs2Endpoint getEndpoint() {
        return (Sqs2Endpoint) super.getEndpoint();
    }

    @Override
    public String toString() {
        if (ObjectHelper.isEmpty(sqsProducerToString)) {
            sqsProducerToString = "SqsProducer[" + URISupport.sanitizeUri(getEndpoint().getEndpointUri()) + "]";
        }
        return sqsProducerToString;
    }

    Map<String, MessageAttributeValue> translateAttributes(Map<String, Object> headers, Exchange exchange) {
        Map<String, MessageAttributeValue> result = new HashMap<>();
        HeaderFilterStrategy headerFilterStrategy = getEndpoint().getHeaderFilterStrategy();
        for (Entry<String, Object> entry : headers.entrySet()) {
            // only put the message header which is not filtered into the
            // message attribute
            if (!headerFilterStrategy.applyFilterToCamelHeaders(entry.getKey(), entry.getValue(), exchange)) {
                // a header whose value cannot be sent as a message attribute is dropped, and does not count
                MessageAttributeValue mav = Sqs2MessageHelper.toMessageAttributeValue(entry.getValue());
                if (ObjectHelper.isEmpty(mav)) {
                    continue;
                }
                // We are going to put the first MAX_ATTRIBUTES headers, because this is the maximum Attributes an SQS Message could accept
                if (result.size() < MAX_ATTRIBUTES) {
                    result.put(entry.getKey(), mav);
                } else {
                    String action = getConfiguration().getMessageHeaderExceededLimit();
                    if ("WARN".equalsIgnoreCase(action) || "WARN_ONCE".equalsIgnoreCase(action)) {
                        LOG.warn("Cannot put message header with key={} due: {}", entry.getKey(), MAX_MESSAGE);
                        if ("WARN_ONCE".equalsIgnoreCase(action)) {
                            break;
                        }
                    } else if ("IGNORE".equalsIgnoreCase(action)) {
                        break;
                    } else if ("FAIL".equalsIgnoreCase(action)) {
                        throw new IllegalArgumentException(MAX_MESSAGE);
                    }
                }
            }
        }
        return result;
    }

    public static Message getMessageForResponse(final Exchange exchange) {
        return exchange.getMessage();
    }

    private Sqs2Operations determineOperation(Exchange exchange) {
        Sqs2Operations operation = exchange.getIn().getHeader(Sqs2Constants.SQS_OPERATION, Sqs2Operations.class);
        if (ObjectHelper.isEmpty(operation)) {
            operation = getConfiguration().getOperation();
        }
        return operation;
    }
}
