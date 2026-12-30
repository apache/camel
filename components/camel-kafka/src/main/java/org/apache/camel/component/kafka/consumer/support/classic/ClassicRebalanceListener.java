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
package org.apache.camel.component.kafka.consumer.support.classic;

import java.util.Collection;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.camel.component.kafka.KafkaConfiguration;
import org.apache.camel.component.kafka.consumer.CommitManager;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRebalanceListener;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ClassicRebalanceListener implements ConsumerRebalanceListener {

    private static final Logger LOG = LoggerFactory.getLogger(ClassicRebalanceListener.class);

    private final String threadId;
    private final KafkaConfiguration configuration;
    private final PartitionAssignmentAdapter assignmentAdapter;
    private final CommitManager commitManager;
    private final Set<TopicPartition> seekToApplied;
    // the four-argument constructor has no fetcher to mark the first poll of the route
    private final boolean markSeekToOnAssignment;

    public ClassicRebalanceListener(String threadId, KafkaConfiguration configuration,
                                    CommitManager commitManager, Consumer<?, ?> consumer) {
        this(threadId, configuration, commitManager, consumer, ConcurrentHashMap.newKeySet(), true);
    }

    public ClassicRebalanceListener(String threadId, KafkaConfiguration configuration,
                                    CommitManager commitManager, Consumer<?, ?> consumer,
                                    Set<TopicPartition> seekToApplied) {
        this(threadId, configuration, commitManager, consumer, seekToApplied, false);
    }

    private ClassicRebalanceListener(String threadId, KafkaConfiguration configuration,
                                     CommitManager commitManager, Consumer<?, ?> consumer,
                                     Set<TopicPartition> seekToApplied, boolean markSeekToOnAssignment) {
        this.threadId = threadId;
        this.configuration = configuration;
        this.commitManager = commitManager;
        this.seekToApplied = seekToApplied;
        this.markSeekToOnAssignment = markSeekToOnAssignment;

        assignmentAdapter = AssignmentAdapterHelper.resolveBuiltinResumeAdapters(configuration, seekToApplied);
        assignmentAdapter.setConsumer(consumer);
    }

    @Override
    public void onPartitionsRevoked(Collection<TopicPartition> partitions) {
        try {
            for (TopicPartition partition : partitions) {
                LOG.debug("onPartitionsRevoked: {} from {}", threadId, partition.topic());

                // only commit offsets if the component has control
                if (!configuration.isAutoCommitEnable()) {
                    commitManager.commit(partition);
                }
            }
        } finally {
            // the partitions are no longer owned: an offset that was not committed (the commit failed) must not be
            // committed after a partition is assigned to this consumer again
            partitions.forEach(commitManager::discardRecordedOffset);
        }
    }

    @Override
    public void onPartitionsLost(Collection<TopicPartition> partitions) {
        // the partitions are owned by other consumers already: a commit would fail (this consumer is no longer in the
        // group generation) or move back what the new owner committed, so the recorded offsets are only forgotten
        for (TopicPartition partition : partitions) {
            LOG.debug("onPartitionsLost: {} from {}", threadId, partition.topic());
            commitManager.discardRecordedOffset(partition);
        }
    }

    @Override
    public void onPartitionsAssigned(Collection<TopicPartition> partitions) {
        if (LOG.isDebugEnabled()) {
            partitions.forEach(p -> LOG.debug("onPartitionsAssigned: {} from {}", threadId, p.topic()));
        }

        // only the partitions assigned by this rebalance: with a cooperative assignor (or the consumer group protocol)
        // the consumer keeps the partitions it already had, and their position must not be moved
        assignmentAdapter.handlePartitionAssignment(partitions);
        if (markSeekToOnAssignment) {
            seekToApplied.addAll(partitions);
        }
    }
}
