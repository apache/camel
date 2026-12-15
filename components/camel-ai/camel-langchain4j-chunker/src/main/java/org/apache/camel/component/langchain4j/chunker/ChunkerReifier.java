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

import dev.langchain4j.data.document.DocumentParser;
import dev.langchain4j.data.document.DocumentSplitter;
import dev.langchain4j.data.document.splitter.DocumentByCharacterSplitter;
import dev.langchain4j.data.document.splitter.DocumentByLineSplitter;
import dev.langchain4j.data.document.splitter.DocumentByParagraphSplitter;
import dev.langchain4j.data.document.splitter.DocumentBySentenceSplitter;
import dev.langchain4j.data.document.splitter.DocumentByWordSplitter;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.model.TokenCountEstimator;
import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.model.ChunkDefinition;
import org.apache.camel.model.chunker.DocumentSplitterDefinition;
import org.apache.camel.reifier.ProcessorReifier;

/**
 * Creates the processor of the Chunk EIP from its model: the options are checked here, so a wrong one fails the start
 * of the route rather than the first message.
 */
public class ChunkerReifier extends ProcessorReifier<ChunkDefinition> {

    public ChunkerReifier(Route route, ChunkDefinition definition) {
        super(route, definition);
    }

    @Override
    public Processor createProcessor() throws Exception {
        DocumentSplitterDefinition def = definition.getSplitter();
        if (def == null) {
            throw new IllegalArgumentException(
                    "The chunker needs a document splitter: recursive, paragraph, line, sentence, word or character");
        }
        String name = def.splitterName();
        Integer maxSegmentSize = parseInt(def.getMaxSegmentSize());
        if (maxSegmentSize == null) {
            throw new IllegalArgumentException("The " + name + " splitter of the chunker needs maxSegmentSize");
        }
        if (maxSegmentSize <= 0) {
            throw new IllegalArgumentException(
                    "The maxSegmentSize of the chunker must be greater than 0, but is " + maxSegmentSize);
        }
        int maxOverlap = parseInt(def.getMaxOverlap(), 0);
        if (maxOverlap < 0 || maxOverlap >= maxSegmentSize) {
            throw new IllegalArgumentException(
                    "The maxOverlap of the chunker must be 0 or more and smaller than maxSegmentSize (" + maxSegmentSize
                                               + "), but is " + maxOverlap);
        }
        TokenCountEstimator estimator = TokenCountEstimators.resolve(camelContext,
                parseString(def.getTokenCountEstimator()), parseString(def.getModelName()));
        DocumentParser parser = DocumentParsers.resolve(camelContext, parseString(def.getParser()));
        boolean textSegments = parseBoolean(def.getTextSegments(), false);

        ChunkerProcessor answer
                = new ChunkerProcessor(name, splitter(name, maxSegmentSize, maxOverlap, estimator), parser, textSegments);
        answer.setDisabled(isDisabled(camelContext, definition));
        return answer;
    }

    static DocumentSplitter splitter(String name, int maxSegmentSize, int maxOverlap, TokenCountEstimator estimator) {
        return switch (name) {
            case "recursive" -> DocumentSplitters.recursive(maxSegmentSize, maxOverlap, estimator);
            case "paragraph" -> new DocumentByParagraphSplitter(maxSegmentSize, maxOverlap, estimator);
            case "line" -> new DocumentByLineSplitter(maxSegmentSize, maxOverlap, estimator);
            case "sentence" -> new DocumentBySentenceSplitter(maxSegmentSize, maxOverlap, estimator);
            case "word" -> new DocumentByWordSplitter(maxSegmentSize, maxOverlap, estimator);
            case "character" -> new DocumentByCharacterSplitter(maxSegmentSize, maxOverlap, estimator);
            default -> throw new IllegalArgumentException("Unknown document splitter of the chunker: " + name);
        };
    }
}
