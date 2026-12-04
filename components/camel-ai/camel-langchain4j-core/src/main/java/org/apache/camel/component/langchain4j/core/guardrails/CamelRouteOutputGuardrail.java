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

import java.util.List;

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
 * {@code camel-ai-guardrail}.
 *
 * @since 4.25
 */
public class CamelRouteOutputGuardrail implements OutputGuardrail {

    private final CamelContext camelContext;
    private final List<String> tags;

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
        String userMessage = request.chatRequest() != null
                ? CamelRouteGuardrailSupport.lastUserMessage(request.chatRequest().messages())
                : null;
        AiGuardrailRequest guardrailRequest = new AiGuardrailRequest(
                text, CamelRouteGuardrailSupport.memoryId(request.requestParams()), userMessage,
                CamelRouteGuardrailSupport.invocationParameters(request.requestParams()));
        AiGuardrailResult result
                = AiGuardrailExecutor.execute(camelContext, tags, AiGuardrailType.output, guardrailRequest);
        return switch (result) {
            case AiGuardrailResult.Success success -> success();
            case AiGuardrailResult.Rewrite rewrite -> successWith(rewrite.text());
            case AiGuardrailResult.Failure failure -> failure(failure.message());
            case AiGuardrailResult.Fatal fatal -> fatal(CamelRouteGuardrailSupport.fatalMessage(fatal));
        };
    }

    @Override
    public String toString() {
        return "CamelRouteOutputGuardrail" + tags;
    }
}
