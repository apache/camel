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
import java.util.Collections;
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

        // Get input texts: all of them are converted and checked before the first request
        List<String> inputs = extractInputs(exchange, in);
        if (inputs.isEmpty()) {
            throw new IllegalArgumentException("No input text provided for embedding");
        }

        // the endpoint rejects a maxEmbeddingInputsPerRequest that is not positive when it starts
        Integer maxInputs = config.getMaxEmbeddingInputsPerRequest();
        int requestSize = maxInputs == null ? inputs.size() : Math.min(maxInputs, inputs.size());
        // the ceiling of the division, without the overflow of inputs.size() + requestSize - 1
        int requests = (inputs.size() - 1) / requestSize + 1;

        GenAiObservationContext observationContext = GenAiObservationContext.builder()
                .operationName(GenAiOperationName.EMBEDDINGS)
                .system("openai")
                .requestModel(model)
                .componentScheme("openai")
                .tracedByFramework(OpenAIClientTracing.tracedByOpenTelemetry(exchange.getContext(), getEndpoint().getClient()))
                .build();

        // the result of all the requests is kept here, and set on the message only when every request succeeded
        EmbeddingsResult result = new EmbeddingsResult(inputs.size(), requests, config.isStoreFullResponse());
        for (int request = 0; request < requests; request++) {
            int from = request * requestSize;
            List<String> requestInputs = inputs.subList(from, from + Math.min(requestSize, inputs.size() - from));
            String where = requests == 1 ? "" : " (request " + (request + 1) + " of " + requests + ")";
            EmbeddingCreateParams params = createParams(config, model, dimensions, requestInputs);

            GenAiObservation observation = GenAiObservability.start(exchange, observationContext);
            try {
                CreateEmbeddingResponse response = getEndpoint().getClient().embeddings().create(params);
                var usage = response.usage();
                // the tokens of the response are billed also when its vectors are refused below, which records the error
                observation.recordSuccess(GenAiUsage.of(
                        usage != null ? usage.promptTokens() : null,
                        null,
                        null,
                        response.model()));
                result.add(response, vectorsInInputOrder(response.data(), requestInputs.size(), from, model, where), where);
            } catch (Exception e) {
                GenAiErrorSupport.apply(exchange, e);
                observation.recordError(e);
                throw e;
            } finally {
                observation.close();
            }
        }

        List<List<Float>> embeddings = result.embeddings;
        // before the message is changed, as it fails for a reference vector of another size
        Double similarity = similarityIfRequested(in, embeddings);

        if (config.isStoreFullResponse()) {
            // a single request keeps the property of its response; several requests keep the List of their responses
            if (requests == 1) {
                exchange.setProperty(OpenAIConstants.EMBEDDINGS_RESPONSE, result.responses.get(0));
                exchange.removeProperty(OpenAIConstants.EMBEDDINGS_RESPONSES);
            } else {
                exchange.setProperty(OpenAIConstants.EMBEDDINGS_RESPONSES, List.copyOf(result.responses));
                exchange.removeProperty(OpenAIConstants.EMBEDDINGS_RESPONSE);
            }
        }

        Message out = exchange.getMessage();
        // the number of inputs decides the shape, not the size of the last request
        if (inputs.size() == 1) {
            out.setBody(embeddings.get(0));
            out.setHeader(OpenAIConstants.ORIGINAL_TEXT, inputs.get(0));
        } else {
            out.setBody(embeddings);
            out.setHeader(OpenAIConstants.ORIGINAL_TEXT, inputs);
        }

        setResponseHeaders(out, result);
        if (similarity != null) {
            out.setHeader(OpenAIConstants.SIMILARITY_SCORE, similarity);
        }
    }

    private static EmbeddingCreateParams createParams(
            OpenAIConfiguration config, String model, Integer dimensions, List<String> inputs) {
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

        return paramsBuilder.build();
    }

    /**
     * The vectors of a response in the order of the inputs of its request. The API gives the index of the input of each
     * vector, which is used rather than the position of the vector in the response; a response that does not have
     * exactly one vector for each input fails, rather than pairing a vector with the wrong text.
     *
     * @param offset the index of the first input of the request among all the inputs, for the message of a failure
     * @param where  the request of the response, when there are several, for the message of a failure
     */
    static List<List<Float>> vectorsInInputOrder(
            List<Embedding> data, int expectedSize, int offset, String model, String where) {
        if (data == null || data.size() != expectedSize) {
            throw new IllegalStateException(
                    "Embedding model '" + model + "' returned " + (data == null ? "no" : data.size()) + " vectors for "
                                            + expectedSize + " inputs" + where);
        }

        List<List<Float>> ordered = new ArrayList<>(Collections.nCopies(expectedSize, null));
        for (Embedding embedding : data) {
            long reportedIndex = embedding.index();
            // checked on the long, before it is narrowed to an int
            if (reportedIndex < 0 || reportedIndex >= expectedSize) {
                throw new IllegalStateException(
                        "Embedding model '" + model + "' returned the out-of-range embedding index " + reportedIndex
                                                + " for " + expectedSize + " inputs" + where);
            }
            int index = (int) reportedIndex;
            if (ordered.get(index) != null) {
                throw new IllegalStateException(
                        "Embedding model '" + model + "' returned the embedding index " + index + " twice" + where);
            }
            List<Float> vector = embedding.embedding();
            if (vector == null || vector.isEmpty()) {
                // a vector of no dimension, which compares to nothing and which no vector store takes
                throw new IllegalStateException(
                        "Embedding model '" + model + "' returned an empty vector for the input at index "
                                                + (offset + index) + where);
            }
            checkCoordinates(vector, offset + index, model, where);
            ordered.set(index, vector);
        }

        // no index is missing: there are as many vectors as inputs, each with an index in range and none twice
        return ordered;
    }

    /**
     * Fails for a coordinate that is null, which the SDK accepts in a JSON array, or not finite, such as a number of
     * the JSON response beyond the range of a float: such a vector compares to nothing and no vector store takes it.
     */
    private static void checkCoordinates(List<Float> vector, int input, String model, String where) {
        for (int i = 0; i < vector.size(); i++) {
            Float coordinate = vector.get(i);
            if (coordinate == null || !Float.isFinite(coordinate)) {
                throw new IllegalStateException(
                        "Embedding model '" + model + "' returned the coordinate " + coordinate + " at position " + i
                                                + " of the vector for the input at index " + input + where);
            }
        }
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

    private static void setResponseHeaders(Message message, EmbeddingsResult result) {
        message.setHeader(OpenAIConstants.EMBEDDING_RESPONSE_MODEL, result.model);
        if (result.usageReported) {
            // the totals of all the requests
            message.setHeader(OpenAIConstants.PROMPT_TOKENS, result.promptTokens);
            message.setHeader(OpenAIConstants.TOTAL_TOKENS, result.totalTokens);
        }
        message.setHeader(OpenAIConstants.EMBEDDING_COUNT, result.embeddings.size());
        message.setHeader(OpenAIConstants.EMBEDDING_VECTOR_SIZE, result.vectorSize);
    }

    /**
     * The cosine similarity of the vector of the first input with the CamelOpenAIReferenceEmbedding header, or null
     * when the header is not set.
     */
    @SuppressWarnings("unchecked")
    private static Double similarityIfRequested(Message message, List<List<Float>> embeddings) {
        List<Float> reference = message.getHeader(OpenAIConstants.REFERENCE_EMBEDDING, List.class);

        if (reference != null && !embeddings.isEmpty() && embeddings.get(0) != null) {
            return SimilarityUtils.cosineSimilarity(reference, embeddings.get(0));
        }
        return null;
    }

    /**
     * The result of the requests of one call, in the order of the requests: the vectors in the order of the inputs, the
     * responses, the totals of the tokens, and the model and the size of the vectors, which must be the same in every
     * response.
     */
    private static final class EmbeddingsResult {

        private final List<List<Float>> embeddings;
        // kept only for storeFullResponse, as a response holds its vectors a second time
        private final List<CreateEmbeddingResponse> responses;
        private String model;
        private int vectorSize = -1;
        private boolean usageReported;
        private long promptTokens;
        private long totalTokens;

        EmbeddingsResult(int inputs, int requests, boolean keepResponses) {
            this.embeddings = new ArrayList<>(inputs);
            this.responses = keepResponses ? new ArrayList<>(requests) : null;
        }

        /**
         * Adds the response of the next request, with its vectors in the order of its inputs.
         *
         * @param where the request of the response, when there are several, for the message of a failure
         */
        void add(CreateEmbeddingResponse response, List<List<Float>> vectors, String where) {
            String responseModel = response.model();
            if (model != null && !model.equals(responseModel)) {
                // vectors of two models cannot be compared, so they are not stored side by side
                throw new IllegalStateException(
                        "Embedding model '" + responseModel + "' answered" + where + ", but model '" + model
                                                + "' answered the requests before: the vectors of two models cannot be"
                                                + " stored side by side");
            }
            for (int i = 0; i < vectors.size(); i++) {
                int size = vectors.get(i).size();
                if (vectorSize < 0) {
                    vectorSize = size;
                } else if (size != vectorSize) {
                    throw new IllegalStateException(
                            "Embedding model '" + responseModel + "' returned a vector of " + size
                                                    + " dimensions for the input at index " + (embeddings.size() + i)
                                                    + where + ", but the vectors before have " + vectorSize);
                }
            }
            model = responseModel;
            var usage = response.usage();
            if (usage != null) {
                usageReported = true;
                // a total beyond the range of a long fails rather than wraps around to a negative number
                promptTokens = Math.addExact(promptTokens, usage.promptTokens());
                totalTokens = Math.addExact(totalTokens, usage.totalTokens());
            }
            embeddings.addAll(vectors);
            if (responses != null) {
                responses.add(response);
            }
        }
    }

    private <T> T resolveParameter(
            Message message, String headerName,
            T defaultValue, Class<T> type) {
        T headerValue = message.getHeader(headerName, type);
        return ObjectHelper.isNotEmpty(headerValue) ? headerValue : defaultValue;
    }
}
