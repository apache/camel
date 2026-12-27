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

import java.lang.annotation.Annotation;
import java.util.List;
import java.util.stream.Collectors;

import org.apache.camel.spring.SpringCamelContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.support.AbstractTestExecutionListener;

public class CamelSpringBootExecutionListener extends AbstractTestExecutionListener {

    protected static final ThreadLocal<ConfigurableApplicationContext> threadApplicationContext = new ThreadLocal<>();

    private static final Logger LOG = LoggerFactory.getLogger(CamelSpringBootExecutionListener.class);
    private static final String PROPERTY_SKIP_STARTING_CAMEL_CONTEXT = "skipStartingCamelContext";
    private static final String ATTRIBUTE_PREPARED = CamelSpringBootExecutionListener.class.getName() + ".prepared";

    /**
     * The annotations that only have an effect on the Camel context(s) of the Spring context.
     */
    private static final List<Class<? extends Annotation>> CAMEL_CONTEXT_ANNOTATIONS = List.of(
            AutoStartupExclude.class, EnableRouteCoverage.class, EnableRouteDiagramDump.class, EnableRouteDump.class,
            MockEndpoints.class, MockEndpointsAndSkip.class, ShutdownTimeout.class, StubEndpoints.class);

    /**
     * Returns the precedence used by Spring to choose the appropriate execution order of test listeners.
     *
     * See {@link SpringTestExecutionListenerSorter#getPrecedence(Class)} for more.
     */
    @Override
    public int getOrder() {
        return SpringTestExecutionListenerSorter.getPrecedence(getClass());
    }

    @Override
    public void beforeTestClass(TestContext testContext) throws Exception {
        // with PER_CLASS the test instance is prepared before this callback, and preventing the start again
        // would make every later start of the Camel context a noop
        if (!testContext.hasAttribute(ATTRIBUTE_PREPARED)) {
            // prevent other extensions to start the Camel context
            preventContextStart();
        }
    }

    @Override
    public void prepareTestInstance(TestContext testContext) throws Exception {
        LOG.info("CamelSpringBootExecutionListener preparing: {}", testContext.getTestClass());

        prepareCamelContext(testContext);
        testContext.setAttribute(ATTRIBUTE_PREPARED, Boolean.TRUE);
    }

    /**
     * Loads the Spring context and customizes the Camel context(s) with {@link CamelAnnotationsHandler}, without
     * starting them.
     */
    private void prepareCamelContext(TestContext testContext) throws Exception {
        Class<?> testClass = testContext.getTestClass();

        // need to prepare this before we load spring application context
        CamelAnnotationsHandler.handleDisableJmx(testClass);
        CamelAnnotationsHandler.handleExcludeRoutes(testClass);

        // prevent the Camel context to be started to be able to extend it.
        preventContextStart();
        try {
            ConfigurableApplicationContext context = (ConfigurableApplicationContext) testContext.getApplicationContext();
            checkCamelContext(context, testClass);

            CamelAnnotationsHandler.handleUseOverridePropertiesWithPropertiesComponent(context, testClass);

            // Post CamelContext(s) instantiation but pre CamelContext(s) start setup
            CamelAnnotationsHandler.handleProvidesBreakpoint(context, testClass);
            CamelAnnotationsHandler.handleShutdownTimeout(context, testClass);
            CamelAnnotationsHandler.handleMockEndpoints(context, testClass);
            CamelAnnotationsHandler.handleMockEndpointsAndSkip(context, testClass);
            CamelAnnotationsHandler.handleStubEndpoints(context, testClass);
            CamelAnnotationsHandler.handleAutoStartupExclude(context, testClass);
        } finally {
            // also when this fails, as otherwise the Camel context of later test classes may not be started
            allowContextStart();
        }
    }

    /**
     * Fails when the test class has annotations for the Camel context, but there is none they can be applied to. A test
     * class without such annotations may have no Camel context on purpose.
     */
    private static void checkCamelContext(ConfigurableApplicationContext context, Class<?> testClass) {
        // the same lookup as CamelAnnotationsHandler, which does not find a Camel context in a parent
        if (context.getBeanNamesForType(SpringCamelContext.class).length > 0) {
            return;
        }
        String annotations = CAMEL_CONTEXT_ANNOTATIONS.stream()
                .filter(testClass::isAnnotationPresent)
                .map(a -> "@" + a.getSimpleName())
                .collect(Collectors.joining(", "));
        if (!annotations.isEmpty()) {
            throw new IllegalStateException(
                    "No CamelContext found in the Spring context of test class " + testClass.getName()
                                            + ", so these annotations have no effect: " + annotations
                                            + ". The Camel Spring Boot auto-configuration probably did not run: check that"
                                            + " camel-spring-boot-starter is on the classpath, and use @SpringBootTest with a"
                                            + " @SpringBootApplication class or add @EnableAutoConfiguration."
                                            + " A CamelContext in a parent of the Spring context, a lazily initialized one"
                                            + " (such as with spring.main.lazy-initialization=true), or one that is not"
                                            + " a SpringCamelContext, is not supported by these annotations.");
        }
    }

    /**
     * Sets the {@link SpringCamelContext#setNoStart(boolean)} and the system property
     * <code>skipStartingCamelContext</code> to <code>true</code> to let us customize the Camel context with
     * {@link CamelAnnotationsHandler} before it has been started. It's needed as early as possible to prevent other
     * extensions to start it <b>and</b> each time the Spring context is prepared.
     */
    private void preventContextStart() {
        SpringCamelContext.setNoStart(true);
        System.setProperty(PROPERTY_SKIP_STARTING_CAMEL_CONTEXT, "true");
    }

    private void allowContextStart() {
        System.clearProperty(PROPERTY_SKIP_STARTING_CAMEL_CONTEXT);
        SpringCamelContext.setNoStart(false);
    }

    @Override
    public void beforeTestMethod(TestContext testContext) throws Exception {
        LOG.info("CamelSpringBootExecutionListener before: {}.{}", testContext.getTestClass(),
                testContext.getTestMethod().getName());

        Class<?> testClass = testContext.getTestClass();
        String testName = testContext.getTestMethod().getName();

        if (!testContext.hasApplicationContext()) {
            // with PER_CLASS the test instance is prepared only once, so when the Spring context was dirtied by the
            // previous test method then the new Camel context must be customized as well
            prepareCamelContext(testContext);
        }
        ConfigurableApplicationContext context = (ConfigurableApplicationContext) testContext.getApplicationContext();
        threadApplicationContext.set(context);

        // mark Camel to be startable again and start Camel
        System.clearProperty(PROPERTY_SKIP_STARTING_CAMEL_CONTEXT);

        // route coverage/dump need to know the test method
        CamelAnnotationsHandler.handleRouteCoverageEnable(context, testClass, s -> testName);
        CamelAnnotationsHandler.handleRouteDumpEnable(context, testClass, s -> testName);

        LOG.info("Initialized CamelSpringBootExecutionListener now ready to start CamelContext");
        CamelAnnotationsHandler.handleCamelContextStartup(context, testClass);
    }

    @Override
    public void afterTestMethod(TestContext testContext) throws Exception {
        LOG.info("CamelSpringBootExecutionListener after: {}.{}", testContext.getTestClass(),
                testContext.getTestMethod().getName());

        Class<?> testClass = testContext.getTestClass();
        String testName = testContext.getTestMethod().getName();

        ConfigurableApplicationContext context = threadApplicationContext.get();
        if (context != null && context.isRunning()) {
            // dump route coverage for each test method so its accurate
            // statistics
            // even if spring application context is running (i.e. its not
            // dirtied per test method)
            CamelAnnotationsHandler.handleRouteCoverageDump(context, testClass, s -> testName);
            // also dump route as either xml or yaml
            CamelAnnotationsHandler.handleRouteDump(context, testClass, s -> testName);
            // and dump route diagrams
            CamelAnnotationsHandler.handleRouteDiagramDump(context, testClass, s -> testName);
        }
    }

    @Override
    public void afterTestClass(TestContext testContext) throws Exception {
        // the test instance may never have been prepared, such as when a static BeforeAll method or the injection of
        // constructor parameters fails, and then the start is still prevented
        allowContextStart();
        CamelAnnotationsHandler.cleanup();
    }
}
