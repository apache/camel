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
package org.apache.camel.test.main.junit6.annotation;

import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import org.apache.camel.BeanConfigInject;
import org.apache.camel.BeanInject;
import org.apache.camel.CamelContext;
import org.apache.camel.EndpointInject;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.PropertyInject;
import org.apache.camel.test.main.junit6.CamelMainTest;
import org.apache.camel.test.main.junit6.common.MyConfiguration;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.BeforeTestExecutionCallback;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionConfigurationException;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.junit.platform.launcher.listeners.TestExecutionSummary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

class ConcurrentCamelMainTest {

    @Test
    void shouldIsolateConcurrentMethods() {
        assertConcurrentSuccess(ParallelFixture.class);
    }

    @Test
    void shouldIsolateParametersOnSharedInstance() {
        assertConcurrentSuccess(ParameterFixture.class);
    }

    private void assertConcurrentSuccess(Class<?> fixture) {
        TestExecutionSummary summary = run(fixture);
        assertEquals(2, summary.getTestsSucceededCount(), () -> summary.getFailures().stream()
                .map(f -> f.getException().toString()).toList().toString());
    }

    @Test
    void shouldRejectConcurrentInjectionIntoSharedInstance() {
        assertSharedInjectionRejected(SharedFixture.class, 2);
    }

    @Test
    void shouldRejectSetterInjectionOnSharedEnclosingInstance() {
        assertSharedInjectionRejected(SharedOuter.class, 1);
    }

    private void assertSharedInjectionRejected(Class<?> fixture, int count) {
        TestExecutionSummary summary = run(fixture);
        assertEquals(count, summary.getTestsFailedCount());
        summary.getFailures().forEach(f -> {
            assertInstanceOf(ExtensionConfigurationException.class, f.getException());
            assertTrue(f.getException().getMessage().contains("method parameters"));
        });
    }

    @Test
    void shouldAllowSharedInjectionWhenParallelExecutionIsDisabled() {
        TestExecutionSummary summary = run(SequentialFixture.class, false);
        assertEquals(1, summary.getTestsSucceededCount());
    }

    private TestExecutionSummary run(Class<?> fixture) {
        return run(fixture, true);
    }

    private TestExecutionSummary run(Class<?> fixture, boolean parallel) {
        var request = LauncherDiscoveryRequestBuilder.request().selectors(selectClass(fixture))
                .configurationParameter("junit.jupiter.execution.parallel.enabled", Boolean.toString(parallel))
                .configurationParameter("junit.jupiter.execution.parallel.config.strategy", "fixed")
                .configurationParameter("junit.jupiter.execution.parallel.config.fixed.parallelism", "2")
                .build();
        var listener = new SummaryGeneratingListener();
        LauncherFactory.create().execute(request, listener);
        return listener.getSummary();
    }

    @Execution(ExecutionMode.CONCURRENT)
    @TestInstance(TestInstance.Lifecycle.PER_METHOD)
    @CamelMainTest(configurationClasses = MyConfiguration.class)
    @ExtendWith(BothContextsStarted.class)
    static class ParallelFixture {
        @BeanInject
        CamelContext context;

        @EndpointInject("direct:method")
        ProducerTemplate template;

        @CamelMainTest(properties = "message=first")
        void first() {
            assertNotNull(context.getRoute("foo"));
            assertEquals("first", template.requestBody("ignored"));
        }

        @CamelMainTest(properties = "message=second")
        void second() {
            assertNotNull(context.getRoute("foo"));
            assertEquals("second", template.requestBody("ignored"));
        }
    }

    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    static class SharedFixture extends ParallelFixture {
    }

    @Execution(ExecutionMode.CONCURRENT)
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    static class SequentialFixture {
        @BeanInject
        CamelContext context;

        @CamelMainTest(properties = "camel.main.routesIncludePattern=method-routes/base.xml")
        void test(CamelContext methodContext) {
            assertSame(methodContext, context);
        }
    }

    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    static class SharedOuter {
        @BeanInject
        void setContext(CamelContext context) {
            throw new AssertionError("Must reject shared injection before calling the setter");
        }

        @Nested
        @Execution(ExecutionMode.CONCURRENT)
        @TestInstance(TestInstance.Lifecycle.PER_METHOD)
        class Inner {
            @CamelMainTest(properties = "camel.main.routesIncludePattern=method-routes/base.xml")
            void test(CamelContext context) {
                throw new AssertionError("Must reject shared injection before running the test");
            }
        }
    }

    @Execution(ExecutionMode.CONCURRENT)
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    @ExtendWith(BothContextsStarted.class)
    static class ParameterFixture {

        @CamelMainTest(properties = { "message=first", "camel.main.routesIncludePattern=method-routes/route.xml" })
        void first(
                CamelContext context, @BeanInject ProducerTemplate template, @PropertyInject("message") String message,
                TestInfo info) {
            assertEquals("first", info.getTestMethod().orElseThrow().getName());
            assertSame(context, template.getCamelContext());
            assertEquals("first", message);
            assertEquals("first", template.requestBody("direct:method", "ignored"));
        }

        @CamelMainTest(properties = {
                "message=second", "sample.text=hello", "camel.main.routesIncludePattern=method-routes/route.xml" })
        void second(
                CamelContext context, @BeanInject ProducerTemplate template, @PropertyInject("message") String message,
                @BeanConfigInject("sample") Map<String, Object> config) {
            assertEquals("hello", config.get("text"));
            assertSame(context, template.getCamelContext());
            assertEquals("second", message);
            assertEquals("second", template.requestBody("direct:method", "ignored"));
        }
    }

    // Require both contexts to be live before either method can finish, even on a busy CI worker.
    static class BothContextsStarted implements BeforeTestExecutionCallback {
        private final CyclicBarrier barrier = new CyclicBarrier(2);

        @Override
        public void beforeTestExecution(ExtensionContext context) throws Exception {
            barrier.await(30, TimeUnit.SECONDS);
        }
    }
}
