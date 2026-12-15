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
package org.apache.camel.component.langchain4j.ingest;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.output.Response;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BatchingEmbeddingModelTest {

    private static final List<TextSegment> SEGMENTS = List.of(TextSegment.from("alpha"), TextSegment.from("beta"),
            TextSegment.from("gamma"), TextSegment.from("delta"), TextSegment.from("epsilon"));

    @Test
    void batchesAreEmbeddedInOrderAndConcatenated() {
        List<Integer> batchSizes = new ArrayList<>();
        DeterministicEmbeddingModel delegate = new DeterministicEmbeddingModel(8) {
            @Override
            public Response<List<Embedding>> embedAll(List<TextSegment> segments) {
                batchSizes.add(segments.size());
                return super.embedAll(segments);
            }
        };
        BatchingEmbeddingModel batching = new BatchingEmbeddingModel(delegate, 2, "pipe", "doc");

        List<Embedding> embeddings = batching.embedAll(SEGMENTS).content();

        // no request carries more than the batch size
        assertThat(batchSizes).containsExactly(2, 2, 1);
        assertThat(embeddings).containsExactlyElementsOf(new DeterministicEmbeddingModel(8).embedAll(SEGMENTS).content());
        assertThat(batching.segmentsEmbedded()).isEqualTo(5);
    }

    @Test
    void batchAnsweredWithTheWrongCountFailsEvenIfTheTotalMatches() {
        // the first batch is answered one embedding short and the second one too many: concatenated,
        // the total is right and every later vector would sit under the wrong segment
        AtomicInteger calls = new AtomicInteger();
        DeterministicEmbeddingModel skewed = new DeterministicEmbeddingModel(8) {
            @Override
            public Response<List<Embedding>> embedAll(List<TextSegment> segments) {
                List<Embedding> embeddings = new ArrayList<>(super.embedAll(segments).content());
                if (calls.incrementAndGet() == 1) {
                    embeddings.remove(0);
                } else {
                    embeddings.add(embeddings.get(0));
                }
                return Response.from(embeddings);
            }
        };

        assertThatThrownBy(() -> new BatchingEmbeddingModel(skewed, 2, "pipe", "doc").embedAll(SEGMENTS.subList(0, 4)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Ingestion pipeline 'pipe': the embedding model returned 1 embeddings for a batch of 2"
                            + " segments of document 'doc'");
    }

    @Test
    void batchWithAMissingEmbeddingFails() {
        // the right count, but the second batch leaves its last slot empty
        DeterministicEmbeddingModel gappy = new DeterministicEmbeddingModel(8) {
            @Override
            public Response<List<Embedding>> embedAll(List<TextSegment> segments) {
                List<Embedding> embeddings = new ArrayList<>(super.embedAll(segments).content());
                if (segments.contains(SEGMENTS.get(3))) {
                    embeddings.set(embeddings.size() - 1, null);
                }
                return Response.from(embeddings);
            }
        };

        assertThatThrownBy(() -> new BatchingEmbeddingModel(gappy, 2, "pipe", "doc").embedAll(SEGMENTS))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Ingestion pipeline 'pipe': the embedding model returned no embedding for segment 3 of"
                            + " document 'doc'");
    }
}
