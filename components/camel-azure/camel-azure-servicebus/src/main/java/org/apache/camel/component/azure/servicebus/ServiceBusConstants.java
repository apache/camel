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
package org.apache.camel.component.azure.servicebus;

import org.apache.camel.spi.Metadata;

public final class ServiceBusConstants {
    private static final String HEADER_PREFIX = "CamelAzureServiceBus";
    // common headers, set by consumer and evaluated by producer

    // headers set by the consumer only
    /**
     * (producer) A map of application properties to set on the message, without the entries whose names
     * headerFilterStrategy filters, such as those that start with Camel. The headers that headerFilterStrategy lets
     * through are added to it, replacing an entry of the same name. A Content-Type entry also sets the content type of
     * the message. (consumer) The application properties of the received message.
     */
    @Metadata(label = "common",
              description = "(producer) A map of application properties to set on the message, without the entries whose"
                            + " names headerFilterStrategy filters, such as those that start with Camel. The headers that"
                            + " headerFilterStrategy lets through are added to it, replacing an entry of the same name. A"
                            + " Content-Type entry also sets the content type of the message. (consumer) The application"
                            + " properties of the received message.",
              javaType = "Map<String, Object>")
    public static final String APPLICATION_PROPERTIES = HEADER_PREFIX + "ApplicationProperties";
    /**
     * Gets the content type of the message.
     */
    @Metadata(label = "consumer", description = "Gets the content type of the message.", javaType = "String")
    public static final String CONTENT_TYPE = HEADER_PREFIX + "ContentType";
    /**
     * Gets the description for a message that has been dead-lettered.
     */
    @Metadata(label = "consumer", description = "Gets the description for a message that has been dead-lettered.",
              javaType = "String")
    public static final String DEAD_LETTER_ERROR_DESCRIPTION = HEADER_PREFIX + "DeadLetterErrorDescription";
    /**
     * Gets the reason a message was dead-lettered.
     */
    @Metadata(label = "consumer", description = "Gets the reason a message was dead-lettered.", javaType = "String")
    public static final String DEAD_LETTER_REASON = HEADER_PREFIX + "DeadLetterReason";
    /**
     * Gets the name of the queue or subscription that this message was enqueued on, before it was dead-lettered.
     */
    @Metadata(label = "consumer",
              description = "Gets the name of the queue or subscription that this message was enqueued on, before it was dead-lettered.",
              javaType = "String")
    public static final String DEAD_LETTER_SOURCE = HEADER_PREFIX + "DeadLetterSource";
    /**
     * Gets the number of the times this message was delivered to clients.
     */
    @Metadata(label = "consumer", description = "Gets the number of the times this message was delivered to clients.",
              javaType = "long")
    public static final String DELIVERY_COUNT = HEADER_PREFIX + "DeliveryCount";
    /**
     * Gets the enqueued sequence number assigned to a message by Service Bus.
     */
    @Metadata(label = "consumer", description = "Gets the enqueued sequence number assigned to a message by Service Bus.",
              javaType = "long")
    public static final String ENQUEUED_SEQUENCE_NUMBER = HEADER_PREFIX + "EnqueuedSequenceNumber";
    /**
     * Gets the datetime at which this message was enqueued in Azure Service Bus.
     */
    @Metadata(label = "consumer", description = "Gets the datetime at which this message was enqueued in Azure Service Bus.",
              javaType = "java.time.OffsetDateTime")
    public static final String ENQUEUED_TIME = HEADER_PREFIX + "EnqueuedTime";
    /**
     * Gets the datetime at which this message will expire.
     */
    @Metadata(label = "consumer", description = "Gets the datetime at which this message will expire.",
              javaType = "java.time.OffsetDateTime")
    public static final String EXPIRES_AT = HEADER_PREFIX + "ExpiresAt";
    /**
     * Gets the lock token for the current message.
     */
    @Metadata(label = "consumer", description = "Gets the lock token for the current message.", javaType = "String")
    public static final String LOCK_TOKEN = HEADER_PREFIX + "LockToken";
    /**
     * Gets the datetime at which the lock of this message expires.
     */
    @Metadata(label = "consumer", description = "Gets the datetime at which the lock of this message expires.",
              javaType = "java.time.OffsetDateTime")
    public static final String LOCKED_UNTIL = HEADER_PREFIX + "LockedUntil";
    /**
     * Gets the identifier for the message.
     */
    @Metadata(label = "consumer", description = "Gets the identifier for the message.", javaType = "String")
    public static final String MESSAGE_ID = HEADER_PREFIX + "MessageId";
    /**
     * The partition key of the received message, which a partitioned queue or topic uses to choose the partition.
     */
    @Metadata(label = "consumer",
              description = "The partition key of the received message, which a partitioned queue or topic uses to choose the partition.",
              javaType = "String")
    public static final String PARTITION_KEY = HEADER_PREFIX + "PartitionKey";
    /**
     * The name of the queue or topic the message was received from.
     */
    @Metadata(label = "consumer", description = "The name of the queue or topic the message was received from.",
              javaType = "String")
    public static final String TOPIC_OR_QUEUE_NAME = HEADER_PREFIX + "TopicOrQueueName";
    /**
     * The received message as an AmqpAnnotatedMessage, with all the sections of the AMQP message.
     */
    @Metadata(label = "consumer",
              description = "The received message as an AmqpAnnotatedMessage, with all the sections of the AMQP message.",
              javaType = "com.azure.core.amqp.models.AmqpAnnotatedMessage")
    public static final String RAW_AMQP_MESSAGE = HEADER_PREFIX + "RawAmqpMessage";
    /**
     * Gets the address of an entity to send replies to.
     */
    @Metadata(label = "consumer", description = "Gets the address of an entity to send replies to.", javaType = "String")
    public static final String REPLY_TO = HEADER_PREFIX + "ReplyTo";
    /**
     * The session id augmenting the ReplyTo address, which a reply should be sent with.
     */
    @Metadata(label = "consumer",
              description = "The session id augmenting the ReplyTo address, which a reply should be sent with.",
              javaType = "String")
    public static final String REPLY_TO_SESSION_ID = HEADER_PREFIX + "ReplyToSessionId";
    /**
     * Gets the unique number assigned to a message by Service Bus.
     */
    @Metadata(label = "consumer", description = "Gets the unique number assigned to a message by Service Bus.",
              javaType = "long")
    public static final String SEQUENCE_NUMBER = HEADER_PREFIX + "SequenceNumber";
    /**
     * Gets the subject for the message.
     */
    @Metadata(label = "consumer", description = "Gets the subject for the message.", javaType = "String")
    public static final String SUBJECT = HEADER_PREFIX + "Subject";
    /**
     * Gets the duration before this message expires.
     */
    @Metadata(label = "consumer", description = "Gets the duration before this message expires.",
              javaType = "java.time.Duration")
    public static final String TIME_TO_LIVE = HEADER_PREFIX + "TimeToLive";
    /**
     * The "to" address of the received message, which the broker does not use (it is meant for routing scenarios such
     * as auto-forward chaining).
     */
    @Metadata(label = "consumer",
              description = "The \"to\" address of the received message, which the broker does not use (it is meant for"
                            + " routing scenarios such as auto-forward chaining).",
              javaType = "String")
    public static final String TO = HEADER_PREFIX + "To";

    // headers set by consumer and evaluated by producer
    /**
     * (producer) Overrides the OffsetDateTime at which the message should appear in the Service Bus queue or topic.
     * Used only by the scheduleMessages operation. (consumer) Gets the scheduled enqueue time of this message.
     */
    @Metadata(description = "(producer) Overrides the OffsetDateTime at which the message should appear in the Service Bus queue or topic. "
                            + "Used only by the scheduleMessages operation. "
                            +
                            "(consumer) Gets the scheduled enqueue time of this message.",
              javaType = "java.time.OffsetDateTime")
    public static final String SCHEDULED_ENQUEUE_TIME = HEADER_PREFIX + "ScheduledEnqueueTime";

    // headers evaluated by the producer
    /**
     * The ServiceBusTransactionContext to send or schedule the messages in, overriding the serviceBusTransactionContext
     * option.
     */
    @Metadata(label = "producer",
              description = "The ServiceBusTransactionContext to send or schedule the messages in, overriding the"
                            + " serviceBusTransactionContext option.",
              javaType = "com.azure.messaging.servicebus.ServiceBusTransactionContext")
    public static final String SERVICE_BUS_TRANSACTION_CONTEXT = HEADER_PREFIX + "ServiceBusTransactionContext";
    /**
     * The producer operation to invoke, sendMessages or scheduleMessages, overriding the producerOperation option.
     */
    @Metadata(label = "producer",
              description = "The producer operation to invoke, sendMessages or scheduleMessages, overriding the"
                            + " producerOperation option.",
              javaType = "org.apache.camel.component.azure.servicebus.ServiceBusProducerOperationDefinition")
    public static final String PRODUCER_OPERATION = HEADER_PREFIX + "ProducerOperation";

    // headers evaluated by the producer and consumer
    /**
     * (producer) The correlation id to set on the message, or on every message of a List body. (consumer) The
     * correlation id of the received message.
     */
    @Metadata(label = "common",
              description = "(producer) The correlation id to set on the message, or on every message of a List body."
                            + " (consumer) The correlation id of the received message.",
              javaType = "String")
    public static final String CORRELATION_ID = HEADER_PREFIX + "CorrelationId";
    /**
     * (producer) The session id to set on the message, or on every message of a List body, overriding the sessionId
     * option. (consumer) The session id of the received message.
     */
    @Metadata(label = "common",
              description = "(producer) The session id to set on the message, or on every message of a List body,"
                            + " overriding the sessionId option. (consumer) The session id of the received message.",
              javaType = "String")
    public static final String SESSION_ID = HEADER_PREFIX + "SessionId";

    // headers set by the producer
    /**
     * The sequence numbers that Service Bus gave to the messages scheduled by the scheduleMessages operation, one per
     * message, in the order of a List body. A scheduled message is cancelled by its sequence number.
     */
    @Metadata(label = "producer",
              description = "The sequence numbers that Service Bus gave to the messages scheduled by the scheduleMessages"
                            + " operation, one per message, in the order of a List body. A scheduled message is cancelled by"
                            + " its sequence number.",
              javaType = "List<Long>")
    public static final String SCHEDULED_SEQUENCE_NUMBERS = HEADER_PREFIX + "ScheduledSequenceNumbers";

    private ServiceBusConstants() {
    }
}
