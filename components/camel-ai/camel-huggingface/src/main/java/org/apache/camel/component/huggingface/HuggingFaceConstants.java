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
package org.apache.camel.component.huggingface;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public interface HuggingFaceConstants {

    /**
     * The result of the task, which the producer sets. It is the raw JSON for text-classification, sentence-embeddings
     * and zero-shot-classification with autoSelect=false, the PNG bytes for text-to-image, the DJL Audio for
     * text-to-speech, and else the same text as the body.
     */
    @Metadata(label = "producer",
              description = "The result of the task, which the producer sets. It is the raw JSON for text-classification,"
                            + " sentence-embeddings and zero-shot-classification with autoSelect=false, the PNG bytes for"
                            + " text-to-image, the DJL Audio for text-to-speech, and else the same text as the body.",
              javaType = "Object")
    String OUTPUT = "CamelHuggingFaceOutput";

    /**
     * For the chat task, clears the stored conversation history of the current memory id before the request is built.
     * The memory id is read from the header named by the memoryIdHeader option.
     */
    @Metadata(label = "producer",
              description = "For the chat task, clears the stored conversation history of the current memory id before"
                            + " the request is built. The memory id is read from the header named by the"
                            + " memoryIdHeader option.",
              javaType = "Boolean")
    String CLEAR_HISTORY = "CamelChatClearHistory";

    /**
     * For the chat task, the memory id of the conversation: each memory id has its own chat history. Read from the
     * header that the memoryIdHeader option names, which is this one by default; a message without it uses the memory
     * id default.
     */
    @Metadata(label = "producer",
              description = "For the chat task, the memory id of the conversation: each memory id has its own chat"
                            + " history. Read from the header that the memoryIdHeader option names, which is this one by"
                            + " default; a message without it uses the memory id default.",
              javaType = "String")
    String MEMORY_ID = "CamelChatMemoryId";

    /**
     * The content type of the result. The text-to-image task sets it to image/png, and the text-to-speech task removes
     * it, as its body is a DJL Audio and not encoded audio bytes.
     */
    @Metadata(label = "producer",
              description = "The content type of the result. The text-to-image task sets it to image/png, and the"
                            + " text-to-speech task removes it, as its body is a DJL Audio and not encoded audio bytes.",
              javaType = "String")
    String CONTENT_TYPE = Exchange.CONTENT_TYPE;

}
