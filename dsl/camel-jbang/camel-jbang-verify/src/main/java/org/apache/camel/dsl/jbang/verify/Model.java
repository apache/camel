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

import java.util.List;

import org.apache.camel.dsl.jbang.verify.State.Completion;
import org.apache.camel.dsl.jbang.verify.State.Exchange;

/**
 * The model of a component or EIP. Every model has the same shape, the six parts of "One shape for component models" in
 * {@code design/verify.adoc}:
 * <ul>
 * <li><b>in</b>: what the step takes. A {@link ConsumerModel} reads a message, or takes it from another route; a
 * {@link Step} gets the exchange in {@link Step#process}.</li>
 * <li><b>out</b>: what it passes on, in {@link Step#process}: to the next step, to another route ({@code direct},
 * {@code seda}), or an effect on a remote system.</li>
 * <li><b>ack</b>: when and what it commits, in {@link #complete}, run from a {@link Completion} the exchange registered
 * when the exchange completes or fails.</li>
 * <li><b>drops</b>: where a message may end without its effect on purpose: the idempotent consumer skipping a
 * duplicate, a filter whose predicate is false, the aggregator discarding a group on its completion timeout, and seda
 * discarding a message.</li>
 * <li><b>crash and stop</b>: what the JVM losing its memory takes away, in {@link #crash}. What is on disk stays. What
 * a graceful stop does before that is in {@link Search}, with the stop options of the aggregator.</li>
 * <li><b>restart</b>: what it does when it starts again. A file consumer reads again the files still in its inbox, and
 * an aggregator with a recoverable repository sends again the groups it completed and did not confirm, so they need
 * nothing more than the state the crash left.</li>
 * </ul>
 * A model reads the options of its endpoint or EIP, with the defaults of {@link #CAMEL_VERSION}. What a model cannot
 * represent is one of its {@link #limitations()}, and a route that matches one is not checked.
 */
public abstract sealed class Model permits ConsumerModel, Step {

    /**
     * The Camel version the models describe: they follow main, and this module ships in 4.25.0.
     */
    public static final String CAMEL_VERSION = "4.25.0";

    /**
     * How the route shows this step, as on the Route line of the report.
     */
    public abstract String text();

    /**
     * The name of the component model, or null for a step of the base model.
     */
    String name() {
        return null;
    }

    /**
     * The limitation rules that the options of this step match: one sentence each.
     */
    List<String> limitations() {
        return List.of();
    }

    /**
     * What is assumed about this step and printed on the Assumed line: one entry each.
     */
    List<String> assumptions() {
        return List.of();
    }

    /**
     * Whether the completion does anything when the exchange completes, or fails when {@code failed} is true. One that
     * does nothing is not a step of the search.
     */
    boolean acts(Completion completion, boolean failed) {
        return false;
    }

    /**
     * Ack: what the completion does when exchange {@code x} completes, or fails when {@code x.failed()}.
     */
    void complete(Change change, Exchange x, Completion completion) {
        // the base steps register no completion
    }

    /**
     * Crash and stop: what the JVM losing its memory takes from this step.
     */
    void crash(Change change) {
        // the base steps keep nothing in memory beyond the exchanges, which every crash takes
    }
}
