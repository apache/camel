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

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.guardrail.GuardrailRequestParams;
import dev.langchain4j.invocation.InvocationContext;
import org.apache.camel.component.ai.guardrail.AiGuardrailResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Maps LangChain4j guardrail requests to {@code camel-ai-guardrail} requests.
 */
final class CamelRouteGuardrailSupport {

    private static final Logger LOG = LoggerFactory.getLogger(CamelRouteGuardrailSupport.class);

    private CamelRouteGuardrailSupport() {
    }

    /**
     * The tags trimmed, without duplicates (in order). A null or blank tag is rejected: in a list it is a mistake,
     * never a separator.
     */
    static List<String> checkTags(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            throw new IllegalArgumentException("At least one guardrail tag is required");
        }
        if (tags.stream().anyMatch(t -> t == null || t.isBlank())) {
            throw new IllegalArgumentException("A guardrail tag must not be null or blank: " + tags);
        }
        return tags.stream().map(String::trim).distinct().toList();
    }

    static Object memoryId(GuardrailRequestParams params) {
        InvocationContext context = params != null ? params.invocationContext() : null;
        return context != null ? context.chatMemoryId() : null;
    }

    static Map<String, Object> invocationParameters(GuardrailRequestParams params) {
        InvocationContext context = params != null ? params.invocationContext() : null;
        return context != null && context.invocationParameters() != null
                ? Collections.unmodifiableMap(new HashMap<>(context.invocationParameters().asMap()))
                : null;
    }

    /** The text of a user message, or {@code null} when it is not a single text (an image, say). */
    static String text(UserMessage message) {
        return message != null && message.hasSingleText() ? message.singleText() : null;
    }

    static String lastUserMessage(List<ChatMessage> messages) {
        UserMessage last = null;
        for (ChatMessage message : messages) {
            if (message instanceof UserMessage user) {
                last = user;
            }
        }
        return text(last);
    }

    /**
     * The message of a fatal result, without its cause: the exception text may quote the checked text, and LangChain4j
     * may log the cause. The cause is logged here at DEBUG only.
     */
    static String fatalMessage(AiGuardrailResult.Fatal fatal) {
        if (fatal.cause() != null) {
            LOG.debug("{}", fatal.message(), fatal.cause());
        }
        return fatal.message();
    }
}
