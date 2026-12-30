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
package org.apache.camel.dsl.jbang.core.commands.mcp;

import java.lang.reflect.Method;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

import io.quarkiverse.mcp.server.Tool;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolDescriptor;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The hints of every tool. {@link McpAccessFilter} decides from them what a client is offered, and a client which tools
 * it asks the user about, so a new tool, or a changed hint, is a decision to make here: the tests fail until the tool
 * is in the group of what its code does.
 */
class McpToolHintsTest {

    /** Changes nothing: offered at every access level. */
    private static final Set<String> READ_ONLY = Set.of(
            "camel_catalog_doc",
            "camel_catalog_example_file",
            "camel_catalog_examples",
            "camel_catalog_find",
            "camel_catalog_sample",
            "camel_dependency_check",
            "camel_dependency_for_class",
            "camel_eval_dataformat",
            "camel_eval_expression",
            "camel_get_errors",
            "camel_get_files",
            "camel_get_log",
            "camel_cve_check",
            "camel_migration_check",
            "camel_migration_guide_search",
            "camel_migration_recipes",
            "camel_migration_wildfly_karaf",
            "camel_openapi_scaffold",
            "camel_openapi_validate",
            "camel_project_overview",
            "camel_properties_translate",
            "camel_runtime_ai_conversation",
            "camel_runtime_ai_trace",
            "camel_runtime_blocked",
            "camel_runtime_browse",
            "camel_runtime_chaos_check",
            "camel_runtime_chaos_list",
            "camel_runtime_chaos_report",
            "camel_runtime_chaos_suggest",
            "camel_runtime_circuit_breakers",
            "camel_runtime_consumers",
            "camel_runtime_context",
            "camel_runtime_datasources",
            "camel_runtime_endpoints",
            "camel_runtime_health",
            "camel_runtime_heap_histogram",
            "camel_runtime_history",
            "camel_runtime_http_endpoints",
            "camel_runtime_inflight",
            "camel_runtime_memory",
            "camel_runtime_metrics",
            "camel_runtime_processes",
            "camel_runtime_processor_detail",
            "camel_runtime_properties",
            "camel_runtime_route_dump",
            "camel_runtime_route_source",
            "camel_runtime_route_structure",
            "camel_runtime_route_topology",
            "camel_runtime_routes",
            "camel_runtime_services",
            "camel_runtime_spans",
            "camel_runtime_sql_trace",
            "camel_runtime_startup_steps",
            "camel_runtime_thread_dump",
            "camel_runtime_timeline",
            "camel_runtime_tool_groups",
            "camel_runtime_top",
            "camel_runtime_trace_dump",
            "camel_runtime_variables",
            "camel_security_advisories",
            "camel_security_scan",
            "camel_transform_route",
            "camel_validate_source",
            "camel_version_list",
            "camel_wsdl_inspect",
            "camel_wsdl_scaffold");

    /** Changes something, but takes nothing away: offered from the read-write level. */
    private static final Set<String> WRITE = Set.of(
            "camel_edit_file",
            "camel_render_route_diagram",
            "camel_render_route_topology",
            "camel_run",
            "camel_runtime_chaos_clear",
            "camel_runtime_chaos_explore_finish",
            "camel_runtime_chaos_explore_start",
            "camel_runtime_chaos_remove",
            "camel_runtime_heap",
            "camel_runtime_http_request",
            "camel_runtime_record",
            "camel_runtime_route_resume",
            "camel_runtime_sql_select",
            "camel_runtime_trace",
            "camel_save_project_summary",
            "camel_test_run");

    /** May lose data or messages, or stop something: offered only at the admin level. */
    private static final Set<String> DESTRUCTIVE = Set.of(
            "camel_control",
            "camel_runtime_chaos_add",
            "camel_runtime_chaos_change",
            "camel_runtime_chaos_experiment",
            "camel_runtime_chaos_load",
            "camel_runtime_replay",
            "camel_runtime_route_control",
            "camel_runtime_send",
            "camel_runtime_sql",
            "camel_write_file");

    /**
     * Safe to retry: a second call with the same arguments leaves things as the first one did, so a client that got no
     * answer can call again. The one exception is camel_write_file with content it refuses: from the third time it
     * makes the fixes it gave and writes the file (CAMEL-26758). Not here on purpose: camel_runtime_chaos_clear, as
     * with reset=true it drops what the report counted since.
     */
    private static final Set<String> IDEMPOTENT = Set.of(
            "camel_runtime_chaos_remove",
            "camel_runtime_route_control",
            "camel_runtime_route_resume",
            "camel_runtime_trace",
            "camel_save_project_summary",
            "camel_write_file");

    @Test
    void everyToolHasTheHintsOfItsGroup() throws Exception {
        assertThat(tools(a -> a.readOnlyHint() && !a.destructiveHint())).isEqualTo(new TreeSet<>(READ_ONLY));
        assertThat(tools(a -> !a.readOnlyHint() && !a.destructiveHint())).isEqualTo(new TreeSet<>(WRITE));
        assertThat(tools(a -> !a.readOnlyHint() && a.destructiveHint())).isEqualTo(new TreeSet<>(DESTRUCTIVE));
        assertThat(tools(a -> a.readOnlyHint() && a.destructiveHint())).as("read-only and destructive").isEmpty();
    }

    @Test
    void onlyTheWriteToolsThatAreSafeToRetryAreIdempotent() throws Exception {
        // a read-only tool in the list fails too: the MCP specification gives the hint no meaning there
        assertThat(tools(Tool.Annotations::idempotentHint)).isEqualTo(new TreeSet<>(IDEMPOTENT));
        assertThat(tools(a -> a.readOnlyHint() && a.idempotentHint())).as("read-only and idempotent").isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "camel_write_file, camel_write_file",
            "camel_edit_file, camel_edit_file",
            "camel_runtime_send, send_message",
            "camel_runtime_record, record_messages",
            "camel_runtime_replay, replay_messages",
            "camel_runtime_http_request, http_request",
            "camel_runtime_sql, execute_sql",
            "camel_runtime_heap, write_heap_dump",
            "camel_runtime_trace, trace_control",
            "camel_runtime_route_control, stop_route",
            "camel_runtime_route_control, suspend_route",
            "camel_runtime_route_resume, start_route",
            "camel_runtime_route_resume, resume_route" })
    void theHintsAreTheOnesOfTheSharedRegistry(String name, String shared) throws Exception {
        Tool.Annotations hints = McpToolClasses.toolMethod(name).getAnnotation(Tool.class).annotations();
        ToolDescriptor td = ToolRegistry.findTool(shared);
        assertThat(td).as(shared).isNotNull();
        assertThat(hints.readOnlyHint()).as("readOnlyHint").isEqualTo(td.isReadOnly());
        assertThat(hints.destructiveHint()).as("destructiveHint").isEqualTo(td.isDestructive());
    }

    @Test
    void aReadWriteClientQueriesAndStartsButDoesNotOverwriteOrStop() throws Exception {
        assertThat(offered(McpSecurityConfig.AccessLevel.READ_WRITE))
                .contains("camel_runtime_sql_select", "camel_runtime_route_resume", "camel_edit_file")
                .doesNotContain("camel_runtime_sql", "camel_runtime_route_control", "camel_write_file",
                        "camel_runtime_send");
        // a SELECT can call a function that writes
        assertThat(offered(McpSecurityConfig.AccessLevel.READ_ONLY))
                .doesNotContain("camel_runtime_sql_select", "camel_runtime_route_resume", "camel_edit_file");
    }

    private static Set<String> offered(McpSecurityConfig.AccessLevel level) throws Exception {
        return tools(a -> level.permits(a.readOnlyHint(), a.destructiveHint()));
    }

    private static Set<String> tools(Predicate<Tool.Annotations> hints) throws Exception {
        Set<String> names = new TreeSet<>();
        for (Method m : McpToolClasses.toolMethods()) {
            if (hints.test(m.getAnnotation(Tool.class).annotations())) {
                names.add(McpToolClasses.toolName(m));
            }
        }
        return names;
    }
}
