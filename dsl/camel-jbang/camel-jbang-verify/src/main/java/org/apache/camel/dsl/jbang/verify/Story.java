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

import org.apache.camel.dsl.jbang.verify.Event.Down;
import org.apache.camel.dsl.jbang.verify.Search.Run;
import org.apache.camel.dsl.jbang.verify.State.Drop;
import org.apache.camel.dsl.jbang.verify.State.DropKey;

/**
 * Tells a run that breaks a property as a short story: a sentence per event, filled in with the names of the run.
 * <p>
 * A numbered line starts at each read of a file and at each crash, stop or restart, so a line tells what one message
 * did between two of them. A file read again after a restart stays on the line of the restart, and what it does next
 * starts a new line. Some words depend on how the run ends: whether the call of the message that stored a key ever
 * happened, and whether a skip was an intended drop.
 */
final class Story {

    static final int WIDTH = 118;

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
                        storedAt.put(k.pc() + "/" + k.key(), i);
                        String note = k.eager() && causesLoss(run.last(), k) ? " (eager=true)" : "";
                        line.add("Key " + k.key() + " is stored" + note + ".");
                    }
                    case Event.KeyNotStored k -> line.add("Key " + k.key() + " is not stored yet (eager=false).");
                    case Event.Duplicate d -> {
                        Integer at = storedAt.get(d.pc() + "/" + d.key());
                        String when = at != null && at < lastDownAt ? " before the " + word(lastDown, false) : "";
                        line.add("Key " + d.key() + " is stored already, by " + d.storer() + when + skip(run.last(), d));
                    }
                    case Event.KeyRemoved k -> line.add("Key " + k.key() + " is removed (removeOnFailure=true).");
                    case Event.Done d -> line.add(d.step().done(d.m()) + ".");
                    case Event.CallFailed f -> line.add(capitalize(f.step().failed(f.m())) + ".");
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
                    case Down d -> {
                        line.add(down(d));
                        lastDown = d;
                        lastDownAt = i;
                    }
                    case Event.Stop st -> line.add("The application is stopped gracefully, and no new file is read.");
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
        lines.addAll(wrap(ending(run, property), "  ", "  "));
        return lines;
    }

    /**
     * Why the run breaks the property, in a few words that start in lower case.
     */
    String explain(Run run, Property property) {
        VerifyMessage m = run.violation().message();
        RemoteSend effect = run.violation().effect();
        if (property == Property.NO_LOSS) {
            String where = "skipped by its consumer";
            for (List<Event> events : run.steps()) {
                for (Event event : events) {
                    if (event instanceof Event.Moved mv && mv.m().equals(m)) {
                        where = mv.to() == null ? "deleted" : "moved to " + mv.to();
                    }
                }
            }
            return "a file can be " + where + " before " + (effect != null ? effect.gets() : "it reaches the end of its route");
        }
        Down down = null;
        Down beforeSecond = null;
        for (List<Event> events : run.steps()) {
            for (Event event : events) {
                if (event instanceof Down d) {
                    down = d;
                } else if (event instanceof Event.Done d && d.step() == effect && d.m().equals(m)) {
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
        Event.InFlight inFlight = beforeSecond.inFlight();
        boolean keyPending = inFlight != null && inFlight.m().equals(m) && inFlight.keyPending();
        String until = keyPending ? "the key is stored" : "the exchange completes";
        return word + " after the call and before " + until + " " + effect.twice();
    }

    private String skip(State last, Event.Duplicate d) {
        if (!d.skipped()) {
            return ": " + d.m().name() + " goes on through the block as a duplicate (skipDuplicate=false).";
        }
        boolean produced = outcome.produced(last, d.storer(), d.pc());
        String whose = hasCall(d.pc())
                ? ", whose call" + (produced ? " happened" : " never happened")
                : (produced ? ", whose block ran" : ", whose block never ran");
        boolean intended = outcome.intended(last, d.m().name(), d.pc());
        return whose + ": " + d.m().name() + " is skipped as a duplicate" + (intended ? " (an intended drop)" : "") + ".";
    }

    /**
     * Whether the key that this eager store put in the repository later made a skip that was not an intended drop.
     */
    private boolean causesLoss(State last, Event.KeyStored k) {
        for (Map.Entry<DropKey, Drop> e : last.drops().entrySet()) {
            Drop drop = e.getValue();
            if (e.getKey().step() == k.pc() && drop.key().equals(k.key()) && drop.storer().equals(k.m().name())
                    && !outcome.intended(last, e.getKey().message(), k.pc())) {
                return true;
            }
        }
        return false;
    }

    private boolean hasCall(int enter) {
        for (int pc = enter + 1; pc < program.instr(enter).end(); pc++) {
            if (program.instr(pc).step() instanceof RemoteSend) {
                return true;
            }
        }
        return false;
    }

    private String ending(Run run, Property property) {
        VerifyMessage m = run.violation().message();
        RemoteSend effect = run.violation().effect();
        if (property == Property.NO_DUPLICATE_EFFECT) {
            return "So " + m.name() + " " + effect.twice() + ".";
        }
        boolean failed = run.steps().stream().flatMap(List::stream)
                .anyMatch(e -> e instanceof Event.CallFailed f && f.m().equals(m));
        String missed = effect != null
                ? effect.missed(m)
                : m.name() + " never reached the end of the route";
        String skipped = run.last().inbox().contains(m.name())
                ? m.name() + " stays in the inbox, and the consumer skips it, as its name is stored already. " : "";
        return skipped + missed + ", and no step meant to drop it."
               + (failed ? " Its failure was logged." : " No error was logged.");
    }

    private static String down(Down d) {
        StringBuilder sb = new StringBuilder(switch (d.kind()) {
            case CRASH -> "The JVM crashes";
            case TIMEOUT -> "The shutdown timeout runs out and the JVM exits";
            case EXIT -> "The exchange in flight is done and the JVM exits";
        });
        if (d.inFlight() != null && d.inFlight().next() != null) {
            sb.append(" before ").append(d.inFlight().next().before());
        }
        sb.append('.');
        if (d.inFlight() != null) {
            sb.append(' ').append(d.inFlight().m().name()).append(" stays in the inbox.");
        }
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
            case Event.Restart r -> Kind.RESTART;
            default -> Kind.STEP;
        };
    }

    static String capitalize(String text) {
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
