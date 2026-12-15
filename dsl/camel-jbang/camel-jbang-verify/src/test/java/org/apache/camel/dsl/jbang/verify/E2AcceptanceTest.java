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

import java.util.Map;

import org.apache.camel.dsl.jbang.verify.Result.Verdict;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * E2 of {@code design/verify.adoc}: the {@code file-bindy-ftp} example of camel-quarkus-examples, built here by hand as
 * the route reader comes later. The route that writes the CSV files is left out: the file of the bounds stands in for
 * them. A file is split into its records, the records go into an aggregator in memory with a completion interval, and
 * the groups go over seda to SFTP. A graceful stop within the interval drops the group after the file was moved to
 * {@code .camel}, as the spike found with {@code context.stop()}. The state counts are pinned, so a change of a model
 * or of the search that grows them shows.
 */
class E2AcceptanceTest {

    static final AggregatorModel AGGREGATOR
            = new AggregatorModel("${body.genre}", LocalStep.log(), new SedaProducerModel("processed"))
                    .option("completionInterval", "5000");

    static final VerifyIntegration E2 = VerifyIntegration.of(
            VerifyRoute.of(
                    new FileConsumerModel("{{csv.location}}").option("delay", "1000"),
                    LocalStep.log(),
                    new LocalStep("unmarshal(bindy)"),
                    new SplitModel("body()", new DirectCallModel("aggregateBooks"))),
            VerifyRoute.of(
                    new DirectConsumerModel("aggregateBooks"),
                    LocalStep.setHeader("BookGenre"),
                    AGGREGATOR),
            VerifyRoute.of(
                    new SedaConsumerModel("processed"),
                    new LocalStep("marshal(bindy)"),
                    LocalStep.setHeader("CamelFileName"),
                    new RemoteSend("sftp://{{ftp.username}}@{{ftp.host}}:{{ftp.port}}/uploads/books")
                            .label("the SFTP server"),
                    LocalStep.log()));

    static final Bounds BOUNDS = Bounds.of(new VerifyMessage("f1", "A").withParts(2))
            .withCrashes(0).withStops(1).withFailedCalls(0);

    @Test
    void givesTheVerdictsOfTheSpike() {
        Result result = Verifier.check(E2, BOUNDS);

        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        assertThat(result.verdict(Property.GROUP_COMPLETES)).isEqualTo(Verdict.FAILED);
        assertThat(result.states()).isEqualTo(232);
    }

    @Test
    void givesTheVerdictsOfTheSpikeForACrash() {
        Bounds crash = BOUNDS.withStops(0).withCrashes(1);
        AggregatorModel persistent = AGGREGATOR.repository(Repository.persistent("books"));

        Result memory = Verifier.check(E2, crash);
        assertThat(memory.verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        assertThat(memory.states()).isEqualTo(181);
        assertThat(Verifier.check(E2, crash, Map.of(AGGREGATOR, AGGREGATOR.option("completeAllOnStop", "true")))
                .verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        // the spike found a loss here too, but the copy that seda queues carries the completion of the group: the
        // repository keeps the group until the SFTP call is done, and the recover task sends it again after the crash
        Result result = Verifier.check(E2, crash, Map.of(AGGREGATOR, persistent));
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
        assertThat(result.verdict(Property.GROUP_COMPLETES)).isEqualTo(Verdict.OK);
        assertThat(result.states()).isEqualTo(1006);
    }

    @Test
    void checksThePersistentRepositoryWithinTheStateLimit() {
        AggregatorModel persistent = AGGREGATOR.repository(Repository.persistent("books"));
        // the bounds of the test with a crash and a failed call too
        Result all = Verifier.check(E2, BOUNDS.withCrashes(1).withFailedCalls(1), Map.of(AGGREGATOR, persistent));
        assertThat(all.verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
        assertThat(all.states()).isEqualTo(66714);
        // the default bounds of the design: three files, one crash and one failed call
        Bounds defaults = Bounds.of(new VerifyMessage("f1", "A"), new VerifyMessage("f2", "B"), new VerifyMessage("f3", "C"));
        Result result = Verifier.check(E2, defaults, Map.of(AGGREGATOR, persistent));
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
        assertThat(result.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.FAILED);
        assertThat(result.verdict(Property.GROUP_COMPLETES)).isEqualTo(Verdict.OK);
        assertThat(result.states()).isEqualTo(60871);
    }

    @Test
    void printsTheReport() {
        assertThat(TextReport.render(E2, BOUNDS)).isEqualTo(
                """
                        Routes   file:{{csv.location}}?delay=1000 -> log -> unmarshal(bindy) -> split(body()) -> direct:aggregateBooks
                                 direct:aggregateBooks -> setHeader(BookGenre) -> aggregate(${body.genre}) -> log -> seda:processed
                                 seda:processed -> marshal(bindy) -> setHeader(CamelFileName) ->
                                 sftp://{{ftp.username}}@{{ftp.host}}:{{ftp.port}}/uploads/books -> log
                        Models   file, aggregate, seda (Camel 4.25.0); sftp://{{ftp.username}}@{{ftp.host}}:{{ftp.port}}/uploads/books is a
                                 remote send
                        Assumed  the repository of aggregate(${body.genre}) is in memory (a MemoryAggregationRepository, which the aggregator
                                 creates when no aggregationRepository is set and the project binds no KeyValueRepository bean)
                                 aggregate(${body.genre}): every message is taken to have the same correlation key, so there is one group
                                 the aggregation strategy of aggregate(${body.genre}) does not pre-complete
                                 aggregate completeAllOnStop=false (default), forceCompletionOnStop=false (default)
                                 sftp://{{ftp.username}}@{{ftp.host}}:{{ftp.port}}/uploads/books keeps a message once the send to it returns
                                 (options that make a send return before that, such as requestRequiredAcks=0 of kafka or
                                 deliveryPersistent=false of jms, are not checked)
                        Bounds   1 file of 2 records, at most 1 graceful stop

                        NoLoss              FAILED   counterexample below
                        NoDuplicateEffect   FAILED   counterexample below
                        GroupCompletes      FAILED   counterexample below

                        Guarantee: none. A graceful stop drops the aggregation group in memory after the file was moved to .camel, and a stop
                        that times out after the call and before the exchange completes calls the SFTP server twice.

                        How NoLoss fails:
                          1. f1 (body A) is read. f1 is split into 2 records, f1#1 and f1#2. f1#1 is added to the group of the aggregator.
                             f1#2 is added to the group of the aggregator. f1 is moved to .camel.
                          2. The application is stopped gracefully, and no new file is read. The group of the aggregator is not completed, as
                             completeAllOnStop and forceCompletionOnStop are off.
                          3. The stop is done waiting and the JVM exits. The group of f1#1 and f1#2 in memory is gone.
                          4. The application starts again.
                          The SFTP server never got A#1, and no step meant to drop it. No error was logged.

                        How NoDuplicateEffect fails:
                          1. f1 (body A) is read. f1 is split into 2 records, f1#1 and f1#2. f1#1 is added to the group of the aggregator.
                          2. The completion interval completes the group of f1#1. The thread of the aggregator takes the group of f1#1. f1#1
                             is put in the queue of seda:processed. A consumer thread of seda:processed takes f1#1. The SFTP server is called
                             with A#1.
                          3. The application is stopped gracefully, and no new file is read.
                          4. The shutdown timeout runs out and the JVM exits. f1 stays in the inbox.
                          5. The application starts again. f1 is read again.
                          6. f1 is split into 2 records, f1#1 and f1#2. f1#1 is added to the group of the aggregator.
                          7. The completion interval completes the group of f1#1. The thread of the aggregator takes the group of f1#1. f1#1
                             is put in the queue of seda:processed. A consumer thread of seda:processed takes f1#1. The SFTP server is called
                             with A#1.
                          So f1#1 calls the SFTP server twice.

                        How GroupCompletes fails:
                          1. f1 (body A) is read. f1 is split into 2 records, f1#1 and f1#2. f1#1 is added to the group of the aggregator.
                             f1#2 is added to the group of the aggregator. f1 is moved to .camel.
                          2. The application is stopped gracefully, and no new file is read. The group of the aggregator is not completed, as
                             completeAllOnStop and forceCompletionOnStop are off.
                          3. The stop is done waiting and the JVM exits. The group of f1#1 and f1#2 in memory is gone.
                          So the group of f1#1 and f1#2 was dropped before it was completed.

                        Other settings, same bounds:
                          completeAllOnStop     none: a stop that times out drops the aggregation group in memory after the file was moved to
                                                .camel, and a stop that times out after the call and before the exchange completes calls the
                                                SFTP server twice
                          persistent repository at least once: a stop that times out after a record of a file is added to the persistent group
                                                and before the exchange of the file completes lets the file be read again into the group, so
                                                the SFTP server gets it twice in one call
                        """);
    }
}
