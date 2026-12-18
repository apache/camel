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

import java.util.List;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.embedding.request.EmbeddingRequest;
import dev.langchain4j.model.embedding.response.EmbeddingResponse;
import org.apache.camel.Exchange;
import org.apache.camel.Producer;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CAMEL-27861: without an embedding model the producer fails to start, instead of every message failing with a
 * NullPointerException.
 */
class LangChain4jEmbeddingsNoModelTest extends CamelTestSupport {

    @Test
    void routeWithoutModelFailsToStart() {
        assertThatThrownBy(() -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to("langchain4j-embeddings:test");
            }
        }))
                .rootCause()
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("embeddingModel")
                .hasMessageContaining("provider or customProvider");
    }

    @Test
    void sendWithoutModelFailsWithoutNullPointerException() {
        assertThatThrownBy(() -> template.sendBody("langchain4j-embeddings:test", "hello"))
                .rootCause()
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("embeddingModel");
    }

    @Test
    void producerWithModelFromProviderStarts() throws Exception {
        Producer producer = context.getEndpoint(
                "langchain4j-embeddings:test?provider=openai&apiKey=demo&modelName=text-embedding-3-small")
                .createProducer();
        try {
            ServiceHelper.startService(producer);
            assertThat(ServiceHelper.isStarted(producer)).isTrue();
        } finally {
            ServiceHelper.stopService(producer);
        }
    }

    @Test
    void autowiredModelIsUsed() {
        context.getRegistry().bind("embeddingModel", new FixedEmbeddingModel());

        Exchange exchange = template.request("langchain4j-embeddings:autowired", e -> e.getMessage().setBody("hello"));

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getHeader(LangChain4jEmbeddingsHeaders.VECTOR)).isNotNull();
    }

    private static final class FixedEmbeddingModel implements EmbeddingModel {
        @Override
        public EmbeddingResponse embed(EmbeddingRequest request) {
            return EmbeddingResponse.builder().embeddings(List.of(Embedding.from(new float[] { 0.5f }))).build();
        }
    }
}
