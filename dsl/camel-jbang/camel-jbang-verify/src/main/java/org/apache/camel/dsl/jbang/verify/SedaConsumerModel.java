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
package org.apache.camel.dsl.jbang.verify;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The seda model, consumer: the route on {@code seda:name}, from {@code SedaConsumer} on main (4.25.0).
 * <ul>
 * <li><b>in</b>: {@code concurrentConsumers} threads (1 by default) take the requests from the queue in order, each one
 * at a time, and route each as a new exchange that has the headers, the exchange pattern and the handed over
 * completions of the request.</li>
 * <li><b>ack</b>: when the exchange is done, its result is the reply of a sender that waits; the completions handed
 * over to it run as for any exchange.</li>
 * <li><b>drops</b>: with {@code purgeWhenStopping} a graceful stop empties the queue, when it starts and at any moment
 * of its wait, as the shutdown strategy asks the consumer for its pending exchanges ({@code getPendingExchangesSize});
 * each purged request fails, which ends the wait of its sender, and its completions run as for a failure.</li>
 * <li><b>crash and stop</b>: the queue is in the memory of the JVM, so a crash, and the end of a graceful stop, empty
 * it (the component drops its queues when it stops). A graceful stop of the application defers the stop of the consumer
 * ({@code deferShutdown}): it goes on taking from the queue while the stop waits for the exchanges in flight, and the
 * wait ends only when the queue is empty. After the wait its threads end ({@code prepareShutdown}), so a request put in
 * the queue after that is not taken.</li>
 * <li><b>restart</b>: the queue starts empty.</li>
 * </ul>
 * Its options {@code multipleConsumers} and {@code virtualThreadPerTask}, and a {@code queueFactory} or {@code queue}
 * of the endpoint, are outside the model. Its conformance tests are {@code SedaConformanceTest} in the camel-seda
 * tests.
 */
public final class SedaConsumerModel extends ConsumerModel {

    private final String name;
    private final Options options;

    public SedaConsumerModel(String name) {
        this(name, Options.NONE);
    }

    private SedaConsumerModel(String name, Options options) {
        this.name = name;
        this.options = options;
    }

    /**
     * This consumer, with an option of the endpoint, such as {@code concurrentConsumers=2}.
     */
    public SedaConsumerModel option(String name, String value) {
        return new SedaConsumerModel(this.name, options.with(name, value));
    }

    String endpoint() {
        return name;
    }

    int concurrentConsumers() {
        return Objects.requireNonNullElse(options.number("concurrentConsumers", 1), 1);
    }

    boolean purgeWhenStopping() {
        return options.bool("purgeWhenStopping", false);
    }

    /**
     * The capacity of the queue, when this endpoint sets it, else 0.
     */
    int size() {
        return Objects.requireNonNullElse(options.number("size", 0), 0);
    }

    @Override
    public String text() {
        return "seda:" + name + options.query();
    }

    @Override
    String name() {
        return "seda";
    }

    @Override
    List<String> limitations() {
        List<String> rules = new ArrayList<>(options.unread(List.of("concurrentConsumers", "size"), List.of()));
        rules.addAll(options.unreadFlags(List.of("purgeWhenStopping", "multipleConsumers", "virtualThreadPerTask")));
        if (options.bool("multipleConsumers", false)) {
            rules.add("multipleConsumers: every consumer gets a copy of each message, which the seda model does not"
                      + " have");
        }
        if (options.bool("virtualThreadPerTask", false)) {
            rules.add("virtualThreadPerTask: a task per message in place of concurrentConsumers threads is not in the"
                      + " seda model");
        }
        rules.addAll(SedaProducerModel.queueRules(options));
        return rules;
    }
}
