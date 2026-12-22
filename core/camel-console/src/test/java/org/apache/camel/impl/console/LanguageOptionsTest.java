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
package org.apache.camel.impl.console;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.engine.DefaultFactoryFinder;
import org.apache.camel.impl.engine.DefaultFactoryFinderResolver;
import org.apache.camel.impl.engine.DefaultLanguageResolver;
import org.apache.camel.spi.ClassResolver;
import org.apache.camel.spi.FactoryFinder;
import org.apache.camel.spi.FactoryFinderResolver;
import org.apache.camel.spi.LanguageResolver;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LanguageOptionsTest {

    @Test
    void theOptionsOfALanguageWhoseJarComesWhenTheLanguageIsResolved() throws Exception {
        // as the Camel CLI: the JAR of a language is only downloaded when the language is resolved, so before that
        // neither its class nor its JSON schema is on the classpath
        AtomicBoolean resolved = new AtomicBoolean();
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.getCamelContextExtension().addContextPlugin(FactoryFinderResolver.class,
                    new DefaultFactoryFinderResolver() {
                        @Override
                        public FactoryFinder resolveFactoryFinder(ClassResolver classResolver, String resourcePath) {
                            return new DefaultFactoryFinder(classResolver, resourcePath) {
                                @Override
                                public Optional<Class<?>> findClass(String key) {
                                    if (DefaultLanguageResolver.LANGUAGE_RESOURCE_PATH.equals(resourcePath)
                                            && !resolved.get()) {
                                        return Optional.empty();
                                    }
                                    return super.findClass(key);
                                }
                            };
                        }
                    });
            LanguageResolver languages = new DefaultLanguageResolver();
            context.getCamelContextExtension().addContextPlugin(LanguageResolver.class, (name, camelContext) -> {
                resolved.set(true);
                return languages.resolveLanguage(name, camelContext);
            });
            assertThat(resolved).isFalse();

            Expression expression = LanguageOptions.createExpression(context, "simple", " ${body} ", Map.of("trim", true));

            Exchange exchange = new DefaultExchange(context);
            exchange.getMessage().setBody("Hello");
            assertThat(expression.evaluate(exchange, String.class)).isEqualTo("Hello");
        }
    }
}
