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
package org.apache.camel.component.langchain4j.tokenizer;

import java.net.URL;
import java.util.Collections;
import java.util.List;

import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.tokenizer.LangChain4jTokenizerDefinition;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * An application that has this deprecated module, alone or together with camel-langchain4j-chunker, which it depends on
 * (the class path is the same): both the Tokenizer EIP and the Chunk EIP work, and each implementation is registered
 * once, by camel-langchain4j-chunker.
 */
@SuppressWarnings("deprecation")
public class TokenizerCompatibilityTest extends CamelTestSupport {

    private static final String TEXT = "One red fox. Two red foxes. Three red foxes. Four red foxes.";

    @Test
    public void testTheTokenizerEip() {
        assertArrayEquals(new String[] { "One red fox.", "Two red foxes.", "Three red foxes.", "Four red foxes." },
                (String[]) template.requestBody("direct:tokenizer", TEXT));
    }

    @Test
    public void testTheChunkerEip() {
        assertEquals(List.of("One red fox. Two red foxes.", "Two red foxes. Three red foxes.", "Four red foxes."),
                template.requestBody("direct:chunker", TEXT));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "META-INF/services/org/apache/camel/tokenizer/langChain4jCharacterTokenizer",
            "META-INF/services/org/apache/camel/tokenizer/langChain4jLineTokenizer",
            "META-INF/services/org/apache/camel/tokenizer/langChain4jParagraphTokenizer",
            "META-INF/services/org/apache/camel/tokenizer/langChain4jSentenceTokenizer",
            "META-INF/services/org/apache/camel/tokenizer/langChain4jWordTokenizer",
            "META-INF/services/org/apache/camel/model/ChunkDefinition" })
    public void testEachServiceIsRegisteredOnce(String service) throws Exception {
        List<URL> found = Collections.list(getClass().getClassLoader().getResources(service));
        assertEquals(1, found.size(), () -> service + " found " + found);
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:tokenizer").tokenize(tokenizer().bySentence().maxSegmentSize(32)
                        .using(LangChain4jTokenizerDefinition.TokenizerType.OPEN_AI).end());
                from("direct:chunker").chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).end());
            }
        };
    }
}
