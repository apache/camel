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
package org.apache.camel.component.langchain4j.agent;

import java.util.concurrent.Callable;

import dev.langchain4j.guardrail.config.OutputGuardrailsConfig;
import dev.langchain4j.spi.guardrail.config.OutputGuardrailsConfigBuilderFactory;

/**
 * Mimics Quarkus: within {@link #withConfiguredMaxRetries}, the configured value wins over the one given to
 * {@code OutputGuardrailsConfig.builder()}. Outside it, the builder behaves as the LangChain4j default, so the other
 * tests of the module are not affected.
 */
public class QuarkusLikeOutputGuardrailsConfigBuilderFactory implements OutputGuardrailsConfigBuilderFactory {

    private static final ThreadLocal<Integer> CONFIGURED_MAX_RETRIES = new ThreadLocal<>();

    static <T> T withConfiguredMaxRetries(int maxRetries, Callable<T> callable) throws Exception {
        CONFIGURED_MAX_RETRIES.set(maxRetries);
        try {
            return callable.call();
        } finally {
            CONFIGURED_MAX_RETRIES.remove();
        }
    }

    @Override
    public OutputGuardrailsConfig.OutputGuardrailsConfigBuilder get() {
        return new OutputGuardrailsConfig.OutputGuardrailsConfigBuilder() {
            private int maxRetries = OutputGuardrailsConfig.MAX_RETRIES_DEFAULT;

            @Override
            public OutputGuardrailsConfig.OutputGuardrailsConfigBuilder maxRetries(int maxRetries) {
                this.maxRetries = maxRetries;
                return this;
            }

            @Override
            public OutputGuardrailsConfig build() {
                Integer configured = CONFIGURED_MAX_RETRIES.get();
                int value = configured != null ? configured : maxRetries;
                return () -> value;
            }
        };
    }
}
