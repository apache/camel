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
package org.apache.camel.component.langchain4j.agent;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.ai.guardrail.AiGuardrailConstants;
import org.apache.camel.component.langchain4j.agent.RecordingGenAiTracer.RecordingSpan;
import org.apache.camel.component.langchain4j.agent.api.AgentConfiguration;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28415: the guardrail routes of an agent call run on their own exchange on the guardrail pool, but their spans
 * are children of the agent call span, in the trace of the caller. No header of the caller reaches them.
 */
class LangChain4jAgentRouteGuardrailsTracingTest extends CamelTestSupport {

    private static final String CALLER_HEADER = "callerSecret";

    private RecordingGenAiTracer tracer;

    /** The headers each guardrail route received, by route id. */
    private final Map<String, Map<String, Object>> guardrailHeaders = new ConcurrentHashMap<>();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        tracer = new RecordingGenAiTracer();
        CamelContextAware.trySetCamelContext(tracer, context);
        tracer.init(context);
        return context;
    }

    @Override
    protected void bindToRegistry(Registry registry) {
        ChatModel echoModel = new ChatModel() {
            @Override
            public ChatResponse doChat(ChatRequest request) {
                return ChatResponse.builder().aiMessage(AiMessage.from("echo")).build();
            }
        };
        registry.bind("agentConfig", new AgentConfiguration().withChatModel(echoModel));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:agent").routeId("agent")
                        .setHeader(CALLER_HEADER, constant("not for the guardrails"))
                        .to("langchain4j-agent:traced?agentConfiguration=#agentConfig&guardrailTags=traced");

                from("ai-guardrail:checkPrompt?type=input&tags=traced").routeId("checkPrompt")
                        .process(e -> guardrailHeaders.put("checkPrompt", Map.copyOf(e.getMessage().getHeaders())))
                        .setHeader(AiGuardrailConstants.OUTCOME, constant("success"));
                from("ai-guardrail:checkAnswer?type=output&tags=traced").routeId("checkAnswer")
                        .process(e -> guardrailHeaders.put("checkAnswer", Map.copyOf(e.getMessage().getHeaders())))
                        .setHeader(AiGuardrailConstants.OUTCOME, constant("success"));
            }
        };
    }

    @Test
    void guardrailRouteSpansAreChildrenOfTheAgentCallSpan() {
        assertThat(template.requestBody("direct:agent", "hello", String.class)).isEqualTo("echo");

        RecordingSpan agentCall = tracer.span("langchain4j-agent");
        for (String guardrail : List.of("checkPrompt", "checkAnswer")) {
            RecordingSpan guardrailRoute = routeSpan(guardrail);
            // a child of the agent call span, so in the trace of the caller
            assertThat(guardrailRoute.parent()).as("parent of %s", guardrail).isSameAs(agentCall);
        }
    }

    @Test
    void guardrailRoutesGetNoHeaderOfTheCaller() {
        template.requestBody("direct:agent", "hello", String.class);

        assertThat(guardrailHeaders).containsOnlyKeys("checkPrompt", "checkAnswer");
        guardrailHeaders.values().forEach(headers -> assertThat(headers).doesNotContainKey(CALLER_HEADER));
    }

    // the span of the guardrail route, which runs on its own exchange
    private RecordingSpan routeSpan(String routeId) {
        List<RecordingSpan> spans = tracer.spans("ai-guardrail").stream()
                .filter(span -> routeId.equals(span.tags().get("camel.route.id")))
                .toList();
        assertThat(spans).as("spans of route %s", routeId).hasSize(1);
        return spans.get(0);
    }
}
