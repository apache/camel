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

import java.util.List;

import org.apache.camel.dsl.jbang.verify.Result.Verdict;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The steps of the aggregator model: the group and its completions, the single thread that sends the completed groups,
 * the stop options, a crash with a repository in memory or a persistent one that recovers, and its limitation rules.
 */
class AggregatorModelTest {

    private static final RemoteSend API = new RemoteSend("http:api").label("the API");
    private static final VerifyMessage F1 = new VerifyMessage("f1", "A");
    private static final VerifyMessage F2 = new VerifyMessage("f2", "B");
    private static final Bounds TWO = Bounds.of(F1, F2).withCrashes(0).withFailedCalls(0);

    private static AggregatorModel aggregator() {
        return new AggregatorModel("constant(true)", API);
    }

    private static Walk walk(AggregatorModel aggregator, Bounds bounds) {
        return new Walk(VerifyRoute.of(new FileConsumerModel("in"), aggregator), bounds);
    }

    @Test
    void theFileCompletesWhenItsMessageIsInTheGroup() {
        Walk walk = walk(aggregator().option("completionSize", "2"), TWO).take(Event.Read.class)
                .take(Event.Aggregated.class);

        assertThat(walk.state.groups()).containsValue(List.of("f1"));
        assertThat(walk.next()).first().isEqualTo("Moved");
    }

    @Test
    void completesBySizeAndSendsTheGroupOnItsOwnThread() {
        Walk walk = walk(aggregator().option("completionSize", "2"), TWO).take(Event.Read.class)
                .take(Event.Aggregated.class).take(Event.Moved.class).take(Event.Read.class)
                .take(Event.Aggregated.class);

        assertThat(walk.events).extracting(e -> e.getClass().getSimpleName())
                .containsExactly("Aggregated", "GroupCompleted");
        assertThat(walk.state.groups()).isEmpty();
        // the file exchange and the exchange of the group are in flight, each on its own thread
        assertThat(walk.state.exchanges()).hasSize(2);
        assertThat(walk.state.exchanges()).extracting(State.Exchange::units)
                .contains(List.of("f1", "f2"));
    }

    @Test
    void completesByAPredicateItDecides() {
        AggregatorModel aggregator = aggregator().option("eagerCheckCompletion", "true")
                .option("completionPredicate", "${body} contains 'B'");
        Walk walk = walk(aggregator, TWO).take(Event.Read.class).take(Event.Aggregated.class);
        assertThat(walk.events).hasSize(1);

        walk.take(Event.Moved.class).take(Event.Read.class).take(Event.Aggregated.class);

        assertThat(walk.events).last().isInstanceOfSatisfying(Event.GroupCompleted.class,
                g -> assertThat(g.by()).isEqualTo("predicate"));
        assertThat(aggregator.assumptions()).noneMatch(a -> a.startsWith("completionPredicate"));
    }

    @Test
    void triesBothAnswersOfAPredicateItDoesNotDecide() {
        AggregatorModel aggregator = aggregator().option("completionPredicate", "${body.size} > 10");
        Walk walk = walk(aggregator, TWO).take(Event.Read.class);

        assertThat(walk.next()).containsExactly("Aggregated", "Aggregated");
        assertThat(aggregator.assumptions()).contains("completionPredicate ${body.size} > 10 may be true after any message");
    }

    @Test
    void theIntervalMayCompleteTheGroupAtAnyMomentButNotDuringAStopWithoutCompleteAllOnStop() {
        Walk walk = walk(aggregator().option("completionInterval", "5000"), TWO.withStops(1)).take(Event.Read.class)
                .take(Event.Aggregated.class);
        assertThat(walk.next()).contains("GroupCompleted");

        walk.take(Event.Moved.class).take(Event.Stop.class);

        assertThat(walk.next()).containsExactly("Down");
        walk.take(Event.Down.class);
        assertThat(walk.state.lost()).singleElement().extracting(State.Lost::units).isEqualTo(List.of("f1"));
    }

    @Test
    void theTimeoutMayDiscardTheGroupOnPurpose() {
        AggregatorModel aggregator = aggregator().option("completionTimeout", "1000")
                .option("discardOnCompletionTimeout", "true");

        Result result = Verifier.check(VerifyRoute.of(new FileConsumerModel("in"), aggregator), TWO);

        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
        assertThat(result.verdict(Property.GROUP_COMPLETES)).isEqualTo(Verdict.OK);
    }

    @Test
    void completeAllOnStopCompletesTheGroupWhenTheStopStartsAndWaitsForTheInterval() {
        AggregatorModel aggregator = aggregator().option("completionInterval", "5000")
                .option("completeAllOnStop", "true");
        Walk walk = walk(aggregator, TWO.withStops(1)).take(Event.Read.class).take(Event.Aggregated.class)
                .take(Event.Moved.class).take(Event.Stop.class);

        assertThat(walk.events).extracting(e -> e.getClass().getSimpleName()).containsExactly("Stop", "GroupCompleted");
        assertThat(walk.state.groups()).isEmpty();
        // the stop waits for the exchange of the group, and with an interval for any group it holds
        assertThat(walk.next()).containsExactly("Done", "Down");
        walk.take(Event.Done.class);
        assertThat(walk.next()).containsExactly("Down");
        walk.take(Event.Down.class);
        assertThat(walk.events).singleElement().isInstanceOfSatisfying(Event.Down.class,
                d -> assertThat(d.kind()).isEqualTo(Event.Down.Kind.EXIT));
    }

    @Test
    void forceCompletionOnStopCompletesAGroupFormedDuringTheWait() {
        AggregatorModel aggregator = aggregator().option("completionSize", "5").option("forceCompletionOnStop", "true");
        Walk walk = walk(aggregator, TWO.withStops(1)).take(Event.Read.class).take(Event.Stop.class)
                .take(Event.Aggregated.class).take(Event.Moved.class);

        assertThat(walk.next()).containsExactly("WaitEnded", "Down");
        walk.take(Event.WaitEnded.class);

        assertThat(walk.events).extracting(e -> e.getClass().getSimpleName())
                .containsExactly("WaitEnded", "GroupCompleted");
    }

    @Test
    void aGroupCompletedAfterTheWaitIsNotTakenFromASedaQueueSoTheStopTimesOut() {
        VerifyIntegration routes = VerifyIntegration.of(
                VerifyRoute.of(new FileConsumerModel("in"),
                        new AggregatorModel("constant(true)", new SedaProducerModel("out"))
                                .option("completionSize", "5").option("forceCompletionOnStop", "true")),
                VerifyRoute.of(new SedaConsumerModel("out"), API));
        Walk walk = new Walk(routes, TWO.withStops(1)).take(Event.Read.class).take(Event.Stop.class)
                .take(Event.Aggregated.class).take(Event.Moved.class).take(Event.WaitEnded.class)
                .take(Event.Queued.class);

        // the seda consumer takes nothing after the wait, and the aggregator waits for the group it completed
        assertThat(walk.state.queues()).containsKey("out");
        assertThat(walk.next()).containsExactly("Down");
        walk.take(Event.Down.class);
        assertThat(walk.events).singleElement().isInstanceOfSatisfying(Event.Down.class,
                d -> assertThat(d.kind()).isEqualTo(Event.Down.Kind.TIMEOUT));
    }

    @Test
    void aCrashDropsAGroupInMemoryButNotInAPersistentRepository() {
        AggregatorModel memory = aggregator().option("completionSize", "2");
        Walk walk = walk(memory, TWO.withCrashes(1)).take(Event.Read.class).take(Event.Aggregated.class)
                .take(Event.Moved.class).take(Event.Down.class);
        assertThat(walk.state.groups()).isEmpty();
        assertThat(walk.state.lost()).hasSize(1);

        AggregatorModel persistent = memory.repository(Repository.persistent("groups"));
        walk = walk(persistent, TWO.withCrashes(1)).take(Event.Read.class).take(Event.Aggregated.class)
                .take(Event.Moved.class).take(Event.Down.class);
        assertThat(walk.state.groups()).containsValue(List.of("f1"));
        assertThat(walk.state.lost()).isEmpty();
    }

    @Test
    void aRecoverableRepositorySendsAgainAGroupLostInFlight() {
        AggregatorModel aggregator = aggregator().option("completionSize", "2")
                .repository(Repository.persistent("groups"));
        Bounds bounds = TWO.withCrashes(1);
        Walk walk = walk(aggregator, bounds).take(Event.Read.class).take(Event.Aggregated.class)
                .take(Event.Moved.class).take(Event.Read.class).take(Event.Aggregated.class);
        assertThat(walk.state.completed()).containsValue(List.of("f1+f2"));
        // while the exchange of the group is in flight, the recover task leaves the group alone
        assertThat(walk.next()).doesNotContain("GroupRecovered");

        walk.take(Event.Down.class).take(Event.Restart.class);

        assertThat(walk.next()).contains("GroupRecovered");
        Result result = Verifier.check(VerifyRoute.of(new FileConsumerModel("in"), aggregator), bounds);
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
        assertThat(result.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.FAILED);
        assertThat(aggregator.withoutRecovery().assumptions()).noneMatch(a -> a.contains("recovers"));
    }

    @Test
    void aGroupThatItsFirstMessageCompletesIsNotStoredSoACrashLosesIt() {
        AggregatorModel aggregator = aggregator().option("completionSize", "1")
                .repository(Repository.persistent("groups"));
        Walk walk = walk(aggregator, Bounds.of(F1).withFailedCalls(0)).take(Event.Read.class)
                .take(Event.Aggregated.class);
        // doOnCompletion marks the group NOT_STORED, so the repository has nothing to recover
        assertThat(walk.state.completed()).isEmpty();

        walk.take(Event.Moved.class).take(Event.Down.class).take(Event.Restart.class);
        assertThat(walk.next()).isEmpty();

        Result result = Verifier.check(VerifyRoute.of(new FileConsumerModel("in"), aggregator),
                Bounds.of(F1).withFailedCalls(0));
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        // an undecided predicate may complete the group with its first message too
        AggregatorModel predicate = aggregator().option("completionPredicate", "${body.size} > 10")
                .repository(Repository.persistent("groups"));
        assertThat(Verifier.check(VerifyRoute.of(new FileConsumerModel("in"), predicate), TWO.withCrashes(1))
                .verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
    }

    @Test
    void reportsGroupCompletesWhenARouteAggregates() {
        Result result = Verifier.check(VerifyRoute.of(new FileConsumerModel("in"),
                aggregator().option("completionInterval", "5000")), TWO.withCrashes(1));

        assertThat(result.properties()).containsExactly(Property.NO_LOSS, Property.NO_DUPLICATE_EFFECT,
                Property.GROUP_COMPLETES);
        assertThat(result.verdict(Property.GROUP_COMPLETES)).isEqualTo(Verdict.FAILED);
        assertThat(result.story(Property.GROUP_COMPLETES)).last().asString()
                .isEqualTo("  So the group of f1 was dropped before it was completed.");
    }

    @Test
    void assumesTheRepositoryItCreatesAndOneGroup() {
        AggregatorModel aggregator = new AggregatorModel("${header.id}", API).option("completionSize", "2");

        assertThat(aggregator.assumptions()).containsExactly(
                "the repository of aggregate(${header.id}) is in memory (a MemoryAggregationRepository, which the"
                                                             + " aggregator creates when no aggregationRepository is set and the project binds no"
                                                             + " KeyValueRepository bean)",
                "aggregate(${header.id}): every message is taken to have the same correlation key, so there is one group",
                "aggregate completeAllOnStop=false (default), forceCompletionOnStop=false (default)");
        assertThat(aggregator.variants()).extracting(Step.Variant::label)
                .containsExactly("completeAllOnStop", "persistent repository");
    }

    @Test
    void readsItsDurationsAsCamelDoes() {
        assertThat(aggregator().option("completionInterval", "5s").interval()).isTrue();
        assertThat(aggregator().option("completionTimeout", "1m30s").timeout()).isTrue();
        assertThat(aggregator().option("completionInterval", "0").interval()).isFalse();
        assertThat(aggregator().option("completionInterval", "{{interval}}").limitations()).containsExactly(
                "completionInterval={{interval}}: not a duration the model can read, such as a property placeholder it"
                                                                                                            + " does not resolve",
                "no completion condition: the route does not start");
        assertThat(aggregator().option("completionSize", "{{size}}").limitations()).first().asString()
                .startsWith("completionSize={{size}}: not a number the model can read");
    }

    @Test
    void hasLimitationRules() {
        assertThat(aggregator().option("completionSize", "2").option("parallelProcessing", "true").limitations())
                .singleElement().asString().startsWith("parallelProcessing: not in the aggregator model");
        // optimistic locking matters only when two threads or instances update one group
        assertThat(aggregator().option("completionSize", "2").option("optimisticLocking", "true").limitations())
                .singleElement().asString().startsWith("optimisticLocking: not in the aggregator model");
        assertThat(aggregator().limitations()).containsExactly("no completion condition: the route does not start");
        Result result = Verifier.check(VerifyRoute.of(new FileConsumerModel("in"),
                aggregator().option("completionSize", "2").option("closeCorrelationKeyOnCompletion", "10")), TWO);
        assertThat(result.verdict(Property.GROUP_COMPLETES)).isEqualTo(Verdict.NOT_CHECKED);
    }
}
