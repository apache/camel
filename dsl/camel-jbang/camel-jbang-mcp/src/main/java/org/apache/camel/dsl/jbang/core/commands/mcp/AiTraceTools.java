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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkiverse.mcp.server.ToolGuardrails;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolContext;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolExecutionException;
import org.apache.camel.dsl.jbang.core.commands.ai.ToolRegistry;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.jboss.logging.Logger;

/**
 * MCP Tool for tracing AI-specific exchange flow in running Camel applications.
 * <p>
 * Combines data from the message history, top processor statistics, and route structure to surface AI-specific metrics:
 * token usage, model IDs, guardrail outcomes, completion reasons, and per-component latency for AI components (Bedrock,
 * LangChain4j, Docling, Textract, OpenAI, KServe, DJL, TensorFlow Serving, HuggingFace).
 */
@McpSecured
@ApplicationScoped
public class AiTraceTools {

    private static final Logger LOG = Logger.getLogger(AiTraceTools.class);

    private static final String NAME_OR_PID_DESC
            = "Name or PID of the Camel process. Leave empty to auto-detect (works when exactly one Camel process is running)";

    private static final Set<String> AI_COMPONENT_SCHEMES = Set.of(
            "aws-bedrock", "aws-bedrock-agent", "aws-bedrock-agent-runtime",
            "aws2-textract", "docling",
            "langchain4j-chat", "langchain4j-embeddings", "langchain4j-embeddingstore",
            "langchain4j-agent", "langchain4j-web-search",
            "openai", "kserve", "tensorflow-serving", "djl",
            "huggingface", "ai-tool");

    private static final Set<String> AI_HEADER_PREFIXES = Set.of(
            "CamelAwsBedrock", "CamelAwsTextract",
            "CamelLangChain4j", "CamelLangchain4j",
            "CamelDocling", "CamelOpenAI",
            "CamelKServe", "CamelDjl", "CamelTensorFlowServing", "CamelHuggingFace");

    @Inject
    RuntimeService runtimeService;

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Trace how a running Camel application used AI. Starts with the GenAI calls of the "
                        + "genai dev console (camel-ai-observability): a summary line, the model calls per model "
                        + "with their tokens, and the newest agent runs with each model call and tool call (name, "
                        + "time, tokens, and at camel.aiObservability.level=full the question, the answer, tool "
                        + "arguments and results). "
                        + "Then token usage, model IDs, guardrail outcomes, completion reasons and per-component "
                        + "latency of the AI components (Bedrock, LangChain4j, Docling, Textract, OpenAI, KServe, "
                        + "DJL, TensorFlow Serving, HuggingFace) from the message history and processor "
                        + "statistics. " + GenAiTraceReport.CONVERSATION_TOOL + " shows the messages of one run.")
    public AiTraceResult camel_runtime_ai_trace(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "Route ID filter (exact match or * for all, default: *)",
                     required = false) String routeFilter) {

        RuntimeService.ProcessInfo p = runtimeService.findSingleProcess(nameOrPid);
        ToolContext ctx = new ToolContext();
        ctx.selectProcess(p.pid());

        String filter = routeFilter != null && !routeFilter.isBlank() ? routeFilter : "*";

        try {
            JsonObject history = executeRegistryTool("get_history", ctx, Map.of());
            JsonObject topProcessors = executeRegistryTool("get_top_processors", ctx, Map.of());
            JsonObject routeStructure
                    = executeRegistryTool("get_route_structure", ctx, Map.of("routeId", filter));

            List<AiComponentInfo> aiComponents = extractAiComponents(routeStructure);
            List<AiHeaderInfo> aiHeaders = extractAiHeaders(history);
            List<AiProcessorStat> aiProcessorStats = extractAiProcessorStats(topProcessors, aiComponents);
            AiTraceSummary summary = buildSummary(aiComponents, aiHeaders, aiProcessorStats);
            JsonObject genAi = loadGenAi(ctx, Map.of(
                    "limit", String.valueOf(GenAiTraceReport.CONSOLE_LIMIT), "content", "true"));

            return new AiTraceResult(
                    GenAiTraceReport.summary(genAi, filter), GenAiTraceReport.genAi(genAi, filter),
                    p.name(), p.pid(),
                    aiComponents.isEmpty() ? null : aiComponents,
                    aiHeaders.isEmpty() ? null : aiHeaders,
                    aiProcessorStats.isEmpty() ? null : aiProcessorStats,
                    summary);
        } catch (ToolCallException e) {
            throw e;
        } catch (Exception e) {
            throw new ToolCallException(
                    "Failed to collect AI trace data: " + e.getMessage(), null);
        }
    }

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "The conversation of one GenAI agent run of a running Camel application: the system "
                        + "instructions, the user and assistant messages, and each tool call with its arguments and "
                        + "result, in order. Take the runId from camel_runtime_ai_trace. The messages are recorded "
                        + "at camel.aiObservability.level=full only and may hold customers' data; long texts are "
                        + "cut, and the answer says what was cut.")
    public GenAiTraceReport.Conversation camel_runtime_ai_conversation(
            @ToolArg(description = NAME_OR_PID_DESC, required = false) String nameOrPid,
            @ToolArg(description = "The runId of an agent run, as camel_runtime_ai_trace lists it") String runId) {

        RuntimeService.ProcessInfo p = runtimeService.findSingleProcess(nameOrPid);
        ToolContext ctx = new ToolContext();
        ctx.selectProcess(p.pid());
        JsonObject answer = loadGenAi(ctx, Map.of("id", runId));
        if (!GenAiTraceReport.hasConsole(answer)) {
            throw new ToolCallException(GenAiTraceReport.NO_CONSOLE, null);
        }
        GenAiTraceReport.Conversation conversation = GenAiTraceReport.conversation(answer, runId);
        if (conversation == null) {
            throw new ToolCallException(
                    "No GenAI call with runId " + runId + ": camel_runtime_ai_trace lists the runIds of the newest "
                                        + "agent runs, and the console keeps the newest 50 runs only.",
                    null);
        }
        return conversation;
    }

    /**
     * The answer of the genai dev console, or {@code null} when it cannot be read: the GenAI part of the trace then
     * says how to turn it on. Not passed through {@link McpToolNames}, as it carries the messages of the models as they
     * were.
     */
    JsonObject loadGenAi(ToolContext ctx, Map<String, String> args) {
        try {
            return RuntimeTools.toJsonObject(ToolRegistry.execute("get_genai", ctx, args));
        } catch (Exception e) {
            LOG.debugf("The genai dev console cannot be read (%s): the trace shows no GenAI calls", e.getMessage());
            return null;
        }
    }

    /**
     * Runs one registry query. A failure (the process is gone, or did not answer in time) is an error of the whole
     * call: answering with what the other queries returned would read as "no AI components".
     */
    JsonObject executeRegistryTool(String toolName, ToolContext ctx, Map<String, String> args) {
        try {
            Object result = ToolRegistry.execute(toolName, ctx, args);
            return McpToolNames.of(RuntimeTools.toJsonObject(result));
        } catch (ToolExecutionException e) {
            // such as no answer from the integration: not the same as an integration without AI components
            throw new ToolCallException(
                    "Failed to collect AI trace data (" + toolName + "): " + McpToolNames.of(e.getMessage()), null);
        }
    }

    /**
     * The endpoints of the AI components, from the route-structure console: {@code routes[].code[]} with the route id
     * on the route and the node id as {@code id} of the step.
     */
    List<AiComponentInfo> extractAiComponents(JsonObject routeStructure) {
        List<AiComponentInfo> result = new ArrayList<>();
        for (JsonObject route : objects(routeStructure.get("routes"))) {
            String routeId = route.getString("routeId");
            for (JsonObject step : objects(route.get("code"))) {
                String uri = step.getString("uri");
                String scheme = extractScheme(uri);
                if (scheme != null && AI_COMPONENT_SCHEMES.contains(scheme)) {
                    result.add(new AiComponentInfo(scheme, uri, routeId, step.getString("id")));
                }
            }
        }
        return result;
    }

    /**
     * The AI headers of the last completed exchange, from the message history: {@code traces[].message.headers[]} as
     * {@code key}, {@code type} and {@code value}.
     */
    List<AiHeaderInfo> extractAiHeaders(JsonObject history) {
        // every step repeats the headers it was reached with: the latest step has the final value
        Map<String, AiHeaderInfo> result = new LinkedHashMap<>();
        for (JsonObject trace : objects(history.get("traces"))) {
            if (!(trace.get("message") instanceof JsonObject message)) {
                continue;
            }
            for (JsonObject header : objects(message.get("headers"))) {
                String key = header.getString("key");
                Object value = header.get("value");
                if (key != null && value != null && isAiHeader(key)) {
                    result.put(key, new AiHeaderInfo(
                            key, truncateValue(value.toString(), 200), categorizeHeader(key)));
                }
            }
        }
        return new ArrayList<>(result.values());
    }

    /**
     * The statistics of the AI components, from the top console: {@code processors[]} has no endpoint, so a processor
     * is matched with the AI components by its route and node id.
     */
    List<AiProcessorStat> extractAiProcessorStats(JsonObject topProcessors, List<AiComponentInfo> aiComponents) {
        List<AiProcessorStat> result = new ArrayList<>();
        for (JsonObject processor : objects(topProcessors.get("processors"))) {
            String routeId = processor.getString("routeId");
            String processorId = processor.getString("processorId");
            AiComponentInfo component = aiComponents.stream()
                    .filter(c -> Objects.equals(c.routeId(), routeId) && Objects.equals(c.nodeId(), processorId))
                    .findFirst().orElse(null);
            if (component == null) {
                continue;
            }
            JsonObject stats = processor.get("statistics") instanceof JsonObject jo ? jo : new JsonObject();
            result.add(new AiProcessorStat(
                    processorId, component.uri(),
                    Objects.toString(stats.get("exchangesTotal"), null),
                    Objects.toString(stats.get("meanProcessingTime"), null),
                    Objects.toString(stats.get("maxProcessingTime"), null),
                    Objects.toString(stats.get("minProcessingTime"), null),
                    Objects.toString(stats.get("lastProcessingTime"), null)));
        }
        return result;
    }

    private static List<JsonObject> objects(Object array) {
        List<JsonObject> answer = new ArrayList<>();
        if (array instanceof JsonArray ja) {
            for (Object o : ja) {
                if (o instanceof JsonObject jo) {
                    answer.add(jo);
                }
            }
        }
        return answer;
    }

    private AiTraceSummary buildSummary(
            List<AiComponentInfo> components,
            List<AiHeaderInfo> headers,
            List<AiProcessorStat> stats) {

        String tokenUsage = headers.stream()
                .filter(h -> "token_usage".equals(h.category()))
                .map(AiHeaderInfo::value)
                .findFirst().orElse(null);
        String modelId = headers.stream()
                .filter(h -> "model".equals(h.category()))
                .map(AiHeaderInfo::value)
                .findFirst().orElse(null);
        String completionReason = headers.stream()
                .filter(h -> "completion".equals(h.category()))
                .map(AiHeaderInfo::value)
                .findFirst().orElse(null);
        String guardrailAction = headers.stream()
                .filter(h -> "guardrail".equals(h.category()))
                .map(AiHeaderInfo::value)
                .findFirst().orElse(null);
        String chunkCount = headers.stream()
                .filter(h -> "streaming".equals(h.category()))
                .map(AiHeaderInfo::value)
                .findFirst().orElse(null);

        return new AiTraceSummary(
                components.size(), stats.size(),
                tokenUsage, modelId, completionReason,
                guardrailAction, chunkCount,
                components.isEmpty() ? "No AI components detected in running routes" : null);
    }

    static String extractScheme(String uri) {
        if (uri == null) {
            return null;
        }
        int idx = uri.indexOf(':');
        return idx > 0 ? uri.substring(0, idx) : null;
    }

    private boolean isAiHeader(String key) {
        for (String prefix : AI_HEADER_PREFIXES) {
            if (key.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private String categorizeHeader(String header) {
        if (header.contains("TokenCount") || header.contains("Usage") || header.contains("TokenUsage")) {
            return "token_usage";
        }
        if (header.contains("Model")) {
            return "model";
        }
        if (header.contains("Guardrail")) {
            return "guardrail";
        }
        if (header.contains("CompletionReason") || header.contains("StopReason")
                || header.contains("FinishReason")) {
            return "completion";
        }
        if (header.contains("ChunkCount") || header.contains("Stream")) {
            return "streaming";
        }
        if (header.contains("Operation")) {
            return "operation";
        }
        return "other";
    }

    private static String truncateValue(String s, int maxLen) {
        return s.length() <= maxLen ? s : s.substring(0, maxLen) + "...";
    }

    // ---- Result records ----

    record AiTraceResult(
            String genAiSummary,
            GenAiTraceReport.GenAi genAi,
            String processName,
            long pid,
            List<AiComponentInfo> aiComponents,
            List<AiHeaderInfo> aiHeaders,
            List<AiProcessorStat> aiProcessorStats,
            AiTraceSummary summary) {
    }

    record AiComponentInfo(
            String scheme,
            String uri,
            String routeId,
            String nodeId) {
    }

    record AiHeaderInfo(
            String header,
            String value,
            String category) {
    }

    record AiProcessorStat(
            String processorId,
            String uri,
            String totalExchanges,
            String meanMs,
            String maxMs,
            String minMs,
            String lastMs) {
    }

    record AiTraceSummary(
            int aiComponentCount,
            int aiProcessorStatCount,
            String tokenUsage,
            String modelId,
            String completionReason,
            String guardrailAction,
            String chunkCount,
            String note) {
    }
}
