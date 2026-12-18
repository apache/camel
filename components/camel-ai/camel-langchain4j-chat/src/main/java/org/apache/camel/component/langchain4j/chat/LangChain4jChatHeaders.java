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

import org.apache.camel.spi.Metadata;

public class LangChain4jChatHeaders {
    /**
     * The prompt template that CHAT_SINGLE_MESSAGE_WITH_PROMPT fills with the variables of the Map body, as a
     * LangChain4j PromptTemplate: {{name}} is replaced with the toString() of the value of name, and {{current_date}},
     * {{current_time}} and {{current_date_time}} are always available. A missing header, or a variable without a value
     * in the Map, fails.
     */
    @Metadata(description = "The prompt template that CHAT_SINGLE_MESSAGE_WITH_PROMPT fills with the variables of the Map"
                            + " body, as a LangChain4j PromptTemplate: {{name}} is replaced with the toString() of the"
                            + " value of name, and {{current_date}}, {{current_time}} and {{current_date_time}} are"
                            + " always available. A missing header, or a variable without a value in the Map, fails.",
              javaType = "String")
    public static final String PROMPT_TEMPLATE = "CamelLangChain4jChatPromptTemplate";

    /**
     * The contents retrieved for RAG (retrieval-augmented generation), which the DefaultContentInjector of LangChain4j
     * appends to the user message after the line 'Answer using the following information:'. Only a UserMessage with a
     * single text content gets them, and with CHAT_MULTIPLE_MESSAGES only when it is the last message; other messages
     * are sent unchanged. LangChain4jRagAggregatorStrategy sets it, turning the retrieved Strings into Content.
     */
    @Metadata(description = "The contents retrieved for RAG (retrieval-augmented generation), which the"
                            + " DefaultContentInjector of LangChain4j appends to the user message after the line"
                            + " 'Answer using the following information:'. Only a UserMessage with a single text"
                            + " content gets them, and with CHAT_MULTIPLE_MESSAGES only when it is the last message;"
                            + " other messages are sent unchanged. LangChain4jRagAggregatorStrategy sets it, turning"
                            + " the retrieved Strings into Content.",
              javaType = "java.util.List<dev.langchain4j.rag.content.Content>")
    public static final String AUGMENTED_DATA = "CamelLangChain4jChatAugmentedData";

    /**
     * Why the model stopped generating the answer: STOP, LENGTH (the maximum number of output tokens was reached),
     * TOOL_EXECUTION, CONTENT_FILTER or OTHER. Not set when the provider does not report it.
     */
    @Metadata(description = "Why the model stopped generating the answer: STOP, LENGTH (the maximum number of output"
                            + " tokens was reached), TOOL_EXECUTION, CONTENT_FILTER or OTHER. Not set when the provider"
                            + " does not report it.",
              javaType = "dev.langchain4j.model.output.FinishReason")
    public static final String FINISH_REASON = "CamelLangChain4jChatFinishReason";

    /**
     * The number of input tokens of the request, as the provider reports it. Not set when the response has no token
     * usage.
     */
    @Metadata(description = "The number of input tokens of the request, as the provider reports it. Not set when the"
                            + " response has no token usage.",
              javaType = "int")
    public static final String INPUT_TOKEN_COUNT = "CamelLangChain4jChatInputTokenCount";

    /**
     * The number of output tokens of the answer, as the provider reports it. Not set when the response has no token
     * usage.
     */
    @Metadata(description = "The number of output tokens of the answer, as the provider reports it. Not set when the"
                            + " response has no token usage.",
              javaType = "int")
    public static final String OUTPUT_TOKEN_COUNT = "CamelLangChain4jChatOutputTokenCount";

    /**
     * The number of input and output tokens together, as the provider reports it. Not set when the response has no
     * token usage.
     */
    @Metadata(description = "The number of input and output tokens together, as the provider reports it. Not set when"
                            + " the response has no token usage.",
              javaType = "int")
    public static final String TOTAL_TOKEN_COUNT = "CamelLangChain4jChatTotalTokenCount";

    /**
     * The name of the model that the request went to, read from the default request parameters of the ChatModel, or
     * unknown when Camel cannot read it.
     */
    @Metadata(description = "The name of the model that the request went to, read from the default request parameters"
                            + " of the ChatModel, or unknown when Camel cannot read it.",
              javaType = "String")
    public static final String REQUEST_MODEL = "CamelLangChain4jChatRequestModel";

    /**
     * The name of the model that answered, from the response of the model, or the request model name when the response
     * does not hold it.
     */
    @Metadata(description = "The name of the model that answered, from the response of the model, or the request model"
                            + " name when the response does not hold it.",
              javaType = "String")
    public static final String RESPONSE_MODEL = "CamelLangChain4jChatResponseModel";
}
