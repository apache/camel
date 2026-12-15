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
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import dev.langchain4j.guardrail.GuardrailRequestParams;
import dev.langchain4j.guardrail.OutputGuardrail;
import dev.langchain4j.guardrail.OutputGuardrailRequest;
import dev.langchain4j.guardrail.OutputGuardrailResult;
import org.apache.camel.CamelContext;
import org.apache.camel.component.ai.guardrail.AiGuardrailExecutor;
import org.apache.camel.component.ai.guardrail.AiGuardrailRequest;
import org.apache.camel.component.ai.guardrail.AiGuardrailResult;
import org.apache.camel.component.ai.guardrail.AiGuardrailType;

/**
 * A LangChain4j output guardrail that runs the {@code ai-guardrail} routes of type {@code output} under its tags. Needs
 * {@code camel-ai-guardrail}. A route {@code retry} or {@code reprompt} maps to LangChain4j {@code retry} or
 * {@code reprompt}: LangChain4j calls the model again, up to the {@code maxRetries} of its output guardrails config.
 *
 * @since 4.25
 */
public class CamelRouteOutputGuardrail implements OutputGuardrail {

    private final CamelContext camelContext;
    private final List<String> tags;
    // the user message of a call that returned retry or reprompt, by the request params of the call: they stay the same
    // over the attempts, while the chat request of the next attempt ends with the reprompt. Weak, so no entry leaks.
    // Assumes LangChain4j reuses the same GuardrailRequestParams instance for all attempts of one call, and a distinct
    // one per call (verified with langchain4j 1.24.1; recheck on upgrade). If not (or if null), the question falls
    // back to the reprompt text: validation is less accurate, but nothing fails.
    private final Map<GuardrailRequestParams, String> retriedUserMessages
            = Collections.synchronizedMap(new WeakHashMap<>());

    public CamelRouteOutputGuardrail(CamelContext camelContext, List<String> tags) {
        this.camelContext = camelContext;
        this.tags = CamelRouteGuardrailSupport.checkTags(tags);
    }

    @Override
    public OutputGuardrailResult validate(OutputGuardrailRequest request) {
        String text = request.responseFromLLM().aiMessage().text();
        if (text == null) {
            return fatal("Route guardrails check text only");
        }
        GuardrailRequestParams params = request.requestParams();
        // identity of params must match the one used at put() below, see retriedUserMessages
        String userMessage = params != null ? retriedUserMessages.remove(params) : null;
        if (userMessage == null && request.chatRequest() != null) {
            userMessage = CamelRouteGuardrailSupport.lastUserMessage(request.chatRequest().messages());
        }
        AiGuardrailRequest guardrailRequest = new AiGuardrailRequest(
                text, CamelRouteGuardrailSupport.memoryId(request.requestParams()), userMessage,
                CamelRouteGuardrailSupport.invocationParameters(request.requestParams()));
        AiGuardrailResult result
                = AiGuardrailExecutor.execute(camelContext, tags, AiGuardrailType.output, guardrailRequest);
        if (result instanceof AiGuardrailResult.Retry && params != null && userMessage != null) {
            // the next attempt checks the answer to the same question, not to the reprompt
            retriedUserMessages.put(params, userMessage);
        }
        return switch (result) {
            case AiGuardrailResult.Success success -> success();
            case AiGuardrailResult.Rewrite rewrite -> successWith(rewrite.text());
            case AiGuardrailResult.Failure failure -> failure(failure.message());
            case AiGuardrailResult.Fatal fatal -> fatal(CamelRouteGuardrailSupport.fatalMessage(fatal));
            case AiGuardrailResult.Retry retry -> retry.reprompt() != null
                    ? reprompt(retry.message(), retry.reprompt())
                    : retry(retry.message());
        };
    }

    @Override
    public String toString() {
        return "CamelRouteOutputGuardrail" + tags;
    }
}
