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

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.filter.Filter;
import dev.langchain4j.store.embedding.filter.MetadataFilterBuilder;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.support.TypeConverterSupport;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class LangChain4jEmbeddingStoreValidationTest extends CamelTestSupport {

    private final AtomicInteger modelCalls = new AtomicInteger();
    private final InMemoryEmbeddingStore<TextSegment> store = new InMemoryEmbeddingStore<>();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        LangChain4jEmbeddingStoreComponent component
                = context.getComponent(LangChain4jEmbeddingStore.SCHEME, LangChain4jEmbeddingStoreComponent.class);
        component.getConfiguration().setEmbeddingStore(store);
        component.getConfiguration().setEmbeddingModel(new EmbeddingModel() {
            @Override
            public Response<Embedding> embed(TextSegment segment) {
                modelCalls.incrementAndGet();
                return Response.from(Embedding.from(new float[] { 1 }));
            }

            @Override
            public Response<List<Embedding>> embedAll(List<TextSegment> segments) {
                modelCalls.incrementAndGet();
                return Response.from(segments.stream().map(segment -> Embedding.from(new float[] { 1 })).toList());
            }
        });
        return context;
    }

    @Test
    void rejectsMismatchedIdsBeforeEmbedding() {
        Exchange result = fluentTemplate.to("langchain4j-embeddingstore:test?action=ADD")
                .withBody(List.of("one", "two"))
                .withHeader(LangChain4jEmbeddingStoreHeaders.EMBEDDING_IDS, List.of("one-id"))
                .send();

        assertThat(result.getException()).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("EMBEDDING_IDS");
        assertThat(modelCalls).hasValue(0);
    }

    @Test
    void rejectsInvalidMaxResultsBeforeEmbedding() {
        Exchange result = fluentTemplate.to("langchain4j-embeddingstore:test?action=SEARCH")
                .withBody("query")
                .withHeader(LangChain4jEmbeddingStoreHeaders.MAX_RESULTS, 0)
                .send();

        assertThat(result.getException()).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("maxResults");
        assertThat(modelCalls).hasValue(0);
    }

    @ParameterizedTest
    @ValueSource(doubles = { -0.1, 1.1, Double.NaN })
    void rejectsInvalidMinScoreBeforeEmbedding(double minScore) {
        Exchange result = fluentTemplate.to("langchain4j-embeddingstore:test?action=SEARCH")
                .withBody("query")
                .withHeader(LangChain4jEmbeddingStoreHeaders.MIN_SCORE, minScore)
                .send();

        assertThat(result.getException()).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("minScore");
        assertThat(modelCalls).hasValue(0);
    }

    @Test
    void rejectsNonFilterHeaderOnSearchBeforeEmbedding() {
        Exchange result = fluentTemplate.to("langchain4j-embeddingstore:test?action=SEARCH")
                .withBody("query")
                .withHeader(LangChain4jEmbeddingStoreHeaders.FILTER, "sky == 'blue'")
                .send();

        assertThat(result.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(LangChain4jEmbeddingStoreHeaders.FILTER)
                .hasMessageContaining(String.class.getName());
        assertThat(modelCalls).hasValue(0);
    }

    @Test
    void rejectsNonFilterHeaderOnRemoveWithoutRemovingTheBodyId() {
        store.add("keep", Embedding.from(new float[] { 1 }));

        Exchange result = fluentTemplate.to("langchain4j-embeddingstore:test?action=REMOVE")
                .withBody("keep")
                .withHeader(LangChain4jEmbeddingStoreHeaders.FILTER, Map.of("sky", "blue"))
                .send();

        assertThat(result.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(LangChain4jEmbeddingStoreHeaders.FILTER);
        assertThat(store.search(EmbeddingSearchRequest.builder()
                .queryEmbedding(Embedding.from(new float[] { 1 }))
                .build()).matches())
                .extracting(EmbeddingMatch::embeddingId)
                .containsExactly("keep");
    }

    @Test
    void removesWithAFilterThatATypeConverterCreates() {
        context.getTypeConverterRegistry().addTypeConverter(Filter.class, String.class, new TypeConverterSupport() {
            @Override
            public <T> T convertTo(Class<T> type, Exchange exchange, Object value) {
                return type.cast(MetadataFilterBuilder.metadataKey("sky").isEqualTo((String) value));
            }
        });
        Embedding embedding = Embedding.from(new float[] { 1 });
        String red = store.add(embedding, TextSegment.from("red", Metadata.from("sky", "red")));
        store.add(embedding, TextSegment.from("blue", Metadata.from("sky", "blue")));

        Exchange result = fluentTemplate.to("langchain4j-embeddingstore:test?action=REMOVE")
                .withHeader(LangChain4jEmbeddingStoreHeaders.FILTER, "blue")
                .send();

        assertThat(result.getException()).isNull();
        assertThat(store.search(EmbeddingSearchRequest.builder().queryEmbedding(embedding).build()).matches())
                .extracting(EmbeddingMatch::embeddingId)
                .containsExactly(red);
    }
}
