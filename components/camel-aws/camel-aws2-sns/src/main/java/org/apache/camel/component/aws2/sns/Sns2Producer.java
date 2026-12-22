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

import java.nio.ByteBuffer;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.stream.Collectors;

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.health.HealthCheckHelper;
import org.apache.camel.health.WritableHealthCheckRepository;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.json.Jsoner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.sns.model.*;

/**
 * A Producer which sends messages to the Amazon Web Service Simple Notification Service
 * <a href="http://aws.amazon.com/sns/">AWS SNS</a>
 */
public class Sns2Producer extends DefaultProducer {

    private static final Logger LOG = LoggerFactory.getLogger(Sns2Producer.class);
    public static final String TYPE_STRING = "String";
    public static final String TYPE_BINARY = "Binary";

    private transient String snsProducerToString;
    private HealthCheck producerHealthCheck;
    private WritableHealthCheckRepository healthCheckRepository;

    public Sns2Producer(Endpoint endpoint) {
        super(endpoint);
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        if (!getEndpoint().getConfiguration().isBatchEnabled()) {
            PublishRequest.Builder request = PublishRequest.builder();

            request.topicArn(getConfiguration().getTopicArn());
            request.subject(determineSubject(exchange));
            request.messageStructure(determineMessageStructure(exchange));
            request.message(exchange.getIn().getBody(String.class));
            request.messageAttributes(this.translateAttributes(exchange.getIn().getHeaders(), exchange));
            configureFifoAttributes(request, exchange);

            LOG.trace("Sending request [{}] from exchange [{}]...", request, exchange);

            PublishResponse result = getEndpoint().getSNSClient().publish(request.build());

            LOG.trace("Received result [{}]", result);

            Message message = getMessageForResponse(exchange);
            message.setHeader(Sns2Constants.MESSAGE_ID, result.messageId());
            message.setHeader(Sns2Constants.SEQUENCE_NUMBER, result.sequenceNumber());
        } else {
            PublishBatchRequest.Builder publishBatchRequestBuilder = PublishBatchRequest.builder();
            publishBatchRequestBuilder.topicArn(getConfiguration().getTopicArn());
            publishBatchRequestBuilder.publishBatchRequestEntries(exchange.getMessage().getBody(List.class));
            PublishBatchResponse response = getEndpoint().getSNSClient().publishBatch(publishBatchRequestBuilder.build());
            Message message = getMessageForResponse(exchange);
            message.setBody(response);
            message.setHeader(Sns2Constants.FAILED_MESSAGE_COUNT,
                    ObjectHelper.isNotEmpty(response.failed()) ? response.failed().size() : 0);
            message.setHeader(Sns2Constants.SUCCESSFUL_MESSAGE_COUNT,
                    ObjectHelper.isNotEmpty(response.successful()) ? response.successful().size() : 0);
        }
    }

    private String determineSubject(Exchange exchange) {
        String subject = exchange.getIn().getHeader(Sns2Constants.SUBJECT, String.class);
        if (ObjectHelper.isEmpty(subject)) {
            subject = getConfiguration().getSubject();
        }

        // AWS SNS has a maximum subject length of 100 characters
        if (subject != null && subject.length() > Sns2Constants.MAX_SUBJECT_LENGTH) {
            LOG.debug("Subject exceeds AWS SNS maximum length of {} characters, truncating from {} to {} characters",
                    Sns2Constants.MAX_SUBJECT_LENGTH, subject.length(), Sns2Constants.MAX_SUBJECT_LENGTH);
            subject = subject.substring(0, Sns2Constants.MAX_SUBJECT_LENGTH);
        }

        return subject;
    }

    private String determineMessageStructure(Exchange exchange) {
        String structure = exchange.getIn().getHeader(Sns2Constants.MESSAGE_STRUCTURE, String.class);
        if (ObjectHelper.isEmpty(structure)) {
            structure = getConfiguration().getMessageStructure();
        }

        return structure;
    }

    Map<String, MessageAttributeValue> translateAttributes(Map<String, Object> headers, Exchange exchange) {
        Map<String, MessageAttributeValue> result = new HashMap<>();
        HeaderFilterStrategy headerFilterStrategy = getEndpoint().getHeaderFilterStrategy();
        for (Entry<String, Object> entry : headers.entrySet()) {
            // only put the message header which is not filtered into the
            // message attribute
            if (!headerFilterStrategy.applyFilterToCamelHeaders(entry.getKey(), entry.getValue(), exchange)) {
                Object value = entry.getValue();
                if (value instanceof String stringValue && !stringValue.isEmpty()) {
                    MessageAttributeValue.Builder mav = MessageAttributeValue.builder();
                    mav.dataType(TYPE_STRING);
                    mav.stringValue(stringValue);
                    result.put(entry.getKey(), mav.build());
                } else if (value instanceof Number) {
                    MessageAttributeValue.Builder mav = MessageAttributeValue.builder();
                    mav.dataType(TYPE_STRING);
                    mav.stringValue(value.toString());
                    result.put(entry.getKey(), mav.build());
                } else if (value instanceof ByteBuffer byteBuffer) {
                    MessageAttributeValue.Builder mav = MessageAttributeValue.builder();
                    mav.dataType(TYPE_BINARY);
                    mav.binaryValue(SdkBytes.fromByteBuffer(byteBuffer));
                    result.put(entry.getKey(), mav.build());
                } else if (value instanceof byte[] byteArray) {
                    MessageAttributeValue.Builder mav = MessageAttributeValue.builder();
                    mav.dataType(TYPE_BINARY);
                    mav.binaryValue(SdkBytes.fromByteArray(byteArray));
                    result.put(entry.getKey(), mav.build());
                } else if (value instanceof Date) {
                    MessageAttributeValue.Builder mav = MessageAttributeValue.builder();
                    mav.dataType(TYPE_STRING);
                    mav.stringValue(value.toString());
                    result.put(entry.getKey(), mav.build());
                } else if (value instanceof List) {
                    String resultString = ((List<?>) value).stream()
                            .map(Sns2Producer::toStringArrayValue)
                            .collect(Collectors.joining(", "));
                    MessageAttributeValue.Builder mav = MessageAttributeValue.builder();
                    mav.dataType("String.Array");
                    mav.stringValue("[" + resultString + "]");
                    result.put(entry.getKey(), mav.build());
                } else {
                    // cannot translate the message header to message attribute
                    // value
                    LOG.warn("Cannot put the message header key={}, value={} into Sns MessageAttribute", entry.getKey(),
                            entry.getValue());
                }
            }
        }
        return result;
    }

    private static String toStringArrayValue(Object value) {
        boolean jsonPrimitive = value == null || value instanceof Boolean || value instanceof Number;
        if (value instanceof Double number) {
            jsonPrimitive = Double.isFinite(number);
        } else if (value instanceof Float number) {
            jsonPrimitive = Float.isFinite(number);
        }
        return jsonPrimitive ? Objects.toString(value) : "\"" + Jsoner.escape(value.toString()) + "\"";
    }

    private void configureFifoAttributes(PublishRequest.Builder request, Exchange exchange) {
        if (getEndpoint().getConfiguration().isFifoTopic()) {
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

    protected Sns2Configuration getConfiguration() {
        return getEndpoint().getConfiguration();
    }

    @Override
    public String toString() {
        if (ObjectHelper.isEmpty(snsProducerToString)) {
            snsProducerToString = "SnsProducer[" + URISupport.sanitizeUri(getEndpoint().getEndpointUri()) + "]";
        }
        return snsProducerToString;
    }

    @Override
    public Sns2Endpoint getEndpoint() {
        return (Sns2Endpoint) super.getEndpoint();
    }

    public static Message getMessageForResponse(final Exchange exchange) {
        return exchange.getMessage();
    }

    @Override
    protected void doStart() throws Exception {
        // Amazon SNS requires a message group ID for each message published to a FIFO topic
        // (a batch carries the message group ID in each of its entries)
        if (getConfiguration().isFifoTopic() && !getConfiguration().isBatchEnabled()
                && ObjectHelper.isEmpty(getConfiguration().getMessageGroupIdStrategy())) {
            throw new IllegalArgumentException(
                    "The topic " + getConfiguration().getTopicArn()
                                               + " is a FIFO topic, which requires a message group ID for each message."
                                               + " Set the option messageGroupIdStrategy.");
        }

        // health-check is optional so discover and resolve
        healthCheckRepository = HealthCheckHelper.getHealthCheckRepository(
                getEndpoint().getCamelContext(),
                "producers",
                WritableHealthCheckRepository.class);

        if (ObjectHelper.isNotEmpty(healthCheckRepository)) {
            String id = getEndpoint().getId();
            producerHealthCheck = new Sns2ProducerHealthCheck(getEndpoint(), id);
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
    }

}
