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

import java.util.List;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AiTraceToolsTest {

    private AiTraceTools tools;

    @BeforeEach
    void setUp() {
        tools = new AiTraceTools();
    }

    @Test
    void shouldExtractAiComponentsFromRouteStructure() {
        List<AiTraceTools.AiComponentInfo> result = tools.extractAiComponents(json(ROUTE_STRUCTURE));

        assertThat(result).containsExactly(
                new AiTraceTools.AiComponentInfo("aws-bedrock", "aws-bedrock:label", "ai-route", "to1"),
                new AiTraceTools.AiComponentInfo("docling", "docling:convert", "ai-route", "to2"));
    }

    @Test
    void shouldIgnoreNonAiComponents() {
        JsonObject structure = json("""
                {"routes": [{"routeId": "r", "from": "kafka:in", "code": [
                  {"line": 1, "type": "route", "id": "r", "level": 0, "code": "route"},
                  {"line": 2, "type": "from", "id": "r", "level": 1, "code": "from[kafka:in]", "uri": "kafka:in"},
                  {"line": 3, "type": "to", "id": "to1", "level": 2, "code": "to[kafka:out]", "uri": "kafka:out"}]}]}
                """);

        assertThat(tools.extractAiComponents(structure)).isEmpty();
    }

    @Test
    void shouldExtractAiHeadersFromMessageHistory() {
        List<AiTraceTools.AiHeaderInfo> result = tools.extractAiHeaders(json(HISTORY));

        assertThat(result).extracting(AiTraceTools.AiHeaderInfo::header).containsExactlyInAnyOrder(
                "CamelAwsBedrockChunkCount", "CamelAwsBedrockCompletionReason", "CamelAwsBedrockGuardrailOutput",
                "CamelAwsBedrockTokenCount");
        // the value at the latest step
        assertThat(result).filteredOn(h -> "CamelAwsBedrockTokenCount".equals(h.header()))
                .singleElement()
                .satisfies(h -> {
                    assertThat(h.value()).isEqualTo("1500");
                    assertThat(h.category()).isEqualTo("token_usage");
                });
    }

    @Test
    void shouldCategorizeHeadersCorrectly() {
        JsonObject history = history(
                header("CamelAwsBedrockConverseUsage", "{input: 100, output: 400}"),
                header("CamelAwsBedrockCompletionReason", "end_turn"),
                header("CamelAwsBedrockChunkCount", "5"),
                header("CamelAwsBedrockGuardrailAssessments", "[]"),
                header("CamelAwsBedrockOperation", "converse"),
                header("CamelOpenAIModel", "gpt-4o"));

        assertThat(tools.extractAiHeaders(history)).extracting(AiTraceTools.AiHeaderInfo::category)
                .containsExactlyInAnyOrder("token_usage", "completion", "streaming", "guardrail", "operation", "model");
    }

    @Test
    void shouldExtractAiProcessorStats() {
        List<AiTraceTools.AiComponentInfo> components = tools.extractAiComponents(json(ROUTE_STRUCTURE));

        List<AiTraceTools.AiProcessorStat> result = tools.extractAiProcessorStats(json(TOP_PROCESSORS), components);

        assertThat(result).containsExactly(
                new AiTraceTools.AiProcessorStat("to1", "aws-bedrock:label", "42", "1200", "3500", "450", "980"));
    }

    @Test
    void shouldHandleEmptyInputGracefully() {
        assertThat(tools.extractAiComponents(new JsonObject())).isEmpty();
        assertThat(tools.extractAiHeaders(new JsonObject())).isEmpty();
        assertThat(tools.extractAiProcessorStats(new JsonObject(), List.of())).isEmpty();
    }

    @Test
    void shouldExtractSchemeCorrectly() {
        assertThat(AiTraceTools.extractScheme("aws-bedrock:label")).isEqualTo("aws-bedrock");
        assertThat(AiTraceTools.extractScheme("docling:convert")).isEqualTo("docling");
        assertThat(AiTraceTools.extractScheme("langchain4j-chat:model")).isEqualTo("langchain4j-chat");
        assertThat(AiTraceTools.extractScheme(null)).isNull();
        assertThat(AiTraceTools.extractScheme("noscheme")).isNull();
    }

    @Test
    void shouldDetectAiComponentsOfEveryKind() {
        JsonObject structure = json("""
                {"routes": [{"routeId": "r", "from": "timer:t", "code": [
                  {"type": "to", "id": "a", "uri": "langchain4j-chat:myModel"},
                  {"type": "to", "id": "b", "uri": "aws2-textract:detect"},
                  {"type": "to", "id": "c", "uri": "langchain4j-web-search:search"},
                  {"type": "to", "id": "d", "uri": "langchain4j-embeddingstore:store"}]}]}
                """);

        assertThat(tools.extractAiComponents(structure)).extracting(AiTraceTools.AiComponentInfo::scheme)
                .containsExactly("langchain4j-chat", "aws2-textract", "langchain4j-web-search",
                        "langchain4j-embeddingstore");
    }

    @Test
    void shouldExtractOpenAiAndTextractHeaders() {
        JsonObject history = history(
                header("CamelOpenAIModel", "gpt-4o"),
                header("CamelOpenAIFinishReason", "stop"),
                header("CamelAwsTextractJobId", "job-123"),
                header("breadcrumbId", "abc-123"));

        assertThat(tools.extractAiHeaders(history)).extracting(AiTraceTools.AiHeaderInfo::header)
                .containsExactly("CamelOpenAIModel", "CamelOpenAIFinishReason", "CamelAwsTextractJobId");
    }

    // the shape of the route-structure console
    private static final String ROUTE_STRUCTURE = """
            {"routes": [{"routeId": "ai-route", "from": "direct:start", "source": "ai.yaml", "code": [
              {"line": 1, "type": "route", "id": "ai-route", "level": 0, "code": "route[ai-route]"},
              {"line": 2, "type": "from", "id": "ai-route", "level": 1, "code": "from[direct:start]",
               "uri": "direct:start"},
              {"line": 3, "type": "to", "id": "to1", "level": 2, "code": "to[aws-bedrock:label]",
               "uri": "aws-bedrock:label", "remote": true},
              {"line": 4, "type": "to", "id": "to2", "level": 2, "code": "to[docling:convert]",
               "uri": "docling:convert"},
              {"line": 5, "type": "log", "id": "log1", "level": 2, "code": "log[done]"}]}]}
            """;

    // the shape of the top console for the processors (camel cmd top-processors)
    private static final String TOP_PROCESSORS = """
            {"processors": [
              {"routeId": "ai-route", "processorId": "to1", "location": "ai.yaml:3", "statistics": {
                "exchangesTotal": 42, "exchangesFailed": 0, "exchangesInflight": 0, "meanProcessingTime": 1200,
                "maxProcessingTime": 3500, "minProcessingTime": 450, "lastProcessingTime": 980,
                "deltaProcessingTime": 10, "totalProcessingTime": 50400}},
              {"routeId": "ai-route", "processorId": "log1", "statistics": {
                "exchangesTotal": 42, "meanProcessingTime": 0}},
              {"routeId": "other-route", "processorId": "to9", "statistics": {
                "exchangesTotal": 7, "meanProcessingTime": 3}}]}
            """;

    // the shape of the message-history console: the headers of each step as key, type and value
    private static final String HISTORY = """
            {"name": "camel-1", "traces": [
              {"uid": 1, "first": true, "routeId": "ai-route", "nodeId": "to1", "exchangeId": "E1", "message": {
                "exchangeId": "E1",
                "headers": [
                  {"key": "breadcrumbId", "type": "java.lang.String", "value": "abc-123"},
                  {"key": "CamelAwsBedrockTokenCount", "type": "java.lang.Integer", "value": 900}]}},
              {"uid": 2, "last": true, "routeId": "ai-route", "nodeId": "log1", "exchangeId": "E1", "message": {
                "exchangeId": "E1",
                "headers": [
                  {"key": "breadcrumbId", "type": "java.lang.String", "value": "abc-123"},
                  {"key": "CamelAwsBedrockChunkCount", "type": "java.lang.Integer", "value": 12},
                  {"key": "CamelAwsBedrockCompletionReason", "type": "java.lang.String", "value": "end_turn"},
                  {"key": "CamelAwsBedrockGuardrailOutput", "type": "java.lang.String", "value": "allowed"},
                  {"key": "CamelAwsBedrockTokenCount", "type": "java.lang.Integer", "value": 1500},
                  {"key": "CamelAwsBedrockEmpty", "type": "java.lang.String"}]}}]}
            """;

    private static JsonObject history(JsonObject... headers) {
        JsonObject message = new JsonObject();
        message.put("headers", new JsonArray(List.of(headers)));
        JsonObject trace = new JsonObject();
        trace.put("message", message);
        JsonObject history = new JsonObject();
        history.put("traces", new JsonArray(List.of(trace)));
        return history;
    }

    private static JsonObject header(String key, String value) {
        JsonObject header = new JsonObject();
        header.put("key", key);
        header.put("type", "java.lang.String");
        header.put("value", value);
        return header;
    }

    private static JsonObject json(String text) {
        return Jsoner.deserialize(text, new JsonObject());
    }
}
