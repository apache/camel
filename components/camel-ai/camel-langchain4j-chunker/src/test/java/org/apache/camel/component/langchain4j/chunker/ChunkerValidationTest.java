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

import java.util.Properties;
import java.util.function.Consumer;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.model.ChunkDefinition;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.chunker.DocumentSplitterDefinition;
import org.apache.camel.model.chunker.ParagraphSplitterDefinition;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The options are checked when the route starts, after the property placeholders are resolved, rather than when the
 * first message comes (CAMEL-28330: LangChain4j accepts an overlap equal to the size and then fails on each message).
 */
class ChunkerValidationTest {

    @Test
    void overlapEqualToTheSizeFailsTheStart() {
        assertStartFails(b -> b.maxSegmentSize(4).maxOverlap(4),
                "The maxOverlap of the chunker must be 0 or more and smaller than maxSegmentSize (4), but is 4");
    }

    @Test
    void overlapLargerThanTheSizeFailsTheStart() {
        assertStartFails(b -> b.maxSegmentSize(4).maxOverlap(5), "smaller than maxSegmentSize (4), but is 5");
    }

    @Test
    void negativeOverlapFailsTheStart() {
        assertStartFails(b -> b.maxSegmentSize(4).maxOverlap(-1), "must be 0 or more");
    }

    @Test
    void aSizeOfZeroFailsTheStart() {
        assertStartFails(b -> b.maxSegmentSize(0), "The maxSegmentSize of the chunker must be greater than 0, but is 0");
    }

    @Test
    void aMissingSizeFailsTheStart() {
        assertStartFails(b -> b.maxOverlap(1), "The paragraph splitter of the chunker needs maxSegmentSize");
    }

    @Test
    void placeholdersAreResolvedBeforeTheCheck() {
        assertStartFails(b -> b.maxSegmentSize("{{size}}").maxOverlap("{{overlap}}"),
                "smaller than maxSegmentSize (10), but is 10");
    }

    @Test
    void aSplitterIsRequired() {
        assertThatThrownBy(() -> start(new ChunkDefinition()))
                .satisfies(e -> assertThat(rootMessage(e)).contains("The chunker needs a document splitter"));
    }

    @Test
    void modelNameWithoutTokenCountEstimatorFailsTheStart() {
        assertStartFails(b -> b.maxSegmentSize(10).modelName("gpt-4o-mini"),
                "The modelName 'gpt-4o-mini' of the chunker needs tokenCountEstimator open-ai or azure-open-ai");
    }

    @Test
    void namedTokenCountEstimatorWithoutModelNameFailsTheStart() {
        assertStartFails(b -> b.maxSegmentSize(10).tokenCountEstimator("open-ai"),
                "The tokenCountEstimator open-ai of the chunker needs modelName");
    }

    @Test
    void unknownTokenCountEstimatorFailsTheStart() {
        assertStartFails(b -> b.maxSegmentSize(10).tokenCountEstimator("qwen").modelName("qwen-max"),
                "Unknown tokenCountEstimator 'qwen' of the chunker");
    }

    @Test
    void unknownModelNameFailsTheStart() {
        assertStartFails(b -> b.maxSegmentSize(10).tokenCountEstimator("open-ai").modelName("no-such-model"),
                "The tokenCountEstimator open-ai of the chunker does not know the encoding of the model 'no-such-model'");
    }

    @Test
    void beanEstimatorWithModelNameFailsTheStart() {
        assertStartFails(b -> b.maxSegmentSize(10).tokenCountEstimator("#counter").modelName("gpt-4o-mini"),
                "modelName is only for open-ai and azure-open-ai");
    }

    @Test
    void unknownParserFailsTheStart() {
        assertStartFails(b -> b.maxSegmentSize(10).parser("apache-pdf"), "Unknown parser 'apache-pdf' of the chunker");
    }

    @Test
    void parserModuleMissingFailsTheStartNamingTheModule() {
        // the Tika parser of LangChain4j is not on the class path of these tests
        assertStartFails(b -> b.maxSegmentSize(10).parser("apache-tika"),
                "The parser 'apache-tika' of the chunker needs the Maven dependency"
                                                                          + " dev.langchain4j:langchain4j-document-parser-apache-tika");
    }

    @Test
    void aParserBeanOfAnotherTypeFailsTheStart() {
        assertStartFails(b -> b.maxSegmentSize(10).parser("#notAParser"),
                "The parser #notAParser of the chunker is not a LangChain4j DocumentParser");
    }

    @Test
    void anEstimatorBeanOfAnotherTypeFailsTheStart() {
        assertStartFails(b -> b.maxSegmentSize(10).tokenCountEstimator("#notAParser"),
                "The tokenCountEstimator #notAParser of the chunker is not a LangChain4j TokenCountEstimator");
    }

    @Test
    void missingParserBeanFailsTheStart() {
        assertThatThrownBy(() -> startParagraph(b -> b.maxSegmentSize(10).parser("#noSuchParser")))
                .satisfies(e -> assertThat(rootMessage(e)).contains("noSuchParser"));
    }

    private static void assertStartFails(
            Consumer<DocumentSplitterDefinition.Builder<ParagraphSplitterDefinition>> options, String message) {
        assertThatThrownBy(() -> startParagraph(options))
                .satisfies(e -> assertThat(rootMessage(e)).contains(message));
    }

    private static void startParagraph(Consumer<DocumentSplitterDefinition.Builder<ParagraphSplitterDefinition>> options)
            throws Exception {
        DocumentSplitterDefinition.Builder<ParagraphSplitterDefinition> builder
                = new DocumentSplitterDefinition.Builder<>(new ParagraphSplitterDefinition());
        options.accept(builder);
        start(new ChunkDefinition(builder.end()));
    }

    private static void start(ChunkDefinition chunk) throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            Properties properties = new Properties();
            properties.setProperty("size", "10");
            properties.setProperty("overlap", "10");
            context.getPropertiesComponent().setInitialProperties(properties);
            context.getRegistry().bind("notAParser", new Object());
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    RouteDefinition route = from("direct:start");
                    route.addOutput(chunk);
                }
            });
            context.start();
        }
    }

    /** The messages of the exception and its causes. */
    private static String rootMessage(Throwable e) {
        StringBuilder messages = new StringBuilder();
        for (Throwable t = e; t != null; t = t.getCause()) {
            messages.append(t.getMessage()).append('\n');
        }
        return messages.toString();
    }
}
