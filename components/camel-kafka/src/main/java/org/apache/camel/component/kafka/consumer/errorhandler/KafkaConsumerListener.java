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

import java.util.function.Predicate;

import org.apache.camel.component.kafka.SeekPolicy;
import org.apache.camel.component.kafka.consumer.support.ProcessingResult;
import org.apache.camel.resume.ConsumerListener;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The consumer listener of the pausable EIP for Kafka. When the check of the pausable EIP fails after a poll, or the
 * processing of a record fails, it pauses the partitions and seeks each partition back to the first record of the poll
 * that was not processed, so that the consumer continues with that record after it resumes.
 */
public class KafkaConsumerListener implements ConsumerListener<Object, ProcessingResult> {
    private static final Logger LOG = LoggerFactory.getLogger(KafkaConsumerListener.class);
    private Consumer<?, ?> consumer;
    private SeekPolicy seekPolicy;
    private ConsumerRecords<?, ?> polledRecords;

    private Predicate<?> afterConsumeEval;

    public Consumer<?, ?> getConsumer() {
        return consumer;
    }

    public void setConsumer(Consumer<?, ?> consumer) {
        this.consumer = consumer;
    }

    /**
     * @deprecated the listener seeks back to the first record that was not processed and does not use the seek policy
     */
    @Deprecated(since = "4.25.0")
    public SeekPolicy getSeekPolicy() {
        return seekPolicy;
    }

    /**
     * @deprecated the listener seeks back to the first record that was not processed and does not use the seek policy
     */
    @Deprecated(since = "4.25.0")
    public void setSeekPolicy(SeekPolicy seekPolicy) {
        this.seekPolicy = seekPolicy;
    }

    @Override
    public void setResumableCheck(Predicate<?> afterConsumeEval) {
        this.afterConsumeEval = afterConsumeEval;
    }

    /**
     * Runs after every poll, before the records of the poll are processed.
     *
     * @param  polled the {@link ConsumerRecords} of the poll
     * @return        true if the records can be processed, or false when the consumer was paused
     */
    @Override
    public boolean afterConsume(Object polled) {
        polledRecords = polled instanceof ConsumerRecords<?, ?> records ? records : null;
        boolean resume = afterConsumeEval.test(null);
        if (resume) {
            LOG.debug("Resuming consumer");
            consumer.resume(consumer.assignment());
        } else {
            LOG.debug("Pausing consumer");
            consumer.pause(consumer.assignment());
            seekBack(null);
        }
        return resume;
    }

    @Override
    public boolean afterProcess(ProcessingResult result) {
        if (result.isFailed()) {
            LOG.debug("Pausing consumer due to last processing error");
            consumer.pause(consumer.assignment());
            seekBack(result);
            return false;
        }
        return true;
    }

    /**
     * Seeks the partitions of the last poll back to their first record that was not processed. The records are
     * processed one partition after the other, in the order of {@link ConsumerRecords#partitions()}: the partitions
     * before the failed record were processed, the partition of the failed record continues with that record, and the
     * partitions after it with their first record.
     *
     * @param failed the result of the record that failed, or null when no record of the poll was processed
     */
    private void seekBack(ProcessingResult failed) {
        if (polledRecords == null) {
            return;
        }
        boolean processed = failed != null && failed.getTopic() != null;
        for (TopicPartition partition : polledRecords.partitions()) {
            if (processed && partition.topic().equals(failed.getTopic())
                    && partition.partition() == failed.getPartition()) {
                seek(partition, failed.getOffset());
                processed = false;
            } else if (!processed) {
                var records = polledRecords.records(partition);
                if (!records.isEmpty()) {
                    seek(partition, records.get(0).offset());
                }
            }
        }
        polledRecords = null;
    }

    private void seek(TopicPartition partition, long offset) {
        LOG.debug("Seeking partition {} back to offset {}", partition, offset);
        consumer.seek(partition, offset);
    }
}
