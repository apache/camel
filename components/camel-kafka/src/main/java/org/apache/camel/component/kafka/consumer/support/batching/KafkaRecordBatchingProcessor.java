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
package org.apache.camel.component.kafka.consumer.support.batching;

import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.function.BinaryOperator;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.Processor;
import org.apache.camel.component.kafka.KafkaConfiguration;
import org.apache.camel.component.kafka.KafkaConstants;
import org.apache.camel.component.kafka.KafkaConsumer;
import org.apache.camel.component.kafka.consumer.CommitManager;
import org.apache.camel.component.kafka.consumer.KafkaManualCommit;
import org.apache.camel.component.kafka.consumer.support.KafkaRecordProcessor;
import org.apache.camel.component.kafka.consumer.support.ProcessingResult;
import org.apache.camel.spi.ExceptionHandler;
import org.apache.camel.spi.Synchronization;
import org.apache.camel.util.StopWatch;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.InterruptException;
import org.apache.kafka.common.errors.WakeupException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class KafkaRecordBatchingProcessor extends KafkaRecordProcessor {

    private static final Logger LOG = LoggerFactory.getLogger(KafkaRecordBatchingProcessor.class);

    /**
     * Record metadata headers that identify where a batch came from, and are therefore worth exposing on the batch
     * exchange itself when the whole batch agrees on them.
     */
    private static final List<String> COMMON_BATCH_HEADERS = List.of(KafkaConstants.TOPIC, KafkaConstants.PARTITION);

    private final KafkaConfiguration configuration;
    private final Processor processor;
    private final CommitManager commitManager;
    private final StopWatch timeoutWatch = new StopWatch();
    private final StopWatch intervalWatch = new StopWatch();
    private final Queue<Exchange> exchangeList;

    private final class CommitSynchronization implements Synchronization {
        private final ExceptionHandler exceptionHandler;
        private final int size;
        private final Map<TopicPartition, Long> batchOffsets;
        private final Map<TopicPartition, Long> firstOffsets;

        public CommitSynchronization(ExceptionHandler exceptionHandler, int size,
                                     Map<TopicPartition, Long> batchOffsets, Map<TopicPartition, Long> firstOffsets) {
            this.exceptionHandler = exceptionHandler;
            this.size = size;
            this.batchOffsets = batchOffsets;
            this.firstOffsets = firstOffsets;
        }

        private void commitBatchOffsets() {
            for (Map.Entry<TopicPartition, Long> entry : batchOffsets.entrySet()) {
                commitManager.recordOffset(entry.getKey(), entry.getValue());
                commitManager.commit(entry.getKey());
            }
        }

        /**
         * Commits the offset of the first record of the failed batch, for each partition, so the consumer polls again
         * from it after it seeks back. Without a committed offset (a new consumer group, a partition added to the
         * topic, or committed offsets that expired), the consumer would use autoOffsetReset instead, and with latest
         * (the default) skip the failed batch and the records after it. When an earlier batch of the partition
         * completed, this offset is already committed, so the commit does not move the committed offset back.
         */
        private void commitFirstOffsets() {
            for (Map.Entry<TopicPartition, Long> entry : firstOffsets.entrySet()) {
                try {
                    commitManager.recordOffset(entry.getKey(), entry.getValue() - 1);
                    commitManager.commit(entry.getKey());
                } catch (WakeupException | InterruptException e) {
                    throw e;
                } catch (KafkaException e) {
                    // break out anyway: the same Kafka consumer seeks back and polls again from the last committed offset
                    exceptionHandler.handleException(
                            "Error committing the offset of the failed batch on partition " + entry.getKey()
                                                     + ". The consumer polls again from the last committed offset.",
                            e);
                }
            }
        }

        @Override
        public void onComplete(Exchange exchange) {
            LOG.debug("Calling commit on {} exchanges using {}", size, commitManager.getClass().getSimpleName());
            commitBatchOffsets();
        }

        @Override
        public void onFailure(Exchange exchange) {
            Exception cause = exchange.getException();
            if (cause != null) {
                // Check if breakOnFirstError should be applied
                if (configuration.isBreakOnFirstError()) {
                    // Do not commit the failed batch: the consumer seeks back and polls again from the first record
                    // of the batch, so the batch is consumed again, as a failed record in streaming mode. Committing
                    // the offsets of the batch here would drop all its records, also those that were not processed.
                    if (LOG.isWarnEnabled()) {
                        LOG.warn("Error during processing {} from batch due to {}", exchange, cause.getMessage());
                        LOG.warn("Will break on first error in batch processing mode as configured. The batch of {}"
                                 + " records is not committed and is consumed again.",
                                size);
                    }
                    commitFirstOffsets();
                } else {
                    // log and continue: the batch is not committed, but the consumer goes on with the next records
                    // (it does not seek back), and the commit of a later batch moves past it, so the batch is skipped
                    exceptionHandler.handleException(
                            "Error processing a batch of " + size + " records. The consumer goes on with the next records,"
                                                     + " so the batch is skipped (breakOnFirstError=true consumes it again)",
                            exchange, cause);
                }
            } else {
                LOG.warn(
                        "Skipping auto-commit on the batch because processing the exchanged has failed and the error was not correctly handled");
            }
        }
    }

    public KafkaRecordBatchingProcessor(KafkaConfiguration configuration, Processor processor, CommitManager commitManager) {
        this.configuration = configuration;
        this.processor = processor;
        this.commitManager = commitManager;
        this.exchangeList = new ArrayBlockingQueue<>(configuration.getMaxPollRecords());
    }

    public Exchange toExchange(
            KafkaConsumer camelKafkaConsumer, TopicPartition topicPartition, ConsumerRecord<Object, Object> consumerRecord) {
        final Exchange exchange = camelKafkaConsumer.createExchange(false);
        Message message = exchange.getMessage();

        setupExchangeMessage(message, consumerRecord);

        propagateHeaders(configuration, consumerRecord, exchange);

        if (configuration.isAllowManualCommit()) {
            KafkaManualCommit manual = commitManager.getManualCommit(exchange, topicPartition, consumerRecord);
            message.setHeader(KafkaConstants.MANUAL_COMMIT, manual);
        }

        return exchange;
    }

    public ProcessingResult processExchange(KafkaConsumer camelKafkaConsumer, ConsumerRecords<Object, Object> consumerRecords) {
        LOG.debug("There's {} records to process ... max poll is set to {}", consumerRecords.count(),
                configuration.getMaxPollRecords());

        // Aggregate all consumer records in a single exchange
        if (exchangeList.isEmpty()) {
            timeoutWatch.takenAndRestart();
            intervalWatch.restart();
        }

        // If timeout has expired, process current batch but continue to handle new records
        if (hasExpiredRecords(consumerRecords)) {
            LOG.debug(
                    "The polling timeout has expired with {} records in cache. Dispatching the incomplete batch for processing",
                    exchangeList.size());

            // poll timeout has elapsed, so check for expired records
            ProcessingResult result = processAndClearBatch(camelKafkaConsumer);

            // if breakOnFirstError was hit, return immediately
            if (result.isBreakOnErrorHit()) {
                return result;
            }
        }

        // Always add new records after handling any expiration
        for (ConsumerRecord<Object, Object> consumerRecord : consumerRecords) {
            TopicPartition tp = new TopicPartition(consumerRecord.topic(), consumerRecord.partition());
            Exchange childExchange = toExchange(camelKafkaConsumer, tp, consumerRecord);

            exchangeList.add(childExchange);

            if (exchangeList.size() >= configuration.getMaxPollRecords()) {
                ProcessingResult result = processAndClearBatch(camelKafkaConsumer);

                // if breakOnFirstError was hit, return immediately
                if (result.isBreakOnErrorHit()) {
                    return result;
                }
            }
        }

        // None of the states provided by the processing result are relevant for batch processing. We can simply return the
        // default state
        return ProcessingResult.newUnprocessed();
    }

    /**
     * Removes the records of the given partitions from the incomplete batch, and releases their exchanges. Called when
     * the partitions are revoked or lost (inside the poll, on the consumer thread): the batch must not process them and
     * commit their offsets, which could move back the offset that the new owner of a partition committed. The new owner
     * reads them again from the committed offset (also this consumer, if the partition is assigned to it again). Also
     * called on a resume, which seeks the partitions back to the committed offset (on the consumer thread, after the
     * poll): the consumer reads these records again.
     */
    void discardBufferedRecords(KafkaConsumer camelKafkaConsumer, Collection<TopicPartition> partitions) {
        if (exchangeList.isEmpty() || partitions.isEmpty()) {
            return;
        }
        int discarded = 0;
        Iterator<Exchange> it = exchangeList.iterator();
        while (it.hasNext()) {
            Exchange exchange = it.next();
            Message message = exchange.getMessage();
            String topic = message.getHeader(KafkaConstants.TOPIC, String.class);
            Integer partition = message.getHeader(KafkaConstants.PARTITION, Integer.class);
            if (topic != null && partition != null && partitions.contains(new TopicPartition(topic, partition))) {
                it.remove();
                camelKafkaConsumer.releaseExchange(exchange, false);
                discarded++;
            }
        }
        if (discarded > 0) {
            LOG.debug("Discarded {} records of the incomplete batch from the partitions {} ({} records left)",
                    discarded, partitions, exchangeList.size());
        }
    }

    private boolean hasExpiredRecords(ConsumerRecords<Object, Object> consumerRecords) {
        // no records in batch
        if (exchangeList.isEmpty()) {
            return false;
        }
        // timeout is only triggered if we no new records
        boolean timeout = consumerRecords.isEmpty() && timeoutWatch.taken() >= configuration.getPollTimeoutMs();
        // interval is triggered if enabled, and it has been X time since last batch completion
        boolean interval = configuration.getBatchingIntervalMs() != null
                && intervalWatch.taken() >= configuration.getBatchingIntervalMs();
        return timeout || interval;
    }

    /**
     * Copies the record metadata headers that are identical across every record in the batch onto the batch exchange,
     * so a route can read them - for example to store the topic in a variable - before splitting the batch.
     * <p>
     * A header is only propagated when every record in the batch carries the same value for it. Headers that vary
     * within the batch are left off, because no single value would be correct for the batch as a whole.
     */
    static void propagateCommonHeaders(List<Exchange> exchanges, Message batchMessage) {
        for (String header : COMMON_BATCH_HEADERS) {
            Object common = commonHeaderValue(exchanges, header);
            if (common != null) {
                batchMessage.setHeader(header, common);
            }
        }
    }

    /**
     * Returns the value of the given header when every exchange in the batch carries the same non-null value for it,
     * otherwise null.
     */
    private static Object commonHeaderValue(List<Exchange> exchanges, String header) {
        Object common = null;
        for (Exchange exchange : exchanges) {
            Object value = exchange.getMessage().getHeader(header);
            if (value == null) {
                return null;
            }
            if (common == null) {
                common = value;
            } else if (!common.equals(value)) {
                return null;
            }
        }
        return common;
    }

    /**
     * Returns, for each partition of the batch, the offset of its last record (with {@code Math::max}) or of its first
     * record (with {@code Math::min}).
     */
    private static Map<TopicPartition, Long> computeBatchOffsets(List<Exchange> exchanges, BinaryOperator<Long> pick) {
        Map<TopicPartition, Long> offsets = new HashMap<>();
        for (Exchange ex : exchanges) {
            Message msg = ex.getMessage();
            String topic = (String) msg.getHeader(KafkaConstants.TOPIC);
            Integer partition = (Integer) msg.getHeader(KafkaConstants.PARTITION);
            Long offset = (Long) msg.getHeader(KafkaConstants.OFFSET);
            if (topic != null && partition != null && offset != null) {
                TopicPartition tp = new TopicPartition(topic, partition);
                offsets.merge(tp, offset, pick);
            }
        }
        return offsets;
    }

    private ProcessingResult processAndClearBatch(KafkaConsumer camelKafkaConsumer) {
        try {
            return processBatch(camelKafkaConsumer);
        } finally {
            // clear the batch even when processing it throws: the processor is kept while the Kafka consumer is
            // connected, and a queue that fills up refuses every record of the next polls
            exchangeList.clear();
            timeoutWatch.takenAndRestart(); // restart timer after batch processed
        }
    }

    private ProcessingResult processBatch(KafkaConsumer camelKafkaConsumer) {
        intervalWatch.restart();

        // Create the bundle exchange
        Exchange exchange = camelKafkaConsumer.createExchange(false);
        try {
            Message message = exchange.getMessage();
            var exchanges = exchangeList.stream().toList();
            message.setBody(exchanges);
            propagateCommonHeaders(exchanges, message);

            if (configuration.isAllowManualCommit()) {
                Exchange last = exchanges.isEmpty() ? null : exchanges.get(exchanges.size() - 1);
                if (last != null) {
                    message.setHeader(KafkaConstants.MANUAL_COMMIT,
                            last.getMessage().getHeader(KafkaConstants.MANUAL_COMMIT));
                }
                return manualCommitResultProcessing(camelKafkaConsumer, exchange, exchanges);
            }
            return autoCommitResultProcessing(camelKafkaConsumer, exchange, exchanges);
        } finally {
            // Release the exchange even if metadata creation or header preparation fails.
            camelKafkaConsumer.releaseExchange(exchange, false);
        }
    }

    /*
     * The flow to execute when using auto-commit
     */
    private ProcessingResult autoCommitResultProcessing(
            KafkaConsumer camelKafkaConsumer, Exchange exchange, List<Exchange> exchanges) {
        ExceptionHandler exceptionHandler = camelKafkaConsumer.getExceptionHandler();
        Map<TopicPartition, Long> batchOffsets = computeBatchOffsets(exchanges, Math::max);
        Map<TopicPartition, Long> firstOffsets = computeBatchOffsets(exchanges, Math::min);
        CommitSynchronization commitSynchronization
                = new CommitSynchronization(exceptionHandler, exchanges.size(), batchOffsets, firstOffsets);
        exchange.getExchangeExtension().addOnCompletion(commitSynchronization);
        try {
            processor.process(exchange);
        } catch (Exception e) {
            exchange.setException(e);
        }
        if (exchange.getException() != null) {
            // For auto-commit mode with breakOnFirstError, we let the CommitSynchronization handle the commit
            // but we need to return the appropriate ProcessingResult to trigger the seek-back
            if (configuration.isBreakOnFirstError()) {
                // Find the first exchange with data to provide context for the ProcessingResult
                Exchange firstExchange = exchanges.isEmpty() ? null : exchanges.get(0);
                if (firstExchange != null) {
                    Message message = firstExchange.getMessage();
                    String topic = (String) message.getHeader(KafkaConstants.TOPIC);
                    Integer partition = (Integer) message.getHeader(KafkaConstants.PARTITION);
                    Long offset = (Long) message.getHeader(KafkaConstants.OFFSET);
                    if (topic != null && partition != null && offset != null) {
                        return new ProcessingResult(true, true, topic, partition, offset);
                    }
                }
                // Fallback if no record info available
                return new ProcessingResult(true, true);
            }
            // If breakOnFirstError is not enabled, let the CommitSynchronization.onFailure() handle it normally
        }
        return ProcessingResult.newUnprocessed();
    }

    /*
     * The flow to execute when the integrations perform manual commit on their own
     */
    private ProcessingResult manualCommitResultProcessing(
            KafkaConsumer camelKafkaConsumer, Exchange exchange, List<Exchange> exchanges) {
        try {
            processor.process(exchange);
        } catch (Exception e) {
            exchange.setException(e);
        }
        if (exchange.getException() != null) {
            ExceptionHandler exceptionHandler = camelKafkaConsumer.getExceptionHandler();
            boolean breakOnErrorHit = processException(exchange, exceptionHandler);
            if (breakOnErrorHit) {
                // Find the first exchange with data to provide context
                Exchange firstExchange = exchanges.isEmpty() ? null : exchanges.get(0);
                if (firstExchange != null) {
                    Message message = firstExchange.getMessage();
                    String topic = (String) message.getHeader(KafkaConstants.TOPIC);
                    Integer partition = (Integer) message.getHeader(KafkaConstants.PARTITION);
                    Long offset = (Long) message.getHeader(KafkaConstants.OFFSET);
                    if (topic != null && partition != null && offset != null) {
                        return new ProcessingResult(true, true, topic, partition, offset);
                    }
                }
                // Fallback if no record info available
                return new ProcessingResult(true, true);
            }
        }
        return ProcessingResult.newUnprocessed();
    }

    private boolean processException(Exchange exchange, ExceptionHandler exceptionHandler) {
        // processing failed due to an unhandled exception, what should we do
        if (configuration.isBreakOnFirstError()) {
            // we are failing and we should break out
            if (LOG.isWarnEnabled()) {
                Exception exc = exchange.getException();
                LOG.warn("Error during processing {} from batch due to {}", exchange, exc.getMessage());
                LOG.warn("Will break on first error in batch processing mode as configured.");
            }

            // when route uses NOOP Commit Manager it will rely
            // on the route implementation to explicitly commit offset
            // when route uses Synch/Asynch Commit Manager it will
            // ALWAYS commit the offset for the failing record
            // and will ALWAYS retry it
            commitManager.commit();

            // break out of processing
            return true;
        } else {
            // will handle/log the exception and then continue to next
            exceptionHandler.handleException("Error during processing", exchange, exchange.getException());
        }

        return false;
    }
}
