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
import org.apache.camel.dsl.jbang.verify.State.Lost;
import org.apache.camel.dsl.jbang.verify.State.Part;
import org.apache.camel.dsl.jbang.verify.State.Request;
import org.apache.camel.dsl.jbang.verify.State.Wait;

/**
 * One step of the search being built: a working copy of a state that the models change, with the events of the step.
 * The models change the exchange of the thread in focus, the first exchange of that thread.
 * <p>
 * After each change of an exchange, the exchange settles: it passes the local steps, the ends of blocks that have
 * nothing to do (a completion at the end of a block that does nothing is done there) and the completions that do
 * nothing, and it goes on with the next record of a split, so that it rests only where the next step does something. An
 * exchange with nothing left to do is done: it goes, its result is the reply of a sender that waits for it, and the
 * next exchange of its thread settles in turn.
 */
final class Change {

    final List<Event> events = new ArrayList<>();
    boolean up;
    boolean stopping;
    boolean drained;
    int crashes;
    int stops;
    int failures;

    private final Program program;
    private final TreeSet<String> inbox;
    private final Map<String, Map<String, String>> keys = new TreeMap<>();
    private final TreeMap<Integer, List<Exchange>> lanes = new TreeMap<>();
    private final Map<String, List<Request>> queues = new TreeMap<>();
    private final Map<Integer, List<String>> groups = new TreeMap<>();
    private final Map<Integer, List<String>> completed = new TreeMap<>();
    private final TreeMap<EffectKey, Integer> effects;
    private final TreeMap<DropKey, Drop> drops;
    private final List<Lost> lost;
    private int waits;
    private int focus = -1;

    Change(Program program, State s) {
        this.program = program;
        up = s.up();
        stopping = s.stopping();
        drained = s.drained();
        crashes = s.crashes();
        stops = s.stops();
        failures = s.failures();
        waits = s.waits();
        inbox = new TreeSet<>(s.inbox());
        s.keys().forEach((repo, k) -> keys.put(repo, new TreeMap<>(k)));
        s.exchanges().forEach(x -> lanes.computeIfAbsent(x.thread(), t -> new ArrayList<>()).add(x));
        s.queues().forEach((q, requests) -> queues.put(q, new ArrayList<>(requests)));
        s.groups().forEach((a, units) -> groups.put(a, new ArrayList<>(units)));
        s.completed().forEach((a, keys) -> completed.put(a, new ArrayList<>(keys)));
        effects = new TreeMap<>(s.effects());
        drops = new TreeMap<>(s.drops());
        lost = new ArrayList<>(s.lost());
    }

    State state() {
        Map<String, Map<String, String>> k = new TreeMap<>();
        keys.forEach((repo, entries) -> {
            if (!entries.isEmpty()) {
                k.put(repo, Collections.unmodifiableMap(new TreeMap<>(entries)));
            }
        });
        // the ids of the waits are numbered again from 1, in the order they started, so that two states that differ
        // only in how many waits came before are the same; a reply to a wait that is over goes to nobody
        Map<Integer, Integer> ids = new TreeMap<>();
        lanes.values().forEach(lane -> lane.stream().filter(x -> x.waitsFor() != null)
                .forEach(x -> ids.put(x.waitsFor().id(), 0)));
        int[] n = { 0 };
        ids.replaceAll((id, none) -> ++n[0]);
        List<Exchange> exchanges = new ArrayList<>();
        lanes.values().forEach(lane -> lane.forEach(x -> exchanges.add(x.renumbered(ids))));
        Map<String, List<Request>> q = new TreeMap<>();
        queues.forEach((name, requests) -> {
            if (!requests.isEmpty()) {
                q.put(name, requests.stream().map(r -> r.renumbered(ids)).toList());
            }
        });
        Map<Integer, List<String>> g = new TreeMap<>();
        groups.forEach((a, units) -> {
            if (!units.isEmpty()) {
                g.put(a, List.copyOf(units));
            }
        });
        Map<Integer, List<String>> c = new TreeMap<>();
        completed.forEach((a, keys) -> {
            if (!keys.isEmpty()) {
                c.put(a, keys.stream().sorted().toList());
            }
        });
        return new State(
                up, stopping, drained, crashes, stops, failures, Collections.unmodifiableSortedSet(new TreeSet<>(inbox)),
                Collections.unmodifiableMap(k), List.copyOf(exchanges), Collections.unmodifiableMap(q),
                Collections.unmodifiableMap(g), Collections.unmodifiableMap(c),
                Collections.unmodifiableSortedMap(new TreeMap<>(effects)),
                Collections.unmodifiableSortedMap(new TreeMap<>(drops)), List.copyOf(lost), n[0]);
    }

    void event(Event event) {
        events.add(event);
    }

    VerifyMessage message(Exchange x) {
        return program.message(x);
    }

    VerifyMessage message(String name) {
        return program.message(name);
    }

    /**
     * Puts the exchange of {@code thread} in focus: the next changes of the exchange are to it.
     */
    Change focus(int thread) {
        focus = thread;
        return this;
    }

    private Exchange x() {
        return lanes.get(focus).get(0);
    }

    private void set(Exchange x) {
        lanes.get(focus).set(0, x);
    }

    // the exchange in focus

    /**
     * A consumer starts an exchange for the message on the first thread of its route, which is in focus then.
     */
    void start(int route, String name, Completion completion) {
        int thread = program.route(route).threads().get(0);
        List<Completion> completions = completion == null ? List.of() : List.of(completion);
        add(new Exchange(
                thread, route, 0, List.of(name), program.route(route).input().replies(), false,
                Collections.emptySortedSet(), completions, null, -1, 0, null, ""));
        focus = thread;
    }

    void advance() {
        set(moveTo(x(), x().pc() + 1));
        settle(focus);
    }

    void skipBlock() {
        set(moveTo(x(), program.instr(x().route(), x().pc()).end() + 1));
        settle(focus);
    }

    void push(Completion completion) {
        set(x().push(completion));
    }

    void fail() {
        set(x().failing(true));
        settle(focus);
    }

    void finish(Completion completion) {
        set(x().without(completion));
        settle(focus);
    }

    /**
     * The exchange starts a split with its first record.
     */
    void enterSplit() {
        Exchange x = x();
        VerifyMessage whole = message(x);
        Part part = new Part(x.pc(), whole.name(), 1, false);
        set(x.carrying(List.of(whole.part(1).name()), part).at(x.pc() + 1));
        settle(focus);
    }

    /**
     * The id of the instruction the exchange in focus is at.
     */
    int id() {
        return program.id(x().route(), x().pc());
    }

    /**
     * The id of the step that registered the completion.
     */
    int id(Completion completion) {
        return program.id(completion.route(), completion.owner());
    }

    /**
     * Moves the exchange to the instruction. When the end of a route stands in for the effects, reaching it counts the
     * effect, and so does the exchange of a completed group when it reaches the end of the block of its aggregator, as
     * that exchange does not go on after the block.
     */
    private Exchange moveTo(Exchange x, int pc) {
        boolean end = pc == program.size(x.route())
                || x.origin() >= 0 && program.instr(x.route(), pc).step() == null
                        && program.instr(x.route(), pc).enter() == x.origin();
        if (end && program.endIsEffect()) {
            int id = program.id(x.route(), pc);
            x.units().forEach(u -> effects.merge(new EffectKey(id, u, x.via()), 1, Change::twice));
        }
        return x.at(pc);
    }

    /**
     * Whether the exchange is at the end of what it has to run: the end of its route, the end of the block of the
     * aggregator that completed its group, or a failure.
     */
    private boolean atEnd(Exchange x) {
        if (x.failed() || x.pc() == program.size(x.route())) {
            return true;
        }
        Program.Instr instr = program.instr(x.route(), x.pc());
        return instr.step() == null && instr.enter() == x.origin();
    }

    /**
     * Settles the first exchange of the thread, and when it is done, takes it away and settles the next one.
     */
    private void settle(int thread) {
        List<Exchange> lane = lanes.get(thread);
        while (true) {
            Exchange x = settled(lane.get(0));
            if (!(atEnd(x) && x.completions().isEmpty())) {
                lane.set(0, x);
                return;
            }
            lane.remove(0);
            if (lane.isEmpty()) {
                lanes.remove(thread);
            }
            done(x);
            if (lane.isEmpty()) {
                return;
            }
        }
    }

    private Exchange settled(Exchange x) {
        while (true) {
            if (x.failed() && x.part() != null) {
                x = nextPart(x);
            } else if (!atEnd(x)) {
                Program.Instr instr = program.instr(x.route(), x.pc());
                if (instr.step() == null) {
                    Step owner = program.instr(x.route(), instr.enter()).step();
                    if (owner instanceof SplitModel) {
                        x = nextPart(x);
                        continue;
                    }
                    Completion blockEnd = x.atBlockEnd(instr.enter());
                    if (blockEnd != null && !program.owner(blockEnd).acts(blockEnd, false)) {
                        // completionEager with eager=true: the completion at the end of the block only confirms the
                        // key, and it is done, so a later failure does not remove the key
                        x = x.without(blockEnd);
                        blockEnd = null;
                    }
                    if (blockEnd != null) {
                        return x;
                    }
                } else if (instr.step() instanceof LocalStep local) {
                    if (local.header() != null) {
                        x = x.withHeader(local.header());
                    }
                } else {
                    return x;
                }
                x = moveTo(x, x.pc() + 1);
            } else if (x.completions().isEmpty()) {
                return x;
            } else if (program.owner(x.top()).acts(x.top(), x.failed())) {
                return x;
            } else {
                x = x.without(x.top());
            }
        }
    }

    /**
     * At the end of the block of a split, or when a record fails: the next record, or the whole message after the end
     * of the block. A failed record does not stop the split, which fails at its end.
     */
    private Exchange nextPart(Exchange x) {
        Part part = x.part();
        VerifyMessage whole = message(part.whole());
        boolean failed = part.failed() || x.failed();
        if (part.index() < whole.parts()) {
            Part next = new Part(part.at(), part.whole(), part.index() + 1, failed);
            return x.carrying(List.of(whole.part(part.index() + 1).name()), next).failing(false).at(part.at() + 1);
        }
        int end = program.instr(x.route(), part.at()).end();
        return moveTo(x.carrying(List.of(whole.name()), null).failing(failed), end + 1);
    }

    /**
     * An exchange is done: its result is the reply of the sender that waits for it.
     */
    private void done(Exchange x) {
        if (x.failed() && x.replyTo() == 0 && x.route() == program.inputRoute() && x.origin() < 0
                && program.input().replies()) {
            // the client of the input gets the failure, as a file consumer leaves a failed file for the next poll: the
            // message is not lost, as its sender knows it failed
            int end = program.route(x.route()).endId();
            x.units().forEach(u -> drops.put(new DropKey(end, u, x.via()), new Drop(null, null)));
            event(new Event.FailedBack(message(x)));
        }
        if (x.replyTo() == 0) {
            return;
        }
        for (Map.Entry<Integer, List<Exchange>> lane : lanes.entrySet()) {
            Exchange sender = lane.getValue().get(0);
            if (sender.waitsFor() != null && sender.waitsFor().id() == x.replyTo()) {
                event(new Event.Replied(message(sender), sender.waitsFor().queue(), x.failed()));
                Exchange resumed = sender.waiting(null);
                lane.getValue().set(0, x.failed() ? resumed.failing(true) : moveTo(resumed, resumed.pc() + 1));
                settle(lane.getKey());
                return;
            }
        }
    }

    private void add(Exchange x) {
        List<Exchange> lane = lanes.computeIfAbsent(x.thread(), t -> new ArrayList<>());
        lane.add(x);
        if (lane.size() == 1) {
            settle(x.thread());
        }
    }

    /**
     * The exchanges in flight, as the story tells them when the JVM goes down.
     */
    List<Event.InFlight> inFlight() {
        List<Event.InFlight> list = new ArrayList<>();
        for (List<Exchange> lane : lanes.values()) {
            for (Exchange x : lane) {
                Step at = atEnd(x) ? null : program.instr(x.route(), x.pc()).step();
                boolean keyPending = x.completions().stream()
                        .anyMatch(c -> program.owner(c) instanceof IdempotentConsumerModel ic && ic.acts(c, false));
                list.add(new Event.InFlight(
                        message(x), at instanceof RemoteSend send ? send : null, keyPending,
                        fate(x.completions(), x.units())));
            }
        }
        return list;
    }

    /**
     * What happens to what an exchange or a request carries when the JVM goes down, as a sentence.
     */
    private String fate(List<Completion> completions, List<String> units) {
        for (Completion c : completions) {
            if (c.owner() == Completion.INPUT && program.owner(c) instanceof FileConsumerModel) {
                return c.key() + " stays in the inbox.";
            }
        }
        for (Completion c : completions) {
            if (program.owner(c) instanceof AggregatorModel a && a.recoverable() && c.key() != null) {
                return "The group of " + Program.names(units) + " stays in " + a.repo().name()
                       + ", to be recovered.";
            }
        }
        if (units.size() > 1) {
            return "The group of " + Program.names(units) + " is gone.";
        }
        return units.get(0) + " is gone, as the input does not give it again.";
    }

    /**
     * The JVM goes down: the exchanges in flight and the queues are lost, and each model loses what it keeps in memory.
     */
    void down(Event.Down.Kind kind) {
        List<Event.InFlight> inFlight = inFlight();
        List<Event.Gone> queued = new ArrayList<>();
        queues.forEach((q, requests) -> {
            if (!requests.isEmpty()) {
                List<VerifyMessage> ms = requests.stream().map(r -> program.message(r.units())).toList();
                queued.add(new Event.Gone("seda:" + q, ms));
            }
        });
        lanes.clear();
        queues.clear();
        Map<String, Map<String, String>> before = new TreeMap<>(keys);
        int lostBefore = lost.size();
        program.models().forEach(m -> m.crash(this));
        up = false;
        stopping = false;
        drained = false;
        List<String> cleared = before.entrySet().stream()
                .filter(e -> !e.getValue().isEmpty() && keys.getOrDefault(e.getKey(), Map.of()).isEmpty())
                .map(Map.Entry::getKey).toList();
        List<Event.Gone> gone = lost.subList(lostBefore, lost.size()).stream()
                .map(l -> new Event.Gone(
                        program.aggregator(l.aggregator()).text(),
                        l.units().stream().map(program::message).toList()))
                .toList();
        event(new Event.Down(kind, inFlight, cleared, gone, queued));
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

    /**
     * The exchange in focus produces the effect of its step, for each message it carries.
     */
    void effect() {
        int id = id();
        x().units().forEach(u -> effects.merge(new EffectKey(id, u, x().via()), 1, Change::twice));
    }

    /**
     * The count of an effect stops at 2, as a property only asks whether it happened, and whether more than once: more
     * would split states that are the same for the properties.
     */
    private static int twice(int count, int more) {
        return Math.min(2, count + more);
    }

    /**
     * The step of the exchange in focus drops what it carries on purpose.
     */
    void drop(String key, String storer) {
        drop(id(), x().units(), x().via(), key, storer);
    }

    private void drop(int id, List<String> units, String via, String key, String storer) {
        units.forEach(u -> drops.put(new DropKey(id, u, via), new Drop(key, storer)));
    }

    // the aggregators

    /**
     * The exchange in focus puts what it carries in the group of the aggregator it is at.
     */
    void aggregate(AggregatorModel aggregator) {
        // the order of the messages in a group does not matter to the properties, so it is kept sorted
        List<String> group = groups.computeIfAbsent(id(), a -> new ArrayList<>());
        group.addAll(x().units());
        Collections.sort(group);
    }

    /**
     * The aggregator at the instruction the exchange in focus is at completes its group when the message of the
     * exchange comes in, and the group goes to the thread of the aggregator as a new exchange. When that message is the
     * first of the group, the group was never stored, so the repository has nothing to recover or confirm for it
     * ({@code doOnCompletion} with no original exchange marks it {@code NOT_STORED}).
     */
    void completeGroup(AggregatorModel aggregator, String by) {
        int id = id();
        boolean stored = groups.getOrDefault(id, List.of()).size() > x().units().size();
        completeGroup(id, aggregator, by, stored);
    }

    /**
     * The aggregator of the given id completes the group it holds, by time or for a stop.
     */
    void completeGroup(int id, AggregatorModel aggregator, String by) {
        completeGroup(id, aggregator, by, true);
    }

    private void completeGroup(int id, AggregatorModel aggregator, String by, boolean stored) {
        List<String> units = groups.remove(id);
        if (units == null || units.isEmpty()) {
            return;
        }
        event(new Event.GroupCompleted(program.message(units), aggregator, by));
        String key = String.join("+", units);
        boolean recovers = stored && aggregator.recoverable();
        if (recovers) {
            completed.computeIfAbsent(id, a -> new ArrayList<>()).add(key);
        }
        sendGroup(id, units, recovers ? key : null);
    }

    /**
     * The recover task sends again a group that the aggregator completed and has not confirmed.
     */
    void recover(int id, AggregatorModel aggregator, String key) {
        List<String> units = List.of(key.split("\\+"));
        event(new Event.GroupRecovered(program.message(units), aggregator));
        sendGroup(id, units, key);
    }

    /**
     * The group goes to the thread of the aggregator as a new exchange, which carries the completion of the aggregator
     * ({@code AggregateOnCompletion}, which a stop waits for): with the key that it confirms in a recoverable
     * repository, or with none when the group was not stored there. The exchange waits at the aggregator until its
     * thread takes it, a step of its own, so a crash or a stop can come before any step of the block runs, even a local
     * one ({@code onSubmitCompletion} submits it to the executor of the aggregator).
     */
    private void sendGroup(int id, List<String> units, String key) {
        int[] at = program.at(id);
        int thread = program.aggregatorThread(id);
        add(new Exchange(
                thread, at[0], at[1], List.copyOf(units), false, false, Collections.emptySortedSet(),
                List.of(new Completion(at[0], at[1], key, false)), null, at[1], 0, null, program.via(at[0])));
    }

    /**
     * The aggregator drops its group on its completion timeout, on purpose.
     */
    void discardGroup(int id, AggregatorModel aggregator) {
        List<String> units = groups.remove(id);
        if (units == null || units.isEmpty()) {
            return;
        }
        event(new Event.GroupDiscarded(program.message(units), aggregator));
        drop(id, units, program.via(program.at(id)[0]), null, null);
    }

    /**
     * The repository confirms one of the groups it completed with the key of the completion.
     */
    void confirm(Completion completion) {
        List<String> keys = completed.get(id(completion));
        if (keys != null) {
            keys.remove(completion.key());
        }
    }

    /**
     * The JVM loses the group of the aggregator, which is in memory.
     */
    void loseGroup(AggregatorModel aggregator) {
        for (int id : program.aggregators()) {
            List<String> units = groups.get(id);
            if (program.aggregator(id) == aggregator && units != null && !units.isEmpty()) {
                lost.add(new Lost(id, List.copyOf(units)));
                groups.remove(id);
            }
        }
    }

    // the seda queues

    /**
     * The exchange in focus puts a copy of itself in the queue of the producer. When it waits for the reply it stays at
     * the producer; when it does not, it hands its completions over to the copy, unless it is a record of a split, and
     * goes on.
     */
    void send(SedaProducerModel producer, boolean waitsForReply) {
        Exchange x = x();
        int id = id();
        // the copy has the exchange pattern of the send: with waitForTaskToComplete=Always an InOnly copy is waited for
        boolean inOut = x.inOut() || producer.sendsInOut();
        int replyTo = waitsForReply ? ++waits : 0;
        boolean handOver = !waitsForReply && x.part() == null;
        List<Completion> handed = handOver ? x.completions() : List.of();
        queues.computeIfAbsent(producer.endpoint(), q -> new ArrayList<>())
                .add(new Request(x.units(), inOut, x.headers(), handed, replyTo, id, x.via() + "/" + id));
        event(new Event.Queued(message(x), producer, waitsForReply));
        if (waitsForReply) {
            set(x.waiting(new Wait(replyTo, producer.endpoint(), producer.timeout())));
        } else {
            if (handOver) {
                set(x.withCompletions(List.of()));
            }
            advance();
        }
    }

    /**
     * A free consumer thread of the seda route takes the first request of its queue.
     */
    void take(int route, int thread) {
        SedaConsumerModel consumer = (SedaConsumerModel) program.route(route).input();
        Request r = queues.get(consumer.endpoint()).remove(0);
        event(new Event.Taken(program.message(r.units()), consumer));
        add(new Exchange(
                thread, route, 0, r.units(), r.inOut(), false, r.headers(), r.completions(), null, -1,
                r.replyTo(), null, r.via()));
    }

    /**
     * The wait of the exchange of the thread runs out: it fails, and its request leaves the queue if no consumer took
     * it.
     */
    void timeOut(int thread) {
        focus = thread;
        Exchange x = x();
        Wait wait = x.waitsFor();
        List<Request> queue = queues.getOrDefault(wait.queue(), new ArrayList<>());
        boolean removed = queue.removeIf(r -> r.replyTo() == wait.id());
        boolean outer = lanes.values().stream().flatMap(List::stream)
                .anyMatch(o -> o.replyTo() == wait.id() && o.waitsFor() != null);
        event(new Event.TimedOut(message(x), wait.queue(), wait.timeout(), removed, outer));
        set(x.waiting(null).failing(true));
        settle(thread);
    }

    /**
     * A graceful stop empties the queue (purgeWhenStopping): each request fails, its completions run as for a failure,
     * and its sender, if it waits, gets the failure.
     */
    void purge(String queue) {
        List<Request> requests = queues.remove(queue);
        event(new Event.Purged(queue, requests.stream().map(r -> program.message(r.units())).toList()));
        for (Request r : requests) {
            drop(r.sender(), r.units(), r.senderVia(), null, null);
            Exchange failed = new Exchange(
                    -1, program.sedaRoute(queue), 0, r.units(), r.inOut(), true, r.headers(),
                    r.completions(), null, -1, r.replyTo(), null, r.via());
            for (int i = r.completions().size() - 1; i >= 0; i--) {
                Completion c = r.completions().get(i);
                if (program.owner(c).acts(c, true)) {
                    program.owner(c).complete(this, failed, c);
                }
            }
            done(failed);
        }
    }
}
