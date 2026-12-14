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

import java.io.Serial;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EventObject;
import java.util.List;

import org.apache.camel.ai.AiEvent;

/**
 * Fired when a guardrail call ends with a {@code failure}, {@code fatal}, {@code retry} or {@code reprompt} result, so
 * operators can alert on rejected texts, on retried answers and on guardrails that fail closed (with an
 * {@code EventNotifier}, JMX or a micrometer counter).
 * <p>
 * It carries only the guardrail name, its tags and type, the outcome and a {@link Reason}: never the checked text, the
 * message of the route or the exception, which may quote the text. It is an {@link AiEvent} without an exchange for the
 * same reason: the exchange of the call holds the text.
 *
 * @since 4.25
 */
public final class AiGuardrailEvent extends EventObject implements AiEvent {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Why the call failed. The first four are the outcomes the route returned; the others are fail-closed cases.
     */
    public enum Reason {
        /** The route returned {@code failure}. */
        FAILURE,
        /** The route returned {@code fatal}. */
        FATAL,
        /** The route returned {@code retry}. */
        RETRY,
        /** The route returned {@code reprompt}. */
        REPROMPT,
        /** The route threw an exception, or handled one and set no outcome. */
        ROUTE_ERROR,
        /** The call waited longer than the timeout. */
        TIMEOUT,
        /** The route had no free thread and a full queue. */
        REJECTED,
        /** The route is stopped or suspended. */
        NOT_RUNNING,
        /** The route stopped while the call was queued. */
        STOPPED,
        /** The caller was interrupted. */
        INTERRUPTED,
        /** The exchange was marked rollback only. */
        ROLLBACK_ONLY,
        /** The route set no outcome, and {@code implicitSuccess} is not enabled. */
        NO_OUTCOME,
        /** The outcome header was set to null or blank. */
        BLANK_OUTCOME,
        /** The outcome header has an unknown value, or retry or reprompt on an input guardrail. */
        UNSUPPORTED_OUTCOME,
        /** A circuit breaker call was unsuccessful and the route set no outcome. */
        CIRCUIT_BREAKER,
        /** The route returned {@code rewrite} without a body. */
        REWRITE_WITHOUT_BODY,
        /** The route returned {@code reprompt} without a reprompt text. */
        REPROMPT_WITHOUT_TEXT,
        /** A tag of the call has no guardrail route of the type: the name is {@code null}. */
        NO_ROUTE
    }

    private final String guardrailName;
    private final List<String> tags;
    private final AiGuardrailType guardrailType;
    private final String outcome;
    private final Reason reason;
    private long timestamp;

    public AiGuardrailEvent(String guardrailName, Collection<String> tags, AiGuardrailType guardrailType, String outcome,
                            Reason reason) {
        super(guardrailName != null ? guardrailName : AiGuardrail.SCHEME);
        this.guardrailName = guardrailName;
        // a tag of the call may be null (NO_ROUTE): List.copyOf would throw
        this.tags = Collections.unmodifiableList(new ArrayList<>(tags));
        this.guardrailType = guardrailType;
        this.outcome = outcome;
        this.reason = reason;
    }

    @Override
    public String getProvider() {
        return AiGuardrail.SCHEME;
    }

    /** The name of the guardrail, or {@code null} for {@link Reason#NO_ROUTE}. */
    public String getGuardrailName() {
        return guardrailName;
    }

    /** The tags of the guardrail route, or the tags of the call for {@link Reason#NO_ROUTE}. */
    public List<String> getTags() {
        return tags;
    }

    /** Whether the call checked the input or the output. */
    public AiGuardrailType getGuardrailType() {
        return guardrailType;
    }

    /**
     * {@code failure}, {@code fatal}, {@code retry} or {@code reprompt}, as the values of
     * {@link AiGuardrailConstants#OUTCOME}.
     */
    public String getOutcome() {
        return outcome;
    }

    public Reason getReason() {
        return reason;
    }

    @Override
    public long getTimestamp() {
        return timestamp;
    }

    @Override
    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }

    @Override
    public String toString() {
        return "AiGuardrailEvent{guardrailName='" + guardrailName + "', type=" + guardrailType + ", outcome=" + outcome
               + ", reason=" + reason + "}";
    }
}
