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
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class LangChain4jEmbeddingsCardinalityTest extends CamelTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getComponent(LangChain4jEmbeddings.SCHEME, LangChain4jEmbeddingsComponent.class)
                .getConfiguration().setEmbeddingModel(new MalformedEmbeddingModel());
        return context;
    }

    @ParameterizedTest
    @CsvSource({
            "false, -1, 0",
            "false, 0, 0",
            "false, 2, 2",
            "true, -1, 0",
            "true, 1, 1",
            "true, 3, 3"
    })
    void rejectsWrongEmbeddingCount(boolean batch, int replyCount, int expectedActualCount) {
        String input = Integer.toString(replyCount);
        Object body = batch ? List.of(input, "second") : input;
        Exchange exchange = template.send("langchain4j-embeddings:test", e -> e.getMessage().setBody(body));

        assertThat(exchange.getException()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Expected " + (batch ? 2 : 1) + " embeddings")
                .hasMessageEndingWith("returned " + expectedActualCount);
        assertThat(exchange.getMessage().getHeaders()).doesNotContainKeys(
                LangChain4jEmbeddingsHeaders.EMBEDDING,
                LangChain4jEmbeddingsHeaders.EMBEDDINGS,
                LangChain4jEmbeddingsHeaders.TEXT_SEGMENT,
                LangChain4jEmbeddingsHeaders.TEXT_SEGMENTS);
    }

    private static final class MalformedEmbeddingModel implements EmbeddingModel {
        @Override
        public EmbeddingResponse embed(EmbeddingRequest request) {
            int count = Integer.parseInt(request.inputs().getFirst().text());
            if (count < 0) {
                return null;
            }
            return EmbeddingResponse.builder()
                    .embeddings(Collections.nCopies(count, Embedding.from(new float[] { 0.5f })))
                    .build();
        }
    }
}
