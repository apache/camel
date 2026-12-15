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

package org.apache.camel.component.langchain4j.tokenizer.util;

/**
 * The splitter names of the deprecated Tokenizer EIP.
 *
 * @deprecated use the Chunk EIP of camel-langchain4j-chunker: {@code chunk(chunker()...)}
 */
@Deprecated(since = "4.25.0")
public final class SplitterTypes {
    public static final String WORD = "word";
    public static final String SENTENCE = "sentence";
    public static final String PARAGRAPH = "paragraph";
    public static final String LINE = "line";
    public static final String CHARACTER = "character";

    private SplitterTypes() {

    }
}
