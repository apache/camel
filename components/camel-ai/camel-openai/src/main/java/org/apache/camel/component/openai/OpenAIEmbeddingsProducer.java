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
package org.apache.camel.component.openai;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import com.openai.models.embeddings.CreateEmbeddingResponse;
import com.openai.models.embeddings.Embedding;
import com.openai.models.embeddings.EmbeddingCreateParams;
import com.openai.models.embeddings.EmbeddingCreateParams.EncodingFormat;
import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.TypeConverter;
import org.apache.camel.component.ai.observability.GenAiErrorSupport;
import org.apache.camel.component.ai.observability.GenAiObservability;
import org.apache.camel.component.ai.observability.GenAiObservation;
import org.apache.camel.component.ai.observability.GenAiObservationContext;
import org.apache.camel.component.ai.observability.GenAiOperationName;
import org.apache.camel.component.ai.observability.GenAiUsage;
import org.apache.camel.support.BodyFacts;
import org.apache.camel.support.DefaultAsyncProducer;
import org.apache.camel.util.ObjectHelper;

/**
 * OpenAI producer for generating text embeddings.
 */
public class OpenAIEmbeddingsProducer extends DefaultAsyncProducer {

    public OpenAIEmbeddingsProducer(OpenAIEndpoint endpoint) {
        super(endpoint);
    }

    @Override
    public OpenAIEndpoint getEndpoint() {
        return (OpenAIEndpoint) super.getEndpoint();
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        try {
            processInternal(exchange);
            callback.done(true);
            return true;
        } catch (Exception e) {
            exchange.setException(e);
            callback.done(true);
            return true;
        }
    }

    private void processInternal(Exchange exchange) throws Exception {
        OpenAIConfiguration config = getEndpoint().getConfiguration();
        Message in = exchange.getIn();

        String model = resolveParameter(in, OpenAIConstants.EMBEDDING_MODEL,
                config.getEmbeddingModel(), String.class);

        if (model == null) {
            throw new IllegalArgumentException("Embedding model must be specified via embeddingModel parameter");
        }

        Integer dimensions = resolveParameter(in, OpenAIConstants.EMBEDDING_DIMENSIONS,
                config.getDimensions(), Integer.class);

        // Get input texts
        List<String> inputs = extractInputs(exchange, in);
        if (inputs.isEmpty()) {
            throw new IllegalArgumentException("No input text provided for embedding");
        }

        // Build request
        EmbeddingCreateParams.Builder paramsBuilder = EmbeddingCreateParams.builder()
                .model(model);

        if (inputs.size() == 1) {
            paramsBuilder.input(inputs.get(0));
        } else {
            paramsBuilder.inputOfArrayOfStrings(inputs);
        }

        if (dimensions != null) {
            paramsBuilder.dimensions(dimensions.longValue());
        }

        if (ObjectHelper.isNotEmpty(config.getEncodingFormat())) {
            paramsBuilder.encodingFormat(EncodingFormat.of(config.getEncodingFormat()));
        }

        EmbeddingCreateParams params = paramsBuilder.build();

        GenAiObservationContext observationContext = GenAiObservationContext.builder()
                .operationName(GenAiOperationName.EMBEDDINGS)
                .system("openai")
                .requestModel(model)
                .componentScheme("openai")
                .tracedByFramework(OpenAIClientTracing.tracedByOpenTelemetry(exchange.getContext(), getEndpoint().getClient()))
                .build();
        GenAiObservation observation = GenAiObservability.start(exchange, observationContext);
        CreateEmbeddingResponse response;
        try {
            response = getEndpoint().getClient().embeddings().create(params);
            var usage = response.usage();
            observation.recordSuccess(GenAiUsage.of(
                    usage != null ? usage.promptTokens() : null,
                    null,
                    null,
                    response.model()));
        } catch (Exception e) {
            GenAiErrorSupport.apply(exchange, e);
            observation.recordError(e);
            throw e;
        } finally {
            observation.close();
        }

        if (config.isStoreFullResponse()) {
            exchange.setProperty(OpenAIConstants.EMBEDDINGS_RESPONSE, response);
        }

        List<List<Float>> embeddings = new ArrayList<>();
        for (Embedding embedding : response.data()) {
            embeddings.add(embedding.embedding());
        }

        Message out = exchange.getMessage();
        if (inputs.size() == 1) {
            out.setBody(embeddings.isEmpty() ? List.of() : embeddings.get(0));
            out.setHeader(OpenAIConstants.ORIGINAL_TEXT, inputs.get(0));
        } else {
            out.setBody(embeddings);
            out.setHeader(OpenAIConstants.ORIGINAL_TEXT, inputs);
        }

        setResponseHeaders(out, response, embeddings);
        calculateSimilarityIfRequested(exchange, embeddings);
    }

    private static List<String> extractInputs(Exchange exchange, Message in) throws Exception {
        Object body = in.getBody();
        List<String> inputs = new ArrayList<>();

        if (body instanceof String text) {
            inputs.add(text);
        } else if (body instanceof List<?> list) {
            TypeConverter converter = exchange.getContext().getTypeConverter();
            int index = 0;
            for (Object item : list) {
                if (item == null) {
                    // embedding the literal "null" would give a vector for text that was never in the body
                    throw new IllegalArgumentException(
                            "Element " + index + " of the List body must be text, but was: null");
                }
                if (item instanceof String text) {
                    inputs.add(text);
                } else {
                    inputs.add(checkText(exchange, in, item, convertElement(exchange, in, converter, item, index), index));
                }
                index++;
            }
        } else if (body instanceof File file) {
            inputs.add(Files.readString(file.toPath(), StandardCharsets.UTF_8));
        } else if (body != null) {
            inputs.add(checkText(exchange, in, body, in.getBody(String.class), -1));
        }

        return inputs;
    }

    /**
     * Converts an element of a List body to text, and names the element when its type converter fails, such as for a
     * file that does not exist.
     */
    private static String convertElement(
            Exchange exchange, Message in, TypeConverter converter, Object item, int index)
            throws InvalidPayloadException {
        try {
            return converter.convertTo(String.class, exchange, item);
        } catch (RuntimeException e) {
            // a TypeConversionException, or the error of a Future the converter waited for
            InvalidPayloadException failure = new InvalidPayloadException(
                    exchange, String.class, in,
                    elementOf(item, index) + "Camel could not convert it to text: " + e.getMessage());
            failure.initCause(e);
            throw failure;
        }
    }

    /**
     * Checks the text Camel converted a body, or an element of a List body, to, such as the text of bytes, a stream, a
     * file, a char[] or a value with its own type converter to String. A value that Camel converts to no text, or reads
     * only as its toString(), such as a Map or a POJO, fails as an InvalidPayloadException instead of being embedded as
     * that toString() (CAMEL-28226).
     *
     * @param index the index of the element in a List body, or -1 for the body itself
     */
    private static String checkText(Exchange exchange, Message in, Object value, String text, int index)
            throws InvalidPayloadException {
        String element = elementOf(value, index);
        if (text == null) {
            throw new InvalidPayloadException(
                    exchange, String.class, in, element + "Camel converts this value to no text to embed");
        }
        if (BodyFacts.isOnlyToString(value, text)) {
            String hint = element
                          + "openai:embeddings embeds text, bytes, a stream, a file or another value Camel converts"
                          + " to its text, such as a char[], but Camel reads this value only as its toString(); "
                          + (index < 0
                                  ? "marshal it first, such as with marshal().json(), or, when its toString() is the"
                                    + " text to embed, convert the body to text before the endpoint with"
                                    + " convertBodyTo(String.class)"
                                  : "make the List body a List of the texts to embed first, such as with a transform"
                                    + " or a bean that reads the text of each element");
            throw new InvalidPayloadException(exchange, String.class, in, hint);
        }
        return text;
    }

    /**
     * Where a value that fails is in the body, for the message of the exception: the index and the type of an element
     * of a List body, or nothing for the body itself.
     */
    private static String elementOf(Object value, int index) {
        return index < 0
                ? "" : "the element at index " + index + " of the List body is " + value.getClass().getName() + "; ";
    }

    private void setResponseHeaders(Message message, CreateEmbeddingResponse response, List<List<Float>> embeddings) {
        if (response != null) {
            message.setHeader(OpenAIConstants.EMBEDDING_RESPONSE_MODEL, response.model());
            if (response.usage() != null) {
                message.setHeader(OpenAIConstants.PROMPT_TOKENS, response.usage().promptTokens());
                message.setHeader(OpenAIConstants.TOTAL_TOKENS, response.usage().totalTokens());
            }
        }
        message.setHeader(OpenAIConstants.EMBEDDING_COUNT, embeddings.size());
        int dimensions = embeddings.isEmpty() || embeddings.get(0) == null ? 0 : embeddings.get(0).size();
        message.setHeader(OpenAIConstants.EMBEDDING_VECTOR_SIZE, dimensions);
    }

    @SuppressWarnings("unchecked")
    private void calculateSimilarityIfRequested(Exchange exchange, List<List<Float>> embeddings) {
        List<Float> reference = exchange.getMessage()
                .getHeader(OpenAIConstants.REFERENCE_EMBEDDING, List.class);

        if (reference != null && !embeddings.isEmpty() && embeddings.get(0) != null) {
            double similarity = SimilarityUtils.cosineSimilarity(
                    reference, embeddings.get(0));
            exchange.getMessage().setHeader(OpenAIConstants.SIMILARITY_SCORE, similarity);
        }
    }

    private <T> T resolveParameter(
            Message message, String headerName,
            T defaultValue, Class<T> type) {
        T headerValue = message.getHeader(headerName, type);
        return ObjectHelper.isNotEmpty(headerValue) ? headerValue : defaultValue;
    }
}
