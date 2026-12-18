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
package org.apache.camel.component.langchain4j.embeddingstore;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.Reader;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.stream.Collectors;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.filter.Filter;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.NoSuchHeaderException;
import org.apache.camel.StreamCache;
import org.apache.camel.WrappedFile;
import org.apache.camel.component.langchain4j.embeddings.LangChain4jEmbeddingsHeaders;
import org.apache.camel.support.DefaultProducer;

/**
 * Producer for LangChain4j embedding store operations.
 *
 * <p>
 * Handles the actual processing of embedding store operations including ADD, REMOVE, and SEARCH. The producer supports
 * both direct embedding store instances and factory-based creation for dynamic store configuration.
 * </p>
 *
 * <p>
 * Operations are determined by the {@code CamelLangchain4jEmbeddingStoreAction} header and can include additional
 * parameters like max results, minimum score, and search filters.
 * </p>
 */
public class LangChain4jEmbeddingStoreProducer extends DefaultProducer {
    private ExecutorService executor;
    private EmbeddingStoreFactory embeddingStoreFactory;

    public LangChain4jEmbeddingStoreProducer(LangChain4jEmbeddingStoreEndpoint endpoint) {
        super(endpoint);
    }

    @Override
    public LangChain4jEmbeddingStoreEndpoint getEndpoint() {
        return (LangChain4jEmbeddingStoreEndpoint) super.getEndpoint();
    }

    @Override
    public void doStart() throws Exception {
        super.doStart();

        embeddingStoreFactory = getEndpoint().getConfiguration().getEmbeddingStoreFactory();
        if (embeddingStoreFactory != null) {
            embeddingStoreFactory.setCamelContext(getEndpoint().getCamelContext());
            EmbeddingStore es = embeddingStoreFactory.createEmbeddingStore();
            getEndpoint().getConfiguration().setEmbeddingStore(es);
        }
        if (getEndpoint().getConfiguration().getEmbeddingStore() == null) {
            throw new IllegalArgumentException(
                    "Either embeddingStore or embeddingStoreFactory must be set, and the factory must create an EmbeddingStore");
        }
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        final Message in = exchange.getMessage();

        // Get action from header, fallback to endpoint configuration
        LangChain4jEmbeddingStoreAction action
                = in.getHeader(LangChain4jEmbeddingStoreHeaders.ACTION, LangChain4jEmbeddingStoreAction.class);
        if (action == null) {
            action = getEndpoint().getConfiguration().getAction();
        }

        try {
            if (action == null) {
                throw new NoSuchHeaderException(
                        "The action is a required header or endpoint property", exchange,
                        LangChain4jEmbeddingStoreHeaders.ACTION);
            }

            switch (action) {
                case ADD:
                    add(exchange);
                    break;
                case REMOVE:
                    remove(exchange);
                    break;
                case SEARCH:
                    search(exchange);
                    break;
                default:
                    throw new UnsupportedOperationException("Unsupported action: " + action.name());
            }
        } catch (Exception e) {
            exchange.setException(e);
        }
    }

    /**
     * Adds embeddings to the store with optional text segments and caller-supplied IDs.
     *
     * <p>
     * Supports both single and batch operations:
     * </p>
     *
     * <p>
     * <b>Single operation</b> - when the {@code CamelLangChain4jEmbeddingsEmbedding} header contains a single
     * {@link Embedding}:
     * </p>
     * <ul>
     * <li>With caller-supplied ID header ({@code CamelLangchain4jEmbeddingStoreEmbeddingId}) and text segment: calls
     * {@code addAll(singletonList(id), singletonList(embedding), singletonList(textSegment))}</li>
     * <li>With caller-supplied ID header but no text segment: calls {@code add(id, embedding)}</li>
     * <li>With text segment header: calls {@code add(embedding, textSegment)}</li>
     * <li>Without text segment: calls {@code add(embedding)}</li>
     * </ul>
     *
     * <p>
     * <b>Batch operation</b> - when the {@code CamelLangChain4jEmbeddingsEmbeddings} header contains a
     * {@code List<Embedding>}:
     * </p>
     * <ul>
     * <li>With IDs header ({@code CamelLangchain4jEmbeddingStoreEmbeddingIds}) and text segments: calls
     * {@code addAll(ids, embeddings, textSegments)}</li>
     * <li>With IDs header but no text segments: loops with {@code add(id, embedding)}</li>
     * <li>With text segments: calls {@code addAll(embeddings, textSegments)}</li>
     * <li>Without text segments: calls {@code addAll(embeddings)}</li>
     * </ul>
     *
     * <p>
     * <b>Auto-embedding</b> - with an {@code embeddingModel} and no embedding header, a {@code TextSegment} body is
     * embedded and stored as is, text, bytes, a stream or a file is read as text, and a {@code Collection} of
     * {@code String} or {@code TextSegment} is embedded and stored as a batch. Another body, such as a {@code Map} or a
     * POJO, fails as an {@code InvalidPayloadException}.
     * </p>
     *
     * @param  exchange  the Camel exchange containing the embedding data
     * @throws Exception if the add operation fails
     */
    @SuppressWarnings("unchecked")
    private void add(Exchange exchange) throws Exception {
        final Message in = exchange.getMessage();
        LangChain4jEmbeddingStoreConfiguration config = getEndpoint().getConfiguration();
        EmbeddingStore<TextSegment> store = config.getEmbeddingStore();

        // Check for batch embeddings header first
        List<Embedding> embeddings = in.getHeader(LangChain4jEmbeddingsHeaders.EMBEDDINGS, List.class);
        if (embeddings != null) {
            addBatch(in, store, embeddings, resolveTextSegments(in));
            return;
        }

        // Auto-embed a collection body as a batch, one entry per element (the embedding and text segment headers
        // take precedence over the body, as for a single embedding)
        if (config.getEmbeddingModel() != null && in.getHeader(LangChain4jEmbeddingsHeaders.EMBEDDING) == null
                && in.getHeader(LangChain4jEmbeddingsHeaders.TEXT_SEGMENT) == null
                && in.getBody() instanceof Collection<?> collection) {
            List<TextSegment> textSegments = toTextSegments(collection);
            List<String> callerIds = in.getHeader(LangChain4jEmbeddingStoreHeaders.EMBEDDING_IDS, List.class);
            validateCallerIds(callerIds, textSegments.size());
            List<Embedding> embedded = config.getEmbeddingModel().embedAll(textSegments).content();
            addBatch(in, store, embedded, textSegments);
            return;
        }

        // Single embedding path — use resolveEmbedding for auto-embedding support
        EmbeddingResult resolved = resolveEmbedding(exchange);

        // Check for caller-supplied ID
        String callerId = in.getHeader(LangChain4jEmbeddingStoreHeaders.EMBEDDING_ID, String.class);
        String id;

        if (callerId != null) {
            if (resolved.textSegment() != null) {
                // Use addAll with singleton lists to preserve both ID and text segment
                store.addAll(List.of(callerId), List.of(resolved.embedding()), List.of(resolved.textSegment()));
            } else {
                store.add(callerId, resolved.embedding());
            }
            id = callerId;
        } else if (resolved.textSegment() != null) {
            id = store.add(resolved.embedding(), resolved.textSegment());
        } else {
            id = store.add(resolved.embedding());
        }

        in.setBody(id);
    }

    @SuppressWarnings("unchecked")
    private static List<TextSegment> resolveTextSegments(Message in) {
        // Resolve text segments from header (set by batch embeddings producer) or body
        List<TextSegment> textSegments = in.getHeader(LangChain4jEmbeddingsHeaders.TEXT_SEGMENTS, List.class);
        if (textSegments == null) {
            Object body = in.getBody();
            if (body instanceof List && !((List<?>) body).isEmpty() && ((List<?>) body).get(0) instanceof TextSegment) {
                textSegments = (List<TextSegment>) body;
            }
        }
        return textSegments;
    }

    private static List<TextSegment> toTextSegments(Collection<?> collection) {
        if (collection.isEmpty()) {
            throw new IllegalArgumentException("ADD with auto-embedding requires a non-empty List body");
        }
        List<TextSegment> textSegments = new ArrayList<>(collection.size());
        int index = 0;
        for (Object element : collection) {
            if (element instanceof TextSegment textSegment) {
                textSegments.add(textSegment);
            } else if (element instanceof String text) {
                textSegments.add(TextSegment.from(text));
            } else {
                throw new IllegalArgumentException(
                        "ADD with auto-embedding requires a List of String or TextSegment, but the element at index "
                                                   + index + " is " + typeOf(element));
            }
            index++;
        }
        return textSegments;
    }

    @SuppressWarnings("unchecked")
    private void addBatch(
            Message in, EmbeddingStore<TextSegment> store, List<Embedding> embeddings, List<TextSegment> textSegments) {
        List<String> callerIds = in.getHeader(LangChain4jEmbeddingStoreHeaders.EMBEDDING_IDS, List.class);

        validateCallerIds(callerIds, embeddings.size());
        if (textSegments != null && textSegments.size() != embeddings.size()) {
            throw new IllegalArgumentException(
                    "TEXT_SEGMENTS size (" + textSegments.size() + ") must match EMBEDDINGS size (" + embeddings.size() + ")");
        }

        List<String> ids;
        if (callerIds != null && textSegments != null) {
            store.addAll(callerIds, embeddings, textSegments);
            ids = callerIds;
        } else if (callerIds != null) {
            // No addAll(ids, embeddings) overload in langchain4j, so loop with add(id, embedding)
            for (int i = 0; i < embeddings.size(); i++) {
                store.add(callerIds.get(i), embeddings.get(i));
            }
            ids = callerIds;
        } else if (textSegments != null) {
            ids = store.addAll(embeddings, textSegments);
        } else {
            ids = store.addAll(embeddings);
        }

        in.setBody(ids);
    }

    private static void validateCallerIds(List<String> callerIds, int expectedSize) {
        if (callerIds != null && callerIds.size() != expectedSize) {
            throw new IllegalArgumentException(
                    "EMBEDDING_IDS size (" + callerIds.size() + ") must match EMBEDDINGS size (" + expectedSize + ")");
        }
    }

    /**
     * Removes embeddings from the store. Supports multiple removal strategies:
     *
     * <ul>
     * <li><b>By filter</b>: when the {@code CamelLangchain4jEmbeddingStoreFilter} header is set, removes all embeddings
     * matching the filter via {@code removeAll(Filter)}</li>
     * <li><b>By ID list</b>: when the body is a {@code Collection<String>}, removes all specified embeddings via
     * {@code removeAll(Collection)}</li>
     * <li><b>By single ID</b>: when the body is a single {@code String}, removes that embedding via
     * {@code remove(id)}</li>
     * </ul>
     *
     * @param  exchange  the Camel exchange containing removal parameters
     * @throws Exception if the remove operation fails
     */
    @SuppressWarnings("unchecked")
    private void remove(Exchange exchange) throws Exception {
        final Message in = exchange.getMessage();
        EmbeddingStore<TextSegment> store = getEndpoint().getConfiguration().getEmbeddingStore();

        // Check for filter-based removal first
        Filter filter = filterOf(in);
        if (filter != null) {
            store.removeAll(filter);
            return;
        }

        Object body = in.getBody();

        // Batch removal by collection of IDs
        if (body instanceof Collection<?> collection) {
            if (collection.isEmpty()) {
                throw new IllegalArgumentException(
                        "REMOVE action requires a non-empty Collection<String> body for batch ID removal");
            }
            for (Object id : collection) {
                if (!(id instanceof String)) {
                    throw new IllegalArgumentException(
                            "REMOVE action requires a Collection<String> body for batch ID removal, but it contains "
                                                       + typeOf(id));
                }
            }
            store.removeAll((Collection<String>) collection);
            return;
        }

        // Single ID removal, the id is text (a String, or bytes or a stream to read as a String)
        if (body != null && !isText(body)) {
            throw new IllegalArgumentException(
                    "REMOVE action requires the ID as a String body, but the body is " + typeOf(body));
        }
        String id = in.getBody(String.class);
        if (id != null && !id.isEmpty()) {
            store.remove(id);
            return;
        }

        throw new IllegalArgumentException(
                "REMOVE action requires either: a String body (single ID), a Collection<String> body (batch IDs), "
                                           + "or a CamelLangchain4jEmbeddingStoreFilter header (filter-based removal)");
    }

    private static Filter filterOf(Message in) {
        Object value = in.getHeader(LangChain4jEmbeddingStoreHeaders.FILTER);
        if (value == null) {
            return null;
        }
        Filter filter = in.getHeader(LangChain4jEmbeddingStoreHeaders.FILTER, Filter.class);
        if (filter != null) {
            return filter;
        }
        throw new IllegalArgumentException(
                "The " + LangChain4jEmbeddingStoreHeaders.FILTER + " header is a " + value.getClass().getName()
                                           + ", but it must be a " + Filter.class.getName());
    }

    /**
     * Performs similarity search in the embedding store.
     *
     * <p>
     * Expects the following headers:
     * </p>
     * <ul>
     * <li>{@code CamelLangChain4jEmbeddingsEmbedding} - Query embedding vector (required)</li>
     * <li>{@code CamelLangchain4jEmbeddingStoreMaxResults} - Maximum results to return (optional, default: 5)</li>
     * <li>{@code CamelLangchain4jEmbeddingStoreMinScore} - Minimum similarity score threshold (optional)</li>
     * <li>{@code CamelLangchain4jEmbeddingStoreFilter} - Search filter for metadata (optional)</li>
     * </ul>
     *
     * <p>
     * Returns a List of {@link EmbeddingMatch} objects in the message body, ordered by similarity score.
     * </p>
     *
     * @param  exchange  the Camel exchange containing the search parameters
     * @throws Exception if the search operation fails
     */
    private void search(Exchange exchange) throws Exception {
        final Message in = exchange.getMessage();
        LangChain4jEmbeddingStoreConfiguration config = getEndpoint().getConfiguration();

        // Get maxResults from header, fallback to endpoint config
        Integer maxResults = in.getHeader(LangChain4jEmbeddingStoreHeaders.MAX_RESULTS, Integer.class);
        if (maxResults == null) {
            maxResults = config.getMaxResults();
        }

        if (maxResults != null && maxResults <= 0) {
            throw new IllegalArgumentException("maxResults must be greater than zero");
        }

        // Get minScore from header, fallback to endpoint config
        Double minScore = in.getHeader(LangChain4jEmbeddingStoreHeaders.MIN_SCORE, Double.class);
        if (minScore == null) {
            minScore = config.getMinScore();
        }
        if (minScore != null && !(minScore >= 0 && minScore <= 1)) {
            throw new IllegalArgumentException("minScore must be between 0 and 1");
        }

        Filter filter = filterOf(in);
        EmbeddingSearchRequest embeddingSearchRequest = EmbeddingSearchRequest.builder()
                .queryEmbedding(resolveEmbedding(exchange).embedding())
                .maxResults(maxResults)
                .minScore(minScore)
                .filter(filter)
                .build();
        List<EmbeddingMatch<TextSegment>> matches
                = config.getEmbeddingStore().search(embeddingSearchRequest).matches();

        Message out = exchange.getMessage();

        // Return text content if configured
        if (config.isReturnTextContent()) {
            List<String> texts = matches.stream()
                    .filter(m -> m.embedded() != null)
                    .map(m -> m.embedded().text())
                    .collect(Collectors.toList());
            out.setBody(texts);
        } else {
            out.setBody(matches);
        }
    }

    private EmbeddingResult resolveEmbedding(Exchange exchange) throws NoSuchHeaderException, InvalidPayloadException {
        final Message in = exchange.getMessage();
        LangChain4jEmbeddingStoreConfiguration config = getEndpoint().getConfiguration();

        Embedding embedding = in.getHeader(LangChain4jEmbeddingsHeaders.EMBEDDING, Embedding.class);
        TextSegment textSegment = in.getHeader(LangChain4jEmbeddingsHeaders.TEXT_SEGMENT, TextSegment.class);

        if (embedding == null && config.getEmbeddingModel() != null) {
            // the text segment header takes precedence over the body
            if (textSegment == null) {
                textSegment = textSegmentOf(exchange);
            }
            embedding = config.getEmbeddingModel().embed(textSegment).content();
        }

        if (embedding == null) {
            throw new NoSuchHeaderException(
                    "The embedding is a required header (or configure embeddingModel for auto-embedding)",
                    exchange,
                    LangChain4jEmbeddingsHeaders.EMBEDDING);
        }

        return new EmbeddingResult(embedding, textSegment);
    }

    /**
     * The body to auto-embed: a TextSegment as is, and text, bytes, a stream, a Reader or a file read as text. Any
     * other body, such as a Map or a POJO, fails as an InvalidPayloadException instead of being embedded as its
     * toString().
     */
    private static TextSegment textSegmentOf(Exchange exchange) throws InvalidPayloadException {
        final Message in = exchange.getMessage();
        Object body = in.getBody();
        if (body instanceof TextSegment segment) {
            return segment;
        }
        if (body instanceof Collection) {
            // ADD embeds a collection as a batch, a search takes one query
            throw new IllegalArgumentException(
                    "Auto-embedding requires one text as the body (a String or a TextSegment), but the body is "
                                               + typeOf(body));
        }
        if (body != null && !isReadableAsText(body)) {
            throw new InvalidPayloadException(
                    exchange, String.class, in,
                    "auto-embedding reads text, bytes, a stream, a Reader, a file or a TextSegment; convert the body to"
                                                + " text before the endpoint, such as with convertBodyTo(String) or a"
                                                + " marshal to JSON, or set the "
                                                + LangChain4jEmbeddingsHeaders.EMBEDDING + " header");
        }
        String text = in.getBody(String.class);
        if (text == null) {
            throw new IllegalArgumentException(
                    "Message body cannot be converted to String for auto-embedding. "
                                               + "Either set the body to a text value or provide a pre-computed embedding via the "
                                               + LangChain4jEmbeddingsHeaders.EMBEDDING + " header.");
        }
        return TextSegment.from(text);
    }

    /** A body Camel converts to its text, rather than to the toString() of an object. */
    private static boolean isReadableAsText(Object body) {
        return isText(body) || body instanceof ByteBuffer || body instanceof ByteArrayOutputStream
                || body instanceof File || body instanceof Path || body instanceof WrappedFile;
    }

    /** The id of a REMOVE: text, or bytes or a stream read as text. */
    private static boolean isText(Object body) {
        return body instanceof CharSequence || body instanceof byte[] || body instanceof InputStream
                || body instanceof Reader || body instanceof StreamCache;
    }

    private static String typeOf(Object value) {
        return value == null ? "null" : value.getClass().getName();
    }

    private record EmbeddingResult(Embedding embedding, TextSegment textSegment) {
    }
}
