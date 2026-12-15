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
 * Chunk EIP: Splits by lines; a line that is too long is split by sentences.
 */
@Metadata(firstVersion = "4.25.0", label = "eip,transformation,ai", title = "Line Splitter",
          description = "Splits text at line breaks and fits as many lines as possible into a segment; a line that is too long is split by sentences")
@XmlRootElement(name = "line")
@XmlAccessorType(XmlAccessType.FIELD)
public class LineSplitterDefinition extends DocumentSplitterDefinition {

    public LineSplitterDefinition() {
    }

    protected LineSplitterDefinition(LineSplitterDefinition source) {
        super(source);
    }

    @Override
    public String splitterName() {
        return "line";
    }

    @Override
    public LineSplitterDefinition copyDefinition() {
        return new LineSplitterDefinition(this);
    }
}
