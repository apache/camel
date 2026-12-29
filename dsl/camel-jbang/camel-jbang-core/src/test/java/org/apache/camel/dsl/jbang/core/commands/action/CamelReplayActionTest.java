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
package org.apache.camel.dsl.jbang.core.commands.action;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.CommandLineTestHelper;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CAMEL-28994: camel cmd replay sends the recorded messages again, and compares the answers.
 */
@ExtendWith(MockitoExtension.class)
class CamelReplayActionTest extends ActionCommandTestSupport {

    @TempDir
    Path dir;

    // the messages the integration got
    private final List<JsonObject> sent = new ArrayList<>();
    private JsonObject structure = ExternalCallsTest.structure(
            ExternalCallsTest.route("orders", "direct:orders", ExternalCallsTest.to("log:x")));

    @BeforeEach
    void theIntegration() throws Exception {
        JsonObject status = ExternalCallsTest.status(Map.of(), Map.of());
        status.put("context", new JsonObject(Map.of("name", "shop")));
        writeStatusFile(TEST_PID, status);
    }

    private int replay(Map<String, String> answers, String... args) throws Exception {
        CamelReplayAction command = new CamelJBangMain().withPrinter(printer).command(new CamelReplayAction());
        CommandLineTestHelper.parse(command, args);
        return callWithResponses(command, action -> {
            if ("route-structure".equals(action.getString("action"))) {
                return structure;
            }
            sent.add(action);
            String name = Path.of(action.getString("body").substring(5)).getFileName().toString();
            return answer(answers.get(name));
        });
    }

    /** The answer of the integration with a body, or with the exception after a !, or a timeout for null. */
    private static JsonObject answer(String body) {
        JsonObject jo = new JsonObject();
        jo.put("endpoint", "direct://orders");
        if (body == null) {
            jo.put("status", "timeout");
        } else if (body.startsWith("!")) {
            jo.put("status", "error");
            jo.put("exception", new JsonObject(Map.of("type", "a.B", "message", body.substring(1))));
        } else {
            jo.put("status", "success");
            jo.put("message", TraceRecorderTest.trace(false, "orders", "E9", body, Map.of()).getMap("message"));
        }
        return jo;
    }

    private void record(int number, String message, String reply) throws Exception {
        TraceRecorder.write(dir, number, new TraceRecorder.Message("E" + number, message, Map.of("country", "DK"), null));
        if (reply != null) {
            TraceRecorder.writeReply(dir, number, reply.startsWith("!")
                    ? new TraceRecorder.Reply(null, Map.of(), "a.B", reply.substring(1), null)
                    : new TraceRecorder.Reply(reply, Map.of(), null, null, null));
        }
    }

    @Test
    void theSameAnswers() throws Exception {
        record(1, "{\"id\": 1}", "{\"total\": 5, \"at\": 1}");
        record(2, "{\"id\": 2}", "!No quantity");

        int exit = replay(Map.of("001.json", "{\"at\": 2, \"total\": 5}", "002.json", "!No quantity"),
                "shop", "--endpoint=orders", "--from=" + dir, "--ignore=/at", "--timeout=5s");

        assertThat(exit).isEqualTo(CliExitCode.OK);
        assertThat(printer.getStdout().lines().map(String::stripTrailing))
                .containsExactly("001  same", "002  same", "2 of 2 the same");
        // the answers of the recording are not messages to send
        assertThat(sent).hasSize(2);
        JsonObject first = sent.get(0);
        assertThat(first.getString("endpoint")).isEqualTo("orders");
        assertThat(first.getString("exchangePattern")).isEqualTo("InOut");
        assertThat(first.getLong("pollTimeout")).isEqualTo(5000);
        assertThat(first.getString("body")).isEqualTo("file:" + dir.resolve("001.json").toAbsolutePath());
        assertThat(first.getCollection("headers").toString()).contains("country").contains("DK");
    }

    @Test
    void otherAnswers() throws Exception {
        record(1, "{\"id\": 1}", "{\"total\": 120.50}");
        record(2, "{\"id\": 2}", null);
        record(3, "{\"id\": 3}", "x".repeat(100));
        record(4, "{\"id\": 4}", "ok");

        int exit = replay(Map.of("001.json", "{\"total\": 99.00}", "003.json", "y"),
                "shop", "--endpoint=direct:orders", "--from=" + dir);

        assertThat(exit).isEqualTo(CliExitCode.FAILURE);
        assertThat(printer.getStdout().lines()).containsExactly(
                "001  different",
                "     body /total",
                "       recorded  120.50",
                "       now       99.00",
                "002  skipped (no answer was recorded)",
                "003  different",
                "     body",
                "       recorded  " + "x".repeat(60) + "...",
                "       now       y",
                "004  different (no answer within 20000 millis)",
                "0 of 3 the same (1 skipped)");
    }

    @Test
    void theOutcomeAsJson() throws Exception {
        record(1, "{\"id\": 1}", "{\"total\": 1}");

        int exit = replay(Map.of("001.json", "{\"total\": 2}"), "shop", "--endpoint=orders", "--from=" + dir, "--json");

        assertThat(exit).isEqualTo(CliExitCode.FAILURE);
        assertThat(Jsoner.deserialize(printer.getStdout(), (JsonObject) null).toJson()).isEqualTo(
                "{\"route\":\"orders\",\"messages\":1,\"same\":0,\"different\":1,\"skipped\":0,\"results\":[{\"message\":\"001\","
                                                                                                  + "\"status\":\"different\",\"differences\":[{\"where\":\"body \\/total\",\"recorded\":\"1\",\"now\":\"2\"}]}]}");
    }

    @Test
    void refusesToCallExternalSystems() throws Exception {
        structure = ExternalCallsTest.structure(ExternalCallsTest.route("orders", "direct:orders",
                ExternalCallsTest.to("sql:insert into orders"), ExternalCallsTest.to("smtp:mail")));
        record(1, "{\"id\": 1}", "ok");

        assertThatThrownBy(() -> replay(Map.of("001.json", "ok"), "shop", "--endpoint=orders", "--from=" + dir))
                .isInstanceOfSatisfying(CliException.class, e -> assertThat(e.getExitCode()).isEqualTo(CliExitCode.USAGE))
                .hasMessage("""
                        Route orders calls systems that are not stubbed, and a replay would call them for real:
                          sql:insert into orders
                          smtp:mail
                        Start the integration with --stub=sql,smtp, or add --allow-remote to call them""");
        assertThat(sent).isEmpty();

        assertThat(replay(Map.of("001.json", "ok"), "shop", "--endpoint=orders", "--from=" + dir, "--allow-remote")).isZero();
        assertThat(sent).hasSize(1);
    }

    @Test
    void usageErrors() throws Exception {
        record(1, "{\"id\": 1}", null);

        assertThatThrownBy(() -> replay(Map.of(), "shop", "--endpoint=orders", "--from=" + dir))
                .isInstanceOf(CliException.class).hasMessageContaining("has no recorded answers")
                .hasMessageContaining("--with-reply");
        assertThatThrownBy(() -> replay(Map.of(), "shop", "--endpoint=orders", "--from=" + dir.resolve("nope")))
                .isInstanceOf(CliException.class).hasMessageContaining("does not exist");
        assertThatThrownBy(() -> replay(Map.of(), "shop", "--endpoint=orders", "--from=" + dir, "--ignore=at"))
                .isInstanceOf(CliException.class).hasMessageContaining("such as /createdAt");
        record(2, "{\"id\": 2}", "ok");
        assertThatThrownBy(() -> replay(Map.of(), "shop", "--endpoint=order", "--from=" + dir))
                .isInstanceOfSatisfying(CliException.class,
                        e -> assertThat(e.getExitCode()).isEqualTo(CliExitCode.NOT_FOUND))
                .hasMessageContaining("The routes are: orders");
        assertThat(sent).isEmpty();
    }
}
