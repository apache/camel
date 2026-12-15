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
package org.apache.camel.component.langchain4j.chunker;

import java.util.List;

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.model.ChunkDefinition;
import org.apache.camel.model.chunker.DocumentSplitterDefinition;
import org.apache.camel.model.chunker.WordSplitterDefinition;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The model: a copy, as route templates make, has its own splitter and keeps the options of the step; its JSON schemas
 * are found at runtime.
 */
class ChunkDefinitionModelTest {

    @Test
    void theCopyHasItsOwnSplitter() {
        WordSplitterDefinition word = new DocumentSplitterDefinition.Builder<>(new WordSplitterDefinition())
                .maxSegmentSize(10).maxOverlap(2).tokenCountEstimator("open-ai").modelName("gpt-4o-mini")
                .parser("apache-pdfbox").textSegments().end();
        ChunkDefinition original = new ChunkDefinition(word);
        original.setId("chunk1");
        original.setDisabled("true");

        ChunkDefinition copy = original.copyDefinition();
        assertThat(copy.getId()).isEqualTo("chunk1");
        assertThat(copy.getDisabled()).isEqualTo("true");
        assertThat(copy.getSplitter()).isNotSameAs(word).isInstanceOf(WordSplitterDefinition.class);
        DocumentSplitterDefinition copied = copy.getSplitter();
        assertThat(copied.getMaxSegmentSize()).isEqualTo("10");
        assertThat(copied.getMaxOverlap()).isEqualTo("2");
        assertThat(copied.getTokenCountEstimator()).isEqualTo("open-ai");
        assertThat(copied.getModelName()).isEqualTo("gpt-4o-mini");
        assertThat(copied.getParser()).isEqualTo("apache-pdfbox");
        assertThat(copied.getTextSegments()).isEqualTo("true");

        copied.setMaxSegmentSize("20");
        assertThat(word.getMaxSegmentSize()).isEqualTo("10");
    }

    @Test
    void theJsonSchemasOfTheEipAreFoundAtRuntime() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            assertThat(context.getEipParameterJsonSchema("chunker")).contains("\"title\": \"Chunk\"");
            for (String splitter : List.of("recursive", "paragraph", "line", "sentence", "word", "character")) {
                assertThat(context.getEipParameterJsonSchema(splitter)).as(splitter)
                        .contains("\"name\": \"" + splitter + "\"").contains("maxSegmentSize");
            }
        }
    }
}
