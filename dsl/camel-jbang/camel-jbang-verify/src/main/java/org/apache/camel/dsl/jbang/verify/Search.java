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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.apache.camel.dsl.jbang.verify.Event.Down;
import org.apache.camel.dsl.jbang.verify.State.Completion;
import org.apache.camel.dsl.jbang.verify.State.Exchange;

/**
 * The breadth-first search of every order of the steps of the route and of the environment, within the bounds.
 * <p>
 * The environment adds a crash of the JVM (the exchanges in flight and what is in memory are lost), a graceful stop
 * (the consumer reads no new file; then either the exchange in flight finishes and the JVM exits, or the shutdown
 * timeout runs out first and it is abandoned, which for delivery is a crash part-way through), a restart, and failed
 * remote calls. As the search is breadth-first, the first run found that breaks a property is a shortest one. The
 * successors of a state come in a fixed order (the exchange, then the files by name, then the environment), so the
 * search and its runs are the same every time.
 */
final class Search {

    /**
     * The runs found that break each property, how many states were visited, and whether the state limit was reached
     * before the search was done.
     */
    record Explored(Map<Property, Run> runs, int states, boolean limitReached) {
    }

    /**
     * A run from the start to a state that breaks a property: the events of each step, and the last state.
     */
    record Run(List<List<Event>> steps, State last, Outcome.Violation violation) {
    }

    /**
     * The successors of one state, as the models add them: each outcome of a step is a branch.
     */
    static final class Successors {
        private final Program program;
        private final State from;
        private final int failedCalls;
        private final List<Change> changes = new ArrayList<>();

        Successors(Program program, State from, int failedCalls) {
            this.program = program;
            this.from = from;
            this.failedCalls = failedCalls;
        }

        Change branch() {
            Change change = new Change(program, from);
            changes.add(change);
            return change;
        }

        VerifyMessage message(Exchange x) {
            return program.message(x.message());
        }

        VerifyMessage message(String name) {
            return program.message(name);
        }

        boolean failuresLeft() {
            return from.failures() < failedCalls;
        }
    }

    private record Edge(State from, List<Event> events) {
    }

    private final Program program;
    private final Bounds bounds;
    private final Outcome outcome;

    Search(Program program, Bounds bounds) {
        this.program = program;
        this.bounds = bounds;
        this.outcome = new Outcome(program);
    }

    Explored run() {
        State start = start();
        Map<State, Edge> parents = new HashMap<>();
        parents.put(start, null);
        ArrayDeque<State> queue = new ArrayDeque<>(List.of(start));
        Map<Property, Run> runs = new EnumMap<>(Property.class);
        while (!queue.isEmpty() && runs.size() < Property.values().length) {
            State s = queue.poll();
            found(runs, Property.NO_DUPLICATE_EFFECT, s, outcome.duplicate(s), parents);
            if (outcome.atRest(s)) {
                found(runs, Property.NO_LOSS, s, outcome.loss(s), parents);
            }
            for (Change change : successors(s)) {
                State next = change.state();
                if (!parents.containsKey(next)) {
                    if (parents.size() >= bounds.stateLimit()) {
                        return new Explored(runs, parents.size(), true);
                    }
                    parents.put(next, new Edge(s, List.copyOf(change.events)));
                    queue.add(next);
                }
            }
        }
        return new Explored(runs, parents.size(), false);
    }

    State start() {
        TreeSet<String> files = new TreeSet<>();
        program.messages().forEach(m -> files.add(m.name()));
        return new State(
                true, false, 0, 0, 0, Collections.unmodifiableSortedSet(files), Map.of(), null,
                Collections.emptySortedMap(), Collections.emptySortedMap());
    }

    private static void found(
            Map<Property, Run> runs, Property property, State s, Outcome.Violation violation, Map<State, Edge> parents) {
        if (violation == null || runs.containsKey(property)) {
            return;
        }
        List<List<Event>> steps = new ArrayList<>();
        for (Edge edge = parents.get(s); edge != null; edge = parents.get(edge.from())) {
            steps.add(edge.events());
        }
        Collections.reverse(steps);
        runs.put(property, new Run(steps, s, violation));
    }

    List<Change> successors(State s) {
        Successors next = new Successors(program, s, bounds.failedCalls());
        if (s.exchange() != null) {
            step(next, s.exchange());
        } else if (s.up() && !s.stopping()) {
            program.input().readable(s).forEach(name -> program.input().read(next, name));
        }
        environment(next, s);
        return next.changes;
    }

    private void step(Successors next, Exchange x) {
        Completion completion;
        if (x.failed() || x.pc() == program.size()) {
            completion = x.top();
        } else {
            Program.Instr instr = program.instr(x.pc());
            if (instr.step() != null) {
                instr.step().process(next, x);
                return;
            }
            completion = x.atBlockEnd(instr.enter());
        }
        Change change = next.branch();
        change.finish(completion);
        program.owner(completion).complete(change, x, completion);
    }

    private void environment(Successors next, State s) {
        if (s.up() && s.crashes() < bounds.crashes()) {
            Change change = next.branch();
            Event.InFlight inFlight = change.inFlight();
            change.crashes++;
            change.event(new Down(Down.Kind.CRASH, inFlight, change.down()));
        }
        if (s.up() && !s.stopping() && s.stops() < bounds.stops()) {
            Change change = next.branch();
            change.stopping = true;
            change.stops++;
            change.event(new Event.Stop());
        }
        if (s.stopping()) {
            Change change = next.branch();
            Event.InFlight inFlight = change.inFlight();
            Down.Kind kind = inFlight == null ? Down.Kind.EXIT : Down.Kind.TIMEOUT;
            change.event(new Down(kind, inFlight, change.down()));
        }
        if (!s.up()) {
            Change change = next.branch();
            change.up = true;
            change.event(new Event.Restart());
        }
    }
}
