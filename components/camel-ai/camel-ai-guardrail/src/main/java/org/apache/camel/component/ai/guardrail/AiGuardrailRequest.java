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
package org.apache.camel.component.ai.guardrail;

import java.util.Map;

/**
 * What a guardrail checks, independent of the AI framework.
 *
 * @param text                 the user text (input) or the model answer (output); untrusted
 * @param memoryId             the chat memory id, or {@code null}
 * @param userMessage          the user message the model answered (output only), or {@code null}
 * @param invocationParameters the invocation parameters of the call, or {@code null}
 * @since                      4.25
 */
public record AiGuardrailRequest(String text, Object memoryId, String userMessage, Map<String, Object> invocationParameters) {

    public static AiGuardrailRequest of(String text) {
        return new AiGuardrailRequest(text, null, null, null);
    }

    AiGuardrailRequest withText(String newText) {
        return new AiGuardrailRequest(newText, memoryId, userMessage, invocationParameters);
    }
}
