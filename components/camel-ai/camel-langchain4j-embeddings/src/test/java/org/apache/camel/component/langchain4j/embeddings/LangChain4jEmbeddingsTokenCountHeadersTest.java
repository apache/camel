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

import java.util.Collections;
import java.util.List;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.embedding.request.EmbeddingRequest;
import dev.langchain4j.model.embedding.response.EmbeddingResponse;
import dev.langchain4j.model.output.TokenUsage;
import org.apache.camel.Exchange;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.apache.camel.component.langchain4j.embeddings.LangChain4jEmbeddingsHeaders.INPUT_TOKEN_COUNT;
import static org.apache.camel.component.langchain4j.embeddings.LangChain4jEmbeddingsHeaders.OUTPUT_TOKEN_COUNT;
import static org.apache.camel.component.langchain4j.embeddings.LangChain4jEmbeddingsHeaders.TOTAL_TOKEN_COUNT;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-27861: a token count that the provider does not report is not set as a header with a null value.
 */
class LangChain4jEmbeddingsTokenCountHeadersTest extends CamelTestSupport {

    private final TokenUsageEmbeddingModel model = new TokenUsageEmbeddingModel();

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("tokenUsageModel", model);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void inputOnlyUsageSetsNoOutputCount(boolean batch) {
        // Ollama reports only the input tokens
        model.usage = new TokenUsage(5);

        Exchange exchange = send(batch);

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getHeaders())
                .containsEntry(INPUT_TOKEN_COUNT, 5)
                .containsEntry(TOTAL_TOKEN_COUNT, 5)
                .doesNotContainKey(OUTPUT_TOKEN_COUNT);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void noUsageSetsNoCounts(boolean batch) {
        model.usage = null;

        Exchange exchange = send(batch);

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getHeaders())
                .doesNotContainKeys(INPUT_TOKEN_COUNT, OUTPUT_TOKEN_COUNT, TOTAL_TOKEN_COUNT);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void usageWithoutCountsSetsNoCounts(boolean batch) {
        model.usage = new TokenUsage();

        Exchange exchange = send(batch);

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getHeaders())
                .doesNotContainKeys(INPUT_TOKEN_COUNT, OUTPUT_TOKEN_COUNT, TOTAL_TOKEN_COUNT);
    }

    @Test
    void outputCountOfEarlierCallIsNotKept() {
        model.usage = new TokenUsage(5, 2);
        Exchange first = send(false);
        assertThat(first.getMessage().getHeaders()).containsEntry(OUTPUT_TOKEN_COUNT, 2);

        model.usage = new TokenUsage(3);
        Exchange second = template.send("langchain4j-embeddings:test?embeddingModel=#tokenUsageModel",
                e -> {
                    e.getMessage().setHeaders(first.getMessage().getHeaders());
                    e.getMessage().setBody("again");
                });

        assertThat(second.getException()).isNull();
        assertThat(second.getMessage().getHeaders())
                .containsEntry(INPUT_TOKEN_COUNT, 3)
                .containsEntry(TOTAL_TOKEN_COUNT, 3)
                .doesNotContainKey(OUTPUT_TOKEN_COUNT);
    }

    private Exchange send(boolean batch) {
        Object body = batch ? List.of("one", "two") : "one";
        return template.send("langchain4j-embeddings:test?embeddingModel=#tokenUsageModel",
                e -> e.getMessage().setBody(body));
    }

    private static final class TokenUsageEmbeddingModel implements EmbeddingModel {
        private volatile TokenUsage usage;

        @Override
        public EmbeddingResponse embed(EmbeddingRequest request) {
            return EmbeddingResponse.builder()
                    .embeddings(Collections.nCopies(request.inputs().size(), Embedding.from(new float[] { 0.5f })))
                    .tokenUsage(usage)
                    .build();
        }
    }
}
