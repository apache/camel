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

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.langchain4j.embeddings.LangChain4jEmbeddingsHeaders;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LangChain4jEmbeddingStoreMissingStoreTest extends CamelTestSupport {

    @Test
    void failsAtStartWithoutStore() {
        assertThatThrownBy(this::addSearchRoute)
                .rootCause()
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("embeddingStore")
                .hasMessageContaining("embeddingStoreFactory");
    }

    @Test
    void failsAtStartWhenFactoryCreatesNoStore() {
        component().getConfiguration().setEmbeddingStoreFactory(new StubFactory(null));

        assertThatThrownBy(this::addSearchRoute)
                .rootCause()
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("embeddingStoreFactory");
    }

    @Test
    void startsWithFactoryOnly() throws Exception {
        StubFactory factory = new StubFactory(new InMemoryEmbeddingStore<>());
        component().getConfiguration().setEmbeddingStoreFactory(factory);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:add").to("langchain4j-embeddingstore:test?action=ADD");
            }
        });

        Object id = template.requestBodyAndHeader("direct:add", null, LangChain4jEmbeddingsHeaders.EMBEDDING,
                Embedding.from(new float[] { 1 }));

        assertThat(id).isInstanceOf(String.class);
        assertThat(factory.getCamelContext()).isSameAs(context);
    }

    private LangChain4jEmbeddingStoreComponent component() {
        return context.getComponent(LangChain4jEmbeddingStore.SCHEME, LangChain4jEmbeddingStoreComponent.class);
    }

    private void addSearchRoute() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:search").to("langchain4j-embeddingstore:test?action=SEARCH");
            }
        });
    }

    private static final class StubFactory implements EmbeddingStoreFactory {
        private final EmbeddingStore<?> store;
        private CamelContext camelContext;

        StubFactory(EmbeddingStore<?> store) {
            this.store = store;
        }

        @Override
        public EmbeddingStore createEmbeddingStore() {
            return store;
        }

        @Override
        public CamelContext getCamelContext() {
            return camelContext;
        }

        @Override
        public void setCamelContext(CamelContext camelContext) {
            this.camelContext = camelContext;
        }
    }
}
