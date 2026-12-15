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
package org.apache.camel.component.pulsar.utils.message;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public interface PulsarMessageHeaders {

    /**
     * The properties attached to the message.
     */
    @Metadata(label = "consumer", description = "The properties attached to the message.", javaType = "Map<String, String>")
    String PROPERTIES = "properties";
    /**
     * The name of the producer that published the message.
     */
    @Metadata(label = "consumer", description = "The name of the producer that published the message.", javaType = "String")
    String PRODUCER_NAME = "producer_name";
    /**
     * The sequence id associated with the message.
     */
    @Metadata(label = "consumer", description = "The sequence id associated with the message.", javaType = "long")
    String SEQUENCE_ID = "sequence_id";
    /**
     * The time the message was published, in milliseconds since the epoch.
     */
    @Metadata(label = "consumer", description = "The time the message was published, in milliseconds since the epoch.",
              javaType = "long")
    String PUBLISH_TIME = "publish_time";
    /**
     * The unique message ID associated with the message.
     */
    @Metadata(label = "consumer", description = "The unique message ID associated with the message.",
              javaType = "org.apache.pulsar.client.api.MessageId")
    String MESSAGE_ID = "message_id";
    /**
     * The event time the producer set on the message, in milliseconds since the epoch, or 0 when none was set.
     */
    @Metadata(label = "consumer",
              description = "The event time the producer set on the message, in milliseconds since the epoch, or 0 when"
                            + " none was set.",
              javaType = "long")
    String EVENT_TIME = "event_time";
    /**
     * The key of the message, or null when it has none.
     */
    @Metadata(label = "consumer", description = "The key of the message, or null when it has none.", javaType = "String")
    String KEY = "key";
    /**
     * The key of the message as bytes: decoded when the key is Base64 encoded, otherwise the UTF-8 bytes of the key.
     * Null when the message has no key.
     */
    @Metadata(label = "consumer",
              description = "The key of the message as bytes: decoded when the key is Base64 encoded, otherwise"
                            + " the UTF-8 bytes of the key. Null when the message has no key.",
              javaType = "byte[]")
    String KEY_BYTES = "key_bytes";
    /**
     * The full name of the topic the message was published to, which tells the topics of a topicsPattern subscription
     * apart.
     */
    @Metadata(label = "consumer",
              description = "The full name of the topic the message was published to, which tells the topics of a"
                            + " topicsPattern subscription apart.",
              javaType = "String")
    String TOPIC_NAME = "topic_name";
    /**
     * The PulsarMessageReceipt to acknowledge the message with. Only set when allowManualAcknowledgement is enabled.
     */
    @Metadata(label = "consumer", description = "The PulsarMessageReceipt to acknowledge the message with. Only set when"
                                                + " allowManualAcknowledgement is enabled.",
              javaType = "org.apache.camel.component.pulsar.PulsarMessageReceipt")
    String MESSAGE_RECEIPT = "message_receipt";
    /**
     * The key of the message to send. It chooses the partition of a partitioned topic, and the consumer of a Key_Shared
     * subscription.
     */
    @Metadata(label = "producer",
              description = "The key of the message to send. It chooses the partition of a partitioned topic, and"
                            + " the consumer of a Key_Shared subscription.",
              javaType = "String")
    String KEY_OUT = "CamelPulsarProducerMessageKey";
    /**
     * The properties to attach to the message to send.
     */
    @Metadata(label = "producer", description = "The properties to attach to the message to send.",
              javaType = "Map<String, String>")
    String PROPERTIES_OUT = "CamelPulsarProducerMessageProperties";
    /**
     * The event time of the message to send, in milliseconds since the epoch.
     */
    @Metadata(label = "producer", description = "The event time of the message to send, in milliseconds since the epoch.",
              javaType = "Long")
    String EVENT_TIME_OUT = "CamelPulsarProducerMessageEventTime";
    /**
     * Deliver the message only at or after this time, in milliseconds since the epoch (as System.currentTimeMillis).
     * The delay only applies to the consumers of a Shared or Key_Shared subscription; other subscription types receive
     * the message at once.
     */
    @Metadata(label = "producer",
              description = "Deliver the message only at or after this time, in milliseconds since the epoch (as"
                            + " System.currentTimeMillis). The delay only applies to the consumers of a Shared or"
                            + " Key_Shared subscription; other subscription types receive the message at once.",
              javaType = "Long")
    String DELIVER_AT_OUT = "CamelPulsarProducerMessageDeliverAt";
    /**
     * How many times the broker has redelivered the message, as counted by the broker: 0 on the first delivery.
     */
    @Metadata(label = "consumer",
              description = "How many times the broker has redelivered the message, as counted by the broker: 0"
                            + " on the first delivery.",
              javaType = "int")
    String PULSAR_REDELIVERY_COUNT = "CamelPulsarRedeliveryCount";
    /**
     * Deliver the message only after this delay, in milliseconds. The delay only applies to the consumers of a Shared
     * or Key_Shared subscription; other subscription types receive the message at once.
     */
    @Metadata(label = "producer",
              description = "Deliver the message only after this delay, in milliseconds. The delay only applies to"
                            + " the consumers of a Shared or Key_Shared subscription; other subscription types receive"
                            + " the message at once.",
              javaType = "Long")
    String DELIVER_AFTER = "CamelPulsarProducerMessageDeliverAfter";
    /**
     * The message id the broker assigned to the published message.
     */
    @Metadata(label = "producer", description = "The message id the broker assigned to the published message.",
              javaType = "org.apache.pulsar.client.api.MessageId")
    String PRODUCER_MESSAGE_ID = "CamelPulsarProducerMessageId";
    /**
     * The time the message was published, in milliseconds since the epoch: the same value as publish_time.
     */
    @Metadata(label = "consumer",
              description = "The time the message was published, in milliseconds since the epoch: the same value as"
                            + " publish_time.",
              javaType = "long")
    String MESSAGE_TIMESTAMP = Exchange.MESSAGE_TIMESTAMP;
}
