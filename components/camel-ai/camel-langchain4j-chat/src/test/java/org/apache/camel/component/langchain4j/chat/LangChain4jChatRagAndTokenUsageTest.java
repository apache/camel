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
package org.apache.camel.component.langchain4j.chat;

import java.util.ArrayList;
import java.util.List;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.rag.content.Content;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LangChain4jChatRagAndTokenUsageTest extends CamelTestSupport {

    private static final List<Content> AUGMENTED_DATA = List.of(Content.from("Camel is an integration framework"));

    private final RecordingChatModel chatModel = new RecordingChatModel();

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("chatModel", chatModel);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:single").to("langchain4j-chat:single?chatModel=#chatModel");
                from("direct:multiple")
                        .to("langchain4j-chat:multiple?chatModel=#chatModel&chatOperation=CHAT_MULTIPLE_MESSAGES");
            }
        };
    }

    @Test
    void augmentedDataDoesNotChangeTheBodyList() {
        UserMessage question = new UserMessage("What is Camel?");
        List<ChatMessage> conversation = new ArrayList<>();
        conversation.add(new SystemMessage("Answer briefly."));
        conversation.add(question);

        template.requestBodyAndHeader("direct:multiple", conversation, LangChain4jChatHeaders.AUGMENTED_DATA,
                AUGMENTED_DATA, String.class);

        assertThat(conversation).containsExactly(new SystemMessage("Answer briefly."), question);
        assertThat(lastRequestText()).contains("What is Camel?", "Camel is an integration framework");
    }

    @Test
    void augmentedDataWorksWithAnImmutableBodyList() {
        List<ChatMessage> conversation = List.of(new SystemMessage("Answer briefly."), new UserMessage("What is Camel?"));

        String answer = template.requestBodyAndHeader("direct:multiple", conversation,
                LangChain4jChatHeaders.AUGMENTED_DATA, AUGMENTED_DATA, String.class);

        assertThat(answer).isEqualTo("Camel");
        assertThat(lastRequestText()).contains("Camel is an integration framework");
    }

    @Test
    void augmentedDataIsIgnoredForSystemMessage() {
        String answer = template.requestBodyAndHeader("direct:single", new SystemMessage("Answer briefly."),
                LangChain4jChatHeaders.AUGMENTED_DATA, AUGMENTED_DATA, String.class);

        assertThat(answer).isEqualTo("Camel");
        assertThat(lastRequestMessage()).isEqualTo(new SystemMessage("Answer briefly."));
    }

    @Test
    void augmentedDataIsIgnoredForUserMessageWithSeveralContents() {
        UserMessage question = UserMessage.from(TextContent.from("What is in this picture?"),
                ImageContent.from("https://camel.apache.org/_/img/logo-d.svg"));

        String answer = template.requestBodyAndHeader("direct:single", question,
                LangChain4jChatHeaders.AUGMENTED_DATA, AUGMENTED_DATA, String.class);

        assertThat(answer).isEqualTo("Camel");
        assertThat(lastRequestMessage()).isEqualTo(question);
    }

    @Test
    void tokenCountHeadersAreNotSetWhenTheProviderDoesNotReportThem() {
        chatModel.tokenUsage = new TokenUsage(5, null, null);

        Exchange exchange = template.request("direct:single", e -> {
            e.getIn().setBody("Hello");
            // as left by an earlier chat call in the same route
            e.getIn().setHeader(LangChain4jChatHeaders.OUTPUT_TOKEN_COUNT, 20);
            e.getIn().setHeader(LangChain4jChatHeaders.TOTAL_TOKEN_COUNT, 30);
        });

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getHeader(LangChain4jChatHeaders.INPUT_TOKEN_COUNT)).isEqualTo(5);
        assertThat(exchange.getMessage().getHeaders())
                .doesNotContainKeys(LangChain4jChatHeaders.OUTPUT_TOKEN_COUNT, LangChain4jChatHeaders.TOTAL_TOKEN_COUNT);
    }

    private ChatMessage lastRequestMessage() {
        List<ChatMessage> messages = chatModel.requests.get(chatModel.requests.size() - 1).messages();
        return messages.get(messages.size() - 1);
    }

    private String lastRequestText() {
        return ((UserMessage) lastRequestMessage()).singleText();
    }

    private static final class RecordingChatModel implements ChatModel {
        private final List<ChatRequest> requests = new ArrayList<>();
        private TokenUsage tokenUsage;

        @Override
        public ChatResponse doChat(ChatRequest request) {
            requests.add(request);
            return ChatResponse.builder()
                    .aiMessage(AiMessage.from("Camel"))
                    .tokenUsage(tokenUsage)
                    .build();
        }
    }
}
