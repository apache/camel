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
import java.util.concurrent.CopyOnWriteArrayList;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.guardrail.InputGuardrailException;
import dev.langchain4j.guardrail.OutputGuardrailException;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.langchain4j.agent.api.AgentConfiguration;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The guardrailTags option set the way the YAML and XML DSLs set it: in the endpoint URI string, or as string endpoint
 * parameters.
 */
class LangChain4jAgentRouteGuardrailsStringOptionTest {

    /** The prompts the model received; the model answers "echo:" + the prompt. */
    private final List<String> prompts = new CopyOnWriteArrayList<>();

    @ParameterizedTest
    @ValueSource(strings = { "uri", "parameters" })
    void callGoesThroughBothGuardrails(String mode) throws Exception {
        try (CamelContext context = context(mode)) {
            assertThat(context.createProducerTemplate().requestBody("direct:support", "hello", String.class))
                    .isEqualTo("echo:hello[in][out]");
            assertThat(prompts).containsExactly("hello[in]");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "uri", "parameters" })
    void inputGuardrailBlocksThePrompt(String mode) throws Exception {
        try (CamelContext context = context(mode)) {
            assertThatThrownBy(() -> context.createProducerTemplate()
                    .requestBody("direct:support", "my SSN is 123-45-6789", String.class))
                    .cause().isInstanceOf(InputGuardrailException.class).hasMessageContaining("SSN is not allowed");
            assertThat(prompts).isEmpty();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "uri", "parameters" })
    void outputGuardrailBlocksTheAnswer(String mode) throws Exception {
        try (CamelContext context = context(mode)) {
            assertThatThrownBy(() -> context.createProducerTemplate().requestBody("direct:support", "bad", String.class))
                    .cause().isInstanceOf(OutputGuardrailException.class).hasMessageContaining("bad answer");
            assertThat(prompts).containsExactly("bad[in]");
        }
    }

    private CamelContext context(String mode) throws Exception {
        CamelContext context = new DefaultCamelContext();
        context.getRegistry().bind("agentConfig", new AgentConfiguration().withChatModel(echoModel()));
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                Endpoint agent = "uri".equals(mode)
                        ? getContext()
                                .getEndpoint("langchain4j-agent:support?agentConfiguration=#agentConfig&guardrailTags=support")
                        : getContext().getEndpoint("langchain4j-agent:support",
                                Map.of("agentConfiguration", "#agentConfig", "guardrailTags", "support"));
                from("direct:support").to(agent);

                from("ai-guardrail:no-ssn?type=input&tags=support")
                        .choice()
                        .when(simple("${body} regex '(?s).*\\b\\d{3}-\\d{2}-\\d{4}\\b.*'"))
                        .setHeader("CamelAiGuardrailOutcome", constant("failure"))
                        .setHeader("CamelAiGuardrailMessage", constant("SSN is not allowed"))
                        .otherwise()
                        .setHeader("CamelAiGuardrailOutcome", constant("rewrite"))
                        .setBody(simple("${body}[in]"));

                from("ai-guardrail:no-bad-answer?type=output&tags=support")
                        .choice()
                        .when(simple("${body} contains 'bad'"))
                        .setHeader("CamelAiGuardrailOutcome", constant("failure"))
                        .setHeader("CamelAiGuardrailMessage", constant("bad answer"))
                        .otherwise()
                        .setHeader("CamelAiGuardrailOutcome", constant("rewrite"))
                        .setBody(simple("${body}[out]"));
            }
        });
        context.start();
        return context;
    }

    private ChatModel echoModel() {
        return new ChatModel() {
            @Override
            public ChatResponse doChat(ChatRequest request) {
                String prompt = null;
                for (ChatMessage message : request.messages()) {
                    if (message instanceof UserMessage user) {
                        prompt = user.singleText();
                    }
                }
                prompts.add(prompt);
                return ChatResponse.builder().aiMessage(AiMessage.from("echo:" + prompt)).build();
            }
        };
    }
}
