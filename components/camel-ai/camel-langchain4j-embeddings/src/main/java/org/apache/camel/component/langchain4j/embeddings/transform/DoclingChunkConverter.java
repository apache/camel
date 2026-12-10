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
package org.apache.camel.component.langchain4j.embeddings.transform;

import ai.docling.serve.api.chunk.response.Chunk;
import dev.langchain4j.data.segment.TextSegment;
import org.apache.camel.Converter;

/**
 * Converts a chunk of Docling to a TextSegment with its metadata, as the langchain4j-embeddings:docling-chunks
 * transformer maps it, so the langchain4j-embeddings producer embeds a Chunk body, or the List of Chunk of
 * contentInBody=true, with the metadata of each chunk.
 * <p>
 * The Docling API is an optional dependency of this component: it is there when camel-docling is, and without it this
 * converter is not loaded (ignoreOnLoadError), so it must stay apart from LangChain4jEmbeddingsConverter.
 */
@Converter(generateLoader = true, ignoreOnLoadError = true)
public final class DoclingChunkConverter {

    private DoclingChunkConverter() {
    }

    @Converter
    public static TextSegment toTextSegment(Chunk value) {
        return DoclingChunkTextSegments.toTextSegment(value);
    }
}
