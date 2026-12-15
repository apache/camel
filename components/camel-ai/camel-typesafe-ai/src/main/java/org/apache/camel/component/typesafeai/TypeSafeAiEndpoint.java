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
package org.apache.camel.component.typesafeai;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.InvalidPayloadException;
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
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.json.JsonObject;

/** Ask the TypeSafe AI decision API yes/no, choice and score questions about text or JSON data. */
@UriEndpoint(firstVersion = "4.23.0", scheme = "typesafe-ai", title = "TypeSafe AI", syntax = "typesafe-ai:name",
             producerOnly = true, category = { Category.AI })
@BodyTypes(producerIn = @BodyType(value = Carrier.MAP, dependsOn = { "questions", "questionsResource" },
                                  description = "The request: a Map with the state and a nonempty questions Map, and"
                                                + " optionally the model. JSON text is not parsed: unmarshal it first. With"
                                                + " questions or questionsResource, the state option (the body by default)"
                                                + " selects the state instead: text, or a Map or a List of JSON values; bytes,"
                                                + " a stream or a file fail, select ${bodyAs(String)}"),
           producerOut = @BodyType(value = Carrier.MAP, javaType = "org.apache.camel.util.json.JsonObject", format = "json",
                                   dependsOn = "resultProperty",
                                   description = "The response: a JsonObject with the model, the answers keyed by question"
                                                 + " name and the token usage. With resultProperty, the body is unchanged and"
                                                 + " the response is in that exchange property"))
public class TypeSafeAiEndpoint extends DefaultEndpoint {
    private static final int MAX_QUESTIONS_RESOURCE_BYTES = 4 * 1024 * 1024;

    @UriPath(description = "A name that identifies the endpoint; it is not sent to the service. Each endpoint has its own HTTP client"
                           + " and maxConcurrentRequests limit, and the typesafe-ai language uses typesafe-ai:default unless"
                           + " it selects another endpoint.")
    @Metadata(required = true)
    private String name;
    @UriParam
    private TypeSafeAiConfiguration configuration;
    private JsonObject configuredQuestions;
    private Expression stateExpression;

    private volatile TypeSafeAiClient client;

    public TypeSafeAiEndpoint(String uri, TypeSafeAiComponent component, String name, TypeSafeAiConfiguration configuration) {
        super(uri, component);
        this.name = name;
        this.configuration = configuration;
    }

    @Override
    public Producer createProducer() {
        return new TypeSafeAiProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) {
        throw new UnsupportedOperationException("TypeSafe AI is producer only");
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        configuration.validate();
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        configuredQuestions = null;
        stateExpression = null;
        if (configuration.getQuestions() != null) {
            configuredQuestions = TypeSafeAiJson.questions(configuration.getQuestions());
            stateExpression = createStateExpression();
        } else if (configuration.getQuestionsResource() != null) {
            String location = configuration.getQuestionsResource();
            try (InputStream input = ResourceHelper.resolveMandatoryResourceAsInputStream(getCamelContext(), location)) {
                byte[] bytes = input.readNBytes(MAX_QUESTIONS_RESOURCE_BYTES + 1);
                if (bytes.length > MAX_QUESTIONS_RESOURCE_BYTES) {
                    throw new IOException("questionsResource exceeds 4 MB limit");
                }
                configuredQuestions = TypeSafeAiJson.questions(new String(bytes, StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new IOException("Invalid questionsResource: " + e.getMessage(), e);
            }
            stateExpression = createStateExpression();
        }
        client = new TypeSafeAiClient(configuration);
    }

    @Override
    protected void doStop() throws Exception {
        TypeSafeAiClient current = client;
        client = null;
        if (current != null) {
            current.close();
        }
        super.doStop();
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> request(Exchange exchange) throws InvalidPayloadException {
        if (configuredQuestions == null) {
            return exchange.getMessage().getMandatoryBody(Map.class);
        }
        Object state = stateExpression.evaluate(exchange, Object.class);
        if (state == null) {
            throw new IllegalArgumentException("TypeSafe AI state must not be null");
        }
        return Map.of("state", state, "questions", configuredQuestions);
    }

    private Expression createStateExpression() {
        if (configuration.getState() == null || configuration.getState().isBlank()) {
            throw new IllegalArgumentException("state must be a nonblank Simple expression");
        }
        Expression expression = getCamelContext().resolveLanguage("simple").createExpression(configuration.getState());
        expression.init(getCamelContext());
        return expression;
    }

    /** Evaluate a request using this endpoint's managed transport, concurrency limit and timeout. */
    public JsonObject evaluate(Map<String, Object> request) throws Exception {
        TypeSafeAiClient current = client;
        if (current == null) {
            throw new IllegalStateException("TypeSafe AI endpoint is not started");
        }
        return current.evaluate(request);
    }

    public String getName() {
        return name;
    }

    /**
     * A name that identifies the endpoint; it is not sent to the service. Each endpoint has its own HTTP client and
     * maxConcurrentRequests limit, and the typesafe-ai language uses typesafe-ai:default unless it selects another
     * endpoint.
     */
    public void setName(String name) {
        this.name = name;
    }

    public TypeSafeAiConfiguration getConfiguration() {
        return configuration;
    }

    /** The TypeSafe AI API configuration. */
    public void setConfiguration(TypeSafeAiConfiguration configuration) {
        this.configuration = configuration;
    }

    public String getResultProperty() {
        return configuration.getResultProperty();
    }

    /** Store the producer result in this exchange property, preserving the original message body. */
    public void setResultProperty(String resultProperty) {
        configuration.setResultProperty(resultProperty);
    }
}
