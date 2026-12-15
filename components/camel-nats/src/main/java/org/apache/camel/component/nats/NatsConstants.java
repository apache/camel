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
package org.apache.camel.component.nats;

import org.apache.camel.spi.Metadata;

public interface NatsConstants {

    /**
     * The time, in milliseconds since the epoch, at which Camel received the message (not the time it was published).
     */
    @Metadata(description = "The time, in milliseconds since the epoch, at which Camel received the message (not the"
                            + " time it was published).",
              javaType = "long")
    String NATS_MESSAGE_TIMESTAMP = "CamelNatsMessageTimestamp";
    /**
     * The ID (SID) of the subscription that received the message.
     */
    @Metadata(description = "The ID (SID) of the subscription that received the message.", javaType = "String",
              important = true)
    String NATS_SID = "CamelNatsSID";
    /**
     * The reply subject of the message, or null when it has none.
     */
    @Metadata(description = "The reply subject of the message, or null when it has none.", javaType = "String")
    String NATS_REPLY_TO = "CamelNatsReplyTo";
    /**
     * The subject of the message.
     */
    @Metadata(description = "The subject of the message.", javaType = "String")
    String NATS_SUBJECT = "CamelNatsSubject";
    /**
     * The queue group of the subscription that received the message, or null when it has none.
     */
    @Metadata(description = "The queue group of the subscription that received the message, or null when it has"
                            + " none.",
              javaType = "String")
    String NATS_QUEUE_NAME = "CamelNatsQueueName";
    /**
     * The code of a NATS status message. Only set for a status message.
     */
    @Metadata(label = "consumer", description = "The code of a NATS status message. Only set for a status message.",
              javaType = "int", important = true)
    String NATS_STATUS_CODE = "CamelNatsStatusCode";
    /**
     * The text of a NATS status message. Only set for a status message.
     */
    @Metadata(label = "consumer", description = "The text of a NATS status message. Only set for a status message.",
              javaType = "String", important = true)
    String NATS_STATUS_ERROR = "CamelNatsStatusError";
    /**
     * The number of times the message has been delivered: 1 for the first delivery, more than 1 when the server
     * delivered it again. Always 1 for a core NATS message.
     */
    @Metadata(label = "consumer",
              description = "The number of times the message has been delivered: 1 for the first delivery, more than 1 when"
                            + " the server delivered it again. Always 1 for a core NATS message.",
              javaType = "long", important = true)
    String NATS_DELIVERY_COUNTER = "CamelNatsDeliveryCounter";
    /**
     * The NatsManualAck to acknowledge the JetStream message with. Only set with manualAck=true and
     * jetstreamEnabled=true.
     */
    @Metadata(label = "consumer",
              description = "The NatsManualAck to acknowledge the JetStream message with. Only set with manualAck=true and"
                            + " jetstreamEnabled=true.",
              javaType = "org.apache.camel.component.nats.NatsManualAck")
    String NATS_MANUAL_ACK = "CamelNatsManualAck";

    String NATS_REQUEST_TIMEOUT_THREAD_PROFILE_NAME = "CamelNatsRequestTimeoutExecutor";
}
