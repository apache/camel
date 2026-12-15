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
import java.util.concurrent.CopyOnWriteArrayList;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.guardrail.OutputGuardrail;
import dev.langchain4j.guardrail.OutputGuardrailException;
import dev.langchain4j.guardrail.OutputGuardrailResult;
import dev.langchain4j.guardrail.config.OutputGuardrailsConfig;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.apache.camel.Exchange;
import org.apache.camel.Producer;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.ai.guardrail.AiGuardrailConstants;
import org.apache.camel.component.langchain4j.agent.api.AgentConfiguration;
import org.apache.camel.component.langchain4j.agent.api.Headers;
import org.apache.camel.spi.Registry;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The retry and reprompt outcomes of ai-guardrail output routes through guardrailTags, and the guardrailMaxRetries
 * option.
 */
class LangChain4jAgentRouteGuardrailsRetryTest extends CamelTestSupport {

    /** The prompts the model received; the model answers "echo:" + the prompt. */
    private final List<String> prompts = new CopyOnWriteArrayList<>();
    /** The user messages the output guardrail route got. */
    private final List<String> userMessages = new CopyOnWriteArrayList<>();

    /** An output guardrail class, without routes: retries answers that contain "retry-me". */
    public static class RetryGuardrail implements OutputGuardrail {
        @Override
        public OutputGuardrailResult validate(AiMessage responseFromLLM) {
            return responseFromLLM.text().contains("retry-me") ? retry("try again") : success();
        }
    }

    @BeforeEach
    void reset() {
        prompts.clear();
        userMessages.clear();
    }

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("agentConfig", new AgentConfiguration().withChatModel(echoModel()));
        // a customizer that sets 4 checks
        registry.bind("customizedConfig", new AgentConfiguration().withChatModel(echoModel())
                .withAiServicesCustomizer(builder -> builder.outputGuardrailsConfig(
                        OutputGuardrailsConfig.builder().maxRetries(4).build())));
        registry.bind("memoryConfig", new AgentConfiguration().withChatModel(echoModel())
                .withChatMemoryProvider(memoryId -> MessageWindowChatMemory.withMaxMessages(10)));
        registry.bind("classConfig", new AgentConfiguration().withChatModel(echoModel())
                .withOutputGuardrailClasses(List.of(RetryGuardrail.class)));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:default")
                        .to("langchain4j-agent:default?agentConfiguration=#agentConfig&guardrailTags=retry");
                from("direct:three")
                        .to("langchain4j-agent:three?agentConfiguration=#agentConfig&guardrailTags=retry"
                            + "&guardrailMaxRetries=3");
                from("direct:one")
                        .to("langchain4j-agent:one?agentConfiguration=#agentConfig&guardrailTags=retry"
                            + "&guardrailMaxRetries=1");
                from("direct:zero")
                        .to("langchain4j-agent:zero?agentConfiguration=#agentConfig&guardrailTags=retry"
                            + "&guardrailMaxRetries=0");
                from("direct:memory")
                        .to("langchain4j-agent:memory?agentConfiguration=#memoryConfig&guardrailTags=retry"
                            + "&guardrailMaxRetries=3");
                from("direct:noTags")
                        .to("langchain4j-agent:noTags?agentConfiguration=#classConfig&guardrailMaxRetries=3");
                from("direct:customized")
                        .to("langchain4j-agent:customized?agentConfiguration=#customizedConfig&guardrailTags=retry");
                from("direct:customizedOption")
                        .to("langchain4j-agent:customizedOption?agentConfiguration=#customizedConfig"
                            + "&guardrailTags=retry&guardrailMaxRetries=3");

                from("ai-guardrail:checkAnswer?type=output&tags=retry")
                        .process(e -> userMessages.add(e.getProperty(AiGuardrailConstants.USER_MESSAGE, String.class)))
                        .choice()
                        .when(body().contains("retry-me"))
                        .setHeader(AiGuardrailConstants.OUTCOME, constant("retry"))
                        .setHeader(AiGuardrailConstants.MESSAGE, constant("try again"))
                        .when(body().contains("reprompt-me"))
                        .setHeader(AiGuardrailConstants.OUTCOME, constant("reprompt"))
                        .setHeader(AiGuardrailConstants.REPROMPT, constant("be nice"))
                        .otherwise()
                        .setHeader(AiGuardrailConstants.OUTCOME, constant("success"));
            }
        };
    }

    @Test
    void repromptCallsTheModelWithTheReprompt() {
        assertThat(template.requestBody("direct:default", "reprompt-me", String.class)).isEqualTo("echo:be nice");
        assertThat(prompts).containsExactly("reprompt-me", "be nice");
    }

    @Test
    void exhaustedRetriesUseTheLangChain4jDefault() {
        assertThatThrownBy(() -> template.requestBody("direct:default", "retry-me", String.class))
                .cause().isInstanceOf(OutputGuardrailException.class)
                .hasMessageContaining("maximum number of retries").hasMessageContaining("try again");
        assertThat(prompts).hasSize(OutputGuardrailsConfig.MAX_RETRIES_DEFAULT);
    }

    @Test
    void guardrailMaxRetriesSetsTheNumberOfChecks() {
        assertThatThrownBy(() -> template.requestBody("direct:three", "retry-me", String.class))
                .cause().isInstanceOf(OutputGuardrailException.class);
        assertThat(prompts).hasSize(3);
    }

    @Test
    void guardrailMaxRetriesOfOneDisablesRetries() {
        assertThatThrownBy(() -> template.requestBody("direct:one", "retry-me", String.class))
                .cause().isInstanceOf(OutputGuardrailException.class);
        assertThat(prompts).hasSize(1);
    }

    @Test
    void guardrailMaxRetriesOfZeroDisablesRetries() {
        assertThatThrownBy(() -> template.requestBody("direct:zero", "retry-me", String.class))
                .cause().isInstanceOf(OutputGuardrailException.class);
        assertThat(prompts).hasSize(1);
    }

    @Test
    void guardrailMaxRetriesWorksWithAChatMemory() {
        assertThatThrownBy(() -> template.requestBodyAndHeader("direct:memory", "retry-me", Headers.MEMORY_ID, "m1",
                String.class))
                .cause().isInstanceOf(OutputGuardrailException.class);
        assertThat(prompts).hasSize(3);

        prompts.clear();
        userMessages.clear();
        assertThat(template.requestBodyAndHeader("direct:memory", "reprompt-me", Headers.MEMORY_ID, "m2",
                String.class)).isEqualTo("echo:be nice");
        assertThat(prompts).containsExactly("reprompt-me", "be nice");
        // the user message of the first attempt, also after the reprompt
        assertThat(userMessages).containsExactly("reprompt-me", "reprompt-me");
    }

    @Test
    void guardrailMaxRetriesWorksWithoutGuardrailTags() {
        // the option also applies to the guardrail classes of the AgentConfiguration
        assertThatThrownBy(() -> template.requestBody("direct:noTags", "retry-me", String.class))
                .cause().isInstanceOf(OutputGuardrailException.class)
                .hasMessageContaining("try again");
        assertThat(prompts).hasSize(3);
    }

    @Test
    void customizerSetsTheMaxRetriesWithoutTheOption() {
        assertThatThrownBy(() -> template.requestBody("direct:customized", "retry-me", String.class))
                .cause().isInstanceOf(OutputGuardrailException.class);
        assertThat(prompts).hasSize(4);
    }

    @Test
    void guardrailMaxRetriesWinsOverTheCustomizer() {
        assertThatThrownBy(() -> template.requestBody("direct:customizedOption", "retry-me", String.class))
                .cause().isInstanceOf(OutputGuardrailException.class);
        assertThat(prompts).hasSize(3);
    }

    @Test
    void guardrailMaxRetriesWinsOverAQuarkusLikeConfigBuilder() throws Exception {
        // the stub builder ignores maxRetries, as on Quarkus: the agent must not use OutputGuardrailsConfig.builder()
        Producer producer = context.getEndpoint(
                "langchain4j-agent:quarkusLike?agentConfiguration=#agentConfig&guardrailTags=retry&guardrailMaxRetries=3")
                .createProducer();
        try {
            QuarkusLikeOutputGuardrailsConfigBuilderFactory.withConfiguredMaxRetries(1, () -> {
                ServiceHelper.startService(producer);
                Exchange exchange = new DefaultExchange(context);
                exchange.getMessage().setBody("retry-me");
                assertThatThrownBy(() -> producer.process(exchange)).isInstanceOf(OutputGuardrailException.class);
                return null;
            });
        } finally {
            ServiceHelper.stopService(producer);
        }
        assertThat(prompts).hasSize(3);
    }

    @Test
    void negativeGuardrailMaxRetriesIsRejected() {
        assertThatThrownBy(() -> context.getEndpoint(
                "langchain4j-agent:negative?agentConfiguration=#agentConfig&guardrailMaxRetries=-1"))
                .hasStackTraceContaining("guardrailMaxRetries must be zero or positive, but was: -1");
    }

    @Test
    void guardrailMaxRetriesNeedsAnInlineAgent() throws Exception {
        Producer producer = context.getEndpoint("langchain4j-agent:noConfig?guardrailMaxRetries=2").createProducer();
        assertThatThrownBy(() -> ServiceHelper.startService(producer))
                .hasStackTraceContaining("guardrailMaxRetries of langchain4j-agent:noConfig needs an agent that Camel"
                                         + " creates inline");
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
