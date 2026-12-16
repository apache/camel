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
import java.util.Map;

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
    private static final String FAILED_EXCHANGE
            = "the exchange of a file fails while the group keeps it, so the file is read again into the group, and the"
              + " API gets it twice in one call";

    private static AggregatorModel aggregator() {
        return new AggregatorModel("constant(true)", API);
    }

    private static Walk walk(AggregatorModel aggregator, Bounds bounds) {
        return new Walk(VerifyRoute.of(new FileConsumerModel("in"), aggregator), bounds);
    }

    @Test
    void aGroupThatIsLostIsALossAlsoWhenTheEndOfTheRouteStandsForTheEffects() {
        // the exchange that adds f1 to the group goes on to the end of the route; the group exchange stops at the end
        // of the block, which stands for the effects of its messages
        Bounds crash = TWO.withCrashes(1);
        for (Step block : List.of(
                LocalStep.log(), LocalStep.bean("bean:audit"), FilterModel.on("${body} > 10", LocalStep.log()),
                new IdempotentConsumerModel("${body}", Repository.memory("keys"), LocalStep.log()))) {
            AggregatorModel size2 = new AggregatorModel("constant(true)", block).option("completionSize", "2");
            VerifyRoute route = VerifyRoute.of(new FileConsumerModel("in"), size2);
            Result result = Verifier.check(route, crash);

            assertThat(result.verdict(Property.GROUP_COMPLETES)).as(block.text()).isEqualTo(Verdict.FAILED);
            assertThat(result.verdict(Property.NO_LOSS)).as(block.text()).isEqualTo(Verdict.FAILED);
            assertThat(Verifier.check(route, TWO).verdict(Property.NO_LOSS)).as(block.text()).isEqualTo(Verdict.OK);
        }
        AggregatorModel size2 = new AggregatorModel("constant(true)", LocalStep.log()).option("completionSize", "2");
        List<String> story = Verifier.check(VerifyRoute.of(new FileConsumerModel("in"), size2), crash)
                .story(Property.NO_LOSS);
        assertThat(String.join(" ", story).replaceAll(" +", " "))
                .contains("never reached the end of the block of aggregate(constant(true)), and no step meant to"
                          + " drop it");
    }

    @Test
    void aCrashOrAStopCanComeBeforeTheThreadOfTheAggregatorRunsALocalBlock() {
        // the exchange of the group waits for the thread of the aggregator, so its block of local steps has not run
        // yet when the file is moved; a crash, or a stop that does not wait for that thread, loses the group
        for (Step local : List.of(LocalStep.bean("bean:db"), LocalStep.log())) {
            AggregatorModel size2 = new AggregatorModel("constant(true)", local).option("completionSize", "2");
            VerifyRoute split = VerifyRoute.of(new FileConsumerModel("in"), new SplitModel("body()", size2));
            Bounds records = Bounds.of(new VerifyMessage("f1", "A").withParts(2)).withFailedCalls(0);
            AggregatorModel size1 = new AggregatorModel("constant(true)", local).option("completionSize", "1");
            VerifyRoute single = VerifyRoute.of(new FileConsumerModel("in"), size1);
            Bounds one = Bounds.of(F1).withFailedCalls(0);
            List<Bounds> crashOrStop = List.of(
                    records, records.withCrashes(0).withStops(1), one, one.withCrashes(0).withStops(1));
            for (Bounds bounds : crashOrStop) {
                VerifyRoute route = bounds.messages().get(0).parts() > 0 ? split : single;
                String what = local.text() + ", " + bounds.text();
                assertThat(Verifier.check(route, bounds).verdict(Property.NO_LOSS)).as(what).isEqualTo(Verdict.FAILED);
                assertThat(Verifier.check(route, bounds.withCrashes(0).withStops(0)).verdict(Property.NO_LOSS))
                        .isEqualTo(Verdict.OK);
            }
        }
    }

    @Test
    void anAggregatorThatCamelSharesOrThatCountsGroupsIsALimitation() {
        // the steps of a direct route are copied to each call, while Camel has one aggregator with one group
        AggregatorModel shared = new AggregatorModel("constant(true)", API).option("completionSize", "2");
        Program twice = new Program(
                VerifyIntegration.of(
                        VerifyRoute.of(new FileConsumerModel("in"), new DirectCallModel("agg"),
                                new DirectCallModel("agg")),
                        VerifyRoute.of(new DirectConsumerModel("agg"), shared)),
                TWO, Map.of());
        String rule = "aggregate(constant(true)): in a direct route that is called from more than one place, which"
                      + " shares one group in Camel and is not in the model";
        assertThat(twice.limitations()).containsExactly(rule);

        AggregatorModel inner = new AggregatorModel("constant(false)", API).option("completionSize", "2");
        Program nested = new Program(
                VerifyRoute.of(new FileConsumerModel("in"), new AggregatorModel("constant(true)", inner)
                        .option("completionSize", "2")),
                TWO, Map.of());
        rule = "aggregate(constant(false)): an aggregator of completed groups, which counts each group as one exchange,"
               + " is not in the model";
        assertThat(nested.limitations()).containsExactly(rule);
    }

    @Test
    void theRecoverTaskWaitsForTheRestart() {
        // RecoverTask runs only when the CamelContext is started, so a stop does not recover a group
        AggregatorModel persistent = aggregator().option("completionSize", "2")
                .repository(Repository.persistent("groups"));
        Walk walk = walk(persistent, TWO.withStops(1).withFailedCalls(1)).take(Event.Read.class)
                .take(Event.Aggregated.class).take(Event.Moved.class).take(Event.Read.class)
                .take(Event.Aggregated.class).take(Event.GroupTaken.class).take(Event.CallFailed.class);
        assertThat(walk.next()).contains("GroupRecovered");

        walk.take(Event.Stop.class);

        assertThat(walk.next()).doesNotContain("GroupRecovered");
    }

    @Test
    void aStopWaitsForTheThreadOfTheAggregatorOnlyWhenItCompletesTheGroups() {
        // DefaultShutdownStrategy counts the exchanges per route, and the group exchange is not one of them; only
        // doForceCompletionOnStop waits for it (AggregatorStopConformanceTest)
        Bounds stop = Bounds.of(F1).withCrashes(0).withStops(1).withFailedCalls(0);
        AggregatorModel size1 = aggregator().option("completionSize", "1");
        Result result = Verifier.check(VerifyRoute.of(new FileConsumerModel("in"), size1), stop);
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        assertThat(String.join(" ", result.story(Property.NO_LOSS)).replaceAll(" +", " "))
                .contains("The stop is done waiting, as it does not wait for the thread of the aggregator, and the JVM"
                          + " exits before the API call.");

        AggregatorModel waits = size1.option("forceCompletionOnStop", "true");
        assertThat(String.join(" ", Verifier.check(VerifyRoute.of(new FileConsumerModel("in"), waits), stop)
                .story(Property.NO_LOSS))).doesNotContain("does not wait for the thread of the aggregator")
                .contains("shutdown timeout");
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
        // the search takes the hand-over to the aggregator thread alone, as it changes nothing another step reads
        assertThat(walk.next()).containsExactly("GroupTaken");
        walk.take(Event.GroupTaken.class);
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
                .take(Event.GroupTaken.class).take(Event.Queued.class);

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

        walk.take(Event.GroupTaken.class).take(Event.Down.class).take(Event.Restart.class);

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

        walk.take(Event.GroupTaken.class).take(Event.Moved.class).take(Event.Down.class).take(Event.Restart.class);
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
                "the aggregation strategy of aggregate(${header.id}) does not pre-complete",
                "aggregate completeAllOnStop=false (default), forceCompletionOnStop=false (default)");
        assertThat(aggregator.variants()).extracting(Step.Variant::label)
                .containsExactly("completeAllOnStop", "persistent repository");
    }

    @Test
    void tellsAFileReadAgainIntoAPersistentGroupThatHoldsIt() {
        VerifyIntegration routes = VerifyIntegration.of(VerifyRoute.of(new FileConsumerModel("in"),
                new AggregatorModel("constant(true)", API).option("completionSize", "2")
                        .repository(Repository.persistent("groups"))));
        Result result = Verifier.check(routes, Bounds.of(F1).withStops(0).withFailedCalls(0));

        // the crash comes before the call: the group that survived it gets f1 again, and the API gets it twice in one
        // call
        assertThat(result.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.FAILED);
        List<String> story = result.story(Property.NO_DUPLICATE_EFFECT);
        assertThat(String.join(" ", story).replaceAll(" +", " "))
                .contains("2. The JVM crashes. f1 stays in the inbox.")
                .endsWith("So the API gets f1 twice, in one call with the group of f1 and f1.");
        assertThat(result.explanation()).isEqualTo(
                "a crash after a file is added to the persistent group and before the exchange of the file completes"
                                                   + " lets the file be read again into the group, so the API gets it"
                                                   + " twice in one call");
    }

    @Test
    void tellsAFileReadAgainIntoAGroupAfterAFailure() {
        // no crash and no stop: the send after the direct call fails, so the file stays in the inbox while the group
        // in memory keeps it, and the next poll adds it again
        VerifyIntegration routes = VerifyIntegration.of(
                VerifyRoute.of(new FileConsumerModel("in"), new DirectCallModel("group"),
                        new RemoteSend("http:audit").label("the audit")),
                VerifyRoute.of(new DirectConsumerModel("group"),
                        new AggregatorModel("constant(true)", API).option("completionSize", "2")));
        Result result = Verifier.check(routes, Bounds.of(F1).withCrashes(0).withStops(0).withFailedCalls(1));

        assertThat(result.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.FAILED);
        assertThat(String.join(" ", result.story(Property.NO_DUPLICATE_EFFECT)).replaceAll(" +", " "))
                .contains("The call to the audit with A fails.")
                .endsWith("So the API gets f1 twice, in one call with the group of f1 and f1.");
        assertThat(result.explanation()).endsWith(FAILED_EXCHANGE);

        // the exchange can also fail before the file is added: the wait for seda times out, the file stays in the
        // inbox, and the consumer of the queue still adds the message it took
        VerifyIntegration seda = VerifyIntegration.of(
                VerifyRoute.of(new FileConsumerModel("in"),
                        new SedaProducerModel("a").option("waitForTaskToComplete", "Always").option("timeout", "1000")),
                VerifyRoute.of(new SedaConsumerModel("a"),
                        new AggregatorModel("constant(true)", API).option("completionSize", "2")));
        Result timedOut = Verifier.check(seda, Bounds.of(F1).withCrashes(0).withStops(0).withFailedCalls(0));

        assertThat(timedOut.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.FAILED);
        assertThat(String.join(" ", timedOut.story(Property.NO_DUPLICATE_EFFECT))).contains("runs out after 1000 ms");
        assertThat(timedOut.explanation()).endsWith(FAILED_EXCHANGE);
    }

    @Test
    void tellsTheCrashBetweenTheAddsToTheGroupOfTheCall() {
        // f1 goes through a memory aggregator before the persistent one whose group the API gets: the crash between
        // the two adds to the persistent group is the reason, whatever the other aggregator does
        VerifyIntegration routes = VerifyIntegration.of(
                VerifyRoute.of(new FileConsumerModel("in"), new DirectCallModel("b"), new DirectCallModel("a")),
                VerifyRoute.of(new DirectConsumerModel("b"),
                        new AggregatorModel("constant(true)", new RemoteSend("http:other").label("the other"))
                                .option("completionSize", "5")),
                VerifyRoute.of(new DirectConsumerModel("a"),
                        new AggregatorModel("constant(true)", API).option("completionSize", "2")
                                .repository(Repository.persistent("groups"))));
        Result result = Verifier.check(routes, Bounds.of(F1).withCrashes(1).withStops(0).withFailedCalls(0));

        assertThat(result.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.FAILED);
        assertThat(result.explanation()).endsWith(
                "a crash after a file is added to the persistent group and before the exchange of the file completes"
                                                  + " lets the file be read again into the group, so the API gets it"
                                                  + " twice in one call");
    }

    @Test
    void tellsTheFailureAndNotAnEarlierCrashThatEmptiedTheGroup() {
        // a run by hand, as the search finds a shorter one: a crash empties the group in memory, and then a failed
        // call after the file is added lets it be read again into the group; the crash is not why the group holds f1
        // twice, and the group is not persistent
        AggregatorModel aggregator = new AggregatorModel("constant(true)", API).option("completionSize", "2");
        RemoteSend audit = new RemoteSend("http:audit").label("the audit");
        Program program = new Program(
                VerifyRoute.of(new FileConsumerModel("in"), aggregator, audit), Bounds.of(F1), Map.of());
        VerifyMessage group = new VerifyMessage("f1+f1", "A");
        List<List<Event>> steps = List.of(
                List.of(new Event.Read(F1), new Event.Aggregated(F1, aggregator)),
                List.of(new Event.Down(
                        Event.Down.Kind.CRASH, List.of(), List.of(),
                        List.of(new Event.Gone(aggregator.text(), List.of(F1))), List.of())),
                List.of(new Event.Restart()),
                List.of(new Event.Read(F1), new Event.Aggregated(F1, aggregator), new Event.CallFailed(audit, F1),
                        new Event.Stays(F1, "")),
                List.of(new Event.Read(F1), new Event.Aggregated(F1, aggregator),
                        new Event.GroupCompleted(group, aggregator, "completionSize"),
                        new Event.GroupTaken(group, aggregator), new Event.Done(API, group)));

        String why = new Story(program).explain(new Search.Run(steps, null, new Outcome.Violation(F1, API)),
                Property.NO_DUPLICATE_EFFECT);
        assertThat(why).isEqualTo(FAILED_EXCHANGE);
    }

    @Test
    void readsItsDurationsAsCamelDoes() {
        assertThat(aggregator().option("completionInterval", "5s").interval()).isTrue();
        assertThat(aggregator().option("completionTimeout", "1m30s").timeout()).isTrue();
        assertThat(aggregator().option("completionInterval", "0").interval()).isFalse();
        // the route starts with a completion that the model cannot read, so it has only the rule of that option
        assertThat(aggregator().option("completionInterval", "{{interval}}").limitations()).singleElement().asString()
                .isEqualTo("completionInterval={{interval}}: not a duration the model can read, such as a property"
                           + " placeholder it does not resolve");
        assertThat(aggregator().option("completionSize", "{{size}}").limitations()).singleElement().asString()
                .startsWith("completionSize={{size}}: not a number the model can read");
        assertThat(aggregator().option("completionSizeExpression", "${header.size}").limitations()).singleElement()
                .asString().startsWith("completionSizeExpression: not in the aggregator model");
        assertThat(aggregator().option("completionSize", "0").limitations())
                .containsExactly("no completion condition: the route does not start");
        // a flag is read as Camel reads it, true or false, and anything else is a rule as for a number or a duration
        String flag = "completeAllOnStop={{flag}}: not true or false, such as a property placeholder the model does"
                      + " not resolve";
        assertThat(aggregator().option("completionSize", "2").option("completeAllOnStop", "{{flag}}").limitations())
                .containsExactly(flag);
        assertThat(new FileConsumerModel("in").option("noop", "{{noop}}").limitations()).singleElement().asString()
                .startsWith("noop={{noop}}: not true or false");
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
