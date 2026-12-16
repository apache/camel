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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

import ai.docling.serve.api.chunk.response.Chunk;
import ai.docling.serve.api.chunk.response.ChunkDocumentResponse;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import org.apache.camel.util.StringQuoteHelper;

/**
 * Maps the chunks of Docling (the CHUNK_HYBRID and CHUNK_HIERARCHICAL operations of camel-docling) to LangChain4j
 * TextSegments.
 * <p>
 * The text of a segment is the text of the chunk as it is ({@link Chunk#getText()}). Its metadata has the keys below; a
 * key whose value is absent is left out. LangChain4j {@link Metadata} takes no List, so the page numbers and the
 * headings are JSON arrays, in the order of the chunk.
 * <p>
 * The same keys and types are written by {@code DoclingChunkDocuments} of camel-spring-ai-vector-store and by the
 * {@code docling:chunk-texts} transformer of camel-docling ({@code DoclingChunkTextsDataTypeTransformer}), so that a
 * document gets the same metadata whatever the path that stores it: change them together.
 */
public final class DoclingChunkTextSegments {

    /**
     * The metadata key of the file name of the source document, a String.
     */
    public static final String FILENAME = "filename";
    /**
     * The metadata key of the zero-based index of the chunk in the document, an Integer.
     */
    public static final String CHUNK_INDEX = "chunk_index";
    /**
     * The metadata key of the pages the chunk is on, a JSON array of numbers as a String, such as {@code [1,2]}.
     */
    public static final String PAGE_NUMBERS = "page_numbers";
    /**
     * The metadata key of the headings the chunk is under, a JSON array of strings as a String, such as
     * {@code ["Report","Intro"]}.
     */
    public static final String HEADINGS = "headings";

    private DoclingChunkTextSegments() {
    }

    /**
     * The TextSegment of a chunk.
     *
     * @throws IllegalArgumentException if the chunk has no text
     */
    public static TextSegment toTextSegment(Chunk chunk) {
        return TextSegment.from(textOf(chunk), Metadata.from(metadataOf(chunk)));
    }

    /**
     * The TextSegments of the chunks, in their order.
     *
     * @throws IllegalArgumentException if an element is not a Chunk, or a chunk has no text
     */
    public static List<TextSegment> toTextSegments(List<?> chunks) {
        List<TextSegment> segments = new ArrayList<>(chunks.size());
        // one pass, as the List may be a LinkedList
        int index = 0;
        for (Object element : chunks) {
            if (!(element instanceof Chunk chunk)) {
                throw new IllegalArgumentException(
                        "A List of Docling chunks has an element of type " + typeName(element) + " at index " + index
                                                   + ", not a " + Chunk.class.getName());
            }
            segments.add(toTextSegment(chunk));
            index++;
        }
        return segments;
    }

    /**
     * The chunks of a body: the chunks of a ChunkDocumentResponse (none when docling-serve gave none), or a List.
     *
     * @throws IllegalArgumentException for another body
     */
    static List<?> chunksOf(Object body) {
        if (body instanceof ChunkDocumentResponse response) {
            return response.getChunks() != null ? response.getChunks() : List.of();
        }
        if (body instanceof List<?> list) {
            return list;
        }
        throw new IllegalArgumentException(
                "Docling chunks are a " + ChunkDocumentResponse.class.getName() + ", a List of " + Chunk.class.getName()
                                           + " or a " + Chunk.class.getName() + ", not " + typeName(body));
    }

    private static String textOf(Chunk chunk) {
        String text = chunk.getText();
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException(
                    "The Docling chunk with chunk_index " + chunk.getChunkIndex()
                                               + (chunk.getFilename() != null ? " of " + chunk.getFilename() : "")
                                               + " has no text");
        }
        return text;
    }

    private static Map<String, Object> metadataOf(Chunk chunk) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (chunk.getFilename() != null && !chunk.getFilename().isEmpty()) {
            metadata.put(FILENAME, chunk.getFilename());
        }
        metadata.put(CHUNK_INDEX, chunk.getChunkIndex());
        if (chunk.getPageNumbers() != null && !chunk.getPageNumbers().isEmpty()) {
            metadata.put(PAGE_NUMBERS, numbersToJson(chunk.getPageNumbers()));
        }
        if (chunk.getHeadings() != null && !chunk.getHeadings().isEmpty()) {
            metadata.put(HEADINGS, stringsToJson(chunk.getHeadings()));
        }
        return metadata;
    }

    private static String numbersToJson(List<Integer> numbers) {
        StringJoiner json = new StringJoiner(",", "[", "]");
        for (Integer number : numbers) {
            json.add(String.valueOf(number));
        }
        return json.toString();
    }

    private static String stringsToJson(List<String> strings) {
        StringJoiner json = new StringJoiner(",", "[", "]");
        for (String string : strings) {
            // a null element is the JSON null
            json.add(StringQuoteHelper.jsonQuote(string));
        }
        return json.toString();
    }

    private static String typeName(Object value) {
        return value == null ? "null" : value.getClass().getName();
    }
}
