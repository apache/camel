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

    @UriParam(description = "The configuration of the guardrail: type, tags, order and the bounds of its calls.")
    private AiGuardrailConfiguration configuration;
    // documents the configuration bean option: AiGuardrailComponent takes it out of the parameters before the options
    // are bound, so the options of the URI win over its values
    @UriParam(label = "advanced", name = "configuration",
              javaType = "org.apache.camel.component.ai.guardrail.AiGuardrailConfiguration",
              description = "A configuration bean (#bean) for this endpoint: its values replace the ones of the component,"
                            + " and the options of the endpoint URI replace its values.")
    private Object configurationBean;

    public AiGuardrailEndpoint(String uri, AiGuardrailComponent component, String name,
                               AiGuardrailConfiguration configuration) {
        super(uri, component);
        this.name = name;
        this.configuration = configuration;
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
        String tags = configuration.getTags();
        return tags == null
                ? List.of()
                : Arrays.stream(tags.split(",")).map(String::trim).filter(t -> !t.isEmpty()).distinct().toList();
    }

    public String getName() {
        return name;
    }

    public AiGuardrailConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * The configuration of the guardrail: type, tags, order and the bounds of its calls.
     */
    public void setConfiguration(AiGuardrailConfiguration configuration) {
        this.configuration = configuration;
    }
}
