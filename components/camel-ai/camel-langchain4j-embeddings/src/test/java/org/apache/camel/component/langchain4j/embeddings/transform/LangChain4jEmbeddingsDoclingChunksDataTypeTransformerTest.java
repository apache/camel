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
package org.apache.camel.component.langchain4j.embeddings.transform;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import ai.docling.serve.api.chunk.response.Chunk;
import ai.docling.serve.api.chunk.response.ChunkDocumentResponse;
import dev.langchain4j.data.segment.TextSegment;
import org.apache.camel.Message;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.DataType;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LangChain4jEmbeddingsDoclingChunksDataTypeTransformerTest {

    private static final Chunk FIRST = Chunk.builder().filename("a.pdf").chunkIndex(0).text("first").pageNumber(1).build();
    private static final Chunk SECOND = Chunk.builder().filename("a.pdf").chunkIndex(1).text("second").heading("H").build();

    private final DefaultCamelContext context = new DefaultCamelContext();

    @AfterEach
    void stopContext() {
        context.stop();
    }

    @Test
    void aChunkDocumentResponseBecomesAListOfTextSegmentsInTheOrderOfTheChunks() throws Exception {
        Message message = transform(ChunkDocumentResponse.builder().chunk(FIRST).chunk(SECOND).build());

        assertThat(textSegments(message)).extracting(TextSegment::text).containsExactly("first", "second");
        assertThat(textSegments(message).get(0).metadata().toMap()).containsEntry("page_numbers", "[1]");
        assertThat(textSegments(message).get(1).metadata().toMap()).containsEntry("headings", "[\"H\"]");
    }

    @Test
    void aListOfChunksBecomesAListOfTextSegments() throws Exception {
        Message message = transform(List.of(SECOND, FIRST));

        assertThat(textSegments(message)).extracting(TextSegment::text).containsExactly("second", "first");
        assertThat(textSegments(message)).extracting(segment -> segment.metadata().getInteger("chunk_index"))
                .containsExactly(1, 0);
    }

    @Test
    void aChunkBecomesATextSegment() throws Exception {
        Message message = transform(SECOND);

        assertThat(message.getBody()).isInstanceOf(TextSegment.class);
        assertThat(message.getBody(TextSegment.class).text()).isEqualTo("second");
    }

    @Test
    void noChunksGiveAnEmptyList() throws Exception {
        // a document docling-serve converted only in part gives no chunks (CAMEL-28209)
        assertThat(transform(ChunkDocumentResponse.builder().build()).getBody()).isEqualTo(List.of());
        assertThat(transform(new ArrayList<>()).getBody()).isEqualTo(List.of());
    }

    @Test
    void anotherBodyFails() {
        assertThatThrownBy(() -> transform("some text"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("a List of ai.docling.serve.api.chunk.response.Chunk")
                .hasMessageEndingWith("not java.lang.String");
        assertThatThrownBy(() -> transform(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageEndingWith("not null");
    }

    @Test
    void aListWithAnotherElementFails() {
        assertThatThrownBy(() -> transform(List.of(FIRST, "second")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("A List of Docling chunks has an element of type java.lang.String at index 1");
        assertThatThrownBy(() -> transform(Arrays.asList(FIRST, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("A List of Docling chunks has an element of type null at index 1");
    }

    private Message transform(Object body) throws Exception {
        DefaultExchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody(body);
        new LangChain4jEmbeddingsDoclingChunksDataTypeTransformer()
                .transform(exchange.getMessage(), DataType.ANY, new DataType("langchain4j-embeddings:docling-chunks"));
        return exchange.getMessage();
    }

    @SuppressWarnings("unchecked")
    private static List<TextSegment> textSegments(Message message) {
        assertThat(message.getBody()).isInstanceOf(List.class);
        return message.getBody(List.class);
    }
}
