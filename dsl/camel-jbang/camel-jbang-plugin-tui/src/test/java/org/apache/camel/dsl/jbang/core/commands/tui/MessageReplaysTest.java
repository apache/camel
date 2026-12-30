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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import org.apache.camel.dsl.jbang.core.commands.action.CallsComparison;
import org.apache.camel.dsl.jbang.core.commands.action.CallsComparison.Change;
import org.apache.camel.dsl.jbang.core.commands.action.CallsComparison.Kind;
import org.apache.camel.dsl.jbang.core.commands.action.CallsComparison.State;
import org.apache.camel.dsl.jbang.core.commands.action.CallsComparison.Step;
import org.apache.camel.dsl.jbang.core.commands.action.MessageReplay.Result;
import org.apache.camel.dsl.jbang.core.commands.action.ReplyComparison.Difference;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The replays of the Replay screen (CAMEL-29031).
 */
class MessageReplaysTest {

    static final String SHIPPING = "http://localhost:8080/shipping?httpMethod=POST";

    private final List<MessageReplays.Request> replayed = new ArrayList<>();
    private final List<Runnable> tasks = new ArrayList<>();
    private final List<String> notifications = new ArrayList<>();
    private List<Result> results = List.of(same("001"), changed("002"));
    private Exception failure;

    private final MessageReplays replays = new MessageReplays(this::replay, tasks::add);

    static Result same(String message) {
        return new Result(
                message, Result.SAME, List.of(), null, null, List.of(), List.of(),
                List.of(new Step("sql://select?dataSource=%23ds", State.SAME), new Step(SHIPPING, State.SAME)));
    }

    static Result changed(String message) {
        return new Result(
                message, Result.DIFFERENT,
                List.of(new Difference("body /items/0/id", "1", "2", SHIPPING),
                        new Difference("header region", "EU", "US", SHIPPING)),
                null, "POST /orders", List.of(), List.of(), List.of(new Step(SHIPPING, State.DIFFERENT)));
    }

    static Result newCall(String message) {
        return new Result(
                message, Result.DIFFERENT, List.of(), null, null, List.of(),
                List.of(new Change("http://localhost:8080/charge?a=b", Kind.NEW), new Change("file://audit", Kind.GONE)),
                List.of(new Step("file://audit", State.GONE), new Step("http://localhost:8080/charge?a=b", State.NEW)));
    }

    static MessageReplays.Request request(String... ignore) {
        return new MessageReplays.Request(
                "1234", "shop", "orders", Path.of("recordings", "orders"), "recorded", List.of(ignore));
    }

    private void replay(MessageReplays.Request request, Predicate<Result> each) throws Exception {
        replayed.add(request);
        for (Result result : results) {
            if (!each.test(result)) {
                return;
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private void execute() {
        tasks.remove(0).run();
    }

    @Test
    void theReportOfAReplay() {
        replays.setNotifier((message, error) -> notifications.add(message + " " + error));
        assertThat(replays.isEmpty()).isTrue();

        MessageReplays.Run run = replays.run(request(), 2);
        assertThat(replays.isBusy()).isTrue();
        assertThat(run.isEnded()).isFalse();
        execute();

        assertThat(replays.isBusy()).isFalse();
        assertThat(run.results()).extracting(Result::message).containsExactly("001", "002");
        assertThat(run.same()).isEqualTo(1);
        assertThat(run.different()).isEqualTo(1);
        assertThat(run.before()).isEqualTo(-1);
        assertThat(notifications).containsExactly("Replay to orders: 1 of 2 the same true");
    }

    @Test
    void oneReplayAtATime() {
        replays.setNotifier((message, error) -> notifications.add(message + " " + error));
        MessageReplays.Run run = replays.run(request(), 2);

        assertThat(replays.run(request(), 2)).isSameAs(run);
        assertThat(tasks).hasSize(1);
        assertThat(notifications).containsExactly("A replay is running true");
    }

    @Test
    void anIgnoredValueIsLeftOutNowAndTheNextTime() {
        replays.run(request(), 2);
        execute();
        List<Difference> differences = replays.current().results().get(1).differences();

        assertThat(replays.ignore(differences.get(0))).isEqualTo("/items/*/id");
        assertThat(replays.current().different()).isEqualTo(1);
        assertThat(replays.ignore(differences.get(1))).isEqualTo("header:region");

        Result result = replays.current().results().get(1);
        assertThat(result.status()).isEqualTo(Result.SAME);
        assertThat(result.differences()).isEmpty();
        assertThat(result.steps()).extracting(CallsComparison.Step::state).containsExactly(State.SAME);
        assertThat(replays.ignore(new Difference("body", "a", "b", null))).isNull();

        replays.rerun();
        execute();
        assertThat(replayed.get(1).ignore()).containsExactly("/items/*/id", "header:region");
        assertThat(replays.current().same()).isEqualTo(2);
        assertThat(replays.current().before()).isEqualTo(2);
    }

    @Test
    void aCallThatIsNewIsNotTheSameWithoutItsValues() {
        assertThat(newCall("001").ignoring(List.of("/id")).status()).isEqualTo(Result.DIFFERENT);
    }

    @Test
    void stopsAfterTheMessage() {
        MessageReplays.Run run = replays.run(request(), 2);
        run.stop();
        execute();

        assertThat(run.results()).hasSize(1);
        assertThat(MessageReplays.summary(run)).isEqualTo("1 of 1 the same (stopped)");
    }

    @Test
    void aReplayThatRefusesSaysWhyAndKeepsWhatWasBefore() {
        replays.setNotifier((message, error) -> notifications.add(message + " " + error));
        replays.run(request(), 2);
        execute();

        results = List.of();
        failure = CliException.usage("Route orders calls systems that are not stubbed:\n  sql:select");
        MessageReplays.Run refused = replays.rerun();
        execute();
        assertThat(refused.error()).contains("sql:select");
        assertThat(refused.isEnded()).isTrue();
        assertThat(notifications).last()
                .isEqualTo("Replay to orders: Route orders calls systems that are not stubbed: true");

        results = List.of(same("001"), same("002"));
        failure = null;
        assertThat(replays.rerun().before()).isEqualTo(1);
    }
}
