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
package org.apache.camel.component.pgvector.transform;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import org.apache.camel.Exchange;
import org.apache.camel.ai.CamelLangchain4jAttributes;
import org.apache.camel.component.pgvector.PgVectorHeaders;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeTransformer;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CAMEL-28229: the pgvector:batch-embeddings transformer turns the embeddings and text segments of a List body of
 * camel-langchain4j-embeddings into the message of a batch UPSERT.
 */
class PgVectorBatchEmbeddingsDataTypeTransformerTest {

    private static final float[] V1 = { 0.1f, 0.2f, 0.3f };
    private static final float[] V2 = { 0.4f, 0.5f, 0.6f };

    private final DefaultCamelContext context = new DefaultCamelContext();
    private final PgVectorBatchEmbeddingsDataTypeTransformer transformer = new PgVectorBatchEmbeddingsDataTypeTransformer();

    @AfterEach
    void closeContext() throws Exception {
        context.close();
    }

    @Test
    void theNameAndBodyTypes() {
        assertThat(PgVectorBatchEmbeddingsDataTypeTransformer.class.getAnnotation(DataTypeTransformer.class).name())
                .isEqualTo("pgvector:batch-embeddings");
        BodyTypes bodyTypes = PgVectorBatchEmbeddingsDataTypeTransformer.class.getAnnotation(BodyTypes.class);
        assertThat(bodyTypes.transformerIn().value()).containsExactly(Carrier.ANY);
        assertThat(bodyTypes.transformerOut().value()).containsExactly(Carrier.LIST);
        assertThat(bodyTypes.transformerOut().javaType()).isEqualTo("java.util.List<float[]>");
    }

    @Test
    void theEmbeddingsAndSegmentsBecomeTheRowsOfABatch() throws Exception {
        Exchange exchange = exchange(List.of(new Embedding(V1), new Embedding(V2)),
                List.of(TextSegment.from("one", Metadata.from("source", "doc.txt").put("page", 2)), TextSegment.from("two")));
        exchange.getMessage().setBody(List.of("one", "two"));

        transformer.transform(exchange.getMessage(), DataType.ANY, DataType.ANY);

        List<?> body = exchange.getMessage().getBody(List.class);
        assertThat(body).hasSize(2);
        assertThat((float[]) body.get(0)).containsExactly(V1);
        assertThat((float[]) body.get(1)).containsExactly(V2);
        assertThat(exchange.getMessage().getHeader(PgVectorHeaders.TEXT_CONTENTS)).isEqualTo(List.of("one", "two"));
        List<?> metadata = exchange.getMessage().getHeader(PgVectorHeaders.METADATAS, List.class);
        assertThat(metadata).hasSize(2);
        assertThat(metadata.get(0)).isIn("{\"source\":\"doc.txt\",\"page\":2}", "{\"page\":2,\"source\":\"doc.txt\"}");
        // a segment without metadata has none, so the row takes the CamelPgVectorMetadata header, if any
        assertThat(metadata.get(1)).isNull();
        // the producer generates the ids that are not set
        assertThat(exchange.getMessage().getHeader(PgVectorHeaders.RECORD_IDS)).isNull();
    }

    @Test
    void theIdsOfTheRouteAreKept() throws Exception {
        Exchange exchange = exchange(List.of(new Embedding(V1)), List.of(TextSegment.from("one")));
        exchange.getMessage().setHeader(PgVectorHeaders.RECORD_IDS, List.of("doc-1#0"));

        transformer.transform(exchange.getMessage(), DataType.ANY, DataType.ANY);

        assertThat(exchange.getMessage().getHeader(PgVectorHeaders.RECORD_IDS)).isEqualTo(List.of("doc-1#0"));
    }

    @Test
    void theEmbeddingsAndTheSegmentsAreRequiredAndPaired() {
        assertThatThrownBy(() -> transform(null, List.of(TextSegment.from("one"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Missing embeddings header 'CamelLangChain4jEmbeddingsEmbeddings'");

        assertThatThrownBy(() -> transform(List.of(new Embedding(V1)), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Missing text segments header 'CamelLangChain4jEmbeddingsTextSegments'");

        assertThatThrownBy(() -> transform(List.of(new Embedding(V1), new Embedding(V2)), List.of(TextSegment.from("one"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The CamelLangChain4jEmbeddingsEmbeddings header has 2 elements, but the"
                            + " CamelLangChain4jEmbeddingsTextSegments header has 1");

        assertThatThrownBy(() -> transform(List.of(V1), List.of(TextSegment.from("one"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The element at index 0 of the CamelLangChain4jEmbeddingsEmbeddings header is a [F, not a"
                            + " dev.langchain4j.data.embedding.Embedding");

        assertThatThrownBy(() -> transform(List.of(), List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The CamelLangChain4jEmbeddingsEmbeddings header is empty: there is no embedding to store");

        // the vectors and the segments are paired by their index, which a Set does not have
        Exchange set = exchange(null, List.of(TextSegment.from("one")));
        set.getMessage().setHeader(CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_EMBEDDINGS, Set.of(new Embedding(V1)));
        assertThatThrownBy(() -> transformer.transform(set.getMessage(), DataType.ANY, DataType.ANY))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("The CamelLangChain4jEmbeddingsEmbeddings header is a java.util.")
                .hasMessageEndingWith(", but it must be a List");

        assertThatThrownBy(() -> transform(List.of(new Embedding(V1)), Arrays.asList((Object) null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The element at index 0 of the CamelLangChain4jEmbeddingsTextSegments header is null, not a"
                            + " dev.langchain4j.data.segment.TextSegment");
    }

    @Test
    void theMetadataIsJsonAndANulFailsWithTheIndexOfTheSegment() throws Exception {
        Exchange exchange = transform(List.of(new Embedding(V1)),
                List.of(TextSegment.from("one", Metadata.from("title\u001f", "a\"b\nc"))));
        assertThat(exchange.getMessage().getHeader(PgVectorHeaders.METADATAS))
                .isEqualTo(List.of("{\"title\\u001f\":\"a\\\"b\\nc\"}"));

        assertThatThrownBy(() -> transform(List.of(new Embedding(V1), new Embedding(V2)),
                List.of(TextSegment.from("one"), TextSegment.from("two", Metadata.from("author", "a\u0000b")))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The value of the metadata key 'author' of the text segment at index 1 has a NUL character"
                            + " (U+0000), which PostgreSQL jsonb cannot store");
    }

    @Test
    void aNumberThatJsonCannotWriteFailsWithTheIndexOfTheSegment() throws Exception {
        // NaN and the infinities are not JSON numbers: every later metadata::jsonb filter that reaches the row would fail
        assertThatThrownBy(() -> transform(List.of(new Embedding(V1), new Embedding(V2)),
                List.of(TextSegment.from("one"), TextSegment.from("two", new Metadata().put("score", Double.NaN)))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The value of the metadata key 'score' of the text segment at index 1 is NaN, which is not a"
                            + " JSON number");
        assertThatThrownBy(() -> transform(List.of(new Embedding(V1)),
                List.of(TextSegment.from("one", new Metadata().put("score", Float.NEGATIVE_INFINITY)))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The value of the metadata key 'score' of the text segment at index 0 is -Infinity, which is"
                            + " not a JSON number");

        Exchange exchange = transform(List.of(new Embedding(V1)),
                List.of(TextSegment.from("one", new Metadata().put("score", 0.5d).put("rank", 2.5f))));
        assertThat(exchange.getMessage().getHeader(PgVectorHeaders.METADATAS, List.class)).singleElement()
                .satisfies(json -> assertThat(Jsoner.deserialize((String) json)).isInstanceOf(JsonObject.class));
    }

    private Exchange transform(List<?> embeddings, List<?> segments) throws Exception {
        Exchange exchange = exchange(embeddings, segments);
        transformer.transform(exchange.getMessage(), DataType.ANY, DataType.ANY);
        return exchange;
    }

    private Exchange exchange(List<?> embeddings, List<?> segments) {
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader(CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_EMBEDDINGS, embeddings);
        exchange.getMessage().setHeader(CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_TEXT_SEGMENTS, segments);
        return exchange;
    }
}
