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
package org.apache.camel.component.langchain4j.ingest;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentSplitter;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.EmbeddingStoreIngestor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Splits a document, embeds the segments and writes them to the store, orchestrated by LangChain4j's own
 * {@link EmbeddingStoreIngestor} — always through its fully explicit builder, so the easy-rag module's ServiceLoader
 * defaults can never leak in. What wraps the ingestor is what it lacks: a {@link BatchingEmbeddingModel} decorator (the
 * ingestor embeds a document's full segment list in one call, which can exceed a provider's per-request limits, and its
 * result reports no segment counts), a segment transformer re-stamping the identity metadata a custom splitter might
 * drop, and the blank-document check, which answers {@code EMPTY} before the ingestor is even built.
 *
 * <p>
 * A document that arrives already split, as the segments of a structure-aware chunker, does not go through the
 * ingestor, which takes documents rather than segments and would split them again: {@link #ingestSegments} skips the
 * splitter, embeds the segments through the same batching decorator and writes them with the same single call.
 *
 * <p>
 * Deliberately naive: it writes whatever it is given and remembers nothing, so ingesting a document twice leaves two
 * copies. Keeping a store in step with a changing source — skipping unchanged documents, replacing changed ones,
 * removing deleted ones — needs a record of what was written, and that engine replaces this class.
 *
 * <p>
 * The store is written in a single call after all segments are embedded, so a mid-embedding failure writes nothing.
 * Whether that one write is atomic is the store provider's business: a store that fails half-way through it leaves the
 * written half behind, and a retried delivery then duplicates it — deduplication tracks document ids, not segments. The
 * synchronising engine, which can find and replace a document's segments by their identity metadata, is the eventual
 * answer.
 */
class IngestService {

    private static final Logger LOG = LoggerFactory.getLogger(IngestService.class);

    private final String pipeline;
    private final EmbeddingStore<TextSegment> store;
    private final EmbeddingModel model;
    private final DocumentSplitter splitter;
    private final int embeddingBatchSize;
    private final int maxDocumentSize;
    private final int minDocumentSize;

    public IngestService(String pipeline, EmbeddingStore<TextSegment> store, EmbeddingModel model,
                         int maxSegmentSize, int maxOverlapSize, int embeddingBatchSize, int maxDocumentSize,
                         int minDocumentSize) {
        this(pipeline, store, model, DocumentSplitters.recursive(maxSegmentSize, maxOverlapSize), embeddingBatchSize,
             maxDocumentSize, minDocumentSize);
    }

    public IngestService(String pipeline, EmbeddingStore<TextSegment> store, EmbeddingModel model,
                         DocumentSplitter splitter, int embeddingBatchSize, int maxDocumentSize,
                         int minDocumentSize) {
        this.pipeline = pipeline;
        this.store = store;
        this.model = model;
        this.splitter = splitter;
        this.embeddingBatchSize = embeddingBatchSize;
        this.maxDocumentSize = maxDocumentSize;
        this.minDocumentSize = minDocumentSize;
    }

    public IngestResult ingest(String documentId, String text) {
        requireDocumentId(documentId);
        // the pipeline is whole-document-in-memory by design, so the cap is the protection
        // against oversized - and, on a consumer-fed pipeline, attacker-sized - payloads. The
        // failure releases a dedup claim like any other, so a trimmed re-delivery still ingests.
        // It comes first: the producer may hand over only the start of an oversized stream, and
        // a blank start says nothing about the rest
        if (text != null && maxDocumentSize > 0 && text.length() > maxDocumentSize) {
            throw new IllegalArgumentException(
                    "Ingestion pipeline '" + pipeline + "': document '" + documentId + "' exceeds maxDocumentSize ("
                                               + text.length() + " > " + maxDocumentSize + " characters)");
        }
        if (text == null || text.isBlank()) {
            return new IngestResult(pipeline, documentId, 0, IngestResult.Outcome.EMPTY);
        }
        // a benign filter, not a guard: a too-short document answers FILTERED, which releases
        // a dedup claim like EMPTY does. Deliberately soft where the max check above throws -
        // undersized is a data decision, oversized a resource risk - so do not align the two
        if (minDocumentSize > 0 && text.length() < minDocumentSize) {
            return new IngestResult(pipeline, documentId, 0, IngestResult.Outcome.FILTERED);
        }

        Map<String, Object> identity = identity(documentId);

        // one ingestor per call: the batching decorator carries this ingestion's segment count
        BatchingEmbeddingModel batching = new BatchingEmbeddingModel(model, embeddingBatchSize);
        EmbeddingStoreIngestor.builder()
                .documentSplitter(splitter)
                .textSegmentTransformer(segment -> ensureIdentityMetadata(segment, identity))
                .embeddingModel(batching)
                .embeddingStore(store)
                .build()
                .ingest(Document.from(text, Metadata.from(identity)));

        if (batching.segmentsEmbedded() == 0) {
            // a custom splitter may produce no segments for non-blank text; nothing was
            // written, so the outcome is EMPTY - which also releases a dedup claim, keeping
            // the invariant that only a delivery that wrote segments keeps its claim
            return new IngestResult(pipeline, documentId, 0, IngestResult.Outcome.EMPTY);
        }

        LOG.debug("Ingestion pipeline '{}': wrote {} segment(s) of document '{}'", pipeline,
                batching.segmentsEmbedded(), documentId);
        return new IngestResult(pipeline, documentId, batching.segmentsEmbedded(), IngestResult.Outcome.INGESTED);
    }

    /**
     * Ingests a document that is already split: the splitter is skipped and each segment keeps its own text and
     * metadata, stamped with the identity. The checks of {@link #ingest} apply to the document as a whole, so
     * maxDocumentSize and minDocumentSize count the sum of the segment texts, and an empty list answers {@code EMPTY}.
     * The segments are embedded in batches and written with a single {@code addAll} once every batch has succeeded, so
     * a failed batch writes nothing; the write itself is no more atomic than the store makes it.
     *
     * @param segments never null, and every element a {@code TextSegment}: the producer checks them before calling
     */
    public IngestResult ingestSegments(String documentId, List<TextSegment> segments) {
        requireDocumentId(documentId);
        // a long: the texts of many segments may add up to more than an int holds
        long length = 0;
        for (TextSegment segment : segments) {
            length += segment.text().length();
        }
        if (maxDocumentSize > 0 && length > maxDocumentSize) {
            throw new IllegalArgumentException(
                    "Ingestion pipeline '" + pipeline + "': document '" + documentId + "' exceeds maxDocumentSize ("
                                               + length + " > " + maxDocumentSize + " characters, the sum of its "
                                               + segments.size() + " segments)");
        }
        if (segments.isEmpty()) {
            return new IngestResult(pipeline, documentId, 0, IngestResult.Outcome.EMPTY);
        }
        if (minDocumentSize > 0 && length < minDocumentSize) {
            return new IngestResult(pipeline, documentId, 0, IngestResult.Outcome.FILTERED);
        }

        Map<String, Object> identity = identity(documentId);
        List<TextSegment> stamped = new ArrayList<>(segments.size());
        for (TextSegment segment : segments) {
            stamped.add(stampPreSplit(segment, identity));
        }

        List<Embedding> embeddings = new BatchingEmbeddingModel(model, embeddingBatchSize).embedAll(stamped).content();
        // the ingestor leaves this to the store, but a store that pairs the two lists by index
        // without checking would write vectors under the wrong segments
        if (embeddings == null || embeddings.size() != stamped.size()) {
            throw new IllegalStateException(
                    "Ingestion pipeline '" + pipeline + "': the embedding model returned "
                                            + (embeddings == null ? 0 : embeddings.size()) + " embeddings for the "
                                            + stamped.size() + " segments of document '" + documentId + "'");
        }
        store.addAll(embeddings, stamped);

        LOG.debug("Ingestion pipeline '{}': wrote {} pre-split segment(s) of document '{}'", pipeline, stamped.size(),
                documentId);
        return new IngestResult(pipeline, documentId, stamped.size(), IngestResult.Outcome.INGESTED);
    }

    private void requireDocumentId(String documentId) {
        if (documentId == null || documentId.isBlank()) {
            throw new IllegalArgumentException("Ingestion pipeline '" + pipeline + "': documentId is required");
        }
    }

    /**
     * The document id travels with every segment: retrieval can cite it, and the engine that replaces this one needs it
     * to find a document's vectors again.
     */
    private Map<String, Object> identity(String documentId) {
        Map<String, Object> identity = new LinkedHashMap<>();
        identity.put(LangChain4jIngest.METADATA_PIPELINE, pipeline);
        identity.put(LangChain4jIngest.METADATA_DOCUMENT_ID, documentId);
        return identity;
    }

    /**
     * A segment that arrives already split keeps its metadata (a chunker's headings or page numbers, say), but the
     * component's keys are its own: the identity stamps override colliding keys, so a segment cannot carry another
     * document's identity, and {@code camel_ingest_content_type}, which marks a media placeholder, is removed, so a
     * text segment never passes for media. Always rebuilt, so the store never shares the caller's mutable Metadata.
     */
    private static TextSegment stampPreSplit(TextSegment segment, Map<String, Object> identity) {
        Map<String, Object> metadata = new LinkedHashMap<>(segment.metadata().toMap());
        metadata.remove(LangChain4jIngest.METADATA_CONTENT_TYPE);
        metadata.putAll(identity);
        return TextSegment.from(segment.text(), Metadata.from(metadata));
    }

    /**
     * Every LangChain4j-provided splitter propagates the document metadata onto its segments, but a custom
     * {@code DocumentSplitter} might not — and a segment without the identity stamps would break citation and the
     * future synchronising engine. A segment with missing or changed stamps is rebuilt; splitter-added metadata (such
     * as the segment index) is kept.
     */
    private static TextSegment ensureIdentityMetadata(TextSegment segment, Map<String, Object> identity) {
        Map<String, Object> metadata = segment.metadata().toMap();
        if (metadata.entrySet().containsAll(identity.entrySet())) {
            return segment;
        }
        Map<String, Object> merged = new LinkedHashMap<>(metadata);
        merged.putAll(identity);
        return TextSegment.from(segment.text(), Metadata.from(merged));
    }
}
