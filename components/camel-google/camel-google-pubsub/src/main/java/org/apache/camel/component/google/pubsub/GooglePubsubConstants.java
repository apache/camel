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

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class GooglePubsubConstants {

    /**
     * The ID of the message, assigned by the server when the message is published.
     */
    @Metadata(description = "The ID of the message, assigned by the server when the message is published.", javaType = "String")
    public static final String MESSAGE_ID = "CamelGooglePubsubMessageId";
    /**
     * The ID used to acknowledge the received message. Only set with synchronousPull.
     */
    @Metadata(label = "consumer",
              description = "The ID used to acknowledge the received message. Only set with synchronousPull.",
              javaType = "String")
    public static final String ACK_ID = "CamelGooglePubsubMsgAckId";
    /**
     * The name of the subscription the message was received from.
     */
    @Metadata(label = "consumer", description = "The name of the subscription the message was received from.",
              javaType = "String")
    public static final String SUBSCRIPTION_NAME = "CamelGooglePubsubSubscriptionName";
    /**
     * The time at which the message was published.
     */
    @Metadata(label = "consumer", description = "The time at which the message was published.",
              javaType = "com.google.protobuf.Timestamp")
    public static final String PUBLISH_TIME = "CamelGooglePubsubPublishTime";
    /**
     * The time at which the message was published, in milliseconds since the epoch.
     */
    @Metadata(label = "consumer",
              description = "The time at which the message was published, in milliseconds since the epoch.",
              javaType = "long")
    public static final String MESSAGE_TIMESTAMP = Exchange.MESSAGE_TIMESTAMP;
    /**
     * The attributes of the message, as a map. Deprecated: the consumer also sets each attribute as a header, and the
     * producer sends the headers as attributes.
     */
    @Deprecated(since = "4.15")
    @Metadata(description = "The attributes of the message, as a map. Deprecated: the consumer also sets each attribute"
                            + " as a header, and the producer sends the headers as attributes.",
              javaType = "Map<String, String>")
    public static final String ATTRIBUTES = "CamelGooglePubsubAttributes";
    /**
     * The ordering key of the message to publish. Messages with the same ordering key are delivered in the order they
     * are published. Requires messageOrderingEnabled=true.
     */
    @Metadata(label = "producer",
              description = "The ordering key of the message to publish. Messages with the same ordering key are"
                            + " delivered in the order they are published. Requires messageOrderingEnabled=true.",
              javaType = "String")
    public static final String ORDERING_KEY = "CamelGooglePubsubOrderingKey";
    /**
     * The GooglePubsubAcknowledge to acknowledge (ack) or negatively acknowledge (nack) the message with, when
     * ackMode=NONE.
     */
    @Metadata(label = "consumer",
              description = "The GooglePubsubAcknowledge to acknowledge (ack) or negatively acknowledge (nack) the"
                            + " message with, when ackMode=NONE.",
              javaType = "org.apache.camel.component.google.pubsub.consumer.GooglePubsubAcknowledge")
    public static final String GOOGLE_PUBSUB_ACKNOWLEDGE = "CamelGooglePubsubAcknowledge";
    /**
     * The delivery attempt counter received from PubSub. This is the approximate number of times the message has been
     * delivered. This will be 1 for the first delivery. This feature requires a dead-letter policy to be configured on
     * the subscription.
     */
    @Metadata(label = "consumer",
              description = "The delivery attempt counter received from PubSub. This is the approximate number of times " +
                            "the message has been delivered. This will be 1 for the first delivery. This feature requires " +
                            "a dead-letter policy to be configured on the subscription.",
              javaType = "Integer")
    public static final String DELIVERY_ATTEMPT = "CamelGooglePubsubDeliveryAttempt";
    @Deprecated(since = "4.15")
    public static final String RESERVED_GOOGLE_CLIENT_ATTRIBUTE_PREFIX = "goog";

    public enum AckMode {
        AUTO,
        NONE
    }

    private GooglePubsubConstants() {
        // not called
    }
}
