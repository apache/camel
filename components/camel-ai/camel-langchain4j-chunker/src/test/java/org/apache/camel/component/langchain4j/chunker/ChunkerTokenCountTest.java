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
import java.util.concurrent.CopyOnWriteArrayList;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.model.TokenCountEstimator;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sizes in tokens, with an estimator bean that counts words and records what it is asked (no remote call), and with the
 * OpenAI estimator, which counts on the machine.
 */
class ChunkerTokenCountTest extends CamelTestSupport {

    private final WordCounter counter = new WordCounter();

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("wordCounter", counter);
    }

    @Test
    void theSizesAreCountedByTheEstimatorBean() {
        // at most 4 "tokens" (words) a segment
        List<?> segments = template.requestBody("direct:bean", ChunkerSplittersTest.FOXES, List.class);
        assertThat(segments).asInstanceOf(InstanceOfAssertFactories.LIST).containsExactly(
                "One red fox.", "Two red foxes.", "Three red foxes.", "Four red foxes.");
        // the estimator is asked about whole parts, also the paragraph that is larger than the limit: a remote
        // estimator receives the whole text
        assertThat(counter.texts).contains(ChunkerSplittersTest.FOXES);
    }

    @Test
    void openAiCountsTheTokensOfTheModelOnTheMachine() {
        List<?> segments = template.requestBody("direct:openai", ChunkerSplittersTest.FOXES, List.class);
        assertThat(segments).hasSizeGreaterThan(1);
        assertThat(String.join(" ", segments.stream().map(String::valueOf).toList()))
                .isEqualTo(ChunkerSplittersTest.FOXES);
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:bean")
                        .chunk(chunker().recursive().maxSegmentSize(4).tokenCountEstimator("#wordCounter").end());
                from("direct:openai")
                        .chunk(chunker().sentence().maxSegmentSize(8).tokenCountEstimator("open-ai")
                                .modelName("gpt-4o-mini").end());
            }
        };
    }

    /** Counts words as tokens and records the texts it counts. */
    static final class WordCounter implements TokenCountEstimator {
        final List<String> texts = new CopyOnWriteArrayList<>();

        @Override
        public int estimateTokenCountInText(String text) {
            texts.add(text);
            String trimmed = text.trim();
            return trimmed.isEmpty() ? 0 : trimmed.split("\\s+").length;
        }

        @Override
        public int estimateTokenCountInMessage(ChatMessage message) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int estimateTokenCountInMessages(Iterable<ChatMessage> messages) {
            throw new UnsupportedOperationException();
        }
    }
}
