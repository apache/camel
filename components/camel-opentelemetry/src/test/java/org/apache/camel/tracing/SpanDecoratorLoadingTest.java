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
package org.apache.camel.tracing;

import java.net.URL;
import java.net.URLClassLoader;
import java.util.HashMap;
import java.util.Map;

import org.apache.camel.tracing.decorators.HttpSpanDecorator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * Tests the decorator loading of camel-tracing here, as camel-opentelemetry registers the camel-tracing decorators.
 */
public class SpanDecoratorLoadingTest {

    @Test
    public void testDecoratorsFoundWhenThreadContextClassLoaderCannotSeeThem() throws Exception {
        ClassLoader original = Thread.currentThread().getContextClassLoader();
        // a class loader that sees only the JDK, as the thread context class loader of camel run
        // does not see the jars that --dep adds
        try (URLClassLoader isolated = new URLClassLoader(new URL[0], null)) {
            Thread.currentThread().setContextClassLoader(isolated);
            Map<String, SpanDecorator> decorators = new HashMap<>();
            Tracer.loadDecorators(decorators);
            assertInstanceOf(HttpSpanDecorator.class, decorators.get("http"));
        } finally {
            Thread.currentThread().setContextClassLoader(original);
        }
    }
}
