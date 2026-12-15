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
package org.apache.camel.model;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlElements;
import jakarta.xml.bind.annotation.XmlRootElement;

import org.apache.camel.model.chunker.CharacterSplitterDefinition;
import org.apache.camel.model.chunker.DocumentSplitterDefinition;
import org.apache.camel.model.chunker.LineSplitterDefinition;
import org.apache.camel.model.chunker.ParagraphSplitterDefinition;
import org.apache.camel.model.chunker.RecursiveSplitterDefinition;
import org.apache.camel.model.chunker.SentenceSplitterDefinition;
import org.apache.camel.model.chunker.WordSplitterDefinition;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;

/**
 * Splits a text or a document into segments of bounded size, such as for embedding them in a vector database. The
 * processor is in camel-langchain4j-chunker, which provides it through a {@link org.apache.camel.spi.ProcessorFactory}.
 */
@Metadata(firstVersion = "4.25.0", label = "eip,transformation,ai", title = "Chunk",
          aliases = { "chunking", "text-splitter", "document-splitter" },
          description = "Chunks a text or a document (such as a PDF or an Office file) into an ordered list of segments of bounded size,"
                        + " for embedding and retrieval-augmented generation (RAG), with the document splitters of LangChain4j")
@XmlRootElement(name = "chunker")
@XmlAccessorType(XmlAccessType.FIELD)
@BodyTypes(eipIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.POJO, Carrier.NULL },
                             description = "Text, bytes, a stream, a file or a LangChain4j Document. With a parser, the bytes"
                                           + " are parsed first; without one, they are read as text. A null body gives an"
                                           + " empty List"),
           eipOut = @BodyType(value = Carrier.LIST,
                              javaType = "java.util.List",
                              description = "The segments in order: a List of String, or of LangChain4j TextSegment with"
                                            + " textSegments"))
public class ChunkDefinition extends NoOutputDefinition<ChunkDefinition> {

    @XmlElements({
            @XmlElement(name = "recursive", type = RecursiveSplitterDefinition.class),
            @XmlElement(name = "paragraph", type = ParagraphSplitterDefinition.class),
            @XmlElement(name = "line", type = LineSplitterDefinition.class),
            @XmlElement(name = "sentence", type = SentenceSplitterDefinition.class),
            @XmlElement(name = "word", type = WordSplitterDefinition.class),
            @XmlElement(name = "character", type = CharacterSplitterDefinition.class),
    })
    @Metadata(required = true,
              description = "The document splitter, which decides where the text is cut: recursive (paragraphs, then lines,"
                            + " sentences, words and characters), paragraph, line, sentence, word or character.")
    private DocumentSplitterDefinition splitter;

    public ChunkDefinition() {
    }

    public ChunkDefinition(DocumentSplitterDefinition splitter) {
        this.splitter = splitter;
    }

    protected ChunkDefinition(ChunkDefinition source) {
        super(source);
        this.splitter = source.splitter != null ? source.splitter.copyDefinition() : null;
    }

    public DocumentSplitterDefinition getSplitter() {
        return splitter;
    }

    /**
     * The document splitter, which decides where the text is cut: recursive (paragraphs, then lines, sentences, words
     * and characters), paragraph, line, sentence, word or character.
     */
    public void setSplitter(DocumentSplitterDefinition splitter) {
        this.splitter = splitter;
    }

    @Override
    public String getShortName() {
        return "chunker";
    }

    @Override
    public String getLabel() {
        return "chunker";
    }

    @Override
    public ChunkDefinition copyDefinition() {
        return new ChunkDefinition(this);
    }
}
