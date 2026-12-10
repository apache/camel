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

import java.util.List;
import java.util.stream.Collectors;

/**
 * The outcome of the guardrails of a tag, independent of the AI framework. An adapter maps it to its own result type.
 *
 * @since 4.25
 */
public sealed interface AiGuardrailResult {

    /** The text passes unchanged. */
    record Success() implements AiGuardrailResult {
    }

    /** The text passes, replaced by {@code text}. */
    record Rewrite(String text) implements AiGuardrailResult {
    }

    /**
     * One or more guardrails rejected the text. As in LangChain4j, a {@code failure} does not stop the chain: the other
     * guardrails still run, and their rejections are collected here, in the order they ran.
     */
    record Failure(List<Rejection> rejections) implements AiGuardrailResult {

        public Failure {
            rejections = List.copyOf(rejections);
        }

        /** The failure of one guardrail. */
        public Failure(String guardrail, String message) {
            this(List.of(new Rejection(guardrail, message)));
        }

        /** The messages of all rejections, joined by {@code "; "}. */
        public String message() {
            return rejections.stream().map(Rejection::message).collect(Collectors.joining("; "));
        }

        /** The rejection of one guardrail. */
        public record Rejection(String guardrail, String message) {
        }
    }

    /**
     * The text is rejected and no other guardrail runs: the route asked for it, failed, timed out or returned an
     * unknown outcome (fail closed). {@code cause} is {@code null} when the route asked for it.
     */
    record Fatal(String guardrail, String message, Throwable cause) implements AiGuardrailResult {
    }

    /**
     * An output guardrail asks to call the model again (retry), with {@code reprompt} added as a user message when it
     * is not {@code null} (reprompt). No other guardrail runs. Only for output guardrails.
     */
    record Retry(String guardrail, String message, String reprompt) implements AiGuardrailResult {

        public Retry {
            if (reprompt != null && reprompt.isBlank()) {
                throw new IllegalArgumentException("The reprompt of guardrail '" + guardrail + "' is blank");
            }
        }
    }
}
