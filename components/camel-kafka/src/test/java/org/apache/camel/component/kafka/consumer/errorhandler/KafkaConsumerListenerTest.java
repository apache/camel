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
package org.apache.camel.component.kafka.consumer.errorhandler;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.camel.component.kafka.SeekPolicy;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Each consumer thread works with its own {@link KafkaConsumerListener#copy()} of the listener of the route, so the
 * threads of an endpoint with {@code consumersCount} greater than 1 do not overwrite each other's Kafka consumer
 * (CAMEL-29111).
 */
class KafkaConsumerListenerTest {

    private static final TopicPartition PARTITION_0 = new TopicPartition("orders", 0);
    private static final TopicPartition PARTITION_1 = new TopicPartition("orders", 1);

    @Test
    void copyKeepsTheCheckButNotTheConsumer() {
        AtomicBoolean canContinue = new AtomicBoolean(true);
        KafkaConsumerListener listener = new KafkaConsumerListener();
        listener.setResumableCheck(o -> canContinue.get());
        listener.setSeekPolicy(SeekPolicy.BEGINNING);
        listener.setConsumer(mockConsumer(PARTITION_0));

        KafkaConsumerListener copy = listener.copy();

        assertNotSame(listener, copy);
        assertNull(copy.getConsumer(), "the copy must not keep the consumer of the listener it was copied from");
        assertEquals(SeekPolicy.BEGINNING, copy.getSeekPolicy());

        // the copy evaluates the same check as the listener of the route
        MockConsumer<Object, Object> consumer = mockConsumer(PARTITION_1);
        copy.setConsumer(consumer);
        assertTrue(copy.afterConsume(records(PARTITION_1, 0)));
        assertTrue(consumer.paused().isEmpty());

        canContinue.set(false);
        assertFalse(copy.afterConsume(records(PARTITION_1, 0)));
        assertEquals(Set.of(PARTITION_1), consumer.paused());
    }

    @Test
    void copyOfSubclassCarriesTheCheckEvenWhenTheSubclassOnlyReturnsANewInstance() {
        AtomicBoolean canContinue = new AtomicBoolean(false);
        // the subclass overrides only newInstance() and never sets the check on the new instance: copy() of the
        // base class must carry the check (and the seek policy) over, so the subclass cannot forget it
        StatefulListener listener = new StatefulListener("state");
        listener.setResumableCheck(o -> canContinue.get());
        listener.setSeekPolicy(SeekPolicy.BEGINNING);
        listener.setConsumer(mockConsumer(PARTITION_0));

        KafkaConsumerListener copy = listener.copy();

        assertNotSame(listener, copy);
        assertSame(StatefulListener.class, copy.getClass(), "the copy is of the type of the subclass");
        assertEquals("state", ((StatefulListener) copy).state, "the state of the subclass is on the copy");
        assertNull(copy.getConsumer(), "the copy must not keep the consumer of the listener it was copied from");
        assertEquals(SeekPolicy.BEGINNING, copy.getSeekPolicy());

        MockConsumer<Object, Object> consumer = mockConsumer(PARTITION_1);
        copy.setConsumer(consumer);
        assertFalse(copy.afterConsume(records(PARTITION_1, 0)), "the copy evaluates the check of the subclass");
        assertEquals(Set.of(PARTITION_1), consumer.paused());

        canContinue.set(true);
        assertTrue(copy.afterConsume(records(PARTITION_1, 0)));
        assertTrue(consumer.paused().isEmpty());
    }

    @Test
    void copiesPauseAndSeekOnlyTheirOwnConsumer() {
        KafkaConsumerListener listener = new KafkaConsumerListener();
        listener.setResumableCheck(o -> false);

        KafkaConsumerListener first = listener.copy();
        KafkaConsumerListener second = listener.copy();
        MockConsumer<Object, Object> firstConsumer = mockConsumer(PARTITION_0);
        MockConsumer<Object, Object> secondConsumer = mockConsumer(PARTITION_1);
        // the order in which the consumer threads set their consumer must not matter: the last one must not win
        first.setConsumer(firstConsumer);
        second.setConsumer(secondConsumer);

        assertFalse(first.afterConsume(records(PARTITION_0, 5)));
        assertEquals(Set.of(PARTITION_0), firstConsumer.paused());
        assertEquals(5L, firstConsumer.position(PARTITION_0), "the first consumer seeks back to its first record");
        assertTrue(secondConsumer.paused().isEmpty(), "the second consumer must not be paused by the first listener");

        assertFalse(second.afterConsume(records(PARTITION_1, 7)));
        assertEquals(Set.of(PARTITION_1), secondConsumer.paused());
        assertEquals(7L, secondConsumer.position(PARTITION_1), "the second consumer seeks back to its first record");
        assertEquals(5L, firstConsumer.position(PARTITION_0), "the first consumer must not be seeked by the second");
    }

    /** A subclass with state that overrides only {@code newInstance()}: it does not copy the check itself. */
    private static final class StatefulListener extends KafkaConsumerListener {
        private final String state;

        StatefulListener(String state) {
            this.state = state;
        }

        @Override
        protected KafkaConsumerListener newInstance() {
            return new StatefulListener(state);
        }
    }

    private static MockConsumer<Object, Object> mockConsumer(TopicPartition partition) {
        MockConsumer<Object, Object> consumer = new MockConsumer<>("earliest");
        consumer.subscribe(List.of(partition.topic()));
        consumer.updateBeginningOffsets(Map.of(partition, 0L));
        consumer.rebalance(List.of(partition));
        return consumer;
    }

    private static ConsumerRecords<Object, Object> records(TopicPartition partition, long offset) {
        return new ConsumerRecords<>(
                Map.of(partition,
                        List.of(new ConsumerRecord<>(partition.topic(), partition.partition(), offset, null, "value"))));
    }
}
