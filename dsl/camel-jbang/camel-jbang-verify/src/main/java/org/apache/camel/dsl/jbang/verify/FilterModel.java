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

import org.apache.camel.dsl.jbang.verify.State.Exchange;

/**
 * A step of the base model: the filter EIP. When its predicate is true the exchange goes through the block; when it is
 * false the block is skipped, which drops the effects of the block on purpose, and the steps after the end of the block
 * run. The model decides a predicate on whether a header is set, by a {@link LocalStep#setHeader} step before it (or by
 * the sender of a seda request, whose copy has its headers). Any other predicate may be true or false for any message:
 * both are tried, and the predicate is printed on the Assumed line.
 */
public final class FilterModel extends Step {

    private final String predicate;
    private final String header;
    private final boolean absent;
    private final List<Step> block;

    private FilterModel(String predicate, String header, boolean absent, List<Step> block) {
        this.predicate = predicate;
        this.header = header;
        this.absent = absent;
        this.block = block;
    }

    /**
     * A filter that lets an exchange through when it does not have the header, {@code ${header.name} == null}.
     */
    public static FilterModel headerAbsent(String name, Step... block) {
        return new FilterModel("${header." + name + "} == null", name, true, List.of(block));
    }

    /**
     * A filter that lets an exchange through when it has the header, {@code ${header.name} != null}.
     */
    public static FilterModel headerPresent(String name, Step... block) {
        return new FilterModel("${header." + name + "} != null", name, false, List.of(block));
    }

    /**
     * A filter on a predicate the model does not decide: it may be true or false for any message.
     */
    public static FilterModel on(String predicate, Step... block) {
        return new FilterModel(predicate, null, false, List.of(block));
    }

    @Override
    public String text() {
        return "filter(" + predicate + ")";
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
    List<String> assumptions() {
        if (header == null) {
            return List.of("filter(" + predicate + ") may be true or false for any message");
        }
        return List.of();
    }

    @Override
    void process(Search.Successors next, Exchange x) {
        VerifyMessage m = next.message(x);
        if (header == null) {
            pass(next, m, true);
            pass(next, m, false);
        } else {
            pass(next, m, x.headers().contains(header) != absent);
        }
    }

    private void pass(Search.Successors next, VerifyMessage m, boolean passes) {
        Change change = next.branch();
        change.event(new Event.Filtered(m, this, passes));
        if (passes) {
            change.advance();
        } else {
            change.drop(null, null);
            change.skipBlock();
        }
    }
}
