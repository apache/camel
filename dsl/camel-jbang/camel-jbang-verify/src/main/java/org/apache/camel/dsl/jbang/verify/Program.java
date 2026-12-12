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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.apache.camel.dsl.jbang.verify.State.Completion;

/**
 * A route ready for the search: its steps as a flat list of instructions, where the block of an idempotent consumer is
 * followed by an instruction for its end. Effects and drops are counted by the index of their instruction.
 */
final class Program {

    /**
     * An instruction of the route.
     *
     * @param step  the step, or null for the end of the block of the idempotent consumer at {@code enter}
     * @param enter for the end of a block, the index of its idempotent consumer, else -1
     * @param end   for an idempotent consumer, the index of the end of its block, else -1
     */
    record Instr(Step step, int enter, int end) {
    }

    private final VerifyRoute route;
    private final List<Instr> instrs = new ArrayList<>();
    private final Map<String, VerifyMessage> messages = new LinkedHashMap<>();

    /**
     * Compiles the route, with each step that is a key of {@code replace} replaced by its value.
     */
    Program(VerifyRoute route, Bounds bounds, Map<Step, Step> replace) {
        this.route = route;
        for (VerifyMessage m : bounds.messages()) {
            messages.put(m.name(), m);
        }
        compile(route.steps(), replace);
    }

    private void compile(List<Step> steps, Map<Step, Step> replace) {
        for (Step original : steps) {
            Step step = replace.getOrDefault(original, original);
            int index = instrs.size();
            instrs.add(null);
            int end = -1;
            if (step instanceof IdempotentConsumerModel) {
                compile(step.block(), replace);
                end = instrs.size();
                instrs.add(new Instr(null, index, -1));
            }
            instrs.set(index, new Instr(step, -1, end));
        }
    }

    FileConsumerModel input() {
        return route.input();
    }

    int size() {
        return instrs.size();
    }

    Instr instr(int pc) {
        return instrs.get(pc);
    }

    /**
     * Whether the end of the route stands in for the effect of a message, as the route has no effect step.
     */
    boolean endIsEffect() {
        return instrs.stream().noneMatch(i -> i.step() instanceof RemoteSend);
    }

    VerifyMessage message(String name) {
        return messages.get(name);
    }

    List<VerifyMessage> messages() {
        return List.copyOf(messages.values());
    }

    /**
     * Every model of the route: the consumer and the steps, in order.
     */
    List<Model> models() {
        List<Model> models = new ArrayList<>();
        models.add(route.input());
        instrs.stream().map(Instr::step).filter(Objects::nonNull).forEach(models::add);
        return models;
    }

    /**
     * The model that registered the completion: the consumer, or an idempotent consumer.
     */
    Model owner(Completion completion) {
        return completion.owner() == Completion.INPUT ? route.input() : instrs.get(completion.owner()).step();
    }
}
