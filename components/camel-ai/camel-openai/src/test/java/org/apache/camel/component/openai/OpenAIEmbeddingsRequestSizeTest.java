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

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openai.errors.InternalServerException;
import com.openai.errors.OpenAIInvalidDataException;
import com.openai.models.embeddings.CreateEmbeddingResponse;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.component.ai.observability.GenAiErrorProperties;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/**
 * CAMEL-28416: the embeddings operation sends a List body in several requests of at most maxEmbeddingInputsPerRequest
 * texts, and pairs the vectors of each response with its texts by their index. A stub server answers, which can give
 * the vectors of a response in another order than the texts, and fail a request.
 */
class OpenAIEmbeddingsRequestSizeTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String STUB_MODEL = "stub-embedding";

    private final List<List<String>> requests = new CopyOnWriteArrayList<>();
    // the JSON of each request, for its other fields than the texts
    private final List<JsonNode> requestBodies = new CopyOnWriteArrayList<>();
    private final AtomicInteger requestCount = new AtomicInteger();
    private HttpServer server;
    private DefaultCamelContext context;
    private ProducerTemplate template;

    // the order in which a response lists the vectors of its request: by default the order of the texts
    private volatile Function<Integer, List<Integer>> order = size -> range(size);
    // a request (from 1) answered with HTTP 500, or 0 for none
    private volatile int failingRequest;
    // the JSON of a response, given the request number (from 1) and the texts of the request
    private volatile Responder responder = this::answer;

    @FunctionalInterface
    interface Responder {
        Map<String, Object> respond(int request, List<String> texts, boolean base64);
    }

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/v1/embeddings", this::handle);
        server.start();
        context = new DefaultCamelContext();
        context.start();
        template = context.createProducerTemplate();
    }

    @AfterEach
    void stop() throws Exception {
        try {
            if (context != null) {
                context.close();
            }
        } finally {
            if (server != null) {
                server.stop(0);
            }
        }
    }

    @Test
    void withoutTheOptionAListIsSentInOneRequest() {
        List<String> texts = texts(5);

        Exchange result = embed("", texts);

        assertThat(result.getException()).isNull();
        assertThat(requests).containsExactly(texts);
        assertVectorsOf(result, texts);
        assertThat(result.getMessage().getHeader(OpenAIConstants.ORIGINAL_TEXT)).isEqualTo(texts);
    }

    @Test
    void aListAtTheLimitIsSentInOneRequest() {
        List<String> texts = texts(3);

        Exchange result = embed("&maxEmbeddingInputsPerRequest=3", texts);

        assertThat(result.getException()).isNull();
        assertThat(requests).containsExactly(texts);
        assertVectorsOf(result, texts);
    }

    @Test
    void aListOverTheLimitIsSentInSeveralRequestsWithTheResultOfOne() {
        List<String> texts = texts(4);

        Exchange result = embed("&maxEmbeddingInputsPerRequest=3", texts);

        assertThat(result.getException()).isNull();
        assertThat(requests).containsExactly(texts.subList(0, 3), texts.subList(3, 4));
        assertVectorsOf(result, texts);
        assertThat(result.getMessage().getHeader(OpenAIConstants.ORIGINAL_TEXT)).isEqualTo(texts);
        assertThat(result.getMessage().getHeader(OpenAIConstants.EMBEDDING_COUNT)).isEqualTo(4);
        assertThat(result.getMessage().getHeader(OpenAIConstants.EMBEDDING_VECTOR_SIZE)).isEqualTo(3);
        assertThat(result.getMessage().getHeader(OpenAIConstants.EMBEDDING_RESPONSE_MODEL)).isEqualTo(STUB_MODEL);
        // the totals of the two requests, as Long
        assertThat(result.getMessage().getHeader(OpenAIConstants.PROMPT_TOKENS)).isEqualTo(promptTokens(texts));
        assertThat(result.getMessage().getHeader(OpenAIConstants.TOTAL_TOKENS)).isEqualTo(promptTokens(texts) + 2);
    }

    @Test
    void aSingleTextGivesAVectorAlsoWithTheOption() {
        Exchange ofString = embed("&maxEmbeddingInputsPerRequest=2", "solo");
        Exchange ofListOfOne = embed("&maxEmbeddingInputsPerRequest=2", List.of("solo"));

        for (Exchange result : List.of(ofString, ofListOfOne)) {
            assertThat(result.getException()).isNull();
            assertThat(result.getMessage().getBody()).isEqualTo(vectorOf("solo"));
            assertThat(result.getMessage().getHeader(OpenAIConstants.ORIGINAL_TEXT)).isEqualTo("solo");
            assertThat(result.getMessage().getHeader(OpenAIConstants.EMBEDDING_COUNT)).isEqualTo(1);
            assertThat(result.getMessage().getHeader(OpenAIConstants.PROMPT_TOKENS)).isEqualTo(4L);
        }
        assertThat(requests).containsExactly(List.of("solo"), List.of("solo"));
    }

    @Test
    void theVectorsOfAResponseInAnotherOrderArePairedWithTheirTextsByIndex() {
        order = size -> reversed(range(size));
        List<String> texts = texts(5);

        Exchange result = embed("", texts);

        assertThat(result.getException()).isNull();
        assertVectorsOf(result, texts);
    }

    @Test
    void theVectorsOfSeveralShuffledResponsesAreInTheOrderOfTheTexts() {
        // shuffled responses of 2, 2 and 1 texts: the indices of each response start at 0
        Random random = new Random(28416);
        order = size -> {
            List<Integer> indices = new ArrayList<>(range(size));
            Collections.shuffle(indices, random);
            return indices.equals(range(size)) && size > 1 ? reversed(indices) : indices;
        };
        List<String> texts = texts(5);

        Exchange result = embed("&maxEmbeddingInputsPerRequest=2", texts);

        assertThat(result.getException()).isNull();
        assertThat(requests).containsExactly(texts.subList(0, 2), texts.subList(2, 4), texts.subList(4, 5));
        assertVectorsOf(result, texts);
    }

    @Test
    void theFloatEncodingGivesTheSameResult() {
        order = size -> reversed(range(size));
        List<String> texts = texts(3);

        Exchange result = embed("&encodingFormat=float&maxEmbeddingInputsPerRequest=2", texts);

        assertThat(result.getException()).isNull();
        assertVectorsOf(result, texts);
        // a full request and the remainder of one text
        assertThat(requestBodies).hasSize(2)
                .allSatisfy(body -> assertThat(body.path("encoding_format").asText()).isEqualTo("float"));
    }

    @Test
    void everyRequestHasTheModelTheDimensionsAndTheEncodingOfTheCall() {
        List<String> texts = texts(3);

        Exchange byDefault = embed("&dimensions=3&maxEmbeddingInputsPerRequest=2", texts);
        Exchange byHeaders = template.request(uri("&dimensions=3&maxEmbeddingInputsPerRequest=2"), e -> {
            e.getIn().setBody(texts);
            e.getIn().setHeader(OpenAIConstants.EMBEDDING_MODEL, "text-embedding-3-large");
            e.getIn().setHeader(OpenAIConstants.EMBEDDING_DIMENSIONS, 256);
        });

        assertThat(byDefault.getException()).isNull();
        assertThat(byHeaders.getException()).isNull();
        assertThat(requests).containsExactly(texts.subList(0, 2), texts.subList(2, 3), texts.subList(0, 2),
                texts.subList(2, 3));
        assertThat(requestBodies.subList(0, 2)).allSatisfy(body -> {
            assertThat(body.path("model").asText()).isEqualTo("text-embedding-3-small");
            assertThat(body.path("dimensions").asInt()).isEqualTo(3);
            assertThat(body.path("encoding_format").asText()).isEqualTo("base64");
        });
        assertThat(requestBodies.subList(2, 4)).allSatisfy(body -> {
            assertThat(body.path("model").asText()).isEqualTo("text-embedding-3-large");
            assertThat(body.path("dimensions").asInt()).isEqualTo(256);
            assertThat(body.path("encoding_format").asText()).isEqualTo("base64");
        });
    }

    @Test
    void theSimilarityIsThatOfTheFirstText() {
        // the first vector of the first response is that of the second text
        order = size -> reversed(range(size));
        List<String> texts = List.of("a", "a much longer text than the first one", "a third text");
        List<Float> reference = List.of(1f, 0f, 0f);
        double ofFirst = SimilarityUtils.cosineSimilarity(reference, vectorOf(texts.get(0)));
        double ofSecond = SimilarityUtils.cosineSimilarity(reference, vectorOf(texts.get(1)));
        assertThat(ofFirst).isNotCloseTo(ofSecond, within(1e-3));

        Exchange result = template.request(uri("&maxEmbeddingInputsPerRequest=2"), e -> {
            e.getIn().setBody(texts);
            e.getIn().setHeader(OpenAIConstants.REFERENCE_EMBEDDING, reference);
        });

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getHeader(OpenAIConstants.SIMILARITY_SCORE, Double.class))
                .isCloseTo(ofFirst, within(1e-6));
    }

    @Test
    void aFailedLaterRequestFailsTheExchangeAndSetsNoResult() {
        failingRequest = 2;
        List<String> texts = texts(5);

        Exchange result = template.request(uri("&maxEmbeddingInputsPerRequest=2&storeFullResponse=true"),
                e -> e.getIn().setBody(texts));

        assertThat(result.getException()).isInstanceOf(InternalServerException.class);
        assertThat(result.getProperty(GenAiErrorProperties.ERROR_CATEGORY)).isEqualTo("SERVER_ERROR");
        // the first request was sent and the third was not: maxRetries=0, so the second was sent once
        assertThat(requestCount).hasValue(2);
        // nothing of the first request is published
        assertThat(result.getMessage().getBody()).isEqualTo(texts);
        assertThat(result.getMessage().getHeaders()).doesNotContainKeys(
                OpenAIConstants.ORIGINAL_TEXT, OpenAIConstants.EMBEDDING_COUNT, OpenAIConstants.EMBEDDING_VECTOR_SIZE,
                OpenAIConstants.EMBEDDING_RESPONSE_MODEL, OpenAIConstants.PROMPT_TOKENS, OpenAIConstants.TOTAL_TOKENS);
        assertThat(result.getProperties()).doesNotContainKeys(
                OpenAIConstants.EMBEDDINGS_RESPONSE, OpenAIConstants.EMBEDDINGS_RESPONSES);
    }

    @ParameterizedTest
    @ValueSource(strings = { "duplicate", "outOfRange", "beyondInt", "negative", "tooFew", "tooMany", "empty" })
    void aMalformedResponseFailsAlsoForOneRequest(String malformation) {
        responder = (request, texts, base64) -> {
            Map<String, Object> response = answer(request, texts, base64);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> data = (List<Map<String, Object>>) response.get("data");
            switch (malformation) {
                case "duplicate" -> data.get(1).put("index", 0);
                case "outOfRange" -> data.get(1).put("index", texts.size());
                case "beyondInt" -> data.get(1).put("index", 4294967296L);
                case "negative" -> data.get(1).put("index", -1);
                case "tooFew" -> data.remove(1);
                case "tooMany" -> data.add(new LinkedHashMap<>(data.get(0)));
                case "empty" -> data.get(1).put("embedding", encode(List.of(), base64));
                default -> throw new IllegalArgumentException(malformation);
            }
            return response;
        };

        Exchange result = embed("", texts(3));

        String expected = switch (malformation) {
            case "duplicate" -> "Embedding model 'text-embedding-3-small' returned the embedding index 0 twice";
            case "outOfRange" -> "returned the out-of-range embedding index 3 for 3 inputs";
            case "beyondInt" -> "returned the out-of-range embedding index 4294967296 for 3 inputs";
            case "negative" -> "returned the out-of-range embedding index -1 for 3 inputs";
            case "tooFew" -> "returned 2 vectors for 3 inputs";
            case "tooMany" -> "returned 4 vectors for 3 inputs";
            default -> "returned an empty vector for the input at index 1";
        };
        assertThat(result.getException()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(expected)
                .hasMessageNotContaining("(request");
        assertThat(result.getMessage().getHeaders()).doesNotContainKey(OpenAIConstants.EMBEDDING_COUNT);
    }

    @ParameterizedTest
    @ValueSource(strings = { "null", "infinite" })
    void aVectorWithAMalformedCoordinateFails(String malformation) {
        // as JSON numbers, as the SDK reads a JSON null as a null coordinate and 1e50 as an infinite float
        responder = (request, texts, base64) -> {
            Map<String, Object> response = answer(request, texts, false);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> data = (List<Map<String, Object>>) response.get("data");
            if (request == 1) {
                data.get(0).put("embedding", Arrays.asList(1f, "null".equals(malformation) ? null : 1e50, 7f));
            }
            return response;
        };

        Exchange result = embed("&encodingFormat=float&maxEmbeddingInputsPerRequest=1", texts(2));

        assertThat(result.getException()).isInstanceOf(IllegalStateException.class)
                .hasMessage("Embedding model 'text-embedding-3-small' returned the coordinate "
                            + ("null".equals(malformation) ? "null" : "Infinity")
                            + " at position 1 of the vector for the input at index 0 (request 1 of 2)");
        assertThat(requestCount).hasValue(1);
        assertThat(result.getMessage().getBody()).isEqualTo(texts(2));
    }

    @Test
    void tokenTotalsBeyondTheRangeOfALongFail() {
        responder = (request, texts, base64) -> {
            Map<String, Object> response = answer(request, texts, base64);
            response.put("usage", Map.of("prompt_tokens", Long.MAX_VALUE, "total_tokens", Long.MAX_VALUE));
            return response;
        };

        Exchange result = embed("&maxEmbeddingInputsPerRequest=1", texts(2));

        assertThat(result.getException()).isInstanceOf(ArithmeticException.class);
        assertThat(result.getMessage().getHeaders()).doesNotContainKeys(
                OpenAIConstants.PROMPT_TOKENS, OpenAIConstants.TOTAL_TOKENS);
    }

    @Test
    void aResponseWithoutIndexFailsWithTheErrorOfTheSdk() {
        responder = (request, texts, base64) -> {
            Map<String, Object> response = answer(request, texts, base64);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> data = (List<Map<String, Object>>) response.get("data");
            data.get(0).remove("index");
            return response;
        };

        Exchange result = embed("", texts(2));

        assertThat(result.getException()).isInstanceOf(OpenAIInvalidDataException.class)
                .hasMessageContaining("index");
        assertThat(result.getProperty(GenAiErrorProperties.ERROR_CATEGORY)).isEqualTo("VALIDATION");
    }

    @Test
    void anEmptyVectorOfALaterResponseFails() {
        responder = (request, texts, base64) -> {
            Map<String, Object> response = answer(request, texts, base64);
            if (request == 2) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> data = (List<Map<String, Object>>) response.get("data");
                data.forEach(embedding -> embedding.put("embedding", encode(List.of(), base64)));
            }
            return response;
        };

        Exchange result = embed("&maxEmbeddingInputsPerRequest=2", texts(3));

        assertThat(result.getException()).isInstanceOf(IllegalStateException.class)
                .hasMessage("Embedding model 'text-embedding-3-small' returned an empty vector for the input at index 2"
                            + " (request 2 of 2)");
    }

    @Test
    void allTheTextsAreCheckedBeforeTheFirstRequest() {
        List<Object> body = new ArrayList<>(texts(2));
        body.add(Map.of("text", "not a text"));

        Exchange pojo = embed("&maxEmbeddingInputsPerRequest=2", body);
        Exchange nullElement = embed("&maxEmbeddingInputsPerRequest=2", Arrays.asList("one", "two", null));

        assertThat(pojo.getException()).isInstanceOf(InvalidPayloadException.class)
                .hasMessageContaining("the element at index 2 of the List body");
        assertThat(nullElement.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Element 2 of the List body must be text");
        assertThat(requestCount).hasValue(0);
    }

    @Test
    void aReferenceVectorOfAnotherSizeFailsBeforeTheMessageIsChanged() {
        List<String> texts = texts(3);

        Exchange result = template.request(uri("&maxEmbeddingInputsPerRequest=2&storeFullResponse=true"), e -> {
            e.getIn().setBody(texts);
            e.getIn().setHeader(OpenAIConstants.REFERENCE_EMBEDDING, List.of(1f, 2f));
        });

        assertThat(result.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Vectors must have same dimensions");
        assertThat(result.getMessage().getBody()).isEqualTo(texts);
        assertThat(result.getMessage().getHeaders()).doesNotContainKeys(
                OpenAIConstants.ORIGINAL_TEXT, OpenAIConstants.EMBEDDING_COUNT, OpenAIConstants.SIMILARITY_SCORE);
        assertThat(result.getProperties()).doesNotContainKeys(
                OpenAIConstants.EMBEDDINGS_RESPONSE, OpenAIConstants.EMBEDDINGS_RESPONSES);
    }

    @Test
    void aMalformedLaterResponseNamesItsRequest() {
        responder = (request, texts, base64) -> {
            Map<String, Object> response = answer(request, texts, base64);
            if (request == 2) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> data = (List<Map<String, Object>>) response.get("data");
                data.get(0).put("index", 1);
            }
            return response;
        };

        Exchange result = embed("&maxEmbeddingInputsPerRequest=2", texts(5));

        assertThat(result.getException()).isInstanceOf(IllegalStateException.class)
                .hasMessage("Embedding model 'text-embedding-3-small' returned the embedding index 1 twice (request 2 of 3)");
        assertThat(requestCount).hasValue(2);
    }

    @Test
    void responsesOfAnotherModelFail() {
        responder = (request, texts, base64) -> {
            Map<String, Object> response = answer(request, texts, base64);
            if (request == 2) {
                response.put("model", "another-model");
            }
            return response;
        };

        Exchange result = embed("&maxEmbeddingInputsPerRequest=2", texts(4));

        assertThat(result.getException()).isInstanceOf(IllegalStateException.class)
                .hasMessage("Embedding model 'another-model' answered (request 2 of 2), but model '" + STUB_MODEL
                            + "' answered the requests before: the vectors of two models cannot be stored side by side");
        assertThat(result.getMessage().getBody()).isEqualTo(texts(4));
    }

    @Test
    void vectorsOfAnotherSizeFail() {
        responder = (request, texts, base64) -> {
            Map<String, Object> response = answer(request, texts, base64);
            if (request == 2) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> data = (List<Map<String, Object>>) response.get("data");
                for (Map<String, Object> embedding : data) {
                    embedding.put("embedding", encode(List.of(1f, 2f), base64));
                }
            }
            return response;
        };

        Exchange result = embed("&maxEmbeddingInputsPerRequest=2", texts(4));

        assertThat(result.getException()).isInstanceOf(IllegalStateException.class)
                .hasMessage("Embedding model '" + STUB_MODEL + "' returned a vector of 2 dimensions for the input at index"
                            + " 2 (request 2 of 2), but the vectors before have 3");
    }

    @Test
    void storeFullResponseKeepsTheResponseOfOneRequest() {
        List<String> texts = texts(2);

        Exchange result = template.request(uri("&maxEmbeddingInputsPerRequest=2&storeFullResponse=true"), e -> {
            e.getIn().setBody(texts);
            // left by an earlier call of several requests
            e.setProperty(OpenAIConstants.EMBEDDINGS_RESPONSES, List.of());
        });

        assertThat(result.getException()).isNull();
        assertThat(result.getProperty(OpenAIConstants.EMBEDDINGS_RESPONSE, CreateEmbeddingResponse.class).data())
                .hasSize(2);
        assertThat(result.getProperties()).doesNotContainKey(OpenAIConstants.EMBEDDINGS_RESPONSES);
    }

    @Test
    void storeFullResponseKeepsTheResponsesOfSeveralRequestsInTheirOrder() {
        List<String> texts = texts(3);

        Exchange result = template.request(uri("&maxEmbeddingInputsPerRequest=2&storeFullResponse=true"), e -> {
            e.getIn().setBody(texts);
            // left by an earlier call of one request
            e.setProperty(OpenAIConstants.EMBEDDINGS_RESPONSE, "stale");
        });

        assertThat(result.getException()).isNull();
        List<?> responses = result.getProperty(OpenAIConstants.EMBEDDINGS_RESPONSES, List.class);
        assertThat(responses).hasSize(2).allSatisfy(r -> assertThat(r).isInstanceOf(CreateEmbeddingResponse.class));
        assertThat(((CreateEmbeddingResponse) responses.get(0)).data()).hasSize(2);
        assertThat(((CreateEmbeddingResponse) responses.get(1)).data()).hasSize(1);
        assertThat(((CreateEmbeddingResponse) responses.get(1)).usage().promptTokens())
                .isEqualTo(promptTokens(texts.subList(2, 3)));
        assertThat(result.getProperties()).doesNotContainKey(OpenAIConstants.EMBEDDINGS_RESPONSE);
    }

    @Test
    void withoutStoreFullResponseNoResponseIsKept() {
        Exchange several = embed("&maxEmbeddingInputsPerRequest=2", texts(3));
        Exchange one = embed("&maxEmbeddingInputsPerRequest=2", texts(2));

        for (Exchange result : List.of(several, one)) {
            assertThat(result.getException()).isNull();
            assertThat(result.getProperties()).doesNotContainKeys(
                    OpenAIConstants.EMBEDDINGS_RESPONSE, OpenAIConstants.EMBEDDINGS_RESPONSES);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, -1 })
    void aNumberOfTextsThatIsNotPositiveFailsTheStart(int maxInputs) {
        // the endpoint starts as it is created, as the context is started
        assertThatThrownBy(() -> context.getEndpoint(uri("&maxEmbeddingInputsPerRequest=" + maxInputs)))
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasRootCauseMessage("maxEmbeddingInputsPerRequest must be a positive number of texts, but is " + maxInputs);
        assertThat(requestCount).hasValue(0);
    }

    private Exchange embed(String options, Object body) {
        return template.request(uri(options), e -> e.getIn().setBody(body));
    }

    private String uri(String options) {
        // the request model is not the model of the answers, which the response model header must report
        return "openai:embeddings?embeddingModel=text-embedding-3-small&apiKey=dummy&maxRetries=0&baseUrl=http://"
               + server.getAddress().getHostString() + ":" + server.getAddress().getPort() + "/v1" + options;
    }

    private void handle(HttpExchange exchange) throws IOException {
        int request = requestCount.incrementAndGet();
        JsonNode body = JSON.readTree(exchange.getRequestBody().readAllBytes());
        List<String> texts = new ArrayList<>();
        JsonNode input = body.get("input");
        if (input.isArray()) {
            input.forEach(text -> texts.add(text.asText()));
        } else {
            texts.add(input.asText());
        }
        requests.add(texts);
        requestBodies.add(body);
        boolean base64 = "base64".equals(body.path("encoding_format").asText("float"));

        int status = 200;
        String json;
        if (request == failingRequest) {
            status = 500;
            json = "{\"error\":{\"message\":\"the stub fails this request\",\"type\":\"server_error\"}}";
        } else {
            json = JSON.writeValueAsString(responder.respond(request, texts, base64));
        }
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    /**
     * The response for the texts of a request: the vector of each text, listed in the order of {@link #order}, with the
     * index of its text, and as usage the number of characters of the texts as prompt tokens, plus one for the total.
     */
    private Map<String, Object> answer(int request, List<String> texts, boolean base64) {
        List<Map<String, Object>> data = new ArrayList<>();
        for (int index : order.apply(texts.size())) {
            Map<String, Object> embedding = new LinkedHashMap<>();
            embedding.put("object", "embedding");
            embedding.put("index", index);
            embedding.put("embedding", encode(vectorOf(texts.get(index)), base64));
            data.add(embedding);
        }
        long prompt = promptTokens(texts);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("object", "list");
        response.put("data", data);
        response.put("model", STUB_MODEL);
        response.put("usage", Map.of("prompt_tokens", prompt, "total_tokens", prompt + 1));
        return response;
    }

    private static Object encode(List<Float> vector, boolean base64) {
        if (!base64) {
            return vector;
        }
        ByteBuffer buffer = ByteBuffer.allocate(vector.size() * Float.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        vector.forEach(buffer::putFloat);
        return Base64.getEncoder().encodeToString(buffer.array());
    }

    /**
     * The vector of a text, which tells the texts apart: its length, a number from its characters, and 7.
     */
    static List<Float> vectorOf(String text) {
        return List.of((float) text.length(), (float) (text.hashCode() & 0x3ff), 7f);
    }

    private static long promptTokens(List<String> texts) {
        return texts.stream().mapToLong(String::length).sum();
    }

    private static List<String> texts(int count) {
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            texts.add("text number " + i + " " + "x".repeat(i));
        }
        return texts;
    }

    private static List<Integer> range(int size) {
        List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            indices.add(i);
        }
        return indices;
    }

    private static List<Integer> reversed(List<Integer> indices) {
        List<Integer> answer = new ArrayList<>(indices);
        Collections.reverse(answer);
        return answer;
    }

    private static void assertVectorsOf(Exchange result, List<String> texts) {
        List<List<Float>> expected = texts.stream().map(OpenAIEmbeddingsRequestSizeTest::vectorOf).toList();
        assertThat(result.getMessage().getBody()).isEqualTo(expected);
    }
}
