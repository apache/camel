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

import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkiverse.mcp.server.McpConnection;
import org.apache.camel.dsl.jbang.core.commands.ai.RepeatedToolCalls;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolRegistry;
import org.apache.camel.util.json.JsonObject;

/**
 * The {@link RepeatedToolCalls} of each MCP connection, so a client that asks a deterministic tool the same question
 * over and over gets a short note from the third time instead of the same full answer (CAMEL-25075).
 */
@ApplicationScoped
public class RepeatedCallSessions {

    /** Connections kept; the least recently used is forgotten beyond this. */
    private static final int MAX_SESSIONS = 64;

    private final Map<String, RepeatedToolCalls> sessions = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, RepeatedToolCalls> eldest) {
            return size() > MAX_SESSIONS;
        }
    };

    /**
     * The short note to answer with instead of running the tool, or null to run it: the tool is not deterministic, the
     * call is one of the first identical ones, or there is no connection to tell the sessions apart. When null is
     * returned and the tool answers successfully, {@link #recordSuccessfulAnswer(McpConnection, String, Map)} must be
     * called so that only successful answers count against the repeat budget.
     */
    JsonObject repeatOf(McpConnection connection, String tool, Map<String, String> args) {
        if (connection == null || connection.id() == null) {
            return null;
        }
        RepeatedToolCalls calls;
        synchronized (sessions) {
            calls = sessions.computeIfAbsent(connection.id(), id -> new RepeatedToolCalls());
        }
        return calls.repeatOf(ToolRegistry.findTool(tool), args);
    }

    /**
     * Counts a deterministic call of the connection and returns the note to add to its answer after many catalog reads
     * in a row without a write, or null (see {@link RepeatedToolCalls#readNote(String)}).
     */
    String readNote(McpConnection connection, String tool) {
        if (connection == null || connection.id() == null) {
            return null;
        }
        RepeatedToolCalls calls;
        synchronized (sessions) {
            calls = sessions.computeIfAbsent(connection.id(), id -> new RepeatedToolCalls());
        }
        return calls.readNote(tool);
    }

    /**
     * The note to answer with instead of an answer that is the same as that of an earlier call of the connection with
     * other arguments, or null (see
     * {@link RepeatedToolCalls#sameAnswerOf(org.apache.camel.dsl.jbang.core.commands.ai.ToolDescriptor, Map, String)}).
     * When null is returned, {@link #recordSuccessfulAnswer(McpConnection, String, Map, JsonObject)} must be called as
     * for any answer.
     */
    JsonObject sameAnswerOf(McpConnection connection, String tool, Map<String, String> args, JsonObject answer) {
        if (connection == null || connection.id() == null || answer == null) {
            return null;
        }
        RepeatedToolCalls calls;
        synchronized (sessions) {
            calls = sessions.get(connection.id());
        }
        return calls != null ? calls.sameAnswerOf(ToolRegistry.findTool(tool), args, answer.toJson()) : null;
    }

    /** The connection wrote or changed a file: its catalog reads are counted from zero again. */
    void recordWrite(McpConnection connection) {
        if (connection == null || connection.id() == null) {
            return;
        }
        RepeatedToolCalls calls;
        synchronized (sessions) {
            calls = sessions.get(connection.id());
        }
        if (calls != null) {
            calls.recordWrite();
        }
    }

    /**
     * Records that the tool answered this call in full without throwing. Failed calls must not count against the retry
     * budget (CAMEL-25640).
     */
    void recordSuccessfulAnswer(McpConnection connection, String tool, Map<String, String> args) {
        recordSuccessfulAnswer(connection, tool, args, null);
    }

    /**
     * Records a call that failed the same way it fails each time, such as an expression that does not evaluate on the
     * message: it counts as an answer that is a miss (see {@link RepeatedToolCalls#recordFailedAnswer}).
     */
    void recordFailedAnswer(McpConnection connection, String tool, Map<String, String> args, String error) {
        if (connection == null || connection.id() == null) {
            return;
        }
        RepeatedToolCalls calls;
        synchronized (sessions) {
            calls = sessions.get(connection.id());
        }
        if (calls != null) {
            calls.recordFailedAnswer(ToolRegistry.findTool(tool), args, error);
        }
    }

    /**
     * As {@link #recordSuccessfulAnswer(McpConnection, String, Map)}, with the answer, so a repeated miss, such as a
     * name the catalog has not got, gets a note of its own (CAMEL-26932).
     */
    void recordSuccessfulAnswer(McpConnection connection, String tool, Map<String, String> args, JsonObject answer) {
        if (connection == null || connection.id() == null) {
            return;
        }
        RepeatedToolCalls calls;
        synchronized (sessions) {
            calls = sessions.get(connection.id());
        }
        if (calls != null) {
            calls.recordSuccessfulAnswer(ToolRegistry.findTool(tool), args, answer);
        }
    }
}
