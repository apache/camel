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
package org.apache.camel.component.kafka.consumer.devconsole;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DefaultMetricsCollectorTest {

    @Test
    void skipsPartitionsWithoutCommittedOffsetAndReleasesLatch() {
        Consumer<String, String> consumer = mock(Consumer.class);
        TopicPartition p0 = new TopicPartition("t", 0);
        TopicPartition p1 = new TopicPartition("t", 1);
        when(consumer.assignment()).thenReturn(Set.of(p0, p1));
        Map<TopicPartition, OffsetAndMetadata> committed = new HashMap<>();
        committed.put(p0, new OffsetAndMetadata(5));
        committed.put(p1, null);
        when(consumer.committed(anySet())).thenReturn(committed);

        DefaultMetricsCollector collector = new DefaultMetricsCollector("t1");
        CountDownLatch latch = collector.fetchCommitRecords();
        collector.collectCommitMetrics(consumer);

        assertEquals(0, latch.getCount());
        assertEquals(1, collector.getCommitRecords().size());
        assertEquals(5, collector.getCommitRecords().get(0).offset());
    }

    @Test
    void releasesLatchWhenCommittedThrows() {
        Consumer<String, String> consumer = mock(Consumer.class);
        TopicPartition p0 = new TopicPartition("t", 0);
        when(consumer.assignment()).thenReturn(Set.of(p0));
        when(consumer.committed(anySet())).thenThrow(new TimeoutException("broker unreachable"));

        DefaultMetricsCollector collector = new DefaultMetricsCollector("t1");
        CountDownLatch latch = collector.fetchCommitRecords();
        collector.collectCommitMetrics(consumer);

        assertEquals(0, latch.getCount());
        assertEquals(0, collector.getCommitRecords().size());
    }
}
