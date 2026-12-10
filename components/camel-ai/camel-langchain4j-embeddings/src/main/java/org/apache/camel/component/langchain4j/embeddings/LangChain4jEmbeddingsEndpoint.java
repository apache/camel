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

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;

/**
 * Compute the embedding of a text, or of a List of texts, with an embedding model of LangChain4j, to store in a vector
 * database or to search one by similarity.
 */
@UriEndpoint(firstVersion = "4.5.0", scheme = LangChain4jEmbeddings.SCHEME, title = "LangChain4j Embeddings",
             syntax = "langchain4j-embeddings:embeddingId", producerOnly = true, category = {
                     Category.AI
             }, headersClass = LangChain4jEmbeddingsHeaders.class)
@BodyTypes(producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.LIST },
                                  description = "The text to embed: a String, bytes, a stream, a file or another value"
                                                + " Camel converts to its text, such as a char[], a LangChain4j"
                                                + " TextSegment, or a Docling Chunk of camel-docling, embedded with its"
                                                + " metadata; or a non-empty List of them to embed in one batch. A body or"
                                                + " List element Camel reads only as its toString(), such as a Map or a POJO,"
                                                + " fails, as does no body: marshal it first"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   description = "The body is kept. The vector goes in the CamelLangChain4jEmbeddingsVector"
                                                 + " header as a float array, with the Embedding and the TextSegment in the"
                                                 + " CamelLangChain4jEmbeddingsEmbedding and CamelLangChain4jEmbeddingsTextSegment"
                                                 + " headers; a List body gives Lists of them in the"
                                                 + " CamelLangChain4jEmbeddingsEmbeddings and CamelLangChain4jEmbeddingsTextSegments"
                                                 + " headers instead"))
public class LangChain4jEmbeddingsEndpoint extends DefaultEndpoint {
    @Metadata(required = true)
    @UriPath(description = "The name of the endpoint, any text that tells the endpoints apart. The producer does not"
                           + " use it: it selects no model.")
    private final String embeddingId;

    @UriParam
    private LangChain4jEmbeddingsConfiguration configuration;

    public LangChain4jEmbeddingsEndpoint(
                                         String endpointUri,
                                         Component component,
                                         String embeddingId,
                                         LangChain4jEmbeddingsConfiguration configuration) {

        super(endpointUri, component);

        this.embeddingId = embeddingId;
        this.configuration = configuration;
    }

    public LangChain4jEmbeddingsConfiguration getConfiguration() {
        return this.configuration;
    }

    public String getEmbeddingId() {
        return this.embeddingId;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new LangChain4jEmbeddingsProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Consumer is not implemented for this component");
    }
}
