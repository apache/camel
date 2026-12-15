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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.apache.camel.dsl.jbang.verify.Event.Down;
import org.apache.camel.dsl.jbang.verify.State.Completion;
import org.apache.camel.dsl.jbang.verify.State.Exchange;
import org.apache.camel.dsl.jbang.verify.State.Request;

/**
 * The breadth-first search of every order of the steps of the routes and of the environment, within the bounds.
 * <p>
 * The steps of the routes are the next step of the first exchange of each thread that does not wait, the end of the
 * wait of a sender with a timeout, a read of the input, a take from a seda queue by a free consumer thread, the
 * completion of a group by its interval or timeout, the recovery of a completed group, and the purge of a queue during
 * a stop. The environment adds a crash of the JVM (the exchanges in flight and what is in memory are lost), a graceful
 * stop, a restart, and failed remote calls.
 * <p>
 * A graceful stop goes as {@code DefaultShutdownStrategy} does it: the input reads nothing new, and the aggregators
 * complete their groups when their stop options say so; then the stop waits for the exchanges in flight, the queues of
 * the seda consumers, which defer their stop, and the groups of an aggregator with {@code completeAllOnStop} and an
 * interval or timeout completion. When that wait is over, the aggregators complete the groups formed during it when
 * their options say so (the second prepare of CAMEL-26603 and CAMEL-28287), and the seda consumers take nothing more;
 * the JVM exits once their exchanges are done. Either way the shutdown timeout may run out first, and then what is in
 * flight is abandoned, which for delivery is a crash part-way through.
 * <p>
 * As the search is breadth-first, the first run found that breaks a property is a shortest one. The successors of a
 * state come in a fixed order, so the search and its runs are the same every time.
 */
final class Search {

    /**
     * The runs found that break each property, how many states were visited, and whether the state limit was reached
     * before the search was done; and the shortest run, or null, to a state where only the timeouts of the waits can
     * run, with those timeouts: NoDeadlock holds only by them.
     */
    record Explored(Map<Property, Run> runs, int states, boolean limitReached, Run timedOut) {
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
        private int focus = -1;
        private int steps;
        private int timeouts;
        private int firstTimeout;

        Successors(Program program, State from, int failedCalls) {
            this.program = program;
            this.from = from;
            this.failedCalls = failedCalls;
        }

        Change branch() {
            Change change = new Change(program, from).focus(focus);
            changes.add(change);
            return change;
        }

        VerifyMessage message(Exchange x) {
            return program.message(x);
        }

        VerifyMessage message(String name) {
            return program.message(name);
        }

        boolean failuresLeft() {
            return from.failures() < failedCalls;
        }

        /**
         * The requests in the seda queue.
         */
        List<Request> queue(String name) {
            return from.queues().getOrDefault(name, List.of());
        }

        int queueSize(String name) {
            return program.queueSize(name);
        }

        /**
         * The group of the aggregator the exchange is at.
         */
        List<String> group(Exchange x) {
            return from.groups().getOrDefault(program.id(x.route(), x.pc()), List.of());
        }

        List<Change> changes() {
            return changes;
        }

        /**
         * How many of the successors are steps of the routes, not of the environment.
         */
        int steps() {
            return steps;
        }
    }

    private record Edge(State from, List<Event> events) {
    }

    private final Program program;
    private final Bounds bounds;
    private final boolean reduce;
    private final Outcome outcome;
    private Boolean readsBounded;

    Search(Program program, Bounds bounds) {
        this(program, bounds, true);
    }

    /**
     * A search that reduces the orders that end the same, or one that does not, which the tests compare.
     */
    Search(Program program, Bounds bounds, boolean reduce) {
        this.program = program;
        this.bounds = bounds;
        this.reduce = reduce;
        this.outcome = new Outcome(program);
    }

    Explored run() {
        State start = start();
        Map<State, Edge> parents = new HashMap<>();
        parents.put(start, null);
        ArrayDeque<State> queue = new ArrayDeque<>(List.of(start));
        Map<Property, Run> runs = new EnumMap<>(Property.class);
        Map<Property, Run> timedOutStops = new EnumMap<>(Property.class);
        Run timedOut = null;
        List<Property> properties = program.properties();
        while (!queue.isEmpty() && runs.size() < properties.size()) {
            State s = queue.poll();
            found(runs, timedOutStops, Property.NO_DUPLICATE_EFFECT, s, outcome.duplicate(s), parents);
            found(runs, timedOutStops, Property.GROUP_COMPLETES, s, outcome.lostGroup(s), parents);
            if (outcome.atRest(s)) {
                found(runs, timedOutStops, Property.NO_LOSS, s, outcome.loss(s), parents);
            }
            Successors next = expand(s);
            if (properties.contains(Property.NO_DEADLOCK)) {
                found(runs, timedOutStops, Property.NO_DEADLOCK, s, outcome.deadlock(s, next.steps()), parents);
                if (timedOut == null && outcome.waiting(s, next.steps() - next.timeouts) != null) {
                    timedOut = timedOut(s, next, parents);
                }
            }
            for (Change change : next.changes()) {
                State state = change.state();
                if (!parents.containsKey(state)) {
                    if (parents.size() >= bounds.stateLimit()) {
                        return new Explored(preferred(runs, timedOutStops), parents.size(), true, timedOut);
                    }
                    parents.put(state, new Edge(s, List.copyOf(change.events)));
                    queue.add(state);
                }
            }
        }
        return new Explored(preferred(runs, timedOutStops), parents.size(), false, timedOut);
    }

    /**
     * The run to the state where only the timeouts of the waits can run, and on through the first timeout of each state
     * until a step of the routes can run again or nothing waits. Its last state is the one where only the timeouts can
     * run.
     */
    private Run timedOut(State s, Successors next, Map<State, Edge> parents) {
        List<List<Event>> steps = path(s, parents);
        Outcome.Violation stuck = outcome.waiting(s, next.steps() - next.timeouts);
        State last = s;
        Successors at = next;
        while (outcome.waiting(last, at.steps() - at.timeouts) != null && at.timeouts > 0) {
            Change timeout = at.changes().get(at.firstTimeout);
            steps.add(List.copyOf(timeout.events));
            last = timeout.state();
            at = expand(last);
        }
        return new Run(steps, s, stuck);
    }

    private static List<List<Event>> path(State s, Map<State, Edge> parents) {
        List<List<Event>> steps = new ArrayList<>();
        for (Edge edge = parents.get(s); edge != null; edge = parents.get(edge.from())) {
            steps.add(edge.events());
        }
        Collections.reverse(steps);
        return steps;
    }

    State start() {
        TreeSet<String> files = new TreeSet<>();
        program.messages().forEach(m -> files.add(m.name()));
        return new State(
                true, false, false, 0, 0, 0, Collections.unmodifiableSortedSet(files), Map.of(), List.of(), Map.of(),
                Map.of(), Map.of(), Collections.emptySortedMap(), Collections.emptySortedMap(), List.of(), 0);
    }

    /**
     * Keeps the first run found that breaks the property. A run with a stop that times out is kept apart, and used only
     * when no run without one breaks the property: a graceful stop that drains tells the story the way it most often
     * goes, while a stop that times out is the rare case, and is often only one step shorter.
     */
    private static void found(
            Map<Property, Run> runs, Map<Property, Run> timedOutStops, Property property, State s,
            Outcome.Violation violation, Map<State, Edge> parents) {
        if (violation == null || runs.containsKey(property)) {
            return;
        }
        Run run = new Run(path(s, parents), s, violation);
        boolean timesOut = run.steps().stream().flatMap(List::stream)
                .anyMatch(e -> e instanceof Down d && d.kind() == Down.Kind.TIMEOUT);
        if (!timesOut) {
            runs.put(property, run);
        } else {
            timedOutStops.putIfAbsent(property, run);
        }
    }

    private static Map<Property, Run> preferred(Map<Property, Run> runs, Map<Property, Run> timedOutStops) {
        Map<Property, Run> all = new EnumMap<>(timedOutStops);
        all.putAll(runs);
        return all;
    }

    List<Change> successors(State s) {
        return expand(s).changes();
    }

    Successors expand(State s) {
        Successors next = new Successors(program, s, bounds.failedCalls());
        if (reduce && s.up() && reduce(next, s)) {
            next.steps = 1;
            return next;
        }
        Set<Integer> busy = new HashSet<>();
        for (Exchange x : s.exchanges()) {
            if (busy.add(x.thread()) && x.waitsFor() == null) {
                next.focus = x.thread();
                step(next, x);
            }
        }
        next.focus = -1;
        next.firstTimeout = next.changes.size();
        timeouts(next, s);
        next.timeouts = next.changes.size() - next.firstTimeout;
        if (s.up()) {
            int input = program.inputRoute();
            if (!s.stopping() && !busy.contains(program.route(input).threads().get(0))) {
                ConsumerModel consumer = program.input();
                consumer.readable(s, program).forEach(name -> consumer.read(next, input, name));
            }
            takes(next, s, busy);
            aggregators(next, s);
            purges(next, s);
        }
        next.steps = next.changes.size();
        environment(next, s);
        return next;
    }

    /**
     * The reduction of the orders that end the same. When a step of the routes changes only the exchange that takes it,
     * or puts a request in a queue that is not full and that only its thread sends to, and changes nothing that another
     * step reads or that the properties read, the search takes that step alone from the state. So is the take of a
     * request that nobody waits for by a free consumer thread, when the stop does not purge the queue and the bounds
     * cannot fill it, as only they make the input read a message again ({@link #readsBounded}). No other step can come
     * before such a step and change what it does, or be changed by it, so any order of the two ends in the same state;
     * and a crash or a stop before it ends as one after it, as what it changes is lost either way. The search loses no
     * state that differs in what the properties read, and a state where it takes a step alone is not at rest and has a
     * step to run.
     */
    private boolean reduce(Successors next, State s) {
        Set<Integer> seen = new HashSet<>();
        for (Exchange x : s.exchanges()) {
            if (seen.add(x.thread()) && x.waitsFor() == null) {
                Successors one = new Successors(program, s, bounds.failedCalls());
                one.focus = x.thread();
                step(one, x);
                if (one.changes().size() == 1 && local(s, one.changes().get(0).state(), x)
                        && (alone(next, s, one) || last(next, s, one, x))) {
                    return true;
                }
            }
        }
        if (s.drained()) {
            return false;
        }
        for (int r = 0; r < program.routes(); r++) {
            if (program.route(r).input() instanceof SedaConsumerModel seda && !seda.purgeWhenStopping()) {
                List<Request> queue = next.queue(seda.endpoint());
                Integer free = program.route(r).threads().stream().filter(t -> !seen.contains(t)).findFirst()
                        .orElse(null);
                if (!queue.isEmpty() && queue.get(0).replyTo() == 0 && free != null && readsBounded()
                        && program.queueSize(seda.endpoint()) - queue.size() > fillBound()) {
                    Successors one = new Successors(program, s, bounds.failedCalls());
                    one.branch().take(r, free);
                    if (alone(next, s, one)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Whether the step of exchange {@code x} from {@code s} to {@code t} changes no exchange of another thread, and
     * what it does depends on no step of another thread. A step at an idempotent consumer reads its repository, which
     * another thread may change, so it is not local. A step at a seda producer is local only when it puts its request
     * in a queue that is not full, does not wait, and that only this thread sends to and the stop does not purge: a
     * take by a consumer only makes more room, while a send to a full queue fails, blocks or drops the message
     * depending on whether a consumer took a request first. Any other step must leave the queues as they are.
     */
    private boolean local(State s, State t, Exchange x) {
        if (!others(s, x.thread()).equals(others(t, x.thread()))) {
            return false;
        }
        Step step = x.pc() < program.size(x.route()) && !x.failed() ? program.instr(x.route(), x.pc()).step() : null;
        if (step instanceof IdempotentConsumerModel) {
            return false;
        }
        if (step instanceof SedaProducerModel seda) {
            int queued = s.queues().getOrDefault(seda.endpoint(), List.of()).size();
            return !seda.waits(x.inOut()) && program.oneSender(seda.endpoint()) && !purges(seda.endpoint())
                    && queued < program.queueSize(seda.endpoint())
                    && t.queues().getOrDefault(seda.endpoint(), List.of()).size() == queued + 1;
        }
        return s.queues().equals(t.queues());
    }

    private static List<Exchange> others(State s, int thread) {
        return s.exchanges().stream().filter(x -> x.thread() != thread).toList();
    }

    private boolean purges(String queue) {
        int route = program.sedaRoute(queue);
        return route >= 0 && ((SedaConsumerModel) program.route(route).input()).purgeWhenStopping();
    }

    /**
     * More requests than a queue can hold at once within the bounds, when {@link #readsBounded}: each message and
     * record, read again after each crash, stop and failed call, once on its own and once in a group, and sent by each
     * seda producer of the routes.
     */
    private int fillBound() {
        int units = program.messages().stream().mapToInt(m -> 1 + m.parts()).sum();
        int producers = 0;
        for (int r = 0; r < program.routes(); r++) {
            producers += (int) program.route(r).instrs().stream().filter(i -> i.step() instanceof SedaProducerModel)
                    .count();
        }
        return 2 * units * producers * (1 + bounds.crashes() + bounds.stops() + bounds.failedCalls());
    }

    /**
     * Whether only the bounds make the input read a message again, so that {@link #fillBound} holds. A file consumer
     * reads a file again after any failure of its exchange, and a seda send fails without a bound in two cases: its
     * wait for the reply runs out ({@code timeout} above 0), or it finds its queue full, which a queue that holds no
     * more than the fill bound may be. Each such failure can leave one more request downstream, so with either the
     * search does not take a request alone.
     */
    private boolean readsBounded() {
        if (readsBounded == null) {
            boolean bounded = true;
            if (program.input() instanceof FileConsumerModel) {
                List<SedaProducerModel> sends = new ArrayList<>();
                for (int r = 0; r < program.routes(); r++) {
                    for (Program.Instr instr : program.route(r).instrs()) {
                        if (instr.step() instanceof SedaProducerModel seda) {
                            sends.add(seda);
                        }
                    }
                }
                // an exchange expects a reply only after a send that sends InOut, as a file consumer reads InOnly
                boolean inOut = sends.stream().anyMatch(SedaProducerModel::sendsInOut);
                for (SedaProducerModel seda : sends) {
                    if (seda.waits(inOut) && seda.timeout() > 0
                            || seda.failsWhenFull() && program.queueSize(seda.endpoint()) <= fillBound()) {
                        bounded = false;
                    }
                }
            }
            readsBounded = bounded;
        }
        return readsBounded;
    }

    /**
     * Takes the step alone when it has one outcome, which changes nothing that the properties or the other steps read:
     * the stored state, and the completions in flight, which tell the files and the groups in progress.
     */
    private static boolean alone(Successors next, State s, Successors one) {
        if (one.changes().size() != 1) {
            return false;
        }
        State t = one.changes().get(0).state();
        if (s.up() == t.up() && s.stopping() == t.stopping() && s.drained() == t.drained()
                && s.crashes() == t.crashes() && s.stops() == t.stops() && s.failures() == t.failures()
                && s.inbox().equals(t.inbox()) && s.keys().equals(t.keys()) && s.groups().equals(t.groups())
                && s.completed().equals(t.completed()) && s.effects().equals(t.effects())
                && s.drops().equals(t.drops()) && s.lost().equals(t.lost()) && s.waits() == t.waits()
                && completions(s).equals(completions(t))) {
            next.changes.add(one.changes().get(0));
            return true;
        }
        return false;
    }

    /**
     * Once the bounds allow no crash and no stop, the environment cannot tell apart the orders of the steps that only
     * count an effect, or run a completion of the exchange that moves the file it read or confirms the group it
     * carries, so the search takes such a step alone too. No other step reads the effects; a file in progress can be
     * read by none until it is moved, when it is gone; and a group in progress is not recovered until it is confirmed,
     * when it is gone from the repository.
     */
    private boolean last(Successors next, State s, Successors one, Exchange x) {
        if (!s.up() || s.stopping() || s.crashes() < bounds.crashes() || s.stops() < bounds.stops()) {
            return false;
        }
        State t = one.changes().get(0).state();
        if (s.drained() != t.drained() || s.failures() != t.failures() || !s.keys().equals(t.keys())
                || !s.groups().equals(t.groups()) || !s.drops().equals(t.drops()) || !s.lost().equals(t.lost())
                || s.waits() != t.waits() || !t.effects().keySet().containsAll(s.effects().keySet())
                || !s.inbox().containsAll(t.inbox())) {
            return false;
        }
        List<String> moved = new ArrayList<>(s.inbox());
        moved.removeAll(t.inbox());
        Map<Integer, List<String>> confirmed = new HashMap<>();
        for (Map.Entry<Integer, List<String>> e : s.completed().entrySet()) {
            List<String> left = new ArrayList<>(e.getValue());
            for (String key : t.completed().getOrDefault(e.getKey(), List.of())) {
                if (!left.remove(key)) {
                    return false;
                }
            }
            confirmed.put(e.getKey(), left);
        }
        if (!s.completed().keySet().containsAll(t.completed().keySet())) {
            return false;
        }
        // each completion the step ran is one of the exchange, and stands for what the step took from the inbox or
        // the repository: a completion that leaves its file or its group there makes it readable or recoverable
        List<Completion> ran = new ArrayList<>(x.completions());
        List<String> after = completions(t);
        List<String> before = completions(s);
        for (String c : after) {
            before.remove(c);
        }
        for (String c : before) {
            Completion completion = ran.stream().filter(r -> r.toString().equals(c)).findFirst().orElse(null);
            if (completion == null) {
                return false;
            }
            ran.remove(completion);
            if (completion.owner() == Completion.INPUT
                    ? !moved.remove(completion.key())
                    : program.owner(completion) instanceof AggregatorModel && completion.key() != null
                            && !confirmed.getOrDefault(program.id(completion.route(), completion.owner()), List.of())
                                    .remove(completion.key())) {
                return false;
            }
        }
        if (!moved.isEmpty() || confirmed.values().stream().anyMatch(left -> !left.isEmpty())) {
            return false;
        }
        next.changes.add(one.changes().get(0));
        return true;
    }

    /**
     * The completions that the exchanges in flight and the queued requests carry, in a fixed order.
     */
    private static List<String> completions(State s) {
        List<String> all = new ArrayList<>();
        s.exchanges().forEach(x -> x.completions().forEach(c -> all.add(c.toString())));
        s.queues().values().forEach(q -> q.forEach(r -> r.completions().forEach(c -> all.add(c.toString()))));
        Collections.sort(all);
        return all;
    }

    private void step(Successors next, Exchange x) {
        Completion completion;
        Program.Instr instr = x.pc() < program.size(x.route()) ? program.instr(x.route(), x.pc()) : null;
        if (x.failed() || instr == null || instr.step() == null && instr.enter() == x.origin()) {
            completion = x.top();
        } else if (instr.step() != null) {
            instr.step().process(next, x);
            return;
        } else {
            completion = x.atBlockEnd(instr.enter());
        }
        Change change = next.branch();
        change.finish(completion);
        program.owner(completion).complete(change, x, completion);
    }

    /**
     * The waits with a timeout may end at any moment, except that of two waits, the one that started first and has a
     * timeout that is not longer ends first.
     */
    private void timeouts(Successors next, State s) {
        List<Exchange> waiting = s.exchanges().stream().filter(x -> x.waitsFor() != null).toList();
        for (Exchange x : waiting) {
            long timeout = x.waitsFor().timeout();
            boolean first = waiting.stream().noneMatch(o -> o.waitsFor().id() < x.waitsFor().id() && o.waitsFor().timeout() > 0
                    && o.waitsFor().timeout() <= timeout);
            if (timeout > 0 && first) {
                next.branch().timeOut(x.thread());
            }
        }
    }

    /**
     * A free consumer thread of each seda route takes the first request of its queue, until the stop has waited for
     * them.
     */
    private void takes(Successors next, State s, Set<Integer> busy) {
        if (s.drained()) {
            return;
        }
        for (int r = 0; r < program.routes(); r++) {
            if (program.route(r).input() instanceof SedaConsumerModel seda
                    && !next.queue(seda.endpoint()).isEmpty()) {
                for (int thread : program.route(r).threads()) {
                    if (!busy.contains(thread)) {
                        next.branch().take(r, thread);
                        break;
                    }
                }
            }
        }
    }

    /**
     * The completions by time, and the recover task of an aggregator with a recoverable repository, which sends again a
     * completed group that no exchange carries.
     */
    private void aggregators(Successors next, State s) {
        for (int id : program.aggregators()) {
            AggregatorModel aggregator = program.aggregator(id);
            if (!s.groups().getOrDefault(id, List.of()).isEmpty()) {
                aggregator.completeByTime(next, s, id);
            }
            // one scan of the recover task sends again every completed group that no exchange carries, in the order of
            // the keys (RecoverTask goes over all the exchanges of the repository in one scan); it does nothing while
            // the application stops, as it runs only when the CamelContext is started
            if (s.stopping()) {
                continue;
            }
            List<String> keys = new ArrayList<>(s.completed().getOrDefault(id, List.of()));
            inProgress(s, id).forEach(keys::remove);
            if (!keys.isEmpty()) {
                Change change = next.branch();
                keys.forEach(key -> change.recover(id, aggregator, key));
            }
        }
    }

    /**
     * The keys of the groups of the aggregator that an exchange or a request carries, each as often as it is carried.
     */
    private List<String> inProgress(State s, int id) {
        int[] at = program.at(id);
        List<String> keys = new ArrayList<>();
        s.exchanges().forEach(x -> keys.addAll(keys(x.completions(), at)));
        s.queues().values().forEach(q -> q.forEach(r -> keys.addAll(keys(r.completions(), at))));
        return keys;
    }

    private static List<String> keys(List<Completion> completions, int[] at) {
        return completions.stream().filter(c -> c.route() == at[0] && c.owner() == at[1] && c.key() != null)
                .map(Completion::key).toList();
    }

    /**
     * During the stop, the seda consumers with purgeWhenStopping empty their queue.
     */
    private void purges(Successors next, State s) {
        if (!s.stopping() || s.drained()) {
            return;
        }
        for (int r = 0; r < program.routes(); r++) {
            if (program.route(r).input() instanceof SedaConsumerModel seda && seda.purgeWhenStopping()
                    && !next.queue(seda.endpoint()).isEmpty()) {
                next.branch().purge(seda.endpoint());
            }
        }
    }

    private void environment(Successors next, State s) {
        if (s.up() && s.crashes() < bounds.crashes()) {
            Change change = next.branch();
            change.crashes++;
            change.down(Down.Kind.CRASH);
        }
        if (s.up() && !s.stopping() && s.stops() < bounds.stops()) {
            Change change = next.branch();
            change.stopping = true;
            change.stops++;
            List<AggregatorModel> notCompleted = new ArrayList<>();
            for (int id : program.aggregators()) {
                AggregatorModel aggregator = program.aggregator(id);
                if (!s.groups().getOrDefault(id, List.of()).isEmpty() && !aggregator.completesWhenStopStarts()) {
                    notCompleted.add(aggregator);
                }
            }
            change.event(new Event.Stop(program.input().noun(), notCompleted));
            for (int id : program.aggregators()) {
                if (program.aggregator(id).completesWhenStopStarts()) {
                    change.completeGroup(id, program.aggregator(id), "stop");
                }
            }
        }
        if (s.stopping() && !s.drained() && waitIsOver(s) && completesWhenWaitEnds(s)) {
            Change change = next.branch();
            change.drained = true;
            change.event(new Event.WaitEnded());
            for (int id : program.aggregators()) {
                if (program.aggregator(id).completesWhenWaitEnds()) {
                    change.completeGroup(id, program.aggregator(id), "wait");
                }
            }
        }
        if (s.stopping()) {
            next.branch().down(exits(s) ? Down.Kind.EXIT : Down.Kind.TIMEOUT);
        }
        if (!s.up()) {
            Change change = next.branch();
            change.up = true;
            change.event(new Event.Restart());
        }
    }

    /**
     * Whether the wait of the stop is over: no exchange in flight that the stop waits for, no request in a queue, and
     * no group that an aggregator with completeAllOnStop and an interval or timeout completion still holds.
     */
    private boolean waitIsOver(State s) {
        if (s.exchanges().stream().anyMatch(this::waitedFor) || !s.queues().isEmpty()) {
            return false;
        }
        for (int id : program.aggregators()) {
            if (program.aggregator(id).stopWaitsForGroups() && !s.groups().getOrDefault(id, List.of()).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private boolean completesWhenWaitEnds(State s) {
        return program.aggregators().stream().anyMatch(id -> program.aggregator(id).completesWhenWaitEnds()
                && !s.groups().getOrDefault(id, List.of()).isEmpty());
    }

    /**
     * Whether the stop ends with the JVM exiting before the timeout: the wait is over and the aggregators have nothing
     * to complete then, or, once they did, no exchange that the stop waits for is in flight and no queued request
     * carries a group of an aggregator that waits for the completion of the groups it completed
     * ({@code doForceCompletionOnStop}).
     */
    private boolean exits(State s) {
        if (!s.drained()) {
            return waitIsOver(s) && !completesWhenWaitEnds(s);
        }
        return s.exchanges().stream().noneMatch(this::waitedFor) && s.queues().values().stream().flatMap(List::stream)
                .flatMap(r -> r.completions().stream())
                .noneMatch(c -> program.owner(c) instanceof AggregatorModel a && a.completesWhenStopStarts());
    }

    /**
     * Whether the stop waits for the exchange. {@code DefaultShutdownStrategy} counts the exchanges in flight per
     * route, which only the advice of the route adds to, so it does not count the exchange of a completed group on the
     * thread of an aggregator. That one is waited for only by an aggregator with {@code completeAllOnStop} or
     * {@code forceCompletionOnStop}, whose {@code doForceCompletionOnStop} waits for the groups in progress; otherwise
     * the stop of the aggregator ends its thread ({@code shutdownNow}).
     */
    private boolean waitedFor(Exchange x) {
        AggregatorModel aggregator = program.aggregatorOf(x.thread());
        return aggregator == null || aggregator.completesWhenStopStarts();
    }
}
