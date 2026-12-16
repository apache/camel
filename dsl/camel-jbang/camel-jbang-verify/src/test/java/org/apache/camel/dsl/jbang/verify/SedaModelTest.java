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
 * The steps of the seda model: the hand-off of an InOnly send with its completions, the wait of an InOut send and its
 * timeout, a full queue, the consumer threads, the queue in memory, the stop that drains it or purges it, and its
 * limitation rules.
 */
class SedaModelTest {

    private static final RemoteSend API = new RemoteSend("http:api").label("the API");
    private static final VerifyMessage F1 = new VerifyMessage("f1", "A");
    private static final VerifyMessage F2 = new VerifyMessage("f2", "B");
    private static final Bounds ONE = Bounds.of(F1).withFailedCalls(0);

    private static VerifyIntegration fileToSeda(SedaProducerModel producer, SedaConsumerModel consumer) {
        return VerifyIntegration.of(
                VerifyRoute.of(new FileConsumerModel("in"), producer),
                VerifyRoute.of(consumer, API));
    }

    private static VerifyIntegration fileToSeda() {
        return fileToSeda(new SedaProducerModel("a"), new SedaConsumerModel("a"));
    }

    @Test
    void checksARepositoryThatMayBeEitherInARouteThatTakesFromAQueue() {
        // the idempotent consumer is in the route of the seda consumer, not in the route that reads the files
        Bounds bounds = Bounds.of(F1, new VerifyMessage("f2", "A")).withFailedCalls(0);
        Result either = Verifier.check(dedup(Repository.either("keys", "its bean is not declared in the route files")),
                bounds);
        Result persistent = Verifier.check(dedup(Repository.persistent("keys")), bounds);
        Result memory = Verifier.check(dedup(Repository.memory("keys")), bounds);

        assertThat(either.answers()).containsOnlyKeys("persistent repository", "memory repository");
        for (Property property : either.properties()) {
            Verdict worse = persistent.verdict(property) == Verdict.FAILED ? Verdict.FAILED : memory.verdict(property);
            assertThat(either.verdict(property)).as(property.title()).isEqualTo(worse);
        }
        // a crash empties the keys in memory, and the file is read again, so the API gets A twice
        assertThat(memory.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.FAILED);
        assertThat(persistent.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.OK);
        assertThat(either.condition(Property.NO_DUPLICATE_EFFECT)).isEqualTo("with keys in memory");
        assertThat(TextReport.render(dedup(Repository.either("keys", "its bean is not declared in the route files")),
                bounds)).contains("keys is persistent or in memory, both are checked")
                .contains("How NoDuplicateEffect fails (with keys in memory):");
    }

    private static VerifyIntegration dedup(Repository keys) {
        return VerifyIntegration.of(
                VerifyRoute.of(new FileConsumerModel("in"), new SedaProducerModel("a")),
                VerifyRoute.of(new SedaConsumerModel("a"), new IdempotentConsumerModel("${body}", keys, API)));
    }

    @Test
    void anInOnlySendHandsTheCompletionOfTheFileOverToTheCopy() {
        Walk walk = new Walk(fileToSeda(), ONE).take(Event.Read.class).take(Event.Queued.class);

        // the file exchange is done, and the file stays until the consumer of the queue is done with the copy
        assertThat(walk.state.exchanges()).isEmpty();
        assertThat(walk.state.inbox()).containsExactly("f1");
        assertThat(walk.state.queues().get("a")).singleElement()
                .satisfies(r -> assertThat(r.completions()).hasSize(1));

        walk.take(Event.Taken.class).take(Event.Done.class).take(Event.Moved.class);
        assertThat(walk.state.inbox()).isEmpty();
    }

    @Test
    void aCrashLosesTheQueueAndTheFileIsReadAgain() {
        // the consumer thread is busy with f1, so f2 waits in the queue
        Walk walk = new Walk(fileToSeda(), Bounds.of(F1, F2).withFailedCalls(0)).take(Event.Read.class)
                .take(Event.Queued.class).take(Event.Taken.class).take(Event.Read.class).take(Event.Queued.class);
        assertThat(walk.state.queues()).containsKey("a");

        walk.take(Event.Down.class);

        assertThat(walk.state.queues()).isEmpty();
        assertThat(walk.events).singleElement().isInstanceOfSatisfying(Event.Down.class,
                d -> assertThat(d.queues()).singleElement().extracting(Event.Gone::where).isEqualTo("seda:a"));
        Result result = Verifier.check(fileToSeda(), ONE);
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
        assertThat(result.guarantee()).isEqualTo("at least once");
        assertThat(result.properties()).doesNotContain(Property.NO_DEADLOCK);
    }

    @Test
    void aGracefulStopWaitsForTheQueue() {
        Walk walk = new Walk(fileToSeda(), Bounds.of(F1, F2).withCrashes(0).withFailedCalls(0).withStops(1))
                .take(Event.Read.class).take(Event.Queued.class).take(Event.Taken.class).take(Event.Read.class)
                .take(Event.Queued.class).take(Event.Stop.class);

        // the stop waits for the exchange of the consumer thread and for the request in the queue
        assertThat(walk.next()).containsExactly("Done", "Down");
        walk.take(Event.Done.class).take(Event.Moved.class);
        assertThat(walk.next()).containsExactly("Taken");
        walk.take(Event.Taken.class).take(Event.Down.class);
        assertThat(walk.events).singleElement().isInstanceOfSatisfying(Event.Down.class,
                d -> assertThat(d.kind()).isEqualTo(Event.Down.Kind.TIMEOUT));
    }

    @Test
    void purgeWhenStoppingFailsTheQueuedMessages() {
        VerifyIntegration routes = fileToSeda(new SedaProducerModel("a"),
                new SedaConsumerModel("a").option("purgeWhenStopping", "true"));
        Walk walk = new Walk(routes, ONE.withCrashes(0).withStops(1)).take(Event.Read.class)
                .take(Event.Queued.class).take(Event.Stop.class).take(Event.Purged.class);

        // the completion of the file runs as for a failure, so the file stays in the inbox
        assertThat(walk.events).extracting(e -> e.getClass().getSimpleName()).containsExactly("Purged", "Stays");
        assertThat(walk.state.queues()).isEmpty();
    }

    @Test
    void anInOutSendWaitsForTheReplyOfTheConsumer() {
        VerifyIntegration routes = VerifyIntegration.of(
                VerifyRoute.of(new ExternalConsumerModel("netty:tcp://0.0.0.0:5150?sync=true").inOut(),
                        new SedaProducerModel("a")),
                VerifyRoute.of(new SedaConsumerModel("a"), API));
        Walk walk = new Walk(routes, ONE.withCrashes(0)).take(Event.Read.class).take(Event.Queued.class);
        assertThat(walk.state.exchanges()).singleElement().satisfies(x -> assertThat(x.waitsFor()).isNotNull());

        walk.take(Event.Taken.class).take(Event.Done.class);

        assertThat(walk.events).extracting(e -> e.getClass().getSimpleName()).containsExactly("Done", "Replied");
        assertThat(walk.state.exchanges()).isEmpty();
        assertThat(Verifier.check(routes, ONE).properties()).contains(Property.NO_DEADLOCK);
    }

    @Test
    void aTimeoutRemovesTheRequestThatNoConsumerTook() {
        VerifyIntegration routes = VerifyIntegration.of(
                VerifyRoute.of(new ExternalConsumerModel("netty:tcp://0.0.0.0:5150?sync=true").inOut(),
                        new SedaProducerModel("a").option("timeout", "1000")),
                VerifyRoute.of(new SedaConsumerModel("a"), API));
        Walk walk = new Walk(routes, ONE.withCrashes(0)).take(Event.Read.class).take(Event.Queued.class)
                .take(Event.TimedOut.class);

        assertThat(walk.events.get(0)).isInstanceOfSatisfying(Event.TimedOut.class,
                t -> assertThat(t.removed()).isTrue());
        assertThat(walk.state.queues()).isEmpty();
        assertThat(walk.state.exchanges()).isEmpty();
    }

    @Test
    void ofTwoWaitsWithTheSameTimeoutTheFirstEndsFirst() {
        Walk walk = new Walk(E7AcceptanceTest.e7("30000"), E7AcceptanceTest.BOUNDS).take(Event.Read.class)
                .take(Event.Queued.class).take(Event.Taken.class).take(Event.Filtered.class)
                .take(Event.Queued.class);

        assertThat(walk.state.exchanges()).hasSize(2);
        // only the wait of the outer sender can run out now
        assertThat(walk.next()).containsExactly("TimedOut");
    }

    @Test
    void aFullQueueFailsTheSendOrDropsTheMessageWithDiscardWhenFull() {
        Bounds two = Bounds.of(F1, F2).withCrashes(0).withFailedCalls(0);
        SedaConsumerModel one = new SedaConsumerModel("a").option("size", "1");
        VerifyIntegration full = fileToSeda(new SedaProducerModel("a"), one);
        Walk walk = new Walk(full, two).take(Event.Read.class).take(Event.Queued.class).take(Event.Read.class);
        assertThat(walk.next()).first().isEqualTo("SendFailed");

        VerifyIntegration discard = fileToSeda(new SedaProducerModel("a").option("discardWhenFull", "true"), one);
        walk = new Walk(discard, two).take(Event.Read.class).take(Event.Queued.class).take(Event.Read.class);
        assertThat(walk.next()).first().isEqualTo("Discarded");
        assertThat(Verifier.check(discard, two).verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);

        VerifyIntegration block = fileToSeda(new SedaProducerModel("a").option("blockWhenFull", "true"), one);
        walk = new Walk(block, two).take(Event.Read.class).take(Event.Queued.class).take(Event.Read.class);
        assertThat(walk.next()).first().isEqualTo("Taken");
    }

    @Test
    void concurrentConsumersTakeOneRequestEach() {
        Bounds two = Bounds.of(F1, F2).withFailedCalls(0);
        VerifyIntegration routes = fileToSeda(new SedaProducerModel("a"),
                new SedaConsumerModel("a").option("concurrentConsumers", "2"));
        Walk walk = new Walk(routes, two).take(Event.Read.class).take(Event.Queued.class).take(Event.Taken.class)
                .take(Event.Read.class).take(Event.Queued.class).take(Event.Taken.class);

        assertThat(walk.state.exchanges()).extracting(State.Exchange::thread).containsExactly(1, 2);
    }

    @Test
    void aGroupThatItsFirstMessageCompletesIsLostInTheQueueOnACrash() {
        AggregatorModel aggregator = new AggregatorModel("constant(true)", new SedaProducerModel("q"))
                .option("completionSize", "1").repository(Repository.persistent("groups"));
        VerifyIntegration routes = VerifyIntegration.of(
                VerifyRoute.of(new FileConsumerModel("in"), aggregator),
                VerifyRoute.of(new SedaConsumerModel("q"), new RemoteSend("http:x")));

        // the group was never stored, and the file was moved when its exchange left the aggregator
        assertThat(Verifier.check(routes, ONE).verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        // with completionSize=2 the group is stored, and its copy in the queue carries its completion
        Bounds two = Bounds.of(F1, F2).withFailedCalls(0);
        assertThat(Verifier.check(routes, two, Map.of(aggregator, aggregator.option("completionSize", "2")))
                .verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
    }

    @Test
    void theCopiesOfAMessageThatARouteSendsToItsOwnQueueAreToldApart() {
        VerifyIntegration routes = VerifyIntegration.of(
                VerifyRoute.of(new FileConsumerModel("in"), new SedaProducerModel("a")),
                VerifyRoute.of(new SedaConsumerModel("a"),
                        FilterModel.headerAbsent("copy", LocalStep.setHeader("copy"), new SedaProducerModel("a")),
                        API));
        Result result = Verifier.check(routes, ONE.withCrashes(0).withFailedCalls(1));

        // the first copy hands the file over to the second one and fails at the API, which the call of the second
        // copy does not make up for
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        // two copies that each call the API once call it twice with f1
        assertThat(result.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.FAILED);
    }

    @Test
    void aSendThatBlocksOnAQueueOnlyItsOwnThreadEmptiesIsADeadlock() {
        Bounds two = Bounds.of(F1, F2).withCrashes(0).withFailedCalls(0);
        SedaProducerModel block = new SedaProducerModel("a").option("size", "1").option("blockWhenFull", "true");
        VerifyIntegration routes = VerifyIntegration.of(
                VerifyRoute.of(new FileConsumerModel("in"), block),
                VerifyRoute.of(new SedaConsumerModel("a").option("size", "1"),
                        FilterModel.headerAbsent("copy", LocalStep.setHeader("copy"), block), API));

        Result result = Verifier.check(routes, two);
        assertThat(result.verdict(Property.NO_DEADLOCK)).isEqualTo(Verdict.FAILED);
        assertThat(String.join(" ", result.story(Property.NO_DEADLOCK))).contains("waits for room in the full queue");
        // with offerTimeout the send fails instead of waiting for ever
        SedaProducerModel offer = block.option("offerTimeout", "1s");
        assertThat(Verifier.check(routes, two, Map.of(block, offer)).properties())
                .doesNotContain(Property.NO_DEADLOCK);
    }

    /**
     * The routes of E7 with a file input, which reads a failed file again: the first route waits for the reply with a
     * timeout, and the route of the queue sends to its own queue and waits without one.
     */
    static VerifyIntegration nested(ConsumerModel input, String outer, String inner, String consumers) {
        SedaProducerModel first = new SedaProducerModel("a").option("waitForTaskToComplete", "Always");
        SedaProducerModel second = new SedaProducerModel("a").option("waitForTaskToComplete", "Always");
        first = outer == null ? first : first.option("timeout", outer);
        second = inner == null ? second : second.option("timeout", inner);
        SedaConsumerModel consumer = new SedaConsumerModel("a");
        consumer = consumers == null ? consumer : consumer.option("concurrentConsumers", consumers);
        return VerifyIntegration.of(
                VerifyRoute.of(input, first),
                VerifyRoute.of(consumer, FilterModel.headerAbsent("nested", LocalStep.setHeader("nested"), second), API));
    }

    @Test
    void aWaitWithoutABoundThatOnlyHeldThreadsCouldEndIsADeadlockWhateverElseRuns() {
        Bounds bounds = Bounds.of(F1).withCrashes(0).withStops(0).withFailedCalls(0);
        VerifyIntegration routes = nested(new FileConsumerModel("in"), null, "0", null);
        Result result = Verifier.check(routes, bounds);

        // the outer wait can still time out and the file be read again, but the only consumer thread waits for good
        assertThat(result.verdict(Property.NO_DEADLOCK)).isEqualTo(Verdict.FAILED);
        assertThat(String.join(" ", result.story(Property.NO_DEADLOCK)).replaceAll(" +", " ")).endsWith(
                "So the only consumer thread of seda:a waits without a timeout for the reply to f1, which waits in the"
                                                                                                        + " queue of seda:a for a free consumer thread. Other steps can still run, but none of them ends that"
                                                                                                        + " wait.");
        // the run is the real run to the first state where it waits for good, which the full search finds as well
        Program program = new Program(routes, bounds, Map.of());
        Search.Run run = new Search(program, bounds).run().runs().get(Property.NO_DEADLOCK);
        // it ends with the nested send, before any timeout
        assertThat(run.steps().stream().flatMap(List::stream)).noneMatch(e -> e instanceof Event.TimedOut)
                .last().isInstanceOf(Event.Queued.class);
        assertThat(new Outcome(program).stuck(run.last())).singleElement()
                .satisfies(x -> assertThat(x.waitsFor().timeout()).isZero());
        assertThat(new Search(program, bounds, false).run().runs()).containsKey(Property.NO_DEADLOCK);
    }

    @Test
    void aWaitWithABoundOrAFreeConsumerThreadOrNoWaitIsNoDeadlock() {
        Bounds bounds = Bounds.of(F1).withCrashes(0).withStops(0).withFailedCalls(0);
        ConsumerModel file = new FileConsumerModel("in");
        ConsumerModel request = new ExternalConsumerModel("mina:tcp://localhost:9876?sync=true").inOut();

        // the nested wait times out
        Result bounded = Verifier.check(nested(file, null, null, null), bounds);
        assertThat(bounded.verdict(Property.NO_DEADLOCK)).isEqualTo(Verdict.OK);
        assertThat(bounded.timedOut()).isNotEmpty();
        // a second consumer thread takes the nested request, when only one request at a time reaches the queue
        assertThat(Verifier.check(nested(request, null, "0", "2"), bounds).verdict(Property.NO_DEADLOCK))
                .isEqualTo(Verdict.OK);
        assertThat(Verifier.check(nested(file, "0", "0", "2"), bounds).verdict(Property.NO_DEADLOCK))
                .isEqualTo(Verdict.OK);
        // with a file and an outer timeout, the outer wait can run out before the nested send (the first thread stalls
        // for the whole timeout), and the file read again takes the second thread, so both threads wait for good
        Result reread = Verifier.check(nested(file, null, "0", "2"), bounds);
        assertThat(reread.verdict(Property.NO_DEADLOCK)).isEqualTo(Verdict.FAILED);
        assertThat(String.join(" ", reread.story(Property.NO_DEADLOCK))).contains("f1 is read again");
        // an InOnly nested send does not wait
        VerifyIntegration inOnly = VerifyIntegration.of(
                VerifyRoute.of(file, new SedaProducerModel("a").option("waitForTaskToComplete", "Always")),
                VerifyRoute.of(new SedaConsumerModel("a"),
                        FilterModel.headerAbsent("nested", LocalStep.setHeader("nested"),
                                new SedaProducerModel("a").option("waitForTaskToComplete", "Never").option("timeout", "0")),
                        API));
        assertThat(Verifier.check(inOnly, bounds).verdict(Property.NO_DEADLOCK)).isEqualTo(Verdict.OK);
    }

    @Test
    void aSendThatWaitsForRoomIsFreedWhenTheWaitOfAQueuedRequestRunsOut() {
        Bounds bounds = Bounds.of(F1).withCrashes(0).withStops(0).withFailedCalls(0);
        SedaProducerModel outer = new SedaProducerModel("b").option("waitForTaskToComplete", "Always").option("size", "1");
        SedaProducerModel block = new SedaProducerModel("b").option("blockWhenFull", "true").option("size", "1");
        SedaConsumerModel b = new SedaConsumerModel("b").option("size", "1");
        // the only thread of seda:b blocks on its full queue, but the request there is the file read again, whose wait
        // runs out and takes it out of the queue
        VerifyIntegration self = VerifyIntegration.of(
                VerifyRoute.of(new FileConsumerModel("in"), outer),
                VerifyRoute.of(b, FilterModel.headerAbsent("nested", LocalStep.setHeader("nested"), block), API));
        // the same through a second queue: the thread of seda:b waits without a bound for seda:c, whose thread blocks
        // on the full queue of seda:b
        VerifyIntegration twoQueues = VerifyIntegration.of(
                VerifyRoute.of(new FileConsumerModel("in"), outer),
                VerifyRoute.of(b, FilterModel.headerAbsent("nested", LocalStep.setHeader("nested"),
                        new SedaProducerModel("c").option("waitForTaskToComplete", "Always").option("timeout", "0")), API),
                VerifyRoute.of(new SedaConsumerModel("c"), block));

        for (VerifyIntegration routes : List.of(self, twoQueues)) {
            Result result = Verifier.check(routes, bounds);
            assertThat(result.verdict(Property.NO_DEADLOCK)).isEqualTo(Verdict.OK);
            assertThat(String.join(" ", result.timedOut())).contains("its request leaves the queue");
        }
    }

    @Test
    void theRunThatHoldsByTheTimeoutsNeverEndsAWaitWithoutABound() {
        // the outer wait has no bound, and the nested wait of the consumer thread has the default timeout
        VerifyIntegration routes = VerifyIntegration.of(
                VerifyRoute.of(new ExternalConsumerModel("mina:tcp://localhost:9876?sync=true").inOut(),
                        new SedaProducerModel("a").option("timeout", "0")),
                VerifyRoute.of(new SedaConsumerModel("a"),
                        FilterModel.headerAbsent("nested", LocalStep.setHeader("nested"), new SedaProducerModel("a")),
                        API));
        Result result = Verifier.check(routes, Bounds.of(F1).withCrashes(0).withFailedCalls(0));

        assertThat(result.verdict(Property.NO_DEADLOCK)).isEqualTo(Verdict.OK);
        String story = String.join(" ", result.timedOut()).replaceAll(" +", " ");
        assertThat(story).contains("The wait of f1 for seda:a runs out after 30000 ms")
                .doesNotContain("outer wait").doesNotContain("runs out after 0 ms")
                .endsWith("So only the timeouts end the waits, as the only consumer thread of seda:a waits for the reply"
                          + " to f1, which waits in the queue of seda:a for a free consumer thread.");
    }

    @Test
    void anOfferTimeoutBelowZeroFailsTheSendAtOnce() {
        Bounds two = Bounds.of(F1, F2).withCrashes(0).withFailedCalls(0);
        SedaConsumerModel one = new SedaConsumerModel("a").option("size", "1");
        SedaProducerModel send = new SedaProducerModel("a").option("blockWhenFull", "true").option("offerTimeout", "-1");
        VerifyIntegration routes = fileToSeda(send, one);

        Walk walk = new Walk(routes, two).take(Event.Read.class).take(Event.Queued.class).take(Event.Read.class);
        assertThat(walk.next()).first().isEqualTo("SendFailed");
        walk.take(Event.SendFailed.class);
        assertThat(walk.events.get(0)).isInstanceOfSatisfying(Event.SendFailed.class, f -> assertThat(f.why())
                .isEqualTo("the queue is full, and with an offerTimeout below 0 the send does not wait for room"));
        assertThat(Verifier.check(routes, two).properties()).doesNotContain(Property.NO_DEADLOCK);
        assertThat(send.blocks()).isFalse();
        assertThat(send.option("offerTimeout", "0").blocks()).isTrue();
    }

    @Test
    void readsWaitForTaskToCompleteIgnoringCaseAsCamelDoes() {
        assertThat(new SedaProducerModel("a").option("waitForTaskToComplete", "always").waits(false)).isTrue();
        assertThat(new SedaProducerModel("a").option("waitForTaskToComplete", "ifReplyExpected").waits(true)).isTrue();
        assertThat(new SedaProducerModel("a").option("waitForTaskToComplete", "ifreplyexpected").waits(false))
                .isFalse();
        assertThat(new SedaProducerModel("a").option("waitForTaskToComplete", "NEVER").waits(true)).isFalse();
        assertThat(Verifier.check(fileToSeda(new SedaProducerModel("a").option("waitForTaskToComplete", "always"),
                new SedaConsumerModel("a")), ONE).properties()).contains(Property.NO_DEADLOCK);
        assertThat(new SedaProducerModel("a").option("waitForTaskToComplete", "always").limitations()).isEmpty();
        assertThat(new SedaProducerModel("a").option("waitForTaskToComplete", "{{wait}}").limitations()).singleElement()
                .asString().isEqualTo("waitForTaskToComplete={{wait}}: not Never, Always or IfReplyExpected, such as a"
                                      + " property placeholder the model does not resolve");
        VerifyIntegration unknown = fileToSeda(new SedaProducerModel("a").option("waitForTaskToComplete", "Sometimes"),
                new SedaConsumerModel("a"));
        assertThat(Verifier.check(unknown, ONE).verdict(Property.NO_LOSS)).isEqualTo(Verdict.NOT_CHECKED);
    }

    @Test
    void readsItsDurationsAsCamelDoes() {
        assertThat(new SedaProducerModel("a").option("timeout", "1m").timeout()).isEqualTo(60000);
        assertThat(new SedaProducerModel("a").option("timeout", "{{t}}").limitations()).singleElement().asString()
                .startsWith("timeout={{t}}: not a duration the model can read");
    }

    @Test
    void aClientThatGetsTheTimeoutOfItsRequestWhileTheConsumerCallsIsALoss() {
        VerifyIntegration routes = VerifyIntegration.of(
                VerifyRoute.of(new ExternalConsumerModel("mina:tcp://0.0.0.0:9876?sync=true").inOut(),
                        new SedaProducerModel("work")),
                VerifyRoute.of(new SedaConsumerModel("work"), new RemoteSend("http:payments").label("the payment API")));
        Result result = Verifier.check(routes, Bounds.of(new VerifyMessage("r1", "1")).withCrashes(0).withFailedCalls(0));

        // the wait of the input runs out after the consumer took the request, which still goes on to the payment API
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        assertThat(String.join(" ", result.story(Property.NO_LOSS)).replaceAll(" +", " ")).endsWith(
                "So the client of r1 gets the failure, and the payment API is called with 1 after it, so the client"
                                                                                                    + " cannot tell that the call happened.");
    }

    @Test
    void hasLimitationRules() {
        VerifyIntegration noConsumer = VerifyIntegration.of(
                VerifyRoute.of(new FileConsumerModel("in"), new SedaProducerModel("a")));
        assertThat(Verifier.check(noConsumer, ONE).limitations())
                .containsExactly("seda:a: no route consumes the queue, which the seda model does not have");
        assertThat(new SedaConsumerModel("a").option("purgeWhenStopping", "{{purge}}").limitations()).singleElement()
                .asString().startsWith("purgeWhenStopping={{purge}}: not true or false");
        VerifyIntegration multiple = fileToSeda(new SedaProducerModel("a"),
                new SedaConsumerModel("a").option("multipleConsumers", "true"));
        assertThat(Verifier.check(multiple, ONE).verdict(Property.NO_LOSS)).isEqualTo(Verdict.NOT_CHECKED);
        assertThat(new SedaProducerModel("a").option("discardIfNoConsumers", "true").limitations()).hasSize(1);
        VerifyIntegration sizes = fileToSeda(new SedaProducerModel("a").option("size", "5"),
                new SedaConsumerModel("a").option("size", "10"));
        assertThat(Verifier.check(sizes, ONE).limitations()).singleElement().asString()
                .endsWith("another endpoint of the queue gives it another size, so one of them does not start");
        VerifyIntegration twoSends = VerifyIntegration.of(
                VerifyRoute.of(new FileConsumerModel("in"), new SedaProducerModel("a"), new SedaProducerModel("a")),
                VerifyRoute.of(new SedaConsumerModel("a"),
                        new AggregatorModel("constant(true)", API).option("completionSize", "2")));
        assertThat(Verifier.check(twoSends, ONE).limitations()).singleElement().asString()
                .isEqualTo("aggregate(constant(true)): in a route that more than one send reaches, as seda:a is, which"
                           + " the model does not have");
    }

    @Test
    void thePatternOfTheSendDecidesWhetherItWaits() {
        Bounds bounds = Bounds.of(new VerifyMessage("r1", "A")).withCrashes(0).withStops(0).withFailedCalls(0);
        ConsumerModel request = new ExternalConsumerModel("mina:tcp://localhost:9876?sync=true").inOut();
        // to(InOnly, "seda:a") in a route of a request does not wait, so the nested send is no deadlock
        for (boolean inOnly : List.of(false, true)) {
            SedaProducerModel nested = new SedaProducerModel("a").option("timeout", "0");
            VerifyIntegration routes = VerifyIntegration.of(
                    VerifyRoute.of(request, new SedaProducerModel("a")),
                    VerifyRoute.of(new SedaConsumerModel("a"),
                            FilterModel.headerAbsent("nested", LocalStep.setHeader("nested"),
                                    inOnly ? nested.inOnly() : nested),
                            API));
            assertThat(Verifier.check(routes, bounds).verdict(Property.NO_DEADLOCK))
                    .isEqualTo(inOnly ? Verdict.OK : Verdict.FAILED);
        }
        assertThat(new SedaProducerModel("a").inOnly().text()).isEqualTo("seda:a (InOnly)");
        assertThat(new SedaProducerModel("a").inOut().text()).isEqualTo("seda:a (InOut)");
        assertThat(new SedaProducerModel("a").text()).isEqualTo("seda:a");
    }

    @Test
    void aQueueTheEndpointDoesNotMakeIsALimitation() {
        String rule = "a queue the endpoint does not make itself, which may be unbounded or not in order, is not in the"
                      + " seda model";
        assertThat(new SedaProducerModel("a").option("queueFactory", "#priority").limitations())
                .containsExactly("queueFactory=#priority: " + rule);
        assertThat(new SedaConsumerModel("a").option("queue", "#myQueue").limitations())
                .containsExactly("queue=#myQueue: " + rule);
    }
}
