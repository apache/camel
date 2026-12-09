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
package org.apache.camel.component.langchain4j.core.guardrails;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.guardrail.InputGuardrailException;
import dev.langchain4j.guardrail.OutputGuardrailException;
import dev.langchain4j.guardrail.config.OutputGuardrailsConfig;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.service.AiServices;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.apache.camel.component.ai.guardrail.AiGuardrailConstants.MESSAGE;
import static org.apache.camel.component.ai.guardrail.AiGuardrailConstants.OUTCOME;
import static org.apache.camel.component.ai.guardrail.AiGuardrailConstants.REPROMPT;
import static org.apache.camel.component.ai.guardrail.AiGuardrailConstants.USER_MESSAGE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The retry and reprompt outcomes of ai-guardrail output routes, run by the LangChain4j retry loop, with a scripted
 * model and no network.
 */
class CamelRouteGuardrailRetryTest {

    interface Assistant {
        String chat(String message);
    }

    // answers the scripted answers in order, the last one again when there are no more, and records the requests
    static class ScriptedModel implements ChatModel {
        final List<String> answers;
        final List<List<ChatMessage>> requests = new ArrayList<>();

        ScriptedModel(String... answers) {
            this.answers = List.of(answers);
        }

        @Override
        public ChatResponse doChat(ChatRequest request) {
            requests.add(List.copyOf(request.messages()));
            String answer = answers.get(Math.min(requests.size(), answers.size()) - 1);
            return ChatResponse.builder().aiMessage(AiMessage.from(answer)).build();
        }
    }

    private CamelContext context;
    // the user message each call of the reprompt route got
    private final List<String> userMessages = new CopyOnWriteArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        context = new DefaultCamelContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("ai-guardrail:retry?type=output&tags=retry")
                        .choice()
                        .when(body().contains("bad"))
                        .setHeader(OUTCOME, constant("retry")).setHeader(MESSAGE, constant("bad answer"))
                        .otherwise()
                        .setHeader(OUTCOME, constant("success"))
                        .end();

                from("ai-guardrail:reprompt?type=output&tags=reprompt")
                        .process(e -> userMessages.add(e.getProperty(USER_MESSAGE, String.class)))
                        .choice()
                        .when(body().contains("bad"))
                        .setHeader(OUTCOME, constant("reprompt")).setHeader(MESSAGE, constant("bad answer"))
                        .setHeader(REPROMPT, constant("Answer without bad words"))
                        .otherwise()
                        .setHeader(OUTCOME, constant("success"))
                        .end();

                // a failure before a retry is dropped: only the retry counts, as in LangChain4j
                from("ai-guardrail:early?type=output&tags=drop&order=1")
                        .choice()
                        .when(body().contains("bad"))
                        .setHeader(OUTCOME, constant("failure")).setHeader(MESSAGE, constant("early failure"))
                        .otherwise()
                        .setHeader(OUTCOME, constant("success"))
                        .end();
                from("ai-guardrail:late?type=output&tags=drop&order=2")
                        .choice()
                        .when(body().contains("bad"))
                        .setHeader(OUTCOME, constant("retry"))
                        .otherwise()
                        .setHeader(OUTCOME, constant("success"))
                        .end();

                from("ai-guardrail:input-retry?type=input&tags=input-retry").setHeader(OUTCOME, constant("retry"));
            }
        });
        context.start();
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    private Assistant assistant(ScriptedModel model, String tag, Integer maxRetries) {
        AiServices<Assistant> builder = AiServices.builder(Assistant.class)
                .chatModel(model)
                .outputGuardrails(new CamelRouteOutputGuardrail(context, List.of(tag)));
        if (maxRetries != null) {
            builder.outputGuardrailsConfig(OutputGuardrailsConfig.builder().maxRetries(maxRetries).build());
        }
        return builder.build();
    }

    @Test
    void retryCallsTheModelAgain() {
        ScriptedModel model = new ScriptedModel("bad", "good");
        assertThat(assistant(model, "retry", null).chat("hello")).isEqualTo("good");
        assertThat(model.requests).hasSize(2);
        // a retry sends the same prompt again, with the rejected answer (the temporary memory of the call)
        assertThat(lastText(model.requests.get(1))).isEqualTo("hello");
        assertThat(model.requests.get(1).get(model.requests.get(1).size() - 1)).isEqualTo(AiMessage.from("bad"));
    }

    @Test
    void repromptAddsTheRepromptToTheNextCall() {
        ScriptedModel model = new ScriptedModel("bad", "good");
        assertThat(assistant(model, "reprompt", null).chat("hello")).isEqualTo("good");
        assertThat(model.requests).hasSize(2);
        assertThat(lastText(model.requests.get(0))).isEqualTo("hello");
        assertThat(lastText(model.requests.get(1))).isEqualTo("Answer without bad words");
        // the second answer is checked against the question, not against the reprompt
        assertThat(userMessages).containsExactly("hello", "hello");
    }

    @Test
    void repromptWorksWithAChatMemory() {
        ScriptedModel model = new ScriptedModel("bad", "good");
        Assistant assistant = AiServices.builder(Assistant.class)
                .chatModel(model)
                .chatMemory(MessageWindowChatMemory.withMaxMessages(10))
                .outputGuardrails(new CamelRouteOutputGuardrail(context, List.of("reprompt")))
                .build();
        assertThat(assistant.chat("hello")).isEqualTo("good");
        assertThat(model.requests).hasSize(2);
        assertThat(lastText(model.requests.get(1))).isEqualTo("Answer without bad words");
        assertThat(userMessages).containsExactly("hello", "hello");

        // the next question of the conversation is its own user message
        assertThat(assistant.chat("next question")).isEqualTo("good");
        assertThat(userMessages).containsExactly("hello", "hello", "next question");
    }

    @Test
    void earlierFailureIsDroppedByARetry() {
        ScriptedModel model = new ScriptedModel("bad", "good");
        assertThat(assistant(model, "drop", null).chat("hello")).isEqualTo("good");
        assertThat(model.requests).hasSize(2);
    }

    @Test
    void exhaustedRetriesFailWithTheLangChain4jDefault() {
        ScriptedModel model = new ScriptedModel("bad");
        assertThatThrownBy(() -> assistant(model, "retry", null).chat("hello"))
                .isInstanceOf(OutputGuardrailException.class)
                .hasMessageContaining("maximum number of retries")
                .hasMessageContaining("bad answer");
        // the default of LangChain4j: two checks, one retry
        assertThat(model.requests).hasSize(OutputGuardrailsConfig.MAX_RETRIES_DEFAULT);
    }

    @Test
    void maxRetriesOfLangChain4jIsHonoured() {
        ScriptedModel three = new ScriptedModel("bad");
        assertThatThrownBy(() -> assistant(three, "retry", 3).chat("hello"))
                .isInstanceOf(OutputGuardrailException.class);
        assertThat(three.requests).hasSize(3);

        ScriptedModel one = new ScriptedModel("bad");
        assertThatThrownBy(() -> assistant(one, "reprompt", 1).chat("hello"))
                .isInstanceOf(OutputGuardrailException.class)
                .hasMessageContaining("maximum number of retries");
        assertThat(one.requests).hasSize(1);
    }

    @Test
    void retryOnAnInputRouteFailsClosed() {
        ScriptedModel model = new ScriptedModel("good");
        Assistant assistant = AiServices.builder(Assistant.class)
                .chatModel(model)
                .inputGuardrails(new CamelRouteInputGuardrail(context, List.of("input-retry")))
                .build();
        assertThatThrownBy(() -> assistant.chat("hello"))
                .isInstanceOf(InputGuardrailException.class)
                .hasMessageContaining("Guardrail 'input-retry' returned retry on an input guardrail");
        assertThat(model.requests).isEmpty();
    }

    // the text of the last user message
    private static String lastText(List<ChatMessage> messages) {
        String text = null;
        for (ChatMessage message : messages) {
            if (message instanceof UserMessage user) {
                text = user.singleText();
            }
        }
        return text;
    }
}
