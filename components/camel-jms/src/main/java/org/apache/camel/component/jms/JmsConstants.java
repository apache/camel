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
package org.apache.camel.component.jms;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

/**
 * JMS constants
 */
public final class JmsConstants {

    /**
     * The destination to send the message to, instead of the destination of the endpoint. Takes precedence over
     * CamelJmsDestinationName. The producer removes the header.
     */
    @Metadata(label = "producer",
              description = "The destination to send the message to, instead of the destination of the endpoint. Takes precedence"
                            + " over CamelJmsDestinationName. The producer removes the header.",
              javaType = "jakarta.jms.Destination")
    public static final String JMS_DESTINATION = "CamelJmsDestination";
    /**
     * The name of the queue or topic to send the message to, instead of the destination of the endpoint. The producer
     * removes the header.
     */
    @Metadata(label = "producer",
              description = "The name of the queue or topic to send the message to, instead of the destination of the endpoint. "
                            + "The producer removes the header.",
              javaType = "String")
    public static final String JMS_DESTINATION_NAME = "CamelJmsDestinationName";
    /**
     * The name of the queue or topic the message was sent to.
     */
    @Metadata(description = "The name of the queue or topic the message was sent to.", javaType = "String")
    public static final String JMS_DESTINATION_NAME_PRODUCED = "CamelJMSDestinationProduced";
    /**
     * The JMSXGroupID property of the message: the identity of the message group it is part of.
     */
    @Metadata(description = "The JMSXGroupID property of the message: the identity of the message group it is part of.",
              javaType = "String")
    public static final String JMS_X_GROUP_ID = "JMSXGroupID";
    /**
     * The JMSMessageID of the message: a unique id that the JMS provider assigns when the message is sent.
     */
    @Metadata(description = "The JMSMessageID of the message: a unique id that the JMS provider assigns when the message is sent.",
              javaType = "String")
    public static final String JMS_HEADER_MESSAGE_ID = "JMSMessageID";
    /**
     * The JMSCorrelationID of the message, which links it with another message, such as a reply with its request.
     */
    @Metadata(description = "The JMSCorrelationID of the message, which links it with another message, such as a reply with its "
                            + "request.",
              javaType = "String")
    public static final String JMS_HEADER_CORRELATION_ID = "JMSCorrelationID";
    /**
     * The JMSCorrelationID of a received message as a byte array (see the includeCorrelationIDAsBytes option of the
     * component).
     */
    @Metadata(description = "The JMSCorrelationID of a received message as a byte array (see the includeCorrelationIDAsBytes "
                            + "option of the component).",
              javaType = "byte[]")
    public static final String JMS_HEADER_CORRELATION_ID_AS_BYTES = "JMSCorrelationIDAsBytes";
    /**
     * The JMSDeliveryMode of the message: 1 (NON_PERSISTENT) or 2 (PERSISTENT); when sending, also the names PERSISTENT
     * and NON_PERSISTENT. When sending, it is only used with preserveMessageQos.
     */
    @Metadata(description = "The JMSDeliveryMode of the message: 1 (NON_PERSISTENT) or 2 (PERSISTENT); when sending, also the "
                            + "names PERSISTENT and NON_PERSISTENT. When sending, it is only used with preserveMessageQos.",
              javaType = "int")
    public static final String JMS_HEADER_DELIVERY_MODE = "JMSDeliveryMode";
    /**
     * The JMSDestination of a received message: the queue or topic it was sent to. Not used when sending.
     */
    @Metadata(description = "The JMSDestination of a received message: the queue or topic it was sent to. Not used when sending.",
              javaType = "jakarta.jms.Destination")
    public static final String JMS_HEADER_DESTINATION = "JMSDestination";
    /**
     * The JMSExpiration of the message: the time in milliseconds since the epoch at which it expires, or 0 if it does
     * not expire. When sending, it is only used with preserveMessageQos.
     */
    @Metadata(description = "The JMSExpiration of the message: the time in milliseconds since the epoch at which it expires, or 0"
                            + " if it does not expire. When sending, it is only used with preserveMessageQos.",
              javaType = "long")
    public static final String JMS_HEADER_EXPIRATION = "JMSExpiration";
    /**
     * The JMSPriority of the message, from 0 (lowest) to 9 (highest). When sending, it is only used with
     * preserveMessageQos.
     */
    @Metadata(description = "The JMSPriority of the message, from 0 (lowest) to 9 (highest). When sending, it is only used with "
                            + "preserveMessageQos.",
              javaType = "int")
    public static final String JMS_HEADER_PRIORITY = "JMSPriority";
    /**
     * Whether a received message is a redelivery of a message that was delivered before but not acknowledged
     * (JMSRedelivered).
     */
    @Metadata(description = "Whether a received message is a redelivery of a message that was delivered before but not "
                            + "acknowledged (JMSRedelivered).",
              javaType = "boolean")
    public static final String JMS_HEADER_REDELIVERED = "JMSRedelivered";
    /**
     * The JMSTimestamp of a received message: the time in milliseconds since the epoch at which it was handed to the
     * JMS provider to be sent. Not used when sending.
     */
    @Metadata(description = "The JMSTimestamp of a received message: the time in milliseconds since the epoch at which it was "
                            + "handed to the JMS provider to be sent. Not used when sending.",
              javaType = "long")
    public static final String JMS_HEADER_TIMESTAMP = "JMSTimestamp";
    /**
     * The JMS reply-to destination. On an incoming message this is the jakarta.jms.Destination of the JMS message. When
     * set on an outgoing message it may also be a String holding the destination name, which is normalized and
     * converted to a jakarta.jms.Destination.
     */
    @Metadata(description = "The JMS reply-to destination. On an incoming message this is the"
                            + " jakarta.jms.Destination of the JMS message. When set on an outgoing message it may also be"
                            + " a String holding the destination name, which is normalized and converted to a"
                            + " jakarta.jms.Destination.",
              javaType = "jakarta.jms.Destination or String")
    public static final String JMS_HEADER_REPLY_TO = "JMSReplyTo";
    /**
     * The JMSType of the message: a message type identifier that the sending application sets.
     */
    @Metadata(description = "The JMSType of the message: a message type identifier that the sending application sets.",
              javaType = "String")
    public static final String JMS_HEADER_TYPE = "JMSType";
    /**
     * The JMSXUserID property of a received message: the identity of the user that sent it, as set by the JMS provider.
     * It is only sent as a JMS property when includeAllJMSXProperties is enabled.
     */
    @Metadata(description = "The JMSXUserID property of a received message: the identity of the user that sent it, as set by the "
                            + "JMS provider. It is only sent as a JMS property when includeAllJMSXProperties is enabled.",
              javaType = "String")
    public static final String JMS_HEADER_XUSER_ID = "JMSXUserID";
    /**
     * The JMS message type (Bytes, Map, Object, Stream or Text) to send the message as, instead of the jmsMessageType
     * option or the type that Camel chooses from the message body.
     */
    @Metadata(description = "The JMS message type (Bytes, Map, Object, Stream or Text) to send the message as, instead of the "
                            + "jmsMessageType option or the type that Camel chooses from the message body.",
              javaType = "org.apache.camel.component.jms.JmsMessageType")
    public static final String JMS_MESSAGE_TYPE = "CamelJmsMessageType";
    /**
     * The time in milliseconds to wait for the reply of this message with request/reply over JMS (InOut), instead of
     * the requestTimeout option.
     */
    @Metadata(label = "producer",
              description = "The time in milliseconds to wait for the reply of this message with request/reply over JMS (InOut), "
                            + "instead of the requestTimeout option.",
              javaType = "long", defaultValue = "20000")
    public static final String JMS_REQUEST_TIMEOUT = "CamelJmsRequestTimeout";
    /**
     * The JMSTimestamp of a received message, as the timestamp of the Camel message: the time in milliseconds since the
     * epoch at which it was handed to the JMS provider to be sent.
     */
    @Metadata(label = "consumer",
              description = "The JMSTimestamp of a received message, as the timestamp of the Camel message: the time in"
                            + " milliseconds since the epoch at which it was handed to the JMS provider to be sent.",
              javaType = "long")
    public static final String MESSAGE_TIMESTAMP = Exchange.MESSAGE_TIMESTAMP;

    // temporary header for delivery mode when preserver message qos is enabled
    public static final String JMS_DELIVERY_MODE = "CamelJmsDeliveryMode";

    private JmsConstants() {
        // utility class
    }

}
