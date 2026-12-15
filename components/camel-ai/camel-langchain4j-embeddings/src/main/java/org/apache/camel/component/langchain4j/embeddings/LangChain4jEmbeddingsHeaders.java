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
package org.apache.camel.component.langchain4j.embeddings;

import org.apache.camel.ai.CamelLangchain4jAttributes;
import org.apache.camel.spi.Metadata;

public class LangChain4jEmbeddingsHeaders {
    /**
     * The finish reason, which an embedding call does not have. The producer removes this header and does not set it.
     */
    @Deprecated
    @Metadata(description = "The finish reason, which an embedding call does not have. The producer removes this header"
                            + " and does not set it.",
              javaType = "dev.langchain4j.model.output.FinishReason",
              deprecationNote = "The producer no longer sets this header, as the EmbeddingResponse of LangChain4j has no finish reason.")
    public static final String FINISH_REASON = "CamelLangChain4jEmbeddingsFinishReason";

    /**
     * The number of input tokens of the embedded text, or of all the texts of a List body, as the provider reports it.
     * Not set when the response has no token usage.
     */
    @Metadata(description = "The number of input tokens of the embedded text, or of all the texts of a List body, as the"
                            + " provider reports it. Not set when the response has no token usage.",
              javaType = "int")
    public static final String INPUT_TOKEN_COUNT = "CamelLangChain4jEmbeddingsInputTokenCount";

    /**
     * The number of output tokens, as the provider reports it. Embedding models such as OpenAI and Ollama report none,
     * and the header is then null. Not set when the response has no token usage.
     */
    @Metadata(description = "The number of output tokens, as the provider reports it. Embedding models such as OpenAI"
                            + " and Ollama report none, and the header is then null. Not set when the response has no"
                            + " token usage.",
              javaType = "int")
    public static final String OUTPUT_TOKEN_COUNT = "CamelLangChain4jEmbeddingsOutputTokenCount";

    /**
     * The number of input and output tokens together, as the provider reports it. Not set when the response has no
     * token usage.
     */
    @Metadata(description = "The number of input and output tokens together, as the provider reports it. Not set when"
                            + " the response has no token usage.",
              javaType = "int")
    public static final String TOTAL_TOKEN_COUNT = "CamelLangChain4jEmbeddingsTotalTokenCount";

    /**
     * The name of the model that the request went to, read from the default request parameters or the modelName() of
     * the EmbeddingModel, or unknown when Camel cannot read it.
     */
    @Metadata(description = "The name of the model that the request went to, read from the default request parameters"
                            + " or the modelName() of the EmbeddingModel, or unknown when Camel cannot read it.",
              javaType = "String")
    public static final String REQUEST_MODEL = "CamelLangChain4jEmbeddingsRequestModel";

    /**
     * The name of the model that computed the embeddings, from the EmbeddingResponse of LangChain4j: the model that the
     * provider reports, or the configured model name. Not set when the response has none.
     */
    @Metadata(description = "The name of the model that computed the embeddings, from the EmbeddingResponse of"
                            + " LangChain4j: the model that the provider reports, or the configured model name. Not set"
                            + " when the response has none.",
              javaType = "String")
    public static final String RESPONSE_MODEL = "CamelLangChain4jEmbeddingsResponseModel";

    /**
     * The Embedding of the text, when the body is a single text. Its vector is as the EmbeddingModel returned it, with
     * the dimension of the model; Camel does not normalize it. The langchain4j-embeddingstore component reads it. Not
     * set for a List body.
     */
    @Metadata(description = "The Embedding of the text, when the body is a single text. Its vector is as the"
                            + " EmbeddingModel returned it, with the dimension of the model; Camel does not normalize it."
                            + " The langchain4j-embeddingstore component reads it. Not set for a List body.",
              javaType = "dev.langchain4j.data.embedding.Embedding")
    public static final String EMBEDDING = CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_EMBEDDING;

    /**
     * The Embeddings of a List body, one per element, in the order of the elements and of the
     * CamelLangChain4jEmbeddingsTextSegments header. Not set for a single text.
     */
    @Metadata(description = "The Embeddings of a List body, one per element, in the order of the elements and of the"
                            + " CamelLangChain4jEmbeddingsTextSegments header. Not set for a single text.",
              javaType = "java.util.List<dev.langchain4j.data.embedding.Embedding>")
    public static final String EMBEDDINGS = CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_EMBEDDINGS;

    /**
     * The vector of the Embedding of the text as a float array, when the body is a single text: one value per dimension
     * of the model, as the model returned it (Camel does not normalize it). The embeddings data types of the vector
     * database components, such as qdrant:embeddings, read it. Not set for a List body.
     */
    @Metadata(description = "The vector of the Embedding of the text as a float array, when the body is a single text:"
                            + " one value per dimension of the model, as the model returned it (Camel does not"
                            + " normalize it). The embeddings data types of the vector database components, such as"
                            + " qdrant:embeddings, read it. Not set for a List body.",
              javaType = "float[]")
    public static final String VECTOR = CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_EMBEDDING_VECTOR;

    /**
     * The TextSegment that was embedded, when the body is a single text: the body itself when it is a TextSegment, with
     * its metadata, otherwise a TextSegment with the text of the body and no metadata. Not set for a List body.
     */
    @Metadata(description = "The TextSegment that was embedded, when the body is a single text: the body itself when it"
                            + " is a TextSegment, with its metadata, otherwise a TextSegment with the text of the body"
                            + " and no metadata. Not set for a List body.",
              javaType = "dev.langchain4j.data.segment.TextSegment")
    public static final String TEXT_SEGMENT = CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_TEXT_SEGMENT;

    /**
     * The TextSegments that were embedded for a List body, one per element, in the order of the elements and of the
     * CamelLangChain4jEmbeddingsEmbeddings header. Not set for a single text.
     */
    @Metadata(description = "The TextSegments that were embedded for a List body, one per element, in the order of the"
                            + " elements and of the CamelLangChain4jEmbeddingsEmbeddings header. Not set for a single"
                            + " text.",
              javaType = "java.util.List<dev.langchain4j.data.segment.TextSegment>")
    public static final String TEXT_SEGMENTS = CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_TEXT_SEGMENTS;
}
