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
package org.apache.camel.test.spring.junit6;

import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ExtensionContext.Namespace;
import org.junit.jupiter.api.extension.TestInstanceFactoryContext;
import org.junit.jupiter.api.extension.TestInstancePreConstructCallback;
import org.springframework.test.context.TestContextAnnotationUtils;

/**
 * Prevents the start of the Camel context before the test instance is created, as the Spring context may be loaded to
 * resolve the constructor parameters, before any callback of {@link CamelSpringBootExecutionListener}.
 * {@link CamelSpringBootExecutionListener#prepareTestInstance} then customizes the Camel context and allows the start
 * again.
 * <p>
 * This extension is registered before {@code SpringExtension}, so its {@code beforeEach} also prevents the start again
 * for a nested class with {@code @UseAdviceWith} that does not run the listener, before {@code SpringExtension} loads
 * its Spring context for the test method. Preventing the start in {@code afterEach} of
 * {@link CamelSpringBootNestedTestExtension} alone is not enough for that when the context is discarded between test
 * methods, such as with {@code @DirtiesContext} and {@code PER_CLASS}, as no new test instance is created then either
 * and the prevented start does not survive until the context is loaded again.
 * {@link CamelSpringBootNestedTestExtension} allows the start again in its {@code beforeEach}, which runs after
 * {@code SpringExtension}.
 */
class CamelSpringBootPreConstructExtension implements TestInstancePreConstructCallback, BeforeEachCallback {

    private static final Namespace NAMESPACE = Namespace.create(CamelSpringBootPreConstructExtension.class);

    @Override
    public ExtensionContextScope getTestInstantiationExtensionContextScope(ExtensionContext rootContext) {
        // the same as SpringExtension
        return ExtensionContextScope.TEST_METHOD;
    }

    @Override
    public void preConstructTestInstance(TestInstanceFactoryContext factoryContext, ExtensionContext context) {
        // this is the nested class when an instance of its outer class is created for a nested test, and then the
        // listeners of the nested class are called. It inherits this extension, but not the listener that allows the
        // start again when it overrides the Spring configuration.
        Class<?> testClass = context.getRequiredTestClass();
        if (!TestContextAnnotationUtils.hasAnnotation(testClass, CamelSpringBootTest.class)) {
            return;
        }

        // when the constructor fails with PER_CLASS then JUnit calls no afterAll callback, but it closes the store
        context.getStore(NAMESPACE).put(testClass, (AutoCloseable) CamelSpringBootPreConstructExtension::reset);

        // need to prepare this before the Spring context is loaded
        CamelAnnotationsHandler.handleDisableJmx(testClass);
        CamelAnnotationsHandler.handleExcludeRoutes(testClass);
        CamelSpringBootExecutionListener.preventContextStart();
    }

    @Override
    public void beforeEach(ExtensionContext context) {
        Class<?> testClass = context.getRequiredTestClass();
        if (!CamelSpringBootExecutionListener.isListenerRunningFor(testClass)
                && CamelAnnotationsHandler.isUseAdviceWith(testClass)
                && CamelSpringBootNestedTestExtension.hasSpringConfiguration(testClass)) {
            CamelSpringBootExecutionListener.preventContextStart();
        }
    }

    private static void reset() {
        CamelSpringBootExecutionListener.allowContextStart();
        CamelAnnotationsHandler.cleanup();
    }
}
