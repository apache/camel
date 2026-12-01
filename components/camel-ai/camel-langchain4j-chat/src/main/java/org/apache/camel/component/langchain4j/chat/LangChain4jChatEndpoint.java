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

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;

import static org.apache.camel.component.langchain4j.chat.LangChain4jChat.SCHEME;

/**
 * Send a message, a prompt template filled with variables, or a conversation to a chat model of LangChain4j and return
 * its answer as text.
 */
@UriEndpoint(firstVersion = "4.5.0", scheme = SCHEME,
             title = "LangChain4j Chat",
             syntax = "langchain4j-chat:chatId",
             producerOnly = true,
             category = { Category.AI }, headersClass = LangChain4jChatHeaders.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  byOption = {
                                          @BodyType.When(option = "chatOperation", value = "CHAT_SINGLE_MESSAGE_WITH_PROMPT",
                                                         carriers = Carrier.MAP),
                                          @BodyType.When(option = "chatOperation", value = "CHAT_MULTIPLE_MESSAGES",
                                                         carriers = Carrier.LIST) },
                                  description = "The prompt as text, or a ChatMessage; another body is sent as its"
                                                + " toString(), and no body fails. CHAT_SINGLE_MESSAGE_WITH_PROMPT takes the"
                                                + " variables of the template in the CamelLangChain4jChatPromptTemplate"
                                                + " header as a Map, and CHAT_MULTIPLE_MESSAGES a List of ChatMessage"),
           producerOut = @BodyType(value = Carrier.TEXT,
                                   description = "The answer of the model as text, also when it is asked for JSON: unmarshal"
                                                 + " it to read its fields"))
public class LangChain4jChatEndpoint extends DefaultEndpoint {

    @Metadata(required = true)
    @UriPath(description = "The name of the endpoint, any text that tells the endpoints apart. The producer does not"
                           + " use it: it selects no model, chat or chat memory.")
    private final String chatId;

    @UriParam
    private LangChain4jChatConfiguration configuration;

    public LangChain4jChatEndpoint(String uri, LangChain4jChatComponent component, String chatId,
                                   LangChain4jChatConfiguration configuration) {
        super(uri, component);
        this.chatId = chatId;
        this.configuration = configuration;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new LangChain4jChatProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Consumer not supported");
    }

    public String getChatId() {
        return chatId;
    }

    public LangChain4jChatConfiguration getConfiguration() {
        return configuration;
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
    }
}
