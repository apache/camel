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
package org.apache.camel.model.tokenizer;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlTransient;

import org.apache.camel.spi.Metadata;

/**
 * Camel AI: Tokenizer for splitting line by line.
 *
 * @deprecated use the Chunk EIP: {@code chunk(chunker()...)} of camel-langchain4j-chunker
 */
@Metadata(firstVersion = "4.8.0", label = "eip,transformation,ai", title = "LangChain4J Tokenizer with line splitter",
          description = "Splits text into chunks line by line, using LangChain4j's line tokenizer for AI text processing")
@XmlRootElement(name = "langChain4jLineTokenizer")
@XmlAccessorType(XmlAccessType.FIELD)
@Deprecated(since = "4.25.0")
public class LangChain4jLineTokenizerDefinition extends LangChain4jTokenizerDefinition {

    public LangChain4jLineTokenizerDefinition() {
        // the name the XML and YAML DSL do not set, as the builder does (CAMEL-25777)
        setTokenizerName(toName("LineTokenizer"));
    }

    public LangChain4jLineTokenizerDefinition(LangChain4jTokenizerDefinition source) {
        super(source);
    }

    @Override
    public LangChain4jLineTokenizerDefinition copyDefinition() {
        return new LangChain4jLineTokenizerDefinition(this);
    }

    @XmlTransient
    public static class LineBuilder extends Builder {
        @Override
        protected String name() {
            return toName("LineTokenizer");
        }

        @Override
        public LangChain4jLineTokenizerDefinition end() {
            LangChain4jLineTokenizerDefinition definition = new LangChain4jLineTokenizerDefinition();
            setup(definition);
            return definition;
        }
    }
}
