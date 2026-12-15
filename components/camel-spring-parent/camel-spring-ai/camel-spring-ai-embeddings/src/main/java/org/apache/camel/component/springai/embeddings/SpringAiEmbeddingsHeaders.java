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
package org.apache.camel.component.springai.embeddings;

import org.apache.camel.spi.Metadata;

public class SpringAiEmbeddingsHeaders {

    /**
     * The EmbeddingResponseMetadata of the response: the name of the model that computed the embeddings and, when the
     * provider reports it, the usage (the token counts). Not set for an empty List body, as the model is not called.
     */
    @Metadata(description = "The EmbeddingResponseMetadata of the response: the name of the model that computed the"
                            + " embeddings and, when the provider reports it, the usage (the token counts). Not set for an"
                            + " empty List body, as the model is not called.",
              javaType = "org.springframework.ai.embedding.EmbeddingResponseMetadata")
    public static final String EMBEDDING_METADATA = "CamelSpringAiEmbeddingMetadata";

    /**
     * The index of the Embedding in the EmbeddingResponse, which is 0 as one text is embedded. Only set when the body
     * is one text, not a List.
     */
    @Metadata(description = "The index of the Embedding in the EmbeddingResponse, which is 0 as one text is embedded."
                            + " Only set when the body is one text, not a List.",
              javaType = "Integer")
    public static final String EMBEDDING_INDEX = "CamelSpringAiEmbeddingIndex";

    /**
     * The Spring AI Embedding of the text: the vector (the float[] of the message body), its index and its
     * EmbeddingResultMetadata. Only set when the body is one text, not a List.
     */
    @Metadata(description = "The Spring AI Embedding of the text: the vector (the float[] of the message body), its index"
                            + " and its EmbeddingResultMetadata. Only set when the body is one text, not a List.",
              javaType = "org.springframework.ai.embedding.Embedding")
    public static final String EMBEDDING = "CamelSpringAiEmbedding";

    /**
     * The text that was embedded, such as the text of a Document body. Only set when the body is one text, not a List.
     * spring-ai-vector-store reads it to store or search the text with the vector.
     */
    @Metadata(description = "The text that was embedded, such as the text of a Document body. Only set when the body is"
                            + " one text, not a List. spring-ai-vector-store reads it to store or search the text with the"
                            + " vector.",
              javaType = "String")
    public static final String INPUT_TEXT = "CamelSpringAiEmbeddingInputText";

    /**
     * The list of Embedding of a List body, in the order of the float[] list of the message body. Only set when the
     * body is a List, and empty for an empty List.
     */
    @Metadata(description = "The list of Embedding of a List body, in the order of the float[] list of the message body."
                            + " Only set when the body is a List, and empty for an empty List.",
              javaType = "java.util.List<org.springframework.ai.embedding.Embedding>")
    public static final String EMBEDDINGS = "CamelSpringAiEmbeddings";

    /**
     * The texts that were embedded of a List body, in the order of the List. Only set when the body is a List.
     * spring-ai-vector-store reads it to store the texts with the vectors.
     */
    @Metadata(description = "The texts that were embedded of a List body, in the order of the List. Only set when the"
                            + " body is a List. spring-ai-vector-store reads it to store the texts with the vectors.",
              javaType = "java.util.List<String>")
    public static final String INPUT_TEXTS = "CamelSpringAiEmbeddingInputTexts";
}
