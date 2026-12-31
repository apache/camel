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
package org.apache.camel.dsl.jbang.core.commands;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.camel.dsl.jbang.core.commands.ai.AppFeatures;
import org.apache.camel.dsl.jbang.core.commands.ai.ChaosExplorePlaybook;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolConfirms;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolGroups;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolRegistry;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-25676: camel ask gives a local model the core tools and a hosted one the full set, and asks before the calls
 * that reach beyond the integration, may destroy data or run code; a call the user does not confirm does not run.
 */
class AskToolsTest {

    private static final String ROUTE = """
            - route:
                from:
                  uri: timer:tick
                  steps:
                    - log:
                        message: hello
            """;

    @TempDir
    Path dir;

    private final List<ToolConfirms.Call> asked = new ArrayList<>();

    private AskTools tools(boolean confirm) {
        return new AskTools(-1, call -> {
            asked.add(call);
            return confirm;
        });
    }

    @Test
    void aLocalModelGetsTheCoreTools() {
        List<String> core = tools(true).toolNames(true);

        assertThat(core).contains("camel_get_log", "camel_get_errors", "camel_edit_file", "camel_write_file",
                "get_context", "get_routes", "get_history", "send_message", "cli_exec")
                .doesNotContain("stop_application", "get_thread_dump", "cli_list_commands")
                .hasSizeLessThan(30);
    }

    @Test
    void aHostedModelGetsTheFullSet() {
        AskTools tools = tools(true);
        List<String> full = tools.toolNames(false);

        assertThat(full).contains("stop_application", "get_thread_dump", "camel_catalog_doc", "cli_list_commands",
                "cli_command_help", "cli_exec")
                .doesNotContain("write_file", "read_file", "list_files");
        assertThat(tools.buildToolDefinitions(false)).extracting(LlmClient.ToolDef::name).containsExactlyElementsOf(full);
    }

    @Test
    void theHelpOfACommandHasItsArgumentsAndExamples() {
        String help = tools(true).executeTool("cli_command_help", new JsonObject(Map.of("command", "infra run")));

        assertThat(help).contains("\"arguments\":[{", "\"name\":\"service\"", "\"required\":true", "\"examples\":",
                "camel infra run");
    }

    @Test
    void theChaosPlaybookNamesToolsCamelAskServes() {
        // the playbook once named get_errors, a registry tool camel ask did not offer: the model was told to call a
        // tool it did not have. camel cmd chaos-explore hides chaos_explore_start (the exploration already runs)
        ChaosExplorePlaybook.Tools t = ChaosExplorePlaybook.ASK;
        AskTools tools = tools(true);

        assertThat(tools.toolNames(false)).contains(t.report(), t.suggest(), t.experiment(), t.finish(), t.errors());
        // the chaos tools of a local model depend on the features of the integration, the errors tool is always there
        assertThat(tools.toolNames(true)).contains(t.errors());
    }

    @Test
    void aWriteIsAskedWithItsChangeAndNotWrittenWhenRefused() throws IOException {
        Path file = dir.resolve("tick.camel.yaml");
        Files.writeString(file, ROUTE);
        JsonObject args = new JsonObject(
                Map.of("directory", dir.toString(), "file", "tick.camel.yaml",
                        "content", ROUTE.replace("message: hello", "message: bye")));

        AskTools refusing = tools(false);
        refusing.context().setDefaultDirectory(dir);
        assertThat(refusing.executeTool("camel_write_file", args)).contains("\"status\":\"rejected\"");
        assertThat(asked).singleElement().satisfies(call -> {
            assertThat(call.title()).isEqualTo("change tick.camel.yaml");
            assertThat(call.target()).contains("-            message: hello").contains("+            message: bye");
        });
        assertThat(file).content().contains("message: hello");

        tools(true).executeTool("camel_write_file", args);
        assertThat(file).content().contains("message: bye");
    }

    @Test
    void aWriteOutsideTheProjectShowsTheWholePath() throws IOException {
        Path project = Files.createDirectory(dir.resolve("project"));
        Path elsewhere = Files.createDirectory(dir.resolve("elsewhere"));
        AskTools tools = tools(false);
        tools.context().setDefaultDirectory(project);

        tools.executeTool("camel_write_file", new JsonObject(
                Map.of("directory", elsewhere.toString(), "file", "tick.camel.yaml", "content", ROUTE)));

        assertThat(asked).singleElement().extracting(ToolConfirms.Call::title)
                .isEqualTo("create " + elsewhere.resolve("tick.camel.yaml").toAbsolutePath().normalize());
    }

    @Test
    void aMessageToAnEndpointOutsideTheIntegrationIsNotSentWhenRefused() {
        String result = tools(false).executeTool("send_message",
                new JsonObject(Map.of("endpoint", "kafka:orders", "body", "an order")));

        assertThat(result).contains("rejected").contains("send a message to an endpoint the integration does not have");
        assertThat(asked).hasSize(1);
        // an internal endpoint stays inside the integration: nothing is asked
        asked.clear();
        tools(false).executeTool("send_message", new JsonObject(Map.of("endpoint", "direct:start", "body", "an order")));
        assertThat(asked).isEmpty();
    }

    @Test
    void aRecordingOfMessagesIsAskedFirst() throws IOException {
        AskTools tools = tools(false);
        tools.context().setDefaultDirectory(Files.createDirectory(dir.resolve("project")));

        assertThat(tools.executeTool("record_messages",
                new JsonObject(Map.of("routeId", "orders", "folder", "recordings/orders"))))
                .contains("rejected").contains("record messages of route orders to files");
        assertThat(asked).singleElement().extracting(ToolConfirms.Call::target).isEqualTo("recordings/orders");

        // the user knows when the files get the secrets
        assertThat(asked.get(0).reason()).doesNotContain("not hidden");
        asked.clear();
        tools.executeTool("record_messages", new JsonObject(Map.of("routeId", "orders", "mask", false)));
        assertThat(asked).singleElement().extracting(ToolConfirms.Call::reason).asString()
                .contains("Authorization", "not hidden");

        // the messages of another folder may be anything
        asked.clear();
        assertThat(tools.executeTool("replay_messages",
                new JsonObject(Map.of("routeId", "orders", "folder", "x", "directory", dir.toString())))).contains("rejected");
        assertThat(asked).singleElement().extracting(ToolConfirms.Call::title)
                .isEqualTo("send a file from outside the project");
        asked.clear();
        tools.executeTool("replay_messages", new JsonObject(
                Map.of("routeId", "orders", "folder", "x", "directory", dir.resolve("project").toString())));
        assertThat(asked).isEmpty();
    }

    @Test
    void aCamelCommandThatChangesSomethingIsAskedFirst() {
        assertThat(tools(false).executeTool("cli_exec", new JsonObject(Map.of("command", "camel stop orders"))))
                .contains("rejected");
        assertThat(asked).singleElement().extracting(ToolConfirms.Call::target).isEqualTo("camel stop orders");

        asked.clear();
        tools(false).executeTool("cli_exec", new JsonObject(Map.of("command", "get route")));
        assertThat(asked).isEmpty();
    }

    @Test
    void aCommandThatRunsUntilItIsStoppedIsRefusedWithTheFormThatReturns() {
        assertThat(AskTools.blockingHint(Ask.tokenizeCommand("run hello.yaml"))).contains("add --background");
        assertThat(AskTools.blockingHint(Ask.tokenizeCommand("run hello.yaml --background"))).isNull();
        assertThat(AskTools.blockingHint(Ask.tokenizeCommand("run hello.yaml --max-seconds=10"))).isNull();
        assertThat(AskTools.blockingHint(Ask.tokenizeCommand("log orders"))).contains("add --follow=false");
        assertThat(AskTools.blockingHint(Ask.tokenizeCommand("log orders --follow=false"))).isNull();
        assertThat(AskTools.blockingHint(Ask.tokenizeCommand("log orders --duration=5s"))).isNull();
        // trace and receive follow when they dump
        assertThat(AskTools.blockingHint(Ask.tokenizeCommand("trace orders"))).isNull();
        assertThat(AskTools.blockingHint(Ask.tokenizeCommand("trace orders --action=dump"))).contains("--follow=false");
        assertThat(AskTools.blockingHint(Ask.tokenizeCommand("cmd receive --action dump"))).contains("--follow=false");
        assertThat(AskTools.blockingHint(Ask.tokenizeCommand("get route --watch"))).contains("--duration");
        assertThat(AskTools.blockingHint(Ask.tokenizeCommand("infra run kafka"))).contains("add --background");
        assertThat(AskTools.blockingHint(Ask.tokenizeCommand("shell"))).contains("needs a terminal of its own");
        assertThat(AskTools.blockingHint(Ask.tokenizeCommand("export --clean-dir --dir=out"))).contains("add --yes");
        assertThat(AskTools.blockingHint(Ask.tokenizeCommand("get route --json"))).isNull();

        String answer = tools(false).executeTool("cli_exec", new JsonObject(Map.of("command", "camel log orders")));
        assertThat(answer).contains("\"status\":\"refused\"").contains("--follow=false");
        assertThat(asked).isEmpty();
    }

    @Test
    void codeSqlThatChangesDataAndStoppingTheIntegrationAreAsked() {
        AskTools tools = tools(false);

        assertThat(tools.executeTool("camel_eval_expression",
                new JsonObject(Map.of("language", "groovy", "expression", "1 + 1")))).contains("rejected");
        assertThat(tools.executeTool("execute_sql", new JsonObject(Map.of("query", "DELETE FROM orders"))))
                .contains("rejected");
        assertThat(tools.executeTool("camel_control", new JsonObject(Map.of("action", "stop")))).contains("rejected");
        assertThat(tools.executeTool("stop_application", new JsonObject())).contains("rejected");
        assertThat(asked).hasSize(4);
    }

    @Test
    void anArgumentNamedAsAnotherToolNamesItRunsAndTheAnswerSaysTheName() {
        // CAMEL-26399: models carry the argument names of one tool over to the next
        AskTools tools = tools(true);
        tools.context().setDefaultDirectory(dir);

        String found = tools.executeTool("camel_catalog_find", new JsonObject(Map.of("query", "mqtt")));
        assertThat(found).startsWith("{\"argumentNote\":\"term is the argument name (got query)\"")
                .contains("\"term\":\"mqtt\"").doesNotContain("error");

        String validated = tools.executeTool("camel_validate_source",
                new JsonObject(Map.of("filename", "tick.camel.yaml", "source", ROUTE)));
        assertThat(validated)
                .contains("\"argumentNote\":\"file is the argument name (got filename); content is the argument name"
                          + " (got source)\"")
                .contains("\"valid\":true");
    }

    @Test
    void theToolGroupsSayTheNamesOfTheSharedTools() {
        assertThat(AskTools.sharedToolNames(
                "HTTP: GET /orders; camel_runtime_http_request calls it, camel_runtime_http_endpoints lists the operations."))
                .isEqualTo("HTTP: GET /orders; http_request calls it, get_http_endpoints lists the operations.");
    }

    @Test
    void thePromptHasTheGuidelinesAndTheCallsThatAreAsked() {
        String prompt = AskTools.buildSystemPrompt(-1, null, true, List.of("SQL: one datasource"));

        assertThat(prompt).contains("YAML DSL shape").contains("read the log (camel_get_log)")
                .contains("Some calls ask the user first").contains("\nThe integration:\n- SQL: one datasource\n")
                .doesNotContain("stop_route").doesNotContain("do not use markdown");
    }

    @Test
    void addingOrChangingAChaosRuleIsAskedFirst() {
        List<ToolConfirms.Call> asked = new ArrayList<>();
        AskTools tools = new AskTools(-1, call -> {
            asked.add(call);
            return false;
        });

        String answer = tools.executeTool("chaos_add",
                new JsonObject(Map.of("rule", "endpoint=kafka:* error rate=0.5", "name", "orders")));

        // not confirmed, so it did not run
        assertThat(answer).contains("\"status\":\"rejected\"");
        assertThat(asked).hasSize(1);
        assertThat(asked.get(0).title()).isEqualTo("add a chaos rule to orders");
        assertThat(asked.get(0).target()).isEqualTo("endpoint=kafka:* error rate=0.5");

        ToolConfirms.Call change = tools.confirmation("chaos_change", Map.of("id", "r1", "rule", "endpoint=* drop"));
        assertThat(change.title()).isEqualTo("change chaos rule r1 of the selected integration");
        assertThat(change.target()).isEqualTo("endpoint=* drop");
        // the others only read or take faults away
        ToolConfirms.Call load = tools.confirmation("chaos_load",
                Map.of("scenario", "# outage\nendpoint=http:* error\n", "scenarioName", "outage"));
        assertThat(load.title()).isEqualTo("load chaos scenario outage into the selected integration");
        // the user sees the rules of the scenario
        assertThat(load.target()).isEqualTo("# outage\nendpoint=http:* error");
        for (String name : List.of("chaos_check", "chaos_suggest", "chaos_remove", "chaos_clear", "chaos_list",
                "chaos_report", "chaos_explore_finish")) {
            assertThat(tools.confirmation(name, Map.of("id", "r1"))).as(name).isNull();
        }
    }

    @Test
    void anExplorationIsAskedOnceAndItsExperimentsNot() {
        AskTools tools = new AskTools(-1, call -> true);

        // the consent to the experiments in it, which camel-chaos ends at its deadline
        ToolConfirms.Call explore = tools.confirmation("chaos_explore_start",
                Map.of("name", "shop", "budget", "30m", "focus", "refunds"));
        assertThat(explore.title()).isEqualTo("explore chaos in shop for 30m");
        assertThat(explore.target()).isEqualTo("focus: refunds");
        assertThat(tools.confirmation("chaos_explore_start", Map.of()).title())
                .isEqualTo("explore chaos in the selected integration for 10m");
        // an experiment adds its rules without asking, and its messages to a route stay inside the integration
        assertThat(tools.confirmation("chaos_experiment",
                Map.of("rule", "route=refunds error expect=refunds:failed<=0", "feed", "refunds"))).isNull();
        assertThat(tools.confirmation("chaos_experiment", Map.of("rule", "route=refunds error"))).isNull();
        // a message that leaves the integration is asked, as send_message asks it
        assertThat(tools.confirmation("chaos_experiment",
                Map.of("rule", "route=refunds error", "feed", "kafka:refunds")).title())
                .isEqualTo("send a message to an endpoint the integration does not have");
    }

    @Test
    void theChaosGroupNamesTheSharedTools() {
        AppFeatures chaos = AppFeatures.fromStatus(new JsonObject(Map.of("chaos", Map.of("enabled", true))));
        for (String mcpTool : ToolGroups.select(chaos).mcpTools()) {
            // camel_runtime_chaos_add is chaos_add, and so on
            String shared = AskTools.GROUP_TOOLS.get(mcpTool);
            assertThat(shared).as(mcpTool).isEqualTo(mcpTool.substring("camel_runtime_".length()));
            assertThat(ToolRegistry.findTool(shared)).as(shared).isNotNull();
        }
        assertThat(AskTools.sharedToolNames(ToolGroups.describeChaos(chaos)))
                .contains("chaos_list and chaos_report show the rules").doesNotContain("camel_runtime_");
    }

    @Test
    void aGroupToolThatStartsWithTheNameOfAnotherIsNamedRight() {
        // camel_runtime_sql is the start of camel_runtime_sql_trace: the longer name is replaced first
        assertThat(AskTools.sharedToolNames("camel_runtime_sql_trace and camel_runtime_sql"))
                .isEqualTo("get_sql_trace and execute_sql");
        assertThat(AskTools.sharedToolNames("camel_runtime_sql_select")).isEqualTo("execute_sql");
    }
}
