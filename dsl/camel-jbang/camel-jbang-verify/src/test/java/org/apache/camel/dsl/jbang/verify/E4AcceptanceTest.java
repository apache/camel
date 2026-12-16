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
import java.util.Set;

import org.apache.camel.dsl.jbang.verify.Result.Verdict;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * E4 of {@code design/verify.adoc}: the {@code aggregate} example of camel-examples, built here by hand in Java (its
 * XML DSL version comes with the command, which reads it). It reads numbers from the console and sums them until STOP,
 * in a {@code MemoryAggregationRepository}, although its README says the sum survives a restart. GroupCompletes is the
 * property the spike checked as "the sum survives a restart".
 */
class E4AcceptanceTest {

    static final VerifyIntegration E4 = VerifyIntegration.of(
            VerifyRoute.of(
                    new ExternalConsumerModel(
                            "stream:in?promptMessage=Enter a number to be added (STOP to end):&promptDelay=1000"),
                    new AggregatorModel(
                            "constant(true)",
                            new LocalStep("transform(The result is: ${body})"),
                            new RemoteSend("stream:out").label("the console"))
                            .repository(Repository.memory("myRepo"))
                            .option("eagerCheckCompletion", "true")
                            .option("completionPredicate", "${body} contains 'STOP'")));

    static final Bounds BOUNDS = Bounds.of(
            new VerifyMessage("m1", "1"), new VerifyMessage("m2", "2"), new VerifyMessage("m3", "STOP"))
            .withCrashes(0).withStops(1).withFailedCalls(0);

    @Test
    void givesTheVerdictsOfTheSpike() {
        Result result = Verifier.check(E4, BOUNDS);

        assertThat(result.verdict(Property.GROUP_COMPLETES)).isEqualTo(Verdict.FAILED);
        assertThat(result.states()).isEqualTo(61);
    }

    @Test
    void printsTheReport() {
        assertThat(TextReport.render(E4, BOUNDS)).isEqualTo(
                """
                        Route    stream:in?promptMessage=Enter a number to be added (STOP to end):&promptDelay=1000 ->
                                 aggregate(constant(true)) -> transform(The result is: ${body}) -> stream:out
                        Models   aggregate (Camel 4.25.0); stream:out is a remote send
                        Assumed  stream:in?promptMessage=Enter a number to be added (STOP to end):&promptDelay=1000 gives each message once,
                                 in order and one at a time, and not again after a restart (a consumer without a model)
                                 the aggregation strategy of aggregate(constant(true)) does not pre-complete
                                 aggregate completeAllOnStop=false (default), forceCompletionOnStop=false (default)
                                 stream:out keeps a message once the send to it returns (options that make a send return before that, such as
                                 requestRequiredAcks=0 of kafka or deliveryPersistent=false of jms, are not checked)
                        Bounds   3 messages, at most 1 graceful stop

                        NoLoss              FAILED   counterexample below
                        NoDuplicateEffect   ok       no counterexample within these bounds
                        GroupCompletes      FAILED   counterexample below

                        Guarantee: at most once. A graceful stop loses what is in flight.

                        How NoLoss fails:
                          1. m1 (body 1) is read. m1 is added to the group of the aggregator.
                          2. m2 (body 2) is read. m2 is added to the group of the aggregator.
                          3. m3 (body STOP) is read. m3 is added to the group of the aggregator. The completion predicate is true, so the
                             group of m1, m2 and m3 is completed. The thread of the aggregator takes the group of m1, m2 and m3.
                          4. The application is stopped gracefully, and no new message is read.
                          5. The stop is done waiting, as it does not wait for the thread of the aggregator, and the JVM exits before the
                             console call. The group of m1, m2 and m3 is gone.
                          6. The application starts again.
                          The console never got 1, and no step meant to drop it. No error was logged.

                        How GroupCompletes fails:
                          1. m1 (body 1) is read. m1 is added to the group of the aggregator.
                          2. The application is stopped gracefully, and no new message is read. The group of the aggregator is not completed,
                             as completeAllOnStop and forceCompletionOnStop are off.
                          3. The stop is done waiting and the JVM exits. The group of m1 in memory is gone.
                          So the group of m1 was dropped before it was completed.

                        Other settings, same bounds:
                          completeAllOnStop     at most once: a stop that times out loses what is in flight
                          persistent repository none: a stop that times out loses what is in flight, and a graceful stop after the call and
                                                before the exchange completes calls the console twice
                        """);
    }

    /**
     * The worse of two verdicts, in the order of {@link Result#verdict}: not checked, then failed, then unknown, then
     * ok.
     */
    static Verdict worse(Verdict a, Verdict b) {
        for (Verdict verdict : List.of(Verdict.NOT_CHECKED, Verdict.FAILED, Verdict.UNKNOWN)) {
            if (a == verdict || b == verdict) {
                return verdict;
            }
        }
        return Verdict.OK;
    }

    @Test
    void takesTheWorseVerdictInTheOrderOfTheResult() {
        assertThat(worse(Verdict.OK, Verdict.UNKNOWN)).isEqualTo(Verdict.UNKNOWN);
        assertThat(worse(Verdict.UNKNOWN, Verdict.FAILED)).isEqualTo(Verdict.FAILED);
        assertThat(worse(Verdict.FAILED, Verdict.OK)).isEqualTo(Verdict.FAILED);
        assertThat(worse(Verdict.OK, Verdict.OK)).isEqualTo(Verdict.OK);
        // a property that fails in no answer, while one answer reached the state limit, has no verdict
        Program program = new Program(e4(Repository.persistent("myRepo")), BOUNDS, Map.of());
        Search.Explored full = new Search(program, BOUNDS).run();
        Search.Explored limited = new Search(program, BOUNDS.withStateLimit(5)).run();
        assertThat(limited.limitReached()).isTrue();
        Result result = Result.worst(List.of("myRepo"), List.of(Set.of(), Set.of("myRepo")), List.of(
                new Result(program, List.of(), full, BOUNDS.stateLimit()), new Result(program, List.of(), limited, 5)));
        for (Property property : result.properties()) {
            Verdict one = full.runs().containsKey(property) ? Verdict.FAILED : Verdict.OK;
            Verdict other = limited.runs().containsKey(property) ? Verdict.FAILED : Verdict.UNKNOWN;
            assertThat(result.verdict(property)).as(property.title()).isEqualTo(worse(one, other));
        }
        // an answer that is not checked makes the routes not checked, with its limitation
        Result notChecked = new Result(program, List.of("aggregate(constant(true)): a rule"), null, BOUNDS.stateLimit());
        Result guarded = Result.worst(List.of("myRepo"), List.of(Set.of(), Set.of("myRepo")),
                List.of(new Result(program, List.of(), full, BOUNDS.stateLimit()), notChecked));
        assertThat(guarded.verdict(Property.NO_LOSS)).isEqualTo(Verdict.NOT_CHECKED);
        assertThat(guarded.limitations()).containsExactly("aggregate(constant(true)): a rule");
        assertThat(guarded.explanation()).isEqualTo("a step is outside its model");
    }

    @Test
    void checksAnAggregationRepositoryThatMayBeEitherBothWays() {
        // a Hazelcast repository without a map store is emptied by a crash, with one it is not, and a class the model
        // does not know may be either: the route files do not say which, so each verdict is the worse of the two
        String source = """
                import org.apache.camel.BindToRegistry;
                import org.apache.camel.processor.aggregate.hazelcast.HazelcastAggregationRepository;

                public class Repositories {

                    @BindToRegistry
                    public HazelcastAggregationRepository myRepo(HazelcastInstance hazelcast) {
                        return new HazelcastAggregationRepository("myRepo", hazelcast);
                    }
                }
                """;
        Result persistent = Verifier.check(e4(Repository.persistent("myRepo")), BOUNDS);
        Result memory = Verifier.check(e4(Repository.memory("myRepo")), BOUNDS);
        for (Repository either : List.of(
                RepositoryClasses.repository("myRepo", BeanReader.readJava(source)),
                RepositoryClasses.repository("#class:com.example.GroupStore", List.of()))) {
            assertThat(either.either()).isTrue();
            VerifyIntegration routes = e4(either);
            Result result = Verifier.check(routes, BOUNDS);

            for (Property property : result.properties()) {
                assertThat(result.verdict(property)).as(either.name() + " " + property)
                        .isEqualTo(worse(persistent.verdict(property), memory.verdict(property)));
            }
            assertThat(result.guarantee()).isEqualTo("none");
            assertThat(result.condition(Property.NO_DUPLICATE_EFFECT)).isEqualTo("with " + either.name() + " persistent");
            assertThat(result.condition(Property.GROUP_COMPLETES)).isEqualTo("with " + either.name() + " in memory");
            assertThat(result.answers()).containsOnlyKeys("persistent repository", "memory repository");
            String report = TextReport.render(routes, BOUNDS);
            assertThat(report).contains(either.name() + " is persistent or in memory, both are checked")
                    .contains(either.name() + ", when it is persistent, recovers the completed groups")
                    .contains("How GroupCompletes fails (with " + either.name() + " in memory):");
        }
    }

    @Test
    void doesNotRecoverInThePersistentAnswerOfAJCacheRepository() {
        // JCacheAggregationRepository depends on its cache, and is not a RecoverableAggregationRepository
        String source = """
                import org.apache.camel.BindToRegistry;
                import org.apache.camel.component.jcache.processor.aggregate.JCacheAggregationRepository;

                public class Repositories {

                    @BindToRegistry
                    public JCacheAggregationRepository myRepo() {
                        return new JCacheAggregationRepository();
                    }
                }
                """;
        Repository jcache = RepositoryClasses.repository("myRepo", BeanReader.readJava(source));
        assertThat(jcache.either()).isTrue();
        assertThat(jcache.recovers()).isFalse();

        Result result = Verifier.check(e4(jcache), BOUNDS);
        Result persistent = Verifier.check(e4(Repository.persistent("myRepo")), BOUNDS);
        AggregatorModel aggregator = (AggregatorModel) e4(Repository.persistent("myRepo")).routes().get(0).steps().get(0);
        Result withoutRecovery = Verifier.check(
                VerifyIntegration.of(VerifyRoute.of(E4.routes().get(0).input(), aggregator.withoutRecovery())), BOUNDS);
        Result memory = Verifier.check(e4(Repository.memory("myRepo")), BOUNDS);
        // its persistent answer is the one without recovery
        assertThat(result.answers().get("persistent repository").states()).isEqualTo(withoutRecovery.states());
        assertThat(result.answers().get("persistent repository").states()).isNotEqualTo(persistent.states());
        for (Property property : result.properties()) {
            assertThat(result.verdict(property)).as(property.title())
                    .isEqualTo(worse(withoutRecovery.verdict(property), memory.verdict(property)));
        }
        assertThat(TextReport.render(e4(jcache), BOUNDS).replaceAll("\\s+", " "))
                .contains("myRepo, when it is persistent, does not recover the completed groups it has not confirmed, as"
                          + " its class is not a RecoverableAggregationRepository")
                .doesNotContain("useRecovery=true");
    }

    private static VerifyIntegration e4(Repository repository) {
        VerifyRoute route = E4.routes().get(0);
        AggregatorModel aggregator = (AggregatorModel) route.steps().get(0);
        return VerifyIntegration.of(VerifyRoute.of(route.input(), aggregator.repository(repository)));
    }
}
