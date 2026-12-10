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
package org.apache.camel.component.langchain4j.embeddings;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import ai.docling.serve.api.chunk.response.Chunk;
import ai.docling.serve.api.chunk.response.ChunkDocumentResponse;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.embedding.request.EmbeddingRequest;
import dev.langchain4j.model.embedding.response.EmbeddingResponse;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.DataType;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The chunks of Docling, embedded with their metadata: through the langchain4j-embeddings:docling-chunks transformer,
 * or as a Chunk body or a List of Chunk body, which the type converter of this component turns into TextSegments.
 */
class LangChain4jEmbeddingsDoclingChunksTest extends CamelTestSupport {

    private static final Chunk INTRO = Chunk.builder()
            .filename("report.pdf").chunkIndex(0).text("Report\nIntro text")
            .heading("Report").heading("Intro").pageNumber(1).pageNumber(2)
            .build();
    private static final Chunk SCOPE = Chunk.builder()
            .filename("report.pdf").chunkIndex(1).text("Scope text")
            .heading("Scope").pageNumber(2)
            .build();

    private static final Map<String, Object> INTRO_METADATA = Map.of(
            "filename", "report.pdf", "chunk_index", 0, "page_numbers", "[1,2]", "headings", "[\"Report\",\"Intro\"]");
    private static final Map<String, Object> SCOPE_METADATA = Map.of(
            "filename", "report.pdf", "chunk_index", 1, "page_numbers", "[2]", "headings", "[\"Scope\"]");

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getComponent(LangChain4jEmbeddings.SCHEME, LangChain4jEmbeddingsComponent.class)
                .getConfiguration().setEmbeddingModel(new FixedEmbeddingModel());
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:embed-chunks")
                        .transformDataType(new DataType("langchain4j-embeddings:docling-chunks"))
                        .to("langchain4j-embeddings:docling");
            }
        };
    }

    @Test
    @SuppressWarnings("unchecked")
    void theChunksOfAChunkDocumentResponseAreEmbeddedWithTheirMetadata() {
        ChunkDocumentResponse response = ChunkDocumentResponse.builder().chunk(INTRO).chunk(SCOPE).build();

        Exchange exchange = template.request("direct:embed-chunks", e -> e.getMessage().setBody(response));

        assertThat(exchange.getException()).isNull();
        // the transformer leaves the List of TextSegment as the body, which the producer keeps
        assertThat(exchange.getMessage().getBody(List.class)).hasSize(2).allMatch(TextSegment.class::isInstance);
        List<TextSegment> segments = exchange.getMessage().getHeader(LangChain4jEmbeddingsHeaders.TEXT_SEGMENTS, List.class);
        assertThat(segments).extracting(TextSegment::text).containsExactly("Report\nIntro text", "Scope text");
        assertThat(segments.get(0).metadata().toMap()).isEqualTo(INTRO_METADATA);
        assertThat(segments.get(1).metadata().toMap()).isEqualTo(SCOPE_METADATA);
        assertThat(exchange.getMessage().getHeader(LangChain4jEmbeddingsHeaders.EMBEDDINGS, List.class)).hasSize(2);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aListOfChunksIsEmbeddedWithTheirMetadataWithoutTheTransformer() {
        // contentInBody=true gives a List of Chunk, whose elements the producer converts one by one
        Exchange exchange = template.request("langchain4j-embeddings:docling",
                e -> e.getMessage().setBody(List.of(INTRO, SCOPE)));

        assertThat(exchange.getException()).isNull();
        List<TextSegment> segments = exchange.getMessage().getHeader(LangChain4jEmbeddingsHeaders.TEXT_SEGMENTS, List.class);
        assertThat(segments).extracting(TextSegment::text).containsExactly("Report\nIntro text", "Scope text");
        assertThat(segments.get(0).metadata().toMap()).isEqualTo(INTRO_METADATA);
        assertThat(segments.get(1).metadata().toMap()).isEqualTo(SCOPE_METADATA);
    }

    @Test
    void aChunkIsEmbeddedWithItsMetadata() {
        // after a split of the chunks
        Exchange exchange = template.request("langchain4j-embeddings:docling", e -> e.getMessage().setBody(SCOPE));

        assertThat(exchange.getException()).isNull();
        TextSegment segment = exchange.getMessage().getHeader(LangChain4jEmbeddingsHeaders.TEXT_SEGMENT, TextSegment.class);
        assertThat(segment.text()).isEqualTo("Scope text");
        assertThat(segment.metadata().toMap()).isEqualTo(SCOPE_METADATA);
        assertThat(exchange.getMessage().getHeader(LangChain4jEmbeddingsHeaders.VECTOR, float[].class))
                .containsExactly(0.1f, 0.2f);
    }

    @Test
    void aChunkWithoutTextFails() {
        Chunk blank = Chunk.builder().filename("report.pdf").chunkIndex(2).text(" ").build();

        Exchange exchange = template.request("langchain4j-embeddings:docling", e -> e.getMessage().setBody(blank));

        // the converter fails on it, and the toString() of the chunk is not embedded instead
        assertThat(exchange.getException()).isInstanceOf(InvalidPayloadException.class);
        assertThat(exchange.getMessage().getHeaders()).doesNotContainKeys(
                LangChain4jEmbeddingsHeaders.EMBEDDING, LangChain4jEmbeddingsHeaders.TEXT_SEGMENT);
    }

    /**
     * An embedding model that gives the same vector for every text, without a model to download.
     */
    private static final class FixedEmbeddingModel implements EmbeddingModel {
        @Override
        public EmbeddingResponse embed(EmbeddingRequest request) {
            return EmbeddingResponse.builder()
                    .embeddings(Collections.nCopies(request.inputs().size(), Embedding.from(new float[] { 0.1f, 0.2f })))
                    .build();
        }
    }
}
