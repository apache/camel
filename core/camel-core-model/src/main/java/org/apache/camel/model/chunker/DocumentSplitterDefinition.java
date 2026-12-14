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
package org.apache.camel.model.chunker;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlTransient;
import jakarta.xml.bind.annotation.XmlType;

import org.apache.camel.model.CopyableDefinition;
import org.apache.camel.spi.Metadata;

/**
 * The document splitter of the Chunk EIP and its options: the splitters differ only in where they cut the text.
 */
@XmlType(name = "documentSplitter")
@XmlAccessorType(XmlAccessType.FIELD)
public abstract class DocumentSplitterDefinition implements CopyableDefinition<DocumentSplitterDefinition> {

    @XmlAttribute(required = true)
    @Metadata(javaType = "java.lang.Integer", required = true,
              description = "The maximum size of a segment: a number of characters, or of tokens when a token count"
                            + " estimator is set, in which case a segment can count a few tokens more, as the splitters"
                            + " add up the counts of its parts. Must be greater than 0.")
    private String maxSegmentSize;

    @XmlAttribute
    @Metadata(javaType = "java.lang.Integer", defaultValue = "0",
              description = "The maximum size of the end of a segment that the next segment repeats, in the unit of"
                            + " maxSegmentSize. The last sentences of the segment are repeated, as many as fit, so the"
                            + " overlap can be smaller, or empty; with the word and character splitters, it can be the"
                            + " fragment of a sentence that the segment cut. Must be 0 or more, and smaller than"
                            + " maxSegmentSize.")
    private String maxOverlap;

    @XmlAttribute
    @Metadata(label = "advanced",
              description = "Measures maxSegmentSize and maxOverlap in tokens instead of characters. Either open-ai or"
                            + " azure-open-ai, which count the tokens of modelName locally and need the Maven dependency"
                            + " dev.langchain4j:langchain4j-open-ai or dev.langchain4j:langchain4j-azure-open-ai, or a"
                            + " reference (#name) to a LangChain4j TokenCountEstimator bean. An estimator that calls a"
                            + " service, such as the Qwen estimator of DashScope, receives the text that is split.")
    private String tokenCountEstimator;

    @XmlAttribute
    @Metadata(label = "advanced",
              description = "The model whose tokens are counted, such as gpt-4o-mini, for the token count estimator"
                            + " open-ai or azure-open-ai.")
    private String modelName;

    @XmlAttribute
    @Metadata(description = "Reads a binary body (a file, bytes or a stream) with a LangChain4j document parser before"
                            + " splitting it: apache-pdfbox (PDF), apache-poi (Word, Excel and PowerPoint) or"
                            + " apache-tika (any format Apache Tika detects), each needing the Maven dependency of its"
                            + " LangChain4j parser, or a reference (#name) to a LangChain4j DocumentParser bean. Without"
                            + " a parser, the body is read as text.")
    private String parser;

    @XmlAttribute
    @Metadata(javaType = "java.lang.Boolean", defaultValue = "false",
              description = "Whether the result is a List of LangChain4j TextSegment, which keep the metadata of the"
                            + " document and the index of the segment, instead of a List of String.")
    private String textSegments;

    protected DocumentSplitterDefinition() {
    }

    protected DocumentSplitterDefinition(DocumentSplitterDefinition source) {
        this.maxSegmentSize = source.maxSegmentSize;
        this.maxOverlap = source.maxOverlap;
        this.tokenCountEstimator = source.tokenCountEstimator;
        this.modelName = source.modelName;
        this.parser = source.parser;
        this.textSegments = source.textSegments;
    }

    /**
     * The name of the splitter, which is its element name in XML and YAML.
     */
    public abstract String splitterName();

    public String getMaxSegmentSize() {
        return maxSegmentSize;
    }

    public void setMaxSegmentSize(String maxSegmentSize) {
        this.maxSegmentSize = maxSegmentSize;
    }

    public String getMaxOverlap() {
        return maxOverlap;
    }

    public void setMaxOverlap(String maxOverlap) {
        this.maxOverlap = maxOverlap;
    }

    public String getTokenCountEstimator() {
        return tokenCountEstimator;
    }

    public void setTokenCountEstimator(String tokenCountEstimator) {
        this.tokenCountEstimator = tokenCountEstimator;
    }

    public String getModelName() {
        return modelName;
    }

    public void setModelName(String modelName) {
        this.modelName = modelName;
    }

    public String getParser() {
        return parser;
    }

    public void setParser(String parser) {
        this.parser = parser;
    }

    public String getTextSegments() {
        return textSegments;
    }

    public void setTextSegments(String textSegments) {
        this.textSegments = textSegments;
    }

    /**
     * Builds a document splitter for {@code chunk(chunker()...)}.
     *
     * @param <T> the splitter
     */
    @XmlTransient
    public static class Builder<T extends DocumentSplitterDefinition> {

        private final T definition;

        public Builder(T definition) {
            this.definition = definition;
        }

        /**
         * The maximum size of a segment: a number of characters, or of tokens when a token count estimator is set.
         */
        public Builder<T> maxSegmentSize(int maxSegmentSize) {
            return maxSegmentSize(Integer.toString(maxSegmentSize));
        }

        /**
         * The maximum size of a segment: a number of characters, or of tokens when a token count estimator is set.
         */
        public Builder<T> maxSegmentSize(String maxSegmentSize) {
            definition.setMaxSegmentSize(maxSegmentSize);
            return this;
        }

        /**
         * The maximum size of the end of a segment that the next segment repeats: its last sentences, as many as fit.
         */
        public Builder<T> maxOverlap(int maxOverlap) {
            return maxOverlap(Integer.toString(maxOverlap));
        }

        /**
         * The maximum size of the end of a segment that the next segment repeats: its last sentences, as many as fit.
         */
        public Builder<T> maxOverlap(String maxOverlap) {
            definition.setMaxOverlap(maxOverlap);
            return this;
        }

        /**
         * Measures the sizes in tokens: open-ai or azure-open-ai (with {@link #modelName(String)}), or a reference
         * (#name) to a LangChain4j TokenCountEstimator bean.
         */
        public Builder<T> tokenCountEstimator(String tokenCountEstimator) {
            definition.setTokenCountEstimator(tokenCountEstimator);
            return this;
        }

        /**
         * The model whose tokens the open-ai or azure-open-ai token count estimator counts, such as gpt-4o-mini.
         */
        public Builder<T> modelName(String modelName) {
            definition.setModelName(modelName);
            return this;
        }

        /**
         * Reads a binary body with a LangChain4j document parser: apache-pdfbox, apache-poi, apache-tika, or a
         * reference (#name) to a DocumentParser bean.
         */
        public Builder<T> parser(String parser) {
            definition.setParser(parser);
            return this;
        }

        /**
         * The result is a List of LangChain4j TextSegment instead of a List of String.
         */
        public Builder<T> textSegments() {
            return textSegments(true);
        }

        /**
         * Whether the result is a List of LangChain4j TextSegment instead of a List of String.
         */
        public Builder<T> textSegments(boolean textSegments) {
            return textSegments(Boolean.toString(textSegments));
        }

        /**
         * Whether the result is a List of LangChain4j TextSegment instead of a List of String.
         */
        public Builder<T> textSegments(String textSegments) {
            definition.setTextSegments(textSegments);
            return this;
        }

        /**
         * Ends the splitter.
         */
        public T end() {
            return definition;
        }
    }
}
