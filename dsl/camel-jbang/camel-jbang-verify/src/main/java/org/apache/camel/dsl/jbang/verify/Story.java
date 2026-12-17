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
import java.util.regex.Pattern;

import org.apache.camel.dsl.jbang.verify.Event.Down;
import org.apache.camel.dsl.jbang.verify.Search.Run;
import org.apache.camel.dsl.jbang.verify.State.Drop;
import org.apache.camel.dsl.jbang.verify.State.DropKey;
import org.apache.camel.dsl.jbang.verify.State.Exchange;

/**
 * Tells a run that breaks a property as a short story: a sentence per event, filled in with the names of the run.
 * <p>
 * A numbered line starts at each read of a message, at each crash, stop or restart, and at each step that time triggers
 * (a completion interval or timeout, the timeout of a wait, the recover task), so a line tells what one message did
 * between two of them. A file read again after a restart stays on the line of the restart, and what it does next starts
 * a new line. Some words depend on how the run ends: whether the call of the message that stored a key ever happened,
 * and whether a skip was an intended drop.
 */
final class Story {

    static final int WIDTH = 118;

    /** An endpoint URI at the start of a text: a scheme of letters, digits and dashes, and a colon. */
    private static final Pattern URI_FIRST = Pattern.compile("[a-z][a-z0-9+.-]*:[^ ]");

    private enum Kind {
        READ,
        ENVIRONMENT,
        RESTART,
        STEP
    }

    private final Program program;
    private final Outcome outcome;

    Story(Program program) {
        this.program = program;
        this.outcome = new Outcome(program);
    }

    /**
     * The numbered lines of the run, and a last line that says what breaks.
     */
    List<String> lines(Run run, Property property) {
        List<String> lines = numbered(run);
        lines.addAll(wrap(ending(run, property), "  ", "  "));
        return lines;
    }

    private List<String> numbered(Run run) {
        List<List<String>> groups = new ArrayList<>();
        Set<String> read = new HashSet<>();
        Map<String, Integer> storedAt = new HashMap<>();
        Down lastDown = null;
        int lastDownAt = -1;
        Kind previous = null;
        boolean closeNext = false;
        Event before = null;
        for (int i = 0; i < run.steps().size(); i++) {
            List<Event> events = run.steps().get(i);
            if (events.isEmpty()) {
                continue;
            }
            Kind kind = kind(events.get(0));
            if (groups.isEmpty() || closeNext || kind == Kind.ENVIRONMENT || kind == Kind.RESTART
                    || kind == Kind.READ && previous != Kind.RESTART) {
                groups.add(new ArrayList<>());
                before = null;
            }
            closeNext = kind == Kind.READ && previous == Kind.RESTART;
            previous = kind;
            List<String> line = groups.get(groups.size() - 1);
            for (Event event : events) {
                switch (event) {
                    case Event.Read r -> {
                        boolean again = !read.add(r.m().name());
                        line.add(r.m().name() + (again ? " is read again." : " (body " + r.m().body() + ") is read."));
                    }
                    case Event.NameStored n ->
                        line.add("The path of " + n.m().name() + " is stored in " + n.repository() + ".");
                    case Event.NameRemoved n ->
                        line.add("The path of " + n.m().name() + " is removed from " + n.repository() + ".");
                    case Event.KeyStored k -> {
                        storedAt.put(k.step() + "/" + k.key(), i);
                        String note = k.eager() && causesLoss(run.last(), k) ? " (eager=true)" : "";
                        line.add("Key " + k.key() + " is stored" + note + ".");
                    }
                    case Event.KeyNotStored k -> line.add("Key " + k.key() + " is not stored yet (eager=false).");
                    case Event.Duplicate d -> {
                        Integer at = storedAt.get(d.step() + "/" + d.key());
                        String when = at != null && at < lastDownAt ? " before the " + word(lastDown, false) : "";
                        line.add("Key " + d.key() + " is stored already, by " + d.storer() + when + skip(run.last(), d));
                    }
                    case Event.KeyRemoved k -> line.add("Key " + k.key() + " is removed (removeOnFailure=true).");
                    case Event.Done d -> line.add(d.step().done(d.m()) + ".");
                    case Event.CallFailed f -> line.add(capitalize(f.step().failed(f.m())) + ".");
                    case Event.LostAfterReturn l -> line.add(l.step().lostAfterReturn(l.m()) + ".");
                    case Event.WrittenTwice w -> line.add(w.step().writtenTwice(w.m()) + ".");
                    case Event.Moved mv -> {
                        String where = mv.to() == null ? "deleted" : "moved to " + mv.to();
                        if (before instanceof Event.Duplicate d && d.skipped() && d.m().equals(mv.m())) {
                            String last = line.remove(line.size() - 1);
                            line.add(last.substring(0, last.length() - 1) + " and " + where + ".");
                        } else {
                            line.add(mv.m().name() + " is " + where + ".");
                        }
                    }
                    case Event.Stays st -> line.add(st.m().name() + " stays in the inbox" + st.note() + ".");
                    case Event.Split sp ->
                        line.add(sp.m().name() + " is split into " + sp.parts() + (sp.parts() == 1 ? " record, " : " records, ")
                                 + Program.names(parts(sp.m())) + ".");
                    case Event.Filtered f ->
                        line.add(f.filter().text() + " is " + f.passes() + " for " + f.m().name()
                                 + (f.passes() ? "." : ", which skips its block."));
                    case Event.Aggregated a -> line.add(a.m().name() + " is added to the group of the aggregator.");
                    case Event.GroupCompleted g -> line.add(completed(g));
                    case Event.GroupDiscarded g ->
                        line.add("The completion timeout drops " + group(g.group()) + " (discardOnCompletionTimeout).");
                    case Event.GroupRecovered g -> line.add("The recover task sends " + group(g.group()) + " again.");
                    case Event.Queued q -> line.add(opening(q.m()) + " is put in the queue of seda:"
                                                    + q.producer().endpoint()
                                                    + (q.waits() ? ", and the sender waits for the reply." : "."));
                    case Event.Taken t -> line.add("A consumer thread of seda:" + t.consumer().endpoint() + " takes "
                                                   + subject(t.m()) + ".");
                    case Event.Replied r -> line.add("The sender of " + subject(r.m()) + " gets "
                                                     + (r.failed() ? "the failure." : "the reply."));
                    case Event.TimedOut t -> line.add((t.outer() ? "The outer wait of " : "The wait of ") + subject(t.m())
                                                      + " for seda:" + t.queue()
                                                      + " runs out after " + t.timeout() + " ms, so it fails"
                                                      + (t.removed() ? ", and its request leaves the queue." : "."));
                    case Event.GroupTaken g ->
                        line.add("The thread of the aggregator takes " + group(g.group()) + ".");
                    case Event.FailedBack f -> line.add("The client of " + f.m().name() + " gets the failure.");
                    case Event.SendFailed f ->
                        line.add("seda:" + f.producer().endpoint() + " fails " + subject(f.m()) + ": " + f.why() + ".");
                    case Event.Discarded d ->
                        line.add("seda:" + d.producer().endpoint() + " drops " + subject(d.m()) + ": " + d.why() + ".");
                    case Event.Purged p -> line.add("The stop purges the queue of seda:" + p.queue() + ", with "
                                                    + Program.names(p.ms().stream().map(VerifyMessage::name).toList())
                                                    + " (purgeWhenStopping).");
                    case Down d -> {
                        line.add(down(d));
                        lastDown = d;
                        lastDownAt = i;
                    }
                    case Event.Stop st -> line.add(stop(st));
                    case Event.WaitEnded w -> line.add("The stop has waited for the exchanges in flight and the queues,"
                                                       + " so the seda consumers take nothing more.");
                    case Event.Restart r -> line.add("The application starts again.");
                }
                before = event;
            }
        }
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < groups.size(); i++) {
            String prefix = "  " + (i + 1) + ". ";
            lines.addAll(wrap(String.join(" ", groups.get(i)), prefix, " ".repeat(prefix.length())));
        }
        return lines;
    }

    /**
     * The numbered lines of a run that comes to a state where only the timeouts of the waits can run, and goes on
     * through them, and a last line that says what the timeouts did.
     */
    List<String> timedOut(Run run) {
        List<String> lines = numbered(run);
        lines.addAll(wrap("So only the timeouts end the waits, as " + waits(run.last(), false) + ".", "  ", "  "));
        return lines;
    }

    /**
     * Why the run breaks the property, in a few words that start in lower case.
     */
    String explain(Run run, Property property) {
        VerifyMessage m = run.violation().message();
        RemoteSend effect = run.violation().effect();
        if (property == Property.NO_LOSS) {
            return explainLoss(run, m, effect);
        }
        if (has(run, Event.WrittenTwice.class, m, effect)) {
            return effect.twiceWhy();
        }
        Event.Done twice = twice(run, m, effect);
        if (twice != null) {
            Down before = downBetweenAdds(run, m, twice);
            String noun = program.input().noun();
            if (before == null) {
                // without a crash or a stop between the two times the message is added to the group, it was read
                // again after its exchange failed, which may be before or after the first add (a wait for seda that
                // times out), and the group kept it, in memory as well
                return "the exchange of a " + noun + " fails and the group keeps "
                       + (m.name().contains("#") ? "a record of it" : "it") + ", so the " + noun
                       + " is read again into the group, and " + effect.label() + " gets it twice in one call";
            }
            return word(before, true) + " after " + (m.name().contains("#") ? "a record of a " : "a ") + noun
                   + " is added to the persistent group and before the exchange of the " + noun + " completes lets the "
                   + noun + " be read again into the group, so " + effect.label() + " gets it twice in one call";
        }
        Down down = null;
        Down beforeSecond = null;
        for (List<Event> events : run.steps()) {
            for (Event event : events) {
                if (event instanceof Down d) {
                    down = d;
                } else if (event instanceof Event.Done d && d.step() == effect && carries(d.m(), m)) {
                    beforeSecond = down;
                }
            }
        }
        if (beforeSecond == null) {
            return "one run " + effect.twice();
        }
        String word = word(beforeSecond, true);
        if (!beforeSecond.cleared().isEmpty()) {
            return "the keys are gone after " + word + ", so " + effect.again(m);
        }
        boolean keyPending = beforeSecond.inFlight().stream().anyMatch(f -> carries(f.m(), m) && f.keyPending());
        String until = keyPending ? "the key is stored" : "the exchange completes";
        return word + " after the call and before " + until + " " + effect.twice();
    }

    private String explainLoss(Run run, VerifyMessage m, RemoteSend effect) {
        if (run.violation().failedBack()) {
            return "the client of a " + program.input().noun() + " can get a failure although "
                   + (effect != null ? effect.label() + " was called" : "its route ran to the end");
        }
        if (has(run, Event.LostAfterReturn.class, m, effect)) {
            return effect.losesWhy();
        }
        String moved = null;
        for (List<Event> events : run.steps()) {
            for (Event event : events) {
                if (event instanceof Event.Moved mv && (mv.m().equals(m) || parts(mv.m()).contains(m.name()))) {
                    moved = mv.to() == null ? "deleted" : "moved to " + mv.to();
                }
            }
        }
        for (List<Event> events : run.steps()) {
            for (Event event : events) {
                if (event instanceof Down d) {
                    String word = word(d, true);
                    String after = moved != null ? " after the file was " + moved : "";
                    if (d.groups().stream().anyMatch(g -> g.ms().contains(m))) {
                        return word + " drops the aggregation group in memory" + after;
                    }
                    if (d.inFlight().stream().anyMatch(f -> carries(f.m(), m) && f.fate().contains("is gone"))
                            || d.queues().stream().anyMatch(q -> q.ms().stream().anyMatch(g -> carries(g, m)))) {
                        return word + " loses what is in flight" + after;
                    }
                }
                if (event instanceof Event.TimedOut t && carries(t.m(), m)) {
                    return "a request can fail when its InOut send to seda:" + t.queue() + " times out";
                }
            }
        }
        String before = " before " + (effect != null ? effect.gets() : "it reaches the end of its route");
        if (moved != null) {
            return "a file can be " + moved + before;
        }
        String noun = program.input().noun();
        return "file".equals(noun) ? "a file can be skipped by its consumer" + before : "a " + noun + " can be lost" + before;
    }

    /**
     * Whether the run has an event of the kind for the remote send that carries the message: a loss after the send
     * returned, or a second write.
     */
    private static boolean has(Run run, Class<? extends Event> kind, VerifyMessage m, RemoteSend effect) {
        return effect != null && run.steps().stream().flatMap(List::stream).anyMatch(e -> kind.isInstance(e)
                && (e instanceof Event.LostAfterReturn l
                        ? l.step() == effect && carries(l.m(), m)
                        : e instanceof Event.WrittenTwice w && w.step() == effect && carries(w.m(), m)));
    }

    /**
     * The call of the effect with a group that holds the message twice, or null: a message read again into a group that
     * survived a crash or a stop.
     */
    private static Event.Done twice(Run run, VerifyMessage m, RemoteSend effect) {
        for (List<Event> events : run.steps()) {
            for (Event event : events) {
                if (event instanceof Event.Done d && d.step() == effect
                        && List.of(d.m().name().split("\\+")).stream().filter(m.name()::equals).count() > 1) {
                    return d;
                }
            }
        }
        return null;
    }

    /**
     * The last crash or stop of the run between the last two times the message is added to a group before the event, or
     * null: a crash before the first of them, after which the group holds the message twice for another reason, is not
     * one. Only the adds to the aggregator whose group the call has count, as the message may go through others.
     */
    private static Down downBetweenAdds(Run run, VerifyMessage m, Event.Done until) {
        AggregatorModel owner = owner(run, until);
        Down between = null;
        Down sinceAdd = null;
        for (List<Event> events : run.steps()) {
            for (Event event : events) {
                if (event == until) {
                    return between;
                }
                if (event instanceof Down d) {
                    sinceAdd = d;
                } else if (event instanceof Event.Aggregated a && a.m().name().equals(m.name())
                        && (owner == null || a.aggregator() == owner)) {
                    between = sinceAdd;
                    sinceAdd = null;
                }
            }
        }
        return between;
    }

    /**
     * The aggregator of the last group completed before the call with the messages of the call, or null.
     */
    private static AggregatorModel owner(Run run, Event.Done call) {
        AggregatorModel owner = null;
        for (List<Event> events : run.steps()) {
            for (Event event : events) {
                if (event == call) {
                    return owner;
                }
                if (event instanceof Event.GroupCompleted g && g.group().name().equals(call.m().name())) {
                    owner = g.aggregator();
                }
            }
        }
        return owner;
    }

    /**
     * Whether what an event names is the message, or a group that holds it.
     */
    private static boolean carries(VerifyMessage what, VerifyMessage m) {
        return what.equals(m) || List.of(what.name().split("\\+")).contains(m.name());
    }

    private List<String> parts(VerifyMessage m) {
        List<String> names = new ArrayList<>();
        for (int i = 1; i <= m.parts(); i++) {
            names.add(m.part(i).name());
        }
        return names;
    }

    private String skip(State last, Event.Duplicate d) {
        if (!d.skipped()) {
            return ": " + d.m().name() + " goes on through the block as a duplicate (skipDuplicate=false).";
        }
        boolean produced = outcome.produced(last, d.storer(), d.step());
        String whose = outcome.hasCall(d.step())
                ? ", whose call" + (produced ? " happened" : " never happened")
                : (produced ? ", whose block ran" : ", whose block never ran");
        boolean intended = outcome.intended(last, d.m().name(), d.step());
        return whose + ": " + d.m().name() + " is skipped as a duplicate" + (intended ? " (an intended drop)" : "") + ".";
    }

    /**
     * Whether the key that this eager store put in the repository later made a skip that was not an intended drop.
     */
    private boolean causesLoss(State last, Event.KeyStored k) {
        for (Map.Entry<DropKey, Drop> e : last.drops().entrySet()) {
            Drop drop = e.getValue();
            if (e.getKey().step() == k.step() && k.key().equals(drop.key()) && k.m().name().equals(drop.storer())
                    && !outcome.intended(last, e.getKey().message(), k.step())) {
                return true;
            }
        }
        return false;
    }

    private String ending(Run run, Property property) {
        VerifyMessage m = run.violation().message();
        RemoteSend effect = run.violation().effect();
        return switch (property) {
            case NO_DUPLICATE_EFFECT -> {
                if (has(run, Event.WrittenTwice.class, m, effect)) {
                    yield "So " + effect.hasTwice(m) + ".";
                }
                Event.Done done = twice(run, m, effect);
                yield done != null
                        ? "So " + effect.label() + " gets " + m.name() + " twice, in one call with " + group(done.m())
                          + "."
                        : "So " + m.name() + " " + effect.twice() + ".";
            }
            case GROUP_COMPLETES -> "So " + group(m) + " was dropped before it was completed.";
            case NO_DEADLOCK -> deadlock(run);
            case NO_LOSS -> lossEnding(run, m, effect);
        };
    }

    private String lossEnding(Run run, VerifyMessage m, RemoteSend effect) {
        if (run.violation().failedBack()) {
            return failedBack(run, m, effect);
        }
        boolean failed = run.steps().stream().flatMap(List::stream)
                .anyMatch(e -> e instanceof Event.CallFailed f && carries(f.m(), m)
                        || e instanceof Event.TimedOut t && carries(t.m(), m)
                        || e instanceof Event.SendFailed f && carries(f.m(), m));
        String missed = has(run, Event.LostAfterReturn.class, m, effect)
                ? effect.lostAfter(m)
                : effect != null
                        ? effect.missed(m)
                : run.violation().block() != null
                        ? m.name() + " never reached the end of the block of " + run.violation().block().text()
                : m.name() + " never reached the end of the route";
        String skipped = run.last().inbox().contains(m.name()) && program.input() instanceof FileConsumerModel
                ? m.name() + " stays in the inbox, and the consumer skips it, as its name is stored already. " : "";
        return skipped + missed + ", and no step meant to drop it."
               + (failed ? " Its failure was logged." : " No error was logged.");
    }

    /**
     * The ending of a run in which the client of a message gets its failure although an effect of the message happened,
     * before the failure or after it.
     */
    private String failedBack(Run run, VerifyMessage m, RemoteSend effect) {
        if (effect == null) {
            return "So the client of " + m.name() + " gets the failure although " + m.name()
                   + " reached the end of a route, and cannot tell that it did.";
        }
        boolean before = false;
        boolean back = false;
        for (List<Event> events : run.steps()) {
            for (Event event : events) {
                back |= event instanceof Event.FailedBack f && f.m().equals(m);
                before |= !back && event instanceof Event.Done d && d.step() == effect && carries(d.m(), m);
            }
        }
        String what = before
                ? " gets the failure after " + effect.label() + " was called with " + m.body() + ", so it"
                : " gets the failure, and " + effect.label() + " is called with " + m.body() + " after it, so the client";
        return "So the client of " + m.name() + what + " cannot tell that the call happened.";
    }

    private String deadlock(Run run) {
        String end = run.violation().othersRun()
                ? ". Other steps can still run, but none of them ends that wait."
                : ", and no step can run.";
        return "So " + waits(run.last(), true) + end;
    }

    /**
     * What waits in the state, starting in lower case: a consumer thread that waits for a request in its own queue if
     * there is one, else the first exchange that waits. For ever: among the exchanges that wait for good
     * ({@link Outcome#stuck}), if any, else those that wait without a bound, in a state where no step can run. Until
     * its timeout: among the waits with a timeout, in a state where no step but the timeouts can run, so a wait without
     * a bound is never said to end.
     */
    private String waits(State last, boolean forEver) {
        List<Exchange> stuck = forEver ? outcome.stuck(last) : List.of();
        List<Exchange> candidates = stuck.isEmpty() ? last.exchanges() : stuck;
        List<Exchange> waiting = candidates.stream()
                .filter(x -> x.waitsFor() != null
                        && (forEver ? x.waitsFor().timeout() <= 0 : x.waitsFor().timeout() > 0))
                .toList();
        List<Exchange> queued = waiting.stream().filter(x -> queued(last, x)).toList();
        Exchange x = queued.stream().filter(w -> program.sedaRoute(w.waitsFor().queue()) == w.route()).findFirst()
                .orElse(queued.isEmpty() ? null : queued.get(0));
        if (x == null) {
            for (Exchange b : candidates) {
                SedaProducerModel full = outcome.blocked(last, b);
                if (full != null) {
                    return subject(program.message(b)) + " waits for room in the full queue of seda:" + full.endpoint()
                           + " (blockWhenFull), which no consumer thread takes from";
                }
            }
            if (waiting.isEmpty()) {
                return "nothing waits";
            }
            x = waiting.get(0);
        }
        String how = forEver ? " waits without a timeout for " : " waits for ";
        String queue = "seda:" + x.waitsFor().queue();
        int route = program.sedaRoute(x.waitsFor().queue());
        String who = subject(program.message(x));
        if (!queued(last, x)) {
            return who + how + "its reply from " + queue + ", and the consumer thread that took its request waits as well";
        }
        if (route == x.route()) {
            int threads = program.route(route).threads().size();
            String thread = threads == 1
                    ? "the only consumer thread of " + queue
                    : "one of the " + threads + " consumer threads of " + queue;
            return thread + how + "the reply to " + who + ", which waits in the queue of " + queue
                   + " for a free consumer thread";
        }
        return who + how + "its reply from " + queue + ", which no free consumer thread takes";
    }

    /**
     * Whether the request of the exchange that waits for a reply is still in its queue.
     */
    private static boolean queued(State last, Exchange x) {
        return last.queues().getOrDefault(x.waitsFor().queue(), List.of()).stream()
                .anyMatch(r -> r.replyTo() == x.waitsFor().id());
    }

    private String completed(Event.GroupCompleted g) {
        String what = group(g.group());
        return switch (g.by()) {
            case "size" -> capitalize(what) + " is complete by its completionSize.";
            case "predicate" -> "The completion predicate is true, so " + what + " is completed.";
            case "interval" -> "The completion interval completes " + what + ".";
            case "timeout" -> "The completion timeout completes " + what + ".";
            case "stop" -> "The stop completes " + what + stopOption(g.aggregator()) + ".";
            default -> "Once the wait is over, the stop completes " + what + stopOption(g.aggregator()) + ".";
        };
    }

    private static String stopOption(AggregatorModel aggregator) {
        return aggregator.forceCompletionOnStop() ? " (forceCompletionOnStop)" : " (completeAllOnStop)";
    }

    private static String stop(Event.Stop st) {
        StringBuilder sb = new StringBuilder(
                "The application is stopped gracefully, and no new " + st.noun()
                                             + " is read.");
        if (!st.notCompleted().isEmpty()) {
            sb.append(" The group of the aggregator is not completed, as completeAllOnStop and forceCompletionOnStop"
                      + " are off.");
        }
        return sb.toString();
    }

    /**
     * What an event names, at the start of a sentence: a message as it is, or "The group of" its messages.
     */
    private static String opening(VerifyMessage m) {
        return m.name().contains("+") ? capitalize(m.body()) : m.name();
    }

    /**
     * What an event names: a message, or "the group of" its messages.
     */
    private static String subject(VerifyMessage m) {
        return m.name().contains("+") ? m.body() : m.name();
    }

    private static String group(VerifyMessage m) {
        return m.name().contains("+") ? m.body() : "the group of " + m.name();
    }

    private static String down(Down d) {
        StringBuilder sb = new StringBuilder(switch (d.kind()) {
            case CRASH -> "The JVM crashes";
            case TIMEOUT -> "The shutdown timeout runs out and the JVM exits";
            case EXIT -> d.inFlight().isEmpty()
                    ? "The stop is done waiting and the JVM exits"
                    : "The stop is done waiting, as it does not wait for the thread of the aggregator, and the JVM"
                      + " exits";
        });
        List<Event.InFlight> calls = d.inFlight().stream().filter(f -> f.next() != null).toList();
        if (calls.size() == 1) {
            sb.append(" before ").append(calls.get(0).next().before());
        }
        sb.append('.');
        d.inFlight().forEach(f -> sb.append(' ').append(f.fate()));
        d.queues().forEach(q -> sb.append(" The queue of ").append(q.where()).append(" with ")
                .append(Program.names(q.ms().stream().map(Story::subject).toList())).append(" is gone."));
        d.groups().forEach(g -> sb.append(" The group of ")
                .append(Program.names(g.ms().stream().map(VerifyMessage::name).toList()))
                .append(" in memory is gone."));
        d.cleared().forEach(r -> sb.append(" The keys in ").append(r).append(" are gone."));
        return sb.toString();
    }

    private static String word(Down d, boolean article) {
        return switch (d.kind()) {
            case CRASH -> article ? "a crash" : "crash";
            case TIMEOUT -> article ? "a stop that times out" : "stop";
            case EXIT -> article ? "a graceful stop" : "stop";
        };
    }

    private static Kind kind(Event event) {
        return switch (event) {
            case Event.Read r -> Kind.READ;
            case Down d -> Kind.ENVIRONMENT;
            case Event.Stop s -> Kind.ENVIRONMENT;
            case Event.WaitEnded w -> Kind.ENVIRONMENT;
            case Event.TimedOut t -> Kind.ENVIRONMENT;
            case Event.GroupCompleted g -> Kind.ENVIRONMENT;
            case Event.GroupDiscarded g -> Kind.ENVIRONMENT;
            case Event.GroupRecovered g -> Kind.ENVIRONMENT;
            case Event.Purged p -> Kind.ENVIRONMENT;
            case Event.Restart r -> Kind.RESTART;
            default -> Kind.STEP;
        };
    }

    /**
     * The text with a capital first letter, unless it starts with an endpoint URI ({@code http:api is called}), which
     * keeps its scheme as written.
     */
    static String capitalize(String text) {
        if (URI_FIRST.matcher(text).lookingAt()) {
            return text;
        }
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    /**
     * The text in lines of at most {@link #WIDTH} columns, broken at spaces: the first line starts with {@code first},
     * the others with {@code rest}.
     */
    static List<String> wrap(String text, String first, String rest) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder(first);
        int start = first.length();
        for (String word : text.split(" ")) {
            if (line.length() > start && line.length() + 1 + word.length() > WIDTH) {
                lines.add(line.toString());
                line = new StringBuilder(rest);
                start = rest.length();
            }
            if (line.length() > start) {
                line.append(' ');
            }
            line.append(word);
        }
        lines.add(line.toString());
        return lines;
    }
}
