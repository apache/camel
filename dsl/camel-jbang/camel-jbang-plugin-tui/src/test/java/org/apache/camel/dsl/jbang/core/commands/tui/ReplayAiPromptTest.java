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

import java.util.List;
import java.util.stream.IntStream;

import org.apache.camel.dsl.jbang.core.commands.action.MessageReplay.Result;
import org.apache.camel.dsl.jbang.core.commands.action.ReplyComparison.Difference;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ReplayAiPromptTest {

    private static String question(Result asked, Result... others) {
        return question(MessageReplaysTest.request(), asked, others);
    }

    private static String question(MessageReplays.Request replay, Result asked, Result... others) {
        MessageReplays replays = new MessageReplays((request, each) -> {
            each.test(asked);
            List.of(others).forEach(each::test);
        }, Runnable::run);
        MessageReplays.Run run = replays.run(replay, others.length + 1);

        IntegrationInfo info = new IntegrationInfo();
        RouteInfo route = new RouteInfo();
        route.routeId = "orders";
        route.source = "shop.camel.yaml:3";
        info.routes.add(route);
        return ReplayAiPrompt.of(info, run, run.results().get(0), "recordings/orders");
    }

    @Test
    void theValuesThatAreDifferent() {
        assertThat(question(MessageReplaysTest.changed("002"), MessageReplaysTest.same("001"),
                MessageReplaysTest.newCall("003")))
                .contains("why route orders of the integration shop")
                .contains("I replayed the recording recordings/orders: 1 of 3 the same.")
                .contains("The route is at shop.camel.yaml:3.")
                .contains("Message 002 (POST /orders) is different:")
                .contains("- sent to http://localhost:8080/shipping, body /items/0/id: recorded `1`, now `2`")
                .contains("- sent to http://localhost:8080/shipping, header region: recorded `EU`, now `US`")
                .contains("These messages are different too: 003.")
                .contains("tui_replay_messages with routeId orders and folder recordings/orders")
                .contains("make no changes to the files unless I agree");
    }

    @Test
    void whatTheUserIgnores() {
        assertThat(question(MessageReplaysTest.request("/createdAt", "header:orderTime"), MessageReplaysTest.changed("002")))
                .contains("and folder recordings/orders and ignore /createdAt,header:orderTime tells whether");
    }

    @Test
    void theCallsThatAreNewOrGone() {
        assertThat(question(MessageReplaysTest.newCall("003")))
                .contains("- it now calls http://localhost:8080/charge, which was not recorded")
                .contains("- it no longer calls file:audit")
                .doesNotContain("different too");
    }

    @Test
    void aBigMessageDoesNotFloodTheQuestion() {
        List<Difference> many = IntStream.range(0, 25)
                .mapToObj(i -> new Difference("body /" + i, "x".repeat(5000), "y\n  y", null)).toList();

        assertThat(question(new Result("001", Result.DIFFERENT, many, null, null, List.of(), List.of(), List.of())))
                .contains("- the answer, body /9: recorded `xxx")
                .contains("now `y y`")
                .doesNotContain("body /10")
                .contains("- and 15 more values")
                .hasSizeLessThan(6000);
    }
}
