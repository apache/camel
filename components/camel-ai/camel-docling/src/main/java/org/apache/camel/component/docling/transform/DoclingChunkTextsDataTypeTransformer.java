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
import java.util.List;
import java.util.StringJoiner;

import ai.docling.serve.api.chunk.response.Chunk;
import ai.docling.serve.api.chunk.response.ChunkDocumentResponse;
import org.apache.camel.Message;
import org.apache.camel.component.docling.DoclingHeaders;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeTransformer;
import org.apache.camel.spi.Transformer;
import org.apache.camel.util.StringQuoteHelper;

/**
 * Turns the chunks of Docling (the CHUNK_HYBRID and CHUNK_HIERARCHICAL operations) into the List of their texts, to
 * embed in one call, such as with the embeddings operation of camel-openai, and their metadata, as JSON objects, in the
 * CamelDoclingChunkMetadatas header, in the same order.
 * <p>
 * The text is {@link Chunk#getText()}, the text of the chunk with the context of its headings, as docling-serve gives
 * it. The metadata has the keys and the types of the langchain4j-embeddings:docling-chunks transformer, so that a
 * document gets the same metadata whatever the path: {@code filename} (a string), {@code chunk_index} (a number),
 * {@code page_numbers} and {@code headings} (JSON arrays written as strings, such as {@code "[1,2]"}), without the keys
 * whose value is absent.
 */
@DataTypeTransformer(name = "docling:chunk-texts",
                     description = "Turns the chunks of the Docling CHUNK_HYBRID and CHUNK_HIERARCHICAL operations into"
                                   + " the List of their texts, to embed in one call, such as with openai:embeddings,"
                                   + " and puts their metadata in the CamelDoclingChunkMetadatas header, a List of JSON"
                                   + " objects in the same order, with the filename (string), chunk_index (number),"
                                   + " page_numbers and headings (JSON arrays as strings) of each chunk, without the"
                                   + " absent ones")
@BodyTypes(transformerIn = @BodyType(value = { Carrier.POJO, Carrier.LIST },
                                     description = "A ChunkDocumentResponse (contentInBody=false) or a List of Chunk"
                                                   + " (contentInBody=true) of the chunking operations, or a Chunk."
                                                   + " Another body, or a chunk without text, fails"),
           transformerOut = @BodyType(value = Carrier.LIST, javaType = "java.util.List<String>",
                                      description = "The texts of the chunks, in their order, which is empty when Docling"
                                                    + " gave no chunks; a List of one text for a Chunk"))
public class DoclingChunkTextsDataTypeTransformer extends Transformer {

    // the metadata keys of DoclingChunkTextSegments of camel-langchain4j-embeddings, which camel-docling does not depend on
    static final String FILENAME = "filename";
    static final String CHUNK_INDEX = "chunk_index";
    static final String PAGE_NUMBERS = "page_numbers";
    static final String HEADINGS = "headings";

    @Override
    public void transform(Message message, DataType from, DataType to) throws Exception {
        List<?> chunks = chunksOf(message.getBody());
        List<String> texts = new ArrayList<>(chunks.size());
        List<String> metadatas = new ArrayList<>(chunks.size());
        // one pass, as the List may be a LinkedList
        int index = 0;
        for (Object element : chunks) {
            if (!(element instanceof Chunk chunk)) {
                throw new IllegalArgumentException(
                        "A List of Docling chunks has an element of type " + typeName(element) + " at index " + index
                                                   + ", not a " + Chunk.class.getName());
            }
            texts.add(textOf(chunk));
            metadatas.add(metadataOf(chunk));
            index++;
        }
        message.setBody(texts);
        message.setHeader(DoclingHeaders.CHUNK_METADATAS, metadatas);
    }

    /**
     * The chunks of a body: the chunks of a ChunkDocumentResponse (none when docling-serve gave none), a List, or a
     * single Chunk.
     *
     * @throws IllegalArgumentException for another body
     */
    private static List<?> chunksOf(Object body) {
        if (body instanceof ChunkDocumentResponse response) {
            return response.getChunks() != null ? response.getChunks() : List.of();
        }
        if (body instanceof List<?> list) {
            return list;
        }
        if (body instanceof Chunk chunk) {
            return List.of(chunk);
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

    /**
     * The metadata of a chunk, as a JSON object. The page numbers and the headings are JSON arrays written as strings,
     * as in the metadata of the LangChain4j TextSegment of a chunk, which takes no List.
     */
    static String metadataOf(Chunk chunk) {
        StringJoiner json = new StringJoiner(",", "{", "}");
        String filename = chunk.getFilename();
        if (filename != null && !filename.isEmpty()) {
            if (filename.indexOf('\u0000') >= 0) {
                // JSON writes it as an escape, but PostgreSQL jsonb rejects that escape, so a row with this metadata
                // could not be stored
                throw new IllegalArgumentException(
                        "The filename of the Docling chunk with chunk_index " + chunk.getChunkIndex()
                                                   + " has a NUL character (U+0000), which PostgreSQL jsonb cannot store");
            }
            json.add(member(FILENAME, StringQuoteHelper.jsonQuote(filename)));
        }
        json.add(member(CHUNK_INDEX, String.valueOf(chunk.getChunkIndex())));
        if (chunk.getPageNumbers() != null && !chunk.getPageNumbers().isEmpty()) {
            json.add(member(PAGE_NUMBERS, StringQuoteHelper.jsonQuote(numbersToJson(chunk.getPageNumbers()))));
        }
        if (chunk.getHeadings() != null && !chunk.getHeadings().isEmpty()) {
            json.add(member(HEADINGS, StringQuoteHelper.jsonQuote(stringsToJson(chunk.getHeadings()))));
        }
        return json.toString();
    }

    private static String member(String key, String jsonValue) {
        return StringQuoteHelper.jsonQuote(key) + ":" + jsonValue;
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
