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
                          completeAllOnStop      at most once: a stop that times out loses what is in flight
                          persistent repository  none: a stop that times out loses what is in flight, and a graceful stop after the call and
                                                 before the exchange completes calls the console twice
                        """);
    }
}
