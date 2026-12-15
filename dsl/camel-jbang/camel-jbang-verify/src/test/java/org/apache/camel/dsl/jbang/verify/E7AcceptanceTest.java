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
 * E7 of {@code design/verify.adoc}: request-reply over seda, from the example of the seda documentation, with a route
 * that sends InOut to its own queue, as in {@code SedaConformanceTest}. With the default timeout NoDeadlock holds only
 * by the timeouts: the outer wait, which started first, runs out first and the client gets the failure, then the nested
 * send times out and its request leaves the queue, which the report shows as the run NoDeadlock holds by. A failure
 * that goes back to the client is not a loss. With {@code timeout=0} the only consumer thread waits for ever for a
 * request that waits in its own queue: the run ends as soon as it does, as the timeout of the outer wait, which can
 * still run, does not end that wait.
 */
class E7AcceptanceTest {

    static final Bounds BOUNDS = Bounds.of(new VerifyMessage("r1", "1")).withCrashes(0).withFailedCalls(0);

    static VerifyIntegration e7(String timeout) {
        SedaProducerModel nested = new SedaProducerModel("input");
        if (!"30000".equals(timeout)) {
            nested = nested.option("timeout", timeout);
        }
        return VerifyIntegration.of(
                VerifyRoute.of(new ExternalConsumerModel("mina:tcp://localhost:9876?sync=true").inOut(),
                        new SedaProducerModel("input")),
                VerifyRoute.of(new SedaConsumerModel("input"),
                        FilterModel.headerAbsent("nested", LocalStep.setHeader("nested"), nested),
                        LocalStep.bean("bean:processInput"),
                        LocalStep.bean("bean:createResponse")));
    }

    @Test
    void givesTheVerdictsOfTheDesign() {
        Result withDefault = Verifier.check(e7("30000"), BOUNDS);
        Result withoutTimeout = Verifier.check(e7("0"), BOUNDS);

        assertThat(withDefault.verdict(Property.NO_DEADLOCK)).isEqualTo(Verdict.OK);
        assertThat(withDefault.timedOut()).isNotEmpty();
        assertThat(withDefault.verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
        assertThat(withDefault.states()).isEqualTo(9);
        assertThat(withoutTimeout.verdict(Property.NO_DEADLOCK)).isEqualTo(Verdict.FAILED);
        assertThat(withoutTimeout.timedOut()).isEmpty();
        assertThat(withoutTimeout.states()).isEqualTo(9);
    }

    @Test
    void printsTheReportWithTheDefaultTimeout() {
        assertThat(TextReport.render(e7("30000"), BOUNDS)).isEqualTo(
                """
                        Routes   mina:tcp://localhost:9876?sync=true -> seda:input
                                 seda:input -> filter(${header.nested} == null) -> setHeader(nested) -> seda:input -> bean:processInput ->
                                 bean:createResponse
                        Models   seda (Camel 4.25.0)
                        Assumed  mina:tcp://localhost:9876?sync=true gives each request once, in order and one at a time, and not again after
                                 a restart, and the reply or the failure goes back to the client (a consumer without a model)
                                 a client that gets a failure may send the request again; that is not modelled
                                 bean:processInput is taken as local, without a side effect
                                 bean:createResponse is taken as local, without a side effect
                        Bounds   1 request

                        NoLoss              ok       no counterexample within these bounds
                        NoDuplicateEffect   ok       no counterexample within these bounds
                        NoDeadlock          ok       no counterexample within these bounds

                        Guarantee: effectively once. No counterexample within these bounds.

                        How NoDeadlock holds by the timeouts:
                          1. r1 (body 1) is read. r1 is put in the queue of seda:input, and the sender waits for the reply. A consumer thread
                             of seda:input takes r1. filter(${header.nested} == null) is true for r1. r1 is put in the queue of seda:input,
                             and the sender waits for the reply.
                          2. The outer wait of r1 for seda:input runs out after 30000 ms, so it fails. The client of r1 gets the failure.
                          3. The wait of r1 for seda:input runs out after 30000 ms, so it fails, and its request leaves the queue.
                          So only the timeouts end the waits, as the only consumer thread of seda:input waits for the reply to r1, which waits
                          in the queue of seda:input for a free consumer thread.
                        """);
    }

    @Test
    void printsTheReportWithoutATimeout() {
        assertThat(TextReport.render(e7("0"), BOUNDS)).isEqualTo(
                """
                        Routes   mina:tcp://localhost:9876?sync=true -> seda:input
                                 seda:input -> filter(${header.nested} == null) -> setHeader(nested) -> seda:input?timeout=0 ->
                                 bean:processInput -> bean:createResponse
                        Models   seda (Camel 4.25.0)
                        Assumed  mina:tcp://localhost:9876?sync=true gives each request once, in order and one at a time, and not again after
                                 a restart, and the reply or the failure goes back to the client (a consumer without a model)
                                 a client that gets a failure may send the request again; that is not modelled
                                 bean:processInput is taken as local, without a side effect
                                 bean:createResponse is taken as local, without a side effect
                        Bounds   1 request

                        NoLoss              ok       no counterexample within these bounds
                        NoDuplicateEffect   ok       no counterexample within these bounds
                        NoDeadlock          FAILED   counterexample below

                        Guarantee: effectively once. No counterexample within these bounds.

                        How it happens:
                          1. r1 (body 1) is read. r1 is put in the queue of seda:input, and the sender waits for the reply. A consumer thread
                             of seda:input takes r1. filter(${header.nested} == null) is true for r1. r1 is put in the queue of seda:input,
                             and the sender waits for the reply.
                          So the only consumer thread of seda:input waits without a timeout for the reply to r1, which waits in the queue of
                          seda:input for a free consumer thread. Other steps can still run, but none of them ends that wait.
                        """);
    }
}
