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
package org.apache.camel.component.sjms;

import org.apache.camel.Exchange;
import org.apache.camel.component.sjms.jms.JmsConstants;
import org.apache.camel.spi.Metadata;

public interface SjmsConstants {

    String JMS_MESSAGE_TYPE = "CamelJmsMessageType";
    String JMS_SESSION = "CamelJMSSession";
    /**
     * The name of the queue or topic to send the message to, instead of the destinationName of the endpoint. It is a
     * queue or a topic as the endpoint is. The producer removes the header from the message.
     */
    @Metadata(label = "producer",
              description = "The name of the queue or topic to send the message to, instead of the destinationName of the"
                            + " endpoint. It is a queue or a topic as the endpoint is. The producer removes the header from the"
                            + " message.",
              javaType = "String")
    String JMS_DESTINATION_NAME = "CamelJMSDestinationName";
    /**
     * The time in millis that the producer waits for the reply of this request/reply (InOut) message, instead of the
     * requestTimeout of the endpoint.
     */
    @Metadata(label = "producer",
              description = "The time in millis that the producer waits for the reply of this request/reply (InOut) message,"
                            + " instead of the requestTimeout of the endpoint.",
              javaType = "long")
    String JMS_REQUEST_TIMEOUT = "CamelJmsRequestTimeout";
    String JMS_DELIVERY_MODE = "CamelJmsDeliveryMode";
    /**
     * The JMSCorrelationID of the message. The producer sets it on the message it sends; for request/reply (InOut)
     * without this header, Camel generates one, and matches the reply by it. The consumer sets the header from the
     * received message, and gives its reply the JMSCorrelationID of the request (or its JMSMessageID when it has none).
     */
    @Metadata(label = "producer",
              description = "The JMSCorrelationID of the message. The producer sets it on the message it sends; for request/reply"
                            + " (InOut) without this header, Camel generates one, and matches the reply by it. The consumer sets"
                            + " the header from the received message, and gives its reply the JMSCorrelationID of the request (or"
                            + " its JMSMessageID when it has none).",
              javaType = "String")
    String JMS_CORRELATION_ID = JmsConstants.JMS_CORRELATION_ID;
    /**
     * The reply-to destination (a jakarta.jms.Destination, or a name where a queue: or topic: prefix selects the type)
     * to set as JMSReplyTo of a message that the producer sends without expecting a reply (InOnly). It is kept only
     * with preserveMessageQos or explicitQosEnabled, and replyToOverride takes precedence. For request/reply (InOut),
     * Camel sets JMSReplyTo to the queue it receives the reply on. The consumer sets the header to the JMSReplyTo of
     * the received message.
     */
    @Metadata(label = "producer",
              description = "The reply-to destination (a jakarta.jms.Destination, or a name where a queue: or topic: prefix"
                            + " selects the type) to set as JMSReplyTo of a message that the producer sends without expecting a"
                            + " reply (InOnly). It is kept only with preserveMessageQos or explicitQosEnabled, and replyToOverride"
                            + " takes precedence. For request/reply (InOut), Camel sets JMSReplyTo to the queue it receives the"
                            + " reply on. The consumer sets the header to the JMSReplyTo of the received message.",
              javaType = "String")
    String JMS_REPLY_TO = JmsConstants.JMS_REPLY_TO;
    /**
     * The JMSCorrelationID of the received message, read as bytes and turned into a String, or null when the JMS
     * provider does not support it. The consumer sets it.
     */
    @Metadata(label = "consumer",
              description = "The JMSCorrelationID of the received message, read as bytes and turned into a String, or null"
                            + " when the JMS provider does not support it. The consumer sets it.",
              javaType = "String")
    String JMS_HEADER_CORRELATION_ID_AS_BYTES = JmsConstants.JMS_CORRELATION_ID_AS_BYTES;
    /**
     * The JMSDeliveryMode of the message: 1 (NON_PERSISTENT) or 2 (PERSISTENT). The consumer sets it from the received
     * message. The producer also takes the names PERSISTENT and NON_PERSISTENT, and only uses it with
     * preserveMessageQos; otherwise the deliveryMode of the endpoint applies.
     */
    @Metadata(description = "The JMSDeliveryMode of the message: 1 (NON_PERSISTENT) or 2 (PERSISTENT). The consumer sets it"
                            + " from the received message. The producer also takes the names PERSISTENT and NON_PERSISTENT,"
                            + " and only uses it with preserveMessageQos; otherwise the deliveryMode of the endpoint applies.",
              javaType = "int")
    String JMS_HEADER_DELIVERY_MODE = JmsConstants.JMS_DELIVERY_MODE;
    /**
     * The JMSDestination of the received message: the queue or topic it was sent to. The consumer sets it; the producer
     * does not use it.
     */
    @Metadata(label = "consumer",
              description = "The JMSDestination of the received message: the queue or topic it was sent to. The consumer"
                            + " sets it; the producer does not use it.",
              javaType = "jakarta.jms.Destination")
    String JMS_HEADER_DESTINATION = JmsConstants.JMS_DESTINATION;
    /**
     * The JMSExpiration of the message: the time in millis since the epoch at which it expires, or 0 when it does not
     * expire. The consumer sets it from the received message. The producer only uses it with preserveMessageQos, as the
     * time to live of the message it sends.
     */
    @Metadata(description = "The JMSExpiration of the message: the time in millis since the epoch at which it expires, or 0"
                            + " when it does not expire. The consumer sets it from the received message. The producer only"
                            + " uses it with preserveMessageQos, as the time to live of the message it sends.",
              javaType = "long")
    String JMS_HEADER_EXPIRATION = JmsConstants.JMS_EXPIRATION;
    /**
     * The JMSMessageID of the received message: the unique id that the JMS provider assigned when it was sent. The
     * consumer sets it; the producer does not use it.
     */
    @Metadata(label = "consumer",
              description = "The JMSMessageID of the received message: the unique id that the JMS provider assigned when it"
                            + " was sent. The consumer sets it; the producer does not use it.",
              javaType = "String")
    String JMS_HEADER_MESSAGE_ID = JmsConstants.JMS_MESSAGE_ID;
    /**
     * The JMSPriority of the message, from 0 (lowest) to 9 (highest). The consumer sets it from the received message.
     * The producer only uses it with preserveMessageQos; otherwise the priority of the endpoint applies.
     */
    @Metadata(description = "The JMSPriority of the message, from 0 (lowest) to 9 (highest). The consumer sets it from the"
                            + " received message. The producer only uses it with preserveMessageQos; otherwise the priority"
                            + " of the endpoint applies.",
              javaType = "int")
    String JMS_HEADER_PRIORITY = JmsConstants.JMS_PRIORITY;
    /**
     * Whether the received message is a redelivery of a message that was delivered before but not acknowledged
     * (JMSRedelivered). The consumer sets it.
     */
    @Metadata(label = "consumer",
              description = "Whether the received message is a redelivery of a message that was delivered before but not"
                            + " acknowledged (JMSRedelivered). The consumer sets it.",
              javaType = "boolean")
    String JMS_HEADER_REDELIVERED = JmsConstants.JMS_REDELIVERED;
    /**
     * The JMSTimestamp of the received message: the time in millis since the epoch at which it was handed to the JMS
     * provider to be sent. The consumer sets it; the producer does not use it.
     */
    @Metadata(label = "consumer",
              description = "The JMSTimestamp of the received message: the time in millis since the epoch at which it was"
                            + " handed to the JMS provider to be sent. The consumer sets it; the producer does not use it.",
              javaType = "long")
    String JMS_HEADER_TIMESTAMP = JmsConstants.JMS_TIMESTAMP;
    /**
     * The JMSType of the message: a message type identifier that the sending application sets. The consumer sets it
     * from the received message, and the producer sets it on the message it sends.
     */
    @Metadata(description = "The JMSType of the message: a message type identifier that the sending application sets. The"
                            + " consumer sets it from the received message, and the producer sets it on the message it sends.",
              javaType = "String")
    String JMS_HEADER_TYPE = JmsConstants.JMS_TYPE;
    /**
     * The JMSXGroupID property of the message: the message group it belongs to. The consumer sets it from the received
     * message, and the producer sends it as a JMS property.
     */
    @Metadata(description = "The JMSXGroupID property of the message: the message group it belongs to. The consumer sets it"
                            + " from the received message, and the producer sends it as a JMS property.",
              javaType = "String")
    String JMS_HEADER_X_GROUP_ID = JmsConstants.JMSX_GROUP_ID;
    /**
     * The JMSXUserID property of the received message: the identity of the user that sent it, as the JMS provider sets
     * it. The producer only sends it as a JMS property with includeAllJMSXProperties.
     */
    @Metadata(label = "consumer",
              description = "The JMSXUserID property of the received message: the identity of the user that sent it, as the"
                            + " JMS provider sets it. The producer only sends it as a JMS property with"
                            + " includeAllJMSXProperties.",
              javaType = "String")
    String JMS_HEADER_X_USER_ID = JmsConstants.JMSX_USER_ID;
    /**
     * The JMSTimestamp of the received message, in millis since the epoch, as the timestamp of the Camel message. The
     * consumer sets it.
     */
    @Metadata(label = "consumer",
              description = "The JMSTimestamp of the received message, in millis since the epoch, as the timestamp of the"
                            + " Camel message. The consumer sets it.",
              javaType = "long")
    String MESSAGE_TIMESTAMP = Exchange.MESSAGE_TIMESTAMP;
    /**
     * The number of messages in the batch, which is the size of the list in the body, set by the consumer when batching
     * is enabled.
     */
    @Metadata(label = "consumer,batch",
              description = "The number of messages in the batch, which is the size of the list in the body, set by the consumer"
                            + " when batching is enabled.",
              javaType = "int")
    String SJMS_BATCH_SIZE_HEADER = "CamelSjmsBatchSize";

}
