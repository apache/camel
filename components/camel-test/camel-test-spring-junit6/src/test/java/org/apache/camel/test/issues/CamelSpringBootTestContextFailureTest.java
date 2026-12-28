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
package org.apache.camel.test.issues;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spring.SpringCamelContext;
import org.apache.camel.test.spring.junit6.CamelSpringBootTest;
import org.apache.camel.test.spring.junit6.ExcludeRoutes;
import org.apache.camel.test.spring.junit6.MockEndpoints;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.ContextHierarchy;
import org.springframework.test.context.TestContextManager;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A test class that cannot be prepared must not prevent the CamelContext of later test classes in the same JVM from
 * being started, and Camel annotations that cannot be applied must be reported (CAMEL-28638).
 */
@Isolated("The no-start flags are global state")
public class CamelSpringBootTestContextFailureTest {

    @AfterEach
    public void resetFlags() {
        DefaultCamelContext.clearOptions();
        System.clearProperty("skipStartingCamelContext");
    }

    @Test
    public void testOptionsClearedWhenSpringContextFailsToLoad() throws Exception {
        TestContextManager manager = new TestContextManager(BrokenContext.class);
        manager.beforeTestClass();

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> manager.prepareTestInstance(new BrokenContext()));

        assertEquals("Forced", NestedExceptionUtils.getMostSpecificCause(e).getMessage());
        assertFlagsCleared();

        manager.afterTestClass();

        assertNull(DefaultCamelContext.getExcludeRoutes());
    }

    @Test
    public void testOptionsClearedWhenTestInstanceIsNeverPrepared() throws Exception {
        // such as when a static BeforeAll method or the injection of constructor parameters fails
        TestContextManager manager = new TestContextManager(BrokenContext.class);
        manager.beforeTestClass();
        assertTrue(DefaultCamelContext.isNoStart());

        manager.afterTestClass();

        assertFlagsCleared();
    }

    @Test
    public void testNoCamelContextWithoutCamelAnnotations() throws Exception {
        // a test may use no CamelContext on purpose
        TestContextManager manager = new TestContextManager(NoCamelContext.class);
        manager.beforeTestClass();

        assertDoesNotThrow(() -> manager.prepareTestInstance(new NoCamelContext()));

        assertFlagsCleared();
    }

    @Test
    public void testNoCamelContextWithCamelAnnotations() throws Exception {
        TestContextManager manager = new TestContextManager(NoCamelContextMockEndpoints.class);
        manager.beforeTestClass();

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> manager.prepareTestInstance(new NoCamelContextMockEndpoints()));

        assertTrue(e.getMessage().contains("No CamelContext found"), e.getMessage());
        assertTrue(e.getMessage().contains(NoCamelContextMockEndpoints.class.getName()), e.getMessage());
        assertTrue(e.getMessage().contains("@MockEndpoints"), e.getMessage());
        assertTrue(e.getMessage().contains("@EnableAutoConfiguration"), e.getMessage());
        assertFlagsCleared();
    }

    @Test
    public void testCamelContextOnlyInParentWithCamelAnnotations() throws Exception {
        // the annotations are not applied to a CamelContext in a parent of the Spring context
        TestContextManager manager = new TestContextManager(CamelContextInParent.class);
        manager.beforeTestClass();

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> manager.prepareTestInstance(new CamelContextInParent()));

        assertTrue(e.getMessage().contains("No CamelContext found"), e.getMessage());
    }

    @Test
    public void testLazyCamelContextWithCamelAnnotations() throws Exception {
        // the bean is not created yet, and its declared type does not tell that it is a SpringCamelContext
        TestContextManager manager = new TestContextManager(LazyCamelContext.class);
        manager.beforeTestClass();

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> manager.prepareTestInstance(new LazyCamelContext()));

        assertTrue(e.getMessage().contains("lazily initialized"), e.getMessage());
        assertFlagsCleared();
    }

    private static void assertFlagsCleared() {
        assertFalse(DefaultCamelContext.isNoStart());
        assertNull(System.getProperty("skipStartingCamelContext"));
    }

    @CamelSpringBootTest
    @ContextConfiguration(classes = BrokenConfiguration.class)
    @ExcludeRoutes(RouteBuilder.class)
    static class BrokenContext {
    }

    @CamelSpringBootTest
    @ContextConfiguration(classes = EmptyConfiguration.class)
    static class NoCamelContext {
    }

    @CamelSpringBootTest
    @ContextConfiguration(classes = EmptyConfiguration.class)
    @MockEndpoints
    static class NoCamelContextMockEndpoints {
    }

    @CamelSpringBootTest
    @ContextHierarchy({
            @ContextConfiguration(classes = CamelSpringBootTestConfiguration.class),
            @ContextConfiguration(classes = EmptyConfiguration.class) })
    @MockEndpoints
    static class CamelContextInParent {
    }

    @CamelSpringBootTest
    @ContextConfiguration(classes = LazyConfiguration.class)
    @MockEndpoints
    static class LazyCamelContext {
    }

    @Configuration
    static class LazyConfiguration {
        @Bean
        @Lazy
        CamelContext camelContext(ApplicationContext applicationContext) {
            return new SpringCamelContext(applicationContext);
        }
    }

    @Configuration
    static class BrokenConfiguration {
        @Bean
        String broken() {
            throw new IllegalArgumentException("Forced");
        }
    }

    @Configuration
    static class EmptyConfiguration {
    }
}
