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
package org.apache.camel.component.kafka;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.apache.kafka.clients.producer.Producer;

/**
 * The Kafka producer of a transactional id, with its transaction state.
 * <p>
 * Kafka allows one producer per transactional id: a producer that initializes its transactions fences the producers
 * that use the same id before it. Several Camel producers of an endpoint can have the same transactional id, such as
 * the producers of the dead letter channels of the steps of a route, or two steps of a route that send to the same
 * endpoint. The endpoint gives them one instance of this class, so they use one Kafka producer and do not fence each
 * other (CAMEL-29115). A Kafka producer that was set on the Camel producer is not shared.
 */
final class KafkaTransactionalProducer {

    private final String transactionId;
    private final boolean shared;
    private volatile Producer producer;
    // set when a fatal transactional error closed the producer, so the next transaction rebuilds it (CAMEL-24782)
    private volatile boolean closedForRecreation;
    // A Kafka transactional producer supports only one active transaction. Do not allow
    // independent Camel exchanges to interleave exactly-once read-process-write transactions.
    private final AtomicReference<String> activeExactlyOnceExchange = new AtomicReference<>();
    // the number of Camel producers that use a shared instance, guarded by the endpoint
    private int users;

    KafkaTransactionalProducer(String transactionId, Producer producer, boolean shared) {
        this.transactionId = transactionId;
        this.producer = producer;
        this.shared = shared;
    }

    String getTransactionId() {
        return transactionId;
    }

    boolean isShared() {
        return shared;
    }

    Producer getProducer() {
        return producer;
    }

    void setProducer(Producer producer) {
        this.producer = producer;
    }

    /**
     * Rebuilds the Kafka producer when a fatal transactional error closed it (CAMEL-24782). Only the first of the Camel
     * producers that share it rebuilds it.
     *
     * @return the new Kafka producer, or null when it was not closed
     */
    synchronized Producer recreateIfClosed(Supplier<Producer> factory) {
        if (!closedForRecreation) {
            return null;
        }
        Producer answer = factory.get();
        producer = answer;
        closedForRecreation = false;
        return answer;
    }

    void setClosedForRecreation(boolean closedForRecreation) {
        this.closedForRecreation = closedForRecreation;
    }

    AtomicReference<String> getActiveExactlyOnceExchange() {
        return activeExactlyOnceExchange;
    }

    int addUser() {
        return ++users;
    }

    int removeUser() {
        return --users;
    }
}
