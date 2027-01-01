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
import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.test.spring.junit5.CamelSpringBootTest;
import org.apache.camel.test.spring.junit5.ExcludeRoutes;
import org.apache.camel.test.spring.junit5.MockEndpoints;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.core.LauncherConfig;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.junit.platform.launcher.listeners.TestExecutionSummary;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.NestedTestConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

/**
 * The start of the CamelContext is prevented before the test instance is created, each time, and this must not prevent
 * the CamelContext of other test classes in the same JVM from being started (CAMEL-28930).
 */
@Isolated("The no-start flags are global state")
public class CamelSpringBootTestConstructorInjectionTest {

    @AfterEach
    public void resetFlags() {
        DefaultCamelContext.clearOptions();
        System.clearProperty("skipStartingCamelContext");
    }

    @Test
    public void testEndpointsMockedAfterSpringContextIsDirtied() {
        // with the launcher, as the second test method passes when it is run alone, such as when surefire runs it again
        assertSucceeded(2, execute(DirtiesContextAfterEach.class));
        assertOptionsCleared();
    }

    @Test
    public void testOptionsClearedWhenPerClassConstructorFails() {
        // JUnit calls no afterAll callback in this case
        TestExecutionSummary summary = execute(FailingConstructor.class);

        assertEquals(1, summary.getTotalFailureCount());
        assertEquals("Forced", summary.getFailures().get(0).getException().getMessage());
        assertOptionsCleared();
    }

    @Test
    public void testNestedClassWithoutCamelSpringBootTest() {
        // the extensions are inherited by a nested class that overrides the Spring configuration, but there the
        // listener is not called, and would not allow the start again
        assertSucceeded(1, execute(OuterPerClass.class));
        assertOptionsCleared();
        // JUnit creates an instance of the outer class for the nested test as well
        assertSucceeded(2, execute(OuterPerMethod.class));
        assertOptionsCleared();
    }

    private static void assertSucceeded(int expected, TestExecutionSummary summary) {
        assertEquals(0, summary.getTotalFailureCount(),
                () -> summary.getFailures().get(0).getException().toString());
        assertEquals(expected, summary.getTestsSucceededCount());
    }

    private static void assertOptionsCleared() {
        assertFalse(DefaultCamelContext.isNoStart());
        assertNull(System.getProperty("skipStartingCamelContext"));
        assertNull(DefaultCamelContext.getExcludeRoutes());
    }

    private static TestExecutionSummary execute(Class<?> testClass) {
        // on this thread, as the options are thread locals
        LauncherDiscoveryRequest request = LauncherDiscoveryRequestBuilder.request()
                .selectors(selectClass(testClass))
                .configurationParameter("junit.jupiter.execution.parallel.enabled", "false")
                .build();
        LauncherConfig config = LauncherConfig.builder()
                .enableLauncherSessionListenerAutoRegistration(false)
                .enableLauncherDiscoveryListenerAutoRegistration(false)
                .enableTestExecutionListenerAutoRegistration(false)
                .build();
        SummaryGeneratingListener listener = new SummaryGeneratingListener();
        LauncherFactory.create(config).execute(request, listener);
        return listener.getSummary();
    }

    @CamelSpringBootTest
    @ContextConfiguration(classes = CamelSpringBootTestConfiguration.class)
    @MockEndpoints("log:*")
    @DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
    static class DirtiesContextAfterEach {

        private final CamelContext camelContext;

        @Autowired
        DirtiesContextAfterEach(CamelContext camelContext) {
            this.camelContext = camelContext;
        }

        @RepeatedTest(2)
        void test() {
            assertEquals(ServiceStatus.Started, camelContext.getStatus());
            assertNotNull(camelContext.hasEndpoint("mock:log:out"));
        }
    }

    @CamelSpringBootTest
    @ContextConfiguration(classes = CamelSpringBootTestConfiguration.class)
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    @ExcludeRoutes(RouteBuilder.class)
    @DirtiesContext
    static class FailingConstructor {

        FailingConstructor() {
            throw new IllegalArgumentException("Forced");
        }

        @Test
        void test() {
        }
    }

    @CamelSpringBootTest
    @ContextConfiguration(classes = CamelSpringBootTestConfiguration.class)
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    @DirtiesContext
    static class OuterPerClass {

        @Nested
        class Inner extends OverridingNestedTest {
        }
    }

    @CamelSpringBootTest
    @ContextConfiguration(classes = CamelSpringBootTestConfiguration.class)
    @DirtiesContext
    static class OuterPerMethod {

        @Test
        void test() {
        }

        @Nested
        class Inner extends OverridingNestedTest {
        }
    }

    @NestedTestConfiguration(NestedTestConfiguration.EnclosingConfiguration.OVERRIDE)
    @ExtendWith(SpringExtension.class)
    @ContextConfiguration(classes = InnerConfiguration.class)
    @DirtiesContext
    abstract static class OverridingNestedTest {

        @Test
        void test(@Autowired CamelContext camelContext) {
            assertEquals(ServiceStatus.Started, camelContext.getStatus());
        }
    }

    @Configuration
    static class InnerConfiguration extends CamelSpringBootTestConfiguration {
        // another configuration, so the cached Spring context of the outer class is not used
    }
}
