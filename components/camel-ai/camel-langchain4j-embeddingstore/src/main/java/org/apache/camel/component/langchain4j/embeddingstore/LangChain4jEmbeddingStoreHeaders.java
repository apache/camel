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
package org.apache.camel.component.langchain4j.embeddingstore;

import org.apache.camel.component.langchain4j.embeddings.LangChain4jEmbeddingsHeaders;
import org.apache.camel.spi.Metadata;

/**
 * Message headers used by the embedding store component.
 *
 * <p>
 * These headers control the behavior of embedding store operations and provide additional parameters for search and
 * filter operations.
 * </p>
 */
public class LangChain4jEmbeddingStoreHeaders {
    /**
     * The operation to perform: ADD, REMOVE or SEARCH. It overrides the action option.
     */
    @Metadata(description = "The operation to perform: ADD, REMOVE or SEARCH. It overrides the action option.",
              javaType = "String",
              enums = "ADD,REMOVE,SEARCH")
    public static final String ACTION = "CamelLangchain4jEmbeddingStoreAction";

    /**
     * The maximum number of matches that SEARCH returns; it must be greater than 0. It overrides the maxResults option.
     */
    @Metadata(description = "The maximum number of matches that SEARCH returns; it must be greater than 0. It overrides"
                            + " the maxResults option.",
              javaType = "Integer",
              defaultValue = LangChain4jEmbeddingStore.DEFAULT_MAX_RESULTS)
    public static final String MAX_RESULTS = "CamelLangchain4jEmbeddingStoreMaxResults";

    /**
     * The minimum relevance score, from 0.0 to 1.0, of the matches that SEARCH returns. It overrides the minScore
     * option.
     */
    @Metadata(description = "The minimum relevance score, from 0.0 to 1.0, of the matches that SEARCH returns. It"
                            + " overrides the minScore option.",
              javaType = "Double")
    public static final String MIN_SCORE = "CamelLangchain4jEmbeddingStoreMinScore";

    /**
     * A LangChain4j Filter on the metadata of the embeddings, such as one built with MetadataFilterBuilder. SEARCH
     * returns only the matches that the Filter accepts, and REMOVE deletes all the embeddings that it accepts and
     * ignores the body. The value must be a Filter object: a String or another type is not converted and is ignored.
     */
    @Metadata(description = "A LangChain4j Filter on the metadata of the embeddings, such as one built with"
                            + " MetadataFilterBuilder. SEARCH returns only the matches that the Filter accepts, and"
                            + " REMOVE deletes all the embeddings that it accepts and ignores the body. The value must be a Filter object: a String or another type is not"
                            + " converted and is ignored.",
              javaType = "dev.langchain4j.store.embedding.filter.Filter")
    public static final String FILTER = "CamelLangchain4jEmbeddingStoreFilter";

    /**
     * The id under which ADD stores a single embedding, instead of an id that the EmbeddingStore generates. ADD returns
     * it as the body.
     */
    @Metadata(description = "The id under which ADD stores a single embedding, instead of an id that the EmbeddingStore"
                            + " generates. ADD returns it as the body.",
              javaType = "String")
    public static final String EMBEDDING_ID = "CamelLangchain4jEmbeddingStoreEmbeddingId";

    /**
     * The ids under which a batch ADD stores the embeddings, one per embedding and in the same order, instead of ids
     * that the EmbeddingStore generates. The List must have as many ids as there are embeddings.
     */
    @Metadata(description = "The ids under which a batch ADD stores the embeddings, one per embedding and in the same"
                            + " order, instead of ids that the EmbeddingStore generates. The List must have as many ids"
                            + " as there are embeddings.",
              javaType = "java.util.List<java.lang.String>")
    public static final String EMBEDDING_IDS = "CamelLangchain4jEmbeddingStoreEmbeddingIds";

    /**
     * The Embedding that ADD stores and SEARCH looks for, as the langchain4j-embeddings producer sets it. Required,
     * unless an embeddingModel is configured, which then embeds the CamelLangChain4jEmbeddingsTextSegment header or the
     * body.
     */
    @Metadata(label = "producer",
              description = "The Embedding that ADD stores and SEARCH looks for, as the langchain4j-embeddings producer"
                            + " sets it. Required, unless an embeddingModel is configured, which then embeds the"
                            + " CamelLangChain4jEmbeddingsTextSegment header or the body.",
              javaType = "dev.langchain4j.data.embedding.Embedding")
    public static final String EMBEDDING = LangChain4jEmbeddingsHeaders.EMBEDDING;

    /**
     * The Embeddings that a batch ADD stores, as the langchain4j-embeddings producer sets them for a List body. When
     * set, ADD stores them all and ignores the CamelLangChain4jEmbeddingsEmbedding header.
     */
    @Metadata(label = "producer",
              description = "The Embeddings that a batch ADD stores, as the langchain4j-embeddings producer sets them for"
                            + " a List body. When set, ADD stores them all and ignores the CamelLangChain4jEmbeddingsEmbedding"
                            + " header.",
              javaType = "java.util.List<dev.langchain4j.data.embedding.Embedding>")
    public static final String EMBEDDINGS = LangChain4jEmbeddingsHeaders.EMBEDDINGS;

    /**
     * The TextSegment that ADD stores with a single embedding, as the langchain4j-embeddings producer sets it. With an
     * embeddingModel and no CamelLangChain4jEmbeddingsEmbedding header, ADD and SEARCH embed this TextSegment instead
     * of the body.
     */
    @Metadata(label = "producer",
              description = "The TextSegment that ADD stores with a single embedding, as the langchain4j-embeddings"
                            + " producer sets it. With an embeddingModel and no CamelLangChain4jEmbeddingsEmbedding header,"
                            + " ADD and SEARCH embed this TextSegment instead of the body.",
              javaType = "dev.langchain4j.data.segment.TextSegment")
    public static final String TEXT_SEGMENT = LangChain4jEmbeddingsHeaders.TEXT_SEGMENT;

    /**
     * The TextSegments that a batch ADD stores with the embeddings of the CamelLangChain4jEmbeddingsEmbeddings header,
     * one per embedding and in the same order, as the langchain4j-embeddings producer sets them. When not set, a List
     * of TextSegment body is used.
     */
    @Metadata(label = "producer",
              description = "The TextSegments that a batch ADD stores with the embeddings of the"
                            + " CamelLangChain4jEmbeddingsEmbeddings header, one per embedding and in the same order, as"
                            + " the langchain4j-embeddings producer sets them. When not set, a List of TextSegment body"
                            + " is used.",
              javaType = "java.util.List<dev.langchain4j.data.segment.TextSegment>")
    public static final String TEXT_SEGMENTS = LangChain4jEmbeddingsHeaders.TEXT_SEGMENTS;
}
