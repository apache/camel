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

import org.apache.camel.spi.Metadata;

/**
 * Headers a guardrail route sets to return its outcome, and the exchange properties it receives.
 * <p>
 * The context of the call is given as exchange properties, not headers, so the text being checked (the body) and the
 * route's own steps cannot forge it.
 *
 * @since 4.25
 */
public final class AiGuardrailConstants {

    @Metadata(label = "consumer", description = "The outcome the guardrail route returns: success, rewrite, failure"
                                                + " or fatal. Required: absent is fatal, unless the endpoint sets"
                                                + " implicitSuccess=true (then absent means success, unless the route"
                                                + " failed). A blank or unknown value is always fatal. The body is the"
                                                + " new text only with rewrite, and is ignored otherwise. A failure lets"
                                                + " the other guardrails of the chain run; fatal stops the chain.",
              javaType = "String")
    public static final String OUTCOME = "CamelAiGuardrailOutcome";

    @Metadata(label = "consumer", description = "The message of a failure or fatal outcome. The messages of"
                                                + " all failures of a chain are joined by '; '.",
              javaType = "String")
    public static final String MESSAGE = "CamelAiGuardrailMessage";

    /** Outcome: the text passes. */
    public static final String OUTCOME_SUCCESS = "success";
    /** Outcome: the body replaces the text. */
    public static final String OUTCOME_REWRITE = "rewrite";
    /** Outcome: the text is rejected; the other guardrails of the chain still run. */
    public static final String OUTCOME_FAILURE = "failure";
    /** Outcome: the text is rejected and no other guardrail runs. */
    public static final String OUTCOME_FATAL = "fatal";

    /** Exchange property: the guardrail type, {@code input} or {@code output}. */
    public static final String TYPE = "CamelAiGuardrailType";
    /** Exchange property: the name of the guardrail. */
    public static final String NAME = "CamelAiGuardrailName";
    /** Exchange property: the chat memory id of the conversation, when there is one. */
    public static final String MEMORY_ID = "CamelAiGuardrailMemoryId";
    /** Exchange property: the user message the model answered (output guardrails only). */
    public static final String USER_MESSAGE = "CamelAiGuardrailUserMessage";
    /** Exchange property: the invocation parameters of the call, a {@code Map<String, Object>}. */
    public static final String INVOCATION_PARAMETERS = "CamelAiGuardrailInvocationParameters";

    private AiGuardrailConstants() {
    }
}
