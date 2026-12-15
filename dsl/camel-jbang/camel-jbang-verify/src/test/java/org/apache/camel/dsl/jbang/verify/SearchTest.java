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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The search and the environment: a shortest counterexample, the state limit, the graceful stop, the bound of failed
 * calls, and the same run every time.
 */
class SearchTest {

    private static final RemoteSend API = new RemoteSend("http:api").label("the API");
    private static final VerifyRoute FILE_TO_API = VerifyRoute.of(new FileConsumerModel("in"), API);
    private static final VerifyRoute E1_IN_MEMORY = VerifyRoute.of(new FileConsumerModel("in"),
            new IdempotentConsumerModel("${body}", Repository.memory("keys"), API));
    private static final Bounds THREE
            = Bounds.of(new VerifyMessage("f1", "A"), new VerifyMessage("f2", "A"), new VerifyMessage("f3", "B"));

    @Test
    void findsAShortestCounterexample() {
        Result result = Verifier.check(E1_IN_MEMORY, THREE);

        assertThat(result.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.FAILED);
        assertThat(result.steps(Property.NO_DUPLICATE_EFFECT)).isEqualTo(shortestDuplicate(E1_IN_MEMORY, THREE, 12));
        assertThat(result.story(Property.NO_DUPLICATE_EFFECT)).containsExactly(
                "  1. f1 (body A) is read. Key A is stored. The API is called with A.",
                "  2. The JVM crashes. f1 stays in the inbox. The keys in keys are gone.",
                "  3. The application starts again. f1 is read again.",
                "  4. Key A is stored. The API is called with A.",
                "  So f1 calls the API twice.");
    }

    /**
     * The fewest steps to a state with a duplicate effect, by a depth-first search of every run up to {@code max}
     * steps, independent of the order of the breadth-first search.
     */
    private static int shortestDuplicate(VerifyRoute route, Bounds bounds, int max) {
        Program program = new Program(route, bounds, Map.of());
        Search search = new Search(program, bounds);
        Outcome outcome = new Outcome(program);
        for (int depth = 0; depth <= max; depth++) {
            if (reaches(search, outcome, search.start(), depth)) {
                return depth;
            }
        }
        return -1;
    }

    private static boolean reaches(Search search, Outcome outcome, State s, int depth) {
        if (outcome.duplicate(s) != null) {
            return true;
        }
        return depth > 0 && search.successors(s).stream().anyMatch(c -> reaches(search, outcome, c.state(), depth - 1));
    }

    @Test
    void givesNoVerdictPastTheStateLimit() {
        Result result = Verifier.check(E1_IN_MEMORY, THREE.withStateLimit(10));

        assertThat(result.states()).isEqualTo(10);
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.UNKNOWN);
        assertThat(result.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.UNKNOWN);
        assertThat(result.guarantee()).isEqualTo("unknown");
        assertThat(result.explanation()).isEqualTo("the state limit of 10 states was reached");
        assertThat(TextReport.render(E1_IN_MEMORY, THREE.withStateLimit(10)))
                .contains("NoLoss              unknown  the state limit of 10 states was reached, so there is no verdict");
    }

    @Test
    void aGracefulStopReadsNoNewFileAndExitsWhenNothingIsInFlight() {
        Walk walk = new Walk(FILE_TO_API, Bounds.of(new VerifyMessage("f1", "A")).withCrashes(0).withStops(1))
                .take(Event.Stop.class);

        assertThat(walk.next()).containsExactly("Down");
        walk.take(Event.Down.class);
        assertThat(walk.events).singleElement().isInstanceOfSatisfying(Event.Down.class,
                down -> assertThat(down.kind()).isEqualTo(Event.Down.Kind.EXIT));
        assertThat(walk.next()).containsExactly("Restart");
    }

    @Test
    void aGracefulStopDrainsOrTimesOut() {
        Walk walk = new Walk(FILE_TO_API, Bounds.of(new VerifyMessage("f1", "A")).withCrashes(0).withStops(1))
                .take(Event.Read.class).take(Event.Stop.class);

        // the exchange in flight can go on, fail, or be abandoned when the timeout runs out
        assertThat(walk.next()).containsExactly("Done", "CallFailed", "Down");
        Result result = Verifier.check(FILE_TO_API, Bounds.of(new VerifyMessage("f1", "A")).withCrashes(0).withStops(1));
        assertThat(result.guarantee()).isEqualTo("at least once");
        assertThat(result.explanation())
                .isEqualTo("a stop that times out after the call and before the exchange completes calls the API twice");
    }

    @Test
    void failsAtMostTheBoundOfFailedCalls() {
        Walk walk = new Walk(FILE_TO_API, Bounds.of(new VerifyMessage("f1", "A")).withCrashes(0))
                .take(Event.Read.class).take(Event.CallFailed.class).take(Event.Stays.class).take(Event.Read.class);

        assertThat(walk.next()).containsExactly("Done");
    }

    @Test
    void theEndOfARouteWithoutAnEffectStandsInForIt() {
        VerifyRoute plain = VerifyRoute.of(new FileConsumerModel("in"), LocalStep.log());
        VerifyRoute idempotent = VerifyRoute.of(new FileConsumerModel("in").option("idempotent", "true")
                .idempotentRepository(Repository.persistent("names")),
                new IdempotentConsumerModel("${body}", Repository.persistent("keys"), LocalStep.log()));

        assertThat(Verifier.check(plain, Bounds.of(new VerifyMessage("f1", "A"))).guarantee()).isEqualTo("effectively once");
        // a crash after the name is stored leaves the file in the inbox, skipped: it never reaches the end of the route
        Result result = Verifier.check(idempotent, Bounds.of(new VerifyMessage("f1", "A")));
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        assertThat(String.join(" ", result.story(Property.NO_LOSS)).replaceAll(" +", " "))
                .contains("f1 never reached the end of the route, and no step meant to drop it.");
    }

    @Test
    void aSendMarkedIdempotentGivesEffectivelyOnce() {
        Bounds one = Bounds.of(new VerifyMessage("f1", "A"));

        Result result = Verifier.check(VerifyRoute.of(new FileConsumerModel("in"), API.asIdempotent()), one);

        // a crash after the call reads the file again and calls the API twice, which an idempotent send allows
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
        assertThat(result.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.OK);
        assertThat(result.guarantee()).isEqualTo("effectively once");
        assertThat(Verifier.check(FILE_TO_API, one).guarantee()).isEqualTo("at least once");
    }

    @Test
    void findsTheSameRunEveryTime() {
        List<String> first = Verifier.check(E1AcceptanceTest.E1, E1AcceptanceTest.BOUNDS).story(Property.NO_LOSS);

        for (int i = 0; i < 3; i++) {
            assertThat(Verifier.check(E1AcceptanceTest.E1, E1AcceptanceTest.BOUNDS).story(Property.NO_LOSS))
                    .isEqualTo(first);
        }
    }

    @Test
    void theReductionOfTheOrdersKeepsTheVerdicts() {
        AggregatorModel interval = new AggregatorModel("constant(true)", API).option("completionInterval", "5s");
        VerifyIntegration aggregator = VerifyIntegration.of(VerifyRoute.of(new FileConsumerModel("in"), interval));
        Bounds two = Bounds.of(new VerifyMessage("f1", "A"), new VerifyMessage("f2", "B"));
        Bounds one = Bounds.of(new VerifyMessage("f1", "A")).withCrashes(0).withFailedCalls(0);
        List<Object[]> checks = List.of(
                new Object[] { aggregator, two, Map.of() },
                new Object[] { aggregator, two, Map.of(interval, interval.repository(Repository.persistent("g"))) },
                new Object[] {
                        aggregator, two.withStops(1).withCrashes(0),
                        Map.of(interval, interval.option("completeAllOnStop", "true")) },
                new Object[] { E4AcceptanceTest.E4, E4AcceptanceTest.BOUNDS.withCrashes(1), Map.of() },
                new Object[] { VerifyIntegration.of(E1AcceptanceTest.E1), E1AcceptanceTest.BOUNDS, Map.of() },
                new Object[] { E2AcceptanceTest.E2, E2AcceptanceTest.BOUNDS.withCrashes(1), Map.of() },
                new Object[] { E7AcceptanceTest.e7("30000"), E7AcceptanceTest.BOUNDS.withCrashes(1).withStops(1), Map.of() },
                new Object[] { E7AcceptanceTest.e7("0"), E7AcceptanceTest.BOUNDS.withCrashes(1).withStops(1), Map.of() },
                // a consumer thread that waits for good while the file is read again; with two threads, a second read
                // takes the other thread
                new Object[] { SedaModelTest.nested(new FileConsumerModel("in"), null, "0", null), one, Map.of() },
                new Object[] { SedaModelTest.nested(new FileConsumerModel("in"), null, "0", "2"), one, Map.of() },
                new Object[] {
                        SedaModelTest.nested(new FileConsumerModel("in"), null, null, null), one.withStops(1), Map.of() },
                // a file read again after a timeout sends to a queue downstream each time
                new Object[] {
                        VerifyIntegration.of(
                                VerifyRoute.of(new FileConsumerModel("in"), new SedaProducerModel("a").inOut()
                                        .option("timeout", "1000")),
                                VerifyRoute.of(new SedaConsumerModel("a"), new SedaProducerModel("b")),
                                VerifyRoute.of(new SedaConsumerModel("b"), API)),
                        two.withCrashes(0).withFailedCalls(0), Map.of() },
                new Object[] {
                        VerifyIntegration.of(
                                VerifyRoute.of(new FileConsumerModel("in"), new SedaProducerModel("a")),
                                VerifyRoute.of(new SedaConsumerModel("a").option("concurrentConsumers", "2"), API)),
                        two.withStops(1), Map.of() },
                // a send to a full queue depends on whether the consumer took a request first
                new Object[] { splitToQueue(new FileConsumerModel("in"), "1", null), records(2).withCrashes(1), Map.of() },
                new Object[] {
                        splitToQueue(new FileConsumerModel("in"), "2", null), records(3).withStops(1).withFailedCalls(1),
                        Map.of() },
                new Object[] {
                        splitToQueue(new ExternalConsumerModel("mina:tcp").inOut(), "1", "waitForTaskToComplete"),
                        records(3).withCrashes(0).withFailedCalls(1), Map.of() },
                new Object[] { splitToQueue(new FileConsumerModel("in"), "1", "blockWhenFull"), records(2), Map.of() },
                new Object[] { splitToQueue(new FileConsumerModel("in"), "1", "offerTimeout"), records(2), Map.of() },
                new Object[] {
                        VerifyIntegration.of(
                                VerifyRoute.of(new FileConsumerModel("in"), new SedaProducerModel("a").option("size", "1"),
                                        LocalStep.log(), new SedaProducerModel("a").option("size", "1")),
                                VerifyRoute.of(new SedaConsumerModel("a").option("size", "1"), API)),
                        Bounds.of(new VerifyMessage("f1", "A")).withCrashes(0).withFailedCalls(0), Map.of() },
                // the routes of RoutesTest, whose steps the reduction takes alone the most
                new Object[] {
                        route(new FileConsumerModel("in"), new SplitModel("body()", API)),
                        Bounds.of(new VerifyMessage("f1", "A").withParts(2)).withFailedCalls(1), Map.of() },
                new Object[] {
                        route(new FileConsumerModel("in"), LocalStep.setHeader("seen"),
                                FilterModel.headerAbsent("seen", API)),
                        two, Map.of() },
                new Object[] { route(new FileConsumerModel("in"), FilterModel.on("${body} > 10", API)), two, Map.of() },
                new Object[] { route(new ExternalConsumerModel("stream:in"), API), two, Map.of() },
                new Object[] {
                        route(new ExternalConsumerModel("mina:tcp://0.0.0.0:9876?sync=true").inOut(),
                                new RemoteSend("http:a"), new RemoteSend("http:b")),
                        two, Map.of() },
                new Object[] {
                        VerifyIntegration.of(
                                VerifyRoute.of(new FileConsumerModel("in"), new DirectCallModel("x"), LocalStep.log()),
                                VerifyRoute.of(new DirectConsumerModel("x"), API)),
                        two.withStops(1), Map.of() },
                // a lost group in a route whose end stands for the effects
                new Object[] {
                        route(new FileConsumerModel("in"), new AggregatorModel(
                                "constant(true)", FilterModel.on("${body} > 10", LocalStep.bean("bean:audit")))
                                .option("completionSize", "2")),
                        two.withStops(1), Map.of() },
                // a block of local steps that the thread of the aggregator runs after the file is moved
                new Object[] {
                        route(new FileConsumerModel("in"), new SplitModel(
                                "body()", new AggregatorModel("constant(true)", LocalStep.bean("bean:db"))
                                        .option("completionSize", "2"))),
                        Bounds.of(new VerifyMessage("f1", "A").withParts(2)).withStops(1), Map.of() });
        for (Object[] check : checks) {
            VerifyIntegration routes = (VerifyIntegration) check[0];
            Bounds bounds = (Bounds) check[1];
            @SuppressWarnings("unchecked")
            Program program = new Program(routes, bounds, (Map<Step, Step>) check[2]);
            Search.Explored reduced = new Search(program, bounds).run();
            Search.Explored full = new Search(program, bounds, false).run();

            assertThat(reduced.limitReached()).isFalse();
            assertThat(full.limitReached()).isFalse();
            // the states are not compared: a search stops once every property has a run, which may come sooner in the
            // full search
            assertThat(reduced.runs().keySet()).isEqualTo(full.runs().keySet());
            assertThat(reduced.timedOut() != null).isEqualTo(full.timedOut() != null);
        }
        // the seda InOut sends of E7 can wait, so NoDeadlock is among the properties compared
        assertThat(new Program(E7AcceptanceTest.e7("30000"), E7AcceptanceTest.BOUNDS, Map.of()).properties())
                .contains(Property.NO_DEADLOCK);
    }

    /**
     * A route that splits its message into a seda queue of the size, with the option on the send (an
     * {@code offerTimeout} with {@code blockWhenFull}, or {@code waitForTaskToComplete=Never}), and a route that calls
     * the API from the queue.
     */
    private static VerifyIntegration splitToQueue(ConsumerModel input, String size, String option) {
        SedaProducerModel send = new SedaProducerModel("a").option("size", size);
        if ("blockWhenFull".equals(option) || "offerTimeout".equals(option)) {
            send = send.option("blockWhenFull", "true");
        }
        if ("offerTimeout".equals(option)) {
            send = send.option("offerTimeout", "100");
        }
        if ("waitForTaskToComplete".equals(option)) {
            send = send.option("waitForTaskToComplete", "Never");
        }
        return VerifyIntegration.of(
                VerifyRoute.of(input, new SplitModel("body()", send)),
                VerifyRoute.of(new SedaConsumerModel("a").option("size", size), API));
    }

    private static Bounds records(int parts) {
        return Bounds.of(new VerifyMessage("f1", "A").withParts(parts));
    }

    private static VerifyIntegration route(ConsumerModel input, Step... steps) {
        return VerifyIntegration.of(VerifyRoute.of(input, steps));
    }

    @Test
    void printsTheBounds() {
        assertThat(THREE.withStops(1).withFailedCalls(2).text())
                .isEqualTo("3 files (2 with the same body), at most 1 crash, at most 1 graceful stop, at most 2 failed calls");
        assertThat(Bounds.of(new VerifyMessage("f1", "A")).withCrashes(0).withFailedCalls(0).text()).isEqualTo("1 file");
        assertThatThrownBy(() -> Bounds.of(new VerifyMessage("f1", "A"), new VerifyMessage("f1", "B")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Bounds.of(new VerifyMessage("f1", "A")).withStateLimit(0))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("at least 1");
    }
}
