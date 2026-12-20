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

import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;

import org.apache.camel.CamelConfiguration;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.LambdaRouteBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.BootstrapCloseable;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;

/**
 * Global configuration for Camel Main to configure context name, stream caching and other global configurations.
 */
@Configurer(extended = true)
public class MainConfigurationProperties extends DefaultConfigurationProperties<MainConfigurationProperties>
        implements BootstrapCloseable {

    @Metadata(description = "Whether auto configuration of components, dataformats, languages is enabled or not. When"
                            + " enabled the configuration parameters are loaded from the properties component. You can prefix"
                            + " the parameters in the properties file with: - camel.component.name.option1=value1 -"
                            + " camel.component.name.option2=value2 - camel.dataformat.name.option1=value1 -"
                            + " camel.dataformat.name.option2=value2 - camel.language.name.option1=value1 -"
                            + " camel.language.name.option2=value2, where name is the name of the component, dataformat or"
                            + " language such as seda,direct,jaxb. The auto configuration also works for any options on"
                            + " components that are a complex type (not standard Java type) and there has been an explicit"
                            + " single bean instance registered to the Camel registry via the"
                            + " org.apache.camel.spi.Registry#bind(String,Object) method or by using the"
                            + " org.apache.camel.BindToRegistry annotation style. This option is default enabled.")
    private boolean autoConfigurationEnabled = true;

    @Metadata(description = "Whether auto configuration should include OS environment variables as well. When enabled this"
                            + " allows to overrule any configuration using an OS environment variable. For example to set a"
                            + " shutdown timeout of 5 seconds: CAMEL_MAIN_SHUTDOWNTIMEOUT=5. This option is default enabled.")
    private boolean autoConfigurationEnvironmentVariablesEnabled = true;

    @Metadata(description = "Whether auto configuration should include JVM system properties as well. When enabled this"
                            + " allows to overrule any configuration using a JVM system property. For example to set a"
                            + " shutdown timeout of 5 seconds: -D camel.main.shutdown-timeout=5. Note that JVM system"
                            + " properties take precedence over OS environment variables. This option is default enabled.")
    private boolean autoConfigurationSystemPropertiesEnabled = true;

    @Metadata(description = "Whether auto configuration should fail fast when configuring one or more properties fails for"
                            + " whatever reason such as an invalid property name, etc. This option is default enabled.")
    private boolean autoConfigurationFailFast = true;

    @Metadata(description = "Whether auto configuration should log a summary with the configured properties. This option is"
                            + " default enabled.")
    private boolean autoConfigurationLogSummary = true;

    @Metadata(description = "The exit code of the JVM when Camel stops because durationMaxSeconds, durationMaxIdleSeconds or"
                            + " durationMaxMessages was reached. The default is 0.")
    private int durationHitExitCode;

    @Metadata(description = "Extra time, in seconds, that Camel Main waits on top of shutdownTimeout for CamelContext to"
                            + " stop, when the JVM is shutting down (such as on SIGTERM). shutdownTimeout is for the graceful"
                            + " shutdown of the routes, and the extra time for the other services.")
    private int extraShutdownTimeout = 15;

    @Metadata(description = "Package name to use as base (offset) for classpath scanning of RouteBuilder,"
                            + " org.apache.camel.TypeConverter, CamelConfiguration classes, and also classes annotated with"
                            + " org.apache.camel.Converter, or org.apache.camel.BindToRegistry. If you are using Spring Boot"
                            + " then it is instead recommended to use Spring Boots component scanning and annotate your route"
                            + " builder classes with Component. In other words only use this for Camel Main in standalone"
                            + " mode.")
    private String basePackageScan;

    @Metadata(description = "Whether base package scan is enabled.")
    private boolean basePackageScanEnabled = true;

    @Metadata(description = "Whether to enable virtual threads when creating thread pools. When enabled, Camel will use"
                            + " virtual threads instead of platform threads for its thread pools. This can also be enabled via"
                            + " the JVM system property camel.threads.virtual.enabled=true. This option must be read early"
                            + " during bootstrap, so it is set as a system property before thread pools are created.")
    private boolean virtualThreadsEnabled;

    @Metadata(description = "Sets classes names that will be used for MainListener that makes it possible to do custom logic"
                            + " during starting and stopping camel-main.")
    private String mainListenerClasses;

    @Metadata(description = "Sets classes names that implement RoutesBuilder.")
    private String routesBuilderClasses;

    @Metadata(description = "Sets classes names that will be used to configure the camel context as example by providing"
                            + " custom beans through org.apache.camel.BindToRegistry annotation.")
    private String configurationClasses;

    @Metadata(description = "Sets the RoutesBuilder instances.")
    private List<RoutesBuilder> routesBuilders = new ArrayList<>();

    @Metadata(description = "Sets the configuration objects used to configure the camel context.")
    private List<CamelConfiguration> configurations = new ArrayList<>();

    @Metadata(description = "Sets main listener objects that will be used for MainListener that makes it possible to do"
                            + " custom logic during starting and stopping camel-main.")
    private List<MainListener> mainListeners = new ArrayList<>();

    // extended configuration
    private HealthConfigurationProperties healthConfigurationProperties;
    private StartupConditionConfigurationProperties startupConditionConfigurationProperties;
    private LraConfigurationProperties lraConfigurationProperties;
    private OtelConfigurationProperties otelConfigurationProperties;
    private Otel2ConfigurationProperties otel2ConfigurationProperties;
    private MdcConfigurationProperties mdcConfigurationProperties;
    private TelemetryDevConfigurationProperties telemetryDevConfigurationProperties;
    private MetricsConfigurationProperties metricsConfigurationProperties;
    private ThreadPoolConfigurationProperties threadPoolProperties;
    private Resilience4jConfigurationProperties resilience4jConfigurationProperties;
    private FaultToleranceConfigurationProperties faultToleranceConfigurationProperties;
    private RestConfigurationProperties restConfigurationProperties;
    private VaultConfigurationProperties vaultConfigurationProperties;
    private HttpServerConfigurationProperties httpServerConfigurationProperties;
    private HttpManagementServerConfigurationProperties httpManagementServerConfigurationProperties;
    private SSLConfigurationProperties sslConfigurationProperties;
    private SecurityConfigurationProperties securityConfigurationProperties;
    private DebuggerConfigurationProperties debuggerConfigurationProperties;
    private TracerConfigurationProperties tracerConfigurationProperties;
    private RouteControllerConfigurationProperties routeControllerConfigurationProperties;
    private ErrorRegistryConfigurationProperties errorRegistryConfigurationProperties;
    private AiObservabilityConfigurationProperties aiObservabilityConfigurationProperties;
    private ChaosConfigurationProperties chaosConfigurationProperties;
    private SanitizerConfigurationProperties sanitizerConfigurationProperties;

    @Override
    public void close() {
        if (healthConfigurationProperties != null) {
            healthConfigurationProperties.close();
            healthConfigurationProperties = null;
        }
        if (lraConfigurationProperties != null) {
            lraConfigurationProperties.close();
            lraConfigurationProperties = null;
        }
        if (otelConfigurationProperties != null) {
            otelConfigurationProperties.close();
            otelConfigurationProperties = null;
        }
        if (otel2ConfigurationProperties != null) {
            otel2ConfigurationProperties.close();
            otel2ConfigurationProperties = null;
        }
        if (telemetryDevConfigurationProperties != null) {
            telemetryDevConfigurationProperties.close();
            telemetryDevConfigurationProperties = null;
        }
        if (mdcConfigurationProperties != null) {
            mdcConfigurationProperties.close();
            mdcConfigurationProperties = null;
        }
        if (metricsConfigurationProperties != null) {
            metricsConfigurationProperties.close();
            metricsConfigurationProperties = null;
        }
        if (threadPoolProperties != null) {
            threadPoolProperties.close();
            threadPoolProperties = null;
        }
        if (resilience4jConfigurationProperties != null) {
            resilience4jConfigurationProperties.close();
            resilience4jConfigurationProperties = null;
        }
        if (faultToleranceConfigurationProperties != null) {
            faultToleranceConfigurationProperties.close();
            faultToleranceConfigurationProperties = null;
        }
        if (restConfigurationProperties != null) {
            restConfigurationProperties.close();
            restConfigurationProperties = null;
        }
        if (vaultConfigurationProperties != null) {
            vaultConfigurationProperties.close();
            vaultConfigurationProperties = null;
        }
        if (httpServerConfigurationProperties != null) {
            httpServerConfigurationProperties.close();
            httpServerConfigurationProperties = null;
        }
        if (httpManagementServerConfigurationProperties != null) {
            httpManagementServerConfigurationProperties.close();
            httpManagementServerConfigurationProperties = null;
        }
        if (sslConfigurationProperties != null) {
            sslConfigurationProperties.close();
            sslConfigurationProperties = null;
        }
        if (securityConfigurationProperties != null) {
            securityConfigurationProperties.close();
            securityConfigurationProperties = null;
        }
        if (debuggerConfigurationProperties != null) {
            debuggerConfigurationProperties.close();
            debuggerConfigurationProperties = null;
        }
        if (tracerConfigurationProperties != null) {
            tracerConfigurationProperties.close();
            tracerConfigurationProperties = null;
        }
        if (routeControllerConfigurationProperties != null) {
            routeControllerConfigurationProperties.close();
            routeControllerConfigurationProperties = null;
        }
        if (errorRegistryConfigurationProperties != null) {
            errorRegistryConfigurationProperties.close();
            errorRegistryConfigurationProperties = null;
        }
        if (aiObservabilityConfigurationProperties != null) {
            aiObservabilityConfigurationProperties.close();
            aiObservabilityConfigurationProperties = null;
        }
        if (chaosConfigurationProperties != null) {
            chaosConfigurationProperties.close();
            chaosConfigurationProperties = null;
        }
        if (sanitizerConfigurationProperties != null) {
            sanitizerConfigurationProperties.close();
            sanitizerConfigurationProperties = null;
        }
        if (routesBuilders != null) {
            routesBuilders.clear();
            routesBuilders = null;
        }
        if (configurations != null) {
            configurations.clear();
            configurations = null;
        }
        if (mainListeners != null) {
            mainListeners.clear();
            mainListeners = null;
        }
    }

    // extended
    // --------------------------------------------------------------

    /**
     * To configure Health Check
     */
    public HealthConfigurationProperties health() {
        if (healthConfigurationProperties == null) {
            healthConfigurationProperties = new HealthConfigurationProperties(this);
        }
        return healthConfigurationProperties;
    }

    /**
     * To configure startup conditions
     */
    public StartupConditionConfigurationProperties startupCondition() {
        if (startupConditionConfigurationProperties == null) {
            startupConditionConfigurationProperties = new StartupConditionConfigurationProperties(this);
        }
        return startupConditionConfigurationProperties;
    }

    /**
     * Whether there has been any health check configuration specified
     */
    public boolean hasHealthCheckConfiguration() {
        return healthConfigurationProperties != null;
    }

    /**
     * To configure Saga LRA
     */
    public LraConfigurationProperties lra() {
        if (lraConfigurationProperties == null) {
            lraConfigurationProperties = new LraConfigurationProperties(this);
        }
        return lraConfigurationProperties;
    }

    /**
     * Whether there has been any Saga LRA configuration specified
     */
    public boolean hasLraConfiguration() {
        return lraConfigurationProperties != null;
    }

    /**
     * To configure OpenTelemetry.
     */
    public OtelConfigurationProperties otel() {
        if (otelConfigurationProperties == null) {
            otelConfigurationProperties = new OtelConfigurationProperties(this);
        }
        return otelConfigurationProperties;
    }

    /**
     * Whether there has been any OpenTelemetry configuration specified
     */
    public boolean hasOtelConfiguration() {
        return otelConfigurationProperties != null;
    }

    /**
     * Whether there has been any OpenTelemetry configuration specified
     */
    public boolean hasOtel2Configuration() {
        return otel2ConfigurationProperties != null;
    }

    /**
     * Whether there has been any TelemetryDev configuration specified
     */
    public boolean hasTelemetryDevConfiguration() {
        return telemetryDevConfigurationProperties != null;
    }

    /**
     * To configure MDC.
     */
    public MdcConfigurationProperties mdc() {
        if (mdcConfigurationProperties == null) {
            mdcConfigurationProperties = new MdcConfigurationProperties(this);
        }
        return mdcConfigurationProperties;
    }

    /**
     * Whether there has been any MDC configuration specified
     */
    public boolean hasMdcConfiguration() {
        return mdcConfigurationProperties != null;
    }

    /**
     * To configure Micrometer metrics.
     */
    public MetricsConfigurationProperties metrics() {
        if (metricsConfigurationProperties == null) {
            metricsConfigurationProperties = new MetricsConfigurationProperties(this);
        }
        return metricsConfigurationProperties;
    }

    /**
     * Whether there has been any Micrometer metrics configuration specified
     */
    public boolean hasMetricsConfiguration() {
        return metricsConfigurationProperties != null;
    }

    /**
     * To configure embedded HTTP server (for standalone applications; not Spring Boot or Quarkus)
     */
    public HttpServerConfigurationProperties httpServer() {
        if (httpServerConfigurationProperties == null) {
            httpServerConfigurationProperties = new HttpServerConfigurationProperties(this);
        }
        return httpServerConfigurationProperties;
    }

    /**
     * To configure embedded HTTP management server (for standalone applications; not Spring Boot or Quarkus)
     */
    public HttpManagementServerConfigurationProperties httpManagementServer() {
        if (httpManagementServerConfigurationProperties == null) {
            httpManagementServerConfigurationProperties = new HttpManagementServerConfigurationProperties(this);
        }
        return httpManagementServerConfigurationProperties;
    }

    /**
     * Whether there has been any embedded HTTP server configuration specified
     */
    public boolean hasHttpServerConfiguration() {
        return httpServerConfigurationProperties != null;
    }

    /**
     * Whether there has been any embedded HTTP management server configuration specified
     */
    public boolean hasHttpManagementServerConfiguration() {
        return httpManagementServerConfigurationProperties != null;
    }

    /**
     * To configure SSL.
     */
    public SSLConfigurationProperties sslConfig() {
        if (sslConfigurationProperties == null) {
            sslConfigurationProperties = new SSLConfigurationProperties(this);
        }

        return sslConfigurationProperties;
    }

    /**
     * Whether there has been any SSL configuration specified.
     */
    public boolean hasSslConfiguration() {
        return sslConfigurationProperties != null;
    }

    /**
     * To configure Security policies.
     */
    public SecurityConfigurationProperties securityConfig() {
        if (securityConfigurationProperties == null) {
            securityConfigurationProperties = new SecurityConfigurationProperties(this);
        }
        return securityConfigurationProperties;
    }

    /**
     * Whether there has been any Security configuration specified.
     */
    public boolean hasSecurityConfiguration() {
        return securityConfigurationProperties != null;
    }

    /**
     * To configure Debugger.
     */
    public DebuggerConfigurationProperties debuggerConfig() {
        if (debuggerConfigurationProperties == null) {
            debuggerConfigurationProperties = new DebuggerConfigurationProperties(this);
        }

        return debuggerConfigurationProperties;
    }

    /**
     * Whether there has been any Debugger configuration specified.
     */
    public boolean hasDebuggerConfiguration() {
        return debuggerConfigurationProperties != null;
    }

    /**
     * To configure Tracer.
     */
    public TracerConfigurationProperties tracerConfig() {
        if (tracerConfigurationProperties == null) {
            tracerConfigurationProperties = new TracerConfigurationProperties(this);
        }

        return tracerConfigurationProperties;
    }

    /**
     * Whether there has been any Tracer configuration specified.
     */
    public boolean hasTracerConfiguration() {
        return tracerConfigurationProperties != null;
    }

    /**
     * To configure Error Registry.
     */
    public ErrorRegistryConfigurationProperties errorRegistryConfig() {
        if (errorRegistryConfigurationProperties == null) {
            errorRegistryConfigurationProperties = new ErrorRegistryConfigurationProperties(this);
        }

        return errorRegistryConfigurationProperties;
    }

    /**
     * Whether there has been any Error Registry configuration specified.
     */
    public boolean hasErrorRegistryConfiguration() {
        return errorRegistryConfigurationProperties != null;
    }

    /**
     * To configure GenAI observability.
     */
    public AiObservabilityConfigurationProperties aiObservability() {
        if (aiObservabilityConfigurationProperties == null) {
            aiObservabilityConfigurationProperties = new AiObservabilityConfigurationProperties(this);
        }
        return aiObservabilityConfigurationProperties;
    }

    /**
     * Whether there has been any GenAI observability configuration specified.
     */
    public boolean hasAiObservabilityConfiguration() {
        return aiObservabilityConfigurationProperties != null;
    }

    /**
     * To configure camel-chaos (faults turned on in a running application during development).
     *
     * @since 4.24
     */
    public ChaosConfigurationProperties chaosConfig() {
        if (chaosConfigurationProperties == null) {
            chaosConfigurationProperties = new ChaosConfigurationProperties(this);
        }
        return chaosConfigurationProperties;
    }

    /**
     * Whether there has been any camel-chaos configuration specified.
     *
     * @since 4.24
     */
    public boolean hasChaosConfiguration() {
        return chaosConfigurationProperties != null;
    }

    /**
     * To configure camel-sanitizer (checks of the contract of AsyncProcessor during development and tests).
     *
     * @since 4.24
     */
    public SanitizerConfigurationProperties sanitizerConfig() {
        if (sanitizerConfigurationProperties == null) {
            sanitizerConfigurationProperties = new SanitizerConfigurationProperties(this);
        }
        return sanitizerConfigurationProperties;
    }

    /**
     * Whether there has been any camel-sanitizer configuration specified.
     *
     * @since 4.24
     */
    public boolean hasSanitizerConfiguration() {
        return sanitizerConfigurationProperties != null;
    }

    /**
     * To configure Route Controller.
     */
    public RouteControllerConfigurationProperties routeControllerConfig() {
        if (routeControllerConfigurationProperties == null) {
            routeControllerConfigurationProperties = new RouteControllerConfigurationProperties(this);
        }

        return routeControllerConfigurationProperties;
    }

    /**
     * Whether there has been any Route Controller configuration specified.
     */
    public boolean hasRouteControllerConfiguration() {
        return routeControllerConfigurationProperties != null;
    }

    /**
     * To configure thread pools
     */
    public ThreadPoolConfigurationProperties threadPool() {
        if (threadPoolProperties == null) {
            threadPoolProperties = new ThreadPoolConfigurationProperties(this);
        }
        return threadPoolProperties;
    }

    /**
     * Whether there has been any thread pool configuration specified
     */
    public boolean hasThreadPoolConfiguration() {
        return threadPoolProperties != null;
    }

    /**
     * To configure Circuit Breaker EIP with Resilience4j
     */
    public Resilience4jConfigurationProperties resilience4j() {
        if (resilience4jConfigurationProperties == null) {
            resilience4jConfigurationProperties = new Resilience4jConfigurationProperties(this);
        }
        return resilience4jConfigurationProperties;
    }

    /**
     * Whether there has been any Resilience4j EIP configuration specified
     */
    public boolean hasResilience4jConfiguration() {
        return resilience4jConfigurationProperties != null;
    }

    /**
     * To configure Circuit Breaker EIP with MicroProfile Fault Tolerance
     */
    public FaultToleranceConfigurationProperties faultTolerance() {
        if (faultToleranceConfigurationProperties == null) {
            faultToleranceConfigurationProperties = new FaultToleranceConfigurationProperties(this);
        }
        return faultToleranceConfigurationProperties;
    }

    /**
     * Whether there has been any MicroProfile Fault Tolerance EIP configuration specified
     */
    public boolean hasFaultToleranceConfiguration() {
        return faultToleranceConfigurationProperties != null;
    }

    /**
     * To configure Rest DSL
     */
    public RestConfigurationProperties rest() {
        if (restConfigurationProperties == null) {
            restConfigurationProperties = new RestConfigurationProperties(this);
        }
        return restConfigurationProperties;
    }

    /**
     * Whether there has been any rest configuration specified
     */
    public boolean hasRestConfiguration() {
        return restConfigurationProperties != null;
    }

    /**
     * To configure access to AWS vaults
     */
    public VaultConfigurationProperties vault() {
        if (vaultConfigurationProperties == null) {
            vaultConfigurationProperties = new VaultConfigurationProperties(this);
        }
        return vaultConfigurationProperties;
    }

    /**
     * Whether there has been any vault configuration specified
     */
    public boolean hasVaultConfiguration() {
        return vaultConfigurationProperties != null;
    }

    // getter and setters
    // --------------------------------------------------------------

    public boolean isAutoConfigurationEnabled() {
        return autoConfigurationEnabled;
    }

    /**
     * Whether auto configuration of components, dataformats, languages is enabled or not. When enabled the
     * configuration parameters are loaded from the properties component. You can prefix the parameters in the
     * properties file with: - camel.component.name.option1=value1 - camel.component.name.option2=value2 -
     * camel.dataformat.name.option1=value1 - camel.dataformat.name.option2=value2 - camel.language.name.option1=value1
     * - camel.language.name.option2=value2, where name is the name of the component, dataformat or language such as
     * seda,direct,jaxb. The auto configuration also works for any options on components that are a complex type (not
     * standard Java type) and there has been an explicit single bean instance registered to the Camel registry via the
     * org.apache.camel.spi.Registry#bind(String,Object) method or by using the org.apache.camel.BindToRegistry
     * annotation style. This option is default enabled.
     */
    public void setAutoConfigurationEnabled(boolean autoConfigurationEnabled) {
        this.autoConfigurationEnabled = autoConfigurationEnabled;
    }

    public boolean isAutoConfigurationEnvironmentVariablesEnabled() {
        return autoConfigurationEnvironmentVariablesEnabled;
    }

    /**
     * Whether auto configuration should include OS environment variables as well. When enabled this allows to overrule
     * any configuration using an OS environment variable. For example to set a shutdown timeout of 5 seconds:
     * CAMEL_MAIN_SHUTDOWNTIMEOUT=5. This option is default enabled.
     */
    public void setAutoConfigurationEnvironmentVariablesEnabled(boolean autoConfigurationEnvironmentVariablesEnabled) {
        this.autoConfigurationEnvironmentVariablesEnabled = autoConfigurationEnvironmentVariablesEnabled;
    }

    public boolean isAutoConfigurationSystemPropertiesEnabled() {
        return autoConfigurationSystemPropertiesEnabled;
    }

    /**
     * Whether auto configuration should include JVM system properties as well. When enabled this allows to overrule any
     * configuration using a JVM system property. For example to set a shutdown timeout of 5 seconds: -D
     * camel.main.shutdown-timeout=5. Note that JVM system properties take precedence over OS environment variables.
     * This option is default enabled.
     */
    public void setAutoConfigurationSystemPropertiesEnabled(boolean autoConfigurationSystemPropertiesEnabled) {
        this.autoConfigurationSystemPropertiesEnabled = autoConfigurationSystemPropertiesEnabled;
    }

    public boolean isAutoConfigurationFailFast() {
        return autoConfigurationFailFast;
    }

    /**
     * Whether auto configuration should fail fast when configuring one or more properties fails for whatever reason
     * such as an invalid property name, etc. This option is default enabled.
     */
    public void setAutoConfigurationFailFast(boolean autoConfigurationFailFast) {
        this.autoConfigurationFailFast = autoConfigurationFailFast;
    }

    public boolean isAutoConfigurationLogSummary() {
        return autoConfigurationLogSummary;
    }

    /**
     * Whether auto configuration should log a summary with the configured properties. This option is default enabled.
     */
    public void setAutoConfigurationLogSummary(boolean autoConfigurationLogSummary) {
        this.autoConfigurationLogSummary = autoConfigurationLogSummary;
    }

    public String getBasePackageScan() {
        return basePackageScan;
    }

    /**
     * Package name to use as base (offset) for classpath scanning of RouteBuilder, org.apache.camel.TypeConverter,
     * CamelConfiguration classes, and also classes annotated with org.apache.camel.Converter, or
     * org.apache.camel.BindToRegistry. If you are using Spring Boot then it is instead recommended to use Spring Boots
     * component scanning and annotate your route builder classes with Component. In other words only use this for Camel
     * Main in standalone mode.
     */
    public void setBasePackageScan(String basePackageScan) {
        this.basePackageScan = basePackageScan;
    }

    public boolean isBasePackageScanEnabled() {
        return basePackageScanEnabled;
    }

    /**
     * Whether base package scan is enabled.
     */
    public void setBasePackageScanEnabled(boolean basePackageScanEnabled) {
        this.basePackageScanEnabled = basePackageScanEnabled;
    }

    public boolean isVirtualThreadsEnabled() {
        return virtualThreadsEnabled;
    }

    /**
     * Whether to enable virtual threads when creating thread pools. When enabled, Camel will use virtual threads
     * instead of platform threads for its thread pools. This can also be enabled via the JVM system property
     * camel.threads.virtual.enabled=true. This option must be read early during bootstrap, so it is set as a system
     * property before thread pools are created.
     */
    public void setVirtualThreadsEnabled(boolean virtualThreadsEnabled) {
        this.virtualThreadsEnabled = virtualThreadsEnabled;
    }

    public int getDurationHitExitCode() {
        return durationHitExitCode;
    }

    /**
     * The exit code of the JVM when Camel stops because durationMaxSeconds, durationMaxIdleSeconds or
     * durationMaxMessages was reached. The default is 0.
     */
    public void setDurationHitExitCode(int durationHitExitCode) {
        this.durationHitExitCode = durationHitExitCode;
    }

    public int getExtraShutdownTimeout() {
        return extraShutdownTimeout;
    }

    /**
     * Extra time, in seconds, that Camel Main waits on top of shutdownTimeout for CamelContext to stop, when the JVM is
     * shutting down (such as on SIGTERM). shutdownTimeout is for the graceful shutdown of the routes, and the extra
     * time for the other services.
     */
    public void setExtraShutdownTimeout(int extraShutdownTimeout) {
        this.extraShutdownTimeout = extraShutdownTimeout;
    }

    // getter and setters - main listener
    // --------------------------------------------------------------

    public String getMainListenerClasses() {
        return mainListenerClasses;
    }

    /**
     * Sets classes names that will be used for MainListener that makes it possible to do custom logic during starting
     * and stopping camel-main.
     */
    public void setMainListenerClasses(String mainListenerClasses) {
        this.mainListenerClasses = mainListenerClasses;
    }

    /**
     * Adds {@link MainListener} object to the known list of main listener classes.
     */
    @SuppressWarnings("unchecked")
    private void addMainListenerClass(Class<? extends MainListener>... listener) {
        StringJoiner existing = new StringJoiner(",");
        if (mainListenerClasses != null && !mainListenerClasses.isEmpty()) {
            existing.add(mainListenerClasses);
        }
        if (listener != null) {
            for (Class<? extends MainListener> clazz : listener) {
                existing.add(clazz.getName());
            }
        }
        setMainListenerClasses(existing.toString());
    }

    /**
     * Adds main listener object to the known list of listener objects.
     */
    public void addMainListener(MainListener listener) {
        mainListeners.add(listener);
    }

    /**
     * Adds main listener class to the known list of listener objects.
     */
    public void addMainListener(Class<? extends MainListener> listener) {
        addMainListenerClass(listener);
    }

    public List<MainListener> getMainListeners() {
        return mainListeners;
    }

    /**
     * Sets main listener objects that will be used for MainListener that makes it possible to do custom logic during
     * starting and stopping camel-main.
     */
    public void setMainListeners(List<MainListener> mainListeners) {
        this.mainListeners = mainListeners;
    }

    // getter and setters - configurations
    // --------------------------------------------------------------

    public String getConfigurationClasses() {
        return configurationClasses;
    }

    /**
     * Sets classes names that will be used to configure the camel context as example by providing custom beans through
     * org.apache.camel.BindToRegistry annotation.
     */
    public void setConfigurationClasses(String configurations) {
        this.configurationClasses = configurations;
    }

    /**
     * Adds configuration object to the known list of configurations objects.
     */
    @SuppressWarnings("unchecked")
    private void addConfigurationClass(Class<? extends CamelConfiguration>... configuration) {
        StringJoiner existing = new StringJoiner(",");
        if (configurationClasses != null && !configurationClasses.isEmpty()) {
            existing.add(configurationClasses);
        }
        if (configuration != null) {
            for (Class<? extends CamelConfiguration> clazz : configuration) {
                existing.add(clazz.getName());
            }
        }
        setConfigurationClasses(existing.toString());
    }

    /**
     * Adds configuration object to the known list of configurations objects.
     */
    public void addConfiguration(CamelConfiguration configuration) {
        configurations.add(configuration);
    }

    /**
     * Adds configuration object to the known list of configurations objects.
     */
    public void addConfiguration(Class<? extends CamelConfiguration> configuration) {
        addConfigurationClass(configuration);
    }

    public List<CamelConfiguration> getConfigurations() {
        return configurations;
    }

    /**
     * Sets the configuration objects used to configure the camel context.
     */
    public void setConfigurations(List<CamelConfiguration> configurations) {
        this.configurations = configurations;
    }

    // getter and setters - routes builders
    // --------------------------------------------------------------

    public String getRoutesBuilderClasses() {
        return routesBuilderClasses;
    }

    /**
     * Sets classes names that implement RoutesBuilder.
     */
    public void setRoutesBuilderClasses(String builders) {
        this.routesBuilderClasses = builders;
    }

    public List<RoutesBuilder> getRoutesBuilders() {
        return this.routesBuilders;
    }

    /**
     * Sets the RoutesBuilder instances.
     */
    public void setRoutesBuilders(List<RoutesBuilder> routesBuilders) {
        this.routesBuilders = routesBuilders;
    }

    /**
     * Add an additional {@link RoutesBuilder} object to the known list of builders.
     */
    public void addRoutesBuilder(RoutesBuilder routeBuilder) {
        this.routesBuilders.add(routeBuilder);
    }

    /**
     * Add an additional {@link RoutesBuilder} class to the known list of builders.
     */
    public void addRoutesBuilder(Class<?>... routeBuilder) {
        StringJoiner existing = new StringJoiner(",");
        if (routesBuilderClasses != null && !routesBuilderClasses.isEmpty()) {
            existing.add(routesBuilderClasses);
        }
        if (routeBuilder != null) {
            for (Class<?> clazz : routeBuilder) {
                existing.add(clazz.getName());
            }
        }
        setRoutesBuilderClasses(existing.toString());
    }

    /**
     * Add an additional {@link LambdaRouteBuilder} object to the known list of builders.
     */
    public void addLambdaRouteBuilder(LambdaRouteBuilder routeBuilder) {
        this.routesBuilders.add(new RouteBuilder() {
            @Override
            public void configure() throws Exception {
                routeBuilder.accept(this);
            }
        });
    }

    // fluent builders
    // --------------------------------------------------------------

    /**
     * Whether auto configuration of components, dataformats, languages is enabled or not. When enabled the
     * configuration parameters are loaded from the properties component. You can prefix the parameters in the
     * properties file with: - camel.component.name.option1=value1 - camel.component.name.option2=value2 -
     * camel.dataformat.name.option1=value1 - camel.dataformat.name.option2=value2 - camel.language.name.option1=value1
     * - camel.language.name.option2=value2, where name is the name of the component, dataformat or language such as
     * seda,direct,jaxb. The auto configuration also works for any options on components that are a complex type (not
     * standard Java type) and there has been an explicit single bean instance registered to the Camel registry via the
     * org.apache.camel.spi.Registry#bind(String,Object) method or by using the org.apache.camel.BindToRegistry
     * annotation style. This option is default enabled.
     */
    public MainConfigurationProperties withAutoConfigurationEnabled(boolean autoConfigurationEnabled) {
        this.autoConfigurationEnabled = autoConfigurationEnabled;
        return this;
    }

    /**
     * Whether auto configuration should include OS environment variables as well. When enabled this allows to overrule
     * any configuration using an OS environment variable. For example to set a shutdown timeout of 5 seconds:
     * CAMEL_MAIN_SHUTDOWNTIMEOUT=5. This option is default enabled.
     */
    public MainConfigurationProperties withAutoConfigurationEnvironmentVariablesEnabled(
            boolean autoConfigurationEnvironmentVariablesEnabled) {
        this.autoConfigurationEnvironmentVariablesEnabled = autoConfigurationEnvironmentVariablesEnabled;
        return this;
    }

    /**
     * Whether auto configuration should include JVM system properties as well. When enabled this allows to overrule any
     * configuration using a JVM system property. For example to set a shutdown timeout of 5 seconds: -D
     * camel.main.shutdown-timeout=5. Note that JVM system properties take precedence over OS environment variables.
     * This option is default enabled.
     */
    public MainConfigurationProperties withAutoConfigurationSystemPropertiesEnabled(
            boolean autoConfigurationSystemPropertiesEnabled) {
        this.autoConfigurationSystemPropertiesEnabled = autoConfigurationSystemPropertiesEnabled;
        return this;
    }

    /**
     * Whether auto configuration should fail fast when configuring one or more properties fails for whatever reason
     * such as an invalid property name, etc. This option is default enabled.
     */
    public MainConfigurationProperties withAutoConfigurationFailFast(boolean autoConfigurationFailFast) {
        this.autoConfigurationFailFast = autoConfigurationFailFast;
        return this;
    }

    /**
     * Whether auto configuration should log a summary with the configured properties. This option is default enabled.
     */
    public MainConfigurationProperties withAutoConfigurationLogSummary(boolean autoConfigurationLogSummary) {
        this.autoConfigurationLogSummary = autoConfigurationLogSummary;
        return this;
    }

    /**
     * The exit code of the JVM when Camel stops because durationMaxSeconds, durationMaxIdleSeconds or
     * durationMaxMessages was reached. The default is 0.
     */
    public MainConfigurationProperties withDurationHitExitCode(int durationHitExitCode) {
        this.durationHitExitCode = durationHitExitCode;
        return this;
    }

    /**
     * Extra time, in seconds, that Camel Main waits on top of shutdownTimeout for CamelContext to stop, when the JVM is
     * shutting down (such as on SIGTERM). shutdownTimeout is for the graceful shutdown of the routes, and the extra
     * time for the other services.
     */
    public MainConfigurationProperties withExtraShutdownTimeout(int extraShutdownTimeout) {
        this.extraShutdownTimeout = extraShutdownTimeout;
        return this;
    }

    /**
     * Package name to use as base (offset) for classpath scanning of RouteBuilder, org.apache.camel.TypeConverter,
     * CamelConfiguration classes, and also classes annotated with org.apache.camel.Converter, or
     * org.apache.camel.BindToRegistry. If you are using Spring Boot then it is instead recommended to use Spring Boots
     * component scanning and annotate your route builder classes with Component. In other words only use this for Camel
     * Main in standalone mode.
     */
    public MainConfigurationProperties withBasePackageScan(String basePackageScan) {
        this.basePackageScan = basePackageScan;
        return this;
    }

    /**
     * Whether base package scan is enabled.
     */
    public MainConfigurationProperties withBasePackageScanEnabled(boolean basePackageScanEnabled) {
        this.basePackageScanEnabled = basePackageScanEnabled;
        return this;
    }

    /**
     * Whether to enable virtual threads when creating thread pools. When enabled, Camel will use virtual threads
     * instead of platform threads for its thread pools. This can also be enabled via the JVM system property
     * camel.threads.virtual.enabled=true. This option must be read early during bootstrap, so it is set as a system
     * property before thread pools are created.
     */
    public MainConfigurationProperties withVirtualThreadsEnabled(boolean virtualThreadsEnabled) {
        this.virtualThreadsEnabled = virtualThreadsEnabled;
        return this;
    }

    // fluent builders - main listener
    // --------------------------------------------------------------

    /**
     * Sets classes names that will be used for {@link MainListener} that makes it possible to do custom logic during
     * starting and stopping camel-main.
     */
    public MainConfigurationProperties withMainListeners(String listeners) {
        if (this.mainListenerClasses == null) {
            this.mainListenerClasses = "";
        }
        if (this.mainListenerClasses.isEmpty()) {
            this.mainListenerClasses = listeners;
        } else {
            this.mainListenerClasses = "," + listeners;
        }
        return this;
    }

    /**
     * Adds main listener object to the known list of listener objects.
     */
    @SuppressWarnings("unchecked")
    public MainConfigurationProperties withMainListeners(
            Class<? extends MainListener>... listeners) {
        addMainListenerClass(listeners);
        return this;
    }

    /**
     * Adds main listener object to the known list of listener objects.
     */
    public MainConfigurationProperties withMainListeners(List<MainListener> listeners) {
        setMainListeners(listeners);
        return this;
    }

    // fluent builders - configurations
    // --------------------------------------------------------------

    /**
     * Adds classes names that will be used to configure the camel context as example by providing custom beans through
     * {@link org.apache.camel.BindToRegistry} annotation.
     */
    public MainConfigurationProperties withConfigurations(String configurations) {
        if (this.configurationClasses == null) {
            this.configurationClasses = "";
        }
        if (this.configurationClasses.isEmpty()) {
            this.configurationClasses = configurations;
        } else {
            this.configurationClasses = "," + configurations;
        }
        return this;
    }

    /**
     * Adds a configuration class to the known list of configurations classes.
     */
    @SuppressWarnings("unchecked")
    public MainConfigurationProperties withConfigurations(
            Class<? extends CamelConfiguration>... configuration) {
        addConfigurationClass(configuration);
        return this;
    }

    /**
     * Sets the configuration objects used to configure the camel context.
     */
    public MainConfigurationProperties withConfigurations(List<CamelConfiguration> configurations) {
        setConfigurations(configurations);
        return this;
    }

    // fluent  builder - routes builders
    // --------------------------------------------------------------

    /**
     * Sets classes names that implement RoutesBuilder.
     */
    public MainConfigurationProperties withRoutesBuilderClasses(String builders) {
        setRoutesBuilderClasses(builders);
        return this;
    }

    /**
     * Sets the RoutesBuilder instances.
     */
    public MainConfigurationProperties withRoutesBuilders(List<RoutesBuilder> builders) {
        setRoutesBuilders(builders);
        return this;
    }

    /**
     * Add an additional {@link RoutesBuilder} object to the known list of builders.
     */
    public MainConfigurationProperties withAdditionalRoutesBuilder(RoutesBuilder builder) {
        addRoutesBuilder(builder);
        return this;
    }

    /**
     * Add an additional {@link RoutesBuilder} class to the known list of builders.
     */
    public MainConfigurationProperties withAdditionalRoutesBuilder(Class... builders) {
        addRoutesBuilder(builders);
        return this;
    }

    /**
     * Add an additional {@link LambdaRouteBuilder} object to the known list of builders.
     */
    public MainConfigurationProperties withAdditionalLambdaRouteBuilder(LambdaRouteBuilder builder) {
        addLambdaRouteBuilder(builder);
        return this;
    }
}
