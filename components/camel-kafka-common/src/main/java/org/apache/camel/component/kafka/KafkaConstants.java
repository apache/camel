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
package org.apache.camel.component.kafka;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class KafkaConstants {

    /**
     * The partition (0-based) to send the record to. The partitionKey option takes precedence. If neither is set, the
     * partitioner chooses the partition.
     */
    @Metadata(label = "producer",
              description = "The partition (0-based) to send the record to. The partitionKey option takes precedence. If"
                            + " neither is set, the partitioner chooses the partition.",
              javaType = "Integer")
    public static final String PARTITION_KEY = "CamelKafkaPartitionKey";
    /**
     * The partition where the message was stored
     */
    @Metadata(label = "consumer", description = "The partition where the message was stored", javaType = "Integer",
              important = true)
    public static final String PARTITION = "CamelKafkaPartition";
    /**
     * Producer: the key of the record, converted for the keySerializer. The key option takes precedence, except for an
     * element of an Iterable body that is an Exchange or a Message with this header. The default partitioner sends the
     * records with the same key to the same partition (unless partitionerIgnoreKeys is true). Consumer: the key of the
     * record. The header is not set when the record has no key.
     */
    @Metadata(description = "Producer: the key of the record, converted for the keySerializer. The key option takes"
                            + " precedence, except for an element of an Iterable body that is an Exchange or a Message with"
                            + " this header. The default partitioner sends the records with the same key to the same"
                            + " partition (unless partitionerIgnoreKeys is true). Consumer: the key of the record. The header"
                            + " is not set when the record has no key.",
              javaType = "Object", required = true, important = true)
    public static final String KEY = "CamelKafkaKey";
    /**
     * The topic from where the message originated
     */
    @Metadata(label = "consumer", description = "The topic from where the message originated", javaType = "String",
              important = true)
    public static final String TOPIC = "CamelKafkaTopic";
    /**
     * The topic to send the record to, instead of the topic of the endpoint. The producer removes the header from the
     * message.
     */
    @Metadata(label = "producer",
              description = "The topic to send the record to, instead of the topic of the endpoint. The producer removes the"
                            + " header from the message.",
              javaType = "String")
    public static final String OVERRIDE_TOPIC = "CamelKafkaOverrideTopic";
    /**
     * The offset of the message
     */
    @Metadata(label = "consumer", description = "The offset of the message", javaType = "Long", important = true)
    public static final String OFFSET = "CamelKafkaOffset";
    /**
     * The headers of the record, as the Kafka Headers object. The headers are also mapped one by one to message
     * headers, through the headerFilterStrategy and the headerDeserializer.
     */
    @Metadata(label = "consumer",
              description = "The headers of the record, as the Kafka Headers object. The headers are also mapped one by one"
                            + " to message headers, through the headerFilterStrategy and the headerDeserializer.",
              javaType = "org.apache.kafka.common.header.Headers")
    public static final String HEADERS = "CamelKafkaHeaders";
    /**
     * Whether the record is the last record of its partition in the current poll. Only set when autoCommitEnable is
     * false or offsetRepository is set, and not in batching mode.
     */
    @Metadata(label = "consumer",
              description = "Whether the record is the last record of its partition in the current poll. Only set when"
                            + " autoCommitEnable is false or offsetRepository is set, and not in batching mode.",
              javaType = "Boolean")
    public static final String LAST_RECORD_BEFORE_COMMIT = "CamelKafkaLastRecordBeforeCommit";
    /**
     * Whether the record is the last record of the current poll. Only set when autoCommitEnable is false,
     * offsetRepository is set or allowManualCommit is true, and not in batching mode.
     */
    @Metadata(label = "consumer",
              description = "Whether the record is the last record of the current poll. Only set when autoCommitEnable is"
                            + " false, offsetRepository is set or allowManualCommit is true, and not in batching mode.",
              javaType = "Boolean")
    public static final String LAST_POLL_RECORD = "CamelKafkaLastPollRecord";
    /**
     * The timestamp of the record, in milliseconds since the epoch: the create time or the log append time, as
     * configured on the topic.
     */
    @Metadata(label = "consumer",
              description = "The timestamp of the record, in milliseconds since the epoch: the create time or the log"
                            + " append time, as configured on the topic.",
              javaType = "Long")
    public static final String TIMESTAMP = "CamelKafkaTimestamp";
    /**
     * The timestamp of the record, in milliseconds since the epoch, the same value as the CamelKafkaTimestamp header.
     * Message.getMessageTimestamp() returns it.
     */
    @Metadata(label = "consumer",
              description = "The timestamp of the record, in milliseconds since the epoch, the same value as the"
                            + " CamelKafkaTimestamp header. Message.getMessageTimestamp() returns it.",
              javaType = "Long")
    public static final String MESSAGE_TIMESTAMP = Exchange.MESSAGE_TIMESTAMP;
    /**
     * The timestamp of the record, in milliseconds since the epoch. If not set, the Kafka producer uses the current
     * time. On a topic with the LogAppendTime timestamp type, the broker replaces it with its own time. The producer
     * removes the header from the message.
     */
    @Metadata(label = "producer",
              description = "The timestamp of the record, in milliseconds since the epoch. If not set, the Kafka producer uses"
                            + " the current time. On a topic with the LogAppendTime timestamp type, the broker replaces it"
                            + " with its own time. The producer removes the header from the message.",
              javaType = "Long")
    public static final String OVERRIDE_TIMESTAMP = "CamelKafkaOverrideTimestamp";

    @Deprecated
    public static final String KAFKA_DEFAULT_ENCODER = "kafka.serializer.DefaultEncoder";
    @Deprecated
    public static final String KAFKA_STRING_ENCODER = "kafka.serializer.StringEncoder";

    public static final String KAFKA_DEFAULT_SERIALIZER = "org.apache.kafka.common.serialization.StringSerializer";
    public static final String KAFKA_DEFAULT_DESERIALIZER = "org.apache.kafka.common.serialization.StringDeserializer";
    public static final String PARTITIONER_RANGE_ASSIGNOR = "org.apache.kafka.clients.consumer.RangeAssignor";
    /**
     * The RecordMetadata (topic, partition, offset and timestamp) that Kafka returned for the sent records. Only set
     * when the recordMetadata option is true.
     */
    @Metadata(label = "producer",
              description = "The RecordMetadata (topic, partition, offset and timestamp) that Kafka returned for the sent"
                            + " records. Only set when the recordMetadata option is true.",
              javaType = "List<RecordMetadata>")
    public static final String KAFKA_RECORD_META = "CamelKafkaRecordMeta";
    /**
     * The KafkaManualCommit whose commit() method commits the offset of the record (in batching mode, the batch
     * exchange has the one of the last record). Only set when allowManualCommit is true.
     */
    @Metadata(label = "consumer",
              description = "The KafkaManualCommit whose commit() method commits the offset of the record (in batching mode,"
                            + " the batch exchange has the one of the last record). Only set when allowManualCommit is true.",
              javaType = "org.apache.camel.component.kafka.consumer.KafkaManualCommit")
    public static final String MANUAL_COMMIT = "CamelKafkaManualCommit";

    /** Exchange property retaining source offsets when message headers are removed or replaced. */
    public static final String EXACTLY_ONCE_METADATA_PROPERTY = "CamelKafkaExactlyOnceMetadata";
    /** Exchange property set when an exactly-once Kafka transaction was aborted. */
    public static final String EXACTLY_ONCE_TRANSACTION_ABORTED_PROPERTY = "CamelKafkaExactlyOnceTransactionAborted";
    /** Exchange property retaining the first Kafka send failure after an error handler handles it. */
    public static final String EXACTLY_ONCE_SEND_FAILURE_PROPERTY = "CamelKafkaExactlyOnceSendFailure";
    /** Exchange property retaining a failed Kafka DLQ send while a source failure is being handled. */
    public static final String EXACTLY_ONCE_SECONDARY_SEND_FAILURE_PROPERTY
            = "CamelKafkaExactlyOnceSecondarySendFailure";
    /** Suppresses the send-failure marker for a synthetic in-transaction redelivery rejection. */
    public static final String EXACTLY_ONCE_SUPPRESS_NEXT_SEND_FAILURE_PROPERTY
            = "CamelKafkaExactlyOnceSuppressNextSendFailure";
    /** Marks the synthetic in-transaction redelivery rejection. */
    public static final String EXACTLY_ONCE_RETRY_ROLLBACK_PROPERTY
            = "CamelKafkaExactlyOnceRetryRollback";
    /** Exchange property identifying the exactly-once producer transaction registered for the source exchange. */
    public static final String EXACTLY_ONCE_PRODUCER_TRANSACTION_ID_PROPERTY
            = "CamelKafkaExactlyOnceProducerTransactionId";

    public static final String KAFKA_SUBSCRIBE_ADAPTER = "subscribeAdapter";

    private KafkaConstants() {
        // Utility class
    }
}
