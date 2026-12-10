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
 * Maps the embeddings of a List body of camel-langchain4j-embeddings to the message of a batch UPSERT, which stores
 * them in one transaction: the batch counterpart of pgvector:embeddings.
 */
@DataTypeTransformer(name = "pgvector:batch-embeddings",
                     description = "Turns the embeddings of a List body of camel-langchain4j-embeddings into the message of"
                                   + " a batch pgvector UPSERT: the vectors of the CamelLangChain4jEmbeddingsEmbeddings header"
                                   + " become the body, as a List of float[], and the texts and metadata of the"
                                   + " CamelLangChain4jEmbeddingsTextSegments header go in the CamelPgVectorTextContents and"
                                   + " CamelPgVectorMetadatas headers, in the same order")
@BodyTypes(transformerIn = @BodyType(value = Carrier.ANY,
                                     description = "Not read: the embeddings and the text segments come from the"
                                                   + " CamelLangChain4jEmbeddingsEmbeddings and"
                                                   + " CamelLangChain4jEmbeddingsTextSegments headers that"
                                                   + " camel-langchain4j-embeddings sets for a List body, which must both be"
                                                   + " set, with the same number of elements"),
           transformerOut = @BodyType(value = Carrier.LIST, javaType = "java.util.List<float[]>",
                                      description = "The vectors of the embeddings, in the order of the text segments"))
public class PgVectorBatchEmbeddingsDataTypeTransformer extends Transformer {

    @Override
    public void transform(Message message, DataType fromType, DataType toType) {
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
}
