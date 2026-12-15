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

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import ai.docling.serve.api.chunk.response.Chunk;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.data.segment.TextSegment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DoclingChunkTextSegmentsTest {

    @Test
    void theTextIsTheTextOfTheChunkAsItIs() {
        Chunk chunk = Chunk.builder().chunkIndex(3).text("Intro\n\nThe text of the chunk ").rawText("The text")
                .caption("Figure 1").heading("Intro").build();

        // not the raw text, nor the headings or captions joined again
        assertThat(DoclingChunkTextSegments.toTextSegment(chunk).text()).isEqualTo("Intro\n\nThe text of the chunk ");
    }

    @Test
    void theMetadataHasTheFileNameTheChunkIndexThePageNumbersAndTheHeadings() {
        Chunk chunk = Chunk.builder().filename("report.pdf").chunkIndex(7).text("text").numTokens(12)
                .heading("Report").heading("Results").pageNumber(4).pageNumber(5).caption("Table 2").docItem("#/texts/3")
                .metadata("origin", "x").build();

        TextSegment segment = DoclingChunkTextSegments.toTextSegment(chunk);

        // the other fields of the chunk are not mapped
        assertThat(segment.metadata().toMap()).isEqualTo(Map.of(
                DoclingChunkTextSegments.FILENAME, "report.pdf",
                DoclingChunkTextSegments.CHUNK_INDEX, 7,
                DoclingChunkTextSegments.PAGE_NUMBERS, "[4,5]",
                DoclingChunkTextSegments.HEADINGS, "[\"Report\",\"Results\"]"));
        assertThat(segment.metadata().getInteger("chunk_index")).isEqualTo(7);
        assertThat(segment.metadata().getString("filename")).isEqualTo("report.pdf");
    }

    @Test
    void theAbsentValuesAreLeftOut() {
        // the chunk index is an int, so it is always there
        assertThat(DoclingChunkTextSegments.toTextSegment(Chunk.builder().text("text").build()).metadata().toMap())
                .isEqualTo(Map.of("chunk_index", 0));
        assertThat(DoclingChunkTextSegments.toTextSegment(
                Chunk.builder().filename("").chunkIndex(1).text("text").headings(List.of()).pageNumbers(List.of()).build())
                .metadata().toMap())
                .isEqualTo(Map.of("chunk_index", 1));
    }

    @Test
    void thePageNumbersAndTheHeadingsAreJsonArraysInTheirOrder() throws Exception {
        List<String> headings = Arrays.asList("He said \"hi\"", "C:\\docs", "Q1/Q2", "two\nlines\ttab", "Café – 2024", null);
        Chunk chunk = Chunk.builder().chunkIndex(0).text("text").headings(headings)
                .pageNumbers(Arrays.asList(3, 1, 2)).build();

        TextSegment segment = DoclingChunkTextSegments.toTextSegment(chunk);

        String json = segment.metadata().getString("headings");
        assertThat(json).isEqualTo(
                "[\"He said \\\"hi\\\"\",\"C:\\\\docs\",\"Q1/Q2\",\"two\\nlines\\ttab\",\"Café – 2024\",null]");
        ObjectMapper mapper = new ObjectMapper();
        assertThat(mapper.readValue(json, List.class)).isEqualTo(headings);
        assertThat(mapper.readValue(segment.metadata().getString("page_numbers"), List.class)).containsExactly(3, 1, 2);
    }

    @Test
    void aControlCharacterInAHeadingIsEscaped() {
        Chunk chunk = Chunk.builder().text("text").heading("a\u0001b").build();

        assertThat(DoclingChunkTextSegments.toTextSegment(chunk).metadata().getString("headings"))
                .isEqualTo("[\"a\\u0001b\"]");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", " \n" })
    void aChunkWithoutTextFails(String text) {
        Chunk chunk = Chunk.builder().filename("report.pdf").chunkIndex(4).text(text).build();

        assertThatThrownBy(() -> DoclingChunkTextSegments.toTextSegment(chunk))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The Docling chunk with chunk_index 4 of report.pdf has no text");
    }
}
