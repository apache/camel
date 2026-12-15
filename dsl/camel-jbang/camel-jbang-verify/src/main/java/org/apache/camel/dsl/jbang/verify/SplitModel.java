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

import org.apache.camel.dsl.jbang.verify.State.Exchange;

/**
 * A step of the base model: the split EIP, sequential and without an aggregation strategy. Each message of the bounds
 * has a number of records ({@link VerifyMessage#withParts}); the exchange carries each record through the block of the
 * split in turn, on its own thread, and then goes on after the block with the whole message. A record whose block fails
 * does not stop the split: the next record goes on, and the split fails at its end, as without {@code stopOnException}.
 * The completions of the exchange (the move of the file) stay with the whole message.
 * <p>
 * Its options that change this ({@code parallelProcessing}, {@code streaming}, {@code stopOnException},
 * {@code shareUnitOfWork}, an aggregation strategy, a timeout), a split inside a split, and a split of a message that
 * carries a completed group are outside the model.
 */
public final class SplitModel extends Step {

    private static final List<String> NOT_MODELLED = List.of(
            "parallelProcessing", "streaming", "stopOnException", "shareUnitOfWork", "aggregationStrategy", "timeout",
            "executorService", "onPrepare", "group", "errorThreshold", "maxFailedRecords", "resumeStrategy",
            "watermarkKey", "watermarkExpression");

    private final String expression;
    private final Options options;
    private final List<Step> block;

    /**
     * A split.
     *
     * @param expression how the message is split, such as {@code body()}
     * @param block      the steps up to its end; without an {@code end()}, the rest of the route
     */
    public SplitModel(String expression, Step... block) {
        this(expression, Options.NONE, List.of(block));
    }

    private SplitModel(String expression, Options options, List<Step> block) {
        this.expression = expression;
        this.options = options;
        this.block = block;
    }

    /**
     * This split, with an option of the EIP, such as {@code stopOnException=true}.
     */
    public SplitModel option(String name, String value) {
        return new SplitModel(expression, options.with(name, value), block);
    }

    @Override
    public String text() {
        return "split(" + expression + ")";
    }

    @Override
    List<Step> block() {
        return block;
    }

    @Override
    boolean hasBlock() {
        return true;
    }

    @Override
    List<String> limitations() {
        List<String> rules = new ArrayList<>();
        for (String option : NOT_MODELLED) {
            if (options.on(option)) {
                rules.add(option + ": the split model is sequential, without an aggregation strategy, and goes on"
                          + " after a record fails");
            }
        }
        return rules;
    }

    @Override
    void process(Search.Successors next, Exchange x) {
        VerifyMessage m = next.message(x);
        int parts = m.parts();
        Change change = next.branch();
        change.event(new Event.Split(m, parts));
        change.enterSplit();
    }
}
