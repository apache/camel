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
package org.apache.camel.component.springai.vectorstore.transform;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import ai.docling.serve.api.chunk.response.Chunk;
import ai.docling.serve.api.chunk.response.ChunkDocumentResponse;
import org.apache.camel.Message;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.DataType;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SpringAiVectorStoreDoclingChunksDataTypeTransformerTest {

    private static final Chunk FIRST = Chunk.builder().filename("a.pdf").chunkIndex(0).text("first").pageNumber(1).build();
    private static final Chunk SECOND = Chunk.builder().filename("a.pdf").chunkIndex(1).text("second").heading("H").build();

    private final DefaultCamelContext context = new DefaultCamelContext();

    @AfterEach
    void stopContext() {
        context.stop();
    }

    @Test
    void aChunkDocumentResponseBecomesAListOfDocumentsInTheOrderOfTheChunks() throws Exception {
        Message message = transform(ChunkDocumentResponse.builder().chunk(FIRST).chunk(SECOND).build());

        assertThat(documents(message)).extracting(Document::getText).containsExactly("first", "second");
        assertThat(documents(message).get(0).getMetadata()).containsEntry("page_numbers", "[1]");
        assertThat(documents(message).get(1).getMetadata()).containsEntry("headings", "[\"H\"]");
    }

    @Test
    void aListOfChunksBecomesAListOfDocuments() throws Exception {
        Message message = transform(List.of(SECOND, FIRST));

        assertThat(documents(message)).extracting(Document::getText).containsExactly("second", "first");
        assertThat(documents(message)).extracting(document -> document.getMetadata().get("chunk_index"))
                .containsExactly(1, 0);
    }

    @Test
    void aChunkBecomesADocument() throws Exception {
        Message message = transform(SECOND);

        assertThat(message.getBody()).isInstanceOf(Document.class);
        assertThat(message.getBody(Document.class).getText()).isEqualTo("second");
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
        assertThatThrownBy(() -> transform(List.of(FIRST, new Document("second"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith(
                        "A List of Docling chunks has an element of type org.springframework.ai.document.Document at index 1");
        assertThatThrownBy(() -> transform(Arrays.asList(FIRST, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("A List of Docling chunks has an element of type null at index 1");
    }

    private Message transform(Object body) throws Exception {
        DefaultExchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody(body);
        new SpringAiVectorStoreDoclingChunksDataTypeTransformer()
                .transform(exchange.getMessage(), DataType.ANY, new DataType("spring-ai-vector-store:docling-chunks"));
        return exchange.getMessage();
    }

    @SuppressWarnings("unchecked")
    private static List<Document> documents(Message message) {
        assertThat(message.getBody()).isInstanceOf(List.class);
        return message.getBody(List.class);
    }
}
