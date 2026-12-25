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
package org.apache.camel.component.chunk;

import org.apache.camel.spi.Metadata;

/**
 * Chunk component constants
 */
public final class ChunkConstants {

    /**
     * The URI of the template that the producer uses instead of the resourceUri, in the same format, for example letter
     * or file:templates/letter.chtml. The producer reads it only when allowTemplateFromHeader is true, and removes it.
     * When the CamelChunkTemplate header is set as well, that header wins and the producer only removes this one.
     */
    @Metadata(description = "The URI of the template that the producer uses instead of the resourceUri, in the same format, for"
                            + " example letter or file:templates/letter.chtml. The producer reads it only when"
                            + " allowTemplateFromHeader is true, and removes it. When the CamelChunkTemplate header is set as"
                            + " well, that header wins and the producer only removes this one.",
              javaType = "String")
    public static final String CHUNK_RESOURCE_URI = "CamelChunkResourceUri";

    /**
     * The template text that the producer renders instead of the resourceUri. The producer reads it only when
     * allowTemplateFromHeader is true, and removes it. It wins over the CamelChunkResourceUri header.
     */
    @Metadata(description = "The template text that the producer renders instead of the resourceUri. The producer reads it only"
                            + " when allowTemplateFromHeader is true, and removes it. It wins over the CamelChunkResourceUri"
                            + " header.",
              javaType = "String")
    public static final String CHUNK_TEMPLATE = "CamelChunkTemplate";

    /**
     * Chunk endpoint URI prefix
     */
    public static final String CHUNK_ENDPOINT_URI_PREFIX = "chunk:";

    /**
     * Chunk Template extension
     */
    public static final String CHUNK_LAYER_SEPARATOR = "#";

    private ChunkConstants() {
        // Utility class
    }

}
