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

package org.apache.camel.reifier.tokenizer;

import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.model.TokenizerDefinition;
import org.apache.camel.model.TokenizerImplementationDefinition;
import org.apache.camel.model.tokenizer.LangChain4jTokenizerDefinition;
import org.apache.camel.processor.TokenizerProcessor;
import org.apache.camel.reifier.ProcessorReifier;
import org.apache.camel.spi.Tokenizer;
import org.apache.camel.support.ResolverHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The reifier of the Tokenizer EIP.
 *
 * @deprecated the Tokenizer EIP is deprecated: use the Chunk EIP of camel-langchain4j-chunker
 */
@Deprecated(since = "4.25.0")
public class TokenizerReifier<T extends TokenizerDefinition> extends ProcessorReifier<T> {

    private static final Logger LOG = LoggerFactory.getLogger(TokenizerReifier.class);
    private static final String TOKENIZER_PATH = "tokenizer/";

    public TokenizerReifier(Route route, T definition) {
        super(route, definition);
    }

    public Processor createProcessor() throws Exception {
        Processor childProcessor = createChildProcessor(false);

        Tokenizer tokenizer = ResolverHelper.resolveMandatoryBootstrapService(camelContext,
                TOKENIZER_PATH + definition.tokenizerName(), Tokenizer.class, definition.tokenizerName());
        LOG.info("Creating a tokenizer of type {}", tokenizer.getClass().getName());
        configure(tokenizer);

        TokenizerProcessor answer = new TokenizerProcessor(childProcessor, tokenizer);
        answer.setDisabled(isDisabled(camelContext, definition));
        return answer;
    }

    protected void configure(Tokenizer tokenizer) {
        final TokenizerImplementationDefinition tokenizerImplementation = definition.getTokenizerImplementation();
        Tokenizer.Configuration configuration = tokenizerImplementation.configuration();
        if (configuration == null) {
            configuration = tokenizer.newConfiguration();

            if (tokenizerImplementation instanceof LangChain4jTokenizerDefinition ltd) {
                configuration.setMaxOverlap(Integer.valueOf(ltd.getMaxOverlap()));
                configuration.setMaxSegmentSize(Integer.valueOf(ltd.getMaxTokens()));
                configuration.setType(ltd.getTokenizerType());
                configuration.setModelName(ltd.getModelName());
            }
        }

        tokenizer.configure(configuration);
    }
}
