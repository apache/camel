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
import org.apache.camel.Message;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeTransformer;
import org.apache.camel.spi.Transformer;

/**
 * Maps the chunks of Docling to LangChain4j TextSegments, with their file name, chunk index, page numbers and headings
 * as metadata. See {@link DoclingChunkTextSegments} for the mapping.
 */
@DataTypeTransformer(name = "langchain4j-embeddings:docling-chunks",
                     description = "Turns the chunks of the Docling CHUNK_HYBRID and CHUNK_HIERARCHICAL operations into"
                                   + " LangChain4j TextSegments, to embed with langchain4j-embeddings or to add with"
                                   + " langchain4j-embeddingstore. The text of a segment is the text of its chunk, and"
                                   + " its metadata has the filename (String), chunk_index (Integer), page_numbers and"
                                   + " headings (JSON arrays as String) of the chunk, without the absent ones")
@BodyTypes(transformerIn = @BodyType(value = { Carrier.POJO, Carrier.LIST },
                                     description = "A ChunkDocumentResponse (contentInBody=false) or a List of Chunk"
                                                   + " (contentInBody=true) of camel-docling, or a Chunk. Another body,"
                                                   + " or a chunk without text, fails"),
           transformerOut = @BodyType(value = { Carrier.LIST, Carrier.POJO },
                                      description = "A List of TextSegment, one per chunk in their order, which is empty"
                                                    + " when Docling gave no chunks; a TextSegment for a Chunk"))
public class LangChain4jEmbeddingsDoclingChunksDataTypeTransformer extends Transformer {

    @Override
    public void transform(Message message, DataType from, DataType to) throws Exception {
        Object body = message.getBody();
        if (body instanceof Chunk chunk) {
            message.setBody(DoclingChunkTextSegments.toTextSegment(chunk));
        } else {
            message.setBody(DoclingChunkTextSegments.toTextSegments(DoclingChunkTextSegments.chunksOf(body)));
        }
    }
}
