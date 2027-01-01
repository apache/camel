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
package org.apache.camel.main;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelConfiguration;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ExtendedCamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.cluster.CamelClusterView;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.health.HealthCheckRegistry;
import org.apache.camel.health.HealthCheckRepository;
import org.apache.camel.impl.debugger.DefaultDebugger;
import org.apache.camel.impl.engine.DefaultAsyncProcessorAwaitManager;
import org.apache.camel.impl.engine.DefaultEndpointServiceRegistry;
import org.apache.camel.impl.engine.DefaultInflightRepository;
import org.apache.camel.impl.engine.DefaultMessageHistoryFactory;
import org.apache.camel.impl.engine.DefaultReactiveExecutor;
import org.apache.camel.impl.engine.DefaultRouteController;
import org.apache.camel.impl.engine.DefaultRuntimeEndpointRegistry;
import org.apache.camel.impl.engine.DefaultShutdownStrategy;
import org.apache.camel.impl.engine.DefaultUnitOfWorkFactory;
import org.apache.camel.impl.engine.PrototypeExchangeFactory;
import org.apache.camel.impl.event.DefaultEventFactory;
import org.apache.camel.main.scan5.ScannedServices;
import org.apache.camel.main.scan5.ScannedServices.MyConverters;
import org.apache.camel.main.scan5.ScannedServices.MyEndpointStrategy;
import org.apache.camel.main.scan5.ScannedServices.MyLogListener;
import org.apache.camel.main.scan5.ScannedServices.MyNodeIdFactory;
import org.apache.camel.main.scan5.ScannedServices.MySecondCustomizer;
import org.apache.camel.main.scan5.ScannedServices.MyThreadPoolProfile;
import org.apache.camel.main.scan5.ScannedServices.MyUuidGenerator;
import org.apache.camel.main.scan5.ScannedServices.Order;
import org.apache.camel.main.scan5.ScannedServices.TheFirstCustomizer;
import org.apache.camel.processor.DefaultProcessorFactory;
import org.apache.camel.spi.AsyncProcessorAwaitManager;
import org.apache.camel.spi.EndpointServiceRegistry;
import org.apache.camel.spi.NodeIdFactory;
import org.apache.camel.spi.ProcessorFactory;
import org.apache.camel.spi.ThreadPoolProfile;
import org.apache.camel.spi.UnitOfWorkFactory;
import org.apache.camel.spi.UuidGenerator;
import org.apache.camel.spi.VariableRepository;
import org.apache.camel.spi.VariableRepositoryFactory;
import org.apache.camel.support.DefaultThreadPoolFactory;
import org.apache.camel.support.DefaultUuidGenerator;
import org.apache.camel.support.GlobalVariableRepository;
import org.apache.camel.support.SimpleUuidGenerator;
import org.apache.camel.support.cluster.AbstractCamelClusterService;
import org.apache.camel.vault.AwsVaultConfiguration;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The services that are bound to the registry after Camel Main has looked them up the first time must be in use, each
 * only once, and one that cannot be used must be logged.
 */
@Isolated
public class MainBindToRegistryServiceTest {

    private static final String LOGGER = DefaultConfigurationConfigurer.class.getName();

    private static final List<Class<?>> SERVICES = List.of(
            MyUuidGenerator.class, MyNodeIdFactory.class, MySecondCustomizer.class, TheFirstCustomizer.class,
            MyLogListener.class, MyEndpointStrategy.class, MyThreadPoolProfile.class, MyConverters.class);

    private final List<String> warnings = new CopyOnWriteArrayList<>();
    private AbstractAppender appender;

    @BeforeEach
    public void setUp() {
        ScannedServices.CALLS.clear();
        appender = new AbstractAppender("MainBindToRegistryServiceTest", null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (event.getLevel() == Level.WARN) {
                    warnings.add(event.getMessage().getFormattedMessage());
                }
            }
        };
        appender.start();
        LoggerContext ctx = (LoggerContext) LogManager.getContext(false);
        Configuration config = ctx.getConfiguration();
        LoggerConfig loggerConfig = new LoggerConfig(LOGGER, Level.WARN, true);
        loggerConfig.addAppender(appender, Level.WARN, null);
        config.addLogger(LOGGER, loggerConfig);
        ctx.updateLoggers();
    }

    @AfterEach
    public void tearDown() {
        LoggerContext ctx = (LoggerContext) LogManager.getContext(false);
        ctx.getConfiguration().removeLogger(LOGGER);
        ctx.updateLoggers();
        appender.stop();
    }

    @Test
    public void testPackageScan() throws Exception {
        Main main = new Main();
        main.configure().withBasePackageScan("org.apache.camel.main.scan5");
        assertServicesUsedOnce(main);
        assertEquals(0, count("lazy"), "a lazy bean is not created");
    }

    @Test
    public void testCamelBeans() throws Exception {
        Main main = new Main();
        for (Class<?> type : SERVICES) {
            main.addInitialProperty("camel.beans." + type.getSimpleName(), "#class:" + type.getName());
        }
        assertServicesUsedOnce(main);
    }

    @Test
    public void testBoundBeforeStart() throws Exception {
        Main main = new Main();
        for (Class<?> type : SERVICES) {
            main.bind(type.getSimpleName(), type.getDeclaredConstructor().newInstance());
        }
        assertServicesUsedOnce(main);
    }

    @Test
    public void testServiceSetInConfigurationIsKept() throws Exception {
        Main main = new Main();
        main.bind("ids", new PlainUuidGenerator());
        main.configure().addConfiguration(new SetUuidGenerator());
        // the lookup after the configuration does not use the bean again
        run(main, context -> assertInstanceOf(SimpleUuidGenerator.class, context.getUuidGenerator()));
    }

    @Test
    public void testTwoBeansBoundLate() throws Exception {
        Main main = new Main();
        main.addInitialProperty("camel.beans.ids1", "#class:" + PlainUuidGenerator.class.getName());
        main.addInitialProperty("camel.beans.ids2", "#class:" + PlainUuidGenerator.class.getName());
        run(main, context -> assertInstanceOf(DefaultUuidGenerator.class, context.getUuidGenerator()));
        assertWarning("UuidGenerator", "ids1", "ids2", "None of them is used");
    }

    @Test
    public void testTwoBeansBoundBeforeStart() throws Exception {
        Main main = new Main();
        main.bind("ids1", new PlainUuidGenerator());
        main.bind("ids2", new PlainUuidGenerator());
        run(main, context -> assertInstanceOf(DefaultUuidGenerator.class, context.getUuidGenerator()));
        assertWarning("UuidGenerator", "ids1", "ids2", "None of them is used");
    }

    @Test
    public void testSecondBeanBoundLateDoesNotReplaceTheFirst() throws Exception {
        PlainUuidGenerator first = new PlainUuidGenerator();
        Main main = new Main();
        main.bind("ids1", first);
        main.addInitialProperty("camel.beans.ids2", "#class:" + PlainUuidGenerator.class.getName());
        run(main, context -> assertSame(first, context.getUuidGenerator()));
        assertWarning("UuidGenerator", "ids1", "ids2", "The bean ids1 is used");
    }

    @Test
    public void testSameBeanWithTwoNames() throws Exception {
        PlainUuidGenerator ids = new PlainUuidGenerator();
        Main main = new Main();
        main.bind("ids1", ids);
        main.bind("ids2", ids);
        run(main, context -> assertSame(ids, context.getUuidGenerator()));
        assertEquals(List.of(), warnings);
    }

    @Test
    public void testBeanReplacedByName() throws Exception {
        PlainUuidGenerator first = new PlainUuidGenerator();
        Main main = new Main();
        main.bind("ids", first);
        main.addInitialProperty("camel.beans.ids", "#class:" + SimpleUuidGenerator.class.getName());
        run(main, context -> assertInstanceOf(SimpleUuidGenerator.class, context.getUuidGenerator()));
        assertEquals(List.of(), warnings);
    }

    @Test
    public void testBoundTooLate() throws Exception {
        Main main = new Main();
        main.addInitialProperty("camel.beans.myVault", "#class:" + AwsVaultConfiguration.class.getName());
        run(main, context -> assertNotSame(context.getRegistry().lookupByName("myVault"),
                context.getVaultConfiguration().getAwsVaultConfiguration()));
        assertWarning("myVault", "AwsVaultConfiguration", "main.bind");
    }

    @Test
    public void testNotTooLateWhenBoundBeforeStart() throws Exception {
        AwsVaultConfiguration vault = new AwsVaultConfiguration();
        DefaultRouteController controller = new DefaultRouteController();
        Main main = new Main();
        main.bind("myVault", vault);
        main.bind("myController", controller);
        run(main, context -> {
            assertSame(vault, context.getVaultConfiguration().getAwsVaultConfiguration());
            assertSame(controller, context.getRouteController());
        });
        assertEquals(List.of(), warnings);
    }

    @Test
    public void testVariablesAreKeptWithLateFactory() throws Exception {
        Main main = new Main();
        main.addInitialProperty("camel.variable.greeting", "Hi");
        main.addInitialProperty("camel.beans.variables", "#class:" + MyVariableRepositoryFactory.class.getName());
        // the variables are in the repository of the previous factory
        run(main, context -> assertEquals("Hi", context.getVariable("greeting")));
        assertWarning("variables", "VariableRepositoryFactory", "main.bind");
    }

    @Test
    public void testServiceBoundAndSetInConfiguration() throws Exception {
        BindAndSet configuration = new BindAndSet();
        Main main = new Main();
        main.configure().addConfiguration(configuration);
        run(main, context -> {
            assertSame(configuration.controller, context.getRouteController());
            assertSame(configuration.ids, context.getUuidGenerator());
        });
        // the beans are in use, also the one of a type that is too late
        assertEquals(List.of(), warnings);
    }

    @Test
    public void testServiceSetInConfigurationIsNotReplacedByLateBean() throws Exception {
        Main main = new Main();
        main.addInitialProperty("camel.beans.ids", "#class:" + PlainUuidGenerator.class.getName());
        main.configure().addConfiguration(new SetUuidGenerator());
        run(main, context -> assertInstanceOf(SimpleUuidGenerator.class, context.getUuidGenerator()));
        assertWarning("The bean ids of type UuidGenerator is not used", "SimpleUuidGenerator");
    }

    @Test
    public void testContextOptionChoosesTheBean() throws Exception {
        for (boolean early : new boolean[] { true, false }) {
            Main main = new Main();
            for (String name : List.of("ids1", "ids2")) {
                if (early) {
                    main.bind(name, new PlainUuidGenerator());
                } else {
                    main.addInitialProperty("camel.beans." + name, "#class:" + PlainUuidGenerator.class.getName());
                }
            }
            main.addInitialProperty("camel.context.uuidGenerator", "#bean:ids2");
            run(main, context -> assertSame(context.getRegistry().lookupByName("ids2"), context.getUuidGenerator()));
            assertEquals(List.of(), warnings);
        }
    }

    @Test
    public void testContextOptionsOfReplacedService() throws Exception {
        Main main = new Main();
        main.addInitialProperty("camel.beans.history", "#class:" + DefaultMessageHistoryFactory.class.getName());
        main.addInitialProperty("camel.beans.shutdown", "#class:" + DefaultShutdownStrategy.class.getName());
        main.addInitialProperty("camel.context.messageHistory", "false");
        main.addInitialProperty("camel.context.shutdownStrategy.timeout", "7");
        run(main, context -> {
            assertBean(context, DefaultMessageHistoryFactory.class, context.getMessageHistoryFactory());
            assertFalse(context.isMessageHistory());
            assertBean(context, DefaultShutdownStrategy.class, context.getShutdownStrategy());
            assertEquals(7, context.getShutdownStrategy().getTimeout());
        });
        assertEquals(List.of(), warnings);
    }

    @Test
    public void testRestart() throws Exception {
        Main main = new Main();
        main.configure().addConfiguration(new BindUuidGenerator());
        main.configure().addRoutesBuilder(new MyRoute());
        for (int i = 0; i < 2; i++) {
            try {
                main.start();
                assertInstanceOf(PlainUuidGenerator.class, main.getCamelContext().getUuidGenerator(), "run " + i);
            } finally {
                main.stop();
            }
        }
    }

    @Test
    public void testBoundByRouteBuilder() throws Exception {
        Main main = new Main();
        main.addInitialProperty("camel.beans.ids1", "#class:" + PlainUuidGenerator.class.getName());
        main.configure().addRoutesBuilder(new MyBindingRoute());
        run(main, context -> {
            context.createProducerTemplate().sendBody("direct:start", "Hello");
            assertSame(context.getRegistry().lookupByName("ids1"), context.getUuidGenerator());
            assertEquals("bean-123", context.getTypeConverter().convertTo(Order.class, "123").id());
            assertEquals(3, context.getExecutorServiceManager().getThreadPoolProfile("myPool").getPoolSize());
        });
        assertEquals(1, count("log:Hello"), "LogListener");
        assertEquals(List.of("first", "second:PlainUuidGenerator"), customizers());
        // the bean that the first lookup has used is kept
        assertWarning("ids1", "ids2", "The bean ids1 is used");
    }

    @Test
    public void testServicesWithOneBeanBoundByRouteBuilder() throws Exception {
        Main main = new Main();
        main.configure().addRoutesBuilder(new RouteBuilder() {
            @BindToRegistry
            public UuidGenerator ids() {
                return new PlainUuidGenerator();
            }

            @BindToRegistry
            public NodeIdFactory nodeIds() {
                return new MyNodeIdFactory();
            }

            @Override
            public void configure() {
                from("direct:bound").routeId("bound").log("${body}");
            }
        });
        run(main, context -> {
            assertInstanceOf(PlainUuidGenerator.class, context.getUuidGenerator());
            // the nodes get their id when the route is started, which is after the lookup
            assertEquals(1, context.getRoute("bound").filter("my-log*").size());
        });
        assertEquals(List.of(), warnings);
    }

    @Test
    public void testClusterService() throws Exception {
        for (boolean early : new boolean[] { true, false }) {
            MyClusterService.STARTED.set(0);
            Main main = new Main();
            if (early) {
                main.bind("cluster", new MyClusterService());
            } else {
                main.addInitialProperty("camel.beans.cluster", "#class:" + MyClusterService.class.getName());
            }
            run(main, context -> assertSame(context.getRegistry().lookupByName("cluster"),
                    context.hasService(MyClusterService.class)));
            assertEquals(1, MyClusterService.STARTED.get());
        }
        assertEquals(List.of(), warnings);
    }

    @Test
    public void testTwoDefaultThreadPoolProfiles() throws Exception {
        Main main = new Main();
        main.bind("def1", new MyDefaultProfile());
        main.addInitialProperty("camel.beans.def2", "#class:" + MyDefaultProfile.class.getName());
        run(main, context -> assertSame(context.getRegistry().lookupByName("def1"),
                context.getExecutorServiceManager().getDefaultThreadPoolProfile()));
        assertWarning("default ThreadPoolProfile", "def1", "def2", "The bean def1 is used");
    }

    @Test
    public void testDefaultThreadPoolProfileReplacedByName() throws Exception {
        MyDefaultProfile first = new MyDefaultProfile();
        Main main = new Main();
        main.bind("def", first);
        main.addInitialProperty("camel.beans.def", "#class:" + MyDefaultProfile.class.getName());
        run(main, context -> {
            assertNotSame(first, context.getRegistry().lookupByName("def"));
            assertSame(context.getRegistry().lookupByName("def"),
                    context.getExecutorServiceManager().getDefaultThreadPoolProfile());
        });
        assertEquals(List.of(), warnings);
    }

    @Test
    public void testThreadPoolPropertiesTakePrecedence() throws Exception {
        Main main = new Main();
        main.addInitialProperty("camel.beans.pool", "#class:" + MyThreadPoolProfile.class.getName());
        main.addInitialProperty("camel.beans.def", "#class:" + MyDefaultProfile.class.getName());
        main.addInitialProperty("camel.threadpool.maxPoolSize", "21");
        main.addInitialProperty("camel.threadpool.config[myPool].poolSize", "7");
        run(main, context -> {
            assertEquals(7, context.getExecutorServiceManager().getThreadPoolProfile("myPool").getPoolSize());
            assertEquals(21, context.getExecutorServiceManager().getDefaultThreadPoolProfile().getMaxPoolSize());
        });
        assertEquals(2, warnings.size(), warnings.toString());
        assertTrue(warnings.stream()
                .anyMatch(w -> w.contains("The bean MyThreadPoolProfile of type ThreadPoolProfile is not used")));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("The bean def of type ThreadPoolProfile is not used")));
    }

    @Test
    public void testDefaultThreadPoolProfile() throws Exception {
        Main main = new Main();
        main.addInitialProperty("camel.beans.def", "#class:" + MyDefaultProfile.class.getName());
        run(main, context -> assertEquals("myDefault",
                context.getExecutorServiceManager().getDefaultThreadPoolProfile().getId()));
    }

    @Test
    public void testOtherServicesWithOneBean() throws Exception {
        Main main = new Main();
        for (Class<?> type : List.of(DefaultInflightRepository.class, DefaultShutdownStrategy.class,
                DefaultMessageHistoryFactory.class, DefaultRuntimeEndpointRegistry.class, PrototypeExchangeFactory.class,
                DefaultReactiveExecutor.class, DefaultUnitOfWorkFactory.class, DefaultAsyncProcessorAwaitManager.class,
                DefaultProcessorFactory.class, DefaultThreadPoolFactory.class, DefaultEventFactory.class,
                DefaultDebugger.class)) {
            main.addInitialProperty("camel.beans." + type.getSimpleName(), "#class:" + type.getName());
        }
        main.configure().addConfiguration(new ContextServices());
        main.configure().addRoutesBuilder(new RouteBuilder() {
            @Override
            public void configure() {
                // the unit of work must use the same repository
                from("direct:inflight").process(
                        e -> e.getMessage().setBody(e.getContext().getInflightRepository().size()));
            }
        });
        run(main, context -> {
            ExtendedCamelContext ecc = context.getCamelContextExtension();
            assertBean(context, DefaultInflightRepository.class, context.getInflightRepository());
            assertBean(context, DefaultShutdownStrategy.class, context.getShutdownStrategy());
            assertBean(context, DefaultMessageHistoryFactory.class, context.getMessageHistoryFactory());
            assertBean(context, DefaultRuntimeEndpointRegistry.class, context.getRuntimeEndpointRegistry());
            assertBean(context, PrototypeExchangeFactory.class, ecc.getExchangeFactory());
            assertBean(context, DefaultReactiveExecutor.class, ecc.getReactiveExecutor());
            assertBean(context, DefaultUnitOfWorkFactory.class, ecc.getContextPlugin(UnitOfWorkFactory.class));
            assertBean(context, DefaultAsyncProcessorAwaitManager.class,
                    ecc.getContextPlugin(AsyncProcessorAwaitManager.class));
            assertBean(context, DefaultProcessorFactory.class, ecc.getContextPlugin(ProcessorFactory.class));
            assertBean(context, DefaultThreadPoolFactory.class, context.getExecutorServiceManager().getThreadPoolFactory());
            assertBean(context, DefaultEventFactory.class, context.getManagementStrategy().getEventFactory());
            assertBean(context, DefaultDebugger.class, context.getDebugger());
            assertBean(context, DefaultEndpointServiceRegistry.class, ecc.getContextPlugin(EndpointServiceRegistry.class));
            assertTrue(HealthCheckRegistry.get(context).getRepository("myRepository").isPresent(), "HealthCheckRepository");
            assertEquals(1, context.createProducerTemplate().requestBody("direct:inflight", null, Integer.class));
        });
        assertEquals(List.of(), warnings);
    }

    private static void assertBean(CamelContext context, Class<?> type, Object used) {
        assertSame(context.getRegistry().findSingleByType(type), used, type.getSimpleName());
    }

    private void assertServicesUsedOnce(Main main) throws Exception {
        run(main, context -> {
            Exchange out = context.createFluentProducerTemplate().to("direct:start").withBody("Hello").send();
            assertTrue(out.getExchangeId().startsWith("shop-"), "UuidGenerator: " + out.getExchangeId());
            assertEquals(1, context.getRoutes().get(0).filter("my-log*").size(), "NodeIdFactory");
            assertEquals(3, context.getExecutorServiceManager().getThreadPoolProfile("myPool").getPoolSize());
            assertEquals("bean-123", context.getTypeConverter().convertTo(Order.class, "123").id());
        });
        assertEquals(1, count("log:Hello"), "LogListener");
        assertEquals(1, count("endpoint:direct://start"), "EndpointStrategy");
        assertEquals(List.of("first", "second:MyUuidGenerator"),
                customizers(), "CamelContextCustomizer");
        assertEquals(List.of(), warnings);
    }

    private static void run(Main main, Consumer<CamelContext> assertions) throws Exception {
        main.configure().addRoutesBuilder(new MyRoute());
        try {
            main.start();
            assertions.accept(main.getCamelContext());
        } finally {
            main.stop();
        }
    }

    private void assertWarning(String... parts) {
        assertEquals(1, warnings.size(), warnings.toString());
        for (String part : parts) {
            assertTrue(warnings.get(0).contains(part), warnings.toString());
        }
    }

    private static List<String> customizers() {
        return ScannedServices.CALLS.stream().filter(c -> c.startsWith("first") || c.startsWith("second")).toList();
    }

    private static int count(String call) {
        return Collections.frequency(ScannedServices.CALLS, call);
    }

    public static class MyRoute extends RouteBuilder {
        @Override
        public void configure() {
            from("direct:start").log("${body}");
        }
    }

    public static class MyBindingRoute extends RouteBuilder {
        @Override
        public void configure() {
            from("direct:other").to("mock:other");
        }

        @BindToRegistry
        public UuidGenerator ids2() {
            return new PlainUuidGenerator();
        }

        @BindToRegistry
        public MyLogListener logListener() {
            return new MyLogListener();
        }

        @BindToRegistry
        public MyConverters converters() {
            return new MyConverters();
        }

        @BindToRegistry
        public MyThreadPoolProfile pool() {
            return new MyThreadPoolProfile();
        }

        @BindToRegistry
        public MySecondCustomizer second() {
            return new MySecondCustomizer();
        }

        @BindToRegistry
        public TheFirstCustomizer first() {
            return new TheFirstCustomizer();
        }
    }

    public static class BindUuidGenerator implements CamelConfiguration {
        @BindToRegistry
        public UuidGenerator ids = new PlainUuidGenerator();
    }

    public static class BindAndSet extends BindUuidGenerator {
        @BindToRegistry
        public DefaultRouteController controller = new DefaultRouteController();

        @Override
        public void configure(CamelContext camelContext) {
            camelContext.setUuidGenerator(ids);
            camelContext.setRouteController(controller);
        }
    }

    /** Does not find the variables that are set with another factory, unlike the default one. */
    public static class MyVariableRepositoryFactory implements VariableRepositoryFactory {
        private final VariableRepository repository = new GlobalVariableRepository();

        @Override
        public VariableRepository getVariableRepository(String id) {
            return repository;
        }
    }

    public static class MyClusterService extends AbstractCamelClusterService<CamelClusterView> {
        private static final AtomicInteger STARTED = new AtomicInteger();

        @Override
        protected void doStart() throws Exception {
            STARTED.incrementAndGet();
            super.doStart();
        }

        @Override
        protected CamelClusterView createView(String namespace) {
            return null;
        }
    }

    public static class SetUuidGenerator implements CamelConfiguration {
        @Override
        public void configure(CamelContext camelContext) {
            camelContext.setUuidGenerator(new SimpleUuidGenerator());
        }
    }

    public static class ContextServices implements CamelConfiguration {
        @BindToRegistry
        public DefaultEndpointServiceRegistry endpointServices(CamelContext context) {
            return new DefaultEndpointServiceRegistry(context);
        }

        @BindToRegistry
        public HealthCheckRepository checks() {
            return new HealthCheckRepository() {
                @Override
                public String getId() {
                    return "myRepository";
                }

                @Override
                public boolean isEnabled() {
                    return true;
                }

                @Override
                public void setEnabled(boolean enabled) {
                    // noop
                }

                @Override
                public Stream<HealthCheck> stream() {
                    return Stream.empty();
                }
            };
        }
    }

    /** Without the annotation, which also binds the bean with the name of the class. */
    public static class PlainUuidGenerator implements UuidGenerator {
        @Override
        public String generateUuid() {
            return "plain";
        }
    }

    public static class MyDefaultProfile extends ThreadPoolProfile {
        public MyDefaultProfile() {
            super("myDefault");
            setDefaultProfile(true);
            setMaxPoolSize(5);
        }
    }
}
