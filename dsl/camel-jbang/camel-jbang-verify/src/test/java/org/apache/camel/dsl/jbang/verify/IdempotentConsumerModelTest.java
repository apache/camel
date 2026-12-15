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
 * The steps of the idempotent consumer model: when the key is stored and removed ({@code eager},
 * {@code completionEager}, {@code removeOnFailure}), the skip of a duplicate ({@code skipDuplicate}) and when it is an
 * intended drop, and what a crash takes from a repository in memory.
 */
class IdempotentConsumerModelTest {

    private static final VerifyMessage F1 = new VerifyMessage("f1", "A");
    private static final VerifyMessage F2 = new VerifyMessage("f2", "A");
    private static final Repository KEYS = Repository.persistent("keys");
    private static final RemoteSend API = new RemoteSend("http:api").label("the API");

    private static VerifyRoute route(IdempotentConsumerModel idempotent, Step... after) {
        Step[] steps = new Step[after.length + 1];
        steps[0] = idempotent;
        System.arraycopy(after, 0, steps, 1, after.length);
        return VerifyRoute.of(new FileConsumerModel("in"), steps);
    }

    private static IdempotentConsumerModel byBody(Repository repository) {
        return new IdempotentConsumerModel("${body}", repository, API);
    }

    @Test
    void storesTheKeyBeforeTheBlockWhenEager() {
        Walk walk = new Walk(route(byBody(KEYS)), Bounds.of(F1)).take(Event.Read.class).take(Event.KeyStored.class);
        assertThat(walk.keys("keys")).containsEntry("A", "f1");

        // confirming the key on completion changes nothing, so the next step after the call is the move of the file
        walk.take(Event.Done.class);
        assertThat(walk.next()).first().isEqualTo("Moved");
    }

    @Test
    void storesTheKeyWhenTheExchangeCompletesWithoutEager() {
        Walk walk = new Walk(route(byBody(KEYS).option("eager", "false")), Bounds.of(F1))
                .take(Event.Read.class).take(Event.KeyNotStored.class).take(Event.Done.class);
        assertThat(walk.keys("keys")).isEmpty();

        // the completions run last in, first out: the key is stored, then the file is moved
        walk.take(Event.KeyStored.class);
        assertThat(walk.keys("keys")).containsEntry("A", "f1");
        assertThat(walk.next()).first().isEqualTo("Moved");
    }

    @Test
    void storesTheKeyWhenTheBlockEndsWithCompletionEager() {
        IdempotentConsumerModel idempotent = new IdempotentConsumerModel("${body}", KEYS, LocalStep.log())
                .option("eager", "false").option("completionEager", "true");

        Walk walk = new Walk(route(idempotent, API), Bounds.of(F1)).take(Event.Read.class).take(Event.KeyNotStored.class)
                .take(Event.KeyStored.class);

        // the key is stored before the call after the block, so a failed call does not remove it
        assertThat(walk.keys("keys")).containsEntry("A", "f1");
        walk.take(Event.CallFailed.class);
        assertThat(walk.next()).first().isEqualTo("Stays");
        assertThat(walk.keys("keys")).containsEntry("A", "f1");
    }

    @Test
    void passesTheEndOfTheBlockWithCompletionEagerAndEager() {
        IdempotentConsumerModel idempotent = new IdempotentConsumerModel("${body}", KEYS, LocalStep.log())
                .option("completionEager", "true");

        Walk walk = new Walk(route(idempotent, API), Bounds.of(F1)).take(Event.Read.class).take(Event.KeyStored.class);

        // the completion at the end of the block only confirms the key, so it is done there and is no step of its own
        assertThat(walk.next()).first().isEqualTo("Done");
        assertThat(walk.state.exchange().completions()).hasSize(1);
        // it is done, so a failed call after the block does not remove the key
        walk.take(Event.CallFailed.class);
        assertThat(walk.next()).first().isEqualTo("Stays");
        assertThat(walk.keys("keys")).containsEntry("A", "f1");
    }

    @Test
    void removesTheKeyWhenTheExchangeFails() {
        Walk walk = new Walk(route(byBody(KEYS)), Bounds.of(F1))
                .take(Event.Read.class).take(Event.KeyStored.class).take(Event.CallFailed.class)
                .take(Event.KeyRemoved.class);

        assertThat(walk.keys("keys")).isEmpty();
        assertThat(walk.next()).first().isEqualTo("Stays");
    }

    @Test
    void keepsTheKeyOfAFailedExchangeWithoutRemoveOnFailure() {
        VerifyRoute route = route(byBody(KEYS).option("removeOnFailure", "false"));
        Walk walk = new Walk(route, Bounds.of(F1))
                .take(Event.Read.class).take(Event.KeyStored.class).take(Event.CallFailed.class);
        assertThat(walk.next()).first().isEqualTo("Stays");

        // the file is read again and skipped by its own key: the call never happens, a loss without a crash
        Result result = Verifier.check(route, Bounds.of(F1).withCrashes(0));
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        assertThat(result.story(Property.NO_LOSS)).containsExactly(
                "  1. f1 (body A) is read. Key A is stored (eager=true). The call to the API with A fails. f1 stays in the inbox.",
                "  2. f1 is read again. Key A is stored already, by f1, whose call never happened: f1 is skipped as a duplicate and",
                "     moved to .camel.",
                "  The API never got A, and no step meant to drop it. Its failure was logged.");
    }

    @Test
    void theSkipOfADuplicateIsAnIntendedDropWhenTheFirstCallHappened() {
        Result result = Verifier.check(route(byBody(KEYS)), Bounds.of(F1, F2).withCrashes(0));

        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
        assertThat(result.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.OK);
        assertThat(result.guarantee()).isEqualTo("effectively once");
    }

    @Test
    void theSkipEndsTheBlockAndNotTheRoute() {
        IdempotentConsumerModel idempotent = new IdempotentConsumerModel("${body}", KEYS, LocalStep.log());

        Walk walk = new Walk(route(idempotent, API), Bounds.of(F1, F2))
                .take(Event.Read.class).take(Event.KeyStored.class).take(Event.Done.class).take(Event.Moved.class)
                .take(Event.Read.class).take(Event.Duplicate.class);

        assertThat(walk.events).singleElement().isEqualTo(new Event.Duplicate("A", F2, "f1", true, 0));
        assertThat(walk.next()).first().isEqualTo("Done");
    }

    @Test
    void aDuplicateGoesThroughTheBlockWithoutSkipDuplicate() {
        Walk walk = new Walk(route(byBody(KEYS).option("skipDuplicate", "false")), Bounds.of(F1, F2))
                .take(Event.Read.class).take(Event.KeyStored.class).take(Event.Done.class).take(Event.Moved.class)
                .take(Event.Read.class).take(Event.Duplicate.class);

        assertThat(walk.state.drops()).isEmpty();
        assertThat(walk.next()).first().isEqualTo("Done");
    }

    @Test
    void aCrashEmptiesARepositoryInMemory() {
        Walk walk = new Walk(route(byBody(Repository.memory("keys"))), Bounds.of(F1))
                .take(Event.Read.class).take(Event.KeyStored.class).take(Event.Down.class);

        assertThat(walk.keys("keys")).isEmpty();
        assertThat(walk.events).singleElement().isInstanceOfSatisfying(Event.Down.class,
                down -> assertThat(down.cleared()).containsExactly("keys"));
    }

    @Test
    void aPersistentRepositoryKeepsItsKeysAcrossACrash() {
        Walk walk = new Walk(route(byBody(KEYS)), Bounds.of(F1))
                .take(Event.Read.class).take(Event.KeyStored.class).take(Event.Down.class);

        assertThat(walk.keys("keys")).containsEntry("A", "f1");
    }

    @Test
    void offersTheOtherSettingsThatChangeTheGuarantee() {
        assertThat(byBody(KEYS).variants()).extracting(Step.Variant::label)
                .containsExactly("eager=false", "memory repository");
        assertThat(byBody(Repository.memory("keys")).option("eager", "false").variants())
                .extracting(Step.Variant::label).containsExactly("eager=true", "persistent repository");
        // a repository that may be either has its two answers in the result, not as a variant
        assertThat(byBody(Repository.either("keys", "its bean is not declared in the route files")).variants())
                .extracting(Step.Variant::label).containsExactly("eager=false");
    }

    @Test
    void checksARepositoryThatMayBeEitherInARouteThatIsCalled() {
        // the idempotent consumer is in a direct route, not in the route that reads the files
        Bounds bounds = Bounds.of(F1, F2).withFailedCalls(0);
        Result either = Verifier.check(dedup(Repository.either("keys", "its bean is not declared in the route files")),
                bounds);
        Result persistent = Verifier.check(dedup(KEYS), bounds);
        Result memory = Verifier.check(dedup(Repository.memory("keys")), bounds);

        // the persistent answer loses a message and the memory answer calls twice, so neither guarantee holds
        assertThat(either.answers()).containsOnlyKeys("persistent repository", "memory repository");
        assertThat(persistent.guarantee()).isEqualTo("at most once");
        assertThat(memory.guarantee()).isEqualTo("at least once");
        assertThat(either.guarantee()).isEqualTo("none");
        assertThat(either.condition(Property.NO_LOSS)).isEqualTo("with keys persistent");
        assertThat(either.condition(Property.NO_DUPLICATE_EFFECT)).isEqualTo("with keys in memory");
    }

    private static VerifyIntegration dedup(Repository keys) {
        return VerifyIntegration.of(
                VerifyRoute.of(new FileConsumerModel("in"), new DirectCallModel("dedup")),
                VerifyRoute.of(new DirectConsumerModel("dedup"), byBody(keys)));
    }

    @Test
    void doesNotCheckARouteWithMoreRepositoriesThatMayBeEitherThanItCombines() {
        Step[] steps = new Step[Verifier.MAX_EITHER + 1];
        for (int i = 0; i < steps.length; i++) {
            steps[i] = byBody(Repository.either("keys" + i, "its bean is not declared in the route files"));
        }
        Result result = Verifier.check(VerifyRoute.of(new FileConsumerModel("in"), steps), Bounds.of(F1));

        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.NOT_CHECKED);
        assertThat(result.limitations()).containsExactly("the route: 5 repositories may be persistent or in memory"
                                                         + " (keys0, keys1, keys2, keys3, keys4), more than the 4 whose"
                                                         + " combinations the check runs");
        // no step is outside its model: the routes as a whole are
        assertThat(result.explanation()).isEqualTo("the routes as a whole are outside the model");
        assertThat(TextReport.render(VerifyIntegration.of(VerifyRoute.of(new FileConsumerModel("in"), steps)),
                Bounds.of(F1))).contains("not checked: the routes as a whole are outside the model (see Limits)")
                .doesNotContain("a step is outside its model");
        // a limitation of a step still says so
        Result step = Verifier.check(route(new IdempotentConsumerModel("${header.orderId}", KEYS, API)), Bounds.of(F1));
        assertThat(step.explanation()).isEqualTo("a step is outside its model");
    }

    @Test
    void doesNotCheckAKeyItCannotEvaluate() {
        Result result = Verifier.check(route(new IdempotentConsumerModel("${header.orderId}", KEYS, API)), Bounds.of(F1));

        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.NOT_CHECKED);
        assertThat(result.limitations()).isEqualTo(List.of("idempotentConsumer(${header.orderId}): the key"
                                                           + " ${header.orderId} is not one the model can evaluate"
                                                           + " (${body} or ${header.CamelFileName})"));
    }
}
