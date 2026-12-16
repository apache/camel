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
package org.apache.camel.component.docling.transform;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

import ai.docling.serve.api.chunk.response.Chunk;
import ai.docling.serve.api.chunk.response.ChunkDocumentResponse;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.docling.DoclingHeaders;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.DataType;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CAMEL-28416: the docling:chunk-texts transformer gives the texts of the chunks, to embed in one call, and their
 * metadata as JSON objects with the keys and types of the langchain4j-embeddings:docling-chunks transformer.
 */
class DoclingChunkTextsDataTypeTransformerTest {

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private static final Chunk FIRST = Chunk.builder()
            .filename("report.pdf").chunkIndex(0).text("Report\nfirst").pageNumber(1).pageNumber(2)
            .heading("Report").heading("Intro").build();
    private static final Chunk SECOND = Chunk.builder()
            .filename("report.pdf").chunkIndex(1).text("second").pageNumber(2).build();

    private final DefaultCamelContext context = new DefaultCamelContext();

    @AfterEach
    void stopContext() {
        context.stop();
    }

    @Test
    void aChunkDocumentResponseBecomesTheTextsAndTheMetadataInTheOrderOfTheChunks() throws Exception {
        Message message = transform(ChunkDocumentResponse.builder().chunk(FIRST).chunk(SECOND).build());

        assertThat(texts(message)).containsExactly("Report\nfirst", "second");
        assertThat(metadatas(message)).containsExactly(
                "{\"filename\":\"report.pdf\",\"chunk_index\":0,\"page_numbers\":\"[1,2]\","
                                                       + "\"headings\":\"[\\\"Report\\\",\\\"Intro\\\"]\"}",
                "{\"filename\":\"report.pdf\",\"chunk_index\":1,\"page_numbers\":\"[2]\"}");
    }

    @Test
    void theMetadataHasTheKeysAndTypesOfTheLangChain4jTransformer() throws Exception {
        Map<String, Object> metadata = parse(metadatas(transform(List.of(FIRST))).get(0));

        assertThat(metadata).containsOnlyKeys("filename", "chunk_index", "page_numbers", "headings");
        assertThat(metadata.get("filename")).isEqualTo("report.pdf");
        assertThat(metadata.get("chunk_index")).isEqualTo(0);
        // the page numbers and the headings are JSON arrays written as strings, as in a TextSegment
        assertThat(metadata.get("page_numbers")).isEqualTo("[1,2]");
        assertThat(JSON.readValue((String) metadata.get("page_numbers"), List.class)).containsExactly(1, 2);
        assertThat(JSON.readValue((String) metadata.get("headings"), List.class)).containsExactly("Report", "Intro");
    }

    @Test
    void aListOfChunksKeepsItsOrder() throws Exception {
        Message message = transform(new LinkedList<>(List.of(SECOND, FIRST)));

        assertThat(texts(message)).containsExactly("second", "Report\nfirst");
        assertThat(metadatas(message)).extracting(json -> parse(json).get("chunk_index")).containsExactly(1, 0);
    }

    @Test
    void aChunkBecomesAListOfOneText() throws Exception {
        Message message = transform(SECOND);

        assertThat(texts(message)).containsExactly("second");
        assertThat(metadatas(message)).hasSize(1);
        assertThat(parse(metadatas(message).get(0))).containsEntry("chunk_index", 1);
    }

    @Test
    void noChunksGiveEmptyLists() throws Exception {
        // a document docling-serve converted only in part gives no chunks
        Message ofResponse = transform(ChunkDocumentResponse.builder().build());
        assertThat(texts(ofResponse)).isEmpty();
        assertThat(metadatas(ofResponse)).isEmpty();

        Message ofList = transform(new ArrayList<>());
        assertThat(texts(ofList)).isEmpty();
        assertThat(metadatas(ofList)).isEmpty();
    }

    @Test
    void theAbsentValuesAreLeftOut() throws Exception {
        Chunk withoutAnything = Chunk.builder().chunkIndex(3).text("text").build();
        Chunk withEmptyFilename = Chunk.builder().filename("").chunkIndex(4).text("text").build();

        assertThat(metadatas(transform(List.of(withoutAnything, withEmptyFilename))))
                .containsExactly("{\"chunk_index\":3}", "{\"chunk_index\":4}");
    }

    @Test
    void theMetadataIsValidJsonWhateverTheText() throws Exception {
        String filename = "dir\\\"quoted\" name\t\u0001é中.pdf";
        Chunk chunk = Chunk.builder()
                .filename(filename).chunkIndex(7).text("text")
                .heading("A \"quoted\" \\ heading\nwith a line break\u001f").heading(null).heading("名前 é")
                // the headings are written as a string, so the escape of a NUL character is text for PostgreSQL jsonb
                .heading("nul\u0000inside")
                .pageNumber(3)
                .build();

        Map<String, Object> metadata = parse(metadatas(transform(chunk)).get(0));

        assertThat(metadata.get("filename")).isEqualTo(filename);
        assertThat(metadata.get("chunk_index")).isEqualTo(7);
        assertThat(JSON.readValue((String) metadata.get("headings"), List.class)).containsExactly(
                "A \"quoted\" \\ heading\nwith a line break\u001f", null, "名前 é", "nul\u0000inside");
        // no raw control character, which JSON does not allow unescaped
        assertThat(metadatas(transform(chunk)).get(0)).doesNotContainPattern("[\\u0000-\\u001f]");
    }

    @Test
    void aFilenameWithANulCharacterFails() {
        // JSON writes it as an escape that PostgreSQL jsonb rejects
        Chunk chunk = Chunk.builder().filename("a\u0000.pdf").chunkIndex(2).text("text").build();

        assertThatThrownBy(() -> transform(chunk))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The filename of the Docling chunk with chunk_index 2 has a NUL character (U+0000), which"
                            + " PostgreSQL jsonb cannot store");
    }

    @Test
    void aChunkWithoutTextFails() {
        Chunk withoutText = Chunk.builder().filename("report.pdf").chunkIndex(5).build();
        Chunk blank = Chunk.builder().chunkIndex(6).text(" \n").build();

        assertThatThrownBy(() -> transform(List.of(FIRST, withoutText)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The Docling chunk with chunk_index 5 of report.pdf has no text");
        assertThatThrownBy(() -> transform(blank))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The Docling chunk with chunk_index 6 has no text");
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

    @Test
    void aRouteFindsTheTransformerByItsName() throws Exception {
        try (CamelContext camel = new DefaultCamelContext()) {
            camel.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:chunks").transformDataType(new DataType("docling:chunk-texts"));
                }
            });
            camel.start();

            Exchange result = camel.createProducerTemplate().request("direct:chunks",
                    e -> e.getMessage().setBody(List.of(FIRST, SECOND)));

            assertThat(result.getException()).isNull();
            assertThat(texts(result.getMessage())).containsExactly("Report\nfirst", "second");
            assertThat(metadatas(result.getMessage())).hasSize(2);
        }
    }

    private Message transform(Object body) throws Exception {
        DefaultExchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody(body);
        new DoclingChunkTextsDataTypeTransformer()
                .transform(exchange.getMessage(), DataType.ANY, new DataType("docling:chunk-texts"));
        return exchange.getMessage();
    }

    @SuppressWarnings("unchecked")
    private static List<String> texts(Message message) {
        assertThat(message.getBody()).isInstanceOf(List.class);
        return message.getBody(List.class);
    }

    @SuppressWarnings("unchecked")
    private static List<String> metadatas(Message message) {
        Object header = message.getHeader(DoclingHeaders.CHUNK_METADATAS);
        assertThat(header).isInstanceOf(List.class);
        return (List<String>) header;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parse(String json) {
        return JSON.readValue(json, Map.class);
    }
}
