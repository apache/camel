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

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import org.apache.camel.CamelConfiguration;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.ExtendedCamelContext;
import org.apache.camel.NamedNode;
import org.apache.camel.Processor;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.builder.AdviceWith;
import org.apache.camel.builder.AdviceWithRouteBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.InterceptSendToMockEndpointStrategy;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.debugger.DefaultDebugger;
import org.apache.camel.main.MainConfigurationProperties;
import org.apache.camel.model.ModelCamelContext;
import org.apache.camel.model.ProcessorDefinition;
import org.apache.camel.spi.CamelBeanPostProcessor;
import org.apache.camel.spi.Registry;
import org.apache.camel.support.BreakpointSupport;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.support.PluginHelper;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.platform.commons.support.HierarchyTraversalMode;

import static org.apache.camel.support.ObjectHelper.invokeMethod;
import static org.apache.camel.util.ReflectionHelper.doWithFields;
import static org.apache.camel.util.ReflectionHelper.getField;
import static org.junit.platform.commons.support.AnnotationSupport.findAnnotatedMethods;
import static org.junit.platform.commons.support.AnnotationSupport.findAnnotation;

/**
 * An internal class representing the context of the test that is stored by the extension and closed automatically by
 * JUnit 6.
 */
final class CamelMainContext implements AutoCloseable {

    static Optional<CamelMainTest> methodAnnotation(ExtensionContext context) {
        return context.getTestMethod().flatMap(method -> findAnnotation(method, CamelMainTest.class));
    }

    static CamelMainTest outerClassAnnotation(ExtensionContext context) {
        return context.getRequiredTestInstances().getAllInstances().stream()
                .map(instance -> findAnnotation(instance.getClass(), CamelMainTest.class))
                .flatMap(Optional::stream).findFirst().or(() -> methodAnnotation(context)).orElseThrow();
    }

    /**
     * The Camel context used for the test.
     */
    private final ModelCamelContext camelContext;
    private boolean restoreInjection;

    /**
     * Construct a {@code CamelMainContext} with the given Camel context.
     *
     * @param camelContext the Camel context used for the test.
     */
    private CamelMainContext(ModelCamelContext camelContext) {
        this.camelContext = camelContext;
    }

    /**
     * @return the Camel context used for the test.
     */
    ModelCamelContext context() {
        return camelContext;
    }

    void markInjectionForRestore() {
        restoreInjection = true;
    }

    void restoreInjectionIfNeeded(ExtensionContext context) throws Exception {
        if (!restoreInjection) {
            return;
        }
        CamelBeanPostProcessor beanPostProcessor = PluginHelper.getBeanPostProcessor(camelContext.getCamelContextExtension());
        for (Object instance : context.getRequiredTestInstances().getAllInstances()) {
            initInstance(beanPostProcessor, instance);
        }
        restoreInjection = false;
    }

    private static void initInstance(CamelBeanPostProcessor beanPostProcessor, Object instance) throws Exception {
        String className = instance.getClass().getName();
        beanPostProcessor.postProcessBeforeInitialization(instance, className);
        beanPostProcessor.postProcessAfterInitialization(instance, className);
    }

    @Override
    public void close() throws Exception {
        camelContext.close();
    }

    /**
     * @param  context the extension context from which all the data needed to create an instance of
     *                 {@code CamelMainContext} is extracted
     * @return         a new instance of a {@code Builder}
     */
    static Builder builder(ExtensionContext context) {
        return new Builder(context);
    }

    /**
     * An inner class used to build an instance of {@code CamelMainContext}.
     */
    static final class Builder {

        /**
         * The annotations {@code CamelMainTest} could be extracted from the test instances.
         */
        private final List<CamelMainTest> annotations;
        /**
         * The test instances, ordered from outermost to innermost.
         */
        private final List<Object> instances;
        private final CamelMainTest methodAnnotation;
        private final Class<?> testClass;
        /**
         * The flag indicating whether JMX should be enabled.
         */
        private boolean useJmx;

        /**
         * The flag indicating whether CamelContext should auto start routes.
         */
        private boolean autoStartup = true;

        /**
         * Construct a {@code Builder} with the given extension context.
         *
         * @param context the extension context from which all the data needed to create an instance of
         *                {@code CamelMainContext} is extracted
         */
        private Builder(ExtensionContext context) {
            this.instances = context.getRequiredTestInstances().getAllInstances();
            this.methodAnnotation = CamelMainContext.methodAnnotation(context).orElse(null);
            this.annotations = Stream.concat(instances.stream()
                    .map(instance -> findAnnotation(instance.getClass(), CamelMainTest.class))
                    .flatMap(Optional::stream), Stream.ofNullable(methodAnnotation)).toList();
            this.testClass = context.getRequiredTestClass();
        }

        Builder useJmx(boolean useJmx) {
            this.useJmx = useJmx;
            return this;
        }

        Builder withAutoStartup(boolean autoStartup) {
            this.autoStartup = autoStartup;
            return this;
        }

        /**
         * Build the {@code CamelMainContext} and its underlying Camel context based on the data extracted from the
         * annotation {@code CamelMainTest}.
         *
         * @return           a new instance of {@code CamelMainContext} with its underlying Camel context started.
         * @throws Exception if an error occurs while initializing the Camel context.
         */
        CamelMainContext build() throws Exception {
            final ModelCamelContext camelContext = createCamelContext();
            try {
                final ExtendedCamelContext extendedCamelContext = camelContext.getCamelContextExtension();
                mockEndpointsIfNeeded(extendedCamelContext);
                configureShutdownTimeout(camelContext);
                configureDebuggerIfNeeded(camelContext);
                initCamelContext(camelContext);
                if (camelContext.isAutoStartup()) {
                    camelContext.setAutoStartup(autoStartup);
                }
                final CamelBeanPostProcessor beanPostProcessor = PluginHelper.getBeanPostProcessor(extendedCamelContext);
                for (Object instance : instances) {
                    initInstance(beanPostProcessor, instance);
                    replaceBeansInRegistry(camelContext.getRegistry(), instance);
                }
                for (CamelMainTest annotation : annotations) {
                    applyReplaceRouteFromWith(camelContext, annotation);
                    adviceRoutes(camelContext, beanPostProcessor, annotation);
                }
                camelContext.start();
                return new CamelMainContext(camelContext);
            } catch (Exception e) {
                try {
                    camelContext.close();
                } catch (Exception closeException) {
                    e.addSuppressed(closeException);
                }
                throw e;
            }
        }

        private ModelCamelContext createCamelContext() {
            String[] mocks
                    = annotations.stream().flatMap(a -> Arrays.stream(a.replaceEndpointsWithMock())).toArray(String[]::new);
            String[] stubs
                    = annotations.stream().flatMap(a -> Arrays.stream(a.replaceEndpointsWithStub())).toArray(String[]::new);
            if (mocks.length == 0 && stubs.length == 0) {
                return new DefaultCamelContext();
            }
            return new DefaultCamelContext() {
                @Override
                protected Endpoint doGetEndpoint(
                        String uri, String explicitRawUri, Map<String, Object> parameters, boolean normalized,
                        boolean prototype, boolean literalOptionBinding) {
                    String resolved = normalized ? uri : EndpointHelper.resolveEndpointUriPropertyPlaceholders(this, uri);
                    String replacement = replacementUri(this, resolved, mocks, stubs);
                    if (replacement != null) {
                        return super.doGetEndpoint(replacement, null, null, false, prototype, literalOptionBinding);
                    }
                    return super.doGetEndpoint(uri, explicitRawUri, parameters, normalized, prototype, literalOptionBinding);
                }
            };
        }

        private static String replacementUri(ModelCamelContext context, String uri, String[] mocks, String[] stubs) {
            if (uri.startsWith("mock:") || uri.startsWith("stub:")) {
                return null;
            }
            String prefix;
            if (Arrays.stream(mocks).anyMatch(pattern -> EndpointHelper.matchEndpoint(context, uri, pattern))) {
                prefix = "mock:";
            } else if (Arrays.stream(stubs).anyMatch(pattern -> EndpointHelper.matchEndpoint(context, uri, pattern))) {
                prefix = "stub:";
            } else {
                return null;
            }
            int query = uri.indexOf('?');
            return prefix + (query < 0 ? uri : uri.substring(0, query)).replaceFirst("://", ":");
        }

        /**
         * Configure the shutdown timeout to avoid waiting for too long.
         * <p/>
         * In case of {@code @Nested} test classes, the value is always extracted from the annotation of the outer
         * class.
         */
        private void configureShutdownTimeout(ModelCamelContext context) {
            // Get the value of the attribute from the annotation of the outer class
            context.getShutdownStrategy().setTimeout(annotations.getFirst().shutdownTimeout());
        }

        /**
         * Mock the endpoints corresponding to the patterns provided by {@link CamelMainTest#mockEndpoints()} and
         * {@link CamelMainTest#mockEndpointsAndSkip()} if any.
         * <p/>
         * {@code @Nested} test classes can configure patterns to mock endpoints. The value of those attributes set on
         * the innermost class is used.
         */
        private void mockEndpointsIfNeeded(ExtendedCamelContext context) {
            boolean mockEndpointsSet = false;
            boolean mockEndpointsAndSkipSet = false;
            for (int i = annotations.size() - 1; i >= 0; i--) {
                final CamelMainTest annotation = annotations.get(i);
                // enable auto mocking if enabled
                final String mockEndpoints = annotation.mockEndpoints();
                if (!mockEndpointsSet && !mockEndpoints.isEmpty()) {
                    mockEndpointsSet = true;
                    context.registerEndpointCallback(new InterceptSendToMockEndpointStrategy(mockEndpoints));
                }
                final String mockEndpointsAndSkip = annotation.mockEndpointsAndSkip();
                if (!mockEndpointsAndSkipSet && !mockEndpointsAndSkip.isEmpty()) {
                    mockEndpointsAndSkipSet = true;
                    context.registerEndpointCallback(new InterceptSendToMockEndpointStrategy(mockEndpointsAndSkip, true));
                }
            }
        }

        /**
         * Configure the debug mode if the test instance is of type {@link DebuggerCallback} in a such way that the
         * callback methods {@link DebuggerCallback#debugBefore} and {@link DebuggerCallback#debugAfter} are called when
         * executing the routes.
         * <p/>
         * In case of {@code @Nested} test classes, the instance used to check if the debug mode needs to be enabled is
         * the instance of the outer class.
         */
        private void configureDebuggerIfNeeded(ModelCamelContext context) {
            // Get the instance of the outer class
            Object instance = getOuterClassInstance();
            if (instance instanceof DebuggerCallback callback) {
                context.setDebugging(true);
                context.setDebugger(new DefaultDebugger());
                context.getDebugger().addBreakpoint(new BreakpointSupport() {
                    @Override
                    public void beforeProcess(Exchange exchange, Processor processor, NamedNode definition) {
                        callback.debugBefore(exchange, processor, (ProcessorDefinition<?>) definition, definition.getId(),
                                definition.getLabel());
                    }

                    @Override
                    public void afterProcess(Exchange exchange, Processor processor, NamedNode definition, long timeTaken) {
                        callback.debugAfter(exchange, processor, (ProcessorDefinition<?>) definition, definition.getId(),
                                definition.getLabel(), timeTaken);
                    }
                });
            }
        }

        /**
         * Initialize the given Camel context like a Camel Main application based on what could be extracted from the
         * annotation {@link CamelMainTest}.
         */
        private void initCamelContext(ModelCamelContext context) throws Exception {
            createMainForTest().init(context);
        }

        /**
         * Create a new Camel Main application for test based on what could be extracted from the annotation
         * {@link CamelMainTest}.
         */
        private MainForTest createMainForTest() {
            final MainForTest main = new MainForTest();
            main.configure().setJmxEnabled(useJmx);
            for (int i = 0; i < annotations.size(); i++) {
                CamelMainTest annotation = annotations.get(i);
                configureMainClass(main, annotation);
                addConfigurationClasses(main, annotation);
                configureOverrideProperties(main, annotation.properties());
                configurePropertyPlaceholderLocations(main, annotation,
                        methodAnnotation != null && i == annotations.size() - 1);
                main.addRouteLocations(annotation.value());
                main.addRouteLocations(annotation.routeLocations());
            }
            for (Object instance : instances) {
                invokeConfigureMethods(main, instance);
            }
            if (methodAnnotation != null) {
                discoverMethodRoutes(main);
            }
            return main;
        }

        private void discoverMethodRoutes(MainForTest main) {
            if (methodAnnotation.value().length == 0 && methodAnnotation.routeLocations().length == 0) {
                for (String extension : List.of(".camel.yaml", ".camel.xml")) {
                    String resource = testClass.getSimpleName() + extension;
                    if (testClass.getResource(resource) != null) {
                        main.addRouteLocations(classpathResource(testClass, resource));
                    }
                }
            }
        }

        private String classpathResource(Class<?> owner, String resource) {
            String packagePath = owner.getPackageName().replace('.', '/');
            return "classpath:" + (packagePath.isEmpty() ? "" : packagePath + "/") + resource;
        }

        /**
         * Configure the main class to use in the given Camel Main application for test.
         * <p/>
         * {@code @Nested} test classes can configure a main class.
         */
        private void configureMainClass(MainForTest main, CamelMainTest annotation) {
            final Class<?> mainClass = annotation.mainClass();
            if (mainClass != void.class) {
                main.configure().withBasePackageScan(mainClass.getPackageName());
            }
        }

        /**
         * Add the additional configuration classes to the global configuration.
         * <p/>
         * {@code @Nested} test classes can provide additional configuration classes.
         */
        private void addConfigurationClasses(MainForTest main, CamelMainTest annotation) {
            // Add the configuration classes if any
            for (Class<? extends CamelConfiguration> configurationClass : annotation.configurationClasses()) {
                main.configure().addConfiguration(configurationClass);
            }
        }

        /**
         * Instantiate automatically all the route builders retrieved from the annotations {@link AdviceRouteMapping}
         * using the default constructor, then inject all the Camel related object instances into the created instances
         * and finally use these created instances to advice the routes corresponding to
         * {@link AdviceRouteMapping#route()}.
         * <p/>
         * {@code @Nested} test classes can provide additional advices.
         *
         * @throws Exception if a route builder could not be created or initialized, or if a route could not be advised.
         */
        private void adviceRoutes(ModelCamelContext context, CamelBeanPostProcessor beanPostProcessor, CamelMainTest annotation)
                throws Exception {
            for (AdviceRouteMapping adviceRouteMapping : annotation.advices()) {
                final Class<? extends RouteBuilder> adviceClass = adviceRouteMapping.advice();
                try {
                    final Constructor<?> constructor = adviceClass.getDeclaredConstructor();
                    if (constructor.trySetAccessible()) {
                        RouteBuilder advice = adviceClass.cast(constructor.newInstance());
                        beanPostProcessor.postProcessBeforeInitialization(advice, advice.getClass().getName());
                        beanPostProcessor.postProcessAfterInitialization(advice, advice.getClass().getName());
                        AdviceWith.adviceWith(context.getRouteDefinition(adviceRouteMapping.route()), context, advice);
                    } else {
                        throw new RuntimeCamelException(
                                String.format(
                                        "The default constructor of the class %s is not accessible since it is in a package that is not opened to the extension.",
                                        adviceClass.getName()));
                    }
                } catch (NoSuchMethodException e) {
                    throw new RuntimeCamelException(
                            String.format("Could not find the default constructor of the class %s.", adviceClass.getName()), e);
                } catch (IllegalAccessException | InvocationTargetException | InstantiationException e) {
                    throw new RuntimeCamelException(e);
                }
            }
        }

        /**
         * For all uris and ids extracted from {@link CamelMainTest#replaceRouteFromWith()}, replace the from endpoint
         * in the route corresponding to the extracted id with the extracted uri knowing that the expected format is
         * {@code "route-id-1=new-uri-1", "route-id-2=new-uri-1", ...}.
         * <p/>
         * {@code @Nested} test classes can provide additional uris and ids.
         *
         * @throws Exception if the content of {@link CamelMainTest#replaceRouteFromWith()} doesn't have the expected
         *                   format or a route could not be advised.
         */
        private void applyReplaceRouteFromWith(ModelCamelContext context, CamelMainTest annotation) throws Exception {
            for (final String fromEndpoint : annotation.replaceRouteFromWith()) {
                final int index = fromEndpoint.indexOf('=');
                if (index == -1) {
                    throw new RuntimeCamelException(
                            "The attribute replaceRouteFromWith doesn't have the expected format, it should be of type \"route-id-1=new-uri-1\", ...");
                }
                AdviceWith.adviceWith(context.getRouteDefinition(fromEndpoint.substring(0, index)), context,
                        new AdviceWithRouteBuilder() {
                            @Override
                            public void configure() {
                                replaceFromWith(fromEndpoint.substring(index + 1));
                            }
                        });
            }
        }

        /**
         * For all methods or fields annotated with {@link ReplaceInRegistry}, replace in the registry the beans
         * corresponding to their name and type.
         *
         * @throws RuntimeCamelException if an annotated method could not be invoked or an annotated field cannot be
         *                               accessed, or if the annotated method has parameters.
         */
        private void replaceBeansInRegistry(Registry registry, Object instance) {
            final Class<?> requiredTestClass = instance.getClass();
            for (Method method : findAnnotatedMethods(requiredTestClass, ReplaceInRegistry.class,
                    HierarchyTraversalMode.TOP_DOWN)) {
                Class<?>[] parameterTypes = method.getParameterTypes();
                if (parameterTypes.length == 0) {
                    if (method.trySetAccessible()) {
                        registry.bind(method.getName(), method.getReturnType(), invokeMethod(method, instance));
                    } else {
                        throw new RuntimeCamelException(
                                String.format(
                                        "The method %s is not accessible since it is in a package that is not opened to the extension.",
                                        method.getName()));
                    }
                } else {
                    throw new RuntimeCamelException(
                            String.format("The method %s should not have any parameter.", method.getName()));
                }
            }
            doWithFields(requiredTestClass, field -> {
                if (field.isAnnotationPresent(ReplaceInRegistry.class)) {
                    if (field.trySetAccessible()) {
                        registry.bind(field.getName(), field.getType(), getField(field, instance));
                    } else {
                        throw new RuntimeCamelException(
                                String.format(
                                        "The field %s is not accessible since it is in a package that is not opened to the extension.",
                                        field.getName()));
                    }
                }
            });
        }

        /**
         * Invoke all methods annotated with {@link Configure} that have one parameter of type
         * {@link MainConfigurationProperties}.
         *
         * @throws RuntimeCamelException if an annotated method could not be invoked or has invalid parameters.
         */
        private void invokeConfigureMethods(MainForTest main, Object instance) {
            for (Method method : findAnnotatedMethods(instance.getClass(), Configure.class, HierarchyTraversalMode.TOP_DOWN)) {
                Class<?>[] parameterTypes = method.getParameterTypes();
                if (parameterTypes.length == 1 && parameterTypes[0] == MainConfigurationProperties.class) {
                    if (method.trySetAccessible()) {
                        invokeMethod(method, instance, main.configure());
                    } else {
                        throw new RuntimeCamelException(
                                String.format(
                                        "The method %s is not accessible since it is in a package that is not opened to the extension.",
                                        method.getName()));
                    }
                } else {
                    throw new RuntimeCamelException(
                            String.format(
                                    "The method %s should have one single parameter of type MainConfigurationProperties.",
                                    method.getName()));
                }
            }
        }

        /**
         * Configures as override properties all the properties extracted from {@link CamelMainTest#properties()}
         * knowing that the expected format is
         * {@code "property-key-1=property-value-1", "property-key-2=property-value-2", ...}.
         *
         * {@code @Nested} test classes can provide properties as override properties.
         *
         * @throws RuntimeCamelException if the content of {@link CamelMainTest#properties()} doesn't have the expected
         *                               format.
         */
        private void configureOverrideProperties(MainForTest main, String[] properties) {
            for (String property : properties) {
                final int index = property.indexOf('=');
                if (index == -1) {
                    throw new RuntimeCamelException(
                            "The attribute properties doesn't have the expected format, it should be of type \"key-1=value-1\", ...");
                }
                main.addOverrideProperty(property.substring(0, index), property.substring(index + 1));
            }
        }

        /**
         * Configure the property placeholder locations from the content of
         * {@link CamelMainTest#propertyPlaceholderLocations()} if set otherwise from
         * {@link CamelMainTest#propertyPlaceholderFileName()} if set in such way that the locations will be in the
         * package of the test class or in the default package.
         * <p/>
         * {@code @Nested} test classes can configure the property placeholder locations.
         */
        private void configurePropertyPlaceholderLocations(MainForTest main, CamelMainTest annotation, boolean method) {
            String locations;
            if (annotation.propertyPlaceholderLocations().length > 0) {
                locations = String.join(",", annotation.propertyPlaceholderLocations());
            } else if (!annotation.propertyPlaceholderFileName().isEmpty()) {
                String name = annotation.propertyPlaceholderFileName();
                Class<?> owner = method ? testClass : getOuterClassInstance().getClass();
                locations = classpathResource(owner, name) + ";optional=true,classpath:" + name + ";optional=true";
            } else if (method && testClass.getResource(testClass.getSimpleName() + ".properties") != null) {
                locations = classpathResource(testClass, testClass.getSimpleName() + ".properties");
            } else {
                return;
            }
            if (method) {
                main.setMethodPropertyLocations(locations);
            } else {
                main.setPropertyPlaceholderLocations(locations);
            }
        }

        /**
         * @return the instance of the outer class.
         */
        private Object getOuterClassInstance() {
            return instances.get(0);
        }
    }
}
