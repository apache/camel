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
package org.apache.camel.support;

import org.apache.camel.Message;
import org.apache.camel.ai.CamelLangchain4jAttributes;

/**
 * Helper for the transformers that write the embedding of camel-langchain4j-embeddings to a vector database.
 *
 * @since 4.25
 */
public final class EmbeddingHelper {

    private EmbeddingHelper() {
    }

    /**
     * Gets the embedding vector that camel-langchain4j-embeddings put in the
     * {@link CamelLangchain4jAttributes#CAMEL_LANGCHAIN4J_EMBEDDING_VECTOR} header.
     *
     * @param  message                  the message
     * @param  type                     the type of the embedding, such as
     *                                  {@code dev.langchain4j.data.embedding.Embedding}
     * @return                          the embedding, never {@code null}
     * @throws IllegalArgumentException if the header is not set
     */
    public static <T> T getMandatoryEmbeddingVector(Message message, Class<T> type) {
        T embedding = message.getHeader(CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_EMBEDDING_VECTOR, type);
        if (embedding == null) {
            throw new IllegalArgumentException(
                    "Missing embedding vector header '" + CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_EMBEDDING_VECTOR
                                               + "'. Ensure the langchain4j-embeddings component is called before this transformer.");
        }
        return embedding;
    }
}
