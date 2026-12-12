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

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.apache.camel.dsl.jbang.verify.State.Drop;
import org.apache.camel.dsl.jbang.verify.State.DropKey;
import org.apache.camel.dsl.jbang.verify.State.EffectKey;

/**
 * The properties, in terms of effects.
 * <ul>
 * <li>NoLoss: at rest, every message produced its effects, or was dropped by a step whose model marks the drop as
 * intended. The effects of a message are the remote calls of the steps it passes; for a route with none, the end of the
 * route stands in for them. The skip of an idempotent consumer is an intended drop of the effects of its block only
 * when the message that stored the key produced those effects, or was dropped there as intended, by the time the run is
 * at rest. In a route without a remote send, an idempotent skip is never a loss: the skip ends the block, not the
 * route, so the skipped exchange still reaches the end of the route, which stands in for the effect.</li>
 * <li>NoDuplicateEffect: a remote call that is not idempotent happens at most once per message.</li>
 * </ul>
 */
final class Outcome {

    /**
     * A message, and the remote call it lacks or has twice, or null for the end of the route.
     */
    record Violation(VerifyMessage message, RemoteSend effect) {
    }

    private final Program program;

    Outcome(Program program) {
        this.program = program;
    }

    /**
     * Whether the run is at rest: the application runs, no exchange is in flight and the consumer has no file to read.
     */
    boolean atRest(State s) {
        return s.up() && !s.stopping() && s.exchange() == null && program.input().readable(s).isEmpty();
    }

    Violation loss(State s) {
        for (VerifyMessage m : program.messages()) {
            Violation v = missing(s, m.name(), 0, program.size(), Set.of(m.name()));
            if (v != null) {
                return v;
            }
        }
        return null;
    }

    Violation duplicate(State s) {
        for (Map.Entry<EffectKey, Integer> e : s.effects().entrySet()) {
            int pc = e.getKey().step();
            if (e.getValue() > 1 && pc < program.size() && program.instr(pc).step() instanceof RemoteSend send
                    && !send.idempotent()) {
                return new Violation(program.message(e.getKey().message()), send);
            }
        }
        return null;
    }

    /**
     * Whether the skip of message {@code m} by the idempotent consumer at {@code enter} is an intended drop in state
     * {@code s}.
     */
    boolean intended(State s, String m, int enter) {
        Drop drop = s.drops().get(new DropKey(enter, m));
        return drop != null && intended(s, drop, enter, Set.of(m));
    }

    /**
     * Whether message {@code m} produced the effects of the block of the idempotent consumer at {@code enter}.
     */
    boolean produced(State s, String m, int enter) {
        return missing(s, m, enter + 1, program.instr(enter).end(), Set.of(m)) == null;
    }

    private boolean intended(State s, Drop drop, int enter, Set<String> visited) {
        if (visited.contains(drop.storer())) {
            return false;
        }
        Set<String> more = new HashSet<>(visited);
        more.add(drop.storer());
        return missing(s, drop.storer(), enter + 1, program.instr(enter).end(), more) == null;
    }

    /**
     * The first effect of the instructions {@code from} to {@code to} that message {@code m} lacks, and no intended
     * drop took, or null. {@code visited} holds the messages whose drops are being judged, so a chain of drops that
     * comes back to one of them is not intended.
     */
    private Violation missing(State s, String m, int from, int to, Set<String> visited) {
        for (int pc = from; pc < to; pc++) {
            Program.Instr instr = program.instr(pc);
            if (instr.step() instanceof IdempotentConsumerModel) {
                Drop drop = s.drops().get(new DropKey(pc, m));
                if (drop != null && intended(s, drop, pc, visited)) {
                    pc = instr.end();
                }
            } else if (instr.step() instanceof RemoteSend send && !s.effects().containsKey(new EffectKey(pc, m))) {
                return new Violation(program.message(m), send);
            }
        }
        if (to == program.size() && program.endIsEffect() && !s.effects().containsKey(new EffectKey(to, m))) {
            return new Violation(program.message(m), null);
        }
        return null;
    }
}
