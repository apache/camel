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
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import org.apache.camel.dsl.jbang.verify.State.Completion;
import org.apache.camel.dsl.jbang.verify.State.Drop;
import org.apache.camel.dsl.jbang.verify.State.DropKey;
import org.apache.camel.dsl.jbang.verify.State.EffectKey;
import org.apache.camel.dsl.jbang.verify.State.Exchange;

/**
 * One step of the search being built: a working copy of a state that the models change, with the events of the step.
 * <p>
 * After each change of the exchange, the exchange settles: it passes the local steps and the ends of blocks that have
 * nothing to do (a completion at the end of a block that does nothing is done there), and the completions that do
 * nothing, so that it rests only where the next step does something. An exchange with nothing left to do is done.
 */
final class Change {

    final List<Event> events = new ArrayList<>();
    boolean up;
    boolean stopping;
    int crashes;
    int stops;
    int failures;

    private final Program program;
    private final TreeSet<String> inbox;
    private final Map<String, Map<String, String>> keys = new TreeMap<>();
    private Exchange exchange;
    private final TreeMap<EffectKey, Integer> effects;
    private final TreeMap<DropKey, Drop> drops;

    Change(Program program, State s) {
        this.program = program;
        up = s.up();
        stopping = s.stopping();
        crashes = s.crashes();
        stops = s.stops();
        failures = s.failures();
        inbox = new TreeSet<>(s.inbox());
        s.keys().forEach((repo, k) -> keys.put(repo, new TreeMap<>(k)));
        exchange = s.exchange();
        effects = new TreeMap<>(s.effects());
        drops = new TreeMap<>(s.drops());
    }

    State state() {
        Map<String, Map<String, String>> k = new TreeMap<>();
        keys.forEach((repo, entries) -> {
            if (!entries.isEmpty()) {
                k.put(repo, Collections.unmodifiableMap(new TreeMap<>(entries)));
            }
        });
        return new State(
                up, stopping, crashes, stops, failures, Collections.unmodifiableSortedSet(new TreeSet<>(inbox)),
                Collections.unmodifiableMap(k), exchange, Collections.unmodifiableSortedMap(new TreeMap<>(effects)),
                Collections.unmodifiableSortedMap(new TreeMap<>(drops)));
    }

    void event(Event event) {
        events.add(event);
    }

    VerifyMessage message(Exchange x) {
        return program.message(x.message());
    }

    // the exchange

    void start(String name) {
        exchange = settle(new Exchange(name, 0, false, List.of(new Completion(Completion.INPUT, name, false))));
    }

    void advance() {
        exchange = settle(moveTo(exchange, exchange.pc() + 1));
    }

    void skipBlock() {
        exchange = settle(moveTo(exchange, program.instr(exchange.pc()).end() + 1));
    }

    void push(Completion completion) {
        exchange = exchange.push(completion);
    }

    void fail() {
        exchange = settle(exchange.failing());
    }

    void finish(Completion completion) {
        exchange = settle(exchange.without(completion));
    }

    private Exchange moveTo(Exchange x, int pc) {
        if (pc == program.size() && program.endIsEffect()) {
            effects.merge(new EffectKey(pc, x.message()), 1, Integer::sum);
        }
        return x.at(pc);
    }

    private Exchange settle(Exchange x) {
        while (true) {
            if (!x.failed() && x.pc() < program.size()) {
                Program.Instr instr = program.instr(x.pc());
                Completion blockEnd = instr.step() == null ? x.atBlockEnd(instr.enter()) : null;
                if (blockEnd != null && !program.owner(blockEnd).acts(blockEnd, false)) {
                    // completionEager with eager=true: the completion at the end of the block only confirms the key,
                    // and it is done, so a later failure does not remove the key
                    x = x.without(blockEnd);
                }
                boolean pass = instr.step() instanceof LocalStep
                        || instr.step() == null && x.atBlockEnd(instr.enter()) == null;
                if (!pass) {
                    return x;
                }
                x = moveTo(x, x.pc() + 1);
            } else if (x.completions().isEmpty()) {
                return null;
            } else if (program.owner(x.top()).acts(x.top(), x.failed())) {
                return x;
            } else {
                x = x.without(x.top());
            }
        }
    }

    /**
     * The exchange in flight, as the story tells it when the JVM goes down, or null.
     */
    Event.InFlight inFlight() {
        if (exchange == null) {
            return null;
        }
        Step at = exchange.failed() || exchange.pc() == program.size() ? null : program.instr(exchange.pc()).step();
        boolean keyPending = exchange.completions().stream()
                .anyMatch(c -> program.owner(c) instanceof IdempotentConsumerModel ic && ic.acts(c, false));
        return new Event.InFlight(message(exchange), at instanceof RemoteSend send ? send : null, keyPending);
    }

    /**
     * The JVM goes down: the exchange in flight is lost, and each model loses what it keeps in memory.
     *
     * @return the repositories that lost keys
     */
    List<String> down() {
        exchange = null;
        Map<String, Map<String, String>> before = new TreeMap<>(keys);
        program.models().forEach(m -> m.crash(this));
        up = false;
        stopping = false;
        return before.entrySet().stream()
                .filter(e -> !e.getValue().isEmpty() && keys.getOrDefault(e.getKey(), Map.of()).isEmpty())
                .map(Map.Entry::getKey).toList();
    }

    // the repositories

    String storer(Repository repository, String key) {
        return keys.getOrDefault(repository.name(), Map.of()).get(key);
    }

    void store(Repository repository, String key, String storer) {
        keys.computeIfAbsent(repository.name(), r -> new TreeMap<>()).putIfAbsent(key, storer);
    }

    void remove(Repository repository, String key) {
        Map<String, String> entries = keys.get(repository.name());
        if (entries != null) {
            entries.remove(key);
        }
    }

    void clear(Repository repository) {
        keys.remove(repository.name());
    }

    // the files, effects and drops

    void removeFile(String name) {
        inbox.remove(name);
    }

    void effect() {
        effects.merge(new EffectKey(exchange.pc(), exchange.message()), 1, Integer::sum);
    }

    void drop(String key, String storer) {
        drops.put(new DropKey(exchange.pc(), exchange.message()), new Drop(key, storer));
    }
}
