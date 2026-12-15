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
package org.apache.camel.reifier;

import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.model.ChunkDefinition;
import org.apache.camel.model.ProcessorDefinition;

/**
 * The fallback of the Chunk EIP: its processor is in camel-langchain4j-chunker, which Camel asks first through the
 * {@link org.apache.camel.spi.ProcessorFactory} it registers for {@link ChunkDefinition}.
 */
public class ChunkReifier extends ProcessorReifier<ChunkDefinition> {

    public ChunkReifier(Route route, ProcessorDefinition<?> definition) {
        super(route, ChunkDefinition.class.cast(definition));
    }

    @Override
    public Processor createProcessor() throws Exception {
        throw new IllegalStateException(
                "Cannot find camel-langchain4j-chunker on the classpath, which the Chunk EIP needs: add the"
                                        + " dependency org.apache.camel:camel-langchain4j-chunker");
    }
}
