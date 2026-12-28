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
package org.apache.camel.component.springrabbit;

import org.apache.camel.spi.Metadata;

public final class SpringRabbitMQConstants {

    public static final String DEFAULT_EXCHANGE_NAME = "default";

    public static final String CHANNEL = "CamelSpringRabbitmqChannel";
    /**
     * The routing key to send the message with, instead of the routingKey of the endpoint. The producer removes this
     * header.
     */
    @Metadata(description = "The routing key to send the message with, instead of the routingKey of the endpoint. The producer"
                            + " removes this header.",
              javaType = "String", label = "producer")
    public static final String ROUTING_OVERRIDE_KEY = "CamelSpringRabbitmqRoutingOverrideKey";
    /**
     * The name of the exchange to send the message to, instead of the exchange of the endpoint (default for the default
     * exchange). The producer removes this header.
     */
    @Metadata(description = "The name of the exchange to send the message to, instead of the exchange of the endpoint (default"
                            + " for the default exchange). The producer removes this header.",
              javaType = "String", label = "producer")
    public static final String EXCHANGE_OVERRIDE_NAME = "CamelSpringRabbitmqExchangeOverrideName";
    /**
     * Whether RabbitMQ delivered the message before (the redelivered flag): it was requeued, or delivered to a consumer
     * that did not acknowledge it.
     */
    @Metadata(description = "Whether RabbitMQ delivered the message before (the redelivered flag): it was requeued, or delivered"
                            + " to a consumer that did not acknowledge it.",
              javaType = "Boolean",
              label = "consumer")
    public static final String REDELIVERED = "CamelSpringRabbitmqRedelivered";
    /**
     * The delivery tag of the message on its channel. With acknowledgeMode MANUAL, the route acknowledges the message
     * with basicAck on the Channel of the CamelSpringRabbitmqChannel exchange property.
     */
    @Metadata(description = "The delivery tag of the message on its channel. With acknowledgeMode MANUAL, the route acknowledges"
                            + " the message with basicAck on the Channel of the CamelSpringRabbitmqChannel exchange property.",
              javaType = "long", label = "consumer")
    public static final String DELIVERY_TAG = "CamelSpringRabbitmqDeliveryTag";
    /**
     * The exchange name that was used when publishing the message.
     */
    @Metadata(description = "The exchange name that was used when publishing the message.", javaType = "String",
              label = "consumer")
    public static final String EXCHANGE_NAME = "CamelSpringRabbitmqExchangeName";
    /**
     * The routing key that was used when publishing the message.
     */
    @Metadata(description = "The routing key that was used when publishing the message.", javaType = "String",
              label = "consumer")
    public static final String ROUTING_KEY = "CamelSpringRabbitmqRoutingKey";
    /**
     * The delivery mode of the message: PERSISTENT or NON_PERSISTENT. The producer sends a message as PERSISTENT unless
     * this header says otherwise.
     */
    @Metadata(description = "The delivery mode of the message: PERSISTENT or NON_PERSISTENT. The producer sends a message as"
                            + " PERSISTENT unless this header says otherwise.",
              javaType = "org.springframework.amqp.core.MessageDeliveryMode",
              enums = "NON_PERSISTENT,PERSISTENT")
    public static final String DELIVERY_MODE = "CamelSpringRabbitmqDeliveryMode";
    /**
     * Application-specific message type.
     */
    @Metadata(description = "Application-specific message type.", javaType = "String")
    public static final String TYPE = "CamelSpringRabbitmqType";
    /**
     * The content type of the message. Unless this header is set, the producer sends a String body as text/plain and
     * other bodies as application/octet-stream. The consumer turns the body of a message whose content type starts with
     * text into a String.
     */
    @Metadata(description = "The content type of the message. Unless this header is set, the producer sends a String body as"
                            + " text/plain and other bodies as application/octet-stream. The consumer turns the body of a message"
                            + " whose content type starts with text into a String.",
              javaType = "String")
    public static final String CONTENT_TYPE = "CamelSpringRabbitmqContentType";
    /**
     * The length of the message body in bytes, a property of Spring AMQP that RabbitMQ does not carry: the default
     * message converter sets it from the body it sends, and a consumed message does not have it.
     */
    @Metadata(description = "The length of the message body in bytes, a property of Spring AMQP that RabbitMQ does not carry: the"
                            + " default message converter sets it from the body it sends, and a consumed message does not have it.",
              javaType = "long")
    public static final String CONTENT_LENGTH = "CamelSpringRabbitmqContentLength";
    /**
     * The content encoding of the message, the charset of a text body. The producer encodes a String body with it (with
     * the default charset of the JVM, which it then sets, when the header is not set), and the consumer decodes a text
     * body with it.
     */
    @Metadata(description = "The content encoding of the message, the charset of a text body. The producer encodes a String body"
                            + " with it (with the default charset of the JVM, which it then sets, when the header is not set), and"
                            + " the consumer decodes a text body with it.",
              javaType = "String")
    public static final String CONTENT_ENCODING = "CamelSpringRabbitmqContentEncoding";
    /**
     * Arbitrary message id.
     */
    @Metadata(description = "Arbitrary message id.", javaType = "String")
    public static final String MESSAGE_ID = "CamelSpringRabbitmqMessageId";
    /**
     * Identifier to correlate RPC responses with requests.
     */
    @Metadata(description = "Identifier to correlate RPC responses with requests.", javaType = "String")
    public static final String CORRELATION_ID = "CamelSpringRabbitmqCorrelationId";
    /**
     * The reply-to address of the message. A consumer that receives a message with a reply-to sends the result of the
     * route to it as the reply, unless disableReplyTo is enabled.
     */
    @Metadata(description = "The reply-to address of the message. A consumer that receives a message with a reply-to sends the"
                            + " result of the route to it as the reply, unless disableReplyTo is enabled.",
              javaType = "String")
    public static final String REPLY_TO = "CamelSpringRabbitmqReplyTo";
    /**
     * The per-message TTL in milliseconds, as a String (the expiration property): RabbitMQ dead-letters or discards the
     * message when it expires in a queue.
     */
    @Metadata(description = "The per-message TTL in milliseconds, as a String (the expiration property): RabbitMQ dead-letters or"
                            + " discards the message when it expires in a queue.",
              javaType = "String")
    public static final String EXPIRATION = "CamelSpringRabbitmqExpiration";
    /**
     * Application-provided timestamp.
     */
    @Metadata(description = "Application-provided timestamp.", javaType = "Date")
    public static final String TIMESTAMP = "CamelSpringRabbitmqTimestamp";
    /**
     * The user id of the message, which RabbitMQ checks against the user of the connection that publishes it.
     */
    @Metadata(description = "The user id of the message, which RabbitMQ checks against the user of the connection that publishes"
                            + " it.",
              javaType = "String")
    public static final String USER_ID = "CamelSpringRabbitmqUserId";
    /**
     * The application name.
     */
    @Metadata(description = "The application name.", javaType = "String")
    public static final String APP_ID = "CamelSpringRabbitmqAppId";
    /**
     * The message priority.
     */
    @Metadata(description = "The message priority.", javaType = "Integer")
    public static final String PRIORITY = "CamelSpringRabbitmqPriority";
    /**
     * The cluster id.
     */
    @Metadata(description = "The cluster id.", javaType = "String")
    public static final String CLUSTER_ID = "CamelSpringRabbitmqClusterId";
    /**
     * The time to deliver the message at, instead of at once: an Instant, Date, ZonedDateTime or OffsetDateTime, the
     * milliseconds since the epoch, or an ISO-8601 date-time with an offset such as 2026-12-24T18:00:00Z. It is a point
     * in time, not a delay. Only quorum queues of RabbitMQ 4.4 or newer hold the message back, other queues deliver it
     * at once.
     */
    @Metadata(description = "The time to deliver the message at, instead of at once: an Instant, Date, ZonedDateTime or"
                            + " OffsetDateTime, the milliseconds since the epoch, or an ISO-8601 date-time with an offset such as"
                            + " 2026-12-24T18:00:00Z. It is a point in time, not a delay. Only quorum queues of RabbitMQ 4.4 or"
                            + " newer hold the message back, other queues deliver it at once.",
              javaType = "java.time.Instant", label = "producer")
    public static final String DELIVERY_TIME = "CamelSpringRabbitmqDeliveryTime";

    public static final String DIRECT_MESSAGE_LISTENER_CONTAINER = "DMLC";
    public static final String SIMPLE_MESSAGE_LISTENER_CONTAINER = "SMLC";

    public static final String DEAD_LETTER_EXCHANGE = "x-dead-letter-exchange";
    public static final String DEAD_LETTER_ROUTING_KEY = "x-dead-letter-routing-key";
    public static final String QUEUE_TYPE = "x-queue-type";
    public static final String MAX_LENGTH = "x-max-length";
    public static final String MAX_LENGTH_BYTES = "x-max-length-bytes";
    public static final String MAX_PRIORITY = "x-max-priority";
    public static final String MESSAGE_TTL = "x-message-ttl";
    public static final String DELIVERY_LIMIT = "x-delivery-limit";
    public static final String EXPIRES = "x-expires";
    public static final String SINGLE_ACTIVE_CONSUMER = "x-single-active-consumer";
    public static final String CONSUMER_TIMEOUT = "x-consumer-timeout";
    public static final String QUORUM_INITIAL_GROUP_SIZE = "x-quorum-initial-group-size";
    public static final String INITIAL_CLUSTER_SIZE = "x-initial-cluster-size";
    public static final String STREAM_MAX_SEGMENT_SIZE_BYTES = "x-stream-max-segment-size-bytes";
    public static final String CONSUMER_PRIORITY = "x-priority";

    private SpringRabbitMQConstants() {
        // Constants class
    }
}
