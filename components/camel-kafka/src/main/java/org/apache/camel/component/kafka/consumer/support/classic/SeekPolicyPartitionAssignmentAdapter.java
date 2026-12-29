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

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.camel.component.kafka.SeekPolicy;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A resume strategy that uses Camel's seekTo configuration for resuming
 */
public class SeekPolicyPartitionAssignmentAdapter implements PartitionAssignmentAdapter {

    private static final Logger LOG = LoggerFactory.getLogger(SeekPolicyPartitionAssignmentAdapter.class);

    private final SeekPolicy seekPolicy;
    private final Set<TopicPartition> seekToApplied;
    // a one-argument adapter has no fetcher to mark the first poll, so it records the assignment itself
    private final boolean markAppliedOnAssignment;
    private Consumer<?, ?> consumer;

    public SeekPolicyPartitionAssignmentAdapter(SeekPolicy seekPolicy) {
        this.seekPolicy = seekPolicy;
        this.seekToApplied = ConcurrentHashMap.newKeySet();
        this.markAppliedOnAssignment = true;
    }

    public SeekPolicyPartitionAssignmentAdapter(SeekPolicy seekPolicy, Set<TopicPartition> seekToApplied) {
        this.seekPolicy = seekPolicy;
        this.seekToApplied = seekToApplied;
        this.markAppliedOnAssignment = false;
    }

    @Override
    public void setConsumer(Consumer<?, ?> consumer) {
        this.consumer = consumer;
    }

    @Override
    public void handlePartitionAssignment() {
        handlePartitionAssignment(consumer.assignment());
    }

    @Override
    public void handlePartitionAssignment(Collection<TopicPartition> partitions) {
        if (partitions.isEmpty()) {
            return;
        }
        List<TopicPartition> firstAssignment = new ArrayList<>();
        for (TopicPartition partition : partitions) {
            // seekTo stays pending until the fetcher thread polls the first records of the partition: a rebalance
            // that moves the partition before that poll must apply seekTo again on the new owner
            if (!seekToApplied.contains(partition)) {
                firstAssignment.add(partition);
            }
        }
        if (firstAssignment.isEmpty()) {
            return;
        }
        if (seekPolicy == SeekPolicy.BEGINNING) {
            LOG.debug("Seeking from the beginning of topic for partitions {}", firstAssignment);
            consumer.seekToBeginning(firstAssignment);
        } else if (seekPolicy == SeekPolicy.END) {
            LOG.debug("Seeking from the end of topic for partitions {}", firstAssignment);
            consumer.seekToEnd(firstAssignment);
        }
        if (markAppliedOnAssignment) {
            seekToApplied.addAll(firstAssignment);
        }
    }
}
