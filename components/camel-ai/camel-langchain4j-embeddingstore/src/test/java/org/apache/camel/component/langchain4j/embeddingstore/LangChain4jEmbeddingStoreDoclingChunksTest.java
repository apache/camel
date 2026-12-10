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

import java.util.Collections;
import java.util.List;

import ai.docling.serve.api.chunk.response.Chunk;
import ai.docling.serve.api.chunk.response.ChunkDocumentResponse;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.embedding.request.EmbeddingRequest;
import dev.langchain4j.model.embedding.response.EmbeddingResponse;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.filter.Filter;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.langchain4j.embeddings.LangChain4jEmbeddings;
import org.apache.camel.component.langchain4j.embeddings.LangChain4jEmbeddingsComponent;
import org.apache.camel.spi.DataType;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static dev.langchain4j.store.embedding.filter.MetadataFilterBuilder.metadataKey;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The chunks of Docling, mapped to TextSegments by the langchain4j-embeddings:docling-chunks transformer, embedded and
 * added to an embedding store with their metadata.
 */
class LangChain4jEmbeddingStoreDoclingChunksTest extends CamelTestSupport {

    private static final float[] VECTOR = { 0.1f, 0.2f, 0.3f };

    private final InMemoryEmbeddingStore<TextSegment> embeddingStore = new InMemoryEmbeddingStore<>();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getComponent(LangChain4jEmbeddings.SCHEME, LangChain4jEmbeddingsComponent.class)
                .getConfiguration().setEmbeddingModel(new FixedEmbeddingModel());
        context.getComponent(LangChain4jEmbeddingStore.SCHEME, LangChain4jEmbeddingStoreComponent.class)
                .getConfiguration().setEmbeddingStore(embeddingStore);
        return context;
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:ingest")
                        .transformDataType(new DataType("langchain4j-embeddings:docling-chunks"))
                        // a document that docling-serve converted only in part gives no chunks
                        .filter(simple("${size()} > 0"))
                        .to("langchain4j-embeddings:docling")
                        .to("langchain4j-embeddingstore:docs?action=ADD");
            }
        };
    }

    @Test
    void theChunksAreStoredWithTheirMetadata() {
        ChunkDocumentResponse response = ChunkDocumentResponse.builder()
                .chunk(Chunk.builder().filename("report.pdf").chunkIndex(0).text("Report\nIntro text")
                        .heading("Report").heading("Intro").pageNumber(1).build())
                .chunk(Chunk.builder().filename("report.pdf").chunkIndex(1).text("Scope text")
                        .heading("Scope").pageNumber(2).pageNumber(3).build())
                .build();

        Exchange exchange = template.request("direct:ingest", e -> e.getMessage().setBody(response));

        assertThat(exchange.getException()).isNull();
        List<EmbeddingMatch<TextSegment>> matches
                = search(metadataKey("filename").isEqualTo("report.pdf").and(metadataKey("chunk_index").isEqualTo(1)));
        assertThat(matches).hasSize(1);
        TextSegment scope = matches.get(0).embedded();
        assertThat(scope.text()).isEqualTo("Scope text");
        assertThat(scope.metadata().getString("page_numbers")).isEqualTo("[2,3]");
        assertThat(scope.metadata().getString("headings")).isEqualTo("[\"Scope\"]");
        assertThat(search(null)).hasSize(2);
    }

    @Test
    void aDocumentWithoutChunksStoresNothing() {
        Exchange exchange = template.request("direct:ingest",
                e -> e.getMessage().setBody(ChunkDocumentResponse.builder().build()));

        assertThat(exchange.getException()).isNull();
        assertThat(search(null)).isEmpty();
    }

    private List<EmbeddingMatch<TextSegment>> search(Filter filter) {
        return embeddingStore.search(EmbeddingSearchRequest.builder()
                .queryEmbedding(Embedding.from(VECTOR)).maxResults(10).filter(filter).build())
                .matches();
    }

    /**
     * An embedding model that gives the same vector for every text, without a model to download.
     */
    private static final class FixedEmbeddingModel implements EmbeddingModel {
        @Override
        public EmbeddingResponse embed(EmbeddingRequest request) {
            return EmbeddingResponse.builder()
                    .embeddings(Collections.nCopies(request.inputs().size(), Embedding.from(VECTOR)))
                    .build();
        }
    }
}
