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
package org.apache.camel.component.pgvector.transform;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import org.apache.camel.Message;
import org.apache.camel.ai.CamelLangchain4jAttributes;
import org.apache.camel.component.pgvector.PgVectorHeaders;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeTransformer;
import org.apache.camel.spi.Transformer;

/**
 * Maps the embeddings of a List of texts to the message of a batch UPSERT, which stores them in one transaction: the
 * batch counterpart of pgvector:embeddings. It takes the output of camel-langchain4j-embeddings for a List body, and
 * the output of camel-openai embeddings. The headers tell the component apart: the LangChain4j headers first, so when
 * both are set, such as after a route that embeds with both, the LangChain4j headers win.
 */
@DataTypeTransformer(name = "pgvector:batch-embeddings",
                     description = "Turns the embeddings of a List of texts into the message of a batch pgvector UPSERT,"
                                   + " with the vectors in the body, as a List of float[], and the texts in the"
                                   + " CamelPgVectorTextContents header, in the same order. After"
                                   + " camel-langchain4j-embeddings, the vectors come from the"
                                   + " CamelLangChain4jEmbeddingsEmbeddings header, and the texts and metadata from the"
                                   + " CamelLangChain4jEmbeddingsTextSegments header, the metadata going in the"
                                   + " CamelPgVectorMetadatas header. After camel-openai embeddings, the vectors come from"
                                   + " the body, a List of List of Float, or the List of Float of a single text, and the"
                                   + " texts from the CamelOpenAIOriginalText header: OpenAI gives no metadata per text, so"
                                   + " the CamelPgVectorMetadatas header is removed, and the CamelPgVectorMetadata header,"
                                   + " if set, is the metadata of every row")
@BodyTypes(transformerIn = @BodyType(value = Carrier.ANY,
                                     description = "After camel-langchain4j-embeddings, not read: the embeddings and the"
                                                   + " text segments come from the CamelLangChain4jEmbeddingsEmbeddings and"
                                                   + " CamelLangChain4jEmbeddingsTextSegments headers that"
                                                   + " camel-langchain4j-embeddings sets for a List body, which must both be"
                                                   + " set, with the same number of elements. After camel-openai embeddings,"
                                                   + " the List of List of Float of the vectors, or the List of Float of the"
                                                   + " vector of a single text, with as many texts in the"
                                                   + " CamelOpenAIOriginalText header"),
           transformerOut = @BodyType(value = Carrier.LIST, javaType = "java.util.List<float[]>",
                                      description = "The vectors of the embeddings, in the order of the texts"))
public class PgVectorBatchEmbeddingsDataTypeTransformer extends Transformer {

    // OpenAIConstants.ORIGINAL_TEXT of camel-openai, read by its name: camel-pgvector does not depend on camel-openai
    // and the OpenAI SDK
    private static final String OPENAI_ORIGINAL_TEXT = "CamelOpenAIOriginalText";

    @Override
    public void transform(Message message, DataType fromType, DataType toType) {
        // either LangChain4j header selects LangChain4j, so that a missing counterpart fails rather than falling back
        if (message.getHeader(CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_EMBEDDINGS) != null
                || message.getHeader(CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_TEXT_SEGMENTS) != null) {
            fromLangChain4j(message);
        } else if (message.getHeader(OPENAI_ORIGINAL_TEXT) != null) {
            fromOpenAi(message);
        } else {
            throw new IllegalArgumentException(
                    "Missing the headers of the embeddings: this transformer reads the "
                                               + CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_EMBEDDINGS + " and "
                                               + CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_TEXT_SEGMENTS
                                               + " headers that the langchain4j-embeddings component sets for a List body,"
                                               + " or the " + OPENAI_ORIGINAL_TEXT + " header of the embeddings operation of"
                                               + " the openai component. Ensure one of these components is called before"
                                               + " this transformer.");
        }
    }

    private static void fromLangChain4j(Message message) {
        List<?> embeddings = mandatoryList(message, CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_EMBEDDINGS, "embeddings");
        List<?> segments
                = mandatoryList(message, CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_TEXT_SEGMENTS, "text segments");
        if (embeddings.size() != segments.size()) {
            throw new IllegalArgumentException(
                    "The " + CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_EMBEDDINGS + " header has " + embeddings.size()
                                               + " elements, but the "
                                               + CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_TEXT_SEGMENTS + " header has "
                                               + segments.size());
        }

        if (embeddings.isEmpty()) {
            // a batch has one vector at least: an empty List is a vector of no dimension for UPSERT
            throw new IllegalArgumentException(
                    "The " + CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_EMBEDDINGS
                                               + " header is empty: there is no embedding to store");
        }

        List<float[]> vectors = new ArrayList<>(embeddings.size());
        List<String> texts = new ArrayList<>(segments.size());
        List<String> metadatas = new ArrayList<>(segments.size());
        Iterator<?> embeddingIterator = embeddings.iterator();
        Iterator<?> segmentIterator = segments.iterator();
        for (int i = 0; embeddingIterator.hasNext(); i++) {
            Embedding embedding = element(embeddingIterator.next(), i,
                    CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_EMBEDDINGS, Embedding.class);
            TextSegment segment = element(segmentIterator.next(), i,
                    CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_TEXT_SEGMENTS, TextSegment.class);
            vectors.add(embedding.vector());
            texts.add(segment.text());
            Map<String, Object> metadata = segment.metadata() != null ? segment.metadata().toMap() : Map.of();
            String where = " of the text segment at index " + i;
            rejectNonFiniteNumbers(metadata, where);
            // a segment without metadata stores none, or the CamelPgVectorMetadata header when the route sets it
            metadatas.add(metadata.isEmpty() ? null : PgVectorEmbeddingsDataTypeTransformer.toJson(metadata, where));
        }

        message.setBody(vectors);
        message.setHeader(PgVectorHeaders.TEXT_CONTENTS, texts);
        message.setHeader(PgVectorHeaders.METADATAS, metadatas);
    }

    /**
     * The output of camel-openai embeddings: for a List of texts, the body is the List of their vectors, a List of List
     * of Float, and the CamelOpenAIOriginalText header the List of the texts, while for a single text, also a List of
     * one, the body is its vector, a List of Float, and the header the text, which is a batch of one. OpenAI gives no
     * metadata per text, so the CamelPgVectorMetadatas header is removed, also when an earlier batch left it: the
     * CamelPgVectorMetadata header of the route, if set, is the metadata of every row. A route that has metadata per
     * text sets CamelPgVectorMetadatas after this transformer. The CamelPgVectorRecordIds header of the route is kept,
     * as for camel-langchain4j-embeddings.
     */
    private static void fromOpenAi(Message message) {
        List<float[]> vectors = openAiVectors(message.getBody());
        List<String> texts = openAiTexts(message.getHeader(OPENAI_ORIGINAL_TEXT));
        if (vectors.size() != texts.size()) {
            throw new IllegalArgumentException(
                    "The body has " + vectors.size() + " vectors, but the " + OPENAI_ORIGINAL_TEXT + " header has "
                                               + texts.size() + " texts");
        }

        message.setBody(vectors);
        message.setHeader(PgVectorHeaders.TEXT_CONTENTS, texts);
        message.removeHeader(PgVectorHeaders.METADATAS);
    }

    /**
     * The vectors of the body of camel-openai embeddings: a List with an element that is a List is the List of the
     * vectors of several texts, as for a batch UPSERT, and another List is the vector of a single text.
     */
    private static List<float[]> openAiVectors(Object body) {
        if (!(body instanceof List<?> list)) {
            throw new IllegalArgumentException(
                    "The body is " + typeOf(body) + ", but after the openai component it must be the vectors of the"
                                               + " texts, a List of List of Float, or the vector of a single text, a List"
                                               + " of Float");
        }
        if (list.isEmpty()) {
            // openai embeddings returns an empty List for a single text when the response has no embedding
            throw new IllegalArgumentException("The body is an empty List: there is no embedding to store");
        }
        boolean batch = false;
        for (Object element : list) {
            if (element instanceof List) {
                batch = true;
                break;
            }
        }
        if (!batch) {
            return List.of(floats(list, " of the vector in the body"));
        }

        List<float[]> vectors = new ArrayList<>(list.size());
        for (Object element : list) {
            int index = vectors.size();
            if (!(element instanceof List<?> vector)) {
                throw new IllegalArgumentException(
                        "The element at index " + index + " of the body is " + typeOf(element)
                                                   + ", but each element of a List of vectors must be a List of numbers");
            }
            if (vector.isEmpty()) {
                // a vector of no dimension, which PostgreSQL rejects
                throw new IllegalArgumentException("The vector at index " + index + " of the body is empty");
            }
            vectors.add(floats(vector, " of the vector at index " + index + " of the body"));
        }
        return vectors;
    }

    /**
     * @param of where the vector is in the body, for the message of a failure
     */
    private static float[] floats(List<?> vector, String of) {
        float[] answer = new float[vector.size()];
        int i = 0;
        for (Object element : vector) {
            if (!(element instanceof Number number)) {
                // the type only, not the value, which comes from the message
                throw new IllegalArgumentException(
                        "The element at index " + i + of + " is " + typeOf(element) + ", not a number");
            }
            answer[i++] = number.floatValue();
        }
        return answer;
    }

    /**
     * The texts of the CamelOpenAIOriginalText header: the List of the texts of a List body, or the text of a single
     * text. The texts and the vectors are paired by their index, so another collection, such as a Set, fails.
     */
    private static List<String> openAiTexts(Object header) {
        if (header instanceof String text) {
            return List.of(text);
        }
        if (!(header instanceof List<?> list)) {
            throw new IllegalArgumentException(
                    "The " + OPENAI_ORIGINAL_TEXT + " header is " + typeOf(header)
                                               + ", but it must be the text, or the List of the texts, that were embedded");
        }
        List<String> texts = new ArrayList<>(list.size());
        for (Object element : list) {
            texts.add(element(element, texts.size(), OPENAI_ORIGINAL_TEXT, String.class));
        }
        return texts;
    }

    /**
     * Fails on a Double or Float metadata value that is NaN or infinite, which JSON cannot write: the row would be
     * stored, and every later metadata::jsonb filter that reaches it would fail.
     */
    private static void rejectNonFiniteNumbers(Map<String, Object> metadata, String where) {
        for (Map.Entry<String, Object> entry : metadata.entrySet()) {
            Object value = entry.getValue();
            if ((value instanceof Double d && !Double.isFinite(d)) || (value instanceof Float f && !Float.isFinite(f))) {
                throw new IllegalArgumentException(
                        "The value of the metadata key '" + entry.getKey().replace("\u0000", "\\u0000") + "'" + where
                                                   + " is " + value + ", which is not a JSON number");
            }
        }
    }

    /**
     * The List of a header: the embeddings and the segments are paired by their index, so another collection, such as a
     * Set, which has no order, fails.
     */
    private static List<?> mandatoryList(Message message, String header, String what) {
        Object value = message.getHeader(header);
        if (value == null) {
            throw new IllegalArgumentException(
                    "Missing " + what + " header '" + header + "'. Ensure the langchain4j-embeddings component is called"
                                               + " with a List body before this transformer.");
        }
        if (!(value instanceof List<?> list)) {
            throw new IllegalArgumentException(
                    "The " + header + " header is a " + value.getClass().getName() + ", but it must be a List");
        }
        return list;
    }

    private static <T> T element(Object element, int index, String header, Class<T> type) {
        if (!type.isInstance(element)) {
            throw new IllegalArgumentException(
                    "The element at index " + index + " of the " + header + " header is "
                                               + (element == null ? "null" : "a " + element.getClass().getName())
                                               + ", not a " + type.getName());
        }
        return type.cast(element);
    }

    private static String typeOf(Object value) {
        return value == null ? "null" : "a " + value.getClass().getName();
    }
}
