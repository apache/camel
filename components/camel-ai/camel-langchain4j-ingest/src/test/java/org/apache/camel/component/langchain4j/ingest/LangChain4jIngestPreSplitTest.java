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

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentSplitter;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.output.Response;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Predicate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A {@code List<TextSegment>} body in text mode: one document that is already split, written with its segment
 * boundaries and metadata, under the identity and through the filters, size checks and claim of a text body.
 */
class LangChain4jIngestPreSplitTest extends CamelTestSupport {

    @BindToRegistry("store")
    private final RecordingStore store = new RecordingStore();

    @BindToRegistry("model")
    private final DeterministicEmbeddingModel model = new DeterministicEmbeddingModel(16);

    @BindToRegistry("register")
    private final MemoryIdempotentRepository register = new MemoryIdempotentRepository();

    /** A pre-split document must never reach the splitter. */
    @BindToRegistry("failingSplitter")
    private final DocumentSplitter failingSplitter = document -> {
        throw new IllegalStateException("the splitter ran for a List body");
    };

    /** Rejects a document with a segment marked as a draft; sees the List itself. */
    @BindToRegistry("noDrafts")
    private final Predicate noDrafts = exchange -> {
        List<?> segments = exchange.getMessage().getBody(List.class);
        return segments.stream()
                .noneMatch(segment -> "draft".equals(((TextSegment) segment).metadata().getString("status")));
    };

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // segments longer than maxSegmentSize prove that nothing is split again
                from("direct:ingest")
                        .to("langchain4j-ingest:presplit?maxSegmentSize=30&maxOverlapSize=0&embeddingBatchSize=2"
                            + "&idempotentRepository=#bean:register");
                from("direct:custom-splitter")
                        .to("langchain4j-ingest:custom?documentSplitter=#bean:failingSplitter");
                from("direct:capped")
                        .to("langchain4j-ingest:capped?maxDocumentSize=20");
                from("direct:min")
                        .to("langchain4j-ingest:min?minDocumentSize=25&idempotentRepository=#bean:register");
                from("direct:globs")
                        .to("langchain4j-ingest:globs?includeId=docs/**&idempotentRepository=#bean:register");
                from("direct:predicate")
                        .to("langchain4j-ingest:predicate?documentFilter=#bean:noDrafts"
                            + "&idempotentRepository=#bean:register");
            }
        };
    }

    @Test
    void segmentsAreWrittenAsTheyAreWithTheirMetadata() {
        List<TextSegment> segments = List.of(
                TextSegment.from("Chapter one: the camel crosses the desert at dawn.",
                        new Metadata().put("heading", "Chapter one").put("page", 1)),
                TextSegment.from("Chapter two: the caravan reaches the oasis by nightfall.",
                        new Metadata().put("heading", "Chapter two").put("page", 2)),
                TextSegment.from("Epilogue."));

        IngestResult result = ingest("direct:ingest", "manual.md", segments);

        assertThat(result).isEqualTo(new IngestResult("presplit", "manual.md", 3, IngestResult.Outcome.INGESTED));
        // one write, of the segments in their order, none split again against maxSegmentSize=30
        assertThat(store.writes).hasSize(1);
        List<TextSegment> written = store.writes.get(0);
        assertThat(written).extracting(TextSegment::text).containsExactly(
                "Chapter one: the camel crosses the desert at dawn.",
                "Chapter two: the caravan reaches the oasis by nightfall.",
                "Epilogue.");
        assertThat(written).allSatisfy(segment -> {
            assertThat(segment.metadata().getString(LangChain4jIngest.METADATA_PIPELINE)).isEqualTo("presplit");
            assertThat(segment.metadata().getString(LangChain4jIngest.METADATA_DOCUMENT_ID)).isEqualTo("manual.md");
        });
        assertThat(written.get(0).metadata().getString("heading")).isEqualTo("Chapter one");
        assertThat(written.get(0).metadata().getInteger("page")).isEqualTo(1);
        assertThat(written.get(1).metadata().getString("heading")).isEqualTo("Chapter two");
        assertThat(written.get(1).metadata().getInteger("page")).isEqualTo(2);
        assertThat(written.get(2).metadata().toMap()).containsOnlyKeys(
                LangChain4jIngest.METADATA_PIPELINE, LangChain4jIngest.METADATA_DOCUMENT_ID);
        // embeddingBatchSize=2: three segments, two requests
        assertThat(model.embedAllCalls()).isEqualTo(2);
    }

    @Test
    void identityComesFromTheExchangeAndOverridesTheSegmentKeys() {
        TextSegment forged = TextSegment.from("A segment carrying another document's identity.", new Metadata()
                .put(LangChain4jIngest.METADATA_DOCUMENT_ID, "forged.md")
                .put(LangChain4jIngest.METADATA_PIPELINE, "other-pipeline")
                .put(LangChain4jIngest.METADATA_CONTENT_TYPE, "image/png")
                .put("heading", "kept"));

        // the segment metadata is no source of identity: without the header or the property, no id
        assertThatThrownBy(() -> template.requestBody("direct:ingest", List.of(forged)))
                .isInstanceOf(CamelExecutionException.class)
                .hasStackTraceContaining("no document id");

        // the property wins over the header, as for any body
        IngestResult result = template.request("direct:ingest", exchange -> {
            exchange.setProperty(LangChain4jIngest.DOCUMENT_ID_PROPERTY, "real.md");
            exchange.getIn().setHeader(LangChain4jIngestHeaders.DOCUMENT_ID, "header.md");
            exchange.getIn().setBody(List.of(forged));
        }).getMessage().getBody(IngestResult.class);

        assertThat(result.documentId()).isEqualTo("real.md");
        assertThat(result.outcome()).isEqualTo(IngestResult.Outcome.INGESTED);
        Metadata written = store.writes.get(0).get(0).metadata();
        assertThat(written.getString(LangChain4jIngest.METADATA_DOCUMENT_ID)).isEqualTo("real.md");
        assertThat(written.getString(LangChain4jIngest.METADATA_PIPELINE)).isEqualTo("presplit");
        // a text segment never passes for a media placeholder
        assertThat(written.containsKey(LangChain4jIngest.METADATA_CONTENT_TYPE)).isFalse();
        assertThat(written.getString("heading")).isEqualTo("kept");
        // the caller's segment is left as it was
        assertThat(forged.metadata().getString(LangChain4jIngest.METADATA_DOCUMENT_ID)).isEqualTo("forged.md");
        assertThat(forged.metadata().getString(LangChain4jIngest.METADATA_CONTENT_TYPE)).isEqualTo("image/png");
    }

    @Test
    void segmentWithTheRightIdentityIsCopiedAsWell() {
        // nothing to correct, yet the written segment must not share the caller's mutable Metadata
        Metadata metadata = new Metadata()
                .put(LangChain4jIngest.METADATA_PIPELINE, "presplit")
                .put(LangChain4jIngest.METADATA_DOCUMENT_ID, "canonical.md")
                .put("heading", "original");
        TextSegment canonical = TextSegment.from("A segment already carrying its own identity.", metadata);

        IngestResult result = ingest("direct:ingest", "canonical.md", List.of(canonical));
        metadata.put("heading", "changed by the caller afterwards");

        assertThat(result.outcome()).isEqualTo(IngestResult.Outcome.INGESTED);
        TextSegment written = store.writes.get(0).get(0);
        assertThat(written).isNotSameAs(canonical);
        assertThat(written.metadata().getString("heading")).isEqualTo("original");
    }

    @Test
    void theSplitterDoesNotRun() {
        IngestResult result = ingest("direct:custom-splitter", "doc-custom",
                List.of(TextSegment.from("alpha"), TextSegment.from("beta")));

        assertThat(result.outcome()).isEqualTo(IngestResult.Outcome.INGESTED);
        assertThat(result.segmentsWritten()).isEqualTo(2);
        assertThat(store.writes.get(0)).extracting(TextSegment::text).containsExactly("alpha", "beta");
    }

    @Test
    void segmentsAreWrittenOnlyOnceEveryBatchIsEmbedded() {
        List<TextSegment> poisoned = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            poisoned.add(TextSegment.from(i == 3 ? "segment " + DeterministicEmbeddingModel.POISON : "segment " + i));
        }

        // the first batch embeds, the second fails: nothing is written and the claim is released
        assertThatThrownBy(() -> ingest("direct:ingest", "doc-poisoned", poisoned))
                .isInstanceOf(CamelExecutionException.class)
                .hasStackTraceContaining(DeterministicEmbeddingModel.POISON);
        assertThat(model.embedAllCalls()).isEqualTo(2);
        assertThat(store.writes).isEmpty();
        assertThat(register.contains("doc-poisoned")).isFalse();

        poisoned.set(3, TextSegment.from("segment 3"));
        IngestResult retried = ingest("direct:ingest", "doc-poisoned", poisoned);

        assertThat(retried.outcome()).isEqualTo(IngestResult.Outcome.INGESTED);
        assertThat(retried.segmentsWritten()).isEqualTo(5);
        // embeddingBatchSize=2: five segments, three requests, then one write
        assertThat(model.embedAllCalls() - 2).isEqualTo(3);
        assertThat(store.writes).hasSize(1);
        assertThat(store.writes.get(0)).hasSize(5);
    }

    @Test
    void embeddingCountMismatchFailsBeforeTheWrite() throws Exception {
        // a model that returns one embedding fewer than it is asked for; bound after the start, as
        // the other endpoints autowire the single model of the registry
        // a model whose first batch is answered one embedding short and the second one too many:
        // the total matches, the pairing would not. Bound after the start, as the other endpoints
        // autowire the single model of the registry
        AtomicInteger calls = new AtomicInteger();
        context.getRegistry().bind("skewedModel", new DeterministicEmbeddingModel(16) {
            @Override
            public Response<List<Embedding>> embedAll(List<TextSegment> segments) {
                List<Embedding> embeddings = new ArrayList<>(super.embedAll(segments).content());
                if (calls.incrementAndGet() == 1) {
                    embeddings.remove(0);
                } else {
                    embeddings.add(embeddings.get(0));
                }
                return Response.from(embeddings);
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:skewed-model")
                        .to("langchain4j-ingest:skewed-model?embeddingModel=#bean:skewedModel&embeddingBatchSize=2"
                            + "&idempotentRepository=#bean:register");
            }
        });

        assertThatThrownBy(() -> ingest("direct:skewed-model", "doc-skewed", List.of(TextSegment.from("alpha"),
                TextSegment.from("beta"), TextSegment.from("gamma"), TextSegment.from("delta"))))
                .isInstanceOf(CamelExecutionException.class)
                .hasStackTraceContaining("returned 1 embeddings for a batch of 2 segments of document 'doc-skewed'");
        assertThat(store.writes).isEmpty();
        assertThat(register.contains("doc-skewed")).isFalse();
    }

    @Test
    void elementThatIsNotATextSegmentFailsNamingItsIndex() {
        TextSegment segment = TextSegment.from("a valid segment");
        Object[][] cases = {
                { List.of(segment, "plain text", segment), "element 1 is a java.lang.String" },
                { Arrays.asList(segment, segment, null), "element 2 is null" },
                { List.of(Document.from("a document")), "element 0 is a " + Document.from("x").getClass().getName() },
        };
        for (Object[] invalid : cases) {
            assertThatThrownBy(() -> ingest("direct:ingest", "doc-invalid", invalid[0]))
                    .isInstanceOf(CamelExecutionException.class)
                    .hasCauseInstanceOf(InvalidPayloadException.class)
                    .hasStackTraceContaining((String) invalid[1])
                    .hasStackTraceContaining("not a TextSegment");
        }
        // validated before anything is embedded, and the claim is released
        assertThat(model.embedAllCalls()).isZero();
        assertThat(store.writes).isEmpty();
        assertThat(register.contains("doc-invalid")).isFalse();
    }

    @Test
    void listOfStringsIsRejectedWithTheWayOut() {
        assertThatThrownBy(() -> ingest("direct:ingest", "doc-strings", List.of("first part", "second part")))
                .isInstanceOf(CamelExecutionException.class)
                .hasCauseInstanceOf(InvalidPayloadException.class)
                .hasStackTraceContaining("element 0 is a java.lang.String")
                .hasStackTraceContaining("TextSegment.from(text, metadata)");
        assertThat(store.writes).isEmpty();
    }

    @Test
    void emptyListAnswersEmptyAndReleasesTheClaim() {
        IngestResult empty = ingest("direct:ingest", "doc-empty", List.of());

        assertThat(empty).isEqualTo(new IngestResult("presplit", "doc-empty", 0, IngestResult.Outcome.EMPTY));
        assertThat(store.writes).isEmpty();
        assertThat(register.contains("doc-empty")).isFalse();

        IngestResult populated = ingest("direct:ingest", "doc-empty", List.of(TextSegment.from("arrived later")));
        assertThat(populated.outcome()).isEqualTo(IngestResult.Outcome.INGESTED);
    }

    @Test
    void duplicateIdIsSkipped() {
        IngestResult first = ingest("direct:ingest", "doc-dup", List.of(TextSegment.from("the original")));
        IngestResult second = ingest("direct:ingest", "doc-dup", List.of(TextSegment.from("an update")));

        assertThat(first.outcome()).isEqualTo(IngestResult.Outcome.INGESTED);
        assertThat(second.outcome()).isEqualTo(IngestResult.Outcome.SKIPPED);
        assertThat(store.writes).hasSize(1);
    }

    @Test
    void sizeLimitCountsTheSumOfTheSegmentTexts() {
        // 12 + 10 characters: each segment is under the cap of 20, the document is not
        assertThatThrownBy(() -> ingest("direct:capped", "doc-over",
                List.of(TextSegment.from("twelve chars"), TextSegment.from("ten chars!"))))
                .isInstanceOf(CamelExecutionException.class)
                .hasStackTraceContaining("document 'doc-over' exceeds maxDocumentSize (22 > 20 characters");
        assertThat(model.embedAllCalls()).isZero();
        assertThat(store.writes).isEmpty();

        IngestResult atCap = ingest("direct:capped", "doc-at-cap",
                List.of(TextSegment.from("twelve chars"), TextSegment.from("8 chars!")));
        assertThat(atCap.outcome()).isEqualTo(IngestResult.Outcome.INGESTED);
    }

    @Test
    void capIsTheOneTakenAtStart() {
        // the service checks the cap taken when the producer started, so the List must be read
        // against that same cap: one changed on the endpoint afterwards must not cut the document
        // short of a segment and still answer INGESTED
        context.getEndpoints().stream()
                .filter(LangChain4jIngestEndpoint.class::isInstance)
                .map(LangChain4jIngestEndpoint.class::cast)
                .filter(endpoint -> "presplit".equals(endpoint.getPipelineName()))
                .forEach(endpoint -> endpoint.getConfiguration().setMaxDocumentSize(10));

        IngestResult result = ingest("direct:ingest", "doc-late-cap",
                List.of(TextSegment.from("six ch"), TextSegment.from("six ch"), TextSegment.from("six ch")));

        assertThat(result.outcome()).isEqualTo(IngestResult.Outcome.INGESTED);
        assertThat(result.segmentsWritten()).isEqualTo(3);
        assertThat(store.writes.get(0)).hasSize(3);
    }

    @Test
    void oversizedListIsLookedAtOnlyUpToTheCap() {
        // a list of two billion segments is refused at the third, which crosses the cap: nothing
        // is copied, sized or checked past it
        AtomicInteger handedOut = new AtomicInteger();
        assertThatThrownBy(() -> ingest("direct:capped", "doc-huge", huge(TextSegment.from("ten chars!"), handedOut)))
                .isInstanceOf(CamelExecutionException.class)
                .hasStackTraceContaining("exceeds maxDocumentSize (30 > 20 characters)");
        assertThat(handedOut.get()).isEqualTo(3);

        // an element past the crossing one is not reached either: the document is refused for its size
        assertThatThrownBy(() -> ingest("direct:capped", "doc-over-then-invalid",
                Arrays.asList(TextSegment.from("twelve chars"), TextSegment.from("ten chars!"), "not a segment")))
                .isInstanceOf(CamelExecutionException.class)
                .hasStackTraceContaining("exceeds maxDocumentSize (22 > 20 characters)");

        // without a cap, nothing is reserved from the size of the list before its first element is checked
        handedOut.set(0);
        assertThatThrownBy(() -> ingest("direct:ingest", "doc-huge-invalid", huge("not a segment", handedOut)))
                .isInstanceOf(CamelExecutionException.class)
                .hasStackTraceContaining("element 0 is a java.lang.String");
        assertThat(handedOut.get()).isEqualTo(1);
        assertThat(model.embedAllCalls()).isZero();
        assertThat(store.writes).isEmpty();
    }

    /** A list of Integer.MAX_VALUE times the same element, counting the elements it hands out. */
    private static List<Object> huge(Object element, AtomicInteger handedOut) {
        return new AbstractList<>() {
            @Override
            public Object get(int index) {
                handedOut.incrementAndGet();
                return element;
            }

            @Override
            public int size() {
                return Integer.MAX_VALUE;
            }

            @Override
            public String toString() {
                return "a list of " + size() + " times " + element;
            }
        };
    }

    @Test
    void minDocumentSizeCountsTheSumAndReleasesTheClaim() {
        IngestResult tooShort = ingest("direct:min", "doc-min", List.of(TextSegment.from("short"),
                TextSegment.from("texts")));
        assertThat(tooShort.outcome()).isEqualTo(IngestResult.Outcome.FILTERED);
        assertThat(register.contains("doc-min")).isFalse();

        // the empty check outranks minDocumentSize, as the blank check does for text
        IngestResult empty = ingest("direct:min", "doc-min", List.of());
        assertThat(empty.outcome()).isEqualTo(IngestResult.Outcome.EMPTY);

        IngestResult enough = ingest("direct:min", "doc-min", List.of(TextSegment.from("long enough to carry"),
                TextSegment.from(" retrievable content")));
        assertThat(enough.outcome()).isEqualTo(IngestResult.Outcome.INGESTED);
    }

    @Test
    void idPatternsActBeforeTheClaimAndTheElementCheck() {
        // already claimed: a claim taken before the id patterns would answer SKIPPED
        register.add("notes/todo.md");

        // a rejected id is answered FILTERED before its body is looked at, even an invalid one
        IngestResult filtered = ingest("direct:globs", "notes/todo.md", List.of("not a segment"));

        assertThat(filtered.outcome()).isEqualTo(IngestResult.Outcome.FILTERED);
        // and the existing claim is left alone, not released as a filtered claim would be
        assertThat(register.contains("notes/todo.md")).isTrue();

        IngestResult accepted = ingest("direct:globs", "docs/guide.md", List.of(TextSegment.from("the guide")));
        assertThat(accepted.outcome()).isEqualTo(IngestResult.Outcome.INGESTED);
    }

    @Test
    void documentFilterSeesTheListAndReleasesTheClaim() {
        // the element after the draft is invalid: the predicate stops at the draft and runs before
        // the elements are checked, so the document is FILTERED rather than failed
        List<Object> withDraft = List.of(TextSegment.from("released text"),
                TextSegment.from("work in progress", Metadata.from("status", "draft")), "not a segment");

        IngestResult rejected = ingest("direct:predicate", "doc-draft", withDraft);
        assertThat(rejected.outcome()).isEqualTo(IngestResult.Outcome.FILTERED);
        assertThat(register.contains("doc-draft")).isFalse();
        assertThat(store.writes).isEmpty();

        IngestResult accepted = ingest("direct:predicate", "doc-draft", List.of(TextSegment.from("released text")));
        assertThat(accepted.outcome()).isEqualTo(IngestResult.Outcome.INGESTED);
    }

    private IngestResult ingest(String uri, String documentId, Object body) {
        return template.requestBodyAndHeader(uri, body, LangChain4jIngestHeaders.DOCUMENT_ID, documentId,
                IngestResult.class);
    }

    /** Records each write, so a test can tell one write of a whole document from none. */
    static final class RecordingStore extends InMemoryEmbeddingStore<TextSegment> {

        final List<List<TextSegment>> writes = new CopyOnWriteArrayList<>();

        @Override
        public void addAll(List<String> ids, List<Embedding> embeddings, List<TextSegment> embedded) {
            writes.add(List.copyOf(embedded));
            super.addAll(ids, embeddings, embedded);
        }
    }
}
