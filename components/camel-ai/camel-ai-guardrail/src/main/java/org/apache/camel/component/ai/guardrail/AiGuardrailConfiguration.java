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

import java.util.HashSet;
import java.util.Set;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

/**
 * Configuration of an {@code ai-guardrail} route: its type, tags, order and the bounds of its calls.
 *
 * @since 4.25
 */
@Configurer
@UriParams
public class AiGuardrailConfiguration implements Cloneable {

    public static final int DEFAULT_ORDER = 0;
    public static final long DEFAULT_TIMEOUT = 30000;
    public static final int DEFAULT_CONCURRENCY = 4;
    public static final int DEFAULT_QUEUE_CAPACITY = 64;

    @Metadata(required = true)
    @UriParam(description = "What the guardrail checks: input (the user text, before the model) or output (the answer"
                            + " of the model).")
    private AiGuardrailType type;

    @Metadata(required = true)
    @UriParam(description = "Comma-separated tags. CamelRouteInputGuardrail and CamelRouteOutputGuardrail of"
                            + " camel-langchain4j-core, and the guardrailTags option of langchain4j-agent,"
                            + " run the guardrails of their tags.")
    private String tags;

    @UriParam(description = "The guardrails of a tag run by ascending order, then by name.", defaultValue = "0")
    private int order = DEFAULT_ORDER;

    @UriParam(description = "When true, a route that ends without the CamelAiGuardrailOutcome header passes the text,"
                            + " unless the route failed (an exception it handled, a recovered redelivery, an"
                            + " unsuccessful circuit breaker). By default the outcome is required and a route without one"
                            + " rejects the text (fatal).",
              defaultValue = "false")
    private boolean implicitSuccess;

    @UriParam(description = "How long a call waits for the route, time in the queue included, in milliseconds or as a"
                            + " duration such as 30s. A timeout rejects the text (fatal).",
              defaultValue = "30000", javaType = "java.time.Duration")
    private long timeout = DEFAULT_TIMEOUT;

    @UriParam(label = "advanced", description = "Number of calls the route runs in parallel.", defaultValue = "4")
    private int concurrency = DEFAULT_CONCURRENCY;

    @UriParam(label = "advanced", description = "Number of calls that may wait for a free thread. Beyond it a call is"
                                                + " rejected (fatal).",
              defaultValue = "64")
    private int queueCapacity = DEFAULT_QUEUE_CAPACITY;

    // the options of a primitive type that a setter set, also to their default: they win in overrideWith
    private Set<String> setOptions = new HashSet<>();

    public AiGuardrailType getType() {
        return type;
    }

    /**
     * What the guardrail checks: input (the user text, before the model) or output (the answer of the model).
     */
    public void setType(AiGuardrailType type) {
        this.type = type;
    }

    public String getTags() {
        return tags;
    }

    /**
     * Comma-separated tags. CamelRouteInputGuardrail and CamelRouteOutputGuardrail of camel-langchain4j-core, and the
     * guardrailTags option of langchain4j-agent, run the guardrails of their tags.
     */
    public void setTags(String tags) {
        this.tags = tags;
    }

    public int getOrder() {
        return order;
    }

    /**
     * The guardrails of a tag run by ascending order, then by name.
     */
    public void setOrder(int order) {
        this.order = order;
        setOptions.add("order");
    }

    public boolean isImplicitSuccess() {
        return implicitSuccess;
    }

    /**
     * When true, a route that ends without the CamelAiGuardrailOutcome header passes the text, unless the route failed
     * (an exception it handled, a recovered redelivery, an unsuccessful circuit breaker). By default the outcome is
     * required and a route without one rejects the text (fatal).
     */
    public void setImplicitSuccess(boolean implicitSuccess) {
        this.implicitSuccess = implicitSuccess;
        setOptions.add("implicitSuccess");
    }

    public long getTimeout() {
        return timeout;
    }

    /**
     * How long a call waits for the route, time in the queue included, in milliseconds or as a duration such as 30s. A
     * timeout rejects the text (fatal).
     */
    public void setTimeout(long timeout) {
        this.timeout = timeout;
        setOptions.add("timeout");
    }

    public int getConcurrency() {
        return concurrency;
    }

    /**
     * Number of calls the route runs in parallel.
     */
    public void setConcurrency(int concurrency) {
        this.concurrency = concurrency;
        setOptions.add("concurrency");
    }

    public int getQueueCapacity() {
        return queueCapacity;
    }

    /**
     * Number of calls that may wait for a free thread. Beyond it a call is rejected (fatal).
     */
    public void setQueueCapacity(int queueCapacity) {
        this.queueCapacity = queueCapacity;
        setOptions.add("queueCapacity");
    }

    /**
     * Copies onto this configuration every value that is set on the other one, and keeps the values of this
     * configuration that the other one does not set. A value is set when it is not null, for a number or a flag, when
     * its setter was called, also with the default value. A new option must be added here too;
     * AiGuardrailConfigurationTest.overrideWithCopiesEveryOption fails when one is missing.
     */
    void overrideWith(AiGuardrailConfiguration other) {
        if (other.type != null) {
            type = other.type;
        }
        if (other.tags != null) {
            tags = other.tags;
        }
        if (other.setOptions.contains("order")) {
            setOrder(other.order);
        }
        if (other.setOptions.contains("implicitSuccess")) {
            setImplicitSuccess(other.implicitSuccess);
        }
        if (other.setOptions.contains("timeout")) {
            setTimeout(other.timeout);
        }
        if (other.setOptions.contains("concurrency")) {
            setConcurrency(other.concurrency);
        }
        if (other.setOptions.contains("queueCapacity")) {
            setQueueCapacity(other.queueCapacity);
        }
    }

    public AiGuardrailConfiguration copy() {
        try {
            AiGuardrailConfiguration copy = (AiGuardrailConfiguration) super.clone();
            copy.setOptions = new HashSet<>(setOptions);
            return copy;
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
