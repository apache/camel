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
package org.apache.camel.component.azure.eventhubs;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class EventHubsConstants {
    public static final String HEADER_PREFIX = "CamelAzureEventHubs";
    public static final String COMPLETED_BY_SIZE = "size";
    public static final String COMPLETED_BY_TIMEOUT = "timeout";
    public static final String UNCOMPLETED = "uncompleted";
    // common headers, set by consumer and evaluated by producer
    /**
     * (producer) The partition key of the events, which Event Hubs hashes to choose the partition; it overrides the
     * partitionKey option. A header that still holds the partition key of the event received by an azure-eventhubs
     * consumer is not taken as set by the route. (consumer) The partition key that the event was published with, if it
     * has one.
     */
    @Metadata(description = "(producer) The partition key of the events, which Event Hubs hashes to choose the partition;"
                            + " it overrides the partitionKey option. A header that still holds the partition key of the"
                            + " event received by an azure-eventhubs consumer is not taken as set by the route.\n"
                            + "(consumer) The partition key that the event was published with, if it has one.",
              javaType = "String")
    public static final String PARTITION_KEY = HEADER_PREFIX + "PartitionKey";
    /**
     * (producer) The id of the partition to send the events to; it overrides the partitionId option. A header that
     * still holds the partition id of the event received by an azure-eventhubs consumer is not taken as set by the
     * route. (consumer) The id of the partition that the event was received from.
     */
    @Metadata(description = "(producer) The id of the partition to send the events to; it overrides the partitionId"
                            + " option. A header that still holds the partition id of the event received by an"
                            + " azure-eventhubs consumer is not taken as set by the route.\n"
                            + "(consumer) The id of the partition that the event was received from.",
              javaType = "String")
    public static final String PARTITION_ID = HEADER_PREFIX + "PartitionId";
    // exchange properties set by the consumer with the partition of the received event, so the producer can tell
    // the headers above apart from a partition chosen by the route. A route that wants to keep the received
    // partition, for example when mirroring between Event Hubs with the same partitions, removes the property.
    public static final String RECEIVED_PARTITION_KEY = HEADER_PREFIX + "ReceivedPartitionKey";
    public static final String RECEIVED_PARTITION_ID = HEADER_PREFIX + "ReceivedPartitionId";
    // headers set by the consumer only
    /**
     * The offset of the event in its partition, from the deprecated EventData.getOffset(): a Long, or null when the
     * offset is not a number.
     */
    @Deprecated
    @Metadata(label = "consumer",
              description = "The offset of the event in its partition, from the deprecated EventData.getOffset(): a Long,"
                            + " or null when the offset is not a number.",
              javaType = "Long",
              deprecationNote = "Use CamelAzureEventHubsOffsetString; the Azure SDK deprecated the numeric offset, which"
                                + " does not work for geo-replicated namespaces")
    public static final String OFFSET = HEADER_PREFIX + "Offset";
    /**
     * The offset of the event in its partition (EventData.getOffsetString()). It is not always a number: the offsets of
     * geo-replicated namespaces are not numeric.
     */
    @Metadata(label = "consumer",
              description = "The offset of the event in its partition (EventData.getOffsetString()). It is not always a"
                            + " number: the offsets of geo-replicated namespaces are not numeric.",
              javaType = "String")
    public static final String OFFSET_STRING = HEADER_PREFIX + "OffsetString";
    /**
     * The instant (in UTC) at which the event was enqueued in its partition.
     */
    @Metadata(label = "consumer",
              description = "The instant (in UTC) at which the event was enqueued in its partition.",
              javaType = "java.time.Instant")
    public static final String ENQUEUED_TIME = HEADER_PREFIX + "EnqueuedTime";
    /**
     * The sequence number that Event Hubs assigned to the event when it was enqueued, unique within its partition.
     */
    @Metadata(label = "consumer",
              description = "The sequence number that Event Hubs assigned to the event when it was enqueued, unique"
                            + " within its partition.",
              javaType = "Long")
    public static final String SEQUENCE_NUMBER = HEADER_PREFIX + "SequenceNumber";
    /**
     * The application properties of the event (EventData.getProperties()), as one map. The azure-eventhubs producer
     * sends the message headers as these properties.
     */
    @Metadata(label = "consumer",
              description = "The application properties of the event (EventData.getProperties()), as one map. The"
                            + " azure-eventhubs producer sends the message headers as these properties.",
              javaType = "Map<String, Object>")
    public static final String METADATA = HEADER_PREFIX + "Metadata";
    /**
     * The time at which the event was enqueued, in milliseconds since the epoch.
     */
    @Metadata(label = "consumer",
              description = "The time at which the event was enqueued, in milliseconds since the epoch.",
              javaType = "long")
    public static final String MESSAGE_TIMESTAMP = Exchange.MESSAGE_TIMESTAMP;
    /**
     * Why the checkpoint of the partition was updated: size when the completion of this exchange reached
     * checkpointBatchSize, timeout when checkpointBatchTimeout had passed. Set when the exchange completes, after the
     * route, so only completion callbacks see it; not set when neither applies.
     */
    @Metadata(label = "consumer",
              description = "Why the checkpoint of the partition was updated: size when the completion of this exchange"
                            + " reached checkpointBatchSize, timeout when checkpointBatchTimeout had passed. Set when the"
                            + " exchange completes, after the route, so only completion callbacks see it; not set when"
                            + " neither applies.",
              javaType = "String")
    public static final String CHECKPOINT_UPDATED_BY = HEADER_PREFIX + "CheckpointUpdatedBy";

    private EventHubsConstants() {
    }
}
