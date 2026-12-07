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

import java.util.Arrays;
import java.util.List;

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

import static org.apache.camel.component.ai.guardrail.AiGuardrail.SCHEME;

/**
 * A Camel route that checks the user text before it reaches an AI model, or the answer of the model.
 */
@UriEndpoint(firstVersion = "4.25.0", scheme = SCHEME, title = "AI Guardrail", syntax = "ai-guardrail:name",
             consumerOnly = true, remote = false, headersClass = AiGuardrailConstants.class, category = { Category.AI })
@BodyTypes(consumerOut = @BodyType(value = Carrier.TEXT,
                                   description = "The text to check: the user text (input) or the answer of the model"
                                                 + " (output). The context of the call is in exchange properties"),
           consumerReply = @BodyType(value = Carrier.ANY,
                                     description = "The new text, converted to a String, when the route sets the outcome"
                                                   + " header to rewrite (no body is fatal then). Ignored with any other"
                                                   + " outcome"))
public class AiGuardrailEndpoint extends DefaultEndpoint {

    @Metadata(required = true)
    @UriPath(description = "The name of the guardrail, unique per tag.")
    private final String name;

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
    private int order;

    @UriParam(description = "When true, a route that ends without the CamelAiGuardrailOutcome header passes the text,"
                            + " unless the route failed (an exception it handled, a recovered redelivery, an"
                            + " unsuccessful circuit breaker). By default the outcome is required and a route without one"
                            + " rejects the text (fatal).",
              defaultValue = "false")
    private boolean implicitSuccess;

    @UriParam(description = "How long a call waits for the route, time in the queue included, in milliseconds or as a"
                            + " duration such as 30s. A timeout rejects the text (fatal).",
              defaultValue = "30000", javaType = "java.time.Duration")
    private long timeout = 30000;

    @UriParam(label = "advanced", description = "Number of calls the route runs in parallel.", defaultValue = "4")
    private int concurrency = 4;

    @UriParam(label = "advanced", description = "Number of calls that may wait for a free thread. Beyond it a call is"
                                                + " rejected (fatal).",
              defaultValue = "64")
    private int queueCapacity = 64;

    public AiGuardrailEndpoint(String uri, AiGuardrailComponent component, String name) {
        super(uri, component);
        this.name = name;
    }

    @Override
    public Producer createProducer() {
        throw new UnsupportedOperationException(
                "ai-guardrail does not support producer mode. "
                                                + "Use the guardrail adapters of an AI framework (CamelRouteInputGuardrail, "
                                                + "CamelRouteOutputGuardrail of camel-langchain4j-core) or the guardrailTags "
                                                + "option of langchain4j-agent to invoke guardrails.");
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        AiGuardrailConsumer consumer = new AiGuardrailConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    List<String> parseTags() {
        return tags == null
                ? List.of()
                : Arrays.stream(tags.split(",")).map(String::trim).filter(t -> !t.isEmpty()).distinct().toList();
    }

    public String getName() {
        return name;
    }

    public AiGuardrailType getType() {
        return type;
    }

    public void setType(AiGuardrailType type) {
        this.type = type;
    }

    public String getTags() {
        return tags;
    }

    public void setTags(String tags) {
        this.tags = tags;
    }

    public int getOrder() {
        return order;
    }

    public void setOrder(int order) {
        this.order = order;
    }

    public boolean isImplicitSuccess() {
        return implicitSuccess;
    }

    public void setImplicitSuccess(boolean implicitSuccess) {
        this.implicitSuccess = implicitSuccess;
    }

    public long getTimeout() {
        return timeout;
    }

    public void setTimeout(long timeout) {
        this.timeout = timeout;
    }

    public int getConcurrency() {
        return concurrency;
    }

    public void setConcurrency(int concurrency) {
        this.concurrency = concurrency;
    }

    public int getQueueCapacity() {
        return queueCapacity;
    }

    public void setQueueCapacity(int queueCapacity) {
        this.queueCapacity = queueCapacity;
    }
}
