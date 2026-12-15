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
import jakarta.xml.bind.annotation.XmlRootElement;

import org.apache.camel.spi.Metadata;

/**
 * Chunk EIP: Splits by words; a word that is too long is split by characters.
 */
@Metadata(firstVersion = "4.25.0", label = "eip,transformation,ai", title = "Word Splitter",
          description = "Splits text at whitespace and fits as many words as possible into a segment; a word that is too long is split by characters")
@XmlRootElement(name = "word")
@XmlAccessorType(XmlAccessType.FIELD)
public class WordSplitterDefinition extends DocumentSplitterDefinition {

    public WordSplitterDefinition() {
    }

    protected WordSplitterDefinition(WordSplitterDefinition source) {
        super(source);
    }

    @Override
    public String splitterName() {
        return "word";
    }

    @Override
    public WordSplitterDefinition copyDefinition() {
        return new WordSplitterDefinition(this);
    }
}
