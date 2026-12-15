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
package org.apache.camel.component.aws2.kinesis;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public interface Kinesis2Constants {

    /**
     * The sequence number of the record. The consumer sets it to the sequence number of the record that it read. The
     * producer sets it, after it sent a single record, to the sequence number that Kinesis gave the record. When the
     * header is set before the producer sends a single record, its value is sent as the SequenceNumberForOrdering of
     * the PutRecord request.
     */
    @Metadata(description = "The sequence number of the record. The consumer sets it to the sequence number of the record"
                            + " that it read. The producer sets it, after it sent a single record, to the sequence number"
                            + " that Kinesis gave the record. When the header is set before the producer sends a single"
                            + " record, its value is sent as the SequenceNumberForOrdering of the PutRecord request.",
              javaType = "String")
    String SEQUENCE_NUMBER = "CamelAwsKinesisSequenceNumber";
    /**
     * Set by the consumer: the approximate time when Kinesis stored the record (its ApproximateArrivalTimestamp), as a
     * java.time.Instant.
     */
    @Metadata(description = "Set by the consumer: the approximate time when Kinesis stored the record (its"
                            + " ApproximateArrivalTimestamp), as a java.time.Instant.",
              javaType = "String")
    String APPROX_ARRIVAL_TIME = "CamelAwsKinesisApproximateArrivalTimestamp";
    /**
     * The partition key of the record, whose MD5 hash Kinesis uses to choose the shard of the record. The producer
     * requires it for a single record, and for the records of a batch that the CamelAwsKinesisPartitionKeys header does
     * not cover. The consumer sets it to the partition key of the record that it read.
     */
    @Metadata(description = "The partition key of the record, whose MD5 hash Kinesis uses to choose the shard of the"
                            + " record. The producer requires it for a single record, and for the records of a batch that"
                            + " the CamelAwsKinesisPartitionKeys header does not cover. The consumer sets it to the"
                            + " partition key of the record that it read.",
              javaType = "String")
    String PARTITION_KEY = "CamelAwsKinesisPartitionKey";
    /**
     * Set by the consumer: the approximate arrival time of the record, in milliseconds since the epoch, rounded down to
     * the second.
     */
    @Metadata(description = "Set by the consumer: the approximate arrival time of the record, in milliseconds since the"
                            + " epoch, rounded down to the second.",
              javaType = "long")
    String MESSAGE_TIMESTAMP = Exchange.MESSAGE_TIMESTAMP;
    /**
     * Set by KinesisConsumerOffsetProcessor, a processor that a route can call for the resumable EIP: the offset of the
     * record, as a Resumable made of its shard ID and its sequence number, which the resume strategy stores as the last
     * offset of the shard.
     */
    @Metadata(label = "consumer",
              description = "Set by KinesisConsumerOffsetProcessor, a processor that a route can call for the resumable"
                            + " EIP: the offset of the record, as a Resumable made of its shard ID and its sequence"
                            + " number, which the resume strategy stores as the last offset of the shard.",
              javaType = "org.apache.camel.resume.Resumable")
    String OFFSET = Exchange.OFFSET;

    /**
     * Not a message header: the name of the KinesisResumeAction bean that the consumer looks up in the registry when it
     * uses a resume strategy. The consumer creates an instance of its class for each shard, which sets where the shard
     * starts.
     */
    @Metadata(label = "consumer",
              description = "Not a message header: the name of the KinesisResumeAction bean that the consumer looks up in"
                            + " the registry when it uses a resume strategy. The consumer creates an instance of its class"
                            + " for each shard, which sets where the shard starts.",
              javaType = "String")
    String RESUME_ACTION = "CamelKinesisDbResumeAction";

    /**
     * The ID of the shard of the record. The consumer sets it to the shard that it read the record from. The producer
     * sets it, after it sent a single record, to the shard where Kinesis stored the record.
     */
    @Metadata(description = "The ID of the shard of the record. The consumer sets it to the shard that it read the record"
                            + " from. The producer sets it, after it sent a single record, to the shard where Kinesis"
                            + " stored the record.",
              javaType = "String")
    String SHARD_ID = "CamelAwsKinesisShardId";

    /**
     * The name of the stream the record was read from.
     */
    @Metadata(label = "consumer", description = "The name of the stream the record was read from.", javaType = "String")
    String STREAM_NAME = "CamelAwsKinesisStreamName";

    /**
     * The partition keys of the records of a batch (a body that is an Iterable), as a List of String: the record at
     * each index gets the key at the same index. The records after the end of the list get the
     * CamelAwsKinesisPartitionKey header, which they then require. An empty list fails the exchange. Not used for a
     * single record.
     */
    @Metadata(label = "producer",
              description = "The partition keys of the records of a batch (a body that is an Iterable), as a List of"
                            + " String: the record at each index gets the key at the same index. The records after the"
                            + " end of the list get the CamelAwsKinesisPartitionKey header, which they then require. An"
                            + " empty list fails the exchange. Not used for a single record.",
              javaType = "List<String>")
    String PARTITION_KEYS = "CamelAwsKinesisPartitionKeys";

    // Batch operation response metadata
    /**
     * Set by the producer after it sent a batch (a body that is an Iterable): the number of records of the batch that
     * Kinesis did not write, after the retries of the producer.
     */
    @Metadata(label = "producer",
              description = "Set by the producer after it sent a batch (a body that is an Iterable): the number of records"
                            + " of the batch that Kinesis did not write, after the retries of the producer.",
              javaType = "Integer")
    String FAILED_RECORD_COUNT = "CamelAwsKinesisFailedRecordCount";
    /**
     * Set by the producer after it sent a batch (a body that is an Iterable): the number of records of the batch.
     */
    @Metadata(label = "producer",
              description = "Set by the producer after it sent a batch (a body that is an Iterable): the number of records"
                            + " of the batch.",
              javaType = "Integer")
    String RECORD_COUNT = "CamelAwsKinesisRecordCount";
}
