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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The steps of the file model, consumer: read, moved or deleted on completion, left in place or moved by
 * {@code moveFailed} on failure, read again after a crash, its idempotent repository, and its limitation rules.
 */
class FileConsumerModelTest {

    private static final RemoteSend API = new RemoteSend("http:api").label("the API");
    private static final Bounds ONE = Bounds.of(new VerifyMessage("f1", "A"));

    private static Walk walk(FileConsumerModel consumer) {
        return new Walk(VerifyRoute.of(consumer, API), ONE);
    }

    @Test
    void movesTheFileWhenTheExchangeCompletes() {
        Walk walk = walk(new FileConsumerModel("in")).take(Event.Read.class).take(Event.Done.class);
        assertThat(walk.state.inbox()).containsExactly("f1");

        walk.take(Event.Moved.class);

        assertThat(walk.events).containsExactly(new Event.Moved(new VerifyMessage("f1", "A"), ".camel"));
        assertThat(walk.state.inbox()).isEmpty();
        assertThat(walk.state.exchange()).isNull();
    }

    @Test
    void deletesTheFileWithDelete() {
        Walk walk = walk(new FileConsumerModel("in").option("delete", "true"))
                .take(Event.Read.class).take(Event.Done.class).take(Event.Moved.class);

        assertThat(walk.events).containsExactly(new Event.Moved(new VerifyMessage("f1", "A"), null));
        assertThat(walk.state.inbox()).isEmpty();
    }

    @Test
    void deletesTheFileWithNoopAndDelete() {
        // delete wins over noop, as in FileProcessStrategyFactory
        FileConsumerModel consumer = new FileConsumerModel("in").option("noop", "true").option("delete", "true")
                .idempotentRepository(Repository.persistent("names"));

        Walk walk = walk(consumer).take(Event.Read.class).take(Event.Done.class).take(Event.Moved.class);

        assertThat(walk.events).containsExactly(new Event.Moved(new VerifyMessage("f1", "A"), null));
        assertThat(walk.state.inbox()).isEmpty();
        FileConsumerModel notIdempotent = consumer.option("idempotent", "false");
        assertThat(Verifier.check(VerifyRoute.of(notIdempotent, API), ONE).limitations()).isEmpty();
        FileConsumerModel noRepository = new FileConsumerModel("in").option("noop", "true").option("delete", "true");
        assertThat(Verifier.check(VerifyRoute.of(noRepository, API), ONE).limitations()).isEmpty();
    }

    @Test
    void leavesAFailedFileInTheInboxToBeReadAgain() {
        Walk walk = walk(new FileConsumerModel("in")).take(Event.Read.class).take(Event.CallFailed.class);
        assertThat(walk.state.failures()).isEqualTo(1);

        walk.take(Event.Stays.class);

        assertThat(walk.state.inbox()).containsExactly("f1");
        assertThat(walk.next()).contains("Read");
    }

    @Test
    void movesAFailedFileWithMoveFailed() {
        Walk walk = walk(new FileConsumerModel("in").option("moveFailed", ".error"))
                .take(Event.Read.class).take(Event.CallFailed.class).take(Event.Moved.class);

        assertThat(walk.events).containsExactly(new Event.Moved(new VerifyMessage("f1", "A"), ".error"));
        Result result = Verifier.check(VerifyRoute.of(new FileConsumerModel("in").option("moveFailed", ".error"), API), ONE);
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        assertThat(result.story(Property.NO_LOSS)).containsExactly(
                "  1. f1 (body A) is read. The call to the API with A fails. f1 is moved to .error.",
                "  The API never got A, and no step meant to drop it. Its failure was logged.");
    }

    @Test
    void readsTheFileAgainAfterACrash() {
        Walk walk = walk(new FileConsumerModel("in")).take(Event.Read.class).take(Event.Down.class);
        assertThat(walk.state.up()).isFalse();
        assertThat(walk.state.exchange()).isNull();
        assertThat(walk.state.inbox()).containsExactly("f1");

        walk.take(Event.Restart.class).take(Event.Read.class);

        assertThat(walk.state.exchange().message()).isEqualTo("f1");
    }

    @Test
    void storesTheNameWhenAPollPicksTheFile() {
        FileConsumerModel consumer = new FileConsumerModel("in").option("idempotent", "true")
                .idempotentRepository(Repository.persistent("names"));

        Walk walk = walk(consumer).take(Event.Read.class);

        assertThat(walk.keys("names")).containsEntry("in/f1", "f1");
        // the name survives the crash in a persistent repository, so the restart does not read the file again
        walk.take(Event.Down.class).take(Event.Restart.class);
        assertThat(walk.state.inbox()).containsExactly("f1");
        assertThat(walk.next()).doesNotContain("Read");
        Result result = Verifier.check(VerifyRoute.of(consumer, API), ONE);
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        assertThat(result.explanation()).isEqualTo("a file can be skipped by its consumer before the API gets its body");
    }

    @Test
    void keysTheFileByItsPathSoAnIdempotentConsumerByNameDoesNotMatchIt() {
        // Camel keys the file by its absolute path (GenericFileConsumer.notUnique), while ${header.CamelFileName} is
        // the relative name, so the two keys do not meet in a repository both use
        Repository r = Repository.persistent("r");
        FileConsumerModel consumer = new FileConsumerModel("in").option("idempotent", "true").idempotentRepository(r);
        VerifyRoute route = VerifyRoute.of(consumer, new IdempotentConsumerModel("${header.CamelFileName}", r, API));

        Walk walk = new Walk(route, ONE).take(Event.Read.class).take(Event.KeyStored.class);

        assertThat(walk.keys("r")).containsEntry("in/f1", "f1").containsEntry("f1", "f1");
        Result result = Verifier.check(route, ONE.withCrashes(0));
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.OK);
        assertThat(result.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.OK);
    }

    @Test
    void storesTheNameOnCompletionWithoutIdempotentEager() {
        FileConsumerModel consumer = new FileConsumerModel("in").option("idempotent", "true").option("idempotentEager", "false")
                .idempotentRepository(Repository.persistent("names"));

        Walk walk = walk(consumer).take(Event.Read.class).take(Event.Done.class);
        assertThat(walk.keys("names")).isEmpty();

        walk.take(Event.NameStored.class);

        assertThat(walk.events).hasSize(2).last().isInstanceOf(Event.Moved.class);
        assertThat(walk.keys("names")).containsEntry("in/f1", "f1");
    }

    @Test
    void checksARepositoryThatMayBeEitherBothWays() {
        // noop=true with idempotent names: persistent names lose the file of a crash, names in memory read it again
        FileConsumerModel consumer = new FileConsumerModel("in").option("noop", "true");
        Result persistent
                = Verifier.check(VerifyRoute.of(consumer.idempotentRepository(Repository.persistent("names")), API), ONE);
        Result memory = Verifier.check(VerifyRoute.of(consumer.idempotentRepository(Repository.memory("names")), API), ONE);
        Result either = Verifier.check(VerifyRoute.of(consumer.idempotentRepository(
                Repository.either("names", "its bean is not declared in the route files")), API), ONE);

        assertThat(persistent.guarantee()).isEqualTo("at most once");
        assertThat(memory.guarantee()).isEqualTo("at least once");
        // each verdict is the worse of the two answers
        assertThat(either.verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        assertThat(either.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.FAILED);
        assertThat(either.guarantee()).isEqualTo("none");
        assertThat(either.condition(Property.NO_LOSS)).isEqualTo("with names persistent");
        assertThat(either.condition(Property.NO_DUPLICATE_EFFECT)).isEqualTo("with names in memory");
        assertThat(either.story(Property.NO_LOSS)).isEqualTo(persistent.story(Property.NO_LOSS));
        assertThat(either.story(Property.NO_DUPLICATE_EFFECT)).isEqualTo(memory.story(Property.NO_DUPLICATE_EFFECT));
        assertThat(either.answers()).containsOnlyKeys("persistent repository", "memory repository");
    }

    @Test
    void removesTheNameOfAFailedFile() {
        FileConsumerModel consumer = new FileConsumerModel("in").option("idempotent", "true")
                .idempotentRepository(Repository.persistent("names"));

        Walk walk = walk(consumer).take(Event.Read.class).take(Event.CallFailed.class).take(Event.NameRemoved.class);

        assertThat(walk.keys("names")).isEmpty();
        assertThat(walk.next()).contains("Read");
    }

    @Test
    void leavesTheFileWithNoopAndSkipsItAfterwards() {
        FileConsumerModel consumer = new FileConsumerModel("in").option("noop", "true")
                .idempotentRepository(Repository.persistent("names"));

        Walk walk = walk(consumer).take(Event.Read.class).take(Event.Done.class).take(Event.Stays.class);

        assertThat(walk.state.inbox()).containsExactly("f1");
        assertThat(walk.next()).doesNotContain("Read");
        assertThat(Verifier.check(VerifyRoute.of(consumer, API), ONE.withCrashes(0)).guarantee()).isEqualTo("effectively once");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "preMove=.work | preMove: the file is moved before the route runs",
            "noop=true | noop=true without an idempotentRepository",
            "noop=true,idempotent=true | noop=true without an idempotentRepository",
            "readLock=markerFile,readLockDeleteOrphanLockFiles=false | a crash leaves the .camelLock file",
            "readLock=changed,readLockDeleteOrphanLockFiles=false | readLock=changed with readLockDeleteOrphanLockFiles=false",
            "readLock=rename | (CAMEL-27913)",
            "readLock=fileLock,readLockDeleteOrphanLockFiles=false | readLock=fileLock with readLockDeleteOrphanLockFiles=false",
            "readLock=idempotent | the read locks that use an idempotent repository are not in the file model",
            "idempotent=true,idempotentKey=${file:name}-${file:size} | idempotentKey: the file model keys" })
    void doesNotCheckWhatTheModelCannotRepresent(String options, String rule) {
        FileConsumerModel consumer = new FileConsumerModel("in");
        for (String option : options.split(",")) {
            String[] nameValue = option.split("=");
            consumer = consumer.option(nameValue[0], nameValue[1]);
        }

        Result result = Verifier.check(VerifyRoute.of(consumer, API), ONE);

        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.NOT_CHECKED);
        assertThat(result.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.NOT_CHECKED);
        assertThat(result.limitations()).singleElement().asString().startsWith(consumer.text() + ": ").contains(rule);
        assertThat(TextReport.render(VerifyRoute.of(consumer, API), ONE)).contains("NoLoss              n/a      not checked");
    }

    @Test
    void noopWithoutIdempotentIsNotChecked() {
        FileConsumerModel consumer = new FileConsumerModel("in").option("noop", "true").option("idempotent", "false");

        Result result = Verifier.check(VerifyRoute.of(consumer, API), ONE);

        assertThat(result.limitations()).singleElement().asString().contains("read again on every poll");
    }

    @Test
    void theReadLocksThatCleanUpTheirMarkerAreChecked() {
        FileConsumerModel markerFile = new FileConsumerModel("in").option("readLock", "markerFile");
        FileConsumerModel rename
                = new FileConsumerModel("in").option("readLock", "rename").option("readLockMarkerFile", "false");
        FileConsumerModel fileLock = new FileConsumerModel("in").option("readLock", "fileLock");

        assertThat(Verifier.check(VerifyRoute.of(markerFile, API), ONE).limitations()).isEmpty();
        assertThat(Verifier.check(VerifyRoute.of(rename, API), ONE).limitations()).isEmpty();
        assertThat(Verifier.check(VerifyRoute.of(fileLock, API), ONE).limitations()).isEmpty();
    }
}
