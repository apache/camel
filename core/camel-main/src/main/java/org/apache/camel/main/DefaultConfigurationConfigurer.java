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

import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ExtendedCamelContext;
import org.apache.camel.TypeConverters;
import org.apache.camel.cluster.CamelClusterService;
import org.apache.camel.console.DevConsole;
import org.apache.camel.console.DevConsoleRegistry;
import org.apache.camel.health.HealthCheckRegistry;
import org.apache.camel.health.HealthCheckRepository;
import org.apache.camel.impl.debugger.BacklogTracer;
import org.apache.camel.impl.debugger.DebuggerJmxConnectorService;
import org.apache.camel.impl.debugger.DefaultBacklogDebugger;
import org.apache.camel.impl.engine.DefaultCompileStrategy;
import org.apache.camel.impl.engine.PooledExchangeFactory;
import org.apache.camel.impl.engine.PooledProcessorExchangeFactory;
import org.apache.camel.impl.engine.PrototypeExchangeFactory;
import org.apache.camel.impl.engine.PrototypeProcessorExchangeFactory;
import org.apache.camel.model.BeanFactoryDefinition;
import org.apache.camel.model.Model;
import org.apache.camel.model.ModelCamelContext;
import org.apache.camel.model.ModelLifecycleStrategy;
import org.apache.camel.spi.AsyncProcessorAwaitManager;
import org.apache.camel.spi.BacklogDebugger;
import org.apache.camel.spi.BeanIntrospection;
import org.apache.camel.spi.CamelContextCustomizer;
import org.apache.camel.spi.ClassResolver;
import org.apache.camel.spi.CliConnectorFactory;
import org.apache.camel.spi.CompileStrategy;
import org.apache.camel.spi.ContextReloadStrategy;
import org.apache.camel.spi.Debugger;
import org.apache.camel.spi.DumpRoutesStrategy;
import org.apache.camel.spi.EndpointServiceRegistry;
import org.apache.camel.spi.EndpointStrategy;
import org.apache.camel.spi.EventFactory;
import org.apache.camel.spi.EventNotifier;
import org.apache.camel.spi.ExchangeFactory;
import org.apache.camel.spi.ExecutorServiceManager;
import org.apache.camel.spi.FactoryFinderResolver;
import org.apache.camel.spi.GroovyScriptCompiler;
import org.apache.camel.spi.InflightRepository;
import org.apache.camel.spi.InterceptStrategy;
import org.apache.camel.spi.LifecycleStrategy;
import org.apache.camel.spi.LogListener;
import org.apache.camel.spi.ManagementObjectNameStrategy;
import org.apache.camel.spi.ManagementStrategy;
import org.apache.camel.spi.MessageHistoryFactory;
import org.apache.camel.spi.ModelJAXBContextFactory;
import org.apache.camel.spi.NodeIdFactory;
import org.apache.camel.spi.PeriodTaskScheduler;
import org.apache.camel.spi.ProcessorFactory;
import org.apache.camel.spi.PropertiesComponent;
import org.apache.camel.spi.ReactiveExecutor;
import org.apache.camel.spi.Registry;
import org.apache.camel.spi.Resource;
import org.apache.camel.spi.RouteController;
import org.apache.camel.spi.RoutePolicyFactory;
import org.apache.camel.spi.RuntimeEndpointRegistry;
import org.apache.camel.spi.ShutdownStrategy;
import org.apache.camel.spi.StartupConditionStrategy;
import org.apache.camel.spi.StartupStepRecorder;
import org.apache.camel.spi.StreamCachingStrategy;
import org.apache.camel.spi.ThreadPoolFactory;
import org.apache.camel.spi.ThreadPoolProfile;
import org.apache.camel.spi.UnitOfWorkFactory;
import org.apache.camel.spi.UuidGenerator;
import org.apache.camel.spi.VariableRepositoryFactory;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.ClassicUuidGenerator;
import org.apache.camel.support.DefaultContextReloadStrategy;
import org.apache.camel.support.DefaultUuidGenerator;
import org.apache.camel.support.LifecycleStrategySupport;
import org.apache.camel.support.OffUuidGenerator;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.RouteWatcherReloadStrategy;
import org.apache.camel.support.ShortUuidGenerator;
import org.apache.camel.support.SimpleUuidGenerator;
import org.apache.camel.support.jsse.GlobalSSLContextParametersSupplier;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.support.startup.BacklogStartupStepRecorder;
import org.apache.camel.support.startup.LoggingStartupStepRecorder;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.vault.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * To configure the {@link DefaultConfigurationProperties} on {@link org.apache.camel.CamelContext} used by Camel Main,
 * Camel Spring Boot and other runtimes.
 */
public final class DefaultConfigurationConfigurer {

    public static final Logger LOG = LoggerFactory.getLogger(DefaultConfigurationConfigurer.class);

    // the id of the default profile of BaseExecutorServiceManager
    private static final String BUILT_IN_THREAD_POOL_PROFILE = "defaultThreadPoolProfile";

    // the services that cannot be replaced after the auto configuration
    private static final List<Class<?>> TOO_LATE_SERVICES = List.of(
            StartupStepRecorder.class, CliConnectorFactory.class, PropertiesComponent.class, BacklogTracer.class,
            BacklogDebugger.class, ManagementStrategy.class, ClassResolver.class, FactoryFinderResolver.class,
            RouteController.class, ExecutorServiceManager.class, GlobalSSLContextParametersSupplier.class,
            HealthCheckRegistry.class, DevConsoleRegistry.class, AwsVaultConfiguration.class, GcpVaultConfiguration.class,
            AzureVaultConfiguration.class, HashicorpVaultConfiguration.class, KubernetesVaultConfiguration.class,
            KubernetesConfigMapVaultConfiguration.class, IBMSecretsManagerVaultConfiguration.class,
            CyberArkVaultConfiguration.class, SpringCloudConfigConfiguration.class, SqlVaultConfiguration.class);

    private DefaultConfigurationConfigurer() {
    }

    /**
     * Configures the {@link CamelContext} with the configuration.
     *
     * @param camelContext the camel context
     * @param config       the configuration
     */
    @SuppressWarnings("deprecation")
    public static void configure(CamelContext camelContext, DefaultConfigurationProperties<?> config) throws Exception {
        ExtendedCamelContext ecc = camelContext.getCamelContextExtension();

        if (config.getAdditionalSensitiveKeywords() != null) {
            ecc.setAdditionalSensitiveKeywords(config.getAdditionalSensitiveKeywords());
        }
        if (config.getStartupRecorder() != null) {
            if ("false".equals(config.getStartupRecorder()) || "off".equals(config.getStartupRecorder())) {
                ecc.getStartupStepRecorder().setEnabled(false);
            } else if ("logging".equals(config.getStartupRecorder())) {
                if (!(ecc.getStartupStepRecorder() instanceof LoggingStartupStepRecorder)) {
                    ecc.setStartupStepRecorder(new LoggingStartupStepRecorder());
                }
            } else if ("backlog".equals(config.getStartupRecorder())) {
                if (!(ecc.getStartupStepRecorder() instanceof BacklogStartupStepRecorder)) {
                    ecc.setStartupStepRecorder(new BacklogStartupStepRecorder());
                }
            } else if ("java-flight-recorder".equals(config.getStartupRecorder())
                    || "jfr".equals(config.getStartupRecorder())) {
                if (!ecc.getStartupStepRecorder().getClass().getName().startsWith("org.apache.camel.startup.jfr")) {
                    throw new IllegalArgumentException(
                            "Cannot find Camel Java Flight Recorder on classpath. Add camel-jfr to classpath.");
                }
            }
        }
        ecc.getStartupStepRecorder().setMaxDepth(config.getStartupRecorderMaxDepth());
        ecc.getStartupStepRecorder().setRecording(config.isStartupRecorderRecording());
        ecc.getStartupStepRecorder().setStartupRecorderDuration(config.getStartupRecorderDuration());
        ecc.getStartupStepRecorder().setRecordingDir(config.getStartupRecorderDir());
        ecc.getStartupStepRecorder().setRecordingProfile(config.getStartupRecorderProfile());

        PluginHelper.getBeanPostProcessor(ecc).setEnabled(config.isBeanPostProcessorEnabled());
        final BeanIntrospection beanIntrospection = PluginHelper.getBeanIntrospection(ecc);
        beanIntrospection.setExtendedStatistics(config.isBeanIntrospectionExtendedStatistics());
        if (config.getBeanIntrospectionLoggingLevel() != null) {
            beanIntrospection.setLoggingLevel(config.getBeanIntrospectionLoggingLevel());
        }
        beanIntrospection.afterPropertiesConfigured(camelContext);

        if ("pooled".equals(config.getExchangeFactory())) {
            LOG.warn(
                    "Exchange pooling (exchangeFactory=pooled) is deprecated and will be removed in a future release. Please remove the 'camel.main.exchange-factory=pooled' configuration.");
            ecc.setExchangeFactory(new PooledExchangeFactory());
            ecc.setProcessorExchangeFactory(new PooledProcessorExchangeFactory());
        } else if ("prototype".equals(config.getExchangeFactory())) {
            ecc.setExchangeFactory(new PrototypeExchangeFactory());
            ecc.setProcessorExchangeFactory(new PrototypeProcessorExchangeFactory());
        }
        ecc.getExchangeFactory().setCapacity(config.getExchangeFactoryCapacity());
        ecc.getProcessorExchangeFactory().setCapacity(config.getExchangeFactoryCapacity());
        ecc.getExchangeFactory().setStatisticsEnabled(config.isExchangeFactoryStatisticsEnabled());
        ecc.getProcessorExchangeFactory().setStatisticsEnabled(config.isExchangeFactoryStatisticsEnabled());

        if (!config.isJmxEnabled()) {
            camelContext.disableJMX();
        }

        if (config.getName() != null) {
            ecc.setName(config.getName());
        }
        if (config.getDescription() != null) {
            ecc.setDescription(config.getDescription());
        }
        if (config.getStartupSummaryLevel() != null) {
            camelContext.setStartupSummaryLevel(config.getStartupSummaryLevel());
        }

        if (config.getShutdownTimeout() > 0) {
            camelContext.getShutdownStrategy().setTimeout(config.getShutdownTimeout());
        }
        camelContext.getShutdownStrategy().setSuppressLoggingOnTimeout(config.isShutdownSuppressLoggingOnTimeout());
        camelContext.getShutdownStrategy().setShutdownNowOnTimeout(config.isShutdownNowOnTimeout());
        camelContext.getShutdownStrategy().setShutdownRoutesInReverseOrder(config.isShutdownRoutesInReverseOrder());
        camelContext.getShutdownStrategy()
                .setLogInflightExchangesOnTimeout(config.isShutdownLogInflightExchangesOnTimeout());

        camelContext.getInflightRepository().setInflightBrowseEnabled(config.isInflightRepositoryBrowseEnabled());

        // error registry is configured via ErrorRegistryConfigurationProperties (camel.errorRegistry.*)

        if (config.getLogDebugMaxChars() != 0) {
            camelContext.getGlobalOptions().put(Exchange.LOG_DEBUG_BODY_MAX_CHARS,
                    Integer.toString(config.getLogDebugMaxChars()));
        }

        // stream caching
        camelContext.setStreamCaching(config.isStreamCachingEnabled());
        camelContext.getStreamCachingStrategy().setAllowClasses(config.getStreamCachingAllowClasses());
        camelContext.getStreamCachingStrategy().setDenyClasses(config.getStreamCachingDenyClasses());
        camelContext.getStreamCachingStrategy().setSpoolEnabled(config.isStreamCachingSpoolEnabled());
        camelContext.getStreamCachingStrategy().setAnySpoolRules(config.isStreamCachingAnySpoolRules());
        if (config.getStreamCachingBufferSize() > 0) {
            camelContext.getStreamCachingStrategy().setBufferSize(config.getStreamCachingBufferSize());
        }
        if (config.isStreamCachingStatisticsEnabled()) {
            camelContext.getStreamCachingStrategy().getStatistics().setStatisticsEnabled(true);
        }
        camelContext.getStreamCachingStrategy()
                .setRemoveSpoolDirectoryWhenStopping(config.isStreamCachingRemoveSpoolDirectoryWhenStopping());
        camelContext.getStreamCachingStrategy().setSpoolCipher(config.getStreamCachingSpoolCipher());
        if (config.getStreamCachingSpoolDirectory() != null) {
            camelContext.getStreamCachingStrategy().setSpoolDirectory(config.getStreamCachingSpoolDirectory());
        }
        if (config.getStreamCachingSpoolThreshold() != 0) {
            camelContext.getStreamCachingStrategy().setSpoolThreshold(config.getStreamCachingSpoolThreshold());
        }
        if (config.getStreamCachingSpoolUsedHeapMemoryLimit() != null) {
            StreamCachingStrategy.SpoolUsedHeapMemoryLimit limit;
            if ("Committed".equalsIgnoreCase(config.getStreamCachingSpoolUsedHeapMemoryLimit())) {
                limit = StreamCachingStrategy.SpoolUsedHeapMemoryLimit.Committed;
            } else if ("Max".equalsIgnoreCase(config.getStreamCachingSpoolUsedHeapMemoryLimit())) {
                limit = StreamCachingStrategy.SpoolUsedHeapMemoryLimit.Max;
            } else {
                throw new IllegalArgumentException(
                        "Invalid option " + config.getStreamCachingSpoolUsedHeapMemoryLimit()
                                                   + " must either be Committed or Max");
            }
            camelContext.getStreamCachingStrategy().setSpoolUsedHeapMemoryLimit(limit);
        }
        if (config.getStreamCachingSpoolUsedHeapMemoryThreshold() != 0) {
            camelContext.getStreamCachingStrategy()
                    .setSpoolUsedHeapMemoryThreshold(config.getStreamCachingSpoolUsedHeapMemoryThreshold());
        }
        if (config.getStreamCachingSpoolRules() != null) {
            for (String ref : config.getStreamCachingSpoolRules().split(",")) {
                var custom = CamelContextHelper.mandatoryLookup(camelContext, ref.trim(),
                        StreamCachingStrategy.SpoolRule.class);
                camelContext.getStreamCachingStrategy().addSpoolRule(custom);
            }
        }

        // message size
        camelContext.setMessageSize(config.isMessageSizeEnabled());

        if ("default".equals(config.getUuidGenerator())) {
            camelContext.setUuidGenerator(new DefaultUuidGenerator());
        } else if ("short".equals(config.getUuidGenerator())) {
            camelContext.setUuidGenerator(new ShortUuidGenerator());
        } else if ("classic".equals(config.getUuidGenerator())) {
            camelContext.setUuidGenerator(new ClassicUuidGenerator());
        } else if ("simple".equals(config.getUuidGenerator())) {
            camelContext.setUuidGenerator(new SimpleUuidGenerator());
        } else if ("off".equals(config.getUuidGenerator())) {
            camelContext.setUuidGenerator(new OffUuidGenerator());
            LOG.warn("Using OffUuidGenerator (Only intended for development purposes)");
        }

        if (config.getLogName() != null) {
            camelContext.getGlobalOptions().put(Exchange.LOG_EIP_NAME, config.getLogName());
        }
        if (config.getLogLanguage() != null) {
            camelContext.getGlobalOptions().put(Exchange.LOG_EIP_LANGUAGE, config.getLogLanguage());
        }
        camelContext.setLogMask(config.isLogMask());
        camelContext.setLogExhaustedMessageBody(config.isLogExhaustedMessageBody());
        camelContext.setAutoStartup(config.isAutoStartup());
        camelContext.setAutoStartupExcludePattern(config.getAutoStartupExcludePattern());
        camelContext.setAllowUseOriginalMessage(config.isAllowUseOriginalMessage());
        camelContext.setCaseInsensitiveHeaders(config.isCaseInsensitiveHeaders());
        camelContext.setAutowiredEnabled(config.isAutowiredEnabled());
        camelContext.setUseBreadcrumb(config.isUseBreadcrumb());
        camelContext.setUseDataType(config.isUseDataType());
        camelContext.setDumpRoutes(config.getDumpRoutes());
        // Deprecated since 4.19.0
        camelContext.setUseMDCLogging(config.isUseMdcLogging());
        // Deprecated since 4.19.0
        camelContext.setMDCLoggingKeysPattern(config.getMdcLoggingKeysPattern());
        camelContext.setLoadTypeConverters(config.isLoadTypeConverters());
        camelContext.setTypeConverterStatisticsEnabled(config.isTypeConverterStatisticsEnabled());
        camelContext.setLoadHealthChecks(config.isLoadHealthChecks());
        camelContext.setDevConsole(config.isDevConsoleEnabled());
        camelContext.setModeline(config.isModeline());
        if (config.isRoutesReloadEnabled()) {
            RouteWatcherReloadStrategy reloader = new RouteWatcherReloadStrategy(
                    config.getRoutesReloadDirectory(), config.isRoutesReloadDirectoryRecursive());
            reloader.setPattern(config.getRoutesReloadPattern());
            reloader.setRemoveAllRoutes(config.isRoutesReloadRemoveAllRoutes());
            if (config.getRoutesReloadInterval() > 0) {
                reloader.setPollTimeout(config.getRoutesReloadInterval());
            }
            // the files that declare beans, so a bean is created again when its Java class changes
            reloader.setBeanResources(() -> {
                Model model = camelContext.getCamelContextExtension().getContextPlugin(Model.class);
                if (model == null) {
                    return null;
                }
                Set<Resource> answer = new LinkedHashSet<>();
                for (BeanFactoryDefinition<?> bean : model.getCustomBeans()) {
                    if (bean.getResource() != null) {
                        answer.add(bean.getResource());
                    }
                }
                return answer;
            });
            camelContext.addService(reloader);
            // disable contentCache on resource-based components so that resource files (e.g. XSLT
            // stylesheets, templates) are reloaded live without restarting routes
            camelContext.addLifecycleStrategy(new DevModeContentCacheStrategy());
        }
        if (config.getDumpRoutes() != null) {
            DumpRoutesStrategy drs = camelContext.getCamelContextExtension().getContextPlugin(DumpRoutesStrategy.class);
            drs.setInclude(config.getDumpRoutesInclude());
            drs.setLog(config.isDumpRoutesLog());
            drs.setUriAsParameters(config.isDumpRoutesUriAsParameters());
            drs.setGeneratedIds(config.isDumpRoutesGeneratedIds());
            drs.setResolvePlaceholders(config.isDumpRoutesResolvePlaceholders());
            drs.setOutput(config.getDumpRoutesOutput());
        }
        if (config.isContextReloadEnabled() && camelContext.hasService(ContextReloadStrategy.class) == null) {
            ContextReloadStrategy reloader = new DefaultContextReloadStrategy();
            camelContext.addService(reloader);
        }

        if (camelContext.getManagementStrategy().getManagementAgent() != null) {
            camelContext.getManagementStrategy().getManagementAgent()
                    .setEndpointRuntimeStatisticsEnabled(config.isEndpointRuntimeStatisticsEnabled());
            camelContext.getManagementStrategy().getManagementAgent()
                    .setLoadStatisticsEnabled(config.isLoadStatisticsEnabled());
            camelContext.getManagementStrategy().getManagementAgent()
                    .setStatisticsLevel(config.getJmxManagementStatisticsLevel());
            camelContext.getManagementStrategy().getManagementAgent()
                    .setMBeansLevel(config.getJmxManagementMBeansLevel());
            camelContext.getManagementStrategy().getManagementAgent()
                    .setManagementNamePattern(config.getJmxManagementNamePattern());
            camelContext.getManagementStrategy().getManagementAgent()
                    .setUpdateRouteEnabled(config.isJmxUpdateRouteEnabled());
            camelContext.getManagementStrategy().getManagementAgent()
                    .setRegisterRoutesCreateByKamelet(config.isJmxManagementRegisterRoutesCreateByKamelet());
            camelContext.getManagementStrategy().getManagementAgent()
                    .setRegisterRoutesCreateByTemplate(config.isJmxManagementRegisterRoutesCreateByTemplate());
        }
        if (config.isCamelEventsTimestampEnabled()) {
            camelContext.getManagementStrategy().getEventFactory().setTimestampEnabled(true);
        }

        // global options
        if (config.getGlobalOptions() != null) {
            Map<String, String> map = camelContext.getGlobalOptions();
            if (map == null) {
                map = new HashMap<>();
            }
            map.putAll(config.getGlobalOptions());
            camelContext.setGlobalOptions(map);
        }

        // global endpoint configurations
        camelContext.getGlobalEndpointConfiguration().setAutowiredEnabled(config.isAutowiredEnabled());
        camelContext.getGlobalEndpointConfiguration().setBridgeErrorHandler(config.isEndpointBridgeErrorHandler());
        camelContext.getGlobalEndpointConfiguration().setLazyStartProducer(config.isEndpointLazyStartProducer());

        camelContext.setMessageHistory(config.isMessageHistory());
        camelContext.setSourceLocationEnabled(config.isSourceLocationEnabled());

        camelContext.setTracing(config.isTracing());
        camelContext.setTracingStandby(config.isTracingStandby());
        camelContext.setTracingPattern(config.getTracingPattern());
        camelContext.setTracingLoggingFormat(config.getTracingLoggingFormat());
        camelContext.setTracingTemplates(config.isTracingTemplates());

        if (config.getThreadNamePattern() != null) {
            camelContext.getExecutorServiceManager().setThreadNamePattern(config.getThreadNamePattern());
        }

        if (config.getCompileWorkDir() != null) {
            CompileStrategy cs = ecc.getContextPlugin(CompileStrategy.class);
            if (cs == null) {
                cs = new DefaultCompileStrategy();
                ecc.addContextPlugin(CompileStrategy.class, cs);
            }
            cs.setWorkDir(config.getCompileWorkDir());
        }
        if (config.getGroovyScriptPattern() != null) {
            // check if there is any groovy sources before demanding the
            // GroovyScriptCompiler plugin (which is in camel-groovy JAR)
            boolean exists = GroovyScriptCompiler.existsSourceFiles(camelContext, config.getGroovyScriptPattern());
            if (exists || camelContext.getCamelContextExtension().isContextPluginInUse(GroovyScriptCompiler.class)) {
                GroovyScriptCompiler gsc = camelContext.getCamelContextExtension()
                        .getContextPlugin(GroovyScriptCompiler.class);
                if (gsc != null) {
                    gsc.setScriptPattern(config.getGroovyScriptPattern());
                    gsc.setPreloadCompiled(config.isGroovyPreloadCompiled());
                    camelContext.addService(gsc);
                    // force start compiler eager so Camel routes can load these pre-compiled
                    // classes
                    ServiceHelper.startService(gsc);
                }
            }
        }

        if (config.getRouteFilterIncludePattern() != null || config.getRouteFilterExcludePattern() != null) {
            camelContext.getCamelContextExtension().getContextPlugin(Model.class).setRouteFilterPattern(
                    config.getRouteFilterIncludePattern(),
                    config.getRouteFilterExcludePattern());
        }

        // check startup conditions before we can continue
        StartupConditionStrategy scs = ecc.getContextPlugin(StartupConditionStrategy.class);
        scs.checkStartupConditions();
    }

    /**
     * Performs additional configuration to lookup beans of Camel types to configure additional configurations on the
     * Camel context.
     * <p>
     * Similar code in camel-core-xml module in class org.apache.camel.core.xml.AbstractCamelContextFactoryBean.
     */
    public static void afterConfigure(final CamelContext camelContext) throws Exception {
        final Registry registry = camelContext.getRegistry();

        StartupStepRecorder ssr = getSingleBeanOfType(registry, StartupStepRecorder.class);
        if (ssr != null) {
            camelContext.getCamelContextExtension().setStartupStepRecorder(ssr);
        }
        CliConnectorFactory ccf = getSingleBeanOfType(registry, CliConnectorFactory.class);
        if (ccf != null) {
            camelContext.getCamelContextExtension().addContextPlugin(CliConnectorFactory.class, ccf);
        }
        VariableRepositoryFactory vrf = getSingleBeanOfType(registry, VariableRepositoryFactory.class);
        if (vrf != null) {
            camelContext.getCamelContextExtension().addContextPlugin(VariableRepositoryFactory.class, vrf);
        }
        PropertiesComponent pc = getSingleBeanOfType(registry, PropertiesComponent.class);
        if (pc != null) {
            camelContext.setPropertiesComponent(pc);
        }
        BacklogTracer bt = getSingleBeanOfType(registry, BacklogTracer.class);
        if (bt != null) {
            camelContext.getCamelContextExtension().addContextPlugin(BacklogTracer.class, bt);
        }
        BacklogDebugger bd = getSingleBeanOfType(registry, BacklogDebugger.class);
        if (bd != null) {
            camelContext.getCamelContextExtension().addContextPlugin(BacklogDebugger.class, bd);
        }
        InflightRepository ir = getSingleBeanOfType(registry, InflightRepository.class);
        if (ir != null) {
            camelContext.setInflightRepository(ir);
        }
        AsyncProcessorAwaitManager apam = getSingleBeanOfType(registry, AsyncProcessorAwaitManager.class);
        if (apam != null) {
            camelContext.getCamelContextExtension().addContextPlugin(AsyncProcessorAwaitManager.class, apam);
        }
        ManagementStrategy ms = getSingleBeanOfType(registry, ManagementStrategy.class);
        if (ms != null) {
            camelContext.setManagementStrategy(ms);
        }
        // must be the management strategy after a custom strategy has been set
        final ManagementStrategy managementStrategy = camelContext.getManagementStrategy();
        ManagementObjectNameStrategy mons = getSingleBeanOfType(registry, ManagementObjectNameStrategy.class);
        if (mons != null) {
            managementStrategy.setManagementObjectNameStrategy(mons);
        }
        EventFactory ef = getSingleBeanOfType(registry, EventFactory.class);
        if (ef != null) {
            managementStrategy.setEventFactory(ef);
        }
        UnitOfWorkFactory uowf = getSingleBeanOfType(registry, UnitOfWorkFactory.class);
        if (uowf != null) {
            camelContext.getCamelContextExtension().addContextPlugin(UnitOfWorkFactory.class, uowf);
        }
        RuntimeEndpointRegistry rer = getSingleBeanOfType(registry, RuntimeEndpointRegistry.class);
        if (rer != null) {
            camelContext.setRuntimeEndpointRegistry(rer);
        }
        EndpointServiceRegistry esr = getSingleBeanOfType(registry, EndpointServiceRegistry.class);
        if (esr != null) {
            camelContext.getCamelContextExtension().addContextPlugin(EndpointServiceRegistry.class, esr);
        }
        ModelJAXBContextFactory mjcf = getSingleBeanOfType(registry, ModelJAXBContextFactory.class);
        if (mjcf != null) {
            camelContext.getCamelContextExtension().addContextPlugin(ModelJAXBContextFactory.class, mjcf);
        }
        ClassResolver cr = getSingleBeanOfType(registry, ClassResolver.class);
        if (cr != null) {
            camelContext.setClassResolver(cr);
        }
        FactoryFinderResolver ffr = getSingleBeanOfType(registry, FactoryFinderResolver.class);
        if (ffr != null) {
            camelContext.getCamelContextExtension().addContextPlugin(FactoryFinderResolver.class, ffr);
        }
        RouteController rc = getSingleBeanOfType(registry, RouteController.class);
        if (rc != null) {
            camelContext.setRouteController(rc);
        }
        UuidGenerator ug = getSingleBeanOfType(registry, UuidGenerator.class);
        if (ug != null) {
            camelContext.setUuidGenerator(ug);
        }
        ExecutorServiceManager esm = getSingleBeanOfType(registry, ExecutorServiceManager.class);
        if (esm != null) {
            camelContext.setExecutorServiceManager(esm);
        }
        ThreadPoolFactory tpf = getSingleBeanOfType(registry, ThreadPoolFactory.class);
        if (tpf != null) {
            camelContext.getExecutorServiceManager().setThreadPoolFactory(tpf);
        }
        ProcessorFactory pf = getSingleBeanOfType(registry, ProcessorFactory.class);
        if (pf != null) {
            camelContext.getCamelContextExtension().addContextPlugin(ProcessorFactory.class, pf);
        }
        Debugger debugger = getSingleBeanOfType(registry, Debugger.class);
        if (debugger != null) {
            camelContext.setDebugger(debugger);
        }
        NodeIdFactory nif = getSingleBeanOfType(registry, NodeIdFactory.class);
        if (nif != null) {
            camelContext.getCamelContextExtension().addContextPlugin(NodeIdFactory.class, nif);
        }
        MessageHistoryFactory mhf = getSingleBeanOfType(registry, MessageHistoryFactory.class);
        if (mhf != null) {
            camelContext.setMessageHistoryFactory(mhf);
        }
        ReactiveExecutor re = getSingleBeanOfType(registry, ReactiveExecutor.class);
        if (re != null) {
            camelContext.getCamelContextExtension().setReactiveExecutor(re);
        }
        ShutdownStrategy ss = getSingleBeanOfType(registry, ShutdownStrategy.class);
        if (ss != null) {
            camelContext.setShutdownStrategy(ss);
        }
        ExchangeFactory exf = getSingleBeanOfType(registry, ExchangeFactory.class);
        if (exf != null) {
            camelContext.getCamelContextExtension().setExchangeFactory(exf);
        }
        Set<TypeConverters> tcs = findBeansOfType(registry, TypeConverters.class);
        if (!tcs.isEmpty()) {
            tcs.forEach(t -> camelContext.getTypeConverterRegistry().addTypeConverters(t));
        }
        Set<EventNotifier> ens = registry.findByType(EventNotifier.class);
        if (!ens.isEmpty()) {
            ens.forEach(n -> camelContext.getManagementStrategy().addEventNotifier(n));
        }
        Set<EndpointStrategy> ess = findBeansOfType(registry, EndpointStrategy.class);
        if (!ess.isEmpty()) {
            ess.forEach(camelContext.getCamelContextExtension()::registerEndpointCallback);
        }
        Set<CamelClusterService> csss = findBeansOfType(registry, CamelClusterService.class);
        if (!csss.isEmpty()) {
            for (CamelClusterService css : csss) {
                camelContext.addService(css);
            }
        }
        Set<RoutePolicyFactory> rpfs = registry.findByType(RoutePolicyFactory.class);
        if (!rpfs.isEmpty()) {
            rpfs.forEach(camelContext::addRoutePolicyFactory);
        }

        final Predicate<EventNotifier> containsEventNotifier = managementStrategy.getEventNotifiers()::contains;
        registerPropertiesForBeanTypesWithCondition(registry, EventNotifier.class, containsEventNotifier.negate(),
                managementStrategy::addEventNotifier);
        final Predicate<InterceptStrategy> containsInterceptStrategy = camelContext.getCamelContextExtension()
                .getInterceptStrategies()::contains;
        registerPropertiesForBeanTypesWithCondition(registry, InterceptStrategy.class,
                containsInterceptStrategy.negate(),
                camelContext.getCamelContextExtension()::addInterceptStrategy);
        final Predicate<LifecycleStrategy> containsLifecycleStrategy = camelContext.getLifecycleStrategies()::contains;
        registerPropertiesForBeanTypesWithCondition(registry, LifecycleStrategy.class,
                containsLifecycleStrategy.negate(),
                camelContext::addLifecycleStrategy);
        ModelCamelContext mcc = (ModelCamelContext) camelContext;
        final Predicate<ModelLifecycleStrategy> containsModelLifecycleStrategy = mcc
                .getModelLifecycleStrategies()::contains;
        registerPropertiesForBeanTypesWithCondition(registry, ModelLifecycleStrategy.class,
                containsModelLifecycleStrategy.negate(), mcc::addModelLifecycleStrategy);

        // log listeners
        Map<String, LogListener> logListeners = registry.findByTypeWithName(LogListener.class);
        addLookedUp(registry, LogListener.class, logListeners);
        if (logListeners != null && !logListeners.isEmpty()) {
            for (LogListener logListener : logListeners.values()) {
                boolean contains = camelContext.getCamelContextExtension().getLogListeners() != null
                        && camelContext.getCamelContextExtension().getLogListeners().contains(logListener);
                if (!contains) {
                    camelContext.getCamelContextExtension().addLogListener(logListener);
                }
            }
        }

        // SSL context parameters
        GlobalSSLContextParametersSupplier sslContextParametersSupplier = getSingleBeanOfType(registry,
                GlobalSSLContextParametersSupplier.class);
        if (sslContextParametersSupplier != null) {
            camelContext.setSSLContextParameters(sslContextParametersSupplier.get());
        }
        // health check
        HealthCheckRegistry healthCheckRegistry = getSingleBeanOfType(registry, HealthCheckRegistry.class);
        if (healthCheckRegistry != null) {
            healthCheckRegistry.setCamelContext(camelContext);
            LOG.debug("Using HealthCheckRegistry: {}", healthCheckRegistry);
            camelContext.getCamelContextExtension().addContextPlugin(HealthCheckRegistry.class, healthCheckRegistry);
        } else {
            // okay attempt to inject this camel context into existing health check (if any)
            healthCheckRegistry = HealthCheckRegistry.get(camelContext);
            if (healthCheckRegistry != null) {
                healthCheckRegistry.setCamelContext(camelContext);
            }
        }
        if (healthCheckRegistry != null) {
            // Health check repository
            Set<HealthCheckRepository> repositories = findBeansOfType(registry, HealthCheckRepository.class);
            if (ObjectHelper.isNotEmpty(repositories)) {
                for (HealthCheckRepository repository : repositories) {
                    healthCheckRegistry.register(repository);
                }
            }
        }
        // dev console
        DevConsoleRegistry devConsoleRegistry = getSingleBeanOfType(registry, DevConsoleRegistry.class);
        if (devConsoleRegistry != null) {
            devConsoleRegistry.setCamelContext(camelContext);
            LOG.debug("Using DevConsoleRegistry: {}", devConsoleRegistry);
            camelContext.getCamelContextExtension().addContextPlugin(DevConsoleRegistry.class, devConsoleRegistry);
        } else {
            // okay attempt to inject this camel context into existing dev console (if any)
            devConsoleRegistry = DevConsoleRegistry.get(camelContext);
            if (devConsoleRegistry != null) {
                devConsoleRegistry.setCamelContext(camelContext);
            }
        }
        if (devConsoleRegistry != null) {
            Set<DevConsole> consoles = findBeansOfType(registry, DevConsole.class);
            for (DevConsole console : consoles) {
                devConsoleRegistry.register(console);
            }
        }

        // set the default thread pool profile if defined
        initThreadPoolProfiles(registry, camelContext);

        // vaults
        AwsVaultConfiguration aws = getSingleBeanOfType(registry, AwsVaultConfiguration.class);
        if (aws != null) {
            VaultConfiguration vault = camelContext.getVaultConfiguration();
            vault.setAwsVaultConfiguration(aws);
        }
        GcpVaultConfiguration gcp = getSingleBeanOfType(registry, GcpVaultConfiguration.class);
        if (gcp != null) {
            VaultConfiguration vault = camelContext.getVaultConfiguration();
            vault.setGcpVaultConfiguration(gcp);
        }
        AzureVaultConfiguration azure = getSingleBeanOfType(registry, AzureVaultConfiguration.class);
        if (azure != null) {
            VaultConfiguration vault = camelContext.getVaultConfiguration();
            vault.setAzureVaultConfiguration(azure);
        }
        HashicorpVaultConfiguration hashicorp = getSingleBeanOfType(registry, HashicorpVaultConfiguration.class);
        if (hashicorp != null) {
            VaultConfiguration vault = camelContext.getVaultConfiguration();
            vault.setHashicorpVaultConfiguration(hashicorp);
        }
        KubernetesVaultConfiguration kubernetes = getSingleBeanOfType(registry, KubernetesVaultConfiguration.class);
        if (kubernetes != null) {
            VaultConfiguration vault = camelContext.getVaultConfiguration();
            vault.setKubernetesVaultConfiguration(kubernetes);
        }
        KubernetesConfigMapVaultConfiguration kubernetesConfigmaps = getSingleBeanOfType(registry,
                KubernetesConfigMapVaultConfiguration.class);
        if (kubernetesConfigmaps != null) {
            VaultConfiguration vault = camelContext.getVaultConfiguration();
            vault.setKubernetesConfigMapVaultConfiguration(kubernetesConfigmaps);
        }

        IBMSecretsManagerVaultConfiguration ibmSecretsManager = getSingleBeanOfType(registry,
                IBMSecretsManagerVaultConfiguration.class);
        if (ibmSecretsManager != null) {
            VaultConfiguration vault = camelContext.getVaultConfiguration();
            vault.setIBMSecretsManagerVaultConfiguration(ibmSecretsManager);
        }
        CyberArkVaultConfiguration cyberark = getSingleBeanOfType(registry, CyberArkVaultConfiguration.class);
        if (cyberark != null) {
            VaultConfiguration vault = camelContext.getVaultConfiguration();
            vault.setCyberArkVaultConfiguration(cyberark);
        }
        SpringCloudConfigConfiguration springConfig = getSingleBeanOfType(registry, SpringCloudConfigConfiguration.class);
        if (springConfig != null) {
            VaultConfiguration vault = camelContext.getVaultConfiguration();
            vault.setSpringCloudConfigConfiguration(springConfig);
        }
        SqlVaultConfiguration sql = getSingleBeanOfType(registry, SqlVaultConfiguration.class);
        if (sql != null) {
            VaultConfiguration vault = camelContext.getVaultConfiguration();
            vault.setSqlVaultConfiguration(sql);
        }
        configureVaultRefresh(camelContext);

        // apply custom configurations if any
        Set<CamelContextCustomizer> customizers = findBeansOfType(registry, CamelContextCustomizer.class);
        if (!customizers.isEmpty()) {
            customizers.stream()
                    .sorted(Comparator.comparing(CamelContextCustomizer::getOrder))
                    .forEach(c -> c.configure(camelContext));
        }
    }

    /**
     * Uses the services that are bound to the registry after {@link #afterConfigure(CamelContext)}, such as the classes
     * with {@link org.apache.camel.BindToRegistry} and the <tt>camel.beans</tt> properties. Those that are already in
     * use are not added again. A WARN is logged for a service that can no longer change at this point.
     * <p>
     * Only the beans that are bound to the registry itself are used. The beans of a
     * {@link org.apache.camel.spi.BeanRepository} (such as from Spring or CDI) are there from the beginning, and may be
     * a new instance for each lookup.
     */
    static void configureBoundServices(CamelContext camelContext) throws Exception {
        if (camelContext.getRegistry() instanceof MainRegistry registry) {
            ManagementStrategy ms = camelContext.getManagementStrategy();
            ExtendedCamelContext ecc = camelContext.getCamelContextExtension();
            ModelCamelContext mcc = (ModelCamelContext) camelContext;
            ExecutorServiceManager esm = camelContext.getExecutorServiceManager();

            // services with one bean
            useBoundService(registry, InflightRepository.class, camelContext::setInflightRepository);
            useBoundService(registry, RuntimeEndpointRegistry.class, camelContext::setRuntimeEndpointRegistry);
            useBoundService(registry, UuidGenerator.class, camelContext::setUuidGenerator);
            useBoundService(registry, ThreadPoolFactory.class, esm::setThreadPoolFactory);
            useBoundService(registry, Debugger.class, camelContext::setDebugger);
            useBoundService(registry, MessageHistoryFactory.class, camelContext::setMessageHistoryFactory);
            useBoundService(registry, ShutdownStrategy.class, camelContext::setShutdownStrategy);
            useBoundService(registry, ReactiveExecutor.class, ecc::setReactiveExecutor);
            useBoundService(registry, ExchangeFactory.class, ecc::setExchangeFactory);
            useBoundService(registry, EventFactory.class, ms::setEventFactory);
            useBoundService(registry, ManagementObjectNameStrategy.class, ms::setManagementObjectNameStrategy);
            useBoundPlugin(registry, VariableRepositoryFactory.class, ecc);
            useBoundPlugin(registry, AsyncProcessorAwaitManager.class, ecc);
            useBoundPlugin(registry, UnitOfWorkFactory.class, ecc);
            useBoundPlugin(registry, EndpointServiceRegistry.class, ecc);
            useBoundPlugin(registry, ModelJAXBContextFactory.class, ecc);
            useBoundPlugin(registry, ProcessorFactory.class, ecc);
            useBoundPlugin(registry, NodeIdFactory.class, ecc);
            // services that are already in use, or already configured with the camel.* properties
            TOO_LATE_SERVICES.forEach(type -> warnBoundTooLate(registry, type));

            // services with several beans
            addBoundStrategies(registry, RoutePolicyFactory.class, camelContext.getRoutePolicyFactories(),
                    camelContext::addRoutePolicyFactory);
            addBoundStrategies(registry, EventNotifier.class, ms.getEventNotifiers(), ms::addEventNotifier);
            addBoundStrategies(registry, InterceptStrategy.class, ecc.getInterceptStrategies(), ecc::addInterceptStrategy);
            addBoundStrategies(registry, LifecycleStrategy.class, camelContext.getLifecycleStrategies(),
                    camelContext::addLifecycleStrategy);
            addBoundStrategies(registry, ModelLifecycleStrategy.class, mcc.getModelLifecycleStrategies(),
                    mcc::addModelLifecycleStrategy);
            addBoundServices(registry, LogListener.class, ecc::addLogListener);
            addBoundServices(registry, EndpointStrategy.class, ecc::registerEndpointCallback);
            addBoundServices(registry, TypeConverters.class, camelContext.getTypeConverterRegistry()::addTypeConverters);
            for (CamelClusterService css : registry.findNewBindings(CamelClusterService.class).values()) {
                camelContext.addService(css);
            }
            HealthCheckRegistry hcr = HealthCheckRegistry.get(camelContext);
            if (hcr != null) {
                addBoundServices(registry, HealthCheckRepository.class, hcr::register);
            }
            DevConsoleRegistry dcr = DevConsoleRegistry.get(camelContext);
            if (dcr != null) {
                addBoundServices(registry, DevConsole.class, dcr::register);
            }
            addBoundThreadPoolProfiles(registry, esm);

            // the customizers are last, as they can change the services above
            registry.findNewBindings(CamelContextCustomizer.class).values().stream()
                    .sorted(Comparator.comparing(CamelContextCustomizer::getOrder))
                    .forEach(c -> c.configure(camelContext));
        }
    }

    private static <T> void useBoundPlugin(MainRegistry registry, Class<T> type, ExtendedCamelContext ecc) {
        useBoundService(registry, type, bean -> ecc.addContextPlugin(type, bean));
    }

    private static <T> void useBoundService(MainRegistry registry, Class<T> type, Consumer<T> setter) {
        Map<String, Object> others = new HashMap<>(registry.getLookedUp(type));
        Map<String, T> beans = registry.findNewBindings(type);
        if (beans.isEmpty()) {
            return;
        }
        // the beans that were there before, of which the only one is in use (a new bean can replace one by its name)
        others.keySet().removeAll(beans.keySet());
        int before = countDistinct(others);
        if (before == 0 && beans.size() == 1) {
            beans.forEach((name, bean) -> {
                LOG.info("Using custom {} with id: {} and implementation: {}", type.getSimpleName(), name, bean);
                setter.accept(bean);
            });
        } else {
            LOG.warn("There can only be one bean of type {} in the registry, but there are: {}. {}", type.getSimpleName(),
                    String.join(", ", registry.getLookedUp(type).keySet()),
                    before == 1 ? "The first one is used." : "None of them is used.");
        }
    }

    private static void warnBoundTooLate(MainRegistry registry, Class<?> type) {
        registry.findNewBindings(type).keySet()
                .forEach(name -> LOG.warn(
                        "Camel does not pick up the bean {} of type {}, as it was added to the registry too late (such as with"
                                          + " @BindToRegistry or camel.beans). Use main.bind, or the beans of a YAML file.",
                        name, type.getSimpleName()));
    }

    private static <T> void addBoundServices(MainRegistry registry, Class<T> type, Consumer<T> adder) {
        registry.findNewBindings(type).forEach((name, bean) -> {
            LOG.info("Adding custom {} with id: {} and implementation: {}", type.getSimpleName(), name, bean);
            adder.accept(bean);
        });
    }

    private static void addBoundThreadPoolProfiles(MainRegistry registry, ExecutorServiceManager esm) {
        Map<String, ThreadPoolProfile> profiles = registry.findNewBindings(ThreadPoolProfile.class);
        if (profiles.isEmpty()) {
            return;
        }
        Set<String> defaultIds = new LinkedHashSet<>();
        registry.getLookedUp(ThreadPoolProfile.class).forEach((name, bean) -> {
            if (((ThreadPoolProfile) bean).isDefaultProfile()) {
                defaultIds.add(name);
            }
        });
        validateOneDefaultThreadPoolProfile(defaultIds);
        profiles.forEach((name, profile) -> {
            // the camel.threadpool properties are already applied, and take precedence
            if (profile.isDefaultProfile()) {
                if (BUILT_IN_THREAD_POOL_PROFILE.equals(esm.getDefaultThreadPoolProfile().getId())) {
                    LOG.info("Using custom default ThreadPoolProfile with id: {} and implementation: {}", name, profile);
                    esm.setDefaultThreadPoolProfile(profile);
                }
            } else if (esm.getThreadPoolProfile(profile.getId()) == null) {
                esm.registerThreadPoolProfile(profile);
            }
        });
    }

    private static <T> void addBoundStrategies(
            MainRegistry registry, Class<T> type, Collection<T> existing, Consumer<T> adder) {
        for (T bean : registry.findBindingsByType(type)) {
            if (!existing.contains(bean)) {
                LOG.info("Adding custom {} with implementation: {}", type.getSimpleName(), bean);
                adder.accept(bean);
            }
        }
    }

    /**
     * Configures the {@link BacklogDebugger} with the configuration.
     *
     * @param camelContext the camel context
     * @param config       the configuration
     */
    public static void configureBacklogDebugger(CamelContext camelContext, DebuggerConfigurationProperties config)
            throws Exception {
        if (!config.isEnabled() && !config.isStandby()) {
            return;
        }

        // must enable source location and history
        // so debugger tooling knows to map breakpoints to source code
        camelContext.setSourceLocationEnabled(true);
        camelContext.setMessageHistory(true);

        // enable debugger on camel
        camelContext.setDebugging(config.isEnabled());
        camelContext.setDebugStandby(config.isStandby());

        // NOTE: BacklogDebugger is autocloseable. It is added as a Service to the
        // context.
        // The context will be in charge to suspend and close it according the its
        // lifecycle.
        BacklogDebugger debugger = DefaultBacklogDebugger.createDebugger(camelContext); // NOSONAR
        debugger.setEnabled(config.isEnabled());
        debugger.setStandby(config.isStandby());
        debugger.setInitialBreakpoints(config.getBreakpoints());
        debugger.setSingleStepIncludeStartEnd(config.isSingleStepIncludeStartEnd());
        debugger.setDebugTemplates(config.getDebugTemplates());
        debugger.setBodyMaxChars(config.getBodyMaxChars());
        debugger.setBodyIncludeStreams(config.isBodyIncludeStreams());
        debugger.setBodyIncludeFiles(config.isBodyIncludeFiles());
        debugger.setIncludeExchangeProperties(config.isIncludeExchangeProperties());
        debugger.setIncludeExchangeVariables(config.isIncludeExchangeVariables());
        debugger.setIncludeAttachments(config.isIncludeAttachments());
        debugger.setIncludeException(config.isIncludeException());
        debugger.setLoggingLevel(config.getLoggingLevel().name());
        if (config.isWaitForAttach()) {
            // this option is named wait-for-attach (only turn it on, so suspend mode set from the environment is kept)
            debugger.setSuspendMode(true);
        }
        debugger.setFallbackTimeout(config.getFallbackTimeout());

        // enable jmx connector if port is set
        if (config.isJmxConnectorEnabled()) {
            DebuggerJmxConnectorService connector = new DebuggerJmxConnectorService();
            connector.setCreateConnector(true);
            connector.setRegistryPort(config.getJmxConnectorPort());
            camelContext.addService(connector);
        }

        // start debugger after context is started
        camelContext.addLifecycleStrategy(new LifecycleStrategySupport() {
            @Override
            public void onContextStarted(CamelContext context) {
                // only enable debugger if not in standby mode
                if (debugger.isEnabled() && !debugger.isStandby()) {
                    debugger.enableDebugger();
                }
            }

            @Override
            public void onContextStopping(CamelContext context) {
                if (debugger.isEnabled()) {
                    debugger.disableDebugger();
                }
            }
        });

        camelContext.addService(debugger);
    }

    /**
     * Configures security vaults refresh such as AWS, Azure, Google.
     */
    static void configureVaultRefresh(CamelContext camelContext) throws Exception {
        VaultConfiguration vc = camelContext.getVaultConfiguration();
        if (vc == null) {
            return;
        }

        if (vc.aws().isRefreshEnabled()) {
            Optional<Runnable> task = PluginHelper.getPeriodTaskResolver(camelContext)
                    .newInstance("aws-secret-refresh", Runnable.class);
            if (task.isPresent()) {
                long period = vc.aws().getRefreshPeriod();
                Runnable r = task.get();
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Scheduling: {} (period: {})", r, TimeUtils.printDuration(period, false));
                }
                if (camelContext.hasService(ContextReloadStrategy.class) == null) {
                    // refresh is enabled then we need to automatically enable context-reload as
                    // well
                    ContextReloadStrategy reloader = new DefaultContextReloadStrategy();
                    camelContext.addService(reloader);
                }
                PeriodTaskScheduler scheduler = PluginHelper.getPeriodTaskScheduler(camelContext);
                scheduler.schedulePeriodTask(r, period);
            }
        }

        if (vc.gcp().isRefreshEnabled()) {
            Optional<Runnable> task = PluginHelper.getPeriodTaskResolver(camelContext)
                    .newInstance("gcp-secret-refresh", Runnable.class);
            if (task.isPresent()) {
                long period = vc.gcp().getRefreshPeriod();
                Runnable r = task.get();
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Scheduling: {} (period: {})", r, TimeUtils.printDuration(period, false));
                }
                if (camelContext.hasService(ContextReloadStrategy.class) == null) {
                    // refresh is enabled then we need to automatically enable context-reload as
                    // well
                    ContextReloadStrategy reloader = new DefaultContextReloadStrategy();
                    camelContext.addService(reloader);
                }
                PeriodTaskScheduler scheduler = PluginHelper.getPeriodTaskScheduler(camelContext);
                scheduler.schedulePeriodTask(r, period);
            }
        }

        if (vc.azure().isRefreshEnabled()) {
            Optional<Runnable> task = PluginHelper.getPeriodTaskResolver(camelContext)
                    .newInstance("azure-secret-refresh", Runnable.class);
            if (task.isPresent()) {
                long period = vc.azure().getRefreshPeriod();
                Runnable r = task.get();
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Scheduling: {} (period: {})", r, TimeUtils.printDuration(period, false));
                }
                if (camelContext.hasService(ContextReloadStrategy.class) == null) {
                    // refresh is enabled then we need to automatically enable context-reload as
                    // well
                    ContextReloadStrategy reloader = new DefaultContextReloadStrategy();
                    camelContext.addService(reloader);
                }
                PeriodTaskScheduler scheduler = PluginHelper.getPeriodTaskScheduler(camelContext);
                scheduler.schedulePeriodTask(r, period);
            }
        }

        if (vc.kubernetes().isRefreshEnabled()) {
            Optional<Runnable> task = PluginHelper.getPeriodTaskResolver(camelContext)
                    .newInstance("kubernetes-secret-refresh", Runnable.class);
            if (task.isPresent()) {
                Runnable r = task.get();
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Scheduling: {} ", r);
                }
                if (camelContext.hasService(ContextReloadStrategy.class) == null) {
                    // refresh is enabled then we need to automatically enable context-reload as
                    // well
                    ContextReloadStrategy reloader = new DefaultContextReloadStrategy();
                    camelContext.addService(reloader);
                }
                PeriodTaskScheduler scheduler = PluginHelper.getPeriodTaskScheduler(camelContext);
                scheduler.scheduledTask(r);
            }
        }

        if (vc.kubernetesConfigmaps().isRefreshEnabled()) {
            Optional<Runnable> task = PluginHelper.getPeriodTaskResolver(camelContext)
                    .newInstance("kubernetes-configmaps-refresh", Runnable.class);
            if (task.isPresent()) {
                Runnable r = task.get();
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Scheduling: {} ", r);
                }
                if (camelContext.hasService(ContextReloadStrategy.class) == null) {
                    // refresh is enabled then we need to automatically enable context-reload as
                    // well
                    ContextReloadStrategy reloader = new DefaultContextReloadStrategy();
                    camelContext.addService(reloader);
                }
                PeriodTaskScheduler scheduler = PluginHelper.getPeriodTaskScheduler(camelContext);
                scheduler.scheduledTask(r);
            }
        }

        if (vc.ibmSecretsManager().isRefreshEnabled()) {
            Optional<Runnable> task = PluginHelper.getPeriodTaskResolver(camelContext)
                    .newInstance("ibm-secret-refresh", Runnable.class);
            if (task.isPresent()) {
                Runnable r = task.get();
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Scheduling: {} ", r);
                }
                if (camelContext.hasService(ContextReloadStrategy.class) == null) {
                    // refresh is enabled then we need to automatically enable context-reload as
                    // well
                    ContextReloadStrategy reloader = new DefaultContextReloadStrategy();
                    camelContext.addService(reloader);
                }
                PeriodTaskScheduler scheduler = PluginHelper.getPeriodTaskScheduler(camelContext);
                scheduler.scheduledTask(r);
            }
        }

        if (vc.cyberark().isRefreshEnabled()) {
            Optional<Runnable> task = PluginHelper.getPeriodTaskResolver(camelContext)
                    .newInstance("cyberark-secret-refresh", Runnable.class);
            if (task.isPresent()) {
                long period = vc.cyberark().getRefreshPeriod();
                Runnable r = task.get();
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Scheduling: {} (period: {})", r, TimeUtils.printDuration(period, false));
                }
                if (camelContext.hasService(ContextReloadStrategy.class) == null) {
                    ContextReloadStrategy reloader = new DefaultContextReloadStrategy();
                    camelContext.addService(reloader);
                }
                PeriodTaskScheduler scheduler = PluginHelper.getPeriodTaskScheduler(camelContext);
                scheduler.schedulePeriodTask(r, period);
            }
        }

        if (vc.hashicorp().isRefreshEnabled()) {
            Optional<Runnable> task = PluginHelper.getPeriodTaskResolver(camelContext)
                    .newInstance("hashicorp-secret-refresh", Runnable.class);
            if (task.isPresent()) {
                long period = vc.hashicorp().getRefreshPeriod();
                Runnable r = task.get();
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Scheduling: {} (period: {})", r, TimeUtils.printDuration(period, false));
                }
                if (camelContext.hasService(ContextReloadStrategy.class) == null) {
                    // refresh is enabled then we need to automatically enable context-reload as
                    // well
                    ContextReloadStrategy reloader = new DefaultContextReloadStrategy();
                    camelContext.addService(reloader);
                }
                PeriodTaskScheduler scheduler = PluginHelper.getPeriodTaskScheduler(camelContext);
                scheduler.schedulePeriodTask(r, period);
            }
        }

        if (vc.springConfig().isRefreshEnabled()) {
            Optional<Runnable> task = PluginHelper.getPeriodTaskResolver(camelContext)
                    .newInstance("spring-config-refresh", Runnable.class);
            if (task.isPresent()) {
                long period = vc.springConfig().getRefreshPeriod();
                Runnable r = task.get();
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Scheduling: {} (period: {})", r, TimeUtils.printDuration(period, false));
                }
                if (camelContext.hasService(ContextReloadStrategy.class) == null) {
                    // refresh is enabled then we need to automatically enable context-reload as
                    // well
                    ContextReloadStrategy reloader = new DefaultContextReloadStrategy();
                    camelContext.addService(reloader);
                }
                PeriodTaskScheduler scheduler = PluginHelper.getPeriodTaskScheduler(camelContext);
                scheduler.schedulePeriodTask(r, period);
            }
        }
    }

    public static void afterPropertiesSet(final CamelContext camelContext) throws Exception {
        // additional configuration
    }

    private static <T> T getSingleBeanOfType(Registry registry, Class<T> type) {
        Map<String, T> beans = registry.findByTypeWithName(type);
        addLookedUp(registry, type, beans);
        // the same bean can be bound with several names
        int count = countDistinct(beans);
        if (count == 1) {
            return beans.values().iterator().next();
        } else if (count > 1) {
            LOG.warn("There can only be one bean of type {} in the registry, but there are: {}. None of them is used.",
                    type.getSimpleName(), String.join(", ", beans.keySet()));
        }
        return null;
    }

    private static <T> Set<T> findBeansOfType(Registry registry, Class<T> type) {
        if (registry instanceof MainRegistry) {
            addLookedUp(registry, type, registry.findByTypeWithName(type));
        }
        return registry.findByType(type);
    }

    private static void addLookedUp(Registry registry, Class<?> type, Map<String, ?> beans) {
        if (registry instanceof MainRegistry mainRegistry && beans != null) {
            mainRegistry.addLookedUp(type, beans);
        }
    }

    private static int countDistinct(Map<String, ?> beans) {
        Set<Object> distinct = Collections.newSetFromMap(new IdentityHashMap<>());
        distinct.addAll(beans.values());
        return distinct.size();
    }

    private static <T> void registerPropertiesForBeanTypesWithCondition(
            final Registry registry, final Class<T> beanType, final Predicate<T> condition,
            final Consumer<T> propertySetter) {
        final Map<String, T> beans = registry.findByTypeWithName(beanType);
        if (!ObjectHelper.isNotEmpty(beans)) {
            return;
        }

        final String simpleName = beanType.getSimpleName();
        beans.forEach((name, bean) -> {
            if (condition.test(bean)) {
                LOG.info("Adding custom {} with id: {} and implementation: {}", simpleName, name, bean);
                propertySetter.accept(bean);
            }
        });
    }

    private static void initThreadPoolProfiles(Registry registry, CamelContext camelContext) {
        Set<String> defaultIds = new HashSet<>();

        // lookup and use custom profiles from the registry
        Map<String, ThreadPoolProfile> profiles = registry.findByTypeWithName(ThreadPoolProfile.class);
        addLookedUp(registry, ThreadPoolProfile.class, profiles);
        if (profiles != null && !profiles.isEmpty()) {
            for (Map.Entry<String, ThreadPoolProfile> entry : profiles.entrySet()) {
                ThreadPoolProfile profile = entry.getValue();
                // do not add if already added, for instance a tracer that is also an
                // InterceptStrategy class
                if (profile.isDefaultProfile()) {
                    LOG.info("Using custom default ThreadPoolProfile with id: {} and implementation: {}",
                            entry.getKey(),
                            profile);
                    camelContext.getExecutorServiceManager().setDefaultThreadPoolProfile(profile);
                    defaultIds.add(entry.getKey());
                } else {
                    camelContext.getExecutorServiceManager().registerThreadPoolProfile(profile);
                }
            }
        }

        validateOneDefaultThreadPoolProfile(defaultIds);
    }

    private static void validateOneDefaultThreadPoolProfile(Set<String> defaultIds) {
        // validate at most one is defined
        if (defaultIds.size() > 1) {
            throw new IllegalArgumentException(
                    "Only exactly one default ThreadPoolProfile is allowed, was " + defaultIds.size() + " ids: "
                                               + defaultIds);
        }
    }

}
