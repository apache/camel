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
package org.apache.camel.dsl.yaml;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Properties;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentParser;
import dev.langchain4j.data.segment.TextSegment;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.model.ChunkDefinition;
import org.apache.camel.model.chunker.DocumentSplitterDefinition;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.ResourceHelper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The Chunk EIP in the YAML DSL, run with camel-langchain4j-chunker. This test lives next to the YAML loader because a
 * test dependency from camel-langchain4j-chunker back to camel-yaml-dsl cycles through camel-allcomponents and
 * camel-catalog.
 */
class ChunkerYamlTest {

    private static final String FOXES = "One red fox. Two red foxes. Three red foxes. Four red foxes.";

    @ParameterizedTest
    @ValueSource(strings = { "recursive", "paragraph", "line", "sentence", "word", "character" })
    void eachSplitter(String splitter) throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            load(context, """
                    - route:
                        id: chunked
                        from:
                          uri: direct:start
                          steps:
                            - chunker:
                                id: chunk1
                                %s:
                                  maxSegmentSize: 32
                                  maxOverlap: 14
                    """.formatted(splitter));
            context.start();

            ChunkDefinition chunk = (ChunkDefinition) context.getRouteDefinition("chunked").getOutputs().get(0);
            assertThat(chunk.getId()).isEqualTo("chunk1");
            assertThat(chunk.getSplitter().splitterName()).isEqualTo(splitter);
            List<?> segments = context.createProducerTemplate().requestBody("direct:start", FOXES, List.class);
            assertThat(segments).isNotEmpty().allSatisfy(s -> assertThat((String) s).hasSizeLessThanOrEqualTo(32));
        }
    }

    @Test
    void theOptionsAndThePatternsOfTheDocumentation() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            Properties properties = new Properties();
            properties.setProperty("chunk.size", "32");
            properties.setProperty("chunk.overlap", "14");
            context.getPropertiesComponent().setInitialProperties(properties);
            context.getRegistry().bind("myParser", (DocumentParser) ChunkerYamlTest::parse);
            load(context, """
                    - route:
                        id: one-at-a-time
                        from:
                          uri: direct:split
                          steps:
                            - chunker:
                                recursive:
                                  maxSegmentSize: "{{chunk.size}}"
                                  maxOverlap: "{{chunk.overlap}}"
                                  parser: "#myParser"
                            - split:
                                simple: "${body}"
                                steps:
                                  - to: mock:segment
                    - route:
                        id: all-at-once
                        from:
                          uri: direct:batch
                          steps:
                            - chunker:
                                sentence:
                                  maxSegmentSize: 32
                                  textSegments: true
                            - filter:
                                simple: "${body.size()} > 0"
                                steps:
                                  - to: mock:batch
                    """);
            context.start();

            DocumentSplitterDefinition recursive
                    = ((ChunkDefinition) context.getRouteDefinition("one-at-a-time").getOutputs().get(0)).getSplitter();
            assertThat(recursive.getMaxSegmentSize()).isEqualTo("{{chunk.size}}");
            assertThat(recursive.getParser()).isEqualTo("#myParser");

            ProducerTemplate template = context.createProducerTemplate();
            MockEndpoint segment = context.getEndpoint("mock:segment", MockEndpoint.class);
            segment.expectedBodiesReceived("One red fox. Two red foxes.", "Two red foxes. Three red foxes.",
                    "Four red foxes.");
            template.sendBody("direct:split", FOXES.getBytes());
            segment.assertIsSatisfied();

            MockEndpoint batch = context.getEndpoint("mock:batch", MockEndpoint.class);
            batch.expectedMessageCount(1);
            template.sendBody("direct:batch", FOXES);
            template.sendBody("direct:batch", "   ");
            batch.assertIsSatisfied();
            assertThat(batch.getReceivedExchanges().get(0).getMessage().getBody(List.class))
                    .extracting(s -> ((TextSegment) s).metadata().getString("index"))
                    .containsExactly("0", "1");
        }
    }

    @Test
    void exactlyOneSplitterIsRequired() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            load(context, """
                    - route:
                        from:
                          uri: direct:start
                          steps:
                            - chunker:
                                id: noSplitter
                    """);
            assertThatThrownBy(context::start).hasStackTraceContaining("splitter");
        }
    }

    private static Document parse(InputStream stream) {
        try {
            return Document.from(new String(stream.readAllBytes()));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void load(DefaultCamelContext context, String yaml) throws Exception {
        PluginHelper.getRoutesLoader(context).loadRoutes(ResourceHelper.fromString("chunker.yaml", yaml));
    }
}
