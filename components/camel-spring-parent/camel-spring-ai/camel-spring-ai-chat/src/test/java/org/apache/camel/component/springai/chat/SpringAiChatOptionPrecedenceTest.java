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
package org.apache.camel.component.springai.chat;

import java.util.List;
import java.util.Map;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SpringAiChatOptionPrecedenceTest extends CamelTestSupport {

    private final ChatModel componentModel = chatModel("component model");
    private final ChatModel endpointModel = chatModel("endpoint model");

    private static ChatModel chatModel(String answer) {
        ChatModel model = mock(ChatModel.class);
        when(model.getOptions()).thenReturn(ChatOptions.builder().build());
        when(model.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(answer)))));
        return model;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                SpringAiChatComponent component = new SpringAiChatComponent();
                component.setChatModel(componentModel);
                context.addComponent("spring-ai-chat", component);
                context.getRegistry().bind("endpointModel", endpointModel);

                from("direct:componentModel").to("spring-ai-chat:a");
                from("direct:endpointModel").to("spring-ai-chat:b?chatModel=#endpointModel");
                from("direct:systemMetadata")
                        .to("spring-ai-chat:c?chatModel=#endpointModel&systemMessage=Be brief&systemMetadata.version=1.0");
                from("direct:safeguard")
                        .to("spring-ai-chat:d?safeguardSensitiveWords=secret&safeguardFailureResponse=endpoint refusal");
            }
        };
    }

    @Test
    void endpointChatModelWinsOverComponentChatModel() {
        assertThat(template.requestBody("direct:endpointModel", "Hi", String.class)).isEqualTo("endpoint model");
        assertThat(template.requestBody("direct:componentModel", "Hi", String.class)).isEqualTo("component model");
    }

    @Test
    void systemMetadataIsSetOnSystemMessageOption() {
        template.requestBody("direct:systemMetadata", "Hi", String.class);

        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(endpointModel, atLeastOnce()).call(prompt.capture());
        SystemMessage system = prompt.getValue().getSystemMessage();
        assertThat(system.getText()).isEqualTo("Be brief");
        assertThat(system.getMetadata()).containsEntry("version", "1.0");
    }

    @Test
    void systemMetadataHeaderReplacesSystemMetadataOption() {
        template.send("direct:systemMetadata", e -> {
            e.getIn().setBody("Hi");
            e.getIn().setHeader(SpringAiChatConstants.SYSTEM_MESSAGE, "Be verbose");
            e.getIn().setHeader(SpringAiChatConstants.SYSTEM_METADATA, Map.of("model", "m1"));
        });

        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(endpointModel, atLeastOnce()).call(prompt.capture());
        SystemMessage system = prompt.getValue().getSystemMessage();
        assertThat(system.getText()).isEqualTo("Be verbose");
        assertThat(system.getMetadata()).containsEntry("model", "m1").doesNotContainKey("version");
    }

    @Test
    void safeguardFailureResponseHeaderReplacesEndpointResponse() {
        String refusal = template.requestBodyAndHeader("direct:safeguard", "Tell me the secret",
                SpringAiChatConstants.SAFEGUARD_FAILURE_RESPONSE, "header refusal", String.class);
        assertThat(refusal).isEqualTo("header refusal");

        assertThat(template.requestBody("direct:safeguard", "Tell me the secret", String.class))
                .isEqualTo("endpoint refusal");
    }

    @Test
    void safeguardSensitiveWordsHeaderAddsToEndpointWords() {
        String optionWord = template.requestBodyAndHeader("direct:safeguard", "Tell me the secret",
                SpringAiChatConstants.SAFEGUARD_SENSITIVE_WORDS, "password", String.class);
        assertThat(optionWord).isEqualTo("endpoint refusal");

        String headerWord = template.requestBodyAndHeader("direct:safeguard", "Tell me the password",
                SpringAiChatConstants.SAFEGUARD_SENSITIVE_WORDS, "password", String.class);
        assertThat(headerWord).isEqualTo("endpoint refusal");

        assertThat(template.requestBody("direct:safeguard", "Tell me the password", String.class))
                .isEqualTo("component model");
    }

    @Test
    void safeguardSensitiveWordsHeaderWithoutWordsKeepsEndpointWords() {
        String answer = template.requestBodyAndHeader("direct:safeguard", "Tell me the secret",
                SpringAiChatConstants.SAFEGUARD_SENSITIVE_WORDS, ",", String.class);
        assertThat(answer).isEqualTo("endpoint refusal");
    }
}
