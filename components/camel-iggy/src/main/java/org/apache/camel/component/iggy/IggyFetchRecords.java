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

import java.math.BigInteger;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import org.apache.camel.Exchange;
import org.apache.camel.component.iggy.client.IggyClientConnectionPool;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.support.BridgeExceptionHandlerToErrorHandler;
import org.apache.camel.support.task.Tasks;
import org.apache.camel.support.task.budget.Budgets;
import org.apache.iggy.client.blocking.IggyBaseClient;
import org.apache.iggy.consumergroup.Consumer;
import org.apache.iggy.consumergroup.ConsumerGroupAssignment;
import org.apache.iggy.consumergroup.ConsumerGroupDetails;
import org.apache.iggy.exception.IggyErrorCode;
import org.apache.iggy.exception.IggyResourceNotFoundException;
import org.apache.iggy.identifier.ConsumerId;
import org.apache.iggy.identifier.StreamId;
import org.apache.iggy.identifier.TopicId;
import org.apache.iggy.message.Message;
import org.apache.iggy.message.PolledMessages;
import org.apache.iggy.message.PollingStrategy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class IggyFetchRecords implements Runnable {

    private static final Logger LOG = LoggerFactory.getLogger(IggyFetchRecords.class);

    // as often as the Iggy client reads the partitions of a member of a consumer group
    private static final Duration PARTITIONS_REFRESH = Duration.ofSeconds(5);

    private final IggyConsumer iggyConsumer;
    private final IggyEndpoint endpoint;
    private final IggyConfiguration configuration;
    private final IggyClientConnectionPool iggyClientConnectionPool;
    private final BridgeExceptionHandlerToErrorHandler bridgeExceptionHandlerToErrorHandler;

    private volatile boolean running;
    private final AtomicBoolean polling = new AtomicBoolean(false);
    private final BigInteger startingOffset;
    // autoCommit=false: the offset of the next message of each partition
    private final Map<Long, BigInteger> nextOffsets = new HashMap<>();
    // autoCommit=false: the partitions that the group has given to this consumer
    private List<Long> ownPartitions = List.of();
    private long ownPartitionsReadAt;
    // pollingStrategy=last: the partitions that are polled from the stored offset from now on
    private final Set<Long> startedPartitions = new HashSet<>();
    private Long partitionsCount;
    private boolean allPartitionsStarted;
    private int partitionIndex;

    public IggyFetchRecords(IggyConsumer iggyConsumer, IggyEndpoint endpoint, IggyConfiguration configuration,
                            IggyClientConnectionPool iggyClientConnectionPool,
                            BridgeExceptionHandlerToErrorHandler bridgeExceptionHandlerToErrorHandler) {
        this.iggyConsumer = iggyConsumer;
        this.endpoint = endpoint;
        this.configuration = configuration;
        this.iggyClientConnectionPool = iggyClientConnectionPool;
        this.bridgeExceptionHandlerToErrorHandler = bridgeExceptionHandlerToErrorHandler;
        this.startingOffset = configuration.getStartingOffset() == null
                ? BigInteger.ZERO : BigInteger.valueOf(configuration.getStartingOffset());
    }

    @Override
    public void run() {
        running = true;
        while (running) {
            if (iggyConsumer.isSuspending() || iggyConsumer.isSuspended()) {
                LOG.trace("Consumer is suspended. Skipping message polling.");
                delay("IggySuspendedDelay");
                continue;
            }

            if (polling.compareAndSet(false, true)) {
                try {
                    pollMessages();
                } catch (Exception e) {
                    bridgeExceptionHandlerToErrorHandler.handleException(e);
                } finally {
                    polling.set(false);
                }
            }
        }
    }

    private void pollMessages() {
        try {
            StreamId streamId = StreamId.of(configuration.getStreamName());
            TopicId topicId = TopicId.of(endpoint.getTopicName());
            ConsumerId consumerId = ConsumerId.of(configuration.getConsumerGroupName());

            PolledMessages polledMessages;
            IggyBaseClient client = iggyClientConnectionPool.borrowObject();
            boolean polled = false;
            try {
                // a client created after a failed poll is not a member of the group yet
                iggyConsumer.joinConsumerGroupIfNeeded(client);
                polledMessages = poll(client, streamId, topicId, consumerId);
                polled = true;
            } finally {
                if (polled) {
                    iggyClientConnectionPool.returnClient(client);
                } else {
                    // the client of a failed poll may be broken (connection lost): do not hand it out again
                    iggyConsumer.clientDiscarded(client);
                    iggyClientConnectionPool.invalidateClient(client);
                }
            }

            LOG.debug("Fetched {} messages from partition {}, current offset {}",
                    polledMessages.count(),
                    polledMessages.partitionId(),
                    polledMessages.currentOffset());

            for (Message message : polledMessages.messages()) {
                Exchange exchange = createExchange(message);
                try {
                    iggyConsumer.getProcessor().process(exchange);
                } catch (Exception e) {
                    bridgeExceptionHandlerToErrorHandler.handleException(e);
                }
            }
        } catch (Exception e) {
            bridgeExceptionHandlerToErrorHandler.handleException("Error polling messages from Iggy", e);
            if (running) {
                // do not poll a server that fails again in a tight loop
                delay("IggyPollErrorDelay");
            }
        }
    }

    private void delay(String name) {
        // Use Camel's task API to avoid busy-waiting instead of Thread.sleep()
        // We use initialDelay for the actual delay, and maxIterations(1) to run once
        Tasks.foregroundTask()
                .withBudget(Budgets.iterationBudget()
                        .withMaxIterations(1)
                        .withInitialDelay(Duration.ofSeconds(1))
                        .withInterval(Duration.ZERO)
                        .build())
                .withName(name)
                .build()
                .run(endpoint.getCamelContext(), () -> true);
    }

    private PolledMessages poll(IggyBaseClient client, StreamId streamId, TopicId topicId, ConsumerId consumerId) {
        Consumer group = Consumer.group(consumerId);
        PolledMessages polledMessages;
        if (configuration.isAutoCommit() && "last".equals(configuration.getPollingStrategy()) && !allPartitionsStarted) {
            polledMessages = pollStartingWithLastMessages(client, streamId, topicId, consumerId, group);
        } else if (configuration.isAutoCommit()) {
            // the messages after the stored offset, or from the first message (pollingStrategy=first) if there is none
            polledMessages = client.messages()
                    .pollMessages(streamId,
                            topicId,
                            Optional.ofNullable(configuration.getPartitionId()),
                            group,
                            PollingStrategy.next(),
                            configuration.getPollBatchSize(),
                            true);
        } else {
            polledMessages = pollFromOwnOffset(client, streamId, topicId, consumerId, group);
        }
        return polledMessages;
    }

    /**
     * Polls the next partition of this consumer from the offset that this consumer keeps in memory. Each partition has
     * offsets of its own, so the partition must be known before the poll.
     */
    private PolledMessages pollFromOwnOffset(
            IggyBaseClient client, StreamId streamId, TopicId topicId, ConsumerId consumerId, Consumer group) {
        Long partition = configuration.getPartitionId();
        if (partition == null) {
            if (ownPartitions.isEmpty() || System.nanoTime() - ownPartitionsReadAt > PARTITIONS_REFRESH.toNanos()) {
                ownPartitions = assignedPartitions(client, streamId, topicId, consumerId);
                ownPartitionsReadAt = System.nanoTime();
            }
            if (ownPartitions.isEmpty()) {
                // the group has more members than the topic has partitions
                return new PolledMessages(0L, BigInteger.ZERO, 0L, List.of());
            }
            partitionIndex = (partitionIndex + 1) % ownPartitions.size();
            partition = ownPartitions.get(partitionIndex);
        }

        PolledMessages polledMessages = client.messages().pollMessages(streamId, topicId, Optional.of(partition), group,
                PollingStrategy.offset(nextOffsets.getOrDefault(partition, startingOffset)),
                configuration.getPollBatchSize(), false);
        List<Message> messages = polledMessages.messages();
        if (!messages.isEmpty()) {
            // not the number of messages: offsets are missing when the server has deleted old messages
            nextOffsets.put(partition, messages.get(messages.size() - 1).header().offset().add(BigInteger.ONE));
        } else if (!partition.equals(polledMessages.partitionId())) {
            // the server has given the partition to another member of the group
            ownPartitions = List.of();
        }
        return polledMessages;
    }

    /**
     * Polls the last messages of a partition of this consumer for which the group has no stored offset yet. This is
     * done once for a partition: a partition without messages is then polled from its first message. If each partition
     * of this consumer has its start, polls the next one from its stored offset.
     */
    private PolledMessages pollStartingWithLastMessages(
            IggyBaseClient client, StreamId streamId, TopicId topicId, ConsumerId consumerId, Consumer group) {
        Long partitionId = configuration.getPartitionId();
        List<Long> partitions = partitionId != null
                ? List.of(partitionId) : assignedPartitions(client, streamId, topicId, consumerId);
        for (Long partition : partitions) {
            if (startedPartitions.contains(partition)) {
                continue;
            }
            Optional<Long> id = Optional.of(partition);
            PolledMessages polledMessages = null;
            if (client.consumerOffsets().getConsumerOffset(streamId, topicId, id, group).isEmpty()) {
                polledMessages = client.messages().pollMessages(streamId, topicId, id, group,
                        PollingStrategy.last(), configuration.getPollBatchSize(), true);
                if (!partition.equals(polledMessages.partitionId())) {
                    // the server has just given the partition to another member of the group
                    return polledMessages;
                }
            }
            startedPartitions.add(partition);
            if (polledMessages != null && !polledMessages.messages().isEmpty()) {
                return polledMessages;
            }
        }

        // the other partitions belong to other members of the group now, but this consumer may get them later
        if (partitionsCount == null) {
            partitionsCount = partitionId != null
                    ? 1L
                    : client.consumerGroups().getConsumerGroup(streamId, topicId, consumerId)
                            .map(ConsumerGroupDetails::partitionsCount).orElse(null);
        }
        allPartitionsStarted = partitionsCount != null && startedPartitions.size() >= partitionsCount;

        if (partitions.isEmpty()) {
            // the group has more members than the topic has partitions
            return new PolledMessages(0L, BigInteger.ZERO, 0L, List.of());
        }
        // not without a partition: the client could then poll one that it has just got, and that has no start yet
        partitionIndex = (partitionIndex + 1) % partitions.size();
        return client.messages().pollMessages(streamId, topicId, Optional.of(partitions.get(partitionIndex)), group,
                PollingStrategy.next(), configuration.getPollBatchSize(), true);
    }

    private static List<Long> assignedPartitions(
            IggyBaseClient client, StreamId streamId, TopicId topicId, ConsumerId consumerId) {
        return client.consumerGroups().syncConsumerGroup(streamId, topicId, consumerId)
                .map(ConsumerGroupAssignment::partitions)
                // as the client does for a poll without a partition: the consumer then joins again with a new client
                .orElseThrow(() -> new IggyResourceNotFoundException(
                        IggyErrorCode.CONSUMER_GROUP_MEMBER_NOT_FOUND,
                        IggyErrorCode.CONSUMER_GROUP_MEMBER_NOT_FOUND.getCode(),
                        "The client is not a member of the consumer group " + consumerId, Optional.empty(),
                        Optional.empty()));
    }

    private Exchange createExchange(Message message) {
        Exchange exchange = iggyConsumer.createExchange(true);

        // the payload as it was sent: decoding it as text would corrupt a binary payload
        exchange.getIn().setBody(message.payload());
        exchange.getIn().setHeader(IggyConstants.MESSAGE_ID, message.header().id());
        exchange.getIn().setHeader(IggyConstants.MESSAGE_OFFSET, message.header().offset());
        exchange.getIn().setHeader(IggyConstants.MESSAGE_ORIGIN_TIMESTAMP, message.header().originTimestamp());
        exchange.getIn().setHeader(IggyConstants.MESSAGE_TIMESTAMP, message.header().timestamp());
        exchange.getIn().setHeader(IggyConstants.MESSAGE_CHECKSUM, message.header().checksum());
        exchange.getIn().setHeader(IggyConstants.MESSAGE_LENGTH, message.header().payloadLength());
        exchange.getIn().setHeader(IggyConstants.MESSAGE_SIZE, message.getSize());

        Map<String, Object> stringUserHeaders = message.userHeaders().entrySet().stream().collect(Collectors.toMap(
                k -> k.getKey().toString(),
                hv -> hv.getValue().asString() // TODO this way `HeaderKind kind` will be lost
        ));
        if (!stringUserHeaders.isEmpty()) {
            HeaderFilterStrategy headerFilterStrategy = endpoint.getHeaderFilterStrategy();
            for (Map.Entry<String, Object> entry : stringUserHeaders.entrySet()) {
                if (headerFilterStrategy == null
                        || !headerFilterStrategy.applyFilterToExternalHeaders(entry.getKey(), entry.getValue(), exchange)) {
                    exchange.getIn().setHeader(entry.getKey(), entry.getValue());
                }
            }
        }

        return exchange;
    }

    public void stop() {
        running = false;
    }
}
