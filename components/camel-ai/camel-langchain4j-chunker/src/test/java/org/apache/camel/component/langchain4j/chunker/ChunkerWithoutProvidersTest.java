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

import org.apache.camel.CamelContext;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.model.tokenizer.LangChain4jTokenizerDefinition;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * An application with this module only, without the modules of the token count estimators and the document parsers: the
 * surefire execution without-providers runs this test with them removed from the class path.
 */
@Tag("without-providers")
@SuppressWarnings("deprecation")
class ChunkerWithoutProvidersTest extends CamelTestSupport {

    @BeforeAll
    static void noProviders() {
        // the test is only meaningful without them
        for (String name : List.of("dev.langchain4j.model.openai.OpenAiTokenCountEstimator",
                "dev.langchain4j.model.azure.AzureOpenAiTokenCountEstimator",
                "dev.langchain4j.data.document.parser.apache.pdfbox.ApachePdfBoxDocumentParser",
                "dev.langchain4j.data.document.parser.apache.poi.ApachePoiDocumentParser")) {
            assertThatThrownBy(() -> Class.forName(name)).isInstanceOf(ClassNotFoundException.class);
        }
    }

    @Test
    void theChunkerCountsCharacters() {
        assertThat(template.requestBody("direct:chunker", ChunkerSplittersTest.FOXES, List.class)).containsExactly(
                "One red fox. Two red foxes.", "Two red foxes. Three red foxes.", "Four red foxes.");
    }

    @Test
    void theTokenizerEipStillWorks() {
        // the deprecated Tokenizer EIP, without a model name: one part per sentence, as before
        assertThat((String[]) template.requestBody("direct:tokenizer", ChunkerSplittersTest.FOXES)).containsExactly(
                "One red fox.", "Two red foxes.", "Three red foxes.", "Four red foxes.");
    }

    @Test
    void aMissingEstimatorNamesItsModule() {
        assertThatThrownBy(() -> start(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:openai").chunk(
                        chunker().recursive().maxSegmentSize(10).tokenCountEstimator("open-ai").modelName("gpt-4o-mini")
                                .end());
            }
        })).hasStackTraceContaining("needs the Maven dependency dev.langchain4j:langchain4j-open-ai");
    }

    @Test
    void aMissingParserNamesItsModule() {
        assertThatThrownBy(() -> start(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:pdf").chunk(chunker().recursive().maxSegmentSize(10).parser("apache-pdfbox").end());
            }
        })).hasStackTraceContaining(
                "needs the Maven dependency dev.langchain4j:langchain4j-document-parser-apache-pdfbox");
    }

    private static void start(RouteBuilder routes) throws Exception {
        try (CamelContext other = new DefaultCamelContext()) {
            other.addRoutes(routes);
            other.start();
        }
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:chunker").chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).end());
                from("direct:tokenizer").tokenize(tokenizer().bySentence().maxSegmentSize(32)
                        .using(LangChain4jTokenizerDefinition.TokenizerType.OPEN_AI).end());
            }
        };
    }
}
