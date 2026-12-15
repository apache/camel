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
package org.apache.camel.component.iggy;

import org.apache.camel.spi.Metadata;

public final class IggyConstants {

    /**
     * The unique identifier of the message.
     */
    @Metadata(label = "consumer", description = "The unique identifier of the message.",
              javaType = "org.apache.iggy.message.MessageId")
    public static final String MESSAGE_ID = "CamelIggyMessageId";
    /**
     * The offset of the message in the partition.
     */
    @Metadata(label = "consumer", description = "The offset of the message in the partition.",
              javaType = "java.math.BigInteger")
    public static final String MESSAGE_OFFSET = "CamelIggyMessageOffset";
    /**
     * The time at which the server stored the message, in microseconds since the Unix epoch.
     */
    @Metadata(label = "consumer",
              description = "The time at which the server stored the message, in microseconds since the Unix epoch.",
              javaType = "java.math.BigInteger")
    public static final String MESSAGE_TIMESTAMP = "CamelIggyMessageTimestamp";
    /**
     * The time at which the client created the message, in microseconds since the Unix epoch.
     */
    @Metadata(label = "consumer",
              description = "The time at which the client created the message, in microseconds since the Unix epoch.",
              javaType = "java.math.BigInteger")
    public static final String MESSAGE_ORIGIN_TIMESTAMP = "CamelIggyMessageOriginTimestamp";
    /**
     * The checksum of the message, which the server computes.
     */
    @Metadata(label = "consumer", description = "The checksum of the message, which the server computes.",
              javaType = "java.math.BigInteger")
    public static final String MESSAGE_CHECKSUM = "CamelIggyMessageChecksum";
    /**
     * The length of the payload of the message, in bytes.
     */
    @Metadata(label = "consumer", description = "The length of the payload of the message, in bytes.", javaType = "Long")
    public static final String MESSAGE_LENGTH = "CamelIggyMessageLength";
    /**
     * The size of the message in bytes: the header, the payload and the user headers.
     */
    @Metadata(label = "consumer",
              description = "The size of the message in bytes: the header, the payload and the user headers.", javaType = "int")
    public static final String MESSAGE_SIZE = "CamelIggyMessageSize";
    /**
     * The name of the topic to send to, instead of the topic of the endpoint. The producer creates the topic if it does
     * not exist and autoCreateTopic is true.
     */
    @Metadata(label = "producer",
              description = "The name of the topic to send to, instead of the topic of the endpoint. The producer"
                            + " creates the topic if it does not exist and autoCreateTopic is true.",
              javaType = "String")
    public static final String TOPIC_OVERRIDE = "CamelIggyTopicOverride";
    /**
     * The name of the stream to send to, instead of the streamName of the endpoint. The producer creates the stream if
     * it does not exist, when autoCreateStream is true; streamId is used only for the stream of the endpoint.
     */
    @Metadata(label = "producer",
              description = "The name of the stream to send to, instead of the streamName of the endpoint. The producer"
                            + " creates the stream if it does not exist, when autoCreateStream is true; streamId is used only"
                            + " for the stream of the endpoint.",
              javaType = "String")
    public static final String STREAM_OVERRIDE = "CamelIggyStreamOverride";

    private IggyConstants() {
        // Constants class
    }
}
