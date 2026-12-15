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
 * Camel AI: Tokenizer for splitting by character.
 *
 * @deprecated use the Chunk EIP: {@code chunk(chunker()...)} of camel-langchain4j-chunker
 */
@Metadata(firstVersion = "4.8.0", label = "eip,transformation,ai", title = "LangChain4J Tokenizer with character splitter",
          description = "Splits text into chunks by character count, using LangChain4j's character tokenizer for AI text processing")
@XmlRootElement(name = "langChain4jCharacterTokenizer")
@XmlAccessorType(XmlAccessType.FIELD)
@Deprecated(since = "4.25.0")
public class LangChain4jCharacterTokenizerDefinition extends LangChain4jTokenizerDefinition {

    public LangChain4jCharacterTokenizerDefinition() {
        // the name the XML and YAML DSL do not set, as the builder does (CAMEL-25777)
        setTokenizerName(toName("CharacterTokenizer"));
    }

    public LangChain4jCharacterTokenizerDefinition(LangChain4jTokenizerDefinition source) {
        super(source);
    }

    @Override
    public LangChain4jCharacterTokenizerDefinition copyDefinition() {
        return new LangChain4jCharacterTokenizerDefinition(this);
    }

    @XmlTransient
    public static class CharacterBuilder extends Builder {
        @Override
        protected String name() {
            return toName("CharacterTokenizer");
        }

        @Override
        public LangChain4jCharacterTokenizerDefinition end() {
            LangChain4jCharacterTokenizerDefinition definition = new LangChain4jCharacterTokenizerDefinition();
            setup(definition);
            return definition;
        }
    }
}
