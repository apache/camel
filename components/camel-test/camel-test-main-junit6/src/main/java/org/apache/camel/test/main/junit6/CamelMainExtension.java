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
package org.apache.camel.test.main.junit6;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;

import org.apache.camel.BeanConfigInject;
import org.apache.camel.BeanInject;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.EndpointInject;
import org.apache.camel.Produce;
import org.apache.camel.PropertyInject;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.api.management.ManagedCamelContext;
import org.apache.camel.api.management.mbean.ManagedCamelContextMBean;
import org.apache.camel.impl.engine.CamelPostProcessorHelper;
import org.apache.camel.model.ModelCamelContext;
import org.apache.camel.spi.DumpRoutesStrategy;
import org.apache.camel.test.junit6.util.CamelContextTestHelper;
import org.apache.camel.test.junit6.util.CamelRouteCoverageDumper;
import org.apache.camel.util.ReflectionHelper;
import org.apache.camel.util.StopWatch;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.TimeUtils;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.AfterTestExecutionCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.BeforeTestExecutionCallback;
import org.junit.jupiter.api.extension.ExtensionConfigurationException;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolver;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.test.junit6.TestSupport.isCamelDebugPresent;
import static org.junit.jupiter.api.extension.ExtensionContext.Namespace.create;

/**
 * {@code CamelMainExtension} is a JUnit 6 extension meant to manage the lifecycle of a Camel context simulating a Camel
 * Main application. Annotate a class or a method with {@link CamelMainTest} to trigger this extension.
 *
 * @see CamelMainTest
 * @see AdviceRouteMapping
 * @see Configure
 * @see ReplaceInRegistry
 * @see DebuggerCallback
 */
final class CamelMainExtension
        implements BeforeEachCallback, BeforeTestExecutionCallback, AfterTestExecutionCallback, ParameterResolver {

    /**
     * The logger.
     */
    private static final Logger LOG = LoggerFactory.getLogger(CamelMainExtension.class);
    /**
     * The namespace used to store the state of the test.
     */
    private static final ExtensionContext.Namespace NAMESPACE = create(CamelMainExtension.class);
    private static final ExtensionContext.Namespace METHOD_NAMESPACE = create(CamelMainExtension.class, "method");
    /**
     * The name of the key used to store the context of the test.
     */
    private static final String CONTEXT = "context";
    /**
     * The name of the key used to store the watch instance.
     */
    private static final String WATCH = "watch";
    public static final String SEPARATOR = "********************************************************************************";
    /**
     * The utility class allowing to dump the route coverage of a given test.
     */
    private final CamelRouteCoverageDumper routeCoverageDumper = new CamelRouteCoverageDumper();

    @Override
    public void beforeEach(ExtensionContext context) throws Exception {
        if (isMethodTest(context)) {
            if (context.getExecutionMode() == ExecutionMode.CONCURRENT) {
                validateConcurrentInjection(context);
            } else {
                // Only sequential methods can displace injection on a shared instance.
                CamelMainContext shared = context.getStore(NAMESPACE).get(CONTEXT, CamelMainContext.class);
                if (shared != null) {
                    shared.markInjectionForRestore();
                }
            }
            context.getStore(METHOD_NAMESPACE).put(CONTEXT, createCamelMainContext(context));
        } else {
            CamelMainContext shared = getContextStore(context)
                    .computeIfAbsent(CONTEXT, k -> createCamelMainContext(context), CamelMainContext.class);
            shared.restoreInjectionIfNeeded(context);
        }
    }

    private static void validateConcurrentInjection(ExtensionContext context) {
        // An enclosing instance can be shared even when the nested class uses PER_METHOD.
        for (ExtensionContext current = context.getParent().orElseThrow();
             current.getTestClass().isPresent();
             current = current.getParent().orElseThrow()) {
            Class<?> type = current.getRequiredTestClass();
            boolean shared = current.getTestInstanceLifecycle().orElse(null) == TestInstance.Lifecycle.PER_CLASS;
            if (shared && CamelContextAware.class.isAssignableFrom(type)) {
                throw sharedInjection(type.getName());
            }
            ReflectionHelper.doWithFields(type, field -> {
                if ((shared || Modifier.isStatic(field.getModifiers())) && isInjectionPoint(field)) {
                    throw sharedInjection(field.toString());
                }
            });
            ReflectionHelper.doWithMethods(type, method -> {
                if ((shared || Modifier.isStatic(method.getModifiers())) && isInjectionPoint(method)) {
                    throw sharedInjection(method.toString());
                }
            });
        }
    }

    private static boolean isInjectionPoint(AnnotatedElement member) {
        return member.isAnnotationPresent(BeanInject.class) || member.isAnnotationPresent(BeanConfigInject.class)
                || member.isAnnotationPresent(PropertyInject.class) || member.isAnnotationPresent(EndpointInject.class)
                || member.isAnnotationPresent(Produce.class);
    }

    private static ExtensionConfigurationException sharedInjection(String target) {
        return new ExtensionConfigurationException(
                "Concurrent @CamelMainTest methods cannot inject into " + target
                                                   + ". Use method parameters or non-static fields on PER_METHOD instances.");
    }

    @Override
    public boolean supportsParameter(ParameterContext parameterContext, ExtensionContext context) {
        if (!isMethodTest(context) || !parameterContext.getDeclaringExecutable().equals(context.getRequiredTestMethod())) {
            return false;
        }
        Parameter parameter = parameterContext.getParameter();
        return parameter.getType() == CamelContext.class || isInjectionPoint(parameter);
    }

    @Override
    public Object resolveParameter(ParameterContext parameterContext, ExtensionContext context) {
        CamelContext camelContext = context.getStore(METHOD_NAMESPACE).get(CONTEXT, CamelMainContext.class).context();
        Parameter parameter = parameterContext.getParameter();
        CamelPostProcessorHelper helper = new CamelPostProcessorHelper(camelContext);
        PropertyInject property = parameter.getAnnotation(PropertyInject.class);
        if (property != null) {
            return helper.getInjectionPropertyValue(parameter.getType(), parameter.getParameterizedType(),
                    property.value(), property.defaultValue(), property.separator());
        }
        BeanConfigInject config = parameter.getAnnotation(BeanConfigInject.class);
        if (config != null) {
            return helper.getInjectionBeanConfigValue(parameter.getType(), config.value());
        }
        BeanInject bean = parameter.getAnnotation(BeanInject.class);
        return bean == null ? camelContext : helper.getInjectionBeanValue(parameter.getType(), bean.value());
    }

    @Override
    public void beforeTestExecution(ExtensionContext context) {
        context.getStore(NAMESPACE).put(WATCH, new StopWatch());
        if (LOG.isInfoEnabled()) {
            final Class<?> requiredTestClass = context.getRequiredTestClass();
            final String currentTestName = context.getDisplayName();
            LOG.info(SEPARATOR);
            LOG.info("Testing: {} ({})", currentTestName, requiredTestClass.getName());
            LOG.info(SEPARATOR);
        }
    }

    @Override
    public void afterTestExecution(ExtensionContext context) throws Exception {
        final long time = context.getStore(NAMESPACE).remove(WATCH, StopWatch.class).taken();
        final String currentTestName = context.getDisplayName();
        if (LOG.isInfoEnabled()) {
            final Class<?> requiredTestClass = context.getRequiredTestClass();
            LOG.info(SEPARATOR);
            LOG.info("Testing done: {} ({})", currentTestName, requiredTestClass.getName());
            LOG.info("Took: {} ({} millis)", TimeUtils.printDuration(time, true), time);
            LOG.info(SEPARATOR);
        }
        dumpRouteCoverageIfNeeded(context, time, currentTestName);
        dumpRouteIfNeeded(context, currentTestName);
        dumpRouteDiagramIfNeeded(context);
    }

    /**
     * Create and start the Camel context simulating a Camel Main application based on what can be extracted from the
     * given extension context.
     */
    private CamelMainContext createCamelMainContext(ExtensionContext context) {
        try {
            return CamelMainContext.builder(context)
                    .useJmx(useJmx(context) || isRouteCoverageEnabled(context) || isCamelDebugPresent())
                    .withAutoStartup(getRouteDumpDiagramFolder(context) == null)
                    .build();
        } catch (Exception e) {
            throw new RuntimeCamelException(e);
        }
    }

    /**
     * @return the {@link ExtensionContext.Store} in which the {@link CamelMainContext} should be stored.
     */
    private ExtensionContext.Store getContextStore(ExtensionContext context) {
        if (isMethodTest(context)) {
            return context.getStore(METHOD_NAMESPACE);
        }
        ExtensionContext sourceContext = context;
        if (context.getTestInstanceLifecycle().orElse(TestInstance.Lifecycle.PER_METHOD) == TestInstance.Lifecycle.PER_CLASS) {
            // In case it is per class get it from the parent context corresponding to the class context
            sourceContext = context.getParent().orElseThrow();
        }
        return sourceContext.getStore(NAMESPACE);
    }

    private boolean isMethodTest(ExtensionContext context) {
        return CamelMainContext.methodAnnotation(context).isPresent();
    }

    /**
     * Dump the route coverage for the given test if it is enabled.
     */
    private void dumpRouteCoverageIfNeeded(ExtensionContext context, long time, String currentTestName) throws Exception {
        // if we should dump route stats, then write that to a file
        if (isRouteCoverageEnabled(context)) {
            final Class<?> requiredTestClass = context.getRequiredTestClass();
            // In case of a {@code @Nested} test class, its name will be prefixed by the name of its outer classes
            String className = requiredTestClass.getName().substring(requiredTestClass.getPackageName().length() + 1);
            String dir = "target/camel-route-coverage";
            String name = String.format("%s-%s.xml", className, StringHelper.before(currentTestName, "("));

            final ModelCamelContext camelContext = getContextStore(context).get(CONTEXT, CamelMainContext.class).context();
            ManagedCamelContext mc = camelContext == null
                    ? null : camelContext.getCamelContextExtension().getContextPlugin(ManagedCamelContext.class);
            ManagedCamelContextMBean managedCamelContext = mc == null ? null : mc.getManagedCamelContext();
            if (managedCamelContext == null) {
                LOG.warn("Cannot dump route coverage to file as JMX is not enabled. "
                         + "Add camel-management JAR as dependency to enable JMX in the unit test classes.");
            } else {
                routeCoverageDumper.dump(managedCamelContext, camelContext, dir, name, requiredTestClass.getName(),
                        currentTestName,
                        time);
            }
        }
    }

    /**
     * Dump the route for the given test if it is enabled.
     */
    private void dumpRouteIfNeeded(ExtensionContext context, String currentTestName) throws Exception {
        String dump = getRouteDump(context);
        if (dump != null && !dump.isBlank()) {
            final Class<?> requiredTestClass = context.getRequiredTestClass();
            // In case of a {@code @Nested} test class, its name will be prefixed by the name of its outer classes
            String className = requiredTestClass.getName().substring(requiredTestClass.getPackageName().length() + 1);
            String dir = CamelContextTestHelper.getRouteDumpDir();
            if (dir == null) {
                dir = "target/camel-route-dump";
            }
            String ext = dump.toLowerCase();
            String name = String.format("%s-%s.%s", className, StringHelper.before(currentTestName, "("), ext);

            final ModelCamelContext camelContext = getContextStore(context).get(CONTEXT, CamelMainContext.class).context();
            DumpRoutesStrategy drs = camelContext.getCamelContextExtension().getContextPlugin(DumpRoutesStrategy.class);

            drs.setOutput(dir + "/" + name);
            drs.setInclude("*");
            drs.setLog(false);
            drs.setUriAsParameters(true);
            drs.dumpRoutes(dump);
        }
    }

    private void dumpRouteDiagramIfNeeded(ExtensionContext context) {
        String folder = getRouteDumpDiagramFolder(context);
        if (folder != null) {
            LOG.info("Dumping route diagrams to: {}", folder);
            CamelMainTest annotation = CamelMainContext.outerClassAnnotation(context);
            final ModelCamelContext camelContext = getContextStore(context).get(CONTEXT, CamelMainContext.class).context();
            DumpRoutesStrategy drs = camelContext.getCamelContextExtension().getContextPlugin(DumpRoutesStrategy.class);
            drs.setOutput(folder);
            drs.setInclude("*");
            drs.setLog(false);
            drs.setTopology(annotation.dumpRouteDiagramTopology());
            drs.setTopologyExternal(annotation.dumpRouteDiagramTopologyExternal());
            drs.setErrors(annotation.dumpRouteDiagramErrors());
            drs.dumpRoutes("png");
        }
    }

    /**
     * Indicates whether the route coverage is enabled according to the given extension context and the value of the
     * system property {@link org.apache.camel.test.junit6.util.CamelContextTestHelper#ROUTE_COVERAGE_ENABLED}.
     * <p/>
     * In case of {@code @Nested} test classes, the value is always extracted from the annotation of the outer class.
     *
     * @return {@code true} if the route coverage is enabled, {@code false} otherwise.
     */
    private boolean isRouteCoverageEnabled(ExtensionContext context) {
        return CamelContextTestHelper.isRouteCoverageEnabled(false)
                || CamelMainContext.outerClassAnnotation(context).dumpRouteCoverage();
    }

    /**
     * Indicates whether the route dump is enabled according to the given extension context and the value of the system
     * property {@link org.apache.camel.test.junit6.util.CamelContextTestHelper#ROUTE_DUMP_ENABLED}.
     * <p/>
     * In case of {@code @Nested} test classes, the value is always extracted from the annotation of the outer class.
     *
     * @return xml or yaml if the route dump is enabled, {@code null} otherwise.
     */
    private String getRouteDump(ExtensionContext context) {
        String dump = CamelContextTestHelper.getRouteDump(null);
        if (dump == null) {
            dump = CamelMainContext.outerClassAnnotation(context).dumpRoute();
        }
        return dump;
    }

    private String getRouteDumpDiagramFolder(ExtensionContext context) {
        String dir = CamelMainContext.outerClassAnnotation(context).dumpRouteDiagramFolder();
        if (dir != null && !dir.isBlank()) {
            return dir;
        } else {
            return null;
        }
    }

    /**
     * Indicates whether JMX should be used during testing according to the given extension context.
     * <p/>
     * In case of {@code @Nested} test classes, the value is always extracted from the annotation of the outer class.
     *
     * @return {@code true} if JMX should be used, {@code false} otherwise.
     */
    private boolean useJmx(ExtensionContext context) {
        return CamelMainContext.outerClassAnnotation(context).useJmx();
    }
}
