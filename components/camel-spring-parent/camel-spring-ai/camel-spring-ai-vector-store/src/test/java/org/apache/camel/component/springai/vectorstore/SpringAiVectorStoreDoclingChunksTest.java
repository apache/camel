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
package org.apache.camel.component.springai.vectorstore;

import java.util.ArrayList;
import java.util.List;

import ai.docling.serve.api.chunk.response.Chunk;
import ai.docling.serve.api.chunk.response.ChunkDocumentResponse;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.DataType;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.embedding.EmbeddingResponseMetadata;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

/**
 * The RAG ingest route of the documentation: the chunks of Docling, mapped to Documents with their metadata by the
 * spring-ai-vector-store:docling-chunks transformer, then added to the vector store, but not when there are none.
 */
class SpringAiVectorStoreDoclingChunksTest extends CamelTestSupport {

    private static final Chunk INTRO = Chunk.builder()
            .filename("report.pdf").chunkIndex(0).text("Report\nIntro text")
            .heading("Report").heading("Intro").pageNumber(1).pageNumber(2)
            .build();
    private static final Chunk SCOPE = Chunk.builder()
            .filename("report.pdf").chunkIndex(1).text("Scope text")
            .heading("Scope").pageNumber(2)
            .build();

    private SimpleVectorStore vectorStore;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        // a spy, to see the calls of the component
        vectorStore = spy(SimpleVectorStore.builder(new FixedEmbeddingModel()).build());
        context.getComponent(SpringAiVectorStore.SCHEME, SpringAiVectorStoreComponent.class)
                .getConfiguration().setVectorStore(vectorStore);
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:ingest")
                        .transformDataType(new DataType("spring-ai-vector-store:docling-chunks"))
                        // a document that docling-serve converted only in part gives no chunks, and the vector
                        // store does not add an empty List
                        .filter(simple("${size()} > 0"))
                        .to("spring-ai-vector-store:docs?operation=ADD");

                from("direct:add-one")
                        .transformDataType(new DataType("spring-ai-vector-store:docling-chunks"))
                        .to("spring-ai-vector-store:docs?operation=ADD");
            }
        };
    }

    @Test
    @SuppressWarnings("unchecked")
    void theChunksAreAddedWithTheirMetadata() {
        ChunkDocumentResponse response = ChunkDocumentResponse.builder().chunk(INTRO).chunk(SCOPE).build();

        Exchange exchange = template.request("direct:ingest", e -> e.getMessage().setBody(response));

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getHeader(SpringAiVectorStoreHeaders.DOCUMENTS_ADDED)).isEqualTo(2);
        // one VectorStore.add call with the documents of all the chunks, in their order
        ArgumentCaptor<List<Document>> added = ArgumentCaptor.forClass(List.class);
        verify(vectorStore).add(added.capture());
        assertThat(added.getValue()).extracting(Document::getText).containsExactly("Report\nIntro text", "Scope text");

        // the metadata can be filtered on
        List<Document> scope = vectorStore.similaritySearch(SearchRequest.builder().query("scope").topK(10)
                .filterExpression("filename == 'report.pdf' && chunk_index == 1").build());
        assertThat(scope).extracting(Document::getText).containsExactly("Scope text");
        assertThat(scope.get(0).getMetadata())
                .containsEntry("filename", "report.pdf")
                .containsEntry("chunk_index", 1)
                .containsEntry("page_numbers", "[2]")
                .containsEntry("headings", "[\"Scope\"]");

        List<Document> intro = vectorStore.similaritySearch(SearchRequest.builder().query("intro").topK(10)
                .filterExpression("chunk_index == 0").build());
        assertThat(intro).extracting(Document::getText).containsExactly("Report\nIntro text");
        assertThat(intro.get(0).getMetadata())
                .containsEntry("page_numbers", "[1,2]")
                .containsEntry("headings", "[\"Report\",\"Intro\"]");
    }

    @Test
    void aListOfChunksIsAdded() {
        // contentInBody=true
        Exchange exchange = template.request("direct:ingest", e -> e.getMessage().setBody(List.of(INTRO, SCOPE)));

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getHeader(SpringAiVectorStoreHeaders.DOCUMENTS_ADDED)).isEqualTo(2);
    }

    @Test
    void aDocumentWithoutChunksIsNotAdded() {
        // a partial_success of docling-serve, without failOnPartialSuccess (CAMEL-28209)
        Exchange exchange = template.request("direct:ingest",
                e -> e.getMessage().setBody(ChunkDocumentResponse.builder().build()));

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getBody()).isEqualTo(List.of());
        assertThat(exchange.getMessage().getHeader(SpringAiVectorStoreHeaders.DOCUMENTS_ADDED)).isNull();
        verify(vectorStore, never()).add(anyList());
    }

    @Test
    void aChunkIsAddedAsADocument() {
        // after a split of the chunks
        Exchange exchange = template.request("direct:add-one", e -> e.getMessage().setBody(SCOPE));

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getBody()).isInstanceOf(Document.class);
        assertThat(exchange.getMessage().getHeader(SpringAiVectorStoreHeaders.DOCUMENTS_ADDED)).isEqualTo(1);
        List<Document> found = vectorStore.similaritySearch(SearchRequest.builder().query("scope").topK(10).build());
        assertThat(found).extracting(Document::getText).containsExactly("Scope text");
        assertThat(found.get(0).getMetadata()).containsEntry("chunk_index", 1);
    }

    /**
     * An embedding model that gives the same vector for every text, without a model to download.
     */
    private static final class FixedEmbeddingModel implements EmbeddingModel {

        @Override
        public EmbeddingResponse call(EmbeddingRequest request) {
            List<Embedding> embeddings = new ArrayList<>();
            for (int i = 0; i < request.getInstructions().size(); i++) {
                embeddings.add(new Embedding(vector(), i));
            }
            return new EmbeddingResponse(embeddings, new EmbeddingResponseMetadata());
        }

        @Override
        public float[] embed(Document document) {
            return vector();
        }

        @Override
        public int dimensions() {
            return 3;
        }
    }

    private static float[] vector() {
        return new float[] { 0.1f, 0.2f, 0.3f };
    }
}
