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
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.camel.dsl.jbang.verify.State.Completion;
import org.apache.camel.dsl.jbang.verify.State.Exchange;

/**
 * The model of the aggregate EIP and its repository, from {@code AggregateProcessor} on main (4.25.0).
 * <ul>
 * <li><b>in</b>: the exchange that reaches the aggregator puts its message in the group, and goes on after the end of
 * the block: the steps of the block run only for a completed group. The model has one group per aggregator: every
 * message is taken to have the same correlation key, which is printed on the Assumed line unless the correlation
 * expression is a constant.</li>
 * <li><b>out</b>: a completed group is a new exchange, which carries the messages of the group through the block. It
 * runs on the single thread of the aggregator ({@code AggregateReifier} creates a single thread executor when
 * {@code parallelProcessing} is off), one group after the other, so a completed group waits in the memory of that
 * executor until its turn ({@code onSubmitCompletion}).</li>
 * <li><b>ack</b>: the group is completed by {@code completionSize} or a {@code completionPredicate}, when the message
 * that completes it is aggregated (in {@code doAggregation}), or by {@code completionInterval} and
 * {@code completionTimeout}, which may fire at any moment, as time is not modelled. A predicate is decided only for
 * {@code ${body} contains 'X'} and {@code ${body} == 'X'} with {@code eagerCheckCompletion=true}, which checks the
 * message that comes in; any other predicate may be true after any message, which the Assumed line says. A persistent
 * repository that recovers ({@code RecoverableAggregationRepository} with {@code useRecovery=true}) keeps a completed
 * group until the exchange of the group completes, and confirms it then ({@code AggregateOnCompletion}); a group whose
 * exchange failed, or was lost in a crash, is sent again by the recover task, at any moment, in one scan of all such
 * groups. A group that its first message completes (with {@code completionSize=1}, or a predicate that is true for it)
 * was never stored, so the repository has nothing to recover: {@code doOnCompletion} marks it {@code NOT_STORED}, and a
 * crash while its exchange is in flight loses it as with a repository in memory.</li>
 * <li><b>drops</b>: with {@code discardOnCompletionTimeout} a group that times out is dropped on purpose.</li>
 * <li><b>crash and stop</b>: a crash empties a repository in memory ({@code MemoryAggregationRepository}, which is also
 * what the aggregator creates without a repository), and the completed groups that wait on the thread of the
 * aggregator. A graceful stop of the application completes the groups held when it starts, with
 * {@code completeAllOnStop} or {@code forceCompletionOnStop} ({@code prepareShutdown}); the interval does not fire
 * during the stop unless {@code completeAllOnStop} is set ({@code AggregationIntervalTask}). With
 * {@code completeAllOnStop} and an interval or timeout completion, the stop waits until the groups are completed
 * ({@code getPendingExchangesSize}). The groups that form during the wait are completed when the wait ends, before the
 * deferred consumers stop, with {@code forceCompletionOnStop}, or with {@code completeAllOnStop} without an interval or
 * timeout completion (CAMEL-28287); a seda consumer has stopped taking from its queue by then. When the stop runs out
 * of time it is forced, and the aggregator completes nothing more. Then the stop of the application empties a
 * repository in memory ({@code MemoryAggregationRepository.doStop}). A stop of the route alone is not modelled: the
 * environment stops the whole application.</li>
 * <li><b>restart</b>: a persistent repository keeps its groups, and the recover task sends again the completed groups
 * it has not confirmed.</li>
 * </ul>
 * The options that change this and are not in the model are limitation rules. The aggregation strategy is a bean the
 * model does not see: it is taken not to pre-complete ({@code canPreComplete()} false), which the Assumed line says.
 * Its conformance tests are {@code AggregatorConformanceTest}, {@code AggregatorCrashConformanceTest},
 * {@code AggregatorRecoverConformanceTest} (a group that its first message completes is not stored, and the recovery
 * after a failed send) and {@code AggregatorStopConformanceTest} (what a stop waits for) in the camel-core tests.
 */
public final class AggregatorModel extends Step {

    private static final List<String> NOT_MODELLED = List.of(
            "parallelProcessing", "executorService", "completionFromBatchConsumer", "completionOnNewCorrelationGroup",
            "closeCorrelationKeyOnCompletion", "completionSizeExpression", "completionTimeoutExpression",
            "discardOnAggregationFailure", "aggregateController", "optimisticLocking");
    private static final Pattern DECIDED = Pattern.compile("\\$\\{body} (contains|==) '([^']*)'");

    private final String correlation;
    private final Repository repository;
    private final boolean recovery;
    private final Options options;
    private final List<Step> block;

    /**
     * An aggregator on the default repository, which keeps its groups in memory.
     *
     * @param correlation the correlation expression, such as {@code constant(true)}
     * @param block       the steps up to its end, which a completed group runs; without an {@code end()}, the rest of
     *                    the route
     */
    public AggregatorModel(String correlation, Step... block) {
        this(correlation, null, true, Options.NONE, List.of(block));
    }

    private AggregatorModel(String correlation, Repository repository, boolean recovery, Options options,
                            List<Step> block) {
        this.correlation = correlation;
        this.repository = repository;
        this.recovery = recovery;
        this.options = options;
        this.block = block;
    }

    /**
     * This aggregator, with an option of the EIP, such as {@code completionSize=3}.
     */
    public AggregatorModel option(String name, String value) {
        return new AggregatorModel(correlation, repository, recovery, options.with(name, value), block);
    }

    /**
     * This aggregator, with its {@code aggregationRepository}. A persistent one is taken to recover the groups it
     * completed and did not confirm, as the persistent repositories of Camel do by default, unless its class is not a
     * {@code RecoverableAggregationRepository} ({@link Repository#recovers()}). One that may be persistent or in memory
     * ({@link Repository#either()}) is checked both ways by {@link Verifier}.
     */
    public AggregatorModel repository(Repository repository) {
        return new AggregatorModel(correlation, repository, recovery, options, block);
    }

    /**
     * This aggregator, with a persistent repository that does not recover ({@code useRecovery=false}).
     */
    public AggregatorModel withoutRecovery() {
        return new AggregatorModel(correlation, repository, false, options, block);
    }

    private int completionSize() {
        return Objects.requireNonNullElse(options.number("completionSize", 0), 0);
    }

    boolean interval() {
        return Objects.requireNonNullElse(options.duration("completionInterval", 0), 0L) > 0;
    }

    boolean timeout() {
        return Objects.requireNonNullElse(options.duration("completionTimeout", 0), 0L) > 0;
    }

    private String predicate() {
        return options.get("completionPredicate", null);
    }

    private boolean eagerCheckCompletion() {
        return options.bool("eagerCheckCompletion", false);
    }

    boolean completeAllOnStop() {
        return options.bool("completeAllOnStop", false);
    }

    boolean forceCompletionOnStop() {
        return options.bool("forceCompletionOnStop", false);
    }

    private boolean discardOnCompletionTimeout() {
        return options.bool("discardOnCompletionTimeout", false);
    }

    /**
     * Whether the stop completes the groups held when it starts.
     */
    boolean completesWhenStopStarts() {
        return completeAllOnStop() || forceCompletionOnStop();
    }

    /**
     * Whether the stop completes the groups that formed while it waited, once the wait ends.
     */
    boolean completesWhenWaitEnds() {
        return forceCompletionOnStop() || completeAllOnStop() && !interval() && !timeout();
    }

    /**
     * Whether the stop waits for the groups, as completeAllOnStop counts them as in flight while an interval or timeout
     * completion can complete them.
     */
    boolean stopWaitsForGroups() {
        return completeAllOnStop() && (interval() || timeout());
    }

    /**
     * The repository: the one given, else the {@code MemoryAggregationRepository} that the aggregator creates.
     */
    Repository repo() {
        if (repository != null) {
            return repository;
        }
        return Repository.memory("the repository of " + text())
                .assumed("a MemoryAggregationRepository, which the aggregator creates when no aggregationRepository is"
                         + " set and the project binds no KeyValueRepository bean");
    }

    boolean recoverable() {
        return repo().persistent() && recovery && repo().recovers();
    }

    @Override
    public String text() {
        return "aggregate(" + correlation + ")";
    }

    @Override
    String name() {
        return "aggregate";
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
    List<String> limitations() {
        List<String> rules = new ArrayList<>(
                options.unread(List.of("completionSize"), List.of("completionInterval", "completionTimeout")));
        for (String option : NOT_MODELLED) {
            if (options.on(option)) {
                rules.add(option + ": not in the aggregator model, which completes a group on a single thread, by size,"
                          + " predicate, interval or timeout");
            }
        }
        rules.addAll(options.unreadFlags(List.of(
                "eagerCheckCompletion", "completeAllOnStop", "forceCompletionOnStop", "discardOnCompletionTimeout")));
        // a completion option the model cannot read, or does not model, has a rule of its own above; the route starts
        boolean completion = completionSize() > 0 || options.number("completionSize", 0) == null || predicate() != null
                || interval() || options.duration("completionInterval", 0) == null
                || timeout() || options.duration("completionTimeout", 0) == null
                || Stream.of("completionFromBatchConsumer", "completionSizeExpression", "completionTimeoutExpression")
                        .anyMatch(options::on);
        if (!completion) {
            rules.add("no completion condition: the route does not start");
        }
        return rules;
    }

    @Override
    List<String> assumptions() {
        List<String> lines = new ArrayList<>();
        if (repo().assumption() != null) {
            lines.add(repo().describe());
        }
        if (recoverable()) {
            lines.add(repo().name() + (repo().either() ? ", when it is persistent," : "")
                      + " recovers the completed groups it has not confirmed (useRecovery=true)");
        } else if (repo().persistent() && !repo().recovers()) {
            lines.add(repo().name() + (repo().either() ? ", when it is persistent," : "")
                      + " does not recover the completed groups it has not confirmed, as its class is not a"
                      + " RecoverableAggregationRepository");
        }
        if (!correlation.startsWith("constant(")) {
            lines.add(text() + ": every message is taken to have the same correlation key, so there is one group");
        }
        lines.add("the aggregation strategy of " + text() + " does not pre-complete");
        if (predicate() != null && decided() == null) {
            lines.add("completionPredicate " + predicate() + " may be true after any message");
        }
        String defaults = Stream.of("completeAllOnStop", "forceCompletionOnStop").filter(o -> !options.isSet(o))
                .map(o -> o + "=false (default)").collect(Collectors.joining(", "));
        if (!defaults.isEmpty()) {
            lines.add("aggregate " + defaults);
        }
        return lines;
    }

    /**
     * The other value of {@code completeAllOnStop}, and the other kind of the repository. A repository that may be
     * either has its two answers checked by {@link Verifier} already, so it has no variant here.
     */
    @Override
    List<Variant> variants() {
        Repository r = repo();
        List<Variant> variants = new ArrayList<>();
        if (!completeAllOnStop()) {
            variants.add(new Variant("completeAllOnStop", option("completeAllOnStop", "true")));
        }
        if (!r.either()) {
            Repository other = new Repository(r.name(), !r.persistent(), null, false, r.recovers());
            variants.add(new Variant(
                    other.persistent() ? "persistent repository" : "memory repository",
                    repository(other)));
        }
        return variants;
    }

    /**
     * The predicate as the model decides it, or null when it may be true after any message.
     */
    private Matcher decided() {
        if (predicate() == null || !eagerCheckCompletion()) {
            return null;
        }
        Matcher m = DECIDED.matcher(predicate());
        return m.matches() ? m : null;
    }

    private boolean completes(VerifyMessage m) {
        Matcher decided = decided();
        return "contains".equals(decided.group(1)) ? m.body().contains(decided.group(2)) : m.body().equals(decided.group(2));
    }

    @Override
    void process(Search.Successors next, Exchange x) {
        if (x.origin() == x.pc()) {
            // the exchange of a completed group: the thread of the aggregator takes it and runs the block
            Change change = next.branch();
            change.event(new Event.GroupTaken(next.message(x), this));
            change.advance();
            return;
        }
        VerifyMessage m = next.message(x);
        boolean bySize = completionSize() > 0 && next.group(x).size() + x.units().size() >= completionSize();
        if (predicate() == null || decided() != null) {
            aggregate(next, m, bySize ? "size" : predicate() != null && completes(m) ? "predicate" : null);
        } else {
            aggregate(next, m, "predicate");
            aggregate(next, m, bySize ? "size" : null);
        }
    }

    private void aggregate(Search.Successors next, VerifyMessage m, String by) {
        Change change = next.branch();
        change.event(new Event.Aggregated(m, this));
        change.aggregate(this);
        if (by != null) {
            change.completeGroup(this, by);
        }
        change.skipBlock();
    }

    /**
     * The completions by time: the interval, and the timeout, which may fire at any moment while the group is not
     * empty.
     */
    void completeByTime(Search.Successors next, State s, int id) {
        if (interval() && (!s.stopping() || completeAllOnStop())) {
            next.branch().completeGroup(id, this, "interval");
        }
        if (timeout()) {
            Change change = next.branch();
            if (discardOnCompletionTimeout()) {
                change.discardGroup(id, this);
            } else {
                change.completeGroup(id, this, "timeout");
            }
        }
    }

    @Override
    boolean acts(Completion completion, boolean failed) {
        // a recoverable repository confirms the group when its exchange completes; when it fails, the group stays in
        // the repository, and the recover task sends it again; a group that was not stored has no key to confirm
        return !failed && recoverable() && completion.key() != null;
    }

    @Override
    void complete(Change change, Exchange x, Completion completion) {
        change.confirm(completion);
    }

    @Override
    void crash(Change change) {
        if (!repo().persistent()) {
            change.loseGroup(this);
        }
    }
}
