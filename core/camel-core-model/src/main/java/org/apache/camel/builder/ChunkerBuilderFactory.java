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
package org.apache.camel.builder;

import org.apache.camel.model.chunker.CharacterSplitterDefinition;
import org.apache.camel.model.chunker.DocumentSplitterDefinition;
import org.apache.camel.model.chunker.LineSplitterDefinition;
import org.apache.camel.model.chunker.ParagraphSplitterDefinition;
import org.apache.camel.model.chunker.RecursiveSplitterDefinition;
import org.apache.camel.model.chunker.SentenceSplitterDefinition;
import org.apache.camel.model.chunker.WordSplitterDefinition;

/**
 * The document splitters of the Chunk EIP, for {@code chunk(chunker().recursive().maxSegmentSize(500).end())}.
 */
public class ChunkerBuilderFactory {

    /**
     * Splits by paragraphs, then lines, sentences, words and characters until the parts fit: the recommended splitter
     * for generic text.
     */
    public DocumentSplitterDefinition.Builder<RecursiveSplitterDefinition> recursive() {
        return new DocumentSplitterDefinition.Builder<>(new RecursiveSplitterDefinition());
    }

    /**
     * Splits by paragraphs; a paragraph that is too long is split by sentences.
     */
    public DocumentSplitterDefinition.Builder<ParagraphSplitterDefinition> paragraph() {
        return new DocumentSplitterDefinition.Builder<>(new ParagraphSplitterDefinition());
    }

    /**
     * Splits by lines; a line that is too long is split by sentences.
     */
    public DocumentSplitterDefinition.Builder<LineSplitterDefinition> line() {
        return new DocumentSplitterDefinition.Builder<>(new LineSplitterDefinition());
    }

    /**
     * Splits by sentences; a sentence that is too long is split by words.
     */
    public DocumentSplitterDefinition.Builder<SentenceSplitterDefinition> sentence() {
        return new DocumentSplitterDefinition.Builder<>(new SentenceSplitterDefinition());
    }

    /**
     * Splits by words; a word that is too long is split by characters.
     */
    public DocumentSplitterDefinition.Builder<WordSplitterDefinition> word() {
        return new DocumentSplitterDefinition.Builder<>(new WordSplitterDefinition());
    }

    /**
     * Splits by characters.
     */
    public DocumentSplitterDefinition.Builder<CharacterSplitterDefinition> character() {
        return new DocumentSplitterDefinition.Builder<>(new CharacterSplitterDefinition());
    }
}
