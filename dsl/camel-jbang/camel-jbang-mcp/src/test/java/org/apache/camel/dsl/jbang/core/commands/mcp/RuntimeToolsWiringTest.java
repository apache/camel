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
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolContext;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The requests the MCP runtime tools send to a process, against a recorded runtime: what the tools ask the CLI
 * connector.
 */
class RuntimeToolsWiringTest {

    private static final long PID = 4711;

    /** Records the actions the tools send to the process, and answers each with an empty object. */
    static class RecordingRuntime extends RuntimeService {
        final List<JsonObject> actions = new CopyOnWriteArrayList<>();

        @Override
        public ProcessInfo findSingleProcess(String nameOrPid) {
            return new ProcessInfo(PID, "shop", "shop");
        }

        @Override
        public JsonObject executeAction(long pid, String action, Consumer<JsonObject> configure) {
            JsonObject request = new JsonObject();
            request.put("action", action);
            if (configure != null) {
                configure.accept(request);
            }
            actions.add(request);
            return new JsonObject();
        }
    }

    private final RecordingRuntime runtime = new RecordingRuntime();
    private final RuntimeTools tools = new RuntimeTools();

    RuntimeToolsWiringTest() {
        tools.runtimeService = runtime;
    }

    @Test
    void heapLeakStartsOneRecordingByDefault() {
        leak("start", null, null, null, null);
        leak("compare", null, null, null, null);

        assertThat(runtime.actions).extracting(r -> r.getString("action")).containsOnly("jfr-memory-leak");
        assertThat(runtime.actions).extracting(r -> r.getString("command")).containsExactly("start", "compare");
        assertThat(runtime.actions.get(0).getString("duration")).isEqualTo("60");
        assertThat(runtime.actions.get(1)).doesNotContainKey("duration");
    }

    @Test
    void heapLeakRefusesABadDurationOrMode() {
        assertThatThrownBy(() -> leak("start", -1, null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("whole number of seconds");
        assertThatThrownBy(() -> leak("start", 30, "triple", null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("single or dual");
        assertThat(runtime.actions).isEmpty();
    }

    @Test
    void heapLeakKeepsAZeroDurationForAManualStop() {
        leak("start", 0, null, true, 2048L);

        JsonObject request = runtime.actions.get(0);
        assertThat(request.getString("duration")).isEqualTo("0");
        assertThat(request.getString("stacktrace")).isEqualTo("true");
        assertThat(request.getString("minSize")).isEqualTo("2048");
    }

    @Test
    void heapDumpGivesTheFileToTheSharedTool() {
        // the shared write_heap_dump refuses a directory before it asks the integration for a dump
        assertThatThrownBy(
                () -> tools.camel_runtime_heap(null, " Dump ", "../before", null, null, null, null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("without a directory")
                .hasMessageContaining("../before");
    }

    @Test
    void heapRefusesAnUnknownViewOrALeakWithoutACommand() {
        // the view of the histogram is a tool of its own, which a read-only client is offered too
        for (String view : new String[] { null, " ", "histogram" }) {
            assertThatThrownBy(() -> tools.camel_runtime_heap(null, view, null, null, null, null, null, null, null))
                    .isInstanceOf(ToolCallException.class)
                    .hasMessageContaining("dump or leak")
                    .hasMessageContaining("camel_runtime_heap_histogram");
        }
        assertThatThrownBy(() -> leak(null, null, null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("command is required for view=leak");
        assertThat(runtime.actions).isEmpty();
    }

    @Test
    void heapRefusesAnArgumentOfTheOtherView() {
        // a dump pauses the application: a model that meant the leak view must not get one
        assertThatThrownBy(() -> tools.camel_runtime_heap(null, "dump", null, null, "start", null, null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessage("command is an argument of view=leak, not of view=dump");
        assertThatThrownBy(() -> tools.camel_runtime_heap(null, "dump", null, null, null, null, null, null, 1024L))
                .isInstanceOf(ToolCallException.class)
                .hasMessage("minSize is an argument of view=leak, not of view=dump");
        assertThatThrownBy(() -> tools.camel_runtime_heap(null, "leak", null, false, "start", null, null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessage("live is an argument of view=dump, not of view=leak");
        assertThat(runtime.actions).isEmpty();
    }

    private JsonObject leak(String command, Integer duration, String mode, Boolean stacktrace, Long minSize) {
        return tools.camel_runtime_heap(null, "leak", null, null, command, duration, mode, stacktrace, minSize);
    }

    @Test
    void registryArgumentsKeepTheTypedValuesAsText() {
        assertThat(RuntimeTools.heapDumpArgs("before", false)).containsEntry("name", "before")
                .containsEntry("live", "false");
        assertThat(RuntimeTools.heapDumpArgs(null, null)).isEmpty();
        assertThat(RuntimeTools.sqlArgs("select 1", null, 5)).containsEntry("query", "select 1")
                .containsEntry("maxRows", "5").doesNotContainKey("datasource");
        assertThat(RuntimeTools.spansArgs(7)).containsEntry("limit", "7");
        assertThat(RuntimeTools.spansArgs(null)).isEmpty();
    }

    @Test
    void onlyTheGivenArgumentsReachTheRegistry() {
        assertThat(RuntimeTools.given("routeId", "orders", "folder", " ", "count", 5, "mask", false, "seconds", null))
                .containsOnly(Map.entry("routeId", "orders"), Map.entry("count", "5"), Map.entry("mask", "false"));
    }

    @Test
    void aRecordingNamesTheToolsOfTheServer() {
        // no such process: the shared tool answers, with the names of this server
        assertThat(McpToolNames.of("turn it on with trace_control, then record_messages and replay_messages"))
                .isEqualTo("turn it on with camel_runtime_trace, then camel_runtime_record and camel_runtime_replay");
    }

    @Test
    void theOutputBoundsReachTheRegistry() {
        assertThat(RuntimeTools.routeSourceArgs("orders*", 2, 500)).containsEntry("filter", "orders*")
                .containsEntry("limit", "2").containsEntry("maxChars", "500");
        assertThat(RuntimeTools.routeSourceArgs(null, null, null)).containsEntry("filter", "*")
                .doesNotContainKey("limit").doesNotContainKey("maxChars");
        assertThat(RuntimeTools.routeDumpArgs(null, "xml", 4)).containsEntry("routeId", "*")
                .containsEntry("format", "xml").containsEntry("limit", "4");
        assertThat(RuntimeTools.routeDumpArgs(null, null, null)).doesNotContainKey("limit");
        assertThat(RuntimeTools.browseArgs("seda:a", 5, 100)).containsEntry("endpoint", "seda:a")
                .containsEntry("limit", "5").containsEntry("bodyMaxChars", "100");
        assertThat(RuntimeTools.browseArgs("seda:a", null, null)).doesNotContainKey("limit")
                .doesNotContainKey("bodyMaxChars");
        assertThat(RuntimeTools.historyArgs(true)).containsEntry("summary", "true");
        assertThat(RuntimeTools.historyArgs(null)).isEmpty();
        assertThat(RuntimeTools.historyArgs(false)).isEmpty();
    }

    @Test
    void numbersAndFlagsAreTypedInTheToolSchema() throws Exception {
        assertThat(argTypes("camel_runtime_sql", String.class, String.class, String.class, Integer.class))
                .containsExactly(String.class, String.class, String.class, Integer.class);
        assertThat(argTypes("camel_runtime_spans", String.class, Integer.class))
                .containsExactly(String.class, Integer.class);
        assertThat(argTypes("camel_runtime_route_source", String.class, String.class, Integer.class,
                Integer.class))
                .containsExactly(String.class, String.class, Integer.class, Integer.class);
        assertThat(argTypes("camel_runtime_route_dump", String.class, String.class, String.class, Integer.class))
                .containsExactly(String.class, String.class, String.class, Integer.class);
        assertThat(argTypes("camel_runtime_route_structure", String.class, String.class, Boolean.class,
                Boolean.class, Integer.class))
                .containsExactly(String.class, String.class, Boolean.class, Boolean.class, Integer.class);
        assertThat(argTypes("camel_runtime_browse", String.class, String.class, Integer.class, Integer.class))
                .containsExactly(String.class, String.class, Integer.class, Integer.class);
        assertThat(argTypes("camel_runtime_history", String.class, Boolean.class))
                .containsExactly(String.class, Boolean.class);
        assertThat(argTypes("camel_runtime_heap", String.class, String.class, String.class, Boolean.class,
                String.class, Integer.class, String.class, Boolean.class, Long.class))
                .containsExactly(String.class, String.class, String.class, Boolean.class, String.class, Integer.class,
                        String.class, Boolean.class, Long.class);
    }

    private static List<Class<?>> argTypes(String tool, Class<?>... types) throws Exception {
        return List.of(RuntimeTools.class.getMethod(tool, types).getParameterTypes());
    }

    @Test
    void aiTraceReportsAFailedQueryAsAnError() {
        // no process selected: the registry refuses, which must not read as "no AI components"
        assertThatThrownBy(() -> new AiTraceTools().executeRegistryTool("get_history", new ToolContext(), Map.of()))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("get_history");
    }

    @Test
    void theHintsMatchWhatTheToolsDo() throws Exception {
        assertThat(hints("camel_runtime_send", String.class, String.class, String.class, String.class, Integer.class,
                String.class))
                .containsExactly(false, true);
        assertThat(hints("camel_runtime_trace_dump", String.class, Integer.class, Integer.class))
                .containsExactly(true, false);

        Method aiTrace = AiTraceTools.class.getDeclaredMethod("camel_runtime_ai_trace", String.class, String.class);
        assertThat(aiTrace.getParameters()[0].getAnnotation(ToolArg.class).required()).isFalse();

        // the conversation of a run: one argument a model must give, the runId from the trace
        Method conversation = AiTraceTools.class.getDeclaredMethod("camel_runtime_ai_conversation", String.class,
                String.class);
        assertThat(conversation.getParameters()[0].getAnnotation(ToolArg.class).required()).isFalse();
        assertThat(conversation.getParameters()[1].getAnnotation(ToolArg.class).required()).isTrue();
        Tool.Annotations hints = conversation.getAnnotation(Tool.class).annotations();
        assertThat(List.of(hints.readOnlyHint(), hints.destructiveHint())).containsExactly(true, false);
    }

    private static List<Boolean> hints(String tool, Class<?>... parameters) throws Exception {
        Tool.Annotations a = RuntimeTools.class.getDeclaredMethod(tool, parameters).getAnnotation(Tool.class).annotations();
        return List.of(a.readOnlyHint(), a.destructiveHint());
    }
}
