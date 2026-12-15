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

import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingStore;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

/**
 * Configuration for LangChain4j embedding store component.
 *
 * <p>
 * This configuration class defines the parameters needed to configure embedding store operations. It supports both
 * direct embedding store instances and factory-based creation for more dynamic scenarios.
 * </p>
 *
 * <p>
 * Either {@code embeddingStore} or {@code embeddingStoreFactory} should be configured, with factory taking precedence
 * if both are present.
 * </p>
 */
@Configurer
@UriParams
public class LangChain4jEmbeddingStoreConfiguration implements Cloneable {

    @Metadata(autowired = true)
    @UriParam(description = "The LangChain4j EmbeddingStore of TextSegment that ADD, REMOVE and SEARCH work on. It is"
                            + " replaced by the store that the embeddingStoreFactory creates, when that option is set.")
    private EmbeddingStore<TextSegment> embeddingStore;

    @UriParam(description = "A factory that creates the EmbeddingStore when the producer starts. When set, the store it"
                            + " creates is used instead of the embeddingStore option.")
    @Metadata(autowired = true)
    private EmbeddingStoreFactory embeddingStoreFactory;

    @UriParam(description = "The operation to perform: ADD stores an embedding, REMOVE deletes embeddings by id or by"
                            + " Filter, and SEARCH returns the stored embeddings closest to a query embedding. The"
                            + " CamelLangchain4jEmbeddingStoreAction header overrides it, and one of the two is required.",
              enums = "ADD,REMOVE,SEARCH")
    private LangChain4jEmbeddingStoreAction action;

    @UriParam(description = "The maximum number of matches that SEARCH returns (the maxResults of the LangChain4j"
                            + " EmbeddingSearchRequest); it must be greater than 0. The"
                            + " CamelLangchain4jEmbeddingStoreMaxResults header overrides it.",
              defaultValue = "5")
    private Integer maxResults = 5;

    @UriParam(description = "The minimum relevance score, from 0.0 to 1.0, of the matches that SEARCH returns (the"
                            + " minScore of the LangChain4j EmbeddingSearchRequest). When it is not set, LangChain4j uses"
                            + " 0.0, so no match is left out by its score. The CamelLangchain4jEmbeddingStoreMinScore"
                            + " header overrides it.")
    private Double minScore;

    @UriParam(description = "Whether SEARCH returns a List of the texts of the matched TextSegments instead of a List of"
                            + " EmbeddingMatch. A match that was stored without a TextSegment is left out of the list.",
              defaultValue = "false")
    private boolean returnTextContent = false;

    @UriParam(description = "The LangChain4j EmbeddingModel that embeds the message body when the"
                            + " CamelLangChain4jEmbeddingsEmbedding header (for a batch ADD the"
                            + " CamelLangChain4jEmbeddingsEmbeddings header) is not set. ADD stores the body as a"
                            + " TextSegment with its embedding (a List of String or TextSegment as a batch), and SEARCH"
                            + " uses the embedding of the body as the query. When the CamelLangChain4jEmbeddingsTextSegment"
                            + " header is set, that TextSegment is embedded instead of the body.")
    @Metadata(autowired = true)
    private EmbeddingModel embeddingModel;

    public EmbeddingStore<TextSegment> getEmbeddingStore() {
        return embeddingStore;
    }

    /**
     * The LangChain4j EmbeddingStore of TextSegment that ADD, REMOVE and SEARCH work on. It is replaced by the store
     * that the embeddingStoreFactory creates, when that option is set.
     */
    public void setEmbeddingStore(EmbeddingStore<TextSegment> embeddingStore) {
        this.embeddingStore = embeddingStore;
    }

    public EmbeddingStoreFactory getEmbeddingStoreFactory() {
        return embeddingStoreFactory;
    }

    /**
     * A factory that creates the EmbeddingStore when the producer starts. When set, the store it creates is used
     * instead of the embeddingStore option.
     */
    public void setEmbeddingStoreFactory(EmbeddingStoreFactory embeddingStoreFactory) {
        this.embeddingStoreFactory = embeddingStoreFactory;
    }

    public LangChain4jEmbeddingStoreAction getAction() {
        return action;
    }

    /**
     * The operation to perform: ADD stores an embedding, REMOVE deletes embeddings by id or by Filter, and SEARCH
     * returns the stored embeddings closest to a query embedding. The CamelLangchain4jEmbeddingStoreAction header
     * overrides it, and one of the two is required.
     */
    public void setAction(LangChain4jEmbeddingStoreAction action) {
        this.action = action;
    }

    public Integer getMaxResults() {
        return maxResults;
    }

    /**
     * The maximum number of matches that SEARCH returns (the maxResults of the LangChain4j EmbeddingSearchRequest); it
     * must be greater than 0. The CamelLangchain4jEmbeddingStoreMaxResults header overrides it.
     */
    public void setMaxResults(Integer maxResults) {
        this.maxResults = maxResults;
    }

    public Double getMinScore() {
        return minScore;
    }

    /**
     * The minimum relevance score, from 0.0 to 1.0, of the matches that SEARCH returns (the minScore of the LangChain4j
     * EmbeddingSearchRequest). When it is not set, LangChain4j uses 0.0, so no match is left out by its score. The
     * CamelLangchain4jEmbeddingStoreMinScore header overrides it.
     */
    public void setMinScore(Double minScore) {
        this.minScore = minScore;
    }

    public boolean isReturnTextContent() {
        return returnTextContent;
    }

    /**
     * Whether SEARCH returns a List of the texts of the matched TextSegments instead of a List of EmbeddingMatch. A
     * match that was stored without a TextSegment is left out of the list.
     */
    public void setReturnTextContent(boolean returnTextContent) {
        this.returnTextContent = returnTextContent;
    }

    public EmbeddingModel getEmbeddingModel() {
        return embeddingModel;
    }

    /**
     * The LangChain4j EmbeddingModel that embeds the message body when the CamelLangChain4jEmbeddingsEmbedding header
     * (for a batch ADD the CamelLangChain4jEmbeddingsEmbeddings header) is not set. ADD stores the body as a
     * TextSegment with its embedding (a List of String or TextSegment as a batch), and SEARCH uses the embedding of the
     * body as the query. When the CamelLangChain4jEmbeddingsTextSegment header is set, that TextSegment is embedded
     * instead of the body.
     */
    public void setEmbeddingModel(EmbeddingModel embeddingModel) {
        this.embeddingModel = embeddingModel;
    }

    // ************************
    //
    // Clone
    //
    // ************************

    public LangChain4jEmbeddingStoreConfiguration copy() {
        try {
            return (LangChain4jEmbeddingStoreConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
