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

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The toolCallbacks option is autowired with a list of ToolCallback in the registry, but not with any other list.
 */
class SpringAiChatAutowiredToolCallbacksTest extends CamelTestSupport {

    private final ChatModel chatModel = mock(ChatModel.class);

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    void listOfSomethingElse() throws Exception {
        assertThat(toolNames(List.of("DK", "NO"))).isEmpty();
    }

    @Test
    void listOfToolCallback() throws Exception {
        List<ToolCallback> callbacks = List.of(
                MethodToolCallbackProvider.builder().toolObjects(new MyTools()).build().getToolCallbacks());
        assertThat(toolNames(callbacks)).containsExactly("getCapital");
    }

    /** The names of the tools that the model gets, with the list as the only one in the registry. */
    private List<String> toolNames(List<?> bean) throws Exception {
        when(chatModel.getOptions()).thenReturn(ToolCallingChatOptions.builder().build());
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("mock answer")))));
        context.getRegistry().bind("chatModel", chatModel);
        context.getRegistry().bind("list", bean);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:chat").to("spring-ai-chat:hello");
            }
        });
        context.start();

        assertThat(template.requestBody("direct:chat", "Hi", String.class)).isEqualTo("mock answer");

        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(prompt.capture());
        List<ToolCallback> tools = ((ToolCallingChatOptions) prompt.getValue().getOptions()).getToolCallbacks();
        return tools == null ? List.of() : tools.stream().map(t -> t.getToolDefinition().name()).toList();
    }

    public static class MyTools {

        @Tool(description = "Get the capital of a country")
        public String getCapital(String country) {
            return "Copenhagen";
        }
    }
}
