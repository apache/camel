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

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ExtensionContext.Namespace;
import org.junit.jupiter.api.extension.TestInstanceFactoryContext;
import org.junit.jupiter.api.extension.TestInstancePreConstructCallback;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.BootstrapWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.ContextHierarchy;
import org.springframework.test.context.TestContextAnnotationUtils;
import org.springframework.test.context.junit.jupiter.SpringExtension;

/**
 * Allows the Camel context of a nested test class to be started when that class does not run
 * {@link CamelSpringBootExecutionListener}, such as a {@code @Nested} class with its own Spring configuration
 * ({@code @NestedTestConfiguration(OVERRIDE)}) and without {@code @CamelSpringBootTest}. JUnit extensions are inherited
 * by nested classes even then, while Spring test execution listeners are not, so without this extension the start
 * prevented by the enclosing class would only be allowed again after the nested class has run, and the Camel context of
 * the nested class would never be started.
 * <p>
 * This extension must run after {@code SpringExtension}, as {@code @CamelSpringBootTest} registers it, so that
 * {@link CamelSpringBootExecutionListener#beforeTestClass} has recorded the test classes the listener runs for.
 * <p>
 * {@code @UseAdviceWith} on such a nested class is respected as well: the start is kept prevented while its Spring
 * context is loaded, also when it was not prevented when the nested class began, such as when a test method of the
 * enclosing class ran first, and when the context is loaded again for a later test method, such as with
 * {@code @DirtiesContext}. With {@code PER_CLASS} the start is allowed again before the {@code @BeforeAll} methods, so
 * the routes can be advised and the Camel context started there, unless the Spring context is discarded before each
 * test method and loaded again, in which case it is started in a test or {@code @BeforeEach} method instead. The other
 * Camel annotations still need {@code @CamelSpringBootTest} on the nested class.
 */
class CamelSpringBootNestedTestExtension
        implements BeforeAllCallback, BeforeEachCallback, AfterEachCallback, AfterAllCallback,
        TestInstancePreConstructCallback {

    private static final Namespace NAMESPACE = Namespace.create(CamelSpringBootNestedTestExtension.class);

    /**
     * The nested test classes this extension takes care of, recorded in {@code beforeAll} or {@code beforeEach} and
     * removed in {@code afterAll}.
     */
    private static final Set<Class<?>> TEST_CLASSES_TAKEN_CARE_OF = ConcurrentHashMap.newKeySet();

    @Override
    public ExtensionContextScope getTestInstantiationExtensionContextScope(ExtensionContext rootContext) {
        // the same as SpringExtension
        return ExtensionContextScope.TEST_METHOD;
    }

    @Override
    public void preConstructTestInstance(TestInstanceFactoryContext factoryContext, ExtensionContext context) {
        // the Spring context may be loaded to resolve the constructor parameters, or to prepare the test instance, and
        // for a nested class with @UseAdviceWith that does not run the listener it must be loaded while the start is
        // prevented, also when the context is loaded again for a later test method, such as with @DirtiesContext;
        // beforeAll alone is too late for a PER_CLASS nested class, whose instance is created before it
        Class<?> testClass = context.getRequiredTestClass();
        if (CamelSpringBootExecutionListener.isListenerRunningFor(testClass)
                || !CamelAnnotationsHandler.isUseAdviceWith(testClass) || !hasSpringConfiguration(testClass)) {
            return;
        }
        // when the constructor fails then JUnit calls no afterAll callback, but it closes the store
        context.getStore(NAMESPACE).put(testClass,
                (AutoCloseable) CamelSpringBootExecutionListener::allowContextStart);
        CamelSpringBootExecutionListener.preventContextStart();
    }

    @Override
    public void beforeAll(ExtensionContext extensionContext) throws Exception {
        Class<?> testClass = extensionContext.getRequiredTestClass();
        if (CamelSpringBootExecutionListener.isListenerRunningFor(testClass)) {
            return;
        }
        if (CamelAnnotationsHandler.isUseAdviceWith(testClass) && hasSpringConfiguration(testClass)) {
            // keep the start prevented while the nested class loads its Spring context, also when it was not prevented
            // when the nested class began, such as when a test method of the enclosing class or a sibling nested
            // class ran first; the context is not loaded here, so that a BeforeAll method can still prepare what
            // loading it needs, and beforeEach allows the start again without starting the Camel context
            TEST_CLASSES_TAKEN_CARE_OF.add(testClass);
            if (extensionContext.getTestInstance().isPresent() && !willDirtyBeforeEachTestMethod(testClass)) {
                // with PER_CLASS the test instance is prepared, and its Spring context loaded while the start was
                // prevented, before the BeforeAll callbacks run, so the start can be allowed again here and the
                // routes advised and the Camel context started in a BeforeAll method, as in a top-level class;
                // when the context is discarded before each test method it is loaded again before the first one,
                // so the start must stay prevented until beforeEach then
                CamelSpringBootExecutionListener.allowContextStart();
            } else {
                CamelSpringBootExecutionListener.preventContextStart();
            }
            return;
        }
        if (!hasSpringConfiguration(testClass)) {
            // a nested class without its own Spring configuration has no Camel context to start, and loading a
            // Spring context for it here could fail where the test itself needs none
            if (CamelSpringBootExecutionListener.isContextStartPrevented()) {
                CamelSpringBootExecutionListener.allowContextStart();
            }
            return;
        }
        // also when the start is not prevented now, such as when a sibling nested class ran first and allowed it
        // again: the Spring context of this class may still be the cached one that was loaded while the start was
        // prevented and never started, and then beforeEach must start its Camel context
        TEST_CLASSES_TAKEN_CARE_OF.add(testClass);
        // before the nested class loads its Spring context, such as for the injection of a static BeforeAll method,
        // so its Camel context is started when the Spring context is refreshed, as it would be without the enclosing
        // class; the context is not loaded here, so that a BeforeAll method can still prepare what loading it needs
        CamelSpringBootExecutionListener.allowContextStart();
        if (extensionContext.getTestInstance().isPresent()) {
            // with PER_CLASS the test instance is prepared, and its Spring context loaded, before the BeforeAll
            // callbacks run, while the start was still prevented, and then allowing the start alone does not start
            // the Camel context
            ConfigurableApplicationContext context
                    = (ConfigurableApplicationContext) SpringExtension.getApplicationContext(extensionContext);
            CamelAnnotationsHandler.handleCamelContextStartup(context, testClass);
        }
    }

    @Override
    public void beforeEach(ExtensionContext extensionContext) throws Exception {
        Class<?> testClass = extensionContext.getRequiredTestClass();
        if (CamelSpringBootExecutionListener.isListenerRunningFor(testClass) || !hasSpringConfiguration(testClass)
                || (!TEST_CLASSES_TAKEN_CARE_OF.contains(testClass)
                        && !CamelSpringBootExecutionListener.isContextStartPrevented())) {
            return;
        }
        // the Spring context may already have been loaded while the start was prevented, such as by a test execution
        // listener that loads it in beforeTestClass (@Sql with BEFORE_TEST_CLASS) or as the cached context of the
        // enclosing class, and then it is not refreshed again and allowing the start in beforeAll alone does not start
        // the Camel context; the test instance is prepared by now, so the context is loaded and starting the Camel
        // context here, unless @UseAdviceWith is set, is before the BeforeEach methods
        TEST_CLASSES_TAKEN_CARE_OF.add(testClass);
        ConfigurableApplicationContext context;
        try {
            context = (ConfigurableApplicationContext) SpringExtension.getApplicationContext(extensionContext);
        } finally {
            // also when this fails, as otherwise the Camel context of later test classes may not be started
            CamelSpringBootExecutionListener.allowContextStart();
        }
        CamelAnnotationsHandler.handleCamelContextStartup(context, testClass);
    }

    @Override
    public void afterEach(ExtensionContext extensionContext) {
        Class<?> testClass = extensionContext.getRequiredTestClass();
        if (TEST_CLASSES_TAKEN_CARE_OF.contains(testClass)
                && CamelAnnotationsHandler.isUseAdviceWith(testClass)) {
            // beforeEach allowed the start again for this test method, and with PER_CLASS no new test instance is
            // created for the next one, so preConstructTestInstance does not prevent the start again either; when
            // the Spring context is then loaded again for the next method, such as with @DirtiesContext, its
            // Camel context would start on refresh despite @UseAdviceWith, so prevent the start again here and
            // let beforeEach allow it again for the next method, and afterAll at the end of the class
            CamelSpringBootExecutionListener.preventContextStart();
        }
    }

    @Override
    public void afterAll(ExtensionContext extensionContext) {
        if (TEST_CLASSES_TAKEN_CARE_OF.remove(extensionContext.getRequiredTestClass())) {
            // also when no test method ran, such as when all of them are disabled, and the start is still prevented
            // for @UseAdviceWith
            CamelSpringBootExecutionListener.allowContextStart();
        }
    }

    static boolean hasSpringConfiguration(Class<?> testClass) {
        // TestContextAnnotationUtils follows @NestedTestConfiguration, so a configuration inherited from an
        // enclosing nested class is found as well, and none is found for a class that overrides the configuration
        // without declaring one
        return TestContextAnnotationUtils.hasAnnotation(testClass, ContextConfiguration.class)
                || TestContextAnnotationUtils.hasAnnotation(testClass, ContextHierarchy.class)
                || TestContextAnnotationUtils.hasAnnotation(testClass, BootstrapWith.class);
    }

    private static boolean willDirtyBeforeEachTestMethod(Class<?> testClass) {
        DirtiesContext annotation = TestContextAnnotationUtils.findMergedAnnotation(testClass, DirtiesContext.class);
        return annotation != null && annotation.classMode() == DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD;
    }
}
