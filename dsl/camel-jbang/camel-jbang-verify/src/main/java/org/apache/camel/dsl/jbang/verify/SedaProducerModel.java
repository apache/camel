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
import java.util.stream.Stream;

import org.apache.camel.dsl.jbang.verify.State.Exchange;

/**
 * The seda model, producer: a send to {@code seda:name}, from {@code SedaProducer} on main (4.25.0). The queue is in
 * the memory of the JVM, and a route with a {@link SedaConsumerModel} on the same name takes from it.
 * <ul>
 * <li><b>out</b>: the producer puts a copy of the exchange in the queue. With {@code waitForTaskToComplete} at its
 * default {@code IfReplyExpected}, it waits for the reply when the exchange expects one (InOut), and always with
 * {@code Always}. A send that does not wait goes on at once, and hands its completions over to the copy
 * ({@code addToQueue} with {@code ExchangeHelper.createCorrelatedCopy} and handover): the file consumer moves the file,
 * and the aggregator confirms its group, when the consumer of the queue is done with the copy. A record of a split
 * keeps them with the whole message.</li>
 * <li><b>InOut and its timeout</b>: a send that waits gets the result of the consumer, its failure included. With
 * {@code timeout} above 0 (30000 by default) the wait may end at any moment, as time is not modelled, except that of
 * two waits the one that started first and has the shorter or the same timeout ends first. When it ends, the request is
 * removed from the queue if no consumer has taken it yet, and the exchange fails with
 * {@code ExchangeTimedOutException}; a request that a consumer has taken is still routed, and its reply is ignored.
 * With 0 or less the wait has no bound.</li>
 * <li><b>a full queue</b> ({@code size}, 1000 by default): the send fails, or with {@code blockWhenFull} waits for room
 * ({@code offerTimeout} of 0, the default; above 0 it fails at any moment, and below 0 it fails at once, as
 * {@code queue.add} does without {@code blockWhenFull}), or with {@code discardWhenFull} drops the message on purpose
 * and goes on; a send that waits for its reply fails instead.</li>
 * <li><b>crash and stop</b>: a crash takes the queue. See {@link SedaConsumerModel} for the stop.</li>
 * </ul>
 * A queue that no route consumes is outside the model, as is {@code failIfNoConsumers} and
 * {@code discardIfNoConsumers}, which act only then, and a {@code queueFactory} or {@code queue} of the endpoint. The
 * exchange pattern of a send ({@code to(ExchangePattern.InOnly, "seda:name")}, or {@code exchangePattern} on the URI,
 * which wins, as in {@code SendProcessor}) is the pattern of the copy, and decides whether the send waits with
 * {@code IfReplyExpected}. Its conformance tests are {@code SedaConformanceTest} in the camel-seda tests; the hand-over
 * of the completions of a send that does not wait is read from the code.
 */
public final class SedaProducerModel extends Step {

    private final String name;
    private final Options options;
    private final Boolean inOut;

    public SedaProducerModel(String name) {
        this(name, Options.NONE, null);
    }

    private SedaProducerModel(String name, Options options, Boolean inOut) {
        this.name = name;
        this.options = options;
        this.inOut = inOut;
    }

    /**
     * This producer, with an option of the endpoint, such as {@code timeout=0}.
     */
    public SedaProducerModel option(String name, String value) {
        return new SedaProducerModel(this.name, options.with(name, value), inOut);
    }

    /**
     * This producer, sending with the exchange pattern InOut, as {@code to(ExchangePattern.InOut, "seda:name")}.
     */
    public SedaProducerModel inOut() {
        return new SedaProducerModel(name, options, true);
    }

    /**
     * This producer, sending with the exchange pattern InOnly, as {@code to(ExchangePattern.InOnly, "seda:name")}: the
     * copy is InOnly, and with {@code IfReplyExpected} the send does not wait, whatever the pattern of the exchange.
     */
    public SedaProducerModel inOnly() {
        return new SedaProducerModel(name, options, false);
    }

    /**
     * Whether this producer sends with the exchange pattern InOut, whatever the pattern of the exchange.
     */
    boolean sendsInOut() {
        return Boolean.TRUE.equals(inOut);
    }

    /**
     * The exchange pattern of the copy, InOut when true, for an exchange that is InOut when {@code exchangeInOut}: the
     * pattern of the send when it has one, else that of the exchange.
     */
    boolean copyInOut(boolean exchangeInOut) {
        return inOut != null ? inOut : exchangeInOut;
    }

    String endpoint() {
        return name;
    }

    long timeout() {
        return Objects.requireNonNullElse(options.duration("timeout", 30000), 30000L);
    }

    /**
     * The capacity of the queue, when this endpoint sets it, else 0.
     */
    int size() {
        return Objects.requireNonNullElse(options.number("size", 0), 0);
    }

    /**
     * Whether a send of an exchange waits for the reply. Camel reads {@code waitForTaskToComplete} ignoring case
     * ({@code EnumTypeConverter}); a value that is none of the three is a limitation rule.
     */
    boolean waits(boolean exchangeInOut) {
        String wait = options.get("waitForTaskToComplete", "IfReplyExpected").trim();
        return "Always".equalsIgnoreCase(wait) || "IfReplyExpected".equalsIgnoreCase(wait) && copyInOut(exchangeInOut);
    }

    /**
     * Whether a send can wait for a reply, when the input of the routes expects a reply or not, or wait without a bound
     * for room in a full queue ({@code blockWhenFull} with an {@code offerTimeout} of 0).
     */
    boolean canWait(boolean inputReplies) {
        return waits(inputReplies) || blocks();
    }

    /**
     * Whether a send to a full queue waits for room without a bound: with {@code blockWhenFull} and an
     * {@code offerTimeout} of 0 ({@code queue.put}). Below 0 the send fails at once ({@code queue.add}).
     */
    boolean blocks() {
        return options.bool("blockWhenFull", false) && offerTimeout() == 0;
    }

    /**
     * Whether a send to a full queue can fail: it does unless it waits for room, or drops the message on purpose
     * ({@code discardWhenFull}) as it does not wait for the reply.
     */
    boolean failsWhenFull() {
        if (options.bool("discardWhenFull", false)) {
            return waits(true);
        }
        return !blocks();
    }

    private long offerTimeout() {
        return Objects.requireNonNullElse(options.duration("offerTimeout", 0), 0L);
    }

    @Override
    public String text() {
        String text = "seda:" + name + options.query();
        return inOut == null ? text : text + (inOut ? " (InOut)" : " (InOnly)");
    }

    @Override
    String name() {
        return "seda";
    }

    @Override
    List<String> limitations() {
        List<String> rules = new ArrayList<>(options.unread(List.of("size"), List.of("timeout", "offerTimeout")));
        rules.addAll(options.unreadFlags(List.of(
                "blockWhenFull", "discardWhenFull", "failIfNoConsumers", "discardIfNoConsumers")));
        String wait = options.get("waitForTaskToComplete", null);
        if (wait != null && Stream.of("Never", "Always", "IfReplyExpected").noneMatch(wait.trim()::equalsIgnoreCase)) {
            rules.add("waitForTaskToComplete=" + wait + ": not Never, Always or IfReplyExpected, such as a property"
                      + " placeholder the model does not resolve");
        }
        for (String option : List.of("failIfNoConsumers", "discardIfNoConsumers")) {
            if (options.bool(option, false)) {
                rules.add(option + ": acts only when no consumer takes from the queue, which the seda model does not"
                          + " have");
            }
        }
        if (options.bool("blockWhenFull", false) && options.bool("discardWhenFull", false)) {
            rules.add("blockWhenFull with discardWhenFull: the endpoint does not start");
        }
        rules.addAll(queueRules(options));
        return rules;
    }

    /**
     * The rules for a queue that the endpoint does not make itself: a {@code queueFactory} or a {@code queue} of its
     * own, such as a {@code PriorityBlockingQueueFactory}, may be unbounded and not in order, which the model does not
     * have.
     */
    static List<String> queueRules(Options options) {
        List<String> rules = new ArrayList<>();
        for (String option : List.of("queueFactory", "queue")) {
            if (options.isSet(option)) {
                rules.add(option + "=" + options.get(option, "") + ": a queue the endpoint does not make itself, which"
                          + " may be unbounded or not in order, is not in the seda model");
            }
        }
        return rules;
    }

    @Override
    void process(Search.Successors next, Exchange x) {
        VerifyMessage m = next.message(x);
        boolean waits = waits(x.inOut());
        if (next.queue(name).size() < next.queueSize(name)) {
            Change change = next.branch();
            change.send(this, waits);
            return;
        }
        if (options.bool("discardWhenFull", false)) {
            Change change = next.branch();
            if (waits) {
                change.event(new Event.SendFailed(m, this, "the queue is full, and a send that waits is not discarded"));
                change.fail();
            } else {
                change.event(new Event.Discarded(m, this, "the queue is full (discardWhenFull)"));
                change.drop(null, null);
                change.advance();
            }
        } else if (!options.bool("blockWhenFull", false)) {
            Change change = next.branch();
            change.event(new Event.SendFailed(m, this, "the queue is full"));
            change.fail();
        } else if (!blocks()) {
            Change change = next.branch();
            change.event(new Event.SendFailed(
                    m, this, offerTimeout() > 0
                            ? "the queue is still full after offerTimeout"
                            : "the queue is full, and with an offerTimeout below 0 the send does not wait for room"));
            change.fail();
        }
        // with blockWhenFull and an offerTimeout of 0 the send waits until a consumer takes from the queue, which
        // NoDeadlock counts as a wait (Outcome.deadlock)
    }
}
