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
package org.apache.camel.component.hazelcast.queue;

import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

/**
 * Hazelcast Queue Component configuration.
 */
@UriParams
public class HazelcastQueueConfiguration {

    @UriParam(label = "consumer", defaultValue = "10000",
              description = "Milliseconds that a poll of the consumer in poll mode waits for an item, at most 1000: a"
                            + " longer value has the effect of 1000. When no item arrives, the consumer polls again. After"
                            + " a poll fails, the consumer waits this long, and at least 1 second, before it polls again."
                            + " The value must be greater than 0.")
    private long pollingTimeout = 10000L;
    @UriParam(label = "consumer", defaultValue = "listen",
              description = "How the consumer receives the items. listen registers an item listener: the consumer"
                            + " receives an event for each item added to or removed from the queue, and the items stay on"
                            + " the queue. poll takes the items off the queue, one at a time.")
    private HazelcastQueueConsumerMode queueConsumerMode = HazelcastQueueConsumerMode.LISTEN;
    @UriParam(label = "consumer", defaultValue = "1",
              description = "The number of threads of the consumer in poll mode. Each thread polls the queue and routes"
                            + " its items one at a time, so with more than 1 thread the items are routed concurrently, and"
                            + " not always in the order of the queue. The value must be greater than 0.")
    private int poolSize = 1;

    public long getPollingTimeout() {
        return pollingTimeout;
    }

    /**
     * Milliseconds that a poll of the consumer in poll mode waits for an item, at most 1000: a longer value has the
     * effect of 1000. When no item arrives, the consumer polls again. After a poll fails, the consumer waits this long,
     * and at least 1 second, before it polls again. The value must be greater than 0.
     */
    public void setPollingTimeout(long pollingTimeout) {
        if (pollingTimeout <= 0) {
            throw new IllegalArgumentException("Property pollingTimeout must be a positive number, was " + pollingTimeout);
        }
        this.pollingTimeout = pollingTimeout;
    }

    public HazelcastQueueConsumerMode getQueueConsumerMode() {
        return queueConsumerMode;
    }

    /**
     * How the consumer receives the items. listen registers an item listener: the consumer receives an event for each
     * item added to or removed from the queue, and the items stay on the queue. poll takes the items off the queue, one
     * at a time.
     */
    public void setQueueConsumerMode(HazelcastQueueConsumerMode queueConsumerMode) {
        this.queueConsumerMode = queueConsumerMode;
    }

    public int getPoolSize() {
        return poolSize;
    }

    /**
     * The number of threads of the consumer in poll mode. Each thread polls the queue and routes its items one at a
     * time, so with more than 1 thread the items are routed concurrently, and not always in the order of the queue. The
     * value must be greater than 0.
     */
    public void setPoolSize(int poolSize) {
        if (poolSize <= 0) {
            throw new IllegalArgumentException("Property poolSize must be a positive number, was " + poolSize);
        }
        this.poolSize = poolSize;
    }
}
