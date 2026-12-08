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
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.guardrail.ChatExecutor;
import dev.langchain4j.guardrail.GuardrailRequestParams;
import dev.langchain4j.guardrail.GuardrailResult;
import dev.langchain4j.guardrail.InputGuardrailException;
import dev.langchain4j.guardrail.InputGuardrailRequest;
import dev.langchain4j.guardrail.InputGuardrailResult;
import dev.langchain4j.guardrail.OutputGuardrailException;
import dev.langchain4j.guardrail.OutputGuardrailRequest;
import dev.langchain4j.guardrail.OutputGuardrailResult;
import dev.langchain4j.invocation.InvocationContext;
import dev.langchain4j.invocation.InvocationParameters;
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
import static org.apache.camel.component.ai.guardrail.AiGuardrailConstants.USER_MESSAGE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * LangChain4j runs ai-guardrail routes through CamelRouteInputGuardrail and CamelRouteOutputGuardrail, with a scripted
 * model and no network.
 */
class CamelRouteGuardrailTest {

    interface Assistant {
        String chat(String message);
    }

    // answers "Echo: <last user text>" and records the prompts it received
    static class EchoModel implements ChatModel {
        final List<String> prompts = new ArrayList<>();

        @Override
        public ChatResponse doChat(ChatRequest request) {
            String text = ((UserMessage) request.messages().get(request.messages().size() - 1)).singleText();
            prompts.add(text);
            return ChatResponse.builder().aiMessage(AiMessage.from("Echo: " + text)).build();
        }
    }

    private CamelContext context;
    private EchoModel model;
    private Assistant assistant;

    @BeforeEach
    void setUp() throws Exception {
        context = new DefaultCamelContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("ai-guardrail:ssn?type=input&tags=support")
                        .choice()
                        .when(body().contains("123-45-6789"))
                        .setHeader(OUTCOME, constant("failure"))
                        .setHeader(MESSAGE, constant("SSN is not allowed"))
                        .when(body().contains("password"))
                        .setHeader(OUTCOME, constant("rewrite"))
                        .transform(body().regexReplaceAll("password", "[removed]"))
                        .when(body().contains("http"))
                        .setBody(constant("{\"status\":200}"))
                        .setHeader(OUTCOME, constant("success"))
                        .when(body().contains("boom"))
                        .throwException(new IllegalStateException("backend down"))
                        .when(body().contains("silent"))
                        .log("no outcome")
                        .otherwise()
                        .setHeader(OUTCOME, constant("success"))
                        .end();

                from("ai-guardrail:grounded?type=output&tags=support")
                        .choice()
                        .when(exchangeProperty(USER_MESSAGE).contains("redact"))
                        .setHeader(OUTCOME, constant("rewrite"))
                        .setBody(constant("[redacted]"))
                        .when(body().contains("reject"))
                        .setHeader(OUTCOME, constant("failure"))
                        .setHeader(MESSAGE, constant("Answer rejected"))
                        .when(body().contains("boom"))
                        .throwException(new IllegalStateException("backend down"))
                        .otherwise()
                        .setHeader(OUTCOME, constant("success"))
                        .end();

                // two failures and a rewrite between them: LangChain4j semantics, one failure with both messages
                from("ai-guardrail:first?type=input&tags=many&order=1")
                        .setHeader(OUTCOME, constant("failure"))
                        .setHeader(MESSAGE, constant("first rejected"));
                from("ai-guardrail:mask?type=input&tags=many&order=2")
                        .setHeader(OUTCOME, constant("rewrite"))
                        .setBody(constant("masked"));
                from("ai-guardrail:second?type=input&tags=many&order=3")
                        .setHeader(OUTCOME, constant("failure"))
                        .setHeader(MESSAGE, simple("second rejected ${body}"));

                from("ai-guardrail:context?type=input&tags=context")
                        .setHeader(OUTCOME, constant("rewrite"))
                        .setBody(simple("${exchangeProperty.CamelAiGuardrailMemoryId}"
                                        + "|${exchangeProperty.CamelAiGuardrailInvocationParameters[user]}"));
            }
        });
        context.start();
        model = new EchoModel();
        assistant = AiServices.builder(Assistant.class)
                .chatModel(model)
                .inputGuardrails(new CamelRouteInputGuardrail(context, List.of("support")))
                .outputGuardrails(new CamelRouteOutputGuardrail(context, List.of("support")))
                .build();
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    @Test
    void success() {
        assertThat(assistant.chat("hello")).isEqualTo("Echo: hello");
    }

    @Test
    void inputRewriteChangesThePrompt() {
        assertThat(assistant.chat("my password")).isEqualTo("Echo: my [removed]");
        assertThat(model.prompts).containsExactly("my [removed]");
    }

    @Test
    void noOutcomeFailsClosed() {
        assertThatThrownBy(() -> assistant.chat("silent"))
                .isInstanceOf(InputGuardrailException.class)
                .hasMessageContaining("Guardrail 'ssn' returned no outcome");
        assertThat(model.prompts).isEmpty();
    }

    @Test
    void failuresOfAChainAreCollectedInOneFailure() {
        InputGuardrailRequest request = InputGuardrailRequest.builder()
                .userMessage(UserMessage.from("hello"))
                .commonParams(params())
                .build();
        InputGuardrailResult result = new CamelRouteInputGuardrail(context, List.of("many")).validate(request);
        assertThat(result.result()).isEqualTo(GuardrailResult.Result.FAILURE);
        assertThat(result.failures()).hasSize(1);
        assertThat(result.failures().get(0).message()).isEqualTo("first rejected; second rejected masked");
    }

    @Test
    void bodyChangeWithSuccessKeepsThePrompt() {
        assertThat(assistant.chat("http call")).isEqualTo("Echo: http call");
    }

    @Test
    void inputFailureNeverReachesTheModel() {
        assertThatThrownBy(() -> assistant.chat("ssn 123-45-6789"))
                .isInstanceOf(InputGuardrailException.class)
                .hasMessageContaining("SSN is not allowed");
        assertThat(model.prompts).isEmpty();
    }

    @Test
    void routeExceptionFailsClosed() {
        assertThatThrownBy(() -> assistant.chat("boom"))
                .isInstanceOf(InputGuardrailException.class)
                .hasMessageContaining("Guardrail 'ssn' failed");
        assertThat(model.prompts).isEmpty();
    }

    @Test
    void inputRouteErrorIsFatalWithoutCause() {
        InputGuardrailRequest request = InputGuardrailRequest.builder()
                .userMessage(UserMessage.from("boom"))
                .commonParams(params())
                .build();
        InputGuardrailResult result = new CamelRouteInputGuardrail(context, List.of("support")).validate(request);
        assertThat(result.result()).isEqualTo(GuardrailResult.Result.FATAL);
        assertThat(result.failures()).hasSize(1);
        assertThat(result.failures().get(0).message()).isEqualTo("Guardrail 'ssn' failed");
        assertThat(result.failures().get(0).cause()).isNull();
    }

    @Test
    void outputRouteErrorIsFatalWithoutCause() {
        OutputGuardrailRequest request = OutputGuardrailRequest.builder()
                .responseFromLLM(ChatResponse.builder().aiMessage(AiMessage.from("boom")).build())
                .requestParams(params())
                .chatExecutor(noChatExecutor())
                .build();
        OutputGuardrailResult result = new CamelRouteOutputGuardrail(context, List.of("support")).validate(request);
        assertThat(result.result()).isEqualTo(GuardrailResult.Result.FATAL);
        assertThat(result.failures()).hasSize(1);
        assertThat(result.failures().get(0).message()).isEqualTo("Guardrail 'grounded' failed");
        assertThat(result.failures().get(0).cause()).isNull();
    }

    private static ChatExecutor noChatExecutor() {
        return new ChatExecutor() {
            @Override
            public ChatResponse execute() {
                throw new UnsupportedOperationException();
            }

            @Override
            public ChatResponse execute(List<ChatMessage> messages) {
                throw new UnsupportedOperationException();
            }
        };
    }

    @Test
    void outputRewriteSeesTheUserMessage() {
        assertThat(assistant.chat("please redact")).isEqualTo("[redacted]");
    }

    @Test
    void outputFailure() {
        assertThatThrownBy(() -> assistant.chat("reject this"))
                .isInstanceOf(OutputGuardrailException.class)
                .hasMessageContaining("Answer rejected");
    }

    @Test
    void tagWithoutRouteFailsClosed() {
        Assistant unguarded = AiServices.builder(Assistant.class)
                .chatModel(model)
                .inputGuardrails(new CamelRouteInputGuardrail(context, List.of("no-such-tag")))
                .build();
        assertThatThrownBy(() -> unguarded.chat("hello"))
                .isInstanceOf(InputGuardrailException.class)
                .hasMessageContaining("no-such-tag");
        assertThat(model.prompts).isEmpty();
    }

    private static GuardrailRequestParams params() {
        return GuardrailRequestParams.builder().userMessageTemplate("").variables(Map.of()).build();
    }

    @Test
    void memoryIdAndInvocationParametersAreGivenToTheRoute() {
        InvocationContext invocation = InvocationContext.builder()
                .chatMemoryId("mem-1")
                .invocationParameters(InvocationParameters.from("user", "alice"))
                .build();
        InputGuardrailRequest request = InputGuardrailRequest.builder()
                .userMessage(UserMessage.from("hello"))
                .commonParams(GuardrailRequestParams.builder().userMessageTemplate("").variables(Map.of())
                        .invocationContext(invocation).build())
                .build();
        InputGuardrailResult result = new CamelRouteInputGuardrail(context, List.of("context")).validate(request);
        assertThat(result.successfulText()).isEqualTo("mem-1|alice");
    }

    @Test
    void tagsAreTrimmedAndBlankTagsRejected() {
        InputGuardrailRequest request = InputGuardrailRequest.builder()
                .userMessage(UserMessage.from("hello"))
                .commonParams(params())
                .build();
        InputGuardrailResult result
                = new CamelRouteInputGuardrail(context, List.of(" support ")).validate(request);
        assertThat(result.result()).isEqualTo(GuardrailResult.Result.SUCCESS);
        assertThatThrownBy(() -> new CamelRouteInputGuardrail(context, List.of("support", " ")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A guardrail tag must not be null or blank: [support,  ]");
        assertThatThrownBy(() -> new CamelRouteOutputGuardrail(context, Arrays.asList("support", null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A guardrail tag must not be null or blank: [support, null]");
        assertThatThrownBy(() -> new CamelRouteOutputGuardrail(context, List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("At least one guardrail tag is required");
    }

    @Test
    void duplicateTagsAreDropped() {
        assertThat(CamelRouteGuardrailSupport.checkTags(List.of("b", " a", "b ", "a"))).containsExactly("b", "a");
    }

    @Test
    void inputThatIsNotTextFailsClosed() {
        InputGuardrailRequest request = InputGuardrailRequest.builder()
                .userMessage(UserMessage.from(ImageContent.from("https://example.com/image.png")))
                .commonParams(params())
                .build();
        InputGuardrailResult result = new CamelRouteInputGuardrail(context, List.of("support")).validate(request);
        assertThat(result.result()).isEqualTo(GuardrailResult.Result.FATAL);
        assertThat(result.failures().get(0).message()).isEqualTo("Route guardrails check text only");
    }

    @Test
    void outputThatIsNotTextFailsClosed() {
        AiMessage toolCall = AiMessage.from(ToolExecutionRequest.builder().name("tool").arguments("{}").build());
        OutputGuardrailRequest request = OutputGuardrailRequest.builder()
                .responseFromLLM(ChatResponse.builder().aiMessage(toolCall).build())
                .requestParams(params())
                .chatExecutor(noChatExecutor())
                .build();
        OutputGuardrailResult result = new CamelRouteOutputGuardrail(context, List.of("support")).validate(request);
        assertThat(result.result()).isEqualTo(GuardrailResult.Result.FATAL);
        assertThat(result.failures().get(0).message()).isEqualTo("Route guardrails check text only");
    }

    @Test
    void stoppedGuardrailRouteFailsClosed() throws Exception {
        context.getRouteController().stopRoute(context.getRoutes().stream()
                .filter(r -> r.getEndpoint().getEndpointUri().startsWith("ai-guardrail://ssn"))
                .findFirst().orElseThrow().getRouteId());
        assertThatThrownBy(() -> assistant.chat("hello"))
                .isInstanceOf(InputGuardrailException.class)
                .hasMessageContaining("Guardrail 'ssn' is not running");
        assertThat(model.prompts).isEmpty();
    }
}
