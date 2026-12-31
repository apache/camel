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
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.dsl.jbang.core.commands.LlmClient;
import org.apache.camel.dsl.jbang.core.commands.ai.AppFeatures;
import org.apache.camel.dsl.jbang.core.commands.ai.HttpEndpoints;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolGroup;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-24834: the AI panel loads the tool groups of the selected integration into the core set, and reads them again
 * only when the integration or its routes change.
 */
class AiPanelToolGroupsTest {

    static final AppFeatures SQL = new AppFeatures(
            List.of(new AppFeatures.DataSource("orders", "HikariCP")), List.of("sql"), true, false, List.of(),
            false, false, false, Map.of());
    static final AppFeatures BREAKERS = new AppFeatures(
            List.of(), List.of(), false, true, List.of("pay"), false, false, false, Map.of());
    static final AppFeatures OTEL = new AppFeatures(
            List.of(), List.of(), false, false, List.of(), true, false, false, Map.of());
    static final HttpEndpoints.Served STOCK_API = new HttpEndpoints.Served(
            8080, "/api", "stock-api.json", List.of(new HttpEndpoints.Endpoint(
                    "GET", "/api/stock/{sku}", null, "application/json", "stock", "getStock", "rest", false)),
            Map.of("rests", "1 service(s)"));
    static final AppFeatures HTTP = AppFeatures.none().withHttp(STOCK_API);
    static final AppFeatures EVERYTHING = SQL.merge(BREAKERS).merge(new AppFeatures(
            List.of(), List.of(), false, false, List.of(), true, true, true, Map.of())).merge(HTTP);

    /** A selected integration whose pid, reload count and features a test changes, counting the status reads. */
    static final class FakeApp implements AiPanel.AppStatusSource {
        String pid = "100";
        int reloads;
        AppFeatures features = SQL;
        int reads;

        @Override
        public String selectedPid() {
            return pid;
        }

        @Override
        public int reloadCount() {
            return reloads;
        }

        @Override
        public AppFeatures features() {
            reads++;
            return features;
        }
    }

    static AiPanel panel(String mode, FakeApp app) {
        AiPanel panel = new AiPanel();
        panel.setToolRegistryForTesting(new TuiToolRegistry(null));
        panel.setToolModeForTesting(mode);
        panel.setAppStatusSourceForTesting(app);
        return panel;
    }

    static List<String> toolNames(AiPanel panel) {
        return panel.toolDefinitionsForTesting().stream().map(LlmClient.ToolDef::name).toList();
    }

    @Test
    void semanticAuditLoadsOnlyForAnIntegrationWithHistoryInBothModes() {
        AppFeatures semantic = AppFeatures.fromStatus(new JsonObject(
                Map.of("devConsoles", List.of("semantic-audit"))));
        assertTrue(semantic.semanticAudit());
        for (String mode : List.of(AiPanel.TOOL_MODE_CORE, AiPanel.TOOL_MODE_FULL)) {
            FakeApp app = new FakeApp();
            app.features = AppFeatures.none();
            AiPanel panel = panel(mode, app);
            panel.refreshToolGroupsForTesting();
            assertFalse(panel.toolDefinitionsForTesting().stream().anyMatch(t -> t.name().equals("tui_get_audit")));
            app.features = semantic;
            app.reloads++;
            panel.refreshToolGroupsForTesting();
            assertTrue(panel.toolDefinitionsForTesting().stream().anyMatch(t -> t.name().equals("tui_get_audit")));
            assertTrue(panel.toolGroupsForTesting().groups().contains(ToolGroup.SEMANTIC));
        }
    }

    @Test
    void monitoringToolRequiresItsOwnRuntimeCapability() {
        for (String mode : List.of(AiPanel.TOOL_MODE_CORE, AiPanel.TOOL_MODE_FULL)) {
            FakeApp app = new FakeApp();
            app.features = AppFeatures.fromStatus(new JsonObject(Map.of("devConsoles", List.of("semantic-audit"))));
            AiPanel panel = panel(mode, app);
            panel.refreshToolGroupsForTesting();
            assertFalse(toolNames(panel).contains("tui_get_monitoring"));
            app.pid = "200";
            app.features = AppFeatures.fromStatus(new JsonObject(Map.of("devConsoles", List.of("semantic-monitoring"))));
            app.reloads++;
            panel.refreshToolGroupsForTesting();
            assertTrue(toolNames(panel).contains("tui_get_monitoring"));
            assertFalse(toolNames(panel).contains("tui_get_audit"));
        }
    }

    /** The tool that hands a fixed script back to the Transform tab comes with Shift+F8 there (CAMEL-28614). */
    @Test
    void theTransformFixToolIsOfferedOnceShiftF8AskedForAFix() {
        for (String mode : List.of(AiPanel.TOOL_MODE_CORE, AiPanel.TOOL_MODE_FULL)) {
            MonitorContext ctx = new MonitorContext(new AtomicReference<>(List.of()), new AtomicReference<>(List.of()));
            AiPanel panel = panel(mode, new FakeApp());
            panel.setToolRegistryForTesting(new TuiToolRegistry(
                    new McpFacade(
                            ctx, new AtomicReference<>(List.of()), null, null, null, null, null, null, null, null, null, null,
                            null)));
            panel.refreshToolGroupsForTesting();
            assertFalse(toolNames(panel).contains(TransformAiFix.TOOL), mode);

            ctx.transformFixOffered = true;

            assertTrue(toolNames(panel).contains(TransformAiFix.TOOL), mode);
        }
    }

    /** A local model gets the tools that replay messages once messages were recorded or replayed (CAMEL-29092). */
    @Test
    void theReplayToolsAreOfferedOnceMessagesWereRecorded() {
        MonitorContext ctx = new MonitorContext(new AtomicReference<>(List.of()), new AtomicReference<>(List.of()));
        TuiToolRegistry registry = new TuiToolRegistry(
                new McpFacade(
                        ctx, new AtomicReference<>(List.of()), null, null, null, null, null, null, null, null, null, null,
                        null));
        AiPanel full = panel(AiPanel.TOOL_MODE_FULL, new FakeApp());
        full.setToolRegistryForTesting(registry);
        assertTrue(toolNames(full).containsAll(TuiReplayTools.TOOLS));
        AiPanel core = panel(AiPanel.TOOL_MODE_CORE, new FakeApp());
        core.setToolRegistryForTesting(registry);
        assertFalse(toolNames(core).contains(TuiReplayTools.REPLAY));

        ctx.messageRecordings.end(ctx.messageRecordings.begin(MessageRecordingsTest.request()), 3);

        assertTrue(toolNames(core).containsAll(TuiReplayTools.TOOLS));
    }

    /** They are offered to the question that asks for them as well (CAMEL-29095). */
    @Test
    void theReplayToolsAreOfferedWhenTheQuestionAsksForThem() {
        MonitorContext ctx = new MonitorContext(new AtomicReference<>(List.of()), new AtomicReference<>(List.of()));
        AiToolSet tools = new AiToolSet();
        tools.setMode(AiPanel.TOOL_MODE_CORE);
        tools.setRegistry(new TuiToolRegistry(
                new McpFacade(
                        ctx, new AtomicReference<>(List.of()), null, null, null, null, null, null, null, null, null, null,
                        null)));

        for (String other : List.of("Why does the orders route fail?", "What does the recorder do?")) {
            tools.noteQuestion(other);
            assertFalse(names(tools).contains(TuiReplayTools.RECORD), other);
        }
        assertFalse(names(tools).contains(TuiReplayTools.RUN));
        tools.noteQuestion("Record 3 messages of the orders route");
        assertTrue(names(tools).containsAll(TuiReplayTools.TOOLS));
        // a replay is refused until the integration runs with stubs
        assertTrue(names(tools).contains(TuiReplayTools.RUN));
        // they stay
        tools.noteQuestion("And now?");
        assertTrue(names(tools).containsAll(TuiReplayTools.TOOLS));
    }

    private static List<String> names(AiToolSet tools) {
        return tools.definitions(null).stream().map(LlmClient.ToolDef::name).toList();
    }

    @Test
    void theSqlGroupAddsTheSqlTools() {
        AiPanel panel = panel(AiPanel.TOOL_MODE_CORE, new FakeApp());
        assertFalse(toolNames(panel).contains("tui_execute_sql"), "no group before the first question");

        panel.refreshToolGroupsForTesting();
        assertEquals(List.of(ToolGroup.SQL), panel.toolGroupsForTesting().groups());
        assertTrue(toolNames(panel).containsAll(List.of("tui_execute_sql", "tui_update_row")));
        assertTrue(panel.systemPromptForTesting().contains(
                "- SQL: datasource(s) orders (HikariCP), used by sql endpoints. Table names come from the SQL trace"
                                                           + " (tui_get_table tab 'SQL Trace'); don't guess a schema.\n"));
        assertTrue(panel.describeToolModeForTesting().contains("groups: sql (from the selected integration)"),
                panel.describeToolModeForTesting());
    }

    @Test
    void theHttpGroupAddsTheHttpTools() {
        // CAMEL-25307: the endpoints and a request to them, only for an integration that serves HTTP
        AiPanel plain = panel(AiPanel.TOOL_MODE_CORE, new FakeApp());
        plain.refreshToolGroupsForTesting();
        assertFalse(toolNames(plain).contains("tui_http_request"), "not a core tool");

        FakeApp app = new FakeApp();
        app.features = HTTP;
        AiPanel panel = panel(AiPanel.TOOL_MODE_CORE, app);
        panel.refreshToolGroupsForTesting();
        assertEquals(List.of(ToolGroup.HTTP), panel.toolGroupsForTesting().groups());
        assertTrue(toolNames(panel).containsAll(List.of("tui_http_endpoints", "tui_http_request")));
        assertTrue(panel.systemPromptForTesting().contains(
                "- HTTP: served on http://localhost:8080/api (contract stock-api.json); tui_http_request calls it,"
                                                           + " tui_http_endpoints lists the operations.\n"));
    }

    @Test
    void anotherIntegrationGetsItsOwnGroups() {
        FakeApp app = new FakeApp();
        AiPanel panel = panel(AiPanel.TOOL_MODE_CORE, app);
        panel.refreshToolGroupsForTesting();
        assertEquals(List.of(ToolGroup.SQL), panel.toolGroupsForTesting().groups());

        app.pid = "200";
        app.features = OTEL;
        panel.refreshToolGroupsForTesting();
        assertEquals(2, app.reads);
        assertEquals(List.of(ToolGroup.TRACING), panel.toolGroupsForTesting().groups(), "no union across integrations");
        assertFalse(toolNames(panel).contains("tui_execute_sql"));
        assertTrue(panel.systemPromptForTesting().contains("tui_get_spans has the spans"));
    }

    @Test
    void aReloadAddsToTheGroups() {
        FakeApp app = new FakeApp();
        AiPanel panel = panel(AiPanel.TOOL_MODE_CORE, app);
        panel.refreshToolGroupsForTesting();

        app.reloads = 1;
        app.features = BREAKERS;
        panel.refreshToolGroupsForTesting();
        assertEquals(2, app.reads);
        assertEquals(List.of(ToolGroup.SQL, ToolGroup.RESILIENCE), panel.toolGroupsForTesting().groups(),
                "what it had before the reload still counts");
        assertTrue(panel.systemPromptForTesting().contains("Circuit breakers in routes pay: tui_get_table tab"));
    }

    @Test
    void theGroupsAreCachedOtherwise() {
        FakeApp app = new FakeApp();
        AiPanel panel = panel(AiPanel.TOOL_MODE_CORE, app);
        panel.refreshToolGroupsForTesting();
        String prompt = panel.systemPromptForTesting();
        List<LlmClient.ToolDef> tools = panel.toolDefinitionsForTesting();

        app.features = EVERYTHING;
        for (int i = 0; i < 3; i++) {
            panel.refreshToolGroupsForTesting();
        }
        assertEquals(1, app.reads, "same integration, no reload: the status is not read again");
        assertEquals(prompt, panel.systemPromptForTesting(), "the prompt stays byte-identical");
        assertEquals(tools, panel.toolDefinitionsForTesting());
    }

    @Test
    void anIntegrationWithoutGroupsIsReadAgain() {
        // one that just started may not have written its status completely yet
        FakeApp app = new FakeApp();
        app.features = AppFeatures.none();
        AiPanel panel = panel(AiPanel.TOOL_MODE_CORE, app);
        panel.refreshToolGroupsForTesting();
        assertTrue(panel.toolGroupsForTesting().groups().isEmpty());
        assertTrue(panel.describeToolModeForTesting().contains("groups: none loaded"));

        app.features = SQL;
        panel.refreshToolGroupsForTesting();
        assertEquals(List.of(ToolGroup.SQL), panel.toolGroupsForTesting().groups());
    }

    @Test
    void theFullSetIsUnchanged() {
        FakeApp app = new FakeApp();
        app.features = EVERYTHING;
        AiPanel plain = panel(AiPanel.TOOL_MODE_FULL, new FakeApp());
        AiPanel panel = panel(AiPanel.TOOL_MODE_FULL, app);
        String before = panel.systemPromptForTesting();
        panel.refreshToolGroupsForTesting();

        assertEquals(1, app.reads, "full mode also discovers integration-specific audit tools");
        assertEquals(before, panel.systemPromptForTesting());
        assertFalse(panel.systemPromptForTesting().contains("The selected integration"));
        assertEquals(toolNames(plain), toolNames(panel));
        assertTrue(toolNames(panel).contains("tui_update_row"));
    }

    @Test
    void theChaosGroupAddsTheRuleToolsWhenChaosIsOn() {
        // its model learns that faults may be injected on purpose, and checks, adds and changes rules (CAMEL-26721)
        TuiToolGroups.Selection on = TuiToolGroups.select(
                AppFeatures.fromStatus(new JsonObject(Map.of("chaos", Map.of("enabled", true)))));
        assertEquals(List.of(ToolGroup.CHAOS), on.groups());
        assertEquals(List.of("tui_chaos_check", "tui_chaos_add", "tui_chaos_change"), on.tools());
        assertEquals(List.of("Chaos: camel-chaos is on, so some failures and delays may be injected on purpose;"
                             + " tui_get_status section 'chaos' has the rules, tui_get_table tab 'Chaos' their live"
                             + " state and effect; tui_chaos_check checks rules, tui_chaos_add and tui_chaos_change add"
                             + " and change them after the user confirms."),
                on.guidance());

        // with chaos off a rule can only be refused: no tools
        TuiToolGroups.Selection off = TuiToolGroups.select(
                AppFeatures.fromStatus(new JsonObject(Map.of("chaos", Map.of("enabled", false)))));
        assertTrue(off.tools().isEmpty(), off.tools().toString());
        assertEquals(List.of("Chaos: camel-chaos is in the integration but off, so it injects no faults."),
                off.guidance());
    }
}
