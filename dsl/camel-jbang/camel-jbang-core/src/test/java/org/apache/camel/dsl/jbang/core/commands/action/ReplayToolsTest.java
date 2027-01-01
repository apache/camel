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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.camel.dsl.jbang.core.commands.ai.MessageToolsListener;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolContext;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolExecutionException;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolRegistry;
import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CAMEL-29030: the tools of the AI agents that record the messages of a route, and replay them.
 */
class ReplayToolsTest extends ActionCommandTestSupport {

    // where the integration runs
    @TempDir
    Path dir;

    private final ToolContext ctx = new ToolContext();
    // the actions that the integration took, without those that only read
    private final List<JsonObject> actions = new ArrayList<>();
    private JsonObject structure = ExternalCallsTest.structure(
            ExternalCallsTest.route("orders", "direct:orders", ExternalCallsTest.to("log:x")));
    private String answer = "{\"total\": 5}";

    @BeforeEach
    void theIntegration() throws Exception {
        ctx.selectProcess(TEST_PID);
        status(true);
    }

    private void status(boolean tracing) throws Exception {
        JsonObject status = ExternalCallsTest.status(Map.of(), Map.of());
        status.put("context", new JsonObject(Map.of("name", "shop")));
        status.put("runtime", new JsonObject(Map.of("directory", dir.toString())));
        status.put("routes", new JsonArray(List.of(new JsonObject(Map.of("routeId", "orders")))));
        status.put("trace", new JsonObject(Map.of("enabled", tracing)));
        writeStatusFile(TEST_PID, status);
    }

    private JsonObject call(String tool, Map<String, String> args) throws Exception {
        Object[] result = new Object[1];
        callWithResponses(() -> {
            result[0] = ToolRegistry.execute(tool, ctx, args);
            return 0;
        }, action -> {
            if ("route-structure".equals(action.getString("action"))) {
                return structure;
            }
            actions.add(action);
            if (!"send".equals(action.getString("action"))) {
                return CONFIRMED;
            }
            JsonObject jo = new JsonObject();
            jo.put("endpoint", "direct://orders");
            jo.put("status", "success");
            jo.put("message", TraceRecorderTest.trace(false, "orders", "E9", answer, Map.of()).getMap("message"));
            return jo;
        });
        return (JsonObject) Jsoner.deserialize(result[0].toString());
    }

    private static void traced(String... ids) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (String id : ids) {
            sb.append(TraceRecorderTest.line(
                    TraceRecorderTest.trace(true, "orders", id, "{\"id\": 1}", Map.of("Authorization", "Bearer abc")),
                    TraceRecorderTest.last("orders", id, "{\"total\": 5}", Map.of(), null))).append('\n');
        }
        Files.writeString(CommandLineHelper.getCamelDir().resolve(TEST_PID + "-trace.json"), sb);
    }

    @Test
    void recordAndReplay() throws Exception {
        traced("E1", "E2");

        JsonObject recorded = call("record_messages", Map.of("routeId", "orders"));

        assertThat(recorded.getString("folder")).isEqualTo("recordings/orders");
        assertThat(recorded.getInteger("saved")).isEqualTo(2);
        assertThat(recorded.getInteger("withAnswer")).isEqualTo(2);
        assertThat(recorded).containsKeys("tracing", "next").doesNotContainKeys("notSaved", "withoutAnswer", "notReplayed");
        assertThat(recorded.getString("note")).contains("do not commit recordings/orders");
        // tracing was on already: it is left as it was
        assertThat(actions).isEmpty();
        Path folder = dir.resolve("recordings/orders");
        assertThat(folder.resolve("001.json")).hasContent("{\"id\": 1}");
        // masked unless the call says otherwise
        assertThat(folder.resolve("001.properties")).content().doesNotContain("abc");

        JsonObject same = call("replay_messages", Map.of("routeId", "orders", "folder", "recordings/orders"));
        assertThat(same.getInteger("messages")).isEqualTo(2);
        assertThat(same.getInteger("same")).isEqualTo(2);
        assertThat(same).doesNotContainKeys("results", "next", "notShown");

        answer = "{\"total\": 6}";
        JsonObject different = call("replay_messages",
                Map.of("routeId", "orders", "folder", "recordings/orders", "messages", "2"));
        assertThat(different.getInteger("messages")).isEqualTo(1);
        assertThat(different.getInteger("different")).isEqualTo(1);
        assertThat(different.getCollection("results").toString()).contains("002", "body /total", "5", "6");

        assertThat(call("replay_messages",
                Map.of("routeId", "orders", "folder", "recordings/orders", "ignore", "/total")).getInteger("same"))
                .isEqualTo(2);
    }

    @Test
    void theUserFollowsTheToolsAndStopsThem() throws Exception {
        List<String> told = new ArrayList<>();
        ctx.setMessageToolsListener(new MessageToolsListener() {
            @Override
            public Recording recording(long pid, MessageRecording.Options options, String folder) {
                told.add("record " + options.route() + " to " + folder);
                return new Recording() {
                    @Override
                    public boolean saved(int saved) {
                        told.add("saved " + saved);
                        return false;
                    }

                    @Override
                    public void ended(int withReply) {
                        told.add("recorded " + withReply);
                    }
                };
            }

            @Override
            public Replaying replaying(long pid, MessageReplay.Options options, List<String> messages, boolean all) {
                told.add("replay " + messages + " " + all);
                return new Replaying() {
                    @Override
                    public boolean test(MessageReplay.Result result) {
                        told.add(result.message() + " " + result.status());
                        return false;
                    }

                    @Override
                    public void ended(String error) {
                        told.add("replayed " + error);
                    }
                };
            }
        });
        traced("E1", "E2", "E3");

        // it would wait for more messages
        JsonObject recorded = call("record_messages", Map.of("routeId", "orders", "seconds", "100"));
        assertThat(recorded.getInteger("saved")).isEqualTo(3);
        assertThat(recorded.getString("stopped")).isEqualTo("The user stopped the recording");
        assertThat(told).containsExactly("record orders to recordings/orders", "saved 3", "saved 3", "recorded 3");

        told.clear();
        JsonObject replayed = call("replay_messages", Map.of("routeId", "orders", "folder", "recordings/orders"));
        assertThat(replayed.getInteger("messages")).isEqualTo(1);
        assertThat(replayed.getString("stopped")).startsWith("The user stopped the replay before 002-003:");
        assertThat(replayed).doesNotContainKey("next");
        assertThat(told).containsExactly("replay [001, 002, 003] true", "001 same", "replayed null");

        told.clear();
        structure = ExternalCallsTest.structure(
                ExternalCallsTest.route("orders", "direct:orders", ExternalCallsTest.to("sql:insert into orders")));
        assertThatThrownBy(() -> call("replay_messages",
                Map.of("routeId", "orders", "folder", "recordings/orders", "messages", "2")))
                .isInstanceOf(ToolExecutionException.class);
        assertThat(told).hasSize(2).first().isEqualTo("replay [002] false");
        assertThat(told.get(1)).startsWith("replayed ").contains("sql:insert into orders");
    }

    @Test
    void aSecondRecordingHasItsOwnFolder() throws Exception {
        traced("E1");
        call("record_messages", Map.of("routeId", "orders", "mask", "false"));
        assertThat(dir.resolve("recordings/orders/001.properties")).content().contains("abc");

        assertThat(call("record_messages", Map.of("routeId", "orders")).getString("folder")).isEqualTo("recordings/orders-2");
        assertThatThrownBy(() -> call("record_messages", Map.of("routeId", "orders", "folder", "recordings/orders")))
                .isInstanceOf(ToolExecutionException.class).hasMessageContaining("has messages already");
    }

    @Test
    void nothingToRecordSaysWhatToDo() throws Exception {
        assertThatThrownBy(() -> call("record_messages", Map.of("routeId", "orders")))
                .isInstanceOf(ToolExecutionException.class)
                .hasMessageContaining("send messages to the route").hasMessageNotContaining("tracing is off");
        status(false);
        assertThatThrownBy(() -> call("record_messages", Map.of("routeId", "orders")))
                .isInstanceOf(ToolExecutionException.class)
                .hasMessageContaining("tracing is off, turn it on with trace_control");
        assertThatThrownBy(() -> call("record_messages", Map.of("routeId", "order")))
                .isInstanceOf(ToolExecutionException.class).hasMessage("No route with the id order. The routes are: orders");
        assertThatThrownBy(() -> call("record_messages", Map.of("routeId", "orders", "folder", "../elsewhere")))
                .isInstanceOf(ToolExecutionException.class).hasMessageContaining("must be inside the directory");
        assertThatThrownBy(() -> call("record_messages", Map.of("routeId", "orders", "seconds", "600")))
                .isInstanceOf(ToolExecutionException.class).hasMessage("seconds must be at most 120, was: 600");
        assertThat(actions).isEmpty();
    }

    @Test
    void waitingForMessagesTurnsTracingOn() throws Exception {
        status(false);
        // of an earlier recording
        traced("E1");

        assertThatThrownBy(() -> call("record_messages", Map.of("routeId", "orders", "seconds", "5")))
                .isInstanceOf(ToolExecutionException.class).hasMessage("No messages came to route orders in 5 seconds");
        assertThat(actions).first().satisfies(a -> {
            assertThat(a.getString("action")).isEqualTo("trace");
            assertThat(a.getString("enabled")).isEqualTo("true");
        });
    }

    @Test
    void aReplayDoesNotCallTheRealSystems() throws Exception {
        traced("E1");
        call("record_messages", Map.of("routeId", "orders"));
        structure = ExternalCallsTest.structure(ExternalCallsTest.route("orders", "direct:orders",
                ExternalCallsTest.to("sql:insert into orders"), ExternalCallsTest.to("smtp:mail")));

        assertThatThrownBy(() -> call("replay_messages", Map.of("routeId", "orders", "folder", "recordings/orders")))
                .isInstanceOf(ToolExecutionException.class)
                .hasMessageContaining("sql:insert into orders")
                .hasMessageContaining("--stub=sql,smtp: stop it with camel_control")
                .hasMessageContaining("is for the user to decide");
        // there is no argument for it either
        assertThatThrownBy(() -> call("replay_messages",
                Map.of("routeId", "orders", "folder", "recordings/orders", "allow-remote", "true", "allowRemote", "true")))
                .isInstanceOf(ToolExecutionException.class);
        assertThat(actions).isEmpty();
    }

    @Test
    void aReplayWithoutARecording() {
        assertThatThrownBy(() -> call("replay_messages", Map.of("routeId", "orders", "folder", "recordings/orders")))
                .isInstanceOf(ToolExecutionException.class).hasMessageContaining("There is no recording in ")
                .hasMessageEndingWith("record messages of the route with record_messages first");
        assertThatThrownBy(() -> call("replay_messages", Map.of("routeId", "orders")))
                .isInstanceOf(ToolExecutionException.class).hasMessage("folder is required");
    }
}
