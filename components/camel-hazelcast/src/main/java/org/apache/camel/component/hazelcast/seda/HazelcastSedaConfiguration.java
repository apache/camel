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
package org.apache.camel.component.hazelcast.seda;

import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

/**
 * Hazelcast SEDA Component configuration.
 */
@UriParams
public class HazelcastSedaConfiguration {

    // is the cache name
    private transient String queueName;

    @UriParam(label = "seda", defaultValue = "1",
              description = "The number of consumer threads that poll the Hazelcast queue concurrently.")
    private int concurrentConsumers = 1;
    @UriParam(label = "seda", defaultValue = "1000",
              description = "Milliseconds that a poll of the consumer waits for a message, at most 1000: a longer value"
                            + " has the effect of 1000. When it times out, the consumer checks whether it is still"
                            + " running and polls again, so a lower value lets it stop sooner. The value must be"
                            + " greater than 0.")
    private int pollTimeout = 1000;
    @UriParam(label = "seda", defaultValue = "1000",
              description = "Milliseconds before the consumer continues polling after an error has occurred, or "
                            + "after a transacted consumer rolled back the transaction of a failed exchange (the "
                            + "message is then on the queue again).")
    private int onErrorDelay = 1000;
    @UriParam(label = "seda", security = "insecure:serialization",
              description = "If set to true, the whole Exchange is transferred. Headers or a body that are not"
                            + " serializable are skipped. Set it on both the producer and the consumer: the producer puts"
                            + " the whole Exchange on the queue, and the consumer restores its headers and exchange"
                            + " properties. A consumer without it takes only the body.")
    private boolean transferExchange;
    @UriParam(label = "seda",
              description = "If set to true then the consumer runs in transaction mode, where the messages in the "
                            + "seda queue will only be removed if the transaction commits, which happens when the "
                            + "processing is complete. A Hazelcast transaction belongs to the thread that began it, "
                            + "so each consumer thread waits for its exchange to complete, also when the route "
                            + "continues on another thread, before it takes the next message. The exchange must "
                            + "complete within the Hazelcast transaction timeout (2 minutes by default): when it "
                            + "takes longer, the commit fails, the transaction is rolled back and the message is "
                            + "consumed again.")
    private boolean transacted;

    public HazelcastSedaConfiguration() {
    }

    public int getConcurrentConsumers() {
        return concurrentConsumers;
    }

    public String getQueueName() {
        return queueName;
    }

    public void setQueueName(String queueName) {
        this.queueName = queueName;
    }

    /**
     * The number of consumer threads that poll the Hazelcast queue concurrently.
     */
    public void setConcurrentConsumers(final int concurrentConsumers) {
        this.concurrentConsumers = concurrentConsumers;
    }

    /**
     * @deprecated use pollTimeout instead
     */
    @Deprecated
    public int getPollInterval() {
        return pollTimeout;
    }

    /**
     * @deprecated use pollTimeout instead
     */
    @Deprecated
    public void setPollInterval(int pollInterval) {
        setPollTimeout(pollInterval);
    }

    public int getPollTimeout() {
        return pollTimeout;
    }

    /**
     * Milliseconds that a poll of the consumer waits for a message, at most 1000: a longer value has the effect of
     * 1000. When it times out, the consumer checks whether it is still running and polls again, so a lower value lets
     * it stop sooner. The value must be greater than 0.
     */
    public void setPollTimeout(int pollTimeout) {
        if (pollTimeout <= 0) {
            throw new IllegalArgumentException("Property pollTimeout must be a positive number, was " + pollTimeout);
        }
        this.pollTimeout = pollTimeout;
    }

    public boolean isTransferExchange() {
        return transferExchange;
    }

    /**
     * Milliseconds before the consumer continues polling after an error has occurred, or after a transacted consumer
     * rolled back the transaction of a failed exchange (the message is then on the queue again).
     */
    public void setOnErrorDelay(int onErrorDelay) {
        if (onErrorDelay < 0) {
            throw new IllegalArgumentException("Property onErrorDelay must be a positive number, was " + onErrorDelay);
        }
        this.onErrorDelay = onErrorDelay;
    }

    public int getOnErrorDelay() {
        return onErrorDelay;
    }

    /**
     * If set to true, the whole Exchange is transferred. Headers or a body that are not serializable are skipped. Set
     * it on both the producer and the consumer: the producer puts the whole Exchange on the queue, and the consumer
     * restores its headers and exchange properties. A consumer without it takes only the body.
     */
    public void setTransferExchange(boolean transferExchange) {
        this.transferExchange = transferExchange;
    }

    public boolean isTransacted() {
        return transacted;
    }

    /**
     * If set to true then the consumer runs in transaction mode, where the messages in the seda queue will only be
     * removed if the transaction commits, which happens when the processing is complete. A Hazelcast transaction
     * belongs to the thread that began it, so each consumer thread waits for its exchange to complete, also when the
     * route continues on another thread, before it takes the next message. The exchange must complete within the
     * Hazelcast transaction timeout (2 minutes by default): when it takes longer, the commit fails, the transaction is
     * rolled back and the message is consumed again.
     */
    public void setTransacted(boolean transacted) {
        this.transacted = transacted;
    }

}
