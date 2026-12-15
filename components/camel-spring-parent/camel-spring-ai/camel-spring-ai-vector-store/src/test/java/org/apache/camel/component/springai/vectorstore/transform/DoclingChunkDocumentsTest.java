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

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import ai.docling.serve.api.chunk.response.Chunk;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.document.Document;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DoclingChunkDocumentsTest {

    @Test
    void theTextIsTheTextOfTheChunkAsItIs() {
        Chunk chunk = Chunk.builder().chunkIndex(3).text("Intro\n\nThe text of the chunk ").rawText("The text")
                .caption("Figure 1").heading("Intro").build();

        // not the raw text, nor the headings or captions joined again
        assertThat(DoclingChunkDocuments.toDocument(chunk).getText()).isEqualTo("Intro\n\nThe text of the chunk ");
    }

    @Test
    void theMetadataHasTheFileNameTheChunkIndexThePageNumbersAndTheHeadings() {
        Chunk chunk = Chunk.builder().filename("report.pdf").chunkIndex(7).text("text").numTokens(12)
                .heading("Report").heading("Results").pageNumber(4).pageNumber(5).caption("Table 2").docItem("#/texts/3")
                .metadata("origin", "x").build();

        Document document = DoclingChunkDocuments.toDocument(chunk);

        // the other fields of the chunk are not mapped
        assertThat(document.getMetadata()).isEqualTo(Map.of(
                DoclingChunkDocuments.FILENAME, "report.pdf",
                DoclingChunkDocuments.CHUNK_INDEX, 7,
                DoclingChunkDocuments.PAGE_NUMBERS, "[4,5]",
                DoclingChunkDocuments.HEADINGS, "[\"Report\",\"Results\"]"));
        // a new document, with a generated id
        assertThat(document.getId()).isNotBlank();
        assertThat(DoclingChunkDocuments.toDocument(chunk).getId()).isNotEqualTo(document.getId());
    }

    @Test
    void theAbsentValuesAreLeftOut() {
        // the chunk index is an int, so it is always there
        assertThat(DoclingChunkDocuments.toDocument(Chunk.builder().text("text").build()).getMetadata())
                .isEqualTo(Map.of("chunk_index", 0));
        assertThat(DoclingChunkDocuments.toDocument(
                Chunk.builder().filename("").chunkIndex(1).text("text").headings(List.of()).pageNumbers(List.of()).build())
                .getMetadata())
                .isEqualTo(Map.of("chunk_index", 1));
    }

    @Test
    void thePageNumbersAndTheHeadingsAreJsonArraysInTheirOrder() {
        List<String> headings = Arrays.asList("He said \"hi\"", "C:\\docs", "Q1/Q2", "two\nlines\ttab", "Café – 2024", null);
        Chunk chunk = Chunk.builder().chunkIndex(0).text("text").headings(headings)
                .pageNumbers(Arrays.asList(3, 1, 2)).build();

        Document document = DoclingChunkDocuments.toDocument(chunk);

        String json = (String) document.getMetadata().get("headings");
        assertThat(json).isEqualTo(
                "[\"He said \\\"hi\\\"\",\"C:\\\\docs\",\"Q1/Q2\",\"two\\nlines\\ttab\",\"Café – 2024\",null]");
        JsonMapper mapper = JsonMapper.builder().build();
        assertThat(mapper.readValue(json, List.class)).isEqualTo(headings);
        assertThat(mapper.readValue((String) document.getMetadata().get("page_numbers"), List.class))
                .containsExactly(3, 1, 2);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", " \n" })
    void aChunkWithoutTextFails(String text) {
        Chunk chunk = Chunk.builder().filename("report.pdf").chunkIndex(4).text(text).build();

        assertThatThrownBy(() -> DoclingChunkDocuments.toDocument(chunk))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The Docling chunk with chunk_index 4 of report.pdf has no text");
    }
}
