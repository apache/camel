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
package org.apache.camel.component.langchain4j.chunker;

import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.model.ChunkDefinition;
import org.apache.camel.support.TypedProcessorFactory;

/**
 * Creates the processor of the Chunk EIP: Camel asks this factory, registered for {@link ChunkDefinition}, before its
 * core reifier, which fails when camel-langchain4j-chunker is not on the classpath.
 */
public class ChunkerProcessorFactory extends TypedProcessorFactory<ChunkDefinition> {

    public ChunkerProcessorFactory() {
        super(ChunkDefinition.class);
    }

    @Override
    public Processor doCreateProcessor(Route route, ChunkDefinition definition) throws Exception {
        return new ChunkerReifier(route, definition).createProcessor();
    }
}
