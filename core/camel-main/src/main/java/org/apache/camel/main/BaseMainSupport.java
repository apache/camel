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

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.KeyStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.apache.camel.CamelConfiguration;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Component;
import org.apache.camel.Configuration;
import org.apache.camel.ExtendedCamelContext;
import org.apache.camel.NoSuchLanguageException;
import org.apache.camel.NoSuchServiceException;
import org.apache.camel.NonManagedService;
import org.apache.camel.PropertiesLookupListener;
import org.apache.camel.PropertyBindingException;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.Service;
import org.apache.camel.StartupStep;
import org.apache.camel.cluster.CamelClusterService;
import org.apache.camel.component.properties.PropertiesParser;
import org.apache.camel.console.DevConsole;
import org.apache.camel.console.DevConsoleRegistry;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.health.HealthCheckRegistry;
import org.apache.camel.health.HealthCheckRepository;
import org.apache.camel.impl.engine.DefaultCompileStrategy;
import org.apache.camel.impl.engine.DefaultRoutesLoader;
import org.apache.camel.model.BeanFactoryDefinition;
import org.apache.camel.model.BeanModelHelper;
import org.apache.camel.model.Model;
import org.apache.camel.model.ModelCamelContext;
import org.apache.camel.model.Resilience4jConfigurationDefinition;
import org.apache.camel.saga.CamelSagaService;
import org.apache.camel.spi.AutowiredLifecycleStrategy;
import org.apache.camel.spi.BacklogTracer;
import org.apache.camel.spi.BeanIntrospection;
import org.apache.camel.spi.CamelBeanPostProcessor;
import org.apache.camel.spi.CamelEvent;
import org.apache.camel.spi.CamelMDCService;
import org.apache.camel.spi.CamelMetricsService;
import org.apache.camel.spi.CamelTracingService;
import org.apache.camel.spi.CompileStrategy;
import org.apache.camel.spi.DataFormat;
import org.apache.camel.spi.Debugger;
import org.apache.camel.spi.DebuggerFactory;
import org.apache.camel.spi.ErrorRegistry;
import org.apache.camel.spi.Language;
import org.apache.camel.spi.LifecycleStrategy;
import org.apache.camel.spi.PackageScanClassResolver;
import org.apache.camel.spi.PropertiesComponent;
import org.apache.camel.spi.Registry;
import org.apache.camel.spi.Resilience4jMicrometerFactory;
import org.apache.camel.spi.RouteTemplateParameterSource;
import org.apache.camel.spi.RoutesLoader;
import org.apache.camel.spi.StartupCondition;
import org.apache.camel.spi.StartupConditionStrategy;
import org.apache.camel.spi.StartupStepRecorder;
import org.apache.camel.spi.SupervisingRouteController;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.LifecycleStrategySupport;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.PropertyBindingSupport;
import org.apache.camel.support.ResolverHelper;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.support.SimpleEventNotifierSupport;
import org.apache.camel.support.jsse.CipherSuitesParameters;
import org.apache.camel.support.jsse.FilterParameters;
import org.apache.camel.support.jsse.KeyManagersParameters;
import org.apache.camel.support.jsse.KeyStoreParameters;
import org.apache.camel.support.jsse.NamedGroupsParameters;
import org.apache.camel.support.jsse.SSLContextClientParameters;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.jsse.SSLContextServerParameters;
import org.apache.camel.support.jsse.SecureRandomParameters;
import org.apache.camel.support.jsse.SignatureSchemesParameters;
import org.apache.camel.support.jsse.TrustAllTrustManager;
import org.apache.camel.support.jsse.TrustManagersParameters;
import org.apache.camel.support.scan.PackageScanHelper;
import org.apache.camel.support.service.BaseService;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.support.startup.BacklogStartupStepRecorder;
import org.apache.camel.support.startup.EnvStartupCondition;
import org.apache.camel.support.startup.FileStartupCondition;
import org.apache.camel.support.startup.LoggingStartupStepRecorder;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.OrderedLocationProperties;
import org.apache.camel.util.OrderedProperties;
import org.apache.camel.util.SecurityUtils;
import org.apache.camel.util.SecurityViolation;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.concurrent.ThreadType;
import org.apache.camel.vault.VaultConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.main.MainConstants.profilePropertyPlaceholderLocation;
import static org.apache.camel.main.MainHelper.computeProperties;
import static org.apache.camel.main.MainHelper.optionKey;
import static org.apache.camel.main.MainHelper.setPropertiesOnTarget;
import static org.apache.camel.main.MainHelper.validateOptionAndValue;
import static org.apache.camel.util.LocationHelper.locationSummary;
import static org.apache.camel.util.StringHelper.matches;
import static org.apache.camel.util.StringHelper.startsWithIgnoreCase;

/**
 * Base class for main implementations to allow bootstrapping Camel in standalone mode.
 */
public abstract class BaseMainSupport extends BaseService {

    private static final Logger LOG = LoggerFactory.getLogger(BaseMainSupport.class);

    // the options that must be known before the CamelContext is built (see loadEarlyProperties)
    // keep in sync with configureVirtualThreadsEarly and configureTypeConverterStatisticsEarly
    private static final String EARLY_OPTIONS
            = "camel.main.virtualThreadsEnabled and camel.main.typeConverterStatisticsEnabled";

    private static final String PREFIX_SERVER = "camel.server.";
    private static final String PREFIX_SSL = "camel.ssl.";
    private static final String PREFIX_SECURITY = "camel.security.";
    private static final String PREFIX_DEBUG = "camel.debug.";
    private static final String PREFIX_TRACE = "camel.trace.";
    private static final String PREFIX_ROUTE_CONTROLLER = "camel.routeController.";
    private static final String PREFIX_ERROR_REGISTRY = "camel.errorRegistry.";
    private static final String PREFIX_AI_OBSERVABILITY = "camel.aiObservability.";
    private static final String PREFIX_CHAOS = "camel.chaos.";
    private static final String PREFIX_JASYPT = "camel.security.jasypt.";
    private static final String OPTION_FILE_CONFIGURATIONS = "camel.main.fileConfigurations";
    // the plugin of camel-chaos, which reads the camel.chaos options (camel-main does not depend on camel-chaos)
    private static final String CHAOS_PLUGIN = "org.apache.camel.component.chaos.ChaosContextServicePlugin";
    private static final String PREFIX_SANITIZER = "camel.sanitizer.";
    // the plugin of camel-sanitizer, which reads the camel.sanitizer options (camel-main does not depend on it)
    private static final String SANITIZER_PLUGIN = "org.apache.camel.sanitizer.SanitizerContextServicePlugin";

    private static final SecurityPolicyEnforcer SECURITY_POLICY_ENFORCER
            = new SecurityPolicyEnforcer(LOG, PREFIX_SECURITY + "allowedProperties");

    private static final String[] GROUP_PREFIXES = new String[] {
            "camel.context.", "camel.resilience4j.", "camel.faulttolerance.",
            "camel.rest.", "camel.vault.", "camel.threadpool.", "camel.health.",
            "camel.lra.", "camel.cluster.", "camel.opentelemetry2.", "camel.opentelemetry.",
            "camel.telemetryDev.", "camel.management.", "camel.mdc.", "camel.metrics.", "camel.routeTemplate",
            "camel.devConsole.", "camel.variable.", "camel.beans.", "camel.globalOptions.",
            PREFIX_SERVER, PREFIX_SSL, PREFIX_SECURITY, PREFIX_DEBUG, PREFIX_TRACE,
            PREFIX_ROUTE_CONTROLLER, PREFIX_ERROR_REGISTRY, PREFIX_AI_OBSERVABILITY, PREFIX_CHAOS,
            PREFIX_SANITIZER };

    protected final List<MainListener> listeners = new ArrayList<>();
    protected volatile CamelContext camelContext;
    protected final MainConfigurationProperties mainConfigurationProperties = new MainConfigurationProperties();
    protected final OrderedLocationProperties wildcardProperties = new OrderedLocationProperties();
    private volatile boolean wildcardLifecycleStrategyAdded;
    // whether the type converter registry was created with statistics, when the CamelContext was built
    private boolean typeConverterStatisticsEnabledAtBuild;
    // the camel.context options, to set them on a service that is replaced later
    private final OrderedLocationProperties contextOptions = new OrderedLocationProperties();
    protected RoutesCollector routesCollector = new DefaultRoutesCollector();
    protected String propertyPlaceholderLocations;
    protected String defaultPropertyPlaceholderLocation = MainConstants.DEFAULT_PROPERTY_PLACEHOLDER_LOCATION;
    protected Properties initialProperties;
    protected Properties overrideProperties;
    protected boolean standalone = true;
    protected final MainHelper helper;

    protected BaseMainSupport() {
        this.helper = new MainHelper();
    }

    protected BaseMainSupport(CamelContext camelContext) {
        this.camelContext = camelContext;
        this.helper = new MainHelper();
    }

    /**
     * To configure options on Camel Main.
     */
    public MainConfigurationProperties configure() {
        return mainConfigurationProperties;
    }

    public RoutesCollector getRoutesCollector() {
        return routesCollector;
    }

    /**
     * To use a custom {@link RoutesCollector}.
     */
    public void setRoutesCollector(RoutesCollector routesCollector) {
        this.routesCollector = routesCollector;
    }

    public String getPropertyPlaceholderLocations() {
        return propertyPlaceholderLocations;
    }

    /**
     * A list of locations to add for loading properties. You can use comma to separate multiple locations.
     */
    public void setPropertyPlaceholderLocations(String location) {
        this.propertyPlaceholderLocations = location;
    }

    public String getDefaultPropertyPlaceholderLocation() {
        return defaultPropertyPlaceholderLocation;
    }

    /**
     * Set the default location for application properties if no locations have been set. If the value is set to "false"
     * or empty, the default location is not taken into account.
     * <p>
     * Default value is "classpath:application.properties;optional=true".
     */
    public void setDefaultPropertyPlaceholderLocation(String defaultPropertyPlaceholderLocation) {
        this.defaultPropertyPlaceholderLocation = defaultPropertyPlaceholderLocation;
    }

    public Properties getInitialProperties() {
        if (initialProperties == null) {
            initialProperties = new OrderedProperties();
        }
        return initialProperties;
    }

    /**
     * Sets initial properties for the properties component, which will be used before any locations are resolved.
     */
    public void setInitialProperties(Properties initialProperties) {
        this.initialProperties = initialProperties;
    }

    /**
     * Sets initial properties for the properties component, which will be used before any locations are resolved.
     */
    public void setInitialProperties(Map<String, Object> initialProperties) {
        this.initialProperties = new OrderedProperties();
        this.initialProperties.putAll(initialProperties);
    }

    /**
     * Adds a property (initial) for the properties component, which will be used before any locations are resolved.
     *
     * @param key   the property key
     * @param value the property value
     * @see         #addInitialProperty(String, String)
     * @see         #addOverrideProperty(String, String)
     */
    public void addProperty(String key, String value) {
        addInitialProperty(key, value);
    }

    /**
     * Adds a property (initial) for the properties component, which will be used before any locations are resolved.
     *
     * @param key   the property key
     * @param value the property value
     */
    public void addInitialProperty(String key, String value) {
        if (initialProperties == null) {
            initialProperties = new OrderedProperties();
        }
        initialProperties.setProperty(key, value);
    }

    public Properties getOverrideProperties() {
        return overrideProperties;
    }

    /**
     * Sets a special list of override properties that take precedence and will use first, if a property exist.
     */
    public void setOverrideProperties(Properties overrideProperties) {
        this.overrideProperties = overrideProperties;
    }

    /**
     * Sets a special list of override properties that take precedence and will use first, if a property exist.
     */
    public void setOverrideProperties(Map<String, Object> initialProperties) {
        this.overrideProperties = new OrderedProperties();
        this.overrideProperties.putAll(initialProperties);
    }

    /**
     * Adds an override property that take precedence and will use first, if a property exist.
     *
     * @param key   the property key
     * @param value the property value
     */
    public void addOverrideProperty(String key, String value) {
        if (overrideProperties == null) {
            overrideProperties = new OrderedProperties();
        }
        overrideProperties.setProperty(key, value);
    }

    public CamelContext getCamelContext() {
        return camelContext;
    }

    /**
     * Adds a {@link MainListener} to receive callbacks when the main is started or stopping
     *
     * @param listener the listener
     */
    public void addMainListener(MainListener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    /**
     * Removes the {@link MainListener}
     *
     * @param listener the listener
     */
    public void removeMainListener(MainListener listener) {
        listeners.remove(listener);
    }

    /**
     * Gets the {@link MainListener}.
     */
    public List<MainListener> getMainListeners() {
        return Collections.unmodifiableList(listeners);
    }

    protected void loadCustomBeans(CamelContext camelContext) throws Exception {
        // auto-detect custom beans via base package scanning
        String basePackage = camelContext.getCamelContextExtension().getBasePackageScan();
        if (basePackage != null) {
            PackageScanHelper.registerBeans(camelContext, Set.of(basePackage));
        }
    }

    protected void loadConfigurations(CamelContext camelContext) throws Exception {
        // auto-detect camel configurations via base package scanning
        String basePackage = camelContext.getCamelContextExtension().getBasePackageScan();
        if (basePackage != null) {
            setupBasePackage(camelContext, basePackage);
        }

        if (mainConfigurationProperties.getConfigurationClasses() != null) {
            setupConfigurationClasses(camelContext);
        }

        // lets use Camel's bean post processor on any existing configuration classes
        // so the instance has some support for dependency injection
        CamelBeanPostProcessor postProcessor = PluginHelper.getBeanPostProcessor(camelContext);

        // discover configurations from the registry
        Set<CamelConfiguration> registryConfigurations = camelContext.getRegistry().findByType(CamelConfiguration.class);
        for (CamelConfiguration configuration : registryConfigurations) {
            postProcessor.postProcessBeforeInitialization(configuration, configuration.getClass().getName());
            postProcessor.postProcessAfterInitialization(configuration, configuration.getClass().getName());
        }

        // prepare the directly configured instances (from registry should have been post processed already)
        for (Object configuration : mainConfigurationProperties.getConfigurations()) {
            postProcessor.postProcessBeforeInitialization(configuration, configuration.getClass().getName());
            postProcessor.postProcessAfterInitialization(configuration, configuration.getClass().getName());
        }

        // invoke configure on configurations
        for (CamelConfiguration config : mainConfigurationProperties.getConfigurations()) {
            config.configure(camelContext);
        }
        // invoke configure on configurations that are from registry
        for (CamelConfiguration config : registryConfigurations) {
            config.configure(camelContext);
        }
    }

    private void setupConfigurationClasses(CamelContext camelContext) {
        String[] configClasses = mainConfigurationProperties.getConfigurationClasses().split(",");
        for (String configClass : configClasses) {
            Class<CamelConfiguration> configClazz
                    = camelContext.getClassResolver().resolveClass(configClass, CamelConfiguration.class);
            // skip main classes
            boolean mainClass = false;
            try {
                configClazz.getDeclaredMethod("main", String[].class);
                mainClass = true;
            } catch (NoSuchMethodException e) {
                // ignore
            }
            if (!mainClass) {
                // let's use Camel's injector so the class has some support for dependency injection
                CamelConfiguration config = camelContext.getInjector().newInstance(configClazz);
                mainConfigurationProperties.addConfiguration(config);
            }
        }
    }

    private void setupBasePackage(CamelContext camelContext, String basePackage) {
        PackageScanClassResolver pscr = PluginHelper.getPackageScanClassResolver(camelContext);
        Set<Class<?>> found1 = pscr.findImplementations(CamelConfiguration.class, basePackage);
        Set<Class<?>> found2 = pscr.findAnnotated(Configuration.class, basePackage);
        Set<Class<?>> found = new LinkedHashSet<>();
        found.addAll(found1);
        found.addAll(found2);
        for (Class<?> clazz : found) {
            // lets use Camel's injector so the class has some support for dependency injection
            Object config = camelContext.getInjector().newInstance(clazz);
            if (config instanceof CamelConfiguration cc) {
                LOG.debug("Discovered CamelConfiguration class: {}", cc);
                mainConfigurationProperties.addConfiguration(cc);
            }
        }
    }

    protected void configurePropertiesService(CamelContext camelContext) throws Exception {
        PropertiesComponent pc = camelContext.getPropertiesComponent();
        if (pc.getLocations().isEmpty()) {
            String locations = propertyPlaceholderLocations;
            if (locations == null) {
                // ENV/SYS takes precedence, then java configured value
                String profile = MainHelper.lookupPropertyFromSysOrEnv(MainConstants.PROFILE)
                        .orElse(mainConfigurationProperties.getProfile());
                if (profile == null) {
                    // fallback to check if application.properties has a profile
                    Properties prop = new Properties();
                    try (InputStream is
                            = ResourceHelper.resolveResourceAsInputStream(camelContext, "application.properties")) {
                        if (is != null) {
                            prop.load(is);
                        }
                    }
                    profile = prop.getProperty("camel.main.profile");
                }
                if (profile != null) {
                    mainConfigurationProperties.setProfile(profile);
                    String loc = profilePropertyPlaceholderLocation(profile);
                    if (!defaultPropertyPlaceholderLocation.contains(loc)) {
                        defaultPropertyPlaceholderLocation = loc + "," + defaultPropertyPlaceholderLocation;
                    }
                }
                locations
                        = MainHelper.lookupPropertyFromSysOrEnv(MainConstants.PROPERTY_PLACEHOLDER_LOCATION)
                                .orElse(defaultPropertyPlaceholderLocation);
            }
            if (locations != null) {
                locations = locations.trim();
            }
            if (ObjectHelper.isNotEmpty(locations) && !locations.endsWith("false")) {
                pc.addLocation(locations);
                if (defaultPropertyPlaceholderLocation.equals(locations)) {
                    LOG.debug("Properties location: {}", locations);
                } else {
                    // if not default location then log at INFO
                    LOG.info("Properties location: {}", locations);
                }
            }
        }

        // load optional observability configuration from inside JAR
        final Properties osp = tryLoadObservabilityProperties(camelContext, "observability-services.properties");
        if (!osp.isEmpty()) {
            // only add observability properties if not already defined as initial
            osp.forEach((k, v) -> {
                if (!getInitialProperties().containsKey(k)) {
                    getInitialProperties().setProperty(k.toString(), v.toString());
                }
            });
        }

        final Properties ip
                = tryLoadProperties(getInitialProperties(), MainConstants.INITIAL_PROPERTIES_LOCATION, camelContext);
        if (ip != null) {
            pc.setInitialProperties(ip);
        }

        final Properties op = tryLoadProperties(overrideProperties, MainConstants.OVERRIDE_PROPERTIES_LOCATION, camelContext);
        if (op != null) {
            pc.setOverrideProperties(op);
        }

        String cloudLocations = resolveCloudPropertiesLocation(pc, ip, op);
        if (cloudLocations != null) {
            final Properties kp = tryLoadCloudProperties(op, cloudLocations);
            if (!kp.isEmpty()) {
                pc.setOverrideProperties(kp);
            }
        }
    }

    private String resolveCloudPropertiesLocation(PropertiesComponent pc, Properties ip, Properties op) {
        String answer = mainConfigurationProperties.getCloudPropertiesLocation();
        // the option may be configured in camelCase or kebab-case
        String[] keys = { MainConstants.CLOUD_PROPERTIES_LOCATION, "camel.main.cloudPropertiesLocation" };
        for (String key : keys) {
            // look in the initial and override properties first (they cannot yet be resolved by the properties component)
            if (answer == null && op != null) {
                answer = op.getProperty(key);
            }
            if (answer == null && ip != null) {
                answer = ip.getProperty(key);
            }
        }
        for (String key : keys) {
            if (answer == null) {
                answer = pc.resolveProperty(key).orElse(null);
            }
        }
        return answer;
    }

    private Properties tryLoadProperties(
            Properties initialProperties, String initialPropertiesLocation, CamelContext camelContext)
            throws IOException {
        Properties ip = initialProperties;
        if (ip == null || ip.isEmpty()) {
            Optional<String> location = MainHelper.lookupPropertyFromSysOrEnv(initialPropertiesLocation);
            if (location.isPresent()) {
                try (InputStream is = ResourceHelper.resolveMandatoryResourceAsInputStream(camelContext, location.get())) {
                    ip = new Properties();
                    ip.load(is);
                }
            }
        }
        return ip;
    }

    private static Properties tryLoadObservabilityProperties(CamelContext camelContext, String location) {
        Properties p = new Properties();
        InputStream is = null;
        try {
            is = ResourceHelper.resolveResourceAsInputStream(camelContext, location);
            p.load(is);
        } catch (Exception e) {
            // ignore
        } finally {
            IOHelper.close(is);
        }
        return p;
    }

    private static Properties tryLoadCloudProperties(
            Properties overridProperties, String cloudPropertiesLocations) {
        final OrderedLocationProperties cp = new OrderedLocationProperties();
        try {
            String[] locations = cloudPropertiesLocations.split(",");
            for (String loc : locations) {
                Path confPath = Paths.get(loc);
                if (Files.exists(confPath) && Files.isDirectory(confPath)) {
                    Files.walkFileTree(confPath, new SimpleFileVisitor<>() {
                        @Override
                        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                            if (!Files.isDirectory(file)) {
                                if (file.getFileName().toString().endsWith(".properties")) {
                                    try (InputStream is = Files.newInputStream(file)) {
                                        Properties prop = new Properties();
                                        prop.load(is);
                                        cp.putAll(loc, prop);
                                    } catch (IOException e) {
                                        LOG.warn(
                                                "Some error happened while reading properties file from cloud configuration file {}",
                                                file, e);
                                    }
                                } else {
                                    try {
                                        String val = new String(Files.readAllBytes(file));
                                        cp.put(loc, file.getFileName().toString(), val);
                                    } catch (IOException e) {
                                        LOG.warn("Some error happened while reading property from cloud configuration file {}",
                                                file, e);
                                    }
                                }
                            }
                            return FileVisitResult.CONTINUE;
                        }
                    });
                }
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        if (overridProperties == null) {
            return cp;
        }
        // the override properties must be kept (and not as defaults, which are not used when looking up properties)
        Properties mergedProperties = new Properties();
        mergedProperties.putAll(overridProperties);
        mergedProperties.putAll(cp);
        return mergedProperties;
    }

    protected void configureLifecycle(CamelContext camelContext) throws Exception {
    }

    /**
     * Uses the services that were bound to the registry since the last lookup. The camel.context options of a service
     * that is replaced were set on the previous one, so they are set again.
     */
    private void configureBoundServices(CamelContext camelContext) throws Exception {
        Set<String> replaced = DefaultConfigurationConfigurer.configureBoundServices(camelContext);
        OrderedLocationProperties options = new OrderedLocationProperties();
        for (String key : contextOptions.stringPropertyNames()) {
            String path = "." + key.toLowerCase(Locale.ENGLISH) + ".";
            // a message history factory also turns on the message history
            boolean history = ".messagehistory.".equals(path) && replaced.contains("messageHistoryFactory");
            if (history || replaced.stream().anyMatch(name -> path.contains("." + name.toLowerCase(Locale.ENGLISH) + "."))) {
                options.put(contextOptions.getLocation(key), key, contextOptions.getProperty(key));
            }
        }
        if (!options.isEmpty()) {
            OrderedLocationProperties ignored = new OrderedLocationProperties();
            setPropertiesOnTarget(camelContext, camelContext, options, "camel.context.", false, true, ignored);
            setPropertiesOnTarget(camelContext, camelContext.getCamelContextExtension(), options, "camel.context.", false,
                    true, ignored);
        }
    }

    protected void autoconfigure(CamelContext camelContext) throws Exception {
        StartupStepRecorder recorder = camelContext.getCamelContextExtension().getStartupStepRecorder();

        // gathers the properties (key=value) that was auto-configured
        final OrderedLocationProperties autoConfiguredProperties = new OrderedLocationProperties();

        // jasypt is first, as the options of the others (such as the vault) may have encrypted values
        StartupStep step = recorder.beginStep(BaseMainSupport.class, "configureJasypt", "Configure Jasypt");
        doConfigureJasypt(camelContext, autoConfiguredProperties);
        recorder.endStep(step);

        // need to pre-load vault configuration as they are used eager during property placeholder resolutions
        step = recorder.beginStep(BaseMainSupport.class, "configureVault", "Configure Vault");
        doConfigureVaultFromMainConfiguration(camelContext, mainConfigurationProperties, autoConfiguredProperties);
        recorder.endStep(step);

        // need to eager allow to auto-configure properties component
        if (mainConfigurationProperties.isAutoConfigurationEnabled()) {
            step = recorder.beginStep(BaseMainSupport.class, "autoConfigurationFailFast", "Auto Configure");
            autoConfigurationFailFast(camelContext, autoConfiguredProperties);
            recorder.endStep(step);
            step = recorder.beginStep(BaseMainSupport.class, "autoConfigurationPropertiesComponent", "Auto Configure");
            autoConfigurationPropertiesComponent(camelContext, autoConfiguredProperties);
            recorder.endStep(step);
            step = recorder.beginStep(BaseMainSupport.class, "autoConfigurationSingleOption", "Auto Configure");
            autoConfigurationSingleOption(camelContext, autoConfiguredProperties, "camel.main.routesIncludePattern",
                    value -> {
                        mainConfigurationProperties.setRoutesIncludePattern(value);
                        return null;
                    });
            // the options for the routes collector are also needed for scanning the DSL sources for modeline
            autoConfigurationSingleOption(camelContext, autoConfiguredProperties, "camel.main.routesExcludePattern",
                    value -> {
                        mainConfigurationProperties.setRoutesExcludePattern(value);
                        return null;
                    });
            autoConfigurationSingleOption(camelContext, autoConfiguredProperties, "camel.main.routesCollectorEnabled",
                    value -> {
                        mainConfigurationProperties.setRoutesCollectorEnabled(Boolean.parseBoolean(value));
                        return null;
                    });
            autoConfigurationSingleOption(camelContext, autoConfiguredProperties,
                    "camel.main.routesCollectorIgnoreLoadingError",
                    value -> {
                        mainConfigurationProperties.setRoutesCollectorIgnoreLoadingError(Boolean.parseBoolean(value));
                        return null;
                    });
            recorder.endStep(step);

            if (mainConfigurationProperties.isModeline()) {
                camelContext.setModeline(true);
            }
            // eager load properties from modeline by scanning DSL sources and gather properties for auto configuration
            // also load other non-route related configuration (e.g., beans)
            step = recorder.beginStep(BaseMainSupport.class, "modelineRoutes", "Auto Configure");
            modelineRoutes(camelContext);
            recorder.endStep(step);

            step = recorder.beginStep(BaseMainSupport.class, "autoConfigurationMainConfiguration", "Auto Configure");
            autoConfigurationMainConfiguration(camelContext, mainConfigurationProperties, autoConfiguredProperties);
            recorder.endStep(step);
        }

        // configure the profile with pre-configured settings
        step = recorder.beginStep(BaseMainSupport.class, "configureMain", "Profile Configure");
        doInitFileConfigurations(camelContext, mainConfigurationProperties);
        ProfileConfigurer.configureMain(camelContext, mainConfigurationProperties.getProfile(), mainConfigurationProperties,
                autoConfiguredProperties);
        recorder.endStep(step);

        // configure main listener
        configureMainListener(camelContext);

        // configure startup conditions
        step = recorder.beginStep(BaseMainSupport.class, "autoConfigurationStartupConditions", "Auto Configure");
        autoConfigurationStartupConditions(camelContext, autoConfiguredProperties);
        recorder.endStep(step);

        // configure from main configuration properties
        step = recorder.beginStep(BaseMainSupport.class, "doConfigureCamelContextFromMainConfiguration", "Auto Configure");
        doConfigureCamelContextFromMainConfiguration(camelContext, mainConfigurationProperties, autoConfiguredProperties);
        recorder.endStep(step);

        // try to load custom beans/configuration classes via package scanning
        step = recorder.beginStep(BaseMainSupport.class, "configurePackageScan", "Auto Configure");
        configurePackageScan(camelContext);
        recorder.endStep(step);

        step = recorder.beginStep(BaseMainSupport.class, "loadCustomBeans", "Auto Configure");
        loadCustomBeans(camelContext);
        recorder.endStep(step);

        step = recorder.beginStep(BaseMainSupport.class, "loadConfigurations", "Auto Configure");
        loadConfigurations(camelContext);
        recorder.endStep(step);

        if (mainConfigurationProperties.isAutoConfigurationEnabled()) {
            step = recorder.beginStep(BaseMainSupport.class, "autoConfigurationFromProperties", "Auto Configure");
            autoConfigurationFromProperties(camelContext, autoConfiguredProperties);
            recorder.endStep(step);

            step = recorder.beginStep(BaseMainSupport.class, "autowireWildcardProperties", "Auto Configure");
            autowireWildcardProperties(camelContext);
            recorder.endStep(step);

            // register properties reloader so we can auto-update if updated
            camelContext.addService(new MainPropertiesReload(this));
        }

        // capture startup configuration
        DevConsoleRegistry dcr = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class);
        if (dcr != null) {
            MainConfigurationDevConsole mc = (MainConfigurationDevConsole) dcr.resolveById("main-configuration");
            if (mc != null) {
                mc.addStartupConfiguration(autoConfiguredProperties);
            }
        }

        // enforce security policies on all auto-configured properties
        // (must run before logConfigurationSummary which clears the map)
        enforceSecurityPolicies(camelContext, autoConfiguredProperties);

        // log summary must be last as it removes entries from autoConfiguredProperties
        if (mainConfigurationProperties.isAutoConfigurationLogSummary() && !autoConfiguredProperties.isEmpty()) {
            logConfigurationSummary(camelContext, autoConfiguredProperties);
        }

        // we are now done with the main helper during bootstrap
        helper.bootstrapDone();
    }

    private static void logConfigurationSummary(CamelContext camelContext, OrderedLocationProperties autoConfiguredProperties) {
        // first log variables
        MainHelper.logConfigurationSummary(camelContext, LOG, autoConfiguredProperties, "Variables summary",
                (k) -> k.startsWith("camel.variable."));
        // then log standard options
        MainHelper.logConfigurationSummary(camelContext, LOG, autoConfiguredProperties, "Auto-configuration summary", null);
    }

    protected void configureStartupRecorder(CamelContext camelContext) {
        ExtendedCamelContext ecc = camelContext.getCamelContextExtension();

        // we need to load these configurations early as they control the startup recorder when using camel-jfr
        // and we want to start jfr recording as early as possible to also capture details during bootstrapping Camel

        // load properties
        Properties prop = camelContext.getPropertiesComponent().loadProperties(name -> name.startsWith("camel."),
                MainHelper::optionKey);

        Object value = prop.remove("camel.main.startupRecorder");
        if (ObjectHelper.isNotEmpty(value)) {
            mainConfigurationProperties.setStartupRecorder(value.toString());
        }

        value = prop.remove("camel.main.startupRecorderRecording");
        if (ObjectHelper.isNotEmpty(value)) {
            mainConfigurationProperties.setStartupRecorderRecording("true".equalsIgnoreCase(value.toString()));
        }
        value = prop.remove("camel.main.startupRecorderRuntimeEnabled");
        if (ObjectHelper.isNotEmpty(value)) {
            mainConfigurationProperties.setStartupRecorderRuntimeEnabled("true".equalsIgnoreCase(value.toString()));
        }
        value = prop.remove("camel.main.startupRecorderProfile");
        if (ObjectHelper.isNotEmpty(value)) {
            mainConfigurationProperties.setStartupRecorderProfile(
                    CamelContextHelper.parseText(camelContext, value.toString()));
        }
        value = prop.remove("camel.main.startupRecorderDuration");
        if (ObjectHelper.isNotEmpty(value)) {
            mainConfigurationProperties.setStartupRecorderDuration(Long.parseLong(value.toString()));
        }
        value = prop.remove("camel.main.startupRecorderMaxDepth");
        if (ObjectHelper.isNotEmpty(value)) {
            mainConfigurationProperties.setStartupRecorderMaxDepth(Integer.parseInt(value.toString()));
        }

        if ("off".equals(mainConfigurationProperties.getStartupRecorder())
                || "false".equals(mainConfigurationProperties.getStartupRecorder())) {
            ecc.getStartupStepRecorder().setEnabled(false);
        } else if ("logging".equals(mainConfigurationProperties.getStartupRecorder())) {
            if (!(ecc.getStartupStepRecorder() instanceof LoggingStartupStepRecorder)) {
                ecc.setStartupStepRecorder(new LoggingStartupStepRecorder());
            }
        } else if ("backlog".equals(mainConfigurationProperties.getStartupRecorder())) {
            if (!(ecc.getStartupStepRecorder() instanceof BacklogStartupStepRecorder)) {
                ecc.setStartupStepRecorder(new BacklogStartupStepRecorder());
            }
        } else if ("jfr".equals(mainConfigurationProperties.getStartupRecorder())
                || "java-flight-recorder".equals(mainConfigurationProperties.getStartupRecorder())
                || mainConfigurationProperties.getStartupRecorder() == null) {
            // try to auto discover camel-jfr to use
            try {
                StartupStepRecorder fr;
                if (ecc.getStartupStepRecorder().getClass().getName().startsWith("org.apache.camel.startup.jfr")) {
                    // keep the java flight recorder that is already set up (such as by the Camel CLI to record from
                    // the very start, e.g. by KameletMain); re-apply configuration from mainConfigurationProperties
                    // which is now fully populated at this point (the Camel CLI sets camel.main.startupRecorder* as
                    // initial properties so they are picked up above by loadProperties); note that
                    // startupRecorderDir is not in mainConfigurationProperties, so KameletMain sets it directly
                    // on the recorder in its createCamelContext() method
                    fr = ecc.getStartupStepRecorder();
                    LOG.debug("Keeping pre-installed startup recorder: {}", fr);
                } else {
                    fr = ResolverHelper.resolveService(camelContext, ecc.getBootstrapFactoryFinder(),
                            StartupStepRecorder.FACTORY, StartupStepRecorder.class).orElse(null);
                    if (fr != null) {
                        LOG.debug("Discovered startup recorder: {} from classpath", fr);
                    }
                }
                if (fr != null) {
                    fr.setRecording(mainConfigurationProperties.isStartupRecorderRecording());
                    fr.setRuntimeEnabled(mainConfigurationProperties.isStartupRecorderRuntimeEnabled());
                    fr.setStartupRecorderDuration(mainConfigurationProperties.getStartupRecorderDuration());
                    fr.setRecordingProfile(mainConfigurationProperties.getStartupRecorderProfile());
                    fr.setMaxDepth(mainConfigurationProperties.getStartupRecorderMaxDepth());
                    camelContext.getCamelContextExtension().setStartupStepRecorder(fr);
                }
            } catch (NoClassDefFoundError | Exception e) {
                if (mainConfigurationProperties.getStartupRecorder() != null) {
                    throw new IllegalArgumentException(
                            "Flight recorder is not available in the JVM or camel-jfr is not available on the classpath due to: "
                                                       + e.getMessage(),
                            e);
                }
            }
        }
    }

    protected void configurePackageScan(CamelContext camelContext) {
        if (mainConfigurationProperties.isBasePackageScanEnabled()) {
            // only set the base package if enabled
            String base = mainConfigurationProperties.getBasePackageScan();
            String current = camelContext.getCamelContextExtension().getBasePackageScan();
            if (base != null && !base.equals(current)) {
                camelContext.getCamelContextExtension().setBasePackageScan(base);
                LOG.info("Classpath scanning enabled from base package: {}", base);
            }
        }
    }

    protected void configureMainListener(CamelContext camelContext) throws Exception {
        // any custom listener in registry
        camelContext.getRegistry().findByType(MainListener.class).forEach(this::addMainListener);
        // listener from configuration
        mainConfigurationProperties.getMainListeners().forEach(this::addMainListener);
        if (mainConfigurationProperties.getMainListenerClasses() != null) {
            for (String fqn : mainConfigurationProperties.getMainListenerClasses().split(",")) {
                String target = fqn.trim();
                // the class may already be added so avoid creating duplicate classes
                boolean added = listeners.stream().map(l -> l.getClass().getName()).anyMatch(l -> l.equals(target));
                if (!added) {
                    Class<? extends MainListener> clazz
                            = camelContext.getClassResolver().resolveMandatoryClass(fqn, MainListener.class);
                    addMainListener(camelContext.getInjector().newInstance(clazz));
                }
            }
        }
    }

    private void configureVirtualThreadsEarly(OrderedLocationProperties earlyProperties) {
        // Check programmatic configuration first (main.configure().withVirtualThreadsEnabled(true))
        boolean enabled = mainConfigurationProperties.isVirtualThreadsEnabled();

        Boolean configured = lookupEarlyOption(earlyProperties, "camel.main.virtualThreadsEnabled");
        if (configured != null) {
            enabled = configured;
        }
        if (enabled) {
            mainConfigurationProperties.setVirtualThreadsEnabled(true);
        }

        if (enabled) {
            System.setProperty("camel.threads.virtual.enabled", "true");
            // Directly set the cached value so even if ThreadType.current() was already called
            // and cached PLATFORM before this point, it is overridden to VIRTUAL
            ThreadType.enable();
        }
    }

    protected void autoConfigurationStartupConditions(
            CamelContext camelContext, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {
        // load properties
        OrderedLocationProperties prop = (OrderedLocationProperties) camelContext.getPropertiesComponent()
                .loadProperties(name -> name.startsWith("camel."), MainHelper::optionKey);

        // load properties from ENV (override existing)
        if (mainConfigurationProperties.isAutoConfigurationEnvironmentVariablesEnabled()) {
            Properties propENV
                    = MainHelper.loadEnvironmentVariablesAsProperties(new String[] { "camel.startupcondition." });
            if (!propENV.isEmpty()) {
                prop.putAll("ENV", propENV);
            }
        }
        // load properties from JVM (override existing)
        if (mainConfigurationProperties.isAutoConfigurationSystemPropertiesEnabled()) {
            Properties propJVM = MainHelper.loadJvmSystemPropertiesAsProperties(new String[] { "camel.startupcondition." });
            if (!propJVM.isEmpty()) {
                prop.putAll("SYS", propJVM);
            }
        }

        OrderedLocationProperties properties = new OrderedLocationProperties();

        for (String key : prop.stringPropertyNames()) {
            if (startsWithIgnoreCase(key, "camel.startupcondition.")) {
                int dot = key.indexOf('.', 22);
                String option = dot == -1 ? "" : key.substring(dot + 1);
                String value = prop.getProperty(key, "");
                validateOptionAndValue(key, option, value);
                String loc = prop.getLocation(key);
                properties.put(loc, optionKey(option), value);
            }
        }

        if (!properties.isEmpty()) {
            LOG.debug("Auto-configuring startup condition from loaded properties: {}", properties.size());
            setPropertiesOnTarget(camelContext, mainConfigurationProperties.startupCondition(), properties,
                    "camel.startupcondition.",
                    mainConfigurationProperties.isAutoConfigurationFailFast(), true, autoConfiguredProperties);
        }

        // log which options was not set
        if (!properties.isEmpty()) {
            properties.forEach((k, v) -> {
                LOG.warn("Property not auto-configured: camel.startupcondition.{}={} on object: {}", k,
                        maskValue(camelContext, k, v), mainConfigurationProperties.startupCondition());
            });
        }

        StartupConditionStrategy scs
                = camelContext.getCamelContextExtension().getContextPlugin(StartupConditionStrategy.class);
        scs.setEnabled(mainConfigurationProperties.startupCondition().isEnabled());
        scs.setInterval(mainConfigurationProperties.startupCondition().getInterval());
        scs.setTimeout(mainConfigurationProperties.startupCondition().getTimeout());
        scs.setOnTimeout(mainConfigurationProperties.startupCondition().getOnTimeout());
        String env = mainConfigurationProperties.startupCondition().getEnvironmentVariableExists();
        if (env != null) {
            scs.addStartupCondition(new EnvStartupCondition(env));
        }
        String file = mainConfigurationProperties.startupCondition().getFileExists();
        if (file != null) {
            scs.addStartupCondition(new FileStartupCondition(file));
        }
        String classes = mainConfigurationProperties.startupCondition().getCustomClassNames();
        if (classes != null) {
            for (String fqn : classes.split(",")) {
                fqn = fqn.trim();
                Class<? extends StartupCondition> clazz
                        = camelContext.getClassResolver().resolveMandatoryClass(fqn, StartupCondition.class);
                scs.addStartupCondition(camelContext.getInjector().newInstance(clazz));
            }
        }
    }

    /**
     * Enables the type converter statistics before the CamelContext is built, as the type converter registry is created
     * when the context is built, and its statistics cannot be enabled afterwards (CAMEL-27103).
     */
    private void configureTypeConverterStatisticsEarly(
            CamelContext camelContext, OrderedLocationProperties earlyProperties) {
        if (camelContext instanceof BaseService bs && !bs.isNew()) {
            // the context is already built (e.g. camel-spring-main), so the type converter registry is already created
            return;
        }
        // Check programmatic configuration first (main.configure().withTypeConverterStatisticsEnabled(true))
        boolean enabled = mainConfigurationProperties.isTypeConverterStatisticsEnabled();

        Boolean configured = lookupEarlyOption(earlyProperties, "camel.main.typeConverterStatisticsEnabled");
        if (configured != null) {
            // a configured value wins over the value set in code, also when it is false
            mainConfigurationProperties.setTypeConverterStatisticsEnabled(configured);
            camelContext.setTypeConverterStatisticsEnabled(configured);
        } else if (enabled) {
            camelContext.setTypeConverterStatisticsEnabled(true);
        }
    }

    /**
     * The type converter registry is created with or without statistics when the CamelContext is built, so a different
     * value of the option configured afterwards has no effect. The caller sets it back to the value the registry uses,
     * so the option and the context tell what the statistics really do (CAMEL-27103).
     *
     * @return <code>true</code> if the value differs from the one the registry uses (a WARN is logged)
     */
    private boolean isTypeConverterStatisticsChangedAfterBuild(String optionName, boolean enabled) {
        if (enabled == typeConverterStatisticsEnabledAtBuild) {
            return false;
        }
        LOG.warn("The option {}={} is set after the CamelContext is built and has no effect, the type converter"
                 + " statistics stay {}. Use camel.main.typeConverterStatisticsEnabled with true or false in the"
                 + " properties, the OS environment variables or the JVM system properties, or set it in Java code"
                 + " before Camel Main starts.",
                optionName, enabled, typeConverterStatisticsEnabledAtBuild ? "enabled" : "disabled");
        return true;
    }

    /**
     * Loads the configuration of the options of Camel Main that must be known before the CamelContext is built, which
     * is before the auto configuration applies the configuration. The sources and their priority are the same as in
     * {@link #autoConfigurationSingleOption}: JVM system properties over OS environment variables over the properties
     * component, with the key in any case. They are loaded once, for all these options.
     * <p>
     * As in {@link #autoConfigurationFailFast}, the OS environment variables and the JVM system properties are only
     * used when {@code camel.main.autoConfigurationEnvironmentVariablesEnabled} and
     * {@code camel.main.autoConfigurationSystemPropertiesEnabled} are not set to false in the properties component. A
     * value with a property placeholder cannot be resolved yet, so it is ignored, with a WARN.
     *
     * @return the properties, or <code>null</code> if the auto configuration is disabled
     */
    private OrderedLocationProperties loadEarlyProperties(CamelContext camelContext) {
        if (!mainConfigurationProperties.isAutoConfigurationEnabled()) {
            return null;
        }
        OrderedLocationProperties prop = (OrderedLocationProperties) camelContext.getPropertiesComponent()
                .loadProperties(name -> name.startsWith("camel."), MainHelper::optionKey);
        // the auto configuration has not yet applied these two options, so they are read here
        boolean envEnabled = isEarlyEnabled(prop, "camel.main.autoConfigurationEnvironmentVariablesEnabled",
                mainConfigurationProperties.isAutoConfigurationEnvironmentVariablesEnabled(),
                "the OS environment variables");
        boolean jvmEnabled = isEarlyEnabled(prop, "camel.main.autoConfigurationSystemPropertiesEnabled",
                mainConfigurationProperties.isAutoConfigurationSystemPropertiesEnabled(),
                "the JVM system properties");
        overrideWithEnvironmentAndSystemProperties(prop, envEnabled, jvmEnabled, "camel.main.");
        return prop;
    }

    private static boolean isEarlyEnabled(
            OrderedLocationProperties prop, String optionName, boolean defaultValue, String source) {
        Boolean enabled = parseEarlyBoolean(optionName, prop.get(optionName),
                ", so " + EARLY_OPTIONS + (defaultValue ? " are still read from " : " are not read from ") + source);
        return enabled != null ? enabled : defaultValue;
    }

    /**
     * Parses the value of an option that is read before the CamelContext is built.
     *
     * @param  consequence what happens when the value is ignored, appended to the WARN
     * @return             the value, or <code>null</code> if it is empty or has a property placeholder, which cannot be
     *                     resolved before the CamelContext is built (a WARN is logged)
     */
    private static Boolean parseEarlyBoolean(String optionName, Object value, String consequence) {
        if (ObjectHelper.isEmpty(value)) {
            return null;
        }
        String str = value.toString().trim();
        if (str.contains(PropertiesComponent.PREFIX_TOKEN)) {
            LOG.warn("The option {}={} is ignored, as it must be known before the CamelContext is built,"
                     + " which is before property placeholders can be resolved{}. Use true or false instead.",
                    optionName, str, consequence);
            return null;
        }
        return Boolean.parseBoolean(str);
    }

    /**
     * Looks up a boolean option of Camel Main that must be known before the CamelContext is built, in the properties
     * from {@link #loadEarlyProperties(CamelContext)}, with the initial properties as fallback.
     * <p>
     * The value cannot be resolved before the context is built, as resolving a property placeholder needs the type
     * converter, so a value with a placeholder is ignored, with a WARN.
     *
     * @return the value, or <code>null</code> if the option is not configured
     */
    private Boolean lookupEarlyOption(OrderedLocationProperties earlyProperties, String optionName) {
        if (earlyProperties == null) {
            return null;
        }

        String key = findKeyIgnoreCase(earlyProperties, optionName);
        Object value = key != null ? earlyProperties.get(key) : null;
        if (ObjectHelper.isEmpty(value)) {
            // fallback to initial properties
            value = getInitialProperties().getProperty(optionName);
        }
        return parseEarlyBoolean(optionName, value, "");
    }

    protected void configureRoutesLoader(CamelContext camelContext) {
        // use main based routes loader
        ExtendedCamelContext ecc = camelContext.getCamelContextExtension();

        // need to configure compile work dir as its used from routes loader when it discovered code to dynamic compile
        if (mainConfigurationProperties.getCompileWorkDir() != null) {
            CompileStrategy cs = camelContext.getCamelContextExtension().getContextPlugin(CompileStrategy.class);
            if (cs == null) {
                cs = new DefaultCompileStrategy();
                ecc.addContextPlugin(CompileStrategy.class, cs);
            }
            cs.setWorkDir(mainConfigurationProperties.getCompileWorkDir());
        }

        RoutesLoader loader = new DefaultRoutesLoader();
        loader.setIgnoreLoadingError(mainConfigurationProperties.isRoutesCollectorIgnoreLoadingError());
        ecc.addContextPlugin(RoutesLoader.class, loader);
    }

    protected void modelineRoutes(CamelContext camelContext) throws Exception {
        // then configure and add the routes
        RoutesConfigurer configurer = doCommonRouteConfiguration(camelContext);
        configurer.configureModeline(camelContext);
    }

    protected void configureRoutes(CamelContext camelContext) throws Exception {
        RoutesConfigurer configurer = doCommonRouteConfiguration(camelContext);
        ServiceHelper.startService(configurer);
        try {
            configurer.configureRoutes(camelContext);
        } finally {
            ServiceHelper.stopService(configurer);
        }
    }

    private RoutesConfigurer doCommonRouteConfiguration(CamelContext camelContext) {
        // then configure and add the routes
        RoutesConfigurer configurer = new RoutesConfigurer(camelContext);

        routesCollector.setIgnoreLoadingError(mainConfigurationProperties.isRoutesCollectorIgnoreLoadingError());
        if (mainConfigurationProperties.isRoutesCollectorEnabled()) {
            configurer.setRoutesCollector(routesCollector);
            configurer.setIgnoreLoadingError(mainConfigurationProperties.isRoutesCollectorIgnoreLoadingError());
        }

        configurer.setBeanPostProcessor(PluginHelper.getBeanPostProcessor(camelContext));
        configurer.setRoutesBuilders(mainConfigurationProperties.getRoutesBuilders());
        configurer.setRoutesBuilderClasses(mainConfigurationProperties.getRoutesBuilderClasses());
        if (mainConfigurationProperties.isBasePackageScanEnabled()) {
            // only set the base package if enabled
            configurer.setBasePackageScan(mainConfigurationProperties.getBasePackageScan());
        }
        configurer.setJavaRoutesExcludePattern(mainConfigurationProperties.getJavaRoutesExcludePattern());
        configurer.setJavaRoutesIncludePattern(mainConfigurationProperties.getJavaRoutesIncludePattern());
        configurer.setRoutesExcludePattern(mainConfigurationProperties.getRoutesExcludePattern());
        configurer.setRoutesIncludePattern(mainConfigurationProperties.getRoutesIncludePattern());
        return configurer;
    }

    /**
     * A specialized {@link LifecycleStrategy} that can handle autowiring of Camel components, dataformats, languages.
     */
    protected LifecycleStrategy createLifecycleStrategy(CamelContext camelContext) {
        return new MainAutowiredLifecycleStrategy(camelContext);
    }

    protected void postProcessCamelContext(CamelContext camelContext) throws Exception {
        // gathers the properties (key=value) that was used as property placeholders during bootstrap
        final OrderedLocationProperties propertyPlaceholders = new OrderedLocationProperties();

        // use the main autowired lifecycle strategy instead of the default
        camelContext.getLifecycleStrategies().removeIf(s -> s instanceof AutowiredLifecycleStrategy);
        camelContext.addLifecycleStrategy(createLifecycleStrategy(camelContext));

        // setup properties
        configurePropertiesService(camelContext);
        // register listener on properties component so we can capture them
        PropertiesComponent pc = camelContext.getPropertiesComponent();
        pc.addPropertiesLookupListener(new PropertyPlaceholderListener(propertyPlaceholders));
        // setup startup recorder before building context
        configureStartupRecorder(camelContext);
        // setup package scan
        configurePackageScan(camelContext);
        // configure to use our main routes loader
        configureRoutesLoader(camelContext);
        // configure custom main listeners
        configureMainListener(camelContext);
        // configure virtual threads early before build() to avoid ThreadType DCL race
        OrderedLocationProperties earlyProperties = loadEarlyProperties(camelContext);
        configureVirtualThreadsEarly(earlyProperties);
        // the type converter registry is created by build(), and its statistics cannot be enabled afterwards
        configureTypeConverterStatisticsEarly(camelContext, earlyProperties);

        // ensure camel context is build
        camelContext.build();
        // the statistics can no longer change, keep camel.main in line with the context (it may have been set in code)
        typeConverterStatisticsEnabledAtBuild = camelContext.isTypeConverterStatisticsEnabled();
        mainConfigurationProperties.setTypeConverterStatisticsEnabled(typeConverterStatisticsEnabledAtBuild);

        // we want to capture startup events for import tasks during main bootstrap
        StartupStepRecorder recorder = camelContext.getCamelContextExtension().getStartupStepRecorder();
        StartupStep step;

        if (!listeners.isEmpty()) {
            step = recorder.beginStep(BaseMainSupport.class, "beforeInitialize", "MainListener");
            for (MainListener listener : listeners) {
                listener.beforeInitialize(this);
            }
            recorder.endStep(step);

            // allow doing custom configuration before camel is started
            step = recorder.beginStep(BaseMainSupport.class, "beforeConfigure", "MainListener");
            for (MainListener listener : listeners) {
                listener.beforeConfigure(this);
            }
            recorder.endStep(step);
        }

        if (standalone) {
            step = recorder.beginStep(BaseMainSupport.class, "autoconfigure", "Auto Configure");
            autoconfigure(camelContext);
            recorder.endStep(step);
            // the beans from package scan and camel.beans were bound after the SPI beans were looked up
            configureBoundServices(camelContext);
        }

        configureLifecycle(camelContext);

        if (standalone) {
            // detect if camel-debug JAR is on classpath as we need to know this before configuring routes
            detectCamelDebugJar(camelContext);
            // detect micrometer for resilience4j circuit breakers
            detectResilience4jMicrometer(camelContext);
            step = recorder.beginStep(BaseMainSupport.class, "configureRoutes", "Collect Routes");
            configureRoutes(camelContext);
            recorder.endStep(step);
        }

        // after the routes are read (org.apache.camel.spi.RoutesBuilderLoader did their work), we may have
        // new classes defined, so main implementations may have to reconfigure the registry using newly
        // available bean definitions
        postProcessCamelRegistry(camelContext, mainConfigurationProperties);
        // and the routes may have bound more beans
        configureBoundServices(camelContext);

        if (standalone) {
            // the beans that the routes define (such as the beans section of a YAML or XML DSL file) are not
            // configured from camel.* properties, so their properties are checked once the routes are loaded and
            // the registry is post-processed
            enforceSecurityPoliciesOnBeans(camelContext);
        }

        // allow doing custom configuration before camel is started
        if (!listeners.isEmpty()) {
            step = recorder.beginStep(BaseMainSupport.class, "afterConfigure", "MainListener");
            for (MainListener listener : listeners) {
                listener.afterConfigure(this);
            }
            recorder.endStep(step);
        }

        // we want to log the property placeholder summary after routes has been started,
        // but before camel context logs that it has been started, so we need to use an event listener
        if (standalone && mainConfigurationProperties.isAutoConfigurationLogSummary()) {
            camelContext.getManagementStrategy()
                    .addEventNotifier(new PlaceholderSummaryEventNotifier(camelContext, propertyPlaceholders));
        }
    }

    protected void detectCamelDebugJar(CamelContext camelContext) {
        DebuggerFactory df
                = ResolverHelper.resolveBootstrapService(camelContext, Debugger.FACTORY, DebuggerFactory.class).orElse(null);
        if (df != null) {
            // if camel-debug is on classpath then we need to eager to turn on source location which is needed for Java DSL
            camelContext.setSourceLocationEnabled(true);
        }
    }

    protected void detectResilience4jMicrometer(CamelContext camelContext) throws Exception {
        // optional discover camel-resilience4j-micrometer
        Resilience4jMicrometerFactory mf = ResolverHelper.resolveBootstrapService(camelContext,
                Resilience4jMicrometerFactory.FACTORY, Resilience4jMicrometerFactory.class).orElse(null);
        if (mf == null) {
            ModelCamelContext model = (ModelCamelContext) camelContext;
            Resilience4jConfigurationDefinition config = model.getResilience4jConfiguration(null);
            //enabled flag can be null (in Camel-Quarkus, which does not support resilience)
            //see https://github.com/apache/camel-quarkus/issues/7682
            boolean micrometer = config != null && config.getMicrometerEnabled() != null
                    && CamelContextHelper.parseBoolean(camelContext, config.getMicrometerEnabled());
            if (micrometer) {
                // okay micrometer is explicit enabled then resolve mandatory
                mf = ResolverHelper.resolveMandatoryBootstrapService(camelContext, Resilience4jMicrometerFactory.FACTORY,
                        Resilience4jMicrometerFactory.class, "camel-resilience4j-micrometer");
            }
        }
        if (mf != null) {
            camelContext.addService(mf);
        }
    }

    protected void autoConfigurationFailFast(CamelContext camelContext, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {
        // load properties
        OrderedLocationProperties prop = (OrderedLocationProperties) camelContext.getPropertiesComponent()
                .loadProperties(name -> name.startsWith("camel."), MainHelper::optionKey);
        LOG.debug("Properties from Camel properties component:");
        for (String key : prop.stringPropertyNames()) {
            LOG.debug("    {}={}", key, prop.getProperty(key));
        }

        // special for environment-variable-enabled as we need to know this early before we set all the other options
        Object envEnabled = prop.remove("camel.main.autoConfigurationEnvironmentVariablesEnabled");
        if (ObjectHelper.isNotEmpty(envEnabled)) {
            mainConfigurationProperties.setAutoConfigurationEnvironmentVariablesEnabled(
                    CamelContextHelper.parseBoolean(camelContext, envEnabled.toString()));
            String loc = prop.getLocation("camel.main.autoConfigurationEnvironmentVariablesEnabled");
            autoConfiguredProperties.put(loc, "camel.main.autoConfigurationEnvironmentVariablesEnabled",
                    envEnabled.toString());
        }
        // special for system-properties-enabled as we need to know this early before we set all the other options
        Object jvmEnabled = prop.remove("camel.main.autoConfigurationSystemPropertiesEnabled");
        if (ObjectHelper.isNotEmpty(jvmEnabled)) {
            mainConfigurationProperties.setAutoConfigurationSystemPropertiesEnabled(
                    CamelContextHelper.parseBoolean(camelContext, jvmEnabled.toString()));
            String loc = prop.getLocation("camel.main.autoConfigurationSystemPropertiesEnabled");
            autoConfiguredProperties.put(loc, "camel.main.autoConfigurationSystemPropertiesEnabled",
                    jvmEnabled.toString());
        }

        // load properties from ENV and JVM (override existing)
        overrideWithEnvironmentAndSystemProperties(prop, "camel.main.");

        // special for fail-fast as we need to know this early before we set all the other options
        // (SYS and ENV have been merged with priority, and the key can be in any case such as from ENV)
        String key = findKeyIgnoreCase(prop, "camel.main.autoConfigurationFailFast");
        if (key != null) {
            String loc = prop.getLocation(key);
            Object failFast = prop.remove(key);
            if (ObjectHelper.isNotEmpty(failFast)) {
                mainConfigurationProperties
                        .setAutoConfigurationFailFast(CamelContextHelper.parseBoolean(camelContext, failFast.toString()));
                autoConfiguredProperties.put(loc, "camel.main.autoConfigurationFailFast", failFast.toString());
            }
        }
    }

    /**
     * Overrides the given properties with the OS environment variables and then with the JVM system properties that
     * start with one of the given prefixes, when the auto configuration of each is enabled. JVM system properties have
     * the highest priority.
     */
    private void overrideWithEnvironmentAndSystemProperties(OrderedLocationProperties prop, String... prefixes) {
        overrideWithEnvironmentAndSystemProperties(prop,
                mainConfigurationProperties.isAutoConfigurationEnvironmentVariablesEnabled(),
                mainConfigurationProperties.isAutoConfigurationSystemPropertiesEnabled(), prefixes);
    }

    private static void overrideWithEnvironmentAndSystemProperties(
            OrderedLocationProperties prop, boolean envEnabled, boolean jvmEnabled, String... prefixes) {
        if (envEnabled) {
            Properties propENV = MainHelper.loadEnvironmentVariablesAsProperties(prefixes);
            if (!propENV.isEmpty()) {
                putAllOverride(prop, "ENV", propENV);
                LOG.debug("Properties from OS environment variables:");
                for (String key : propENV.stringPropertyNames()) {
                    LOG.debug("    {}={}", key, propENV.getProperty(key));
                }
            }
        }
        if (jvmEnabled) {
            Properties propJVM = MainHelper.loadJvmSystemPropertiesAsProperties(prefixes);
            if (!propJVM.isEmpty()) {
                putAllOverride(prop, "SYS", propJVM);
                LOG.debug("Properties from JVM system properties:");
                for (String key : propJVM.stringPropertyNames()) {
                    LOG.debug("    {}={}", key, propJVM.getProperty(key));
                }
            }
        }
    }

    /**
     * Puts all the properties from the given source (such as ENV or SYS), which override any existing property with the
     * same key in another case (such as camel.main.shutdowntimeout from ENV and camel.main.shutdownTimeout).
     */
    private static void putAllOverride(OrderedLocationProperties prop, String loc, Properties source) {
        for (String key : source.stringPropertyNames()) {
            String norm = normalizeKey(key);
            List<String> existing = new ArrayList<>();
            for (String k : prop.stringPropertyNames()) {
                if (!k.equals(key) && normalizeKey(k).equals(norm)) {
                    existing.add(k);
                }
            }
            existing.forEach(prop::remove);
            prop.put(loc, key, source.getProperty(key));
        }
    }

    private static String findKeyIgnoreCase(OrderedLocationProperties prop, String key) {
        String norm = normalizeKey(key);
        for (String k : prop.stringPropertyNames()) {
            if (normalizeKey(k).equals(norm)) {
                return k;
            }
        }
        return null;
    }

    private static String normalizeKey(String key) {
        // keys with map or list keys are kept as-is
        if (key.indexOf('[') != -1) {
            return key;
        }
        return key.toLowerCase(Locale.ENGLISH).replace("-", "");
    }

    protected void autoConfigurationSingleOption(
            CamelContext camelContext, OrderedLocationProperties autoConfiguredProperties,
            String optionName, Function<String, Object> setter) {

        // load properties
        OrderedLocationProperties prop = (OrderedLocationProperties) camelContext.getPropertiesComponent()
                .loadProperties(name -> name.startsWith("camel."), MainHelper::optionKey);
        LOG.debug("Properties from Camel properties component:");
        for (String key : prop.stringPropertyNames()) {
            LOG.debug("    {}={}", key, prop.getProperty(key));
        }
        // load properties from ENV and JVM (override existing)
        overrideWithEnvironmentAndSystemProperties(prop, "camel.main.");
        // SYS and ENV have been merged with priority (the key can be in any case such as from ENV)
        String loc = null;
        Object value = null;
        String key = findKeyIgnoreCase(prop, optionName);
        if (key != null) {
            loc = prop.getLocation(key);
            value = prop.remove(key);
        }
        if (ObjectHelper.isEmpty(value)) {
            // fallback to initial properties
            value = getInitialProperties().getProperty(optionName);
            loc = "initial";
        }

        // set the option if we have a value
        if (ObjectHelper.isNotEmpty(value)) {
            String str = CamelContextHelper.parseText(camelContext, value.toString());
            setter.apply(str);
            autoConfiguredProperties.put(loc, optionName, value.toString());
        }
    }

    /**
     * Configures camel-jasypt from the camel.security.jasypt options (the same options as with Spring Boot), which
     * decrypts the encrypted values, written as ENC(...), of property placeholders and of the options that are bound.
     */
    protected void doConfigureJasypt(CamelContext camelContext, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {
        OrderedLocationProperties prop = (OrderedLocationProperties) camelContext.getPropertiesComponent()
                .loadProperties(name -> startsWithIgnoreCase(name, PREFIX_JASYPT), MainHelper::optionKey);
        // the files of camel.main.fileConfigurations (such as a mounted Kubernetes secret) are loaded later, as the
        // options of camel-main are bound after jasypt, so their jasypt options are read here (override existing)
        overrideWithJasyptFileConfigurations(camelContext, prop);
        // load properties from ENV and JVM (override existing)
        overrideWithEnvironmentAndSystemProperties(prop, PREFIX_JASYPT);
        boolean configuredInJava = mainConfigurationProperties.hasSecurityConfiguration()
                && mainConfigurationProperties.securityConfig().hasJasyptConfiguration();
        if (prop.isEmpty() && !configuredInJava) {
            return;
        }

        OrderedLocationProperties properties = new OrderedLocationProperties();
        for (String key : prop.stringPropertyNames()) {
            String option = key.substring(PREFIX_JASYPT.length());
            String value = prop.getProperty(key);
            validateOptionAndValue(key, option, value);
            properties.put(prop.getLocation(key), optionKey(option), value);
        }
        JasyptConfigurationProperties config = mainConfigurationProperties.securityConfig().jasypt();
        setPropertiesOnTarget(camelContext, config, properties, PREFIX_JASYPT,
                mainConfigurationProperties.isAutoConfigurationFailFast(), true, autoConfiguredProperties);
        if (!config.isEnabled()) {
            LOG.debug("Jasypt is disabled with {}enabled=false", PREFIX_JASYPT);
            return;
        }

        PropertiesParser parser;
        try {
            parser = ResolverHelper.resolveMandatoryBootstrapService(camelContext, "jasypt-properties-parser",
                    PropertiesParser.class, "camel-jasypt");
        } catch (NoSuchServiceException e) {
            throw new IllegalArgumentException(
                    "The options " + PREFIX_JASYPT + "* need camel-jasypt on the classpath", e);
        }
        // enabled and earlyDecryptionEnabled are options of camel-main (as with Spring Boot), and not of the parser
        OrderedLocationProperties parserProperties = new OrderedLocationProperties();
        addJasyptParserOption(parserProperties, "password", config.getPassword());
        addJasyptParserOption(parserProperties, "algorithm", config.getAlgorithm());
        addJasyptParserOption(parserProperties, "randomSaltGeneratorAlgorithm", config.getRandomSaltGeneratorAlgorithm());
        addJasyptParserOption(parserProperties, "randomIvGeneratorAlgorithm", config.getRandomIvGeneratorAlgorithm());
        addJasyptParserOption(parserProperties, "saltGeneratorClassName", config.getSaltGeneratorClassName());
        addJasyptParserOption(parserProperties, "ivGeneratorClassName", config.getIvGeneratorClassName());
        addJasyptParserOption(parserProperties, "providerName", config.getProviderName());
        // the options are already in the summary of the configuration, as they were bound to the configuration above
        setPropertiesOnTarget(camelContext, parser, parserProperties, PREFIX_JASYPT, true, true,
                new OrderedLocationProperties());

        if (!MainPropertyValueDecryptor.installParser(camelContext, parser)) {
            return;
        }
        if (config.isEarlyDecryptionEnabled()) {
            camelContext.getCamelContextExtension().addContextPlugin(MainPropertyValueDecryptor.class,
                    new MainPropertyValueDecryptor(parser));
        }
    }

    private static void addJasyptParserOption(OrderedLocationProperties properties, String name, String value) {
        if (value != null) {
            properties.put("camel-main", name, value);
        }
    }

    /**
     * The camel.security.jasypt options in the files of camel.main.fileConfigurations, which override the existing.
     */
    private void overrideWithJasyptFileConfigurations(CamelContext camelContext, OrderedLocationProperties prop)
            throws IOException {
        String locations = mainConfigurationProperties.getFileConfigurations();
        if (locations == null) {
            // not set in Java, and the options of camel-main are not bound yet
            OrderedLocationProperties main = (OrderedLocationProperties) camelContext.getPropertiesComponent()
                    .loadProperties(name -> startsWithIgnoreCase(name, "camel.main."), MainHelper::optionKey);
            overrideWithEnvironmentAndSystemProperties(main, "camel.main.");
            String key = findKeyIgnoreCase(main, OPTION_FILE_CONFIGURATIONS);
            locations = key != null
                    ? main.getProperty(key) : getInitialProperties().getProperty(OPTION_FILE_CONFIGURATIONS);
            if (ObjectHelper.isNotEmpty(locations)) {
                locations = CamelContextHelper.parseText(camelContext, locations);
            }
        }
        if (ObjectHelper.isEmpty(locations)) {
            return;
        }
        for (File file : fileConfigurations(locations)) {
            Properties props = loadFileConfiguration(file);
            Properties jasypt = new OrderedProperties();
            for (String key : props.stringPropertyNames()) {
                if (startsWithIgnoreCase(key, PREFIX_JASYPT)) {
                    jasypt.put(key, props.getProperty(key));
                }
            }
            if (!jasypt.isEmpty()) {
                LOG.debug("Loaded {} {}* options from file: {}", jasypt.size(), PREFIX_JASYPT, file);
                putAllOverride(prop, file.getPath(), jasypt);
            }
        }
    }

    /**
     * Whether the value of a secret option is protected by camel-jasypt, and therefore not a plain-text secret: the
     * master password looked up from an OS environment variable (sysenv:) or a JVM system property (sys:), and an
     * encrypted value (ENC(...)) when the options are decrypted.
     */
    private static boolean isProtectedByJasypt(String key, Object value, boolean optionsDecrypted) {
        if (value == null) {
            return false;
        }
        String v = value.toString();
        if ((PREFIX_JASYPT + "password").equalsIgnoreCase(key) && (v.startsWith("sysenv:") || v.startsWith("sys:"))) {
            return true;
        }
        return optionsDecrypted && v.startsWith("ENC(") && v.endsWith(")");
    }

    protected void doConfigureVaultFromMainConfiguration(
            CamelContext camelContext, MainConfigurationProperties config,
            OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        OrderedLocationProperties vaultProperties = new OrderedLocationProperties();

        // now configure the various camel groups
        OrderedLocationProperties prop = (OrderedLocationProperties) camelContext.getPropertiesComponent()
                .loadProperties(name -> name.startsWith("camel."), MainHelper::optionKey);

        // load properties from ENV and JVM (override existing)
        overrideWithEnvironmentAndSystemProperties(prop, GROUP_PREFIXES);

        for (String key : prop.stringPropertyNames()) {
            String loc = prop.getLocation(key);
            if (startsWithIgnoreCase(key, "camel.vault.")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(12);
                validateOptionAndValue(key, option, value);
                vaultProperties.put(loc, optionKey(option), value);
            }
        }

        if (!vaultProperties.isEmpty() || mainConfigurationProperties.hasVaultConfiguration()) {
            LOG.debug("Auto-configuring Vault from loaded properties: {}", vaultProperties.size());
            setVaultProperties(camelContext, vaultProperties, mainConfigurationProperties.isAutoConfigurationFailFast(),
                    autoConfiguredProperties);
        }
        warnNotAutoConfigured(camelContext, "camel.vault.", vaultProperties);
    }

    protected void doInitFileConfigurations(CamelContext camelContext, MainConfigurationProperties config) throws Exception {
        if (ObjectHelper.isNotEmpty(config.getFileConfigurations())) {
            for (File file : fileConfigurations(config.getFileConfigurations())) {
                Properties props = loadFileConfiguration(file);
                if (!props.isEmpty()) {
                    if (overrideProperties == null) {
                        // setup override properties on properties component
                        overrideProperties = new Properties();
                        PropertiesComponent pc = camelContext.getPropertiesComponent();
                        pc.setOverrideProperties(overrideProperties);
                    }
                    LOG.info("Loaded additional {} properties from file: {}", props.size(), file);
                    overrideProperties.putAll(props);
                }
            }
        }
    }

    /**
     * The files of the file configurations (a comma separated list of a directory with an optional file name pattern).
     */
    private static List<File> fileConfigurations(String locations) {
        List<File> answer = new ArrayList<>();
        for (String loc : locations.split(",")) {
            String path = FileUtil.onlyPath(loc);
            if (path != null) {
                String pattern = loc.length() > path.length() ? loc.substring(path.length() + 1) : null;
                LOG.debug("Discovering file configurations from directory: {} (pattern: {})", path, pattern);
                File[] files = new File(path).listFiles(f -> matches(pattern, f.getName()));
                if (files != null) {
                    answer.addAll(Arrays.asList(files));
                }
            }
        }
        return answer;
    }

    private static Properties loadFileConfiguration(File file) throws IOException {
        Properties props = new Properties();
        try (FileInputStream is = new FileInputStream(file)) {
            props.load(is);
        }
        return props;
    }

    /**
     * Configures CamelContext from the {@link MainConfigurationProperties} properties.
     */
    protected void doConfigureCamelContextFromMainConfiguration(
            CamelContext camelContext, MainConfigurationProperties config,
            OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        // a value set after the context is built (such as from a property placeholder) has no effect
        if (isTypeConverterStatisticsChangedAfterBuild("camel.main.typeConverterStatisticsEnabled",
                config.isTypeConverterStatisticsEnabled())) {
            config.setTypeConverterStatisticsEnabled(typeConverterStatisticsEnabledAtBuild);
        }

        // configure the common/default options
        DefaultConfigurationConfigurer.configure(camelContext, config);

        // org.apache.camel.spring.boot.CamelAutoConfiguration (camel-spring-boot) also calls the methods
        // on DefaultConfigurationConfigurer, but the CamelContext being configured is already
        // org.apache.camel.spring.boot.SpringBootCamelContext, which has access to Spring's ApplicationContext.
        // That's why DefaultConfigurationConfigurer.afterConfigure() can alter CamelContext using beans from
        // Spring's ApplicationContext.
        // so here, before configuring Camel Context, we can process the registry and let Main implementations
        // decide how to do it
        preProcessCamelRegistry(camelContext, config);

        // lookup and configure SPI beans
        DefaultConfigurationConfigurer.afterConfigure(camelContext);

        // now configure the various camel groups
        OrderedLocationProperties prop = (OrderedLocationProperties) camelContext.getPropertiesComponent()
                .loadProperties(name -> name.startsWith("camel."), MainHelper::optionKey);

        // load properties from ENV and JVM (override existing)
        overrideWithEnvironmentAndSystemProperties(prop, GROUP_PREFIXES);

        OrderedLocationProperties contextProperties = new OrderedLocationProperties();
        OrderedLocationProperties resilience4jProperties = new OrderedLocationProperties();
        OrderedLocationProperties faultToleranceProperties = new OrderedLocationProperties();
        OrderedLocationProperties restProperties = new OrderedLocationProperties();
        OrderedLocationProperties threadPoolProperties = new OrderedLocationProperties();
        OrderedLocationProperties healthProperties = new OrderedLocationProperties();
        OrderedLocationProperties lraProperties = new OrderedLocationProperties();
        OrderedLocationProperties clusterProperties = new OrderedLocationProperties();
        OrderedLocationProperties otelProperties = new OrderedLocationProperties();
        OrderedLocationProperties otel2Properties = new OrderedLocationProperties();
        OrderedLocationProperties mdcProperties = new OrderedLocationProperties();
        OrderedLocationProperties telemetryDevProperties = new OrderedLocationProperties();
        OrderedLocationProperties metricsProperties = new OrderedLocationProperties();
        OrderedLocationProperties routeTemplateProperties = new OrderedLocationProperties();
        OrderedLocationProperties variableProperties = new OrderedLocationProperties();
        OrderedLocationProperties beansProperties = new OrderedLocationProperties();
        OrderedLocationProperties devConsoleProperties = new OrderedLocationProperties();
        OrderedLocationProperties globalOptions = new OrderedLocationProperties();
        OrderedLocationProperties httpServerProperties = new OrderedLocationProperties();
        OrderedLocationProperties httpManagementServerProperties = new OrderedLocationProperties();
        OrderedLocationProperties sslProperties = new OrderedLocationProperties();
        OrderedLocationProperties securityProperties = new OrderedLocationProperties();
        OrderedLocationProperties debuggerProperties = new OrderedLocationProperties();
        OrderedLocationProperties tracerProperties = new OrderedLocationProperties();
        OrderedLocationProperties routeControllerProperties = new OrderedLocationProperties();
        OrderedLocationProperties errorRegistryProperties = new OrderedLocationProperties();
        OrderedLocationProperties aiObservabilityProperties = new OrderedLocationProperties();
        OrderedLocationProperties chaosProperties = new OrderedLocationProperties();
        OrderedLocationProperties sanitizerProperties = new OrderedLocationProperties();

        for (String key : prop.stringPropertyNames()) {
            String loc = prop.getLocation(key);
            if (startsWithIgnoreCase(key, "camel.context.")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(14);
                validateOptionAndValue(key, option, value);
                contextProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, "camel.resilience4j.")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(19);
                validateOptionAndValue(key, option, value);
                resilience4jProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, "camel.faulttolerance.")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(21);
                validateOptionAndValue(key, option, value);
                faultToleranceProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, "camel.rest.")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(11);
                validateOptionAndValue(key, option, value);
                restProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, "camel.threadpool.")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(17);
                validateOptionAndValue(key, option, value);
                threadPoolProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, "camel.health.")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(13);
                validateOptionAndValue(key, option, value);
                healthProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, "camel.lra.")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(10);
                validateOptionAndValue(key, option, value);
                lraProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, "camel.cluster.")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(14);
                validateOptionAndValue(key, option, value);
                clusterProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, "camel.opentelemetry2.")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(21);
                validateOptionAndValue(key, option, value);
                otel2Properties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, "camel.opentelemetry.")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(20);
                validateOptionAndValue(key, option, value);
                otelProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, "camel.telemetryDev.")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(19);
                validateOptionAndValue(key, option, value);
                telemetryDevProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, "camel.mdc.")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(10);
                validateOptionAndValue(key, option, value);
                mdcProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, "camel.metrics.")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(14);
                validateOptionAndValue(key, option, value);
                metricsProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, "camel.routeTemplate")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(19);
                validateOptionAndValue(key, option, value);
                routeTemplateProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, "camel.devConsole.")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(17);
                validateOptionAndValue(key, option, value);
                devConsoleProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, "camel.variable.")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(15);
                validateOptionAndValue(key, option, value);
                variableProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, "camel.beans.")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(12);
                validateOptionAndValue(key, option, value);
                beansProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, "camel.globalOptions.")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(20);
                validateOptionAndValue(key, option, value);
                globalOptions.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, PREFIX_SERVER)) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(13);
                validateOptionAndValue(key, option, value);
                httpServerProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, "camel.management.")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(17);
                validateOptionAndValue(key, option, value);
                httpManagementServerProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, PREFIX_SSL)) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(10);
                validateOptionAndValue(key, option, value);
                sslProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, PREFIX_JASYPT)) {
                // already configured first (see doConfigureJasypt), as the other options may have encrypted values
                continue;
            } else if (startsWithIgnoreCase(key, PREFIX_SECURITY)) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(15);
                validateOptionAndValue(key, option, value);
                securityProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, PREFIX_DEBUG)) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(12);
                validateOptionAndValue(key, option, value);
                debuggerProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, PREFIX_TRACE)) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(12);
                validateOptionAndValue(key, option, value);
                tracerProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, PREFIX_ROUTE_CONTROLLER)) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(22);
                validateOptionAndValue(key, option, value);
                routeControllerProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, PREFIX_ERROR_REGISTRY)) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(20);
                validateOptionAndValue(key, option, value);
                errorRegistryProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, PREFIX_AI_OBSERVABILITY)) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(PREFIX_AI_OBSERVABILITY.length());
                validateOptionAndValue(key, option, value);
                aiObservabilityProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, PREFIX_CHAOS)) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(PREFIX_CHAOS.length());
                validateOptionAndValue(key, option, value);
                chaosProperties.put(loc, optionKey(option), value);
            } else if (startsWithIgnoreCase(key, PREFIX_SANITIZER)) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(PREFIX_SANITIZER.length());
                validateOptionAndValue(key, option, value);
                sanitizerProperties.put(loc, optionKey(option), value);
            }
        }

        // global options first
        if (!globalOptions.isEmpty()) {
            for (var name : globalOptions.stringPropertyNames()) {
                Object value = globalOptions.getProperty(name);
                mainConfigurationProperties.addGlobalOption(name, value);
            }
        }
        // create variables first as they may be used later
        if (!variableProperties.isEmpty()) {
            LOG.debug("Auto-configuring Variables from loaded properties: {}", variableProperties.size());
            MainSupportModelConfigurer.setVariableProperties(camelContext, variableProperties, autoConfiguredProperties);
            // the variables have been set
            variableProperties.clear();
        }
        // create beans first as they may be used later
        if (!beansProperties.isEmpty()) {
            LOG.debug("Creating and binding beans to registry from loaded properties: {}", beansProperties.size());
            bindBeansToRegistry(camelContext, beansProperties, "camel.beans.",
                    mainConfigurationProperties.isAutoConfigurationFailFast(),
                    mainConfigurationProperties.isAutoConfigurationLogSummary(), true, autoConfiguredProperties);
        }
        contextOptions.clear();
        contextOptions.putAll(contextProperties);
        if (!contextProperties.isEmpty()) {
            LOG.debug("Auto-configuring CamelContext from loaded properties: {}", contextProperties.size());
            setPropertiesOnTarget(camelContext, camelContext, contextProperties, "camel.context.",
                    mainConfigurationProperties.isAutoConfigurationFailFast(), true, autoConfiguredProperties);
            setPropertiesOnTarget(camelContext, camelContext.getCamelContextExtension(), contextProperties,
                    "camel.context.",
                    mainConfigurationProperties.isAutoConfigurationFailFast(), true, autoConfiguredProperties);
            if (isTypeConverterStatisticsChangedAfterBuild("camel.context.typeConverterStatisticsEnabled",
                    camelContext.isTypeConverterStatisticsEnabled())) {
                camelContext.setTypeConverterStatisticsEnabled(typeConverterStatisticsEnabledAtBuild);
            }
        }
        if (!restProperties.isEmpty() || mainConfigurationProperties.hasRestConfiguration()) {
            RestConfigurationProperties rest = mainConfigurationProperties.rest();
            LOG.debug("Auto-configuring Rest DSL from loaded properties: {}", restProperties.size());
            setPropertiesOnTarget(camelContext, rest, restProperties, "camel.rest.",
                    mainConfigurationProperties.isAutoConfigurationFailFast(), true, autoConfiguredProperties);
            camelContext.setRestConfiguration(rest);
        }
        // SSL must be configured before HTTP servers, so global SSL context is available
        if (!sslProperties.isEmpty() || mainConfigurationProperties.hasSslConfiguration()) {
            LOG.debug("Auto-configuring SSL from loaded properties: {}", sslProperties.size());
            setSslProperties(camelContext, sslProperties,
                    mainConfigurationProperties.isAutoConfigurationFailFast(),
                    autoConfiguredProperties);
        }
        if (!httpServerProperties.isEmpty() || mainConfigurationProperties.hasHttpServerConfiguration()) {
            LOG.debug("Auto-configuring HTTP Server from loaded properties: {}", httpServerProperties.size());
            setHttpServerProperties(camelContext, httpServerProperties,
                    mainConfigurationProperties.isAutoConfigurationFailFast(),
                    autoConfiguredProperties);
        }
        if (!httpManagementServerProperties.isEmpty() || mainConfigurationProperties.hasHttpManagementServerConfiguration()) {
            LOG.debug("Auto-configuring HTTP Management Server from loaded properties: {}",
                    httpManagementServerProperties.size());
            setHttpManagementServerProperties(camelContext, httpManagementServerProperties,
                    mainConfigurationProperties.isAutoConfigurationFailFast(),
                    autoConfiguredProperties);
        }
        if (!threadPoolProperties.isEmpty() || mainConfigurationProperties.hasThreadPoolConfiguration()) {
            LOG.debug("Auto-configuring Thread Pool from loaded properties: {}", threadPoolProperties.size());
            MainSupportModelConfigurer.setThreadPoolProperties(camelContext, mainConfigurationProperties, threadPoolProperties,
                    autoConfiguredProperties);
        }
        // need to let camel-main setup health-check using its convention over configuration
        boolean hc = mainConfigurationProperties.health().getEnabled() != null; // health-check is enabled by default
        if (hc || !healthProperties.isEmpty() || mainConfigurationProperties.hasHealthCheckConfiguration()) {
            LOG.debug("Auto-configuring HealthCheck from loaded properties: {}", healthProperties.size());
            setHealthCheckProperties(camelContext, healthProperties,
                    autoConfiguredProperties);
        }
        if (!routeTemplateProperties.isEmpty()) {
            LOG.debug("Auto-configuring Route templates from loaded properties: {}", routeTemplateProperties.size());
            setRouteTemplateProperties(camelContext, routeTemplateProperties,
                    autoConfiguredProperties);
        }
        if (!lraProperties.isEmpty() || mainConfigurationProperties.hasLraConfiguration()) {
            LOG.debug("Auto-configuring Saga LRA from loaded properties: {}", lraProperties.size());
            setLraCheckProperties(camelContext, lraProperties, mainConfigurationProperties.isAutoConfigurationFailFast(),
                    autoConfiguredProperties);
        }
        if (!clusterProperties.isEmpty()) {
            LOG.debug("Auto-configuring Cluster Service from loaded properties: {}", clusterProperties.size());
            setClusterServiceProperties(camelContext, clusterProperties,
                    mainConfigurationProperties.isAutoConfigurationFailFast(),
                    autoConfiguredProperties);
        }
        // only one tracing service is used (the first that is enabled)
        boolean tracing = false;
        if (!otelProperties.isEmpty() || mainConfigurationProperties.hasOtelConfiguration()) {
            LOG.debug("Auto-configuring OpenTelemetry from loaded properties: {}", otelProperties.size());
            tracing = setOtelProperties(camelContext, otelProperties,
                    mainConfigurationProperties.isAutoConfigurationFailFast(),
                    autoConfiguredProperties);
        }
        if (!tracing && (!otel2Properties.isEmpty() || mainConfigurationProperties.hasOtel2Configuration())) {
            LOG.debug("Auto-configuring OpenTelemetry 2 from loaded properties: {}", otel2Properties.size());
            tracing = setOtel2Properties(camelContext, otel2Properties,
                    mainConfigurationProperties.isAutoConfigurationFailFast(),
                    autoConfiguredProperties);
        }
        // Attempt to fallback to Telemetry simple only if no other tracing service is found
        if (!tracing && (!telemetryDevProperties.isEmpty() || mainConfigurationProperties.hasTelemetryDevConfiguration())) {
            LOG.debug("Auto-configuring TelemetryDev from loaded properties: {}", telemetryDevProperties.size());
            setTelemetryDevProperties(camelContext, telemetryDevProperties,
                    mainConfigurationProperties.isAutoConfigurationFailFast(),
                    autoConfiguredProperties);
        }
        if (!metricsProperties.isEmpty() || mainConfigurationProperties.hasMetricsConfiguration()) {
            LOG.debug("Auto-configuring Micrometer metrics from loaded properties: {}", metricsProperties.size());
            setMetricsProperties(camelContext, metricsProperties, mainConfigurationProperties.isAutoConfigurationFailFast(),
                    autoConfiguredProperties);
        }
        if (!mdcProperties.isEmpty() || mainConfigurationProperties.hasMdcConfiguration()) {
            LOG.debug("Auto-configuring MDC from loaded properties: {}", mdcProperties.size());
            setMdcProperties(camelContext, mdcProperties, mainConfigurationProperties.isAutoConfigurationFailFast(),
                    autoConfiguredProperties);
        }
        if (!devConsoleProperties.isEmpty()) {
            LOG.debug("Auto-configuring Dev Console from loaded properties: {}", devConsoleProperties.size());
            setDevConsoleProperties(camelContext, devConsoleProperties,
                    mainConfigurationProperties.isAutoConfigurationFailFast(),
                    autoConfiguredProperties);
        }
        if (!securityProperties.isEmpty() || mainConfigurationProperties.hasSecurityConfiguration()) {
            LOG.debug("Auto-configuring Security from loaded properties: {}", securityProperties.size());
            setSecurityProperties(camelContext, securityProperties,
                    mainConfigurationProperties.isAutoConfigurationFailFast(),
                    autoConfiguredProperties);
        }
        if (!debuggerProperties.isEmpty() || mainConfigurationProperties.hasDebuggerConfiguration()) {
            LOG.debug("Auto-configuring Debugger from loaded properties: {}", debuggerProperties.size());
            setDebuggerProperties(camelContext, debuggerProperties,
                    mainConfigurationProperties.isAutoConfigurationFailFast(),
                    autoConfiguredProperties);
        }
        if (!tracerProperties.isEmpty() || mainConfigurationProperties.hasTracerConfiguration()) {
            LOG.debug("Auto-configuring Tracer from loaded properties: {}", tracerProperties.size());
            setTracerProperties(camelContext, tracerProperties,
                    mainConfigurationProperties.isAutoConfigurationFailFast(),
                    autoConfiguredProperties);
        }
        if (!routeControllerProperties.isEmpty() || mainConfigurationProperties.hasRouteControllerConfiguration()) {
            LOG.debug("Auto-configuring Route Controller from loaded properties: {}", routeControllerProperties.size());
            setRouteControllerProperties(camelContext, routeControllerProperties,
                    mainConfigurationProperties.isAutoConfigurationFailFast(),
                    autoConfiguredProperties);
        }
        if (!errorRegistryProperties.isEmpty() || mainConfigurationProperties.hasErrorRegistryConfiguration()) {
            LOG.debug("Auto-configuring Error Registry from loaded properties: {}", errorRegistryProperties.size());
            setErrorRegistryProperties(camelContext, errorRegistryProperties,
                    mainConfigurationProperties.isAutoConfigurationFailFast(),
                    autoConfiguredProperties);
        }
        if (!aiObservabilityProperties.isEmpty() || mainConfigurationProperties.hasAiObservabilityConfiguration()) {
            LOG.debug("Auto-configuring GenAI observability from loaded properties: {}", aiObservabilityProperties.size());
            setAiObservabilityProperties(camelContext, aiObservabilityProperties,
                    mainConfigurationProperties.isAutoConfigurationFailFast(),
                    autoConfiguredProperties);
        }
        if (!chaosProperties.isEmpty() || mainConfigurationProperties.hasChaosConfiguration()) {
            LOG.debug("Auto-configuring Chaos from loaded properties: {}", chaosProperties.size());
            setChaosProperties(camelContext, chaosProperties,
                    mainConfigurationProperties.isAutoConfigurationFailFast(),
                    autoConfiguredProperties);
        }
        if (!sanitizerProperties.isEmpty() || mainConfigurationProperties.hasSanitizerConfiguration()) {
            LOG.debug("Auto-configuring Sanitizer from loaded properties: {}", sanitizerProperties.size());
            setSanitizerProperties(camelContext, sanitizerProperties,
                    mainConfigurationProperties.isAutoConfigurationFailFast(),
                    autoConfiguredProperties);
        }

        // configure which requires access to the model
        MainSupportModelConfigurer.configureModelCamelContext(camelContext, mainConfigurationProperties,
                autoConfiguredProperties, resilience4jProperties, faultToleranceProperties);

        // log which options was not set
        warnNotAutoConfigured(camelContext, "camel.variable.", variableProperties);
        warnNotAutoConfigured(camelContext, "camel.beans.", beansProperties);
        warnNotAutoConfigured(camelContext, "camel.context.", contextProperties);
        warnNotAutoConfigured(camelContext, "camel.resilience4j.", resilience4jProperties);
        warnNotAutoConfigured(camelContext, "camel.faulttolerance.", faultToleranceProperties);
        warnNotAutoConfigured(camelContext, "camel.rest.", restProperties);
        warnNotAutoConfigured(camelContext, "camel.threadpool.", threadPoolProperties);
        warnNotAutoConfigured(camelContext, "camel.health.", healthProperties);
        warnNotAutoConfigured(camelContext, "camel.security.", securityProperties);
        warnNotAutoConfigured(camelContext, "camel.ssl.", sslProperties);
        warnNotAutoConfigured(camelContext, "camel.debug.", debuggerProperties);
        warnNotAutoConfigured(camelContext, "camel.routeController.", routeControllerProperties);
        warnNotAutoConfigured(camelContext, "camel.errorRegistry.", errorRegistryProperties);
        warnNotAutoConfigured(camelContext, "camel.aiObservability.", aiObservabilityProperties);
        warnNotAutoConfigured(camelContext, PREFIX_CHAOS, chaosProperties);
        warnNotAutoConfigured(camelContext, PREFIX_SANITIZER, sanitizerProperties);
        warnNotAutoConfigured(camelContext, "camel.devConsole.", devConsoleProperties);
        warnNotAutoConfigured(camelContext, "camel.routetemplate.", routeTemplateProperties);
        warnNotAutoConfigured(camelContext, "camel.lra.", lraProperties);
        warnNotAutoConfigured(camelContext, "camel.opentelemetry.", otelProperties);
        warnNotAutoConfigured(camelContext, "camel.opentelemetry2.", otel2Properties);
        warnNotAutoConfigured(camelContext, "camel.telemetryDev.", telemetryDevProperties);
        warnNotAutoConfigured(camelContext, "camel.server.", httpServerProperties);
        warnNotAutoConfigured(camelContext, "camel.management.", httpManagementServerProperties);
        warnNotAutoConfigured(camelContext, "camel.mdc.", mdcProperties);
        warnNotAutoConfigured(camelContext, "camel.metrics.", metricsProperties);
        warnNotAutoConfigured(camelContext, "camel.trace.", tracerProperties);

        // and call after all properties are set
        DefaultConfigurationConfigurer.afterPropertiesSet(camelContext);
    }

    /**
     * Main implementation may do some additional configuration of the {@link Registry} before it's used to
     * (re)configure Camel context.
     */
    protected void preProcessCamelRegistry(CamelContext camelContext, MainConfigurationProperties config) {
    }

    /**
     * Main implementation may do some additional configuration of the {@link Registry} after loading the routes, but
     * before the routes are started.
     */
    protected void postProcessCamelRegistry(CamelContext camelContext, MainConfigurationProperties config) {
    }

    private void setRouteTemplateProperties(
            CamelContext camelContext, OrderedLocationProperties routeTemplateProperties,
            OrderedLocationProperties autoConfiguredProperties) {

        // store the route template parameters as a source and register it on the camel context
        PropertiesRouteTemplateParametersSource source = new PropertiesRouteTemplateParametersSource();
        for (Map.Entry<Object, Object> entry : routeTemplateProperties.entrySet()) {
            String key = entry.getKey().toString();
            String id = StringHelper.between(key, "[", "]");
            String name = StringHelper.after(key, "].");
            if (id == null || name == null) {
                throw new IllegalArgumentException(
                        "Invalid route template property: camel.routeTemplate" + key
                                                   + " (must be camel.routeTemplate[id].name=value)");
            }
            source.addParameter(id, name, entry.getValue());
        }
        camelContext.getRegistry().bind("CamelMainRouteTemplateParametersSource", RouteTemplateParameterSource.class, source);

        // lets sort by keys
        Map<String, Object> sorted = new TreeMap<>(routeTemplateProperties.asMap());
        sorted.forEach((k, v) -> {
            String loc = routeTemplateProperties.getLocation(k);
            autoConfiguredProperties.put(loc, "camel.routeTemplate" + k, v.toString());
        });
        routeTemplateProperties.clear();
    }

    private void setHealthCheckProperties(
            CamelContext camelContext, OrderedLocationProperties healthCheckProperties,
            OrderedLocationProperties autoConfiguredProperties) {

        HealthConfigurationProperties health = mainConfigurationProperties.health();

        setPropertiesOnTarget(camelContext, health, healthCheckProperties, "camel.health.",
                mainConfigurationProperties.isAutoConfigurationFailFast(), true, autoConfiguredProperties);

        // auto-detect camel-health on classpath
        HealthCheckRegistry hcr = camelContext.getCamelContextExtension().getContextPlugin(HealthCheckRegistry.class);
        if (health.getEnabled() != null && !health.getEnabled()) {
            // health-check is disabled
            if (hcr != null) {
                hcr.setEnabled(false);
            }
            return;
        }

        if (hcr == null) {
            if (health.getEnabled() != null && health.getEnabled()) {
                LOG.warn("Cannot find HealthCheckRegistry from classpath. Add camel-health to classpath.");
            }
            return;
        }

        if (health.getEnabled() != null) {
            hcr.setEnabled(health.getEnabled());
        }
        if (health.getExcludePattern() != null) {
            hcr.setExcludePattern(health.getExcludePattern());
        }
        if (health.getExposureLevel() != null) {
            hcr.setExposureLevel(health.getExposureLevel());
        }
        if (health.getInitialState() != null) {
            hcr.setInitialState(camelContext.getTypeConverter().convertTo(HealthCheck.State.class, health.getInitialState()));
        }

        // context is enabled by default
        if (hcr.isEnabled()) {
            HealthCheck hc = (HealthCheck) hcr.resolveById("context");
            if (hc != null) {
                hcr.register(hc);
            }
        }
        // routes are enabled by default
        if (hcr.isEnabled()) {
            HealthCheckRepository hc = hcr.getRepository("routes").orElse((HealthCheckRepository) hcr.resolveById("routes"));
            if (hc != null) {
                if (health.getRoutesEnabled() != null) {
                    hc.setEnabled(health.getRoutesEnabled());
                }
                hcr.register(hc);
            }
        }
        // producers are disabled by default
        if (hcr.isEnabled()) {
            HealthCheckRepository hc
                    = hcr.getRepository("producers").orElse((HealthCheckRepository) hcr.resolveById("producers"));
            if (hc != null) {
                if (health.getProducersEnabled() == null) {
                    hc.setEnabled(false); // disabled by default
                } else {
                    hc.setEnabled(health.getProducersEnabled());
                }
                hcr.register(hc);
            }
        }
        // consumers are enabled by default
        if (hcr.isEnabled()) {
            HealthCheckRepository hc
                    = hcr.getRepository("consumers").orElse((HealthCheckRepository) hcr.resolveById("consumers"));
            if (hc != null) {
                if (health.getConsumersEnabled() != null) {
                    hc.setEnabled(health.getConsumersEnabled());
                }
                hcr.register(hc);
            }
        }
        // registry are enabled by default
        if (hcr.isEnabled()) {
            HealthCheckRepository hc
                    = hcr.getRepository("registry").orElse((HealthCheckRepository) hcr.resolveById("registry"));
            if (hc != null) {
                if (health.getRegistryEnabled() != null) {
                    hc.setEnabled(health.getRegistryEnabled());
                }
                hcr.register(hc);
            }
        }
    }

    private static void warnNotAutoConfigured(
            CamelContext camelContext, String prefix, OrderedLocationProperties properties) {
        properties.forEach(
                (k, v) -> LOG.warn("Property not auto-configured: {}{}={}", prefix, k, maskValue(camelContext, k, v)));
    }

    private static Object maskValue(CamelContext camelContext, Object key, Object value) {
        // the values of sensitive options are masked
        return MainHelper.containsSensitive(camelContext, key.toString(), value) ? "xxxxxx" : value;
    }

    /**
     * Adds the options configured using the Java API (the options that are not the default value), which are not
     * already configured as properties (properties take precedence).
     */
    private static void addJavaApiOptions(
            CamelContext camelContext, Object config, Object defaults, OrderedLocationProperties properties) {
        BeanIntrospection bi = PluginHelper.getBeanIntrospection(camelContext);
        Map<String, Object> values = new LinkedHashMap<>();
        bi.getProperties(config, values, null, false);
        Map<String, Object> defaultValues = new LinkedHashMap<>();
        bi.getProperties(defaults, defaultValues, null, false);
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            String key = optionKey(entry.getKey());
            Object value = entry.getValue();
            if (!"enabled".equals(key) && value != null && !Objects.equals(value, defaultValues.get(entry.getKey()))
                    && !properties.containsKey(key)) {
                properties.put("JavaAPI", key, value);
            }
        }
    }

    private boolean setLraCheckProperties(
            CamelContext camelContext, OrderedLocationProperties lraProperties,
            boolean failIfNotSet, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        String loc = lraProperties.getLocation("enabled");
        Object obj = lraProperties.remove("enabled");
        if (ObjectHelper.isNotEmpty(obj)) {
            autoConfiguredProperties.put(loc, "camel.lra.enabled", obj.toString());
        }
        // the options may also be configured using the Java API
        LraConfigurationProperties config
                = mainConfigurationProperties.hasLraConfiguration() ? mainConfigurationProperties.lra() : null;
        boolean enabled;
        if (obj != null) {
            enabled = CamelContextHelper.parseBoolean(camelContext, obj.toString());
        } else if (config != null && lraProperties.isEmpty()) {
            enabled = config.isEnabled();
        } else {
            enabled = true;
        }
        if (enabled) {
            if (config != null) {
                addJavaApiOptions(camelContext, config, new LraConfigurationProperties(null), lraProperties);
            }
            CamelSagaService css = resolveLraSagaService(camelContext);
            setPropertiesOnTarget(camelContext, css, lraProperties, "camel.lra.", failIfNotSet, true, autoConfiguredProperties);
            // add as service so saga can be active
            camelContext.addService(css, true, true);
        }
        if (!enabled) {
            // the service is disabled so its options are not used
            lraProperties.clear();
        }
        return enabled;
    }

    private void setClusterServiceProperties(
            CamelContext camelContext, OrderedLocationProperties clusterProperties,
            boolean failIfNotSet, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        // group properties by cluster type (first dot-delimited segment)
        // e.g., "file.root" -> type="file", option="root"
        Map<String, OrderedLocationProperties> byType = new LinkedHashMap<>();
        for (String key : clusterProperties.stringPropertyNames()) {
            String loc = clusterProperties.getLocation(key);
            String value = clusterProperties.getProperty(key);
            int dot = key.indexOf('.');
            if (dot > 0) {
                // the keys have been turned into camel case, but the type is a name with dashes (jgroups-raft)
                String type = StringHelper.camelCaseToDash(key.substring(0, dot));
                String option = key.substring(dot + 1);
                byType.computeIfAbsent(type, k -> new OrderedLocationProperties())
                        .put(loc, optionKey(option), value);
            }
        }

        for (Map.Entry<String, OrderedLocationProperties> entry : byType.entrySet()) {
            String type = entry.getKey();
            OrderedLocationProperties typeProperties = entry.getValue();

            String enabledLoc = typeProperties.getLocation("enabled");
            Object enabledObj = typeProperties.remove("enabled");
            if (ObjectHelper.isNotEmpty(enabledObj)) {
                autoConfiguredProperties.put(enabledLoc, "camel.cluster." + type + ".enabled", enabledObj.toString());
            }
            boolean enabled = enabledObj != null ? CamelContextHelper.parseBoolean(camelContext, enabledObj.toString()) : true;
            if (enabled) {
                CamelClusterService css = resolveClusterService(camelContext, type);
                setPropertiesOnTarget(camelContext, css, typeProperties, "camel.cluster." + type + ".", failIfNotSet, true,
                        autoConfiguredProperties);
                camelContext.addService(css, true, true);
            }
        }
    }

    private static CamelClusterService resolveClusterService(CamelContext camelContext, String type) throws Exception {
        String factoryKey = "cluster-service-" + type;
        return ResolverHelper.resolveMandatoryBootstrapService(
                camelContext, factoryKey, CamelClusterService.class, "camel-" + type);
    }

    private boolean setOtelProperties(
            CamelContext camelContext, OrderedLocationProperties otelProperties,
            boolean failIfNotSet, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        String loc = otelProperties.getLocation("enabled");
        Object obj = otelProperties.remove("enabled");
        if (ObjectHelper.isNotEmpty(obj)) {
            autoConfiguredProperties.put(loc, "camel.opentelemetry.enabled", obj.toString());
        }
        // the options may also be configured using the Java API
        OtelConfigurationProperties config
                = mainConfigurationProperties.hasOtelConfiguration() ? mainConfigurationProperties.otel() : null;
        boolean enabled;
        if (obj != null) {
            enabled = CamelContextHelper.parseBoolean(camelContext, obj.toString());
        } else if (config != null && otelProperties.isEmpty()) {
            enabled = config.isEnabled();
        } else {
            enabled = true;
        }
        if (enabled) {
            if (config != null) {
                addJavaApiOptions(camelContext, config, new OtelConfigurationProperties(null), otelProperties);
            }
            CamelTracingService otel = resolveOtelService(camelContext);
            setPropertiesOnTarget(camelContext, otel, otelProperties, "camel.opentelemetry.", failIfNotSet, true,
                    autoConfiguredProperties);
            if (camelContext.hasService(CamelTracingService.class) == null) {
                // add as service so tracing can be active
                camelContext.addService(otel, true, true);
            }
        }
        if (!enabled) {
            // the service is disabled so its options are not used
            otelProperties.clear();
        }
        return enabled;
    }

    private boolean setOtel2Properties(
            CamelContext camelContext, OrderedLocationProperties otel2Properties,
            boolean failIfNotSet, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        String loc = otel2Properties.getLocation("enabled");
        Object obj = otel2Properties.remove("enabled");
        if (ObjectHelper.isNotEmpty(obj)) {
            autoConfiguredProperties.put(loc, "camel.opentelemetry2.enabled", obj.toString());
        }
        // the deprecated options are not options of the tracer, so they are left out (setting them would fail)
        for (Object key : List.copyOf(otel2Properties.keySet())) {
            if ("instrumentationName".equalsIgnoreCase(key.toString()) || "encoding".equalsIgnoreCase(key.toString())) {
                LOG.warn("Property camel.opentelemetry2.{} is deprecated and not used: it is ignored", key);
                otel2Properties.remove(key);
            }
        }
        boolean enabled = obj != null ? CamelContextHelper.parseBoolean(camelContext, obj.toString()) : true;
        if (enabled) {
            CamelTracingService otel = resolveOtel2Service(camelContext);
            setPropertiesOnTarget(camelContext, otel, otel2Properties, "camel.opentelemetry2.", failIfNotSet, true,
                    autoConfiguredProperties);
            if (camelContext.hasService(CamelTracingService.class) == null) {
                // add as service so tracing can be active
                camelContext.addService(otel, true, true);
            }
        }
        if (!enabled) {
            // the service is disabled so its options are not used
            otel2Properties.clear();
        }
        return enabled;
    }

    private boolean setMdcProperties(
            CamelContext camelContext, OrderedLocationProperties mdcProperties,
            boolean failIfNotSet, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        String loc = mdcProperties.getLocation("enabled");
        Object obj = mdcProperties.remove("enabled");
        if (ObjectHelper.isNotEmpty(obj)) {
            autoConfiguredProperties.put(loc, "camel.mdc.enabled", obj.toString());
        }
        // the options may also be configured using the Java API
        MdcConfigurationProperties config
                = mainConfigurationProperties.hasMdcConfiguration() ? mainConfigurationProperties.mdc() : null;
        boolean enabled;
        if (obj != null) {
            enabled = CamelContextHelper.parseBoolean(camelContext, obj.toString());
        } else if (config != null && mdcProperties.isEmpty()) {
            enabled = config.isEnabled();
        } else {
            enabled = true;
        }
        if (enabled) {
            if (config != null) {
                addJavaApiOptions(camelContext, config, new MdcConfigurationProperties(null), mdcProperties);
            }
            CamelMDCService mdc = resolveMDCService(camelContext);
            setPropertiesOnTarget(camelContext, mdc, mdcProperties, "camel.mdc.", failIfNotSet, true,
                    autoConfiguredProperties);
            if (camelContext.hasService(CamelMDCService.class) == null) {
                // add as service so tracing can be active
                camelContext.addService(mdc, true, true);
            }
        }
        if (!enabled) {
            // the service is disabled so its options are not used
            mdcProperties.clear();
        }
        return enabled;
    }

    private boolean setTelemetryDevProperties(
            CamelContext camelContext, OrderedLocationProperties telemetryDevProperties,
            boolean failIfNotSet, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        String loc = telemetryDevProperties.getLocation("enabled");
        Object obj = telemetryDevProperties.remove("enabled");
        if (ObjectHelper.isNotEmpty(obj)) {
            autoConfiguredProperties.put(loc, "camel.telemetryDev.enabled", obj.toString());
        }
        boolean enabled = obj != null ? CamelContextHelper.parseBoolean(camelContext, obj.toString()) : true;
        if (enabled) {
            CamelTracingService telemetryDev = resolveTelemetryDevService(camelContext);
            setPropertiesOnTarget(camelContext, telemetryDev, telemetryDevProperties, "camel.telemetryDev.",
                    failIfNotSet, true,
                    autoConfiguredProperties);
            if (camelContext.hasService(CamelTracingService.class) == null) {
                // add as service so tracing can be active
                camelContext.addService(telemetryDev, true, true);
            }
        }
        if (!enabled) {
            // the service is disabled so its options are not used
            telemetryDevProperties.clear();
        }
        return enabled;
    }

    private boolean setMetricsProperties(
            CamelContext camelContext, OrderedLocationProperties metricsProperties,
            boolean failIfNotSet, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        String loc = metricsProperties.getLocation("enabled");
        Object obj = metricsProperties.remove("enabled");
        if (ObjectHelper.isNotEmpty(obj)) {
            autoConfiguredProperties.put(loc, "camel.metrics.enabled", obj.toString());
        }
        // the options may also be configured using the Java API
        MetricsConfigurationProperties config
                = mainConfigurationProperties.hasMetricsConfiguration() ? mainConfigurationProperties.metrics() : null;
        boolean enabled;
        if (obj != null) {
            enabled = CamelContextHelper.parseBoolean(camelContext, obj.toString());
        } else if (config != null && metricsProperties.isEmpty()) {
            enabled = config.isEnabled();
        } else {
            enabled = true;
        }
        if (enabled) {
            if (config != null) {
                addJavaApiOptions(camelContext, config, new MetricsConfigurationProperties(null), metricsProperties);
            }
            CamelMetricsService micrometer = resolveMicrometerService(camelContext);
            setPropertiesOnTarget(camelContext, micrometer, metricsProperties, "camel.metrics.", failIfNotSet, true,
                    autoConfiguredProperties);
            if (camelContext.hasService(CamelMetricsService.class) == null) {
                // add as service so micrometer can be active
                camelContext.addService(micrometer, true, true);
            }
        }
        if (!enabled) {
            // the service is disabled so its options are not used
            metricsProperties.clear();
        }
        return enabled;
    }

    private void setDevConsoleProperties(
            CamelContext camelContext, OrderedLocationProperties properties,
            boolean failIfNotSet, OrderedLocationProperties autoConfiguredProperties) {

        // make defensive copy as we mutate the map
        Set<String> keys = new LinkedHashSet<>(properties.asMap().keySet());
        // set properties per console
        for (String key : keys) {
            String name = StringHelper.before(key, ".");
            DevConsole console
                    = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class).resolveById(name);
            if (console == null) {
                throw new IllegalArgumentException(
                        "Cannot resolve DevConsole with id: " + name);
            }
            // configure all the properties on the console at once (to ensure they are configured in right order)
            OrderedLocationProperties config = MainHelper.extractProperties(properties, name + ".");
            setPropertiesOnTarget(camelContext, console, config, "camel.devConsole." + name + ".", failIfNotSet, true,
                    autoConfiguredProperties);
        }
    }

    private void setHttpServerProperties(
            CamelContext camelContext, OrderedLocationProperties properties,
            boolean failIfNotSet, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        HttpServerConfigurationProperties server = mainConfigurationProperties.httpServer();

        // whether useGlobalSslContextParameters is explicit configured (must check before the properties are bound
        // as binding removes them)
        boolean explicitGlobalSsl = properties.stringPropertyNames().stream()
                .anyMatch(k -> k.equalsIgnoreCase("useGlobalSslContextParameters"));
        setPropertiesOnTarget(camelContext, server, properties, PREFIX_SERVER,
                mainConfigurationProperties.isAutoConfigurationFailFast(), true, autoConfiguredProperties);

        if (!server.isEnabled()) {
            // http server is disabled; the mcp server (if enabled) is still set up so it can
            // fail-fast with an actionable message about the missing http server
            setupMcpServer(camelContext, server);
            return;
        }

        // when global SSL is enabled, automatically use it for the HTTP server
        // (unless the user has explicitly configured useGlobalSslContextParameters)
        if (!server.isUseGlobalSslContextParameters()
                && camelContext.getSSLContextParameters() != null
                && !explicitGlobalSsl) {
            server.setUseGlobalSslContextParameters(true);
        }

        // auto-detect camel-platform-http-main on classpath
        MainHttpServerFactory sf = resolveMainHttpServerFactory(camelContext);
        // create http server as a service managed by camel context
        Service http = sf.newHttpServer(camelContext, server);
        // force eager starting as embedded http server is used for
        // container platform to check readiness and need to be started eager
        camelContext.addService(http, true, true);

        // the mcp server serves through the http server, so it is set up (and started) after it
        setupMcpServer(camelContext, server);
    }

    private void setupMcpServer(CamelContext camelContext, HttpServerConfigurationProperties server) throws Exception {
        if (!server.isMcpEnabled()) {
            return;
        }
        // auto-detect camel-mcp-server on classpath
        McpServerFactory factory = resolveMcpServerFactory(camelContext);
        Service mcp = factory.newMcpServer(camelContext, server);
        // force eager starting so the mcp endpoint is served as soon as the http server is up
        camelContext.addService(mcp, true, true);
    }

    private void setHttpManagementServerProperties(
            CamelContext camelContext, OrderedLocationProperties properties,
            boolean failIfNotSet, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        HttpManagementServerConfigurationProperties server = mainConfigurationProperties.httpManagementServer();

        // whether useGlobalSslContextParameters is explicit configured (must check before the properties are bound
        // as binding removes them)
        boolean explicitGlobalSsl = properties.stringPropertyNames().stream()
                .anyMatch(k -> k.equalsIgnoreCase("useGlobalSslContextParameters"));
        setPropertiesOnTarget(camelContext, server, properties, "camel.management.",
                mainConfigurationProperties.isAutoConfigurationFailFast(), true, autoConfiguredProperties);

        if (!server.isEnabled()) {
            // http management server is disabled
            return;
        }

        // when global SSL is enabled, automatically use it for the HTTP management server
        // (unless the user has explicitly configured useGlobalSslContextParameters)
        if (!server.isUseGlobalSslContextParameters()
                && camelContext.getSSLContextParameters() != null
                && !explicitGlobalSsl) {
            server.setUseGlobalSslContextParameters(true);
        }

        // auto-detect camel-platform-http-main on classpath
        MainHttpServerFactory sf = resolveMainHttpServerFactory(camelContext);
        // create http management server as a service managed by camel context
        Service http = sf.newHttpManagementServer(camelContext, server);
        // force eager starting as embedded http management server is used for
        // container platform to check readiness and need to be started eager
        camelContext.addService(http, true, true);
    }

    private void setVaultProperties(
            CamelContext camelContext, OrderedLocationProperties properties,
            boolean failIfNotSet, OrderedLocationProperties autoConfiguredProperties) {

        if (mainConfigurationProperties.hasVaultConfiguration()) {
            camelContext.setVaultConfiguration(mainConfigurationProperties.vault());
        }
        VaultConfiguration root = camelContext.getVaultConfiguration();

        // make defensive copy as we mutate the map
        Set<String> keys = new LinkedHashSet<>(properties.asMap().keySet());
        // set properties per different vault component
        for (String key : keys) {
            String name = StringHelper.before(key, ".");
            // each vault is configured on the vault configuration of the camel context
            VaultConfiguration target = root;
            if ("aws".equalsIgnoreCase(name)) {
                target = root.aws();
            }
            if ("gcp".equalsIgnoreCase(name)) {
                target = root.gcp();
            }
            if ("azure".equalsIgnoreCase(name)) {
                target = root.azure();
            }
            if ("hashicorp".equalsIgnoreCase(name)) {
                target = root.hashicorp();
            }
            if ("kubernetes".equalsIgnoreCase(name)) {
                target = root.kubernetes();
            }
            if ("kubernetescm".equalsIgnoreCase(name)) {
                target = root.kubernetesConfigmaps();
            }
            if ("springConfig".equalsIgnoreCase(name)) {
                target = root.springConfig();
            }
            if ("ibm".equalsIgnoreCase(name)) {
                target = root.ibmSecretsManager();
            }
            if ("cyberark".equalsIgnoreCase(name)) {
                target = root.cyberark();
            }
            if ("sql".equalsIgnoreCase(name)) {
                target = root.sql();
            }
            // configure all the properties on the vault at once (to ensure they are configured in right order)
            OrderedLocationProperties config = MainHelper.extractProperties(properties, name + ".");
            setPropertiesOnTarget(camelContext, target, config, "camel.vault." + name + ".", failIfNotSet, true,
                    autoConfiguredProperties);
        }
    }

    private void setSecurityProperties(
            CamelContext camelContext, OrderedLocationProperties properties,
            boolean failIfNotSet, OrderedLocationProperties autoConfiguredProperties) {

        SecurityConfigurationProperties securityConfig = mainConfigurationProperties.securityConfig();
        setPropertiesOnTarget(camelContext, securityConfig, properties, PREFIX_SECURITY,
                failIfNotSet, true, autoConfiguredProperties);
    }

    private void setSslProperties(
            CamelContext camelContext, OrderedLocationProperties properties,
            boolean failIfNotSet, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        SSLConfigurationProperties sslConfig = mainConfigurationProperties.sslConfig();

        // a trust store that refers to a KeyStore bean (#bean:name) must be kept as-is (and not be converted to a String
        // when binding the properties) so the bean can be looked up when creating the trust managers
        String trustStoreBean = null;
        for (String key : properties.stringPropertyNames()) {
            String value = properties.getProperty(key);
            if (key.equalsIgnoreCase("trustStore") && value != null && value.startsWith("#bean:")) {
                autoConfiguredProperties.put(properties.getLocation(key), PREFIX_SSL + "trustStore", value);
                properties.remove(key);
                trustStoreBean = value;
            }
        }

        setPropertiesOnTarget(camelContext, sslConfig, properties, PREFIX_SSL,
                failIfNotSet, true, autoConfiguredProperties);
        if (trustStoreBean != null) {
            sslConfig.setTrustStore(trustStoreBean);
        }

        if (!sslConfig.isEnabled()) {
            return;
        }

        KeyManagersParameters kmp;
        if (sslConfig.getKeyStore() != null) {
            // use the configured keystore
            KeyStoreParameters ksp = new KeyStoreParameters();
            ksp.setCamelContext(camelContext);
            ksp.setResource(sslConfig.getKeyStore());
            ksp.setType(sslConfig.getKeyStoreType());
            ksp.setPassword(sslConfig.getKeystorePassword());
            ksp.setProvider(sslConfig.getKeyStoreProvider());

            kmp = new KeyManagersParameters();
            kmp.setCamelContext(camelContext);
            kmp.setKeyPassword(sslConfig.getKeystorePassword());
            kmp.setKeyStore(ksp);
            kmp.setAlgorithm(sslConfig.getKeyManagerAlgorithm());
            kmp.setProvider(sslConfig.getKeyManagerProvider());
        } else if (sslConfig.isSelfSigned()) {
            // generate a self-signed certificate for development use
            LOG.warn("Generating self-signed SSL certificate for development use."
                     + " Do NOT use this in production.");
            String password = "camel-self-signed"; // NOSONAR
            KeyStore ks = SelfSignedCertificateGenerator.generateKeyStore(password, sslConfig.getSelfSignedKeyType());

            KeyStoreParameters ksp = new KeyStoreParameters();
            ksp.setCamelContext(camelContext);
            ksp.setKeyStore(ks);
            ksp.setType("PKCS12");
            ksp.setPassword(password);

            kmp = new KeyManagersParameters();
            kmp.setCamelContext(camelContext);
            kmp.setKeyPassword(password);
            kmp.setKeyStore(ksp);
        } else if (sslConfig.getTrustStore() != null || sslConfig.isTrustAllCertificates()
                || sslConfig.getEndpointIdentificationAlgorithm() != null) {
            // client side only (no key store), such as trusting a private certificate authority or verifying the host
            // name of the server with the trust store of the JDK
            kmp = null;
        } else {
            LOG.warn("SSL is enabled but no keystore, truststore or endpointIdentificationAlgorithm is configured."
                     + " Set camel.ssl.keyStore or camel.ssl.selfSigned=true for development.");
            return;
        }

        final SSLContextParameters sslContextParameters = createSSLContextParameters(camelContext, sslConfig, kmp);
        camelContext.setSSLContextParameters(sslContextParameters);
    }

    private static SSLContextParameters createSSLContextParameters(
            CamelContext camelContext,
            SSLConfigurationProperties sslConfig, KeyManagersParameters kmp) {

        TrustManagersParameters tmp = null;
        if (sslConfig.isTrustAllCertificates()) {
            tmp = new TrustManagersParameters();
            tmp.setCamelContext(camelContext);
            tmp.setTrustManager(TrustAllTrustManager.INSTANCE);
            LOG.warn(
                    "Trust all certificates enabled. Using this in production can expose the application to man-in-the-middle attacks");
        } else if (sslConfig.getTrustStore() != null) {
            KeyStoreParameters tsp = new KeyStoreParameters();
            String store = sslConfig.getTrustStore();
            if (store != null && store.startsWith("#bean:")) {
                tsp.setKeyStore(CamelContextHelper.mandatoryLookup(camelContext, store.substring(6), KeyStore.class));
            } else {
                tsp.setResource(store);
            }
            tsp.setPassword(sslConfig.getTrustStorePassword());
            tmp = new TrustManagersParameters();
            tmp.setCamelContext(camelContext);
            tmp.setKeyStore(tsp);
        }

        SSLContextServerParameters scsp = new SSLContextServerParameters();
        scsp.setCamelContext(camelContext);
        scsp.setClientAuthentication(sslConfig.getClientAuthentication());

        // client parameters only when needed, so that the default context is configured as before
        SSLContextClientParameters sccp = null;
        if (sslConfig.getEndpointIdentificationAlgorithm() != null) {
            sccp = new SSLContextClientParameters();
            sccp.setCamelContext(camelContext);
            sccp.setEndpointIdentificationAlgorithm(sslConfig.getEndpointIdentificationAlgorithm());
        }

        SecureRandomParameters srp = null;
        if (sslConfig.getSecureRandomAlgorithm() != null || sslConfig.getSecureRandomProvider() != null) {
            srp = new SecureRandomParameters();
            srp.setCamelContext(camelContext);
            srp.setAlgorithm(sslConfig.getSecureRandomAlgorithm());
            srp.setProvider(sslConfig.getSecureRandomProvider());
        }

        SSLContextParameters sslContextParameters = new SSLContextParameters();
        sslContextParameters.setCamelContext(camelContext);
        sslContextParameters.setProvider(sslConfig.getProvider());
        sslContextParameters.setSecureSocketProtocol(sslConfig.getSecureSocketProtocol());
        sslContextParameters.setCertAlias(sslConfig.getCertAlias());
        if (sslConfig.getSessionTimeout() > 0) {
            sslContextParameters.setSessionTimeout("" + sslConfig.getSessionTimeout());
        }
        if (sslConfig.getCipherSuites() != null) {
            CipherSuitesParameters csp = new CipherSuitesParameters();
            for (String c : sslConfig.getCipherSuites().split(",")) {
                csp.addCipherSuite(c);
            }
            sslContextParameters.setCipherSuites(csp);
        }
        if (sslConfig.getCipherSuitesInclude() != null || sslConfig.getCipherSuitesExclude() != null) {
            FilterParameters fp = new FilterParameters();
            if (sslConfig.getCipherSuitesInclude() != null) {
                for (String c : sslConfig.getCipherSuitesInclude().split(",")) {
                    fp.addInclude(c);
                }
            }
            if (sslConfig.getCipherSuitesExclude() != null) {
                for (String c : sslConfig.getCipherSuitesExclude().split(",")) {
                    fp.addExclude(c);
                }
            }
            sslContextParameters.setCipherSuitesFilter(fp);
        }
        if (sslConfig.getNamedGroups() != null) {
            NamedGroupsParameters ngp = new NamedGroupsParameters();
            for (String g : sslConfig.getNamedGroups().split(",")) {
                ngp.addNamedGroup(g);
            }
            sslContextParameters.setNamedGroups(ngp);
        }
        if (sslConfig.getNamedGroupsInclude() != null || sslConfig.getNamedGroupsExclude() != null) {
            FilterParameters fp = new FilterParameters();
            if (sslConfig.getNamedGroupsInclude() != null) {
                for (String g : sslConfig.getNamedGroupsInclude().split(",")) {
                    fp.addInclude(g);
                }
            }
            if (sslConfig.getNamedGroupsExclude() != null) {
                for (String g : sslConfig.getNamedGroupsExclude().split(",")) {
                    fp.addExclude(g);
                }
            }
            sslContextParameters.setNamedGroupsFilter(fp);
        }
        if (sslConfig.getSignatureSchemes() != null) {
            SignatureSchemesParameters ssp = new SignatureSchemesParameters();
            for (String s : sslConfig.getSignatureSchemes().split(",")) {
                ssp.addSignatureScheme(s);
            }
            sslContextParameters.setSignatureSchemes(ssp);
        }
        if (sslConfig.getSignatureSchemesInclude() != null || sslConfig.getSignatureSchemesExclude() != null) {
            FilterParameters fp = new FilterParameters();
            if (sslConfig.getSignatureSchemesInclude() != null) {
                for (String s : sslConfig.getSignatureSchemesInclude().split(",")) {
                    fp.addInclude(s);
                }
            }
            if (sslConfig.getSignatureSchemesExclude() != null) {
                for (String s : sslConfig.getSignatureSchemesExclude().split(",")) {
                    fp.addExclude(s);
                }
            }
            sslContextParameters.setSignatureSchemesFilter(fp);
        }
        sslContextParameters.setKeyManagers(kmp);
        sslContextParameters.setTrustManagers(tmp);
        sslContextParameters.setServerParameters(scsp);
        sslContextParameters.setClientParameters(sccp);
        sslContextParameters.setSecureRandom(srp);
        return sslContextParameters;
    }

    private void setDebuggerProperties(
            CamelContext camelContext, OrderedLocationProperties properties,
            boolean failIfNotSet, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        DebuggerConfigurationProperties config = mainConfigurationProperties.debuggerConfig();
        setPropertiesOnTarget(camelContext, config, properties, PREFIX_DEBUG,
                failIfNotSet, true, autoConfiguredProperties);

        // use common logic to configure debugger
        DefaultConfigurationConfigurer.configureBacklogDebugger(camelContext, config);
    }

    private void setTracerProperties(
            CamelContext camelContext, OrderedLocationProperties properties,
            boolean failIfNotSet, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        TracerConfigurationProperties config = mainConfigurationProperties.tracerConfig();
        setPropertiesOnTarget(camelContext, config, properties, PREFIX_TRACE,
                failIfNotSet, true, autoConfiguredProperties);

        if (!config.isEnabled() && !config.isStandby()) {
            return;
        }

        // must enable source location so tracer tooling knows to map breakpoints to source code
        camelContext.setSourceLocationEnabled(true);

        // enable tracer on camel
        camelContext.setBacklogTracing(config.isEnabled());
        camelContext.setBacklogTracingStandby(config.isStandby());
        camelContext.setBacklogTracingTemplates(config.isTraceTemplates());
        camelContext.setBacklogTracingRests(config.isTraceRests());

        BacklogTracer tracer = org.apache.camel.impl.debugger.BacklogTracer.createTracer(camelContext);
        tracer.setEnabled(config.isEnabled());
        tracer.setStandby(config.isStandby());
        tracer.setBacklogSize(config.getBacklogSize());
        tracer.setRemoveOnDump(config.isRemoveOnDump());
        tracer.setBodyMaxChars(config.getBodyMaxChars());
        tracer.setBodyIncludeStreams(config.isBodyIncludeStreams());
        tracer.setBodyIncludeFiles(config.isBodyIncludeFiles());
        tracer.setIncludeExchangeProperties(config.isIncludeExchangeProperties());
        tracer.setIncludeExchangeVariables(config.isIncludeExchangeVariables());
        tracer.setIncludeAttachments(config.isIncludeAttachments());
        tracer.setIncludeException(config.isIncludeException());
        tracer.setTraceRests(config.isTraceRests());
        tracer.setTraceTemplates(config.isTraceTemplates());
        tracer.setTracePattern(config.getTracePattern());
        tracer.setTraceFilter(config.getTraceFilter());

        camelContext.getCamelContextExtension().addContextPlugin(BacklogTracer.class, tracer);
        camelContext.addService(tracer);
    }

    private void setRouteControllerProperties(
            CamelContext camelContext, OrderedLocationProperties properties,
            boolean failIfNotSet, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        RouteControllerConfigurationProperties config = mainConfigurationProperties.routeControllerConfig();
        setPropertiesOnTarget(camelContext, config, properties, PREFIX_ROUTE_CONTROLLER,
                failIfNotSet, true, autoConfiguredProperties);

        // supervising route controller
        if (config.isEnabled()) {
            SupervisingRouteController src = camelContext.getRouteController().supervising();
            if (config.getIncludeRoutes() != null) {
                src.setIncludeRoutes(config.getIncludeRoutes());
            }
            if (config.getExcludeRoutes() != null) {
                src.setExcludeRoutes(config.getExcludeRoutes());
            }
            if (config.getThreadPoolSize() > 0) {
                src.setThreadPoolSize(config.getThreadPoolSize());
            }
            if (config.getBackOffDelay() > 0) {
                src.setBackOffDelay(config.getBackOffDelay());
            }
            if (config.getInitialDelay() > 0) {
                src.setInitialDelay(config.getInitialDelay());
            }
            if (config.getBackOffMaxAttempts() > 0) {
                src.setBackOffMaxAttempts(config.getBackOffMaxAttempts());
            }
            if (config.getBackOffMaxDelay() > 0) {
                src.setBackOffMaxDelay(config.getBackOffMaxDelay());
            }
            if (config.getBackOffMaxElapsedTime() > 0) {
                src.setBackOffMaxElapsedTime(config.getBackOffMaxElapsedTime());
            }
            if (config.getBackOffMultiplier() > 0) {
                src.setBackOffMultiplier(config.getBackOffMultiplier());
            }
            src.setUnhealthyOnExhausted(config.isUnhealthyOnExhausted());
            src.setUnhealthyOnRestarting(config.isUnhealthyOnRestarting());
        }
    }

    private void setErrorRegistryProperties(
            CamelContext camelContext, OrderedLocationProperties properties,
            boolean failIfNotSet, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        ErrorRegistryConfigurationProperties config = mainConfigurationProperties.errorRegistryConfig();
        setPropertiesOnTarget(camelContext, config, properties, PREFIX_ERROR_REGISTRY,
                failIfNotSet, true, autoConfiguredProperties);

        ErrorRegistry registry = camelContext.getErrorRegistry();
        registry.setEnabled(config.isEnabled());
        registry.setMaximumEntries(config.getMaximumEntries());
        registry.setMaximumEntriesPerKind(config.getMaximumEntriesPerKind());
        registry.setTimeToLive(Duration.ofSeconds(config.getTimeToLiveSeconds()));
        registry.setBodyMaxChars(config.getBodyMaxChars());
        registry.setBodyIncludeStreams(config.isBodyIncludeStreams());
        registry.setBodyIncludeFiles(config.isBodyIncludeFiles());
        registry.setIncludeExchangeProperties(config.isIncludeExchangeProperties());
        registry.setIncludeExchangeVariables(config.isIncludeExchangeVariables());
        registry.setIncludeRouteStopping(config.isIncludeRouteStopping());
    }

    private void setAiObservabilityProperties(
            CamelContext camelContext, OrderedLocationProperties properties,
            boolean failIfNotSet, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        AiObservabilityConfigurationProperties config = mainConfigurationProperties.aiObservability();
        setPropertiesOnTarget(camelContext, config, properties, PREFIX_AI_OBSERVABILITY,
                failIfNotSet, true, autoConfiguredProperties);

        if (mainConfigurationProperties.hasAiObservabilityConfiguration() || !properties.isEmpty()) {
            // make the setting available to the components when they are in use (at runtime from any thread)
            camelContext.getPropertiesComponent().addOverrideProperty("camel.aiObservability.enabled",
                    Boolean.toString(config.isEnabled()));
            camelContext.getPropertiesComponent().addOverrideProperty("camel.aiObservability.level",
                    config.getLevel());
            camelContext.getPropertiesComponent().addOverrideProperty("camel.aiObservability.contentMaxLength",
                    Integer.toString(config.getContentMaxLength()));
            camelContext.getPropertiesComponent().addOverrideProperty("camel.aiObservability.deferToFramework",
                    Boolean.toString(config.isDeferToFramework()));
        }
    }

    private void setChaosProperties(
            CamelContext camelContext, OrderedLocationProperties properties,
            boolean failIfNotSet, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        ChaosConfigurationProperties config = mainConfigurationProperties.chaosConfig();
        setPropertiesOnTarget(camelContext, config, properties, PREFIX_CHAOS,
                failIfNotSet, true, autoConfiguredProperties);

        // camel-chaos reads its options from the properties component when the context initializes, so make the
        // options set here (also from Java) available there
        PropertiesComponent pc = camelContext.getPropertiesComponent();
        if (config.getEnabled() != null) {
            pc.addOverrideProperty(PREFIX_CHAOS + "enabled", config.getEnabled().toString());
        }
        if (config.getSeed() != null) {
            pc.addOverrideProperty(PREFIX_CHAOS + "seed", config.getSeed().toString());
        }
        if (config.getRules() != null) {
            pc.addOverrideProperty(PREFIX_CHAOS + "rules", config.getRules());
        }
        if (config.getScenario() != null) {
            pc.addOverrideProperty(PREFIX_CHAOS + "scenario", config.getScenario());
        }
        if (config.getReportFile() != null) {
            pc.addOverrideProperty(PREFIX_CHAOS + "reportFile", config.getReportFile());
        }
        if (config.getMaxDuration() != null) {
            pc.addOverrideProperty(PREFIX_CHAOS + "maxDuration", config.getMaxDuration());
        }
        pc.addOverrideProperty(PREFIX_CHAOS + "reportOnShutdown", Boolean.toString(config.isReportOnShutdown()));

        // with profile dev or enabled=true chaos would be switched on (never with profile prod), but the options (from
        // properties or Java) do nothing without camel-chaos. Its plugin is looked up by name; the JARs of
        // camel run --dep are on the classpath by now
        String profile = camelContext.getCamelContextExtension().getProfile();
        boolean on = Boolean.TRUE.equals(config.getEnabled())
                || config.getEnabled() == null && "dev".equalsIgnoreCase(profile);
        if (on && !"prod".equalsIgnoreCase(profile)
                && camelContext.getClassResolver().resolveClass(CHAOS_PLUGIN) == null) {
            LOG.warn("Chaos would be switched on ({}), but camel-chaos is not on the classpath, so the {}* options"
                     + " are ignored. Add camel-chaos (for development only) to use them.",
                    config.getEnabled() != null ? PREFIX_CHAOS + "enabled=true" : "profile dev", PREFIX_CHAOS);
        }
    }

    private void setSanitizerProperties(
            CamelContext camelContext, OrderedLocationProperties properties,
            boolean failIfNotSet, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        SanitizerConfigurationProperties config = mainConfigurationProperties.sanitizerConfig();
        setPropertiesOnTarget(camelContext, config, properties, PREFIX_SANITIZER,
                failIfNotSet, true, autoConfiguredProperties);

        // camel-sanitizer reads its options from the properties component when the context initializes, so make the
        // options set here (also from Java) available there
        PropertiesComponent pc = camelContext.getPropertiesComponent();
        if (config.getEnabled() != null) {
            pc.addOverrideProperty(PREFIX_SANITIZER + "enabled", config.getEnabled().toString());
        }
        if (config.getChecks() != null) {
            pc.addOverrideProperty(PREFIX_SANITIZER + "checks", config.getChecks());
        }
        pc.addOverrideProperty(PREFIX_SANITIZER + "stackDepth", Integer.toString(config.getStackDepth()));
        if (config.getOverlapSampling() != null) {
            pc.addOverrideProperty(PREFIX_SANITIZER + "overlapSampling", config.getOverlapSampling().toString());
        }
        if (config.getOverlapWindow() != null) {
            pc.addOverrideProperty(PREFIX_SANITIZER + "overlapWindow", config.getOverlapWindow());
        }
        if (config.getPendingTimeout() != null) {
            pc.addOverrideProperty(PREFIX_SANITIZER + "pendingTimeout", config.getPendingTimeout());
        }
        pc.addOverrideProperty(PREFIX_SANITIZER + "reportOnShutdown", Boolean.toString(config.isReportOnShutdown()));

        // with profile dev or enabled=true the sanitizer would be switched on (never with profile prod), but the options
        // do nothing without camel-sanitizer. Its plugin is looked up by name, as camel-main does not depend on it
        String profile = camelContext.getCamelContextExtension().getProfile();
        boolean on = Boolean.TRUE.equals(config.getEnabled())
                || config.getEnabled() == null && "dev".equalsIgnoreCase(profile);
        if (on && !"prod".equalsIgnoreCase(profile)
                && camelContext.getClassResolver().resolveClass(SANITIZER_PLUGIN) == null) {
            LOG.warn("The exchange sanitizer would be switched on ({}), but camel-sanitizer is not on the classpath, so the"
                     + " {}* options are ignored. Add camel-sanitizer (for development and tests only) to use them.",
                    config.getEnabled() != null ? PREFIX_SANITIZER + "enabled=true" : "profile dev", PREFIX_SANITIZER);
        }
    }

    /**
     * Creates a bean declared as <code>#class:</code> whose class has no public no-arg constructor but a builder (such
     * as a LangChain4j model or a Lombok class), by setting the properties of the bean (dot style) on the builder
     * before the bean is built, as such a bean cannot be configured after it is created.
     *
     * @return the created bean, or <code>null</code> if the bean is not created via an inferred builder
     */
    private static Object createBeanViaInferredBuilder(
            CamelContext camelContext, String name, Object value, OrderedLocationProperties properties,
            String optionPrefix, boolean failIfNotSet, boolean ignoreCase,
            OrderedLocationProperties autoConfiguredProperties)
            throws Exception {
        if (!(value instanceof String text) || !text.startsWith("#class:")) {
            return null;
        }
        String className = camelContext.resolvePropertyPlaceholders(text.substring(7));
        if (className.indexOf('#') != -1 || className.indexOf('(') != -1) {
            // a factory method or constructor arguments say how to create the bean
            return null;
        }
        Class<?> type = camelContext.getClassResolver().resolveMandatoryClass(className);
        Object builder = PropertyBindingSupport.newBuilderInstance(type);
        if (builder == null) {
            return null;
        }
        String bm = PropertyBindingSupport.findBuilderMethod(builder, type, null);
        OrderedLocationProperties config = MainHelper.extractProperties(properties, name + ".");
        if (!config.isEmpty()) {
            // the properties the builder accepts are set on it (and reported as configured on the bean); the rest
            // are left in config for the created bean, as a bean can have setters of its own besides its builder
            MainHelper.setPropertiesOnTarget(camelContext, builder, config, optionPrefix + name + ".", false,
                    ignoreCase, autoConfiguredProperties);
        }
        LOG.debug("Creating bean: {} of type: {} via builder: {} ({})", name, className, builder.getClass().getName(), bm);
        Object bean = org.apache.camel.support.ObjectHelper.invokeMethodSafe(bm, builder);
        if (!config.isEmpty()) {
            try {
                MainHelper.setPropertiesOnTarget(camelContext, bean, config, optionPrefix + name + ".", failIfNotSet,
                        ignoreCase, autoConfiguredProperties);
            } catch (PropertyBindingException e) {
                // the property names of a builder are not those of the bean, so name what the builder accepts
                throw new IllegalArgumentException(
                        e.getMessage() + ". " + BeanModelHelper.builderPropertiesHint(builder, type), e);
            }
        }
        return bean;
    }

    /**
     * The beans of re-loaded properties (CAMEL-25767). A new bean is created and bound as when the application starts,
     * so a component configured in the same reload can refer to it, and a component created later can autowire it. A
     * bean that exists already is left as it is, as components and routes may hold it: when its properties changed in a
     * properties file, it is logged that this needs a restart.
     */
    private void bindReloadedBeans(
            CamelContext camelContext, OrderedLocationProperties reloadedProperties, boolean changed,
            OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        OrderedLocationProperties created = new OrderedLocationProperties();
        Set<String> kept = new LinkedHashSet<>();
        // stringPropertyNames is a live view of the keys, which are removed below
        for (String key : new ArrayList<>(reloadedProperties.stringPropertyNames())) {
            if (!startsWithIgnoreCase(key, "camel.beans.")) {
                continue;
            }
            // the name the bean is bound with, as when the application starts
            String option = optionKey(key.substring(12));
            String name = StringHelper.before(option, ".", option);
            name = StringHelper.before(name, "[", name);
            if (camelContext.getRegistry().lookupByName(name) == null) {
                created.put(reloadedProperties.getLocation(key), option, reloadedProperties.getProperty(key));
            } else {
                kept.add(name);
            }
            reloadedProperties.remove(key);
        }
        if (!created.isEmpty()) {
            LOG.debug("Creating and binding beans to registry from reloaded properties: {}", created.size());
            bindBeansToRegistry(camelContext, created, "camel.beans.",
                    mainConfigurationProperties.isAutoConfigurationFailFast(),
                    mainConfigurationProperties.isAutoConfigurationLogSummary(), true, autoConfiguredProperties);
        }
        if (changed && !kept.isEmpty()) {
            LOG.warn("The properties of the bean(s) {} changed. A reload only creates new beans: restart to apply the change.",
                    String.join(", ", kept));
        }
    }

    private void bindBeansToRegistry(
            CamelContext camelContext, OrderedLocationProperties properties,
            String optionPrefix, boolean failIfNotSet, boolean logSummary, boolean ignoreCase,
            OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        // make defensive copy as we mutate the map
        Set<String> keys = new LinkedHashSet<>(properties.asMap().keySet());
        // find names of beans (dot style)
        final Set<String> beansDot
                = properties.keySet().stream()
                        .map(k -> StringHelper.before(k.toString(), ".", k.toString()))
                        .filter(k -> k.indexOf('[') == -1)
                        .collect(Collectors.toSet());

        // find names of beans (map style)
        final Set<String> beansMap
                = properties.keySet().stream()
                        .map(k -> StringHelper.before(k.toString(), "[", k.toString()))
                        .filter(k -> k.indexOf('.') == -1)
                        .collect(Collectors.toSet());

        // then create beans first (beans with #class values etc)
        for (String key : keys) {
            if (key.indexOf('.') == -1 && key.indexOf('[') == -1) {
                Object value = properties.remove(key);
                Object bean = createBeanViaInferredBuilder(camelContext, key, value, properties, optionPrefix,
                        failIfNotSet, ignoreCase, autoConfiguredProperties);
                if (bean == null) {
                    bean = PropertyBindingSupport.resolveBean(camelContext, value);
                }
                if (bean == null) {
                    throw new IllegalArgumentException(
                            "Cannot create/resolve bean with name " + key + " from value: " + value);
                }
                // register bean
                if (logSummary) {
                    LOG.info("Binding bean: {} (type: {}) to the registry", key, ObjectHelper.classCanonicalName(bean));
                } else {
                    LOG.debug("Binding bean: {} (type: {}) to the registry", key, ObjectHelper.classCanonicalName(bean));
                }
                camelContext.getRegistry().bind(key, bean);
            }
        }
        // create map beans if none already exists
        for (String name : beansMap) {
            if (camelContext.getRegistry().lookupByName(name) == null) {

                // is the config list or map style
                OrderedLocationProperties config = MainHelper.extractProperties(properties, name + "[", "]", false);
                boolean list = config.keySet().stream().map(Object::toString).allMatch(StringHelper::isDigit);

                // register bean as a list or map
                Object bean = list ? new ArrayList<>() : new LinkedHashMap<>();
                if (logSummary) {
                    LOG.info("Binding bean: {} (type: {}) to the registry", name, ObjectHelper.classCanonicalName(bean));
                } else {
                    LOG.debug("Binding bean: {} (type: {}) to the registry", name, ObjectHelper.classCanonicalName(bean));
                }
                camelContext.getRegistry().bind(name, bean);
            }
        }

        // then set properties per bean (dot style)
        for (String name : beansDot) {
            Object bean = camelContext.getRegistry().lookupByName(name);
            if (bean == null) {
                throw new IllegalArgumentException(
                        "Cannot resolve bean with name " + name);
            }
            // configure all the properties on the bean at once (to ensure they are configured in right order)
            OrderedLocationProperties config = MainHelper.extractProperties(properties, name + ".");
            setPropertiesOnTarget(camelContext, bean, config, optionPrefix + name + ".", failIfNotSet, ignoreCase,
                    autoConfiguredProperties);
        }
        // then set properties per bean (map/list style)
        for (String name : beansMap) {
            Object bean = camelContext.getRegistry().lookupByName(name);
            if (bean == null) {
                throw new IllegalArgumentException(
                        "Cannot resolve bean with name " + name);
            }
            // configure all the properties on the bean at once (to ensure they are configured in right order)
            OrderedLocationProperties config = MainHelper.extractProperties(properties, name + "[", "]", true, key -> {
                // when configuring map/list we want the keys to include the square brackets
                // (so we know it is a map/list style and not dot style syntax)
                // and therefore only remove the option prefix name
                if (key.startsWith(name + "[")) {
                    return key.substring(name.length());
                }
                return key;
            });
            setPropertiesOnTarget(camelContext, bean, config, optionPrefix + name + ".", failIfNotSet, ignoreCase,
                    autoConfiguredProperties);
        }
    }

    protected void autoConfigurationPropertiesComponent(
            CamelContext camelContext, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {
        // load properties
        OrderedLocationProperties prop = (OrderedLocationProperties) camelContext.getPropertiesComponent()
                .loadProperties(name -> name.startsWith("camel."), MainHelper::optionKey);

        // load properties from ENV and JVM (override existing)
        overrideWithEnvironmentAndSystemProperties(prop, "camel.component.properties.");

        OrderedLocationProperties properties = new OrderedLocationProperties();

        for (String key : prop.stringPropertyNames()) {
            if (key.startsWith("camel.component.properties.")) {
                int dot = key.indexOf('.', 26);
                String option = dot == -1 ? "" : key.substring(dot + 1);
                String value = prop.getProperty(key, "");
                validateOptionAndValue(key, option, value);
                String loc = prop.getLocation(key);
                properties.put(loc, optionKey(option), value);
            }
        }

        if (!properties.isEmpty()) {
            LOG.debug("Auto-configuring properties component from loaded properties: {}", properties.size());
            setPropertiesOnTarget(camelContext, camelContext.getPropertiesComponent(), properties,
                    "camel.component.properties.",
                    mainConfigurationProperties.isAutoConfigurationFailFast(), true, autoConfiguredProperties);
        }

        // log which options was not set
        if (!properties.isEmpty()) {
            properties.forEach((k, v) -> {
                LOG.warn("Property not auto-configured: camel.component.properties.{}={} on object: {}", k,
                        maskValue(camelContext, k, v), camelContext.getPropertiesComponent());
            });
        }
    }

    protected void autoConfigurationMainConfiguration(
            CamelContext camelContext, MainConfigurationProperties config, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {
        // load properties
        OrderedLocationProperties prop = (OrderedLocationProperties) camelContext.getPropertiesComponent()
                .loadProperties(name -> name.startsWith("camel."), MainHelper::optionKey);

        // load properties from ENV (override existing)
        if (mainConfigurationProperties.isAutoConfigurationEnvironmentVariablesEnabled()) {
            Properties propENV = MainHelper.loadEnvironmentVariablesAsProperties(new String[] { "camel.main." });
            // special handling of these so remove them
            // ENV variables cannot use dash so replace with dot
            propENV.remove(MainConstants.INITIAL_PROPERTIES_LOCATION.replace('-', '.'));
            propENV.remove(MainConstants.OVERRIDE_PROPERTIES_LOCATION.replace('-', '.'));
            propENV.remove(MainConstants.PROPERTY_PLACEHOLDER_LOCATION.replace('-', '.'));
            if (!propENV.isEmpty()) {
                putAllOverride(prop, "ENV", propENV);
            }
        }
        // load properties from JVM (override existing)
        if (mainConfigurationProperties.isAutoConfigurationSystemPropertiesEnabled()) {
            Properties propJVM = MainHelper.loadJvmSystemPropertiesAsProperties(new String[] { "camel.main." });
            // special handling of these so remove them
            propJVM.remove(MainConstants.INITIAL_PROPERTIES_LOCATION);
            propJVM.remove(StringHelper.dashToCamelCase(MainConstants.INITIAL_PROPERTIES_LOCATION));
            propJVM.remove(MainConstants.OVERRIDE_PROPERTIES_LOCATION);
            propJVM.remove(StringHelper.dashToCamelCase(MainConstants.OVERRIDE_PROPERTIES_LOCATION));
            propJVM.remove(MainConstants.PROPERTY_PLACEHOLDER_LOCATION);
            propJVM.remove(StringHelper.dashToCamelCase(MainConstants.PROPERTY_PLACEHOLDER_LOCATION));
            if (!propJVM.isEmpty()) {
                putAllOverride(prop, "SYS", propJVM);
            }
        }

        OrderedLocationProperties properties = new OrderedLocationProperties();

        for (String key : prop.stringPropertyNames()) {
            if (key.startsWith("camel.main.")) {
                // grab the value
                String value = prop.getProperty(key);
                String option = key.substring(11);
                validateOptionAndValue(key, option, value);
                String loc = prop.getLocation(key);
                properties.put(loc, optionKey(option), value);
            }
        }

        if (!properties.isEmpty()) {
            LOG.debug("Auto-configuring main from loaded properties: {}", properties.size());
            setPropertiesOnTarget(camelContext, config, properties, "camel.main.",
                    mainConfigurationProperties.isAutoConfigurationFailFast(), true, autoConfiguredProperties);
        }

        // log which options was not set
        if (!properties.isEmpty()) {
            properties.forEach((k, v) -> {
                LOG.warn("Property not auto-configured: camel.main.{}={} on bean: {}", k, maskValue(camelContext, k, v),
                        config);
            });
        }
    }

    protected void autoConfigurationFromProperties(
            CamelContext camelContext, OrderedLocationProperties autoConfiguredProperties)
            throws Exception {
        OrderedLocationProperties prop = loadAutoConfigurationProperties(camelContext);

        Map<PropertyOptionKey, OrderedLocationProperties> properties = new LinkedHashMap<>();

        // filter out wildcard properties
        for (String key : prop.stringPropertyNames()) {
            if (key.contains("*")) {
                String loc = prop.getLocation(key);
                wildcardProperties.put(loc, key, prop.getProperty(key));
            }
        }
        // and remove wildcards
        for (String key : wildcardProperties.stringPropertyNames()) {
            prop.remove(key);
        }

        doAutoConfigurationFromProperties(camelContext, prop, properties, false, autoConfiguredProperties);
    }

    /**
     * The camel.* properties that configure components, data formats and languages: from the properties component,
     * overridden by ENV variables and then by JVM system properties.
     */
    private OrderedLocationProperties loadAutoConfigurationProperties(CamelContext camelContext) {
        OrderedLocationProperties prop = new OrderedLocationProperties();

        // load properties from properties component (override existing)
        OrderedLocationProperties propPC = (OrderedLocationProperties) camelContext.getPropertiesComponent()
                .loadProperties(name -> name.startsWith("camel."));
        prop.putAll(propPC);

        // load properties from ENV (override existing)
        if (mainConfigurationProperties.isAutoConfigurationEnvironmentVariablesEnabled()) {
            Map<String, String> env = MainHelper
                    .filterEnvVariables(new String[] { "CAMEL_COMPONENT_", "CAMEL_DATAFORMAT_", "CAMEL_LANGUAGE_" });
            LOG.debug("Gathered {} ENV variables to configure components, dataformats, languages", env.size());

            // special configuration when using ENV variables as we need to extract the ENV variables
            // that are for the out of the box components first, and then afterwards for any 3rd party custom components
            Properties propENV = new OrderedProperties();
            helper.addComponentEnvVariables(env, propENV, false);
            helper.addDataFormatEnvVariables(env, propENV, false);
            helper.addLanguageEnvVariables(env, propENV, false);

            if (!env.isEmpty()) {
                LOG.debug("Remaining {} ENV variables to configure custom components, dataformats, languages", env.size());
                helper.addComponentEnvVariables(env, propENV, true);
                helper.addDataFormatEnvVariables(env, propENV, true);
                helper.addLanguageEnvVariables(env, propENV, true);
            }

            if (!propENV.isEmpty()) {
                putAllOverride(prop, "ENV", propENV);
            }
        }
        // load properties from JVM (override existing)
        if (mainConfigurationProperties.isAutoConfigurationSystemPropertiesEnabled()) {
            Properties propJVM = MainHelper.loadJvmSystemPropertiesAsProperties(
                    new String[] { "camel.component.", "camel.dataformat.", "camel.language." });
            if (!propJVM.isEmpty()) {
                putAllOverride(prop, "SYS", propJVM);
            }
        }
        return prop;
    }

    protected void autoConfigurationFromReloadedProperties(
            CamelContext camelContext, OrderedLocationProperties reloadedProperties)
            throws Exception {
        autoConfigurationFromReloadedProperties(camelContext, reloadedProperties, false);
    }

    /**
     * Configures from properties that were re-loaded.
     *
     * @param camelContext       the context
     * @param reloadedProperties the properties
     * @param changed            whether these are the properties of a properties file that changed, such as
     *                           application.properties in dev mode, rather than options that are applied again (such as
     *                           by a context reload, for secret rotation)
     */
    protected void autoConfigurationFromReloadedProperties(
            CamelContext camelContext, OrderedLocationProperties reloadedProperties, boolean changed)
            throws Exception {

        Map<PropertyOptionKey, OrderedLocationProperties> properties = new LinkedHashMap<>();

        // filter out wildcard properties
        for (String key : reloadedProperties.stringPropertyNames()) {
            if (key.contains("*")) {
                String loc = reloadedProperties.getLocation(key);
                wildcardProperties.put(loc, key, reloadedProperties.getProperty(key));
            }
        }
        // and remove wildcards
        for (String key : wildcardProperties.stringPropertyNames()) {
            reloadedProperties.remove(key);
        }

        OrderedLocationProperties autoConfiguredProperties = new OrderedLocationProperties();
        // the beans first, as the components that are configured next may refer to them (CAMEL-25767)
        bindReloadedBeans(camelContext, reloadedProperties, changed, autoConfiguredProperties);
        // the defaults of the circuit breakers, which the routes created again after the reload pick up
        reloadCircuitBreakerDefaults(camelContext, reloadedProperties, autoConfiguredProperties);
        // a component of the reload is created anew, so it gets all its options, not only those that changed
        addOtherOptionsOfReloadedComponents(camelContext, reloadedProperties);
        doAutoConfigurationFromProperties(camelContext, reloadedProperties, properties, true, autoConfiguredProperties);

        // log summary of configurations
        if (mainConfigurationProperties.isAutoConfigurationLogSummary() && !autoConfiguredProperties.isEmpty()) {
            logConfigurationSummary(camelContext, autoConfiguredProperties);
        }
    }

    /**
     * The camel.resilience4j.* and camel.faulttolerance.* keys of re-loaded properties, applied to the default
     * configurations of the circuit breakers as when the application starts. A properties file that changed in dev mode
     * creates the routes again after this, and a circuit breaker reads the defaults when its route is created, so
     * settings such as slidingWindowSize and failureRateThreshold can be tried out without a restart.
     */
    private void reloadCircuitBreakerDefaults(
            CamelContext camelContext, OrderedLocationProperties reloadedProperties,
            OrderedLocationProperties autoConfiguredProperties)
            throws Exception {
        OrderedLocationProperties resilience4jProperties = new OrderedLocationProperties();
        OrderedLocationProperties faultToleranceProperties = new OrderedLocationProperties();
        // stringPropertyNames is a live view of the keys, which are removed below
        for (String key : new ArrayList<>(reloadedProperties.stringPropertyNames())) {
            String loc = reloadedProperties.getLocation(key);
            String value = reloadedProperties.getProperty(key);
            if (startsWithIgnoreCase(key, "camel.resilience4j.")) {
                String option = key.substring(19);
                validateOptionAndValue(key, option, value);
                resilience4jProperties.put(loc, optionKey(option), value);
                reloadedProperties.remove(key);
            } else if (startsWithIgnoreCase(key, "camel.faulttolerance.")) {
                String option = key.substring(21);
                validateOptionAndValue(key, option, value);
                faultToleranceProperties.put(loc, optionKey(option), value);
                reloadedProperties.remove(key);
            }
        }
        if (!resilience4jProperties.isEmpty() || !faultToleranceProperties.isEmpty()) {
            LOG.debug("Auto-configuring the circuit breakers from reloaded properties: {}",
                    resilience4jProperties.size() + faultToleranceProperties.size());
            MainSupportModelConfigurer.configureModelCamelContext(camelContext, mainConfigurationProperties,
                    autoConfiguredProperties, resilience4jProperties, faultToleranceProperties);
        }
    }

    /**
     * Adds the other current options of the components that the reloaded properties configure, as a reload creates
     * these components anew: without them, a component would lose the options that did not change. The options of the
     * reload win.
     */
    private void addOtherOptionsOfReloadedComponents(
            CamelContext camelContext, OrderedLocationProperties reloadedProperties) {
        Set<String> prefixes = new HashSet<>();
        for (String key : reloadedProperties.stringPropertyNames()) {
            int dot = key.startsWith("camel.component.") ? key.indexOf('.', "camel.component.".length()) : -1;
            if (dot > 0) {
                prefixes.add(key.substring(0, dot + 1));
            }
        }
        if (prefixes.isEmpty()) {
            return;
        }
        OrderedLocationProperties current = loadAutoConfigurationProperties(camelContext);
        for (String key : current.stringPropertyNames()) {
            if (!key.contains("*") && !reloadedProperties.containsKey(key)
                    && prefixes.stream().anyMatch(key::startsWith)) {
                reloadedProperties.put(current.getLocation(key), key, current.getProperty(key));
            }
        }
    }

    protected void doAutoConfigurationFromProperties(
            CamelContext camelContext, OrderedLocationProperties prop,
            Map<PropertyOptionKey, OrderedLocationProperties> properties, boolean reload,
            OrderedLocationProperties autoConfiguredProperties)
            throws Exception {

        // a component is re-created once per reload, so all the options of the reload are set on the new one
        Set<String> recreated = new HashSet<>();
        for (String key : prop.stringPropertyNames()) {
            computeProperties("camel.component.", key, prop, properties, name -> {
                boolean optional = name.startsWith("?");
                if (optional) {
                    name = name.substring(1);
                }
                if (reload && recreated.add(name)) {
                    // force re-creating component on reload
                    camelContext.removeComponent(name);
                }
                // its an existing component name
                Component target = optional ? camelContext.hasComponent(name) : camelContext.getComponent(name);
                if (target == null && !optional) {
                    throw new IllegalArgumentException(
                            "Error configuring property: " + key + " because cannot find component with name " + name
                                                       + ". Make sure you have the component on the classpath");
                }
                if (target == null) {
                    return Collections.EMPTY_LIST;
                }
                return Collections.singleton(target);
            });
            computeProperties("camel.dataformat.", key, prop, properties, name -> {
                DataFormat target = camelContext.resolveDataFormat(name);
                if (target == null) {
                    throw new IllegalArgumentException(
                            "Error configuring property: " + key + " because cannot find dataformat with name " + name
                                                       + ". Make sure you have the dataformat on the classpath");
                }
                return Collections.singleton(target);
            });
            computeProperties("camel.language.", key, prop, properties, name -> {
                Language target;
                try {
                    target = camelContext.resolveLanguage(name);
                } catch (NoSuchLanguageException e) {
                    throw new IllegalArgumentException(
                            "Error configuring property: " + key + " because cannot find language with name " + name
                                                       + ". Make sure you have the language on the classpath");
                }
                return Collections.singleton(target);
            });
        }

        if (!properties.isEmpty()) {
            long total = properties.values().stream().mapToLong(Map::size).sum();
            LOG.debug("Auto-configuring {} components/dataformat/languages from loaded properties: {}", properties.size(),
                    total);
        }

        for (Map.Entry<PropertyOptionKey, OrderedLocationProperties> entry : properties.entrySet()) {
            Object instance = entry.getKey().getInstance();
            boolean failFast = mainConfigurationProperties.isAutoConfigurationFailFast();
            // stubbed components do not have the same properties as the original component
            if ("StubComponent".equals(instance.getClass().getSimpleName())) {
                failFast = false;
            }
            setPropertiesOnTarget(
                    camelContext,
                    instance,
                    entry.getValue(),
                    entry.getKey().getOptionPrefix(),
                    failFast,
                    true,
                    autoConfiguredProperties,
                    MainHelper.configurerByName(camelContext, entry.getKey().getOptionPrefix(), instance));
        }

        // log which options was not set
        if (!properties.isEmpty()) {
            for (Map.Entry<PropertyOptionKey, OrderedLocationProperties> entry : properties.entrySet()) {
                PropertyOptionKey pok = entry.getKey();
                OrderedLocationProperties values = entry.getValue();
                values.forEach((k, v) -> {
                    Object value = maskValue(camelContext, k, v);
                    String stringValue = value != null ? value.toString() : null;
                    LOG.warn("Property ({}={}) not auto-configured with name: {} on bean: {} with value: {}",
                            pok.getOptionPrefix() + "." + k, stringValue, k, pok.getInstance(), stringValue);
                });
            }
        }
    }

    protected void autowireWildcardProperties(CamelContext camelContext) {
        if (wildcardProperties.isEmpty()) {
            return;
        }

        // autowire any pre-existing components as they have been added before we are invoked
        for (String name : camelContext.getComponentNames()) {
            Component comp = camelContext.getComponent(name);
            doAutowireWildcardProperties(name, comp);
        }

        // and autowire any new components that may be added in the future (such as when routes are created)
        // using the wildcard properties (which are kept, and updated when properties are reloaded)
        if (!wildcardLifecycleStrategyAdded) {
            wildcardLifecycleStrategyAdded = true;
            camelContext.addLifecycleStrategy(new LifecycleStrategySupport() {
                @Override
                public void onComponentAdd(String name, Component component) {
                    doAutowireWildcardProperties(name, component);
                }
            });
        }
    }

    protected void doAutowireWildcardProperties(String name, Component component) {
        Map<PropertyOptionKey, OrderedLocationProperties> properties = new LinkedHashMap<>();
        OrderedLocationProperties autoConfiguredProperties = new OrderedLocationProperties();
        String match = ("camel.component." + name).toLowerCase(Locale.US);

        for (String key : wildcardProperties.stringPropertyNames()) {
            String mKey = key.substring(0, key.indexOf('*')).toLowerCase(Locale.US);
            if (match.startsWith(mKey)) {
                computeProperties("camel.component.", key, wildcardProperties, properties,
                        s -> Collections.singleton(component));
            }
        }

        try {
            for (Map.Entry<PropertyOptionKey, OrderedLocationProperties> entry : properties.entrySet()) {
                setPropertiesOnTarget(
                        camelContext,
                        entry.getKey().getInstance(),
                        entry.getValue(),
                        entry.getKey().getOptionPrefix(),
                        mainConfigurationProperties.isAutoConfigurationFailFast(),
                        true,
                        autoConfiguredProperties);
            }
            // log summary of configurations
            if (mainConfigurationProperties.isAutoConfigurationLogSummary() && !autoConfiguredProperties.isEmpty()) {
                MainConfigurationDevConsole mc = null;
                DevConsoleRegistry dcr = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class);
                if (dcr != null) {
                    mc = (MainConfigurationDevConsole) dcr.resolveById("main-configuration");
                }
                boolean header = false;
                for (var entry : autoConfiguredProperties.entrySet()) {
                    String k = entry.getKey().toString();
                    Object v = entry.getValue();
                    String loc = locationSummary(autoConfiguredProperties, k);

                    if (mc != null) {
                        // also capture autowired configuration
                        mc.addStartupConfiguration(loc, k, v);
                    }

                    // tone down logging noise for our own internal configurations
                    boolean debug = loc.contains("[camel-main]");
                    if (debug && !LOG.isDebugEnabled()) {
                        continue;
                    }

                    if (!header) {
                        LOG.info("Auto-configuration component {} summary", name);
                        header = true;
                    }

                    MainHelper.sensitiveAwareLogging(camelContext, LOG, k, v, loc, debug);
                }
            }

        } catch (Exception e) {
            throw RuntimeCamelException.wrapRuntimeException(e);
        }
    }

    private void enforceSecurityPolicies(CamelContext camelContext, OrderedLocationProperties autoConfiguredProperties) {
        // build a properties map for the shared detection utility
        Map<String, Object> propsMap = new LinkedHashMap<>();
        for (var entry : autoConfiguredProperties.entrySet()) {
            propsMap.put(entry.getKey().toString(), entry.getValue());
        }

        // the options are decrypted when they are bound, when camel-jasypt is configured with early decryption
        boolean optionsDecrypted
                = camelContext.getCamelContextExtension().getContextPlugin(MainPropertyValueDecryptor.class) != null;
        SECURITY_POLICY_ENFORCER.enforce(camelContext, detectSecurityViolations(camelContext, propsMap, optionsDecrypted));
    }

    /**
     * Enforces the security policies on the properties of the beans that the routes define, such as the beans section
     * of a YAML or XML DSL file. A property is checked under the key of a bean configured from properties
     * (camel.beans.&lt;name&gt;.&lt;property&gt;), so the option matching and camel.security.allowedProperties work the
     * same way.
     */
    private void enforceSecurityPoliciesOnBeans(CamelContext camelContext) {
        Model model = camelContext.getCamelContextExtension().getContextPlugin(Model.class);
        if (model == null) {
            return;
        }
        Map<String, Object> propsMap = new LinkedHashMap<>();
        for (BeanFactoryDefinition<?> def : model.getCustomBeans()) {
            if (def.getName() != null && def.getProperties() != null) {
                collectBeanProperties(propsMap, "camel.beans." + def.getName() + ".", def.getProperties());
            }
        }
        if (propsMap.isEmpty()) {
            return;
        }

        // the bean properties of the routes are not decrypted (only the values of property placeholders)
        SECURITY_POLICY_ENFORCER.enforceAdditional(camelContext, detectSecurityViolations(camelContext, propsMap, false));
    }

    private static void collectBeanProperties(Map<String, Object> answer, String prefix, Map<?, ?> properties) {
        for (Map.Entry<?, ?> entry : properties.entrySet()) {
            String key = prefix + entry.getKey();
            if (entry.getValue() instanceof Map<?, ?> nested) {
                // nested properties are bound as key.nestedKey
                collectBeanProperties(answer, key + ".", nested);
            } else {
                answer.put(key, entry.getValue());
            }
        }
    }

    private List<SecurityViolation> detectSecurityViolations(
            CamelContext camelContext, Map<String, Object> properties, boolean optionsDecrypted) {
        SecurityConfigurationProperties securityConfig = mainConfigurationProperties.securityConfig();

        // build the allowed keys set
        Set<String> allowedKeys = securityConfig.getAllowedPropertySet();

        // detect all violations using the shared utility
        return SecurityUtils.detectViolations(
                properties,
                (k, v) -> MainHelper.containsSensitive(camelContext, k, v)
                        && !isProtectedByJasypt(k, v, optionsDecrypted),
                securityConfig::resolvePolicy,
                allowedKeys);
    }

    private static CamelSagaService resolveLraSagaService(CamelContext camelContext) throws Exception {
        CamelSagaService answer = camelContext.hasService(CamelSagaService.class);
        if (answer == null) {
            answer = camelContext.getRegistry().findSingleByType(CamelSagaService.class);
        }
        if (answer == null) {
            answer = ResolverHelper.resolveMandatoryBootstrapService(camelContext, "lra-saga-service", CamelSagaService.class,
                    "camel-lra");
        }
        return answer;
    }

    private static CamelTracingService resolveOtelService(CamelContext camelContext) throws Exception {
        CamelTracingService answer = camelContext.hasService(CamelTracingService.class);
        if (answer == null) {
            answer = camelContext.getRegistry().findSingleByType(CamelTracingService.class);
        }
        if (answer == null) {
            answer = ResolverHelper.resolveMandatoryBootstrapService(camelContext, "opentelemetry-tracer",
                    CamelTracingService.class, "camel-opentelemetry");
        }
        return answer;
    }

    private static CamelTracingService resolveOtel2Service(CamelContext camelContext) throws Exception {
        CamelTracingService answer = camelContext.hasService(CamelTracingService.class);
        if (answer == null) {
            answer = camelContext.getRegistry().findSingleByType(CamelTracingService.class);
        }
        if (answer == null) {
            answer = ResolverHelper.resolveMandatoryBootstrapService(camelContext, "opentelemetry-tracer-2",
                    CamelTracingService.class, "camel-opentelemetry2");
        }
        return answer;
    }

    private static CamelTracingService resolveTelemetryDevService(CamelContext camelContext) throws Exception {
        CamelTracingService answer = camelContext.hasService(CamelTracingService.class);
        if (answer == null) {
            answer = camelContext.getRegistry().findSingleByType(CamelTracingService.class);
        }
        if (answer == null) {
            answer = ResolverHelper.resolveMandatoryBootstrapService(camelContext, "telemetry-dev-tracer",
                    CamelTracingService.class, "camel-telemetry-dev");
        }
        return answer;
    }

    private static CamelMetricsService resolveMicrometerService(CamelContext camelContext) throws Exception {
        CamelMetricsService answer = camelContext.hasService(CamelMetricsService.class);
        if (answer == null) {
            answer = camelContext.getRegistry().findSingleByType(CamelMetricsService.class);
        }
        if (answer == null) {
            answer = ResolverHelper.resolveMandatoryBootstrapService(camelContext, "micrometer-prometheus",
                    CamelMetricsService.class, "camel-micrometer-prometheus");
        }
        return answer;
    }

    private static CamelMDCService resolveMDCService(CamelContext camelContext) throws Exception {
        CamelMDCService answer = camelContext.hasService(CamelMDCService.class);
        if (answer == null) {
            answer = camelContext.getRegistry().findSingleByType(CamelMDCService.class);
        }
        if (answer == null) {
            answer = ResolverHelper.resolveMandatoryBootstrapService(camelContext, "mdc-service", CamelMDCService.class,
                    "camel-mdc");
        }
        return answer;
    }

    private static MainHttpServerFactory resolveMainHttpServerFactory(CamelContext camelContext) {
        // lookup in service registry first
        MainHttpServerFactory answer = camelContext.getRegistry().findSingleByType(MainHttpServerFactory.class);
        if (answer == null) {
            answer = ResolverHelper.resolveMandatoryBootstrapService(camelContext, MainConstants.PLATFORM_HTTP_SERVER,
                    MainHttpServerFactory.class, "camel-platform-http-main");
        }
        return CamelContextAware.trySetCamelContext(answer, camelContext);
    }

    private static McpServerFactory resolveMcpServerFactory(CamelContext camelContext) {
        // lookup in service registry first
        McpServerFactory answer = camelContext.getRegistry().findSingleByType(McpServerFactory.class);
        if (answer == null) {
            answer = ResolverHelper.resolveMandatoryBootstrapService(camelContext, MainConstants.MCP_SERVER,
                    McpServerFactory.class, "camel-mcp-server");
        }
        return CamelContextAware.trySetCamelContext(answer, camelContext);
    }

    private static final class PropertyPlaceholderListener implements PropertiesLookupListener {

        private final OrderedLocationProperties olp;

        public PropertyPlaceholderListener(OrderedLocationProperties olp) {
            this.olp = olp;
        }

        @Override
        public void onLookup(String name, String value, String defaultValue, String source) {
            if (source == null) {
                source = "unknown";
            }
            olp.put(source, name, value, defaultValue);
        }
    }

    private static class PlaceholderSummaryEventNotifier extends SimpleEventNotifierSupport implements NonManagedService {
        private final CamelContext camelContext;
        private final OrderedLocationProperties propertyPlaceholders;

        public PlaceholderSummaryEventNotifier(CamelContext camelContext, OrderedLocationProperties propertyPlaceholders) {
            this.camelContext = camelContext;
            this.propertyPlaceholders = propertyPlaceholders;
            setIgnoreAiEvents(true);
        }

        @Override
        public boolean isEnabled(CamelEvent event) {
            return event instanceof CamelEvent.CamelContextRoutesStartedEvent;
        }

        @Override
        public void notify(CamelEvent event) throws Exception {
            // log summary of configurations
            if (!propertyPlaceholders.isEmpty()) {
                boolean header = true;
                for (var entry : propertyPlaceholders.entrySet()) {
                    String k = entry.getKey().toString();
                    Object v = entry.getValue();
                    Object dv = propertyPlaceholders.getDefaultValue(k);
                    // skip logging configurations that are using default-value,
                    // a kamelet that uses templateId as a parameter,
                    // or internal camel-jbang properties
                    boolean same = ObjectHelper.equal(v, dv);
                    boolean skip = "templateId".equals(k) || k.startsWith("camel.jbang.");
                    if (!same && !skip) {
                        if (header) {
                            LOG.info("Property-placeholders summary");
                            header = false;
                        }
                        String loc = locationSummary(propertyPlaceholders, k);
                        if (MainHelper.containsSensitive(camelContext, k, v)) {
                            LOG.info("    {} {} = xxxxxx", loc, k);
                        } else {
                            LOG.info("    {} {} = {}", loc, k, v);
                        }
                    }
                }
            }
        }
    }

}
