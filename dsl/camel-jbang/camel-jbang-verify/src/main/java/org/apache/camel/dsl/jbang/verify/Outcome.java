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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.apache.camel.dsl.jbang.verify.State.Drop;
import org.apache.camel.dsl.jbang.verify.State.DropKey;
import org.apache.camel.dsl.jbang.verify.State.EffectKey;
import org.apache.camel.dsl.jbang.verify.State.Exchange;

/**
 * The properties, in terms of effects.
 * <ul>
 * <li>NoLoss: at rest, every message produced its effects, or was dropped by a step whose model marks the drop as
 * intended. The effects of a message are the remote calls of the steps it passes, in its own route and in the routes it
 * is handed to; for routes with none, the end of each route stands in for them, and for the messages of a completed
 * group, the end of the block of the aggregator, as the exchange of the group does not go on after it. A record of a
 * split is a message of its own, and a message that waits in the group of an aggregator has not lost the effects of the
 * block of the aggregator. The skip of an idempotent consumer is an intended drop of the effects of its block only when
 * the message that stored the key produced those effects, or was dropped there as intended, by the time the run is at
 * rest. In a route without a remote send, an idempotent skip is never a loss: the skip ends the block, not the route,
 * so the skipped exchange still reaches the end of the route, which stands in for the effect. A message whose failure
 * went back to the client of an input that replies is not lost either, as a failed file that stays in the inbox is not:
 * its sender knows. That holds only when none of its effects happened: when one did, the client is told of a failure
 * while part of the message, or all of it, went through, which NoLoss reports.</li>
 * <li>NoDuplicateEffect: a remote call that is not idempotent happens at most once per message.</li>
 * <li>NoDeadlock: while the application runs and is not stopping, no exchange waits for good. An exchange waits for
 * good when it waits for a reply, or for room in a full queue, and no step of the routes can run, the end of a wait by
 * its timeout included; or, whatever else can still run, when its wait has no bound and only threads that such waits
 * hold could end it (see {@link #stuck}).</li>
 * <li>GroupCompletes: no aggregation group is dropped before it is completed.</li>
 * </ul>
 */
final class Outcome {

    /**
     * A message, and the remote call it lacks or has twice, or null for the end of the route or another property. For a
     * message whose failure went back to its client although one of its effects happened ({@code failedBack}), the
     * remote call that happened, or null for the end of a route.
     */
    record Violation(
            VerifyMessage message, RemoteSend effect, boolean failedBack, AggregatorModel block, boolean othersRun) {

        Violation(VerifyMessage message, RemoteSend effect) {
            this(message, effect, false, null, false);
        }

        Violation(VerifyMessage message, RemoteSend effect, boolean failedBack) {
            this(message, effect, failedBack, null, false);
        }

        Violation(VerifyMessage message, RemoteSend effect, boolean failedBack, AggregatorModel block) {
            this(message, effect, failedBack, block, false);
        }
    }

    private final Program program;

    Outcome(Program program) {
        this.program = program;
    }

    /**
     * Whether the run is at rest: the application runs, no exchange is in flight, no request is queued, the input has
     * no message to read, no group waits for its interval or timeout, and no completed group waits for its recovery.
     */
    boolean atRest(State s) {
        if (!s.up() || s.stopping() || !s.exchanges().isEmpty() || !s.queues().isEmpty() || !s.completed().isEmpty()
                || !program.input().readable(s, program).isEmpty()) {
            return false;
        }
        for (Map.Entry<Integer, List<String>> group : s.groups().entrySet()) {
            AggregatorModel aggregator = program.aggregator(group.getKey());
            if (aggregator.interval() || aggregator.timeout()) {
                return false;
            }
        }
        return true;
    }

    Violation loss(State s) {
        int route = program.inputRoute();
        int end = program.route(route).endId();
        for (VerifyMessage m : program.messages()) {
            if (s.drops().containsKey(new DropKey(end, m.name(), ""))) {
                // its client got the failure, which is no loss only when none of its effects happened
                EffectKey done = effectOf(s, m.name());
                if (done == null) {
                    continue;
                }
                return new Violation(
                        m, program.step(done.step()) instanceof RemoteSend send ? send : null, true);
            }
            Violation v = missing(s, route, m.name(), 0, program.size(route), Set.of(m.name()), "");
            if (v != null) {
                return v;
            }
        }
        return null;
    }

    /**
     * The first effect that the message, or one of its records, produced, a remote call before the end of a route, or
     * null.
     */
    private EffectKey effectOf(State s, String m) {
        EffectKey end = null;
        for (EffectKey e : s.effects().keySet()) {
            if (e.message().equals(m) || e.message().startsWith(m + "#")) {
                if (program.step(e.step()) instanceof RemoteSend) {
                    return e;
                }
                end = end == null ? e : end;
            }
        }
        return end;
    }

    /**
     * The first message that made a remote call that is not idempotent twice, in one copy or in two, or null.
     */
    Violation duplicate(State s) {
        Map<String, Integer> counts = new TreeMap<>();
        for (Map.Entry<EffectKey, Integer> e : s.effects().entrySet()) {
            String call = e.getKey().step() + " " + e.getKey().message();
            if (counts.merge(call, e.getValue(), Integer::sum) > 1
                    && program.step(e.getKey().step()) instanceof RemoteSend send && !send.idempotent()) {
                return new Violation(program.message(e.getKey().message()), send);
            }
        }
        return null;
    }

    /**
     * The first aggregation group dropped before it was completed, or null.
     */
    Violation lostGroup(State s) {
        if (s.lost().isEmpty()) {
            return null;
        }
        return new Violation(program.message(s.lost().get(0).units()), null);
    }

    /**
     * The exchange that waits for good, or null: one that waits while no step of the routes can run ({@link #waiting}),
     * or else the first one that is {@link #stuck}, whatever else can still run, such as the reads of an input that
     * reads a failed file again, or the timeouts of other waits ({@code othersRun}).
     */
    Violation deadlock(State s, int steps) {
        Violation waiting = waiting(s, steps);
        if (waiting != null) {
            return waiting;
        }
        if (!s.up() || s.stopping()) {
            return null;
        }
        List<Exchange> stuck = stuck(s);
        return stuck.isEmpty() ? null : new Violation(program.message(stuck.get(0)), null, false, null, true);
    }

    /**
     * The exchange that waits while no step of the routes can run, or null: for a reply, or for room in a full queue
     * ({@code blockWhenFull} with an {@code offerTimeout} of 0). With the steps other than the timeouts, it tells a
     * state where only the timeouts can run.
     */
    Violation waiting(State s, int steps) {
        if (!s.up() || s.stopping() || steps > 0) {
            return null;
        }
        for (Exchange x : s.exchanges()) {
            if (x.waitsFor() != null || blocked(s, x) != null) {
                return new Violation(program.message(x), null);
            }
        }
        return null;
    }

    /**
     * The exchanges that wait for good whatever else runs, in the order of the state. Such an exchange waits without a
     * bound on a queue: for a reply with a {@code timeout} of 0 or less, or for room in a full queue
     * ({@code blockWhenFull} with an {@code offerTimeout} of 0). And only threads that such waits hold could end its
     * wait: the thread that took its request, or, while its request is in the queue or the queue is full, every
     * consumer thread of the queue. A full queue also gets room when the wait of the sender of one of its requests runs
     * out, as that request leaves it, so a send that waits for room there is not held. A thread is held when the
     * exchange it runs is such an exchange. This is the largest set of exchanges that meets this, so it holds the waits
     * without a bound that form a cycle, and those that wait on such a cycle. While the application runs, no step takes
     * an exchange out of it: no consumer thread of their queues is free, no request leaves a full one of them, and no
     * reply comes to them; so other steps can only add to it, and only a crash or a stop ends it.
     */
    List<Exchange> stuck(State s) {
        List<Exchange> xs = s.exchanges();
        Map<Integer, Integer> first = new HashMap<>();
        String[] queue = new String[xs.size()];
        for (int i = 0; i < xs.size(); i++) {
            Exchange x = xs.get(i);
            first.putIfAbsent(x.thread(), i);
            if (x.waitsFor() != null) {
                queue[i] = x.waitsFor().timeout() <= 0 ? x.waitsFor().queue() : null;
            } else {
                SedaProducerModel full = blocked(s, x);
                queue[i] = full == null ? null : full.endpoint();
            }
        }
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int i = 0; i < xs.size(); i++) {
                if (queue[i] != null && !held(s, xs.get(i), queue[i], first, queue)) {
                    queue[i] = null;
                    changed = true;
                }
            }
        }
        List<Exchange> stuck = new ArrayList<>();
        for (int i = 0; i < xs.size(); i++) {
            if (queue[i] != null) {
                stuck.add(xs.get(i));
            }
        }
        return stuck;
    }

    /**
     * Whether only held threads could end the wait of exchange {@code x} on the queue: the thread that took its
     * request, or, when its request is in the queue or it waits for room, every consumer thread of the queue. A send
     * that waits for room is not held when a request of the queue has a sender whose wait has a timeout.
     */
    private boolean held(State s, Exchange x, String queue, Map<Integer, Integer> first, String[] held) {
        if (x.waitsFor() != null) {
            int id = x.waitsFor().id();
            for (Exchange taker : s.exchanges()) {
                if (taker.replyTo() == id) {
                    return held[first.get(taker.thread())] != null;
                }
            }
            if (s.queues().getOrDefault(queue, List.of()).stream().noneMatch(r -> r.replyTo() == id)) {
                return false;
            }
        } else if (s.queues().getOrDefault(queue, List.of()).stream()
                .anyMatch(r -> r.replyTo() != 0 && s.exchanges().stream().anyMatch(w -> w.waitsFor() != null
                        && w.waitsFor().id() == r.replyTo() && w.waitsFor().timeout() > 0))) {
            // the wait of the sender of a request in the full queue can run out, which takes the request out of it
            return false;
        }
        int route = program.sedaRoute(queue);
        return route >= 0 && program.route(route).threads().stream()
                .allMatch(t -> first.containsKey(t) && held[first.get(t)] != null);
    }

    /**
     * The seda producer that the exchange waits at for room in its full queue, or null.
     */
    SedaProducerModel blocked(State s, Exchange x) {
        if (x.failed() || x.waitsFor() != null || x.pc() >= program.size(x.route())
                || !(program.instr(x.route(), x.pc()).step() instanceof SedaProducerModel seda) || !seda.blocks()) {
            return null;
        }
        int queued = s.queues().getOrDefault(seda.endpoint(), List.of()).size();
        return queued >= program.queueSize(seda.endpoint()) ? seda : null;
    }

    /**
     * Whether the skip of message {@code m} by the idempotent consumer with id {@code enter} is an intended drop in
     * state {@code s}.
     */
    boolean intended(State s, String m, int enter) {
        Drop drop = s.drops().get(new DropKey(enter, m, via(enter)));
        return drop != null && intended(s, drop, enter, Set.of(m));
    }

    /**
     * Whether message {@code m} produced the effects of the block of the idempotent consumer with id {@code enter}.
     */
    boolean produced(State s, String m, int enter) {
        int[] at = program.at(enter);
        return missing(s, at[0], m, at[1] + 1, program.instr(at[0], at[1]).end(), Set.of(m), via(enter)) == null;
    }

    /**
     * Whether the block of the step with id {@code enter} has a remote call.
     */
    boolean hasCall(int enter) {
        int[] at = program.at(enter);
        for (int pc = at[1] + 1; pc < program.instr(at[0], at[1]).end(); pc++) {
            if (program.instr(at[0], pc).step() instanceof RemoteSend) {
                return true;
            }
        }
        return false;
    }

    private boolean intended(State s, Drop drop, int enter, Set<String> visited) {
        if (visited.contains(drop.storer())) {
            return false;
        }
        Set<String> more = new HashSet<>(visited);
        more.add(drop.storer());
        int[] at = program.at(enter);
        return missing(s, at[0], drop.storer(), at[1] + 1, program.instr(at[0], at[1]).end(), more, via(enter))
               == null;
    }

    /**
     * The copy of a message that runs the step with the id: one only, as a route that more than one send reaches has no
     * idempotent consumer (a limitation rule).
     */
    private String via(int id) {
        return program.via(program.at(id)[0]);
    }

    /**
     * The first effect of the instructions {@code from} to {@code to} of the route that message {@code m} lacks, and no
     * intended drop took, or null. {@code visited} holds the messages whose drops are being judged, so a chain of drops
     * that comes back to one of them is not intended. {@code via} is the copy of the message that runs the route: a
     * send to seda goes on with the copy it queues, unless the copy went through that producer already, as a route that
     * sends to its own queue does.
     */
    private Violation missing(State s, int route, String m, int from, int to, Set<String> visited, String via) {
        for (int pc = from; pc < to; pc++) {
            Program.Instr instr = program.instr(route, pc);
            Step step = instr.step();
            Drop drop = s.drops().get(new DropKey(instr.id(), m, via));
            if (step instanceof IdempotentConsumerModel) {
                if (drop != null && intended(s, drop, instr.id(), visited)) {
                    pc = instr.end();
                }
            } else if (step instanceof SplitModel) {
                VerifyMessage whole = program.message(m);
                for (int i = 1; i <= whole.parts(); i++) {
                    Violation v = missing(s, route, whole.part(i).name(), pc + 1, instr.end(), visited, via);
                    if (v != null) {
                        return v;
                    }
                }
                pc = instr.end();
            } else if (step instanceof FilterModel || step instanceof AggregatorModel) {
                if (drop != null || s.groups().getOrDefault(instr.id(), List.of()).contains(m)) {
                    pc = instr.end();
                }
            } else if (step instanceof SedaProducerModel seda) {
                int target = program.sedaRoute(seda.endpoint());
                if (drop == null && target >= 0 && !List.of(via.split("/")).contains(String.valueOf(instr.id()))) {
                    Violation v = missing(s, target, m, 0, program.size(target), visited, via + "/" + instr.id());
                    if (v != null) {
                        return v;
                    }
                }
            } else if (step instanceof RemoteSend send && !s.effects().containsKey(new EffectKey(instr.id(), m, via))) {
                return new Violation(program.message(m), send);
            } else if (step == null && program.endIsEffect()
                    && program.instr(route, instr.enter()).step() instanceof AggregatorModel aggregator
                    && !s.effects().containsKey(new EffectKey(instr.id(), m, via))) {
                // the exchange of the completed group stops at the end of the block, which stands in for its effects
                return new Violation(program.message(m), null, false, aggregator);
            }
        }
        if (to == program.size(route) && program.endIsEffect()
                && !s.effects().containsKey(new EffectKey(program.id(route, to), m, via))) {
            return new Violation(program.message(m), null);
        }
        return null;
    }
}
