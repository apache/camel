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

import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The six splitters in characters (no token count estimator, no provider): unlike the Tokenizer EIP (CAMEL-28330), the
 * size and the overlap apply, and a part that is too long is split further.
 */
class ChunkerSplittersTest extends CamelTestSupport {

    /** The example of CAMEL-28326: 60 characters, at most 32 per segment, at most 14 repeated. */
    static final String FOXES = "One red fox. Two red foxes. Three red foxes. Four red foxes.";

    static final String PARAGRAPHS = """
            First paragraph is short.

            Second paragraph is a bit longer. It has two sentences.
            And a second line.

            Third.""";

    @Test
    void recursiveRespectsTheSizeAndRepeatsWholeSentences() {
        List<String> segments = chunk("direct:recursive", FOXES);
        assertThat(segments).containsExactly(
                "One red fox. Two red foxes.", "Two red foxes. Three red foxes.", "Four red foxes.");
        assertThat(segments).allSatisfy(s -> assertThat(s.length()).isLessThanOrEqualTo(32));
    }

    @Test
    void everySplitterPacksPartsUpToTheSize() {
        List<String> expected = List.of(
                "One red fox. Two red foxes.", "Two red foxes. Three red foxes.", "Four red foxes.");
        assertThat(chunk("direct:paragraph", FOXES)).isEqualTo(expected);
        assertThat(chunk("direct:line", FOXES)).isEqualTo(expected);
        assertThat(chunk("direct:sentence", FOXES)).isEqualTo(expected);
        assertThat(chunk("direct:word", FOXES)).isEqualTo(expected);
        // characters: the overlap is still whole sentences
        assertThat(chunk("direct:character", FOXES))
                .containsExactly("One red fox. Two red foxes. Thre", "Three red foxes. Four red foxes.");
    }

    @Test
    void recursiveSplitsAParagraphThatIsTooLongByLinesThenSentences() {
        assertThat(chunk("direct:recursive40", PARAGRAPHS)).containsExactly(
                "First paragraph is short.", "Second paragraph is a bit longer.", "It has two sentences.",
                "And a second line.", "Third.");
    }

    @Test
    void paragraphSplitsAParagraphThatIsTooLongBySentences() {
        assertThat(chunk("direct:paragraph40", PARAGRAPHS)).containsExactly(
                "First paragraph is short.", "Second paragraph is a bit longer.",
                "It has two sentences. And a second line.", "Third.");
    }

    @Test
    void aWordThatIsTooLongIsSplitByCharacters() {
        assertThat(chunk("direct:word10", "Supercalifragilistic is long"))
                .containsExactly("Supercalif", "ragilistic", "is long");
        assertThat(chunk("direct:recursive10", "Supercalifragilistic is long"))
                .containsExactly("Supercalif", "ragilistic", "is long");
    }

    @Test
    void noOverlapByDefault() {
        assertThat(chunk("direct:noOverlap", FOXES))
                .containsExactly("One red fox. Two red foxes.", "Three red foxes. Four red foxes.");
    }

    @SuppressWarnings("unchecked")
    private List<String> chunk(String uri, String text) {
        return template.requestBody(uri, text, List.class);
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:recursive").chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).end());
                from("direct:paragraph").chunk(chunker().paragraph().maxSegmentSize(32).maxOverlap(14).end());
                from("direct:line").chunk(chunker().line().maxSegmentSize(32).maxOverlap(14).end());
                from("direct:sentence").chunk(chunker().sentence().maxSegmentSize(32).maxOverlap(14).end());
                from("direct:word").chunk(chunker().word().maxSegmentSize(32).maxOverlap(14).end());
                from("direct:character").chunk(chunker().character().maxSegmentSize(32).maxOverlap(14).end());
                from("direct:recursive40").chunk(chunker().recursive().maxSegmentSize(40).end());
                from("direct:paragraph40").chunk(chunker().paragraph().maxSegmentSize(40).end());
                from("direct:word10").chunk(chunker().word().maxSegmentSize(10).end());
                from("direct:recursive10").chunk(chunker().recursive().maxSegmentSize(10).end());
                from("direct:noOverlap").chunk(chunker().recursive().maxSegmentSize(32).end());
            }
        };
    }
}
