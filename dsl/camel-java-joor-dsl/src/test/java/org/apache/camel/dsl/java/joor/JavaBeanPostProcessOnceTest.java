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
package org.apache.camel.dsl.java.joor;

import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.compile.BindToRegistryCompilePostProcessor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The bean post-processing of a Java file is done once: by the {@link BindToRegistryCompilePostProcessor} that the
 * Camel CLI uses, or else by the loader.
 */
class JavaBeanPostProcessOnceTest {

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void aBeanIsPostProcessedOnce(boolean compilePostProcessor) throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            AtomicInteger counter = new AtomicInteger();
            context.getRegistry().bind("counter", counter);
            if (compilePostProcessor) {
                context.getRegistry().bind("myPostProcessor", new BindToRegistryCompilePostProcessor());
            }

            PluginHelper.getRoutesLoader(context)
                    .loadRoutes(PluginHelper.getResourceLoader(context).resolveResource("routes/MyBeanOnce.java"));
            context.start();

            assertThat(context.getRegistry().lookupByName("greeting")).isEqualTo("Hello1");
            assertThat(counter).hasValue(1);

            context.createProducerTemplate().requestBody("seda:once?multipleConsumers=true&waitForTaskToComplete=Always", "x");
            assertThat(counter).hasValue(2);
        }
    }
}
