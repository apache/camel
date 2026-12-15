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
 * camel-langchain4j-embeddings into the message of a batch UPSERT. CAMEL-28342: it also turns the vectors and texts of
 * camel-openai embeddings into one.
 */
class PgVectorBatchEmbeddingsDataTypeTransformerTest {

    private static final float[] V1 = { 0.1f, 0.2f, 0.3f };
    private static final float[] V2 = { 0.4f, 0.5f, 0.6f };
    private static final List<Float> L1 = List.of(0.1f, 0.2f, 0.3f);
    private static final List<Float> L2 = List.of(0.4f, 0.5f, 0.6f);

    // the header of camel-openai by its name, not the constant of the transformer: a typo there fails the tests
    private static final String OPENAI_ORIGINAL_TEXT = "CamelOpenAIOriginalText";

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

    @Test
    void theVectorsAndTextsOfOpenAiBecomeTheRowsOfABatch() throws Exception {
        Exchange exchange = openAiExchange(List.of(L1, L2), List.of("one", "two"));
        exchange.getMessage().setHeader(PgVectorHeaders.METADATA, "{\"source\":\"doc.txt\"}");

        transformer.transform(exchange.getMessage(), DataType.ANY, DataType.ANY);

        List<?> body = exchange.getMessage().getBody(List.class);
        assertThat(body).hasSize(2);
        assertThat((float[]) body.get(0)).containsExactly(V1);
        assertThat((float[]) body.get(1)).containsExactly(V2);
        assertThat(exchange.getMessage().getHeader(PgVectorHeaders.TEXT_CONTENTS)).isEqualTo(List.of("one", "two"));
        // OpenAI gives no metadata per text: the CamelPgVectorMetadata header is the metadata of every row
        assertThat(exchange.getMessage().getHeaders()).doesNotContainKey(PgVectorHeaders.METADATAS);
        assertThat(exchange.getMessage().getHeader(PgVectorHeaders.METADATA)).isEqualTo("{\"source\":\"doc.txt\"}");
        // the producer generates the ids that are not set
        assertThat(exchange.getMessage().getHeader(PgVectorHeaders.RECORD_IDS)).isNull();
    }

    @Test
    void theVectorOfASingleTextOfOpenAiIsABatchOfOne() throws Exception {
        // what openai embeddings returns for a List of one text, and for a String body
        Exchange exchange = transformOpenAi(L1, "only");

        assertThat(exchange.getMessage().getBody(List.class)).singleElement()
                .satisfies(vector -> assertThat((float[]) vector).containsExactly(V1));
        assertThat(exchange.getMessage().getHeader(PgVectorHeaders.TEXT_CONTENTS)).isEqualTo(List.of("only"));

        // another number, such as the Double of a JSON array, is converted
        assertThat(transformOpenAi(List.of(0.1d, 0.2d, 0.3d), "only").getMessage().getBody(List.class)).singleElement()
                .satisfies(vector -> assertThat((float[]) vector).containsExactly(V1));

        // the shape of the body and of the header are read apart: a List of one is one as well
        assertThat(transformOpenAi(L1, List.of("only")).getMessage().getBody(List.class)).singleElement()
                .satisfies(vector -> assertThat((float[]) vector).containsExactly(V1));
        assertThat(transformOpenAi(List.of(L1), "only").getMessage().getBody(List.class)).singleElement()
                .satisfies(vector -> assertThat((float[]) vector).containsExactly(V1));
    }

    @Test
    void theIdsOfTheRouteAreKeptAndTheMetadatasOfAnEarlierBatchRemovedForOpenAi() throws Exception {
        Exchange exchange = openAiExchange(List.of(L1, L2), List.of("one", "two"));
        exchange.getMessage().setHeader(PgVectorHeaders.RECORD_IDS, List.of("doc-1#0", "doc-1#1"));
        exchange.getMessage().setHeader(PgVectorHeaders.METADATAS, List.of("{\"chunk\":0}", "{\"chunk\":1}"));

        transformer.transform(exchange.getMessage(), DataType.ANY, DataType.ANY);

        assertThat(exchange.getMessage().getHeader(PgVectorHeaders.RECORD_IDS)).isEqualTo(List.of("doc-1#0", "doc-1#1"));
        assertThat(exchange.getMessage().getHeaders()).doesNotContainKey(PgVectorHeaders.METADATAS);
    }

    @Test
    void theTextsOfOpenAiMustMatchTheVectors() {
        assertThatThrownBy(() -> transformOpenAi(List.of(L1, L2), List.of("one")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The body has 2 vectors, but the CamelOpenAIOriginalText header has 1 texts");
        assertThatThrownBy(() -> transformOpenAi(List.of(L1, L2), "one"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The body has 2 vectors, but the CamelOpenAIOriginalText header has 1 texts");
        // a response with one embedding for two texts, which openai embeddings keeps as a List of one vector
        assertThatThrownBy(() -> transformOpenAi(List.of(L1), List.of("one", "two")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The body has 1 vectors, but the CamelOpenAIOriginalText header has 2 texts");
        assertThatThrownBy(() -> transformOpenAi(L1, List.of("one", "two")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The body has 1 vectors, but the CamelOpenAIOriginalText header has 2 texts");
        assertThatThrownBy(() -> transformOpenAi(List.of(L1), List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The body has 1 vectors, but the CamelOpenAIOriginalText header has 0 texts");
    }

    @Test
    void anOutputThatIsNotTheOneOfOpenAiFails() {
        // a single text with no embedding in the response
        assertThatThrownBy(() -> transformOpenAi(List.of(), "one"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The body is an empty List: there is no embedding to store");
        assertThatThrownBy(() -> transformOpenAi("one", "one"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The body is a java.lang.String, but after the openai component it must be the vectors of"
                            + " the texts, a List of List of Float, or the vector of a single text, a List of Float");
        assertThatThrownBy(() -> transformOpenAi(V1, "one"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("The body is a [F, but after the openai component");
        assertThatThrownBy(() -> transformOpenAi(List.of(List.of(), L1), List.of("one", "two")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The vector at index 0 of the body is empty");
        assertThatThrownBy(() -> transformOpenAi(List.of(L1, 0.5f), List.of("one", "two")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The element at index 1 of the body is a java.lang.Float, but each element of a List of"
                            + " vectors must be a List of numbers");
        assertThatThrownBy(() -> transformOpenAi(List.of(L1, Arrays.asList(0.4f, null)), List.of("one", "two")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The element at index 1 of the vector at index 1 of the body is null, not a number");
        assertThatThrownBy(() -> transformOpenAi(List.of(0.1f, "0.2"), "one"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The element at index 1 of the vector in the body is a java.lang.String, not a number");

        // the texts and the vectors are paired by their index, which a Set does not have
        assertThatThrownBy(() -> transformOpenAi(List.of(L1), Set.of("one")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("The CamelOpenAIOriginalText header is a java.util.")
                .hasMessageEndingWith(", but it must be the text, or the List of the texts, that were embedded");
        assertThatThrownBy(() -> transformOpenAi(List.of(L1, L2), List.of("one", 2)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The element at index 1 of the CamelOpenAIOriginalText header is a java.lang.Integer, not a"
                            + " java.lang.String");
    }

    @Test
    void withoutTheHeadersOfLangChain4jOrOpenAiItFails() {
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody(List.of(L1, L2));

        assertThatThrownBy(() -> transformer.transform(exchange.getMessage(), DataType.ANY, DataType.ANY))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Missing the headers of the embeddings: this transformer reads the"
                            + " CamelLangChain4jEmbeddingsEmbeddings and CamelLangChain4jEmbeddingsTextSegments headers"
                            + " that the langchain4j-embeddings component sets for a List body, or the"
                            + " CamelOpenAIOriginalText header of the embeddings operation of the openai component."
                            + " Ensure one of these components is called before this transformer.");
        // a header set to null is not set
        Exchange nulls = exchange(null, null);
        nulls.getMessage().setHeader(OPENAI_ORIGINAL_TEXT, null);
        assertThatThrownBy(() -> transformer.transform(nulls.getMessage(), DataType.ANY, DataType.ANY))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Missing the headers of the embeddings");
    }

    @Test
    void theHeadersOfLangChain4jComeBeforeTheOnesOfOpenAi() throws Exception {
        Exchange exchange = exchange(List.of(new Embedding(V1)), List.of(TextSegment.from("langchain4j")));
        exchange.getMessage().setBody(L2);
        exchange.getMessage().setHeader(OPENAI_ORIGINAL_TEXT, "openai");

        transformer.transform(exchange.getMessage(), DataType.ANY, DataType.ANY);

        assertThat(exchange.getMessage().getBody(List.class)).singleElement()
                .satisfies(vector -> assertThat((float[]) vector).containsExactly(V1));
        assertThat(exchange.getMessage().getHeader(PgVectorHeaders.TEXT_CONTENTS)).isEqualTo(List.of("langchain4j"));

        // one LangChain4j header is enough: its missing counterpart fails, rather than the output of OpenAI being stored
        Exchange noSegments = openAiExchange(List.of(L1), List.of("openai"));
        noSegments.getMessage().setHeader(CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_EMBEDDINGS, List.of(new Embedding(V1)));
        assertThatThrownBy(() -> transformer.transform(noSegments.getMessage(), DataType.ANY, DataType.ANY))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Missing text segments header 'CamelLangChain4jEmbeddingsTextSegments'");
        Exchange noEmbeddings = openAiExchange(List.of(L1), List.of("openai"));
        noEmbeddings.getMessage().setHeader(CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_TEXT_SEGMENTS,
                List.of(TextSegment.from("langchain4j")));
        assertThatThrownBy(() -> transformer.transform(noEmbeddings.getMessage(), DataType.ANY, DataType.ANY))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Missing embeddings header 'CamelLangChain4jEmbeddingsEmbeddings'");
    }

    private Exchange transformOpenAi(Object body, Object texts) throws Exception {
        Exchange exchange = openAiExchange(body, texts);
        transformer.transform(exchange.getMessage(), DataType.ANY, DataType.ANY);
        return exchange;
    }

    private Exchange openAiExchange(Object body, Object texts) {
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody(body);
        exchange.getMessage().setHeader(OPENAI_ORIGINAL_TEXT, texts);
        return exchange;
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
