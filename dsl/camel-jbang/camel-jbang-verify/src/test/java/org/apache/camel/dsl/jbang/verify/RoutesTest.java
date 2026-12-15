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
 * The steps of the base model that connect and shape routes: direct, split, filter and a consumer without a model.
 */
class RoutesTest {

    private static final RemoteSend API = new RemoteSend("http:api").label("the API");
    private static final Bounds ONE = Bounds.of(new VerifyMessage("f1", "A")).withCrashes(0).withFailedCalls(0);

    @Test
    void aDirectCallRunsTheStepsOfItsRouteOnTheSameThread() {
        VerifyIntegration routes = VerifyIntegration.of(
                VerifyRoute.of(new FileConsumerModel("in"), new DirectCallModel("next")),
                VerifyRoute.of(new DirectConsumerModel("next"), API));
        Walk walk = new Walk(routes, ONE).take(Event.Read.class);

        assertThat(walk.next()).containsExactly("Done");
        assertThat(Verifier.check(routes, ONE).guarantee()).isEqualTo("effectively once");
    }

    @Test
    void aDirectCallWithoutItsRouteOrToItselfIsOutsideTheModel() {
        VerifyIntegration missing = VerifyIntegration.of(VerifyRoute.of(new FileConsumerModel("in"), new DirectCallModel("x")));
        VerifyIntegration loop = VerifyIntegration.of(
                VerifyRoute.of(new FileConsumerModel("in"), new DirectCallModel("x")),
                VerifyRoute.of(new DirectConsumerModel("x"), new DirectCallModel("x")));

        assertThat(Verifier.check(missing, ONE).limitations())
                .containsExactly("direct:x: no route consumes it, which the model does not have");
        assertThat(Verifier.check(loop, ONE).limitations())
                .containsExactly("direct:x: a route that calls itself through direct is not in the model");
    }

    @Test
    void aSplitCarriesEachRecordThroughItsBlockAndTheFileCompletesAfterThem() {
        Bounds records = Bounds.of(new VerifyMessage("f1", "A").withParts(2)).withCrashes(0).withFailedCalls(0);
        VerifyRoute route = VerifyRoute.of(new FileConsumerModel("in"), new SplitModel("body()", API));
        Walk walk = new Walk(route, records).take(Event.Read.class).take(Event.Split.class);
        assertThat(walk.state.exchange().units()).containsExactly("f1#1");

        walk.take(Event.Done.class);
        assertThat(walk.state.exchange().units()).containsExactly("f1#2");
        walk.take(Event.Done.class);

        assertThat(walk.next()).containsExactly("Moved");
        assertThat(Verifier.check(route, records).guarantee()).isEqualTo("effectively once");
        assertThat(records.text()).isEqualTo("1 file of 2 records");
    }

    @Test
    void aRecordThatFailsDoesNotStopTheSplitWhichFailsAtItsEnd() {
        Bounds records = Bounds.of(new VerifyMessage("f1", "A").withParts(2)).withCrashes(0).withFailedCalls(1);
        VerifyRoute route = VerifyRoute.of(new FileConsumerModel("in").option("moveFailed", ".error"),
                new SplitModel("body()", API));
        Walk walk = new Walk(route, records).take(Event.Read.class).take(Event.Split.class)
                .take(Event.CallFailed.class);

        assertThat(walk.state.exchange().units()).containsExactly("f1#2");
        walk.take(Event.Done.class).take(Event.Moved.class);
        assertThat(walk.events).containsExactly(new Event.Moved(new VerifyMessage("f1", "A", 2), ".error"));
        assertThat(new SplitModel("body()", API).option("stopOnException", "true").limitations()).hasSize(1);
    }

    @Test
    void aFilterOnAHeaderIsDecidedAndAnyOtherPredicateTriesBothAnswers() {
        VerifyRoute decided = VerifyRoute.of(new FileConsumerModel("in"), LocalStep.setHeader("seen"),
                FilterModel.headerAbsent("seen", API));
        Walk walk = new Walk(decided, ONE).take(Event.Read.class).take(Event.Filtered.class);
        assertThat(walk.events.get(0)).isInstanceOfSatisfying(Event.Filtered.class,
                f -> assertThat(f.passes()).isFalse());
        // the skip of the block is an intended drop, so the API not getting f1 is no loss
        assertThat(Verifier.check(decided, ONE).verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);

        FilterModel undecided = FilterModel.on("${body} > 10", API);
        walk = new Walk(VerifyRoute.of(new FileConsumerModel("in"), undecided), ONE).take(Event.Read.class);
        assertThat(walk.next()).containsExactly("Filtered", "Filtered");
        assertThat(undecided.assumptions()).containsExactly("filter(${body} > 10) may be true or false for any message");
    }

    @Test
    void aConsumerWithoutAModelGivesEachMessageOnceInOrder() {
        Bounds two = Bounds.of(new VerifyMessage("m1", "1"), new VerifyMessage("m2", "2")).withFailedCalls(0);
        ExternalConsumerModel input = new ExternalConsumerModel("stream:in");
        Walk walk = new Walk(VerifyRoute.of(input, API), two);
        assertThat(walk.next()).containsExactly("Read", "Down");

        walk.take(Event.Read.class).take(Event.Down.class).take(Event.Restart.class);

        // the message in flight is not given again after the crash
        assertThat(walk.state.inbox()).containsExactly("m2");
        Result result = Verifier.check(VerifyRoute.of(input, API), two);
        assertThat(result.guarantee()).isEqualTo("at most once");
        assertThat(input.assumptions()).singleElement().asString().startsWith("stream:in gives each message once");
        assertThat(two.text(input.noun())).isEqualTo("2 messages, at most 1 crash");
    }

    @Test
    void aFailureThatGoesBackToTheClientIsNoLoss() {
        Bounds one = Bounds.of(new VerifyMessage("m1", "1")).withCrashes(0).withFailedCalls(1);
        ExternalConsumerModel input = new ExternalConsumerModel("netty:tcp://0.0.0.0:5150?sync=true");
        Walk walk = new Walk(VerifyRoute.of(input.inOut(), API), one).take(Event.Read.class)
                .take(Event.CallFailed.class);
        assertThat(walk.events).last().isInstanceOf(Event.FailedBack.class);

        // the client knows the request failed, as a file consumer leaves a failed file for the next poll
        assertThat(Verifier.check(VerifyRoute.of(input.inOut(), API), one).verdict(Property.NO_LOSS))
                .isEqualTo(Verdict.OK);
        // without a reply the failure is only logged
        assertThat(Verifier.check(VerifyRoute.of(input, API), one).verdict(Property.NO_LOSS))
                .isEqualTo(Verdict.FAILED);
    }

    @Test
    void aFailureThatGoesBackToTheClientAfterACallIsALoss() {
        Bounds one = Bounds.of(new VerifyMessage("r1", "1")).withCrashes(0).withFailedCalls(1);
        ExternalConsumerModel input = new ExternalConsumerModel("mina:tcp://0.0.0.0:9876?sync=true").inOut();
        VerifyRoute route = VerifyRoute.of(input, new RemoteSend("http:a"), new RemoteSend("http:b"));
        Result result = Verifier.check(route, one);

        // http:a was called and the client is told the request failed, so a resend would call it again
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        assertThat(result.story(Property.NO_LOSS)).last().asString()
                .isEqualTo("  So the client of r1 gets the failure after http:a was called with 1, so it cannot tell that"
                           + " the call happened.");
        assertThat(result.explanation()).isEqualTo("the client of a request can get a failure although http:a was called");
        assertThat(input.assumptions()).last().isEqualTo(
                "a client that gets a failure may send the request again; that is not modelled");
    }

    @Test
    void aSecondInputIsOutsideTheModel() {
        VerifyIntegration twoInputs = VerifyIntegration.of(
                VerifyRoute.of(new FileConsumerModel("a"), API), VerifyRoute.of(new FileConsumerModel("b"), API));

        assertThat(Verifier.check(twoInputs, ONE).limitations()).singleElement().asString()
                .startsWith("file:b: a second route reads the messages of the bounds");
    }
}
