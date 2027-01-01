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

import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolCallException;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RuntimeToolsTest {

    private RuntimeTools createTools() {
        RuntimeTools tools = new RuntimeTools();
        tools.runtimeService = new RuntimeService();
        return tools;
    }

    @Test
    void processesReturnsListWithoutThrowing() {
        RuntimeTools tools = createTools();
        List<RuntimeService.ProcessInfo> result = tools.camel_runtime_processes();
        assertThat(result).isNotNull();
    }

    @Test
    void contextThrowsWhenNoProcessRunning() {
        RuntimeTools tools = createTools();
        List<RuntimeService.ProcessInfo> processes = tools.camel_runtime_processes();
        if (processes.isEmpty()) {
            assertThatThrownBy(() -> tools.camel_runtime_context(null))
                    .isInstanceOf(ToolCallException.class)
                    .hasMessageContaining("No running Camel processes");
        }
    }

    @Test
    void routeControlRequiresRouteId() {
        RuntimeTools tools = createTools();
        assertThatThrownBy(() -> tools.camel_runtime_route_control(null, null, "start"))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("routeId is required");
    }

    @Test
    void routeControlRequiresCommand() {
        RuntimeTools tools = createTools();
        assertThatThrownBy(() -> tools.camel_runtime_route_control(null, "myRoute", null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("command is required");
    }

    @Test
    void routeResumeOnlyStartsAndResumes() {
        RuntimeTools tools = createTools();
        for (String command : List.of("stop", "suspend")) {
            assertThatThrownBy(() -> tools.camel_runtime_route_resume(null, "myRoute", command))
                    .isInstanceOf(ToolCallException.class)
                    .hasMessageContaining("Use start or resume");
        }
        assertThatThrownBy(() -> tools.camel_runtime_route_resume(null, " ", "start"))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("routeId is required");
        assertThatThrownBy(() -> tools.camel_runtime_route_resume(null, "myRoute", null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("command is required (start, resume)");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "SELECT * FROM orders",
            "  select id, updated_at, last_update from orders where status = 'open' ;\n",
            "(SELECT 1) UNION (SELECT 2)",
            "SELECT name FROM files WHERE name LIKE '50\\%'",
            "SELECT * FROM orders WHERE created > '2026-01-01T10:00:00' AND total > 1e5 AND id = '3f2a-0b1c'",
            "SELECT status, COUNT(*), sum (total) FROM orders WHERE (total + 1) * (2) > 1 AND id IN (1, 2) GROUP BY status",
            "SELECT CAST(total AS DECIMAL(10,2)), COALESCE(LOWER(name),'') FROM (SELECT * FROM orders) o",
            "SELECT ROW_NUMBER() OVER (PARTITION BY status ORDER BY id) FROM orders WHERE NOT EXISTS (SELECT 1 FROM t)",
            // a refused word inside a longer name
            "SELECT offset_id, use_count, begin_date, settings FROM saved_orders",
            "SHOW TABLES",
            "DESCRIBE orders" })
    void aSingleSelectIsRun(String query) {
        assertThat(RuntimeTools.isSingleSelect(query)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UPDATE orders SET status = 'x'",
            "SELECT 1; DROP TABLE t",
            "SELECT * INTO backup FROM orders",
            "SELECT 1INTO t",
            "WITH d AS (DELETE FROM orders RETURNING *) SELECT * FROM d",
            "EXPLAIN ANALYZE SELECT 1",
            "SELECT * FROM FINAL TABLE (INSERT INTO t VALUES (1))",
            "SELECT * FROM orders FOR UPDATE",
            // SQL Server needs no ; between two statements
            "SELECT 1 DROP TABLE t",
            "SELECT 1 SHUTDOWN WITH NOWAIT",
            "SELECT 1 KILL 53",
            // it would stay on the connection that goes back to the pool of the application
            "SELECT 1 SET IMPLICIT_TRANSACTIONS ON",
            "SELECT 1 BEGIN TRAN",
            "SELECT 1 COMMIT",
            "SELECT 1 ROLLBACK",
            "SELECT 1 SAVE TRAN a",
            "SELECT 1 USE master",
            "SELECT 1 DECLARE @a INT",
            "SELECT 1 SETUSER 'guest'",
            "SELECT 1 REVERT",
            "SELECT 1 CHECKPOINT",
            "SELECT 1 SEND ON CONVERSATION @h",
            "SELECT 1 END CONVERSATION '3f2a'",
            // it would keep the connection busy
            "SELECT 1 WAITFOR DELAY '01:00'",
            "SELECT 1 WHILE 1 = 1 SELECT 1",
            // SQL Server ends a number where the word starts
            "SELECT 0xTRUNCATE TABLE t",
            "SELECT 1eUPDATE t SET a = 1",
            "SELECT 1.eDELETE t",
            "SELECT .5eDELETE t",
            "SELECT 0x1FINTO t",
            "SELECT 1 DISABLE TRIGGER audit ON orders",
            // a second statement that one dialect runs and another reads as a comment or a literal
            "SELECT '\\''; TRUNCATE t; -- '",
            "SELECT 1--1; SHUTDOWN",
            "SELECT $$'$$; SHUTDOWN; --'",
            "SELECT 1 # '\n; SHUTDOWN; -- '",
            "/*!DELETE FROM t WHERE id IN (*/ SELECT 1 /*!)*/",
            "SELECT 1 /*!INTO OUTFILE '/tmp/x'*/" })
    void anythingElseIsNoSingleSelect(String query) {
        assertThat(RuntimeTools.isSingleSelect(query)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "SELECT FILE_WRITE('x', '/tmp/x')",
            "SELECT * FROM orders WHERE id = 1 OR CSVWRITE ('/tmp/x', 'SELECT 1') > 0",
            "SELECT lo_export(1, '/tmp/x')",
            "SELECT COUNT(pg_terminate_backend(53))",
            "SELECT nextval\n('orders_seq')",
            "SELECT {fn FILE_WRITE('x', '/tmp/x')}",
            // the name is quoted, or has a schema
            "SELECT \"FILE_WRITE\"('x', '/tmp/x')",
            "SELECT \"my count\"(1)",
            "SELECT `purge`(1)",
            "SELECT [purge](1)",
            "SELECT audit.count(1)",
            "SELECT audit . count (1)",
            // a character that some dialect takes as whitespace
            "SELECT purge\u00a0(1)",
            // a comment between the name and the parenthesis that ends with a known word
            "SELECT FILE_WRITE/**/('x', '/tmp/x')",
            "SELECT FILE_WRITE -- count\n('x', '/tmp/x')",
            "SELECT FILE_WRITE // count\n('x', '/tmp/x')",
            "SELECT FILE_WRITE //,\n('x', '/tmp/x')",
            "SELECT purge # count\n(1)" })
    void aSelectThatCallsAnUnknownFunctionIsNoSingleSelect(String query) {
        // CAMEL-28594: read-write offers this tool, and such a function can write a file or end a session
        assertThat(RuntimeTools.isSingleSelect(query)).isFalse();
    }

    @Test
    void aRefusedStatementDoesNotReachTheApplication() {
        // with no such process, a statement that is let through fails on the process instead
        assertThatThrownBy(() -> createTools().camel_runtime_sql_select(
                "no-such-app-28594", "SELECT FILE_WRITE('x', '/tmp/x')", null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("Use camel_runtime_sql for this statement");
    }

    @Test
    void sqlRequiresQuery() {
        RuntimeTools tools = createTools();
        assertThatThrownBy(() -> tools.camel_runtime_sql(null, null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("query is required");
    }

    @Test
    void theToolGroupsToolIsVisibleAtTheReadOnlyAccessLevel() throws Exception {
        // McpAccessFilter decides from the annotations: a read-only hint keeps the tool for a read-only client
        Method m = RuntimeTools.class.getDeclaredMethod("camel_runtime_tool_groups", String.class);
        Tool tool = m.getAnnotation(Tool.class);
        assertThat(McpSecurityConfig.AccessLevel.READ_ONLY.permits(
                tool.annotations().readOnlyHint(), tool.annotations().destructiveHint())).isTrue();
    }

    @Test
    void httpRequestRequiresPath() {
        RuntimeTools tools = createTools();
        assertThatThrownBy(() -> tools.camel_runtime_http_request(null, "GET", " ", null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("path is required");
    }

    @Test
    void theHttpToolsNeedAProcess() {
        // CAMEL-25307: both reach the integration, so without one they say so
        RuntimeTools tools = createTools();
        assertThatThrownBy(() -> tools.camel_runtime_http_endpoints("no-such-app-25307", null))
                .isInstanceOf(ToolCallException.class);
        assertThatThrownBy(() -> tools.camel_runtime_http_request("no-such-app-25307", "GET", "/hello", null, null, null))
                .isInstanceOf(ToolCallException.class);
    }

    @Test
    void theHttpToolsHaveTheirAccessLevels() throws Exception {
        // listing is read-only; a request may change data (a POST), but never reaches another host
        Tool endpoints = RuntimeTools.class.getDeclaredMethod("camel_runtime_http_endpoints", String.class,
                Boolean.class).getAnnotation(Tool.class);
        assertThat(McpSecurityConfig.AccessLevel.READ_ONLY.permits(
                endpoints.annotations().readOnlyHint(), endpoints.annotations().destructiveHint())).isTrue();
        Tool request = RuntimeTools.class.getDeclaredMethod("camel_runtime_http_request", String.class, String.class,
                String.class, String.class, String.class, Integer.class).getAnnotation(Tool.class);
        assertThat(request.annotations().readOnlyHint()).isFalse();
        assertThat(request.annotations().destructiveHint()).isFalse();
        assertThat(request.annotations().openWorldHint()).isFalse();
    }

    @Test
    void theNewWrappersDelegateToRegistryTools() {
        // CAMEL-24867: every wrapper names a tool the shared registry has, so a typo cannot hide until runtime
        for (String name : List.of("execute_sql", "get_tool_groups", "get_http_endpoints", "http_request", "get_datasources",
                "get_sql_trace",
                "get_circuit_breakers", "get_metrics",
                "get_spans", "get_startup_steps",
                "chaos_list", "chaos_report", "chaos_check", "chaos_add", "chaos_change", "chaos_remove", "chaos_clear",
                "chaos_suggest", "chaos_load")) {
            assertThat(ToolRegistry.findTool(name)).as(name).isNotNull();
        }
    }

    @Test
    void sendRequiresEndpoint() {
        RuntimeTools tools = createTools();
        assertThatThrownBy(() -> tools.camel_runtime_send(null, null, "body", null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("endpoint is required");
    }

    @Test
    void traceRequiresAction() {
        RuntimeTools tools = createTools();
        assertThatThrownBy(() -> tools.camel_runtime_trace(null, null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("action is required");
    }

    @Test
    void browseRequiresEndpoint() {
        RuntimeTools tools = createTools();
        assertThatThrownBy(() -> tools.camel_runtime_browse(null, null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("endpoint is required");
    }
}
