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

import org.apache.camel.spi.BootstrapCloseable;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;

/**
 * Global configuration for Micrometer Metrics.
 */
@Configurer(extended = true)
public class MetricsConfigurationProperties implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    @Metadata(description = "Whether to enable Micrometer metrics, with camel-micrometer-prometheus, which must be on the"
                            + " classpath. Setting any other camel.metrics option also enables it, unless this option is"
                            + " false.")
    private boolean enabled;

    @Metadata(defaultValue = "default", enums = "default,legacy",
              description = "The naming style of the metrics: default uses the Micrometer naming convention (such as"
                            + " camel.exchanges.total), legacy uses the older names in camel case (such as"
                            + " CamelExchangesTotal).")
    private String namingStrategy;

    @Metadata(defaultValue = "true",
              description = "Whether to capture the processing times and the exchange counts of the routes and the"
                            + " CamelContext, with the MicrometerRoutePolicyFactory. routePolicyLevel selects which of them.")
    private boolean enableRoutePolicy = true;

    @Metadata(defaultValue = "all", enums = "all,route,context",
              description = "Which metrics the route policy captures: all (the CamelContext and each route), context (only"
                            + " the CamelContext) or route (only each route).")
    private String routePolicyLevel = "all";

    @Metadata(description = "Whether to capture the processing time of each node of the routes, with the"
                            + " MicrometerMessageHistoryFactory, which also turns on message history. With many routes and"
                            + " nodes this creates many metrics, so it is off by default.")
    private boolean enableMessageHistory;

    @Metadata(defaultValue = "true",
              description = "Whether to capture metrics of the exchange events, with the MicrometerExchangeEventNotifier:"
                            + " the time taken to process an exchange and to send it to each endpoint, the inflight exchanges"
                            + " of each route and the timestamp of the last exchange.")
    private boolean enableExchangeEventNotifier = true;

    @Metadata(defaultValue = "true",
              description = "Whether the endpointName tag of the exchange event metrics holds the endpoint URI without its"
                            + " query parameters (true) or the full URI (false). The full URI can create many tags, for"
                            + " example with a dynamic to (toD), which computes a URI for each message.")
    private boolean baseEndpointURIExchangeEventNotifier = true;

    @Metadata(defaultValue = "true", description = "Whether to record the last exchange processed timestamp as a Gauge metric"
                                                   + " (camel.exchanges.last.timestamp). Set to false to disable this metric entirely.")
    private boolean recordLastExchangeTimestamp = true;

    @Metadata(defaultValue = "true",
              description = "Whether to capture the number of routes added, running and reloaded, with the"
                            + " MicrometerRouteEventNotifier.")
    private boolean enableRouteEventNotifier = true;

    @Metadata(defaultValue = "false",
              description = "Whether to capture metrics of the thread pools that Camel creates, by wrapping its thread pool"
                            + " factory with an InstrumentedThreadPoolFactory.")
    private boolean enableInstrumentedThreadPoolFactory;

    @Metadata(defaultValue = "true",
              description = "Whether to remove the metrics of the routes (the Camel metrics with a routeId tag, except the"
                            + " camel.exchanges ones) when routes are reloaded, such as when the Camel CLI reloads changed"
                            + " routes.")
    private boolean clearOnReload = true;

    @Metadata(defaultValue = "false",
              description = "Skip the evaluation of app.info metric which contains runtime provider information (default,"
                            + " false).")
    private boolean skipCamelInfo = false;

    @Metadata(defaultValue = "false",
              description = "Whether to log the metrics when the application shuts down. This option works independently of"
                            + " enableExchangeEventNotifier: the shutdown dump is produced even when the exchange event"
                            + " notifier is disabled.")
    private boolean logMetricsOnShutdown = false;

    @Metadata(defaultValue = "json", enums = "json,prometheus",
              description = "Format used to log metrics when application is shutting down. Either json (default) or"
                            + " prometheus format.")
    private String logMetricsOnShutdownFormat = "json";

    @Metadata(defaultValue = "0.0.4", enums = "0.0.4,1.0.0",
              description = "The Prometheus text format of the scrape response: 0.0.4 (text/plain; version=0.0.4) or 1.0.0"
                            + " (OpenMetrics, application/openmetrics-text; version=1.0.0). A client that asks for"
                            + " application/openmetrics-text in its Accept header gets 1.0.0.")
    private String textFormatVersion = "0.0.4";

    @Metadata(description = "Micrometer binders to add, separated by commas, named after the binder class in dash case"
                            + " without the Metrics suffix: class-loader, commons-object-pool2, file-descriptor,"
                            + " jvm-compilation, jvm-gc, jvm-heap-pressure, jvm-info, jvm-memory, jvm-thread,"
                            + " jvm-thread-deadlock, log4j2, logback, processor and uptime. A name that matches no binder is"
                            + " logged as a warning and ignored.")
    private String binders;

    @Metadata(description = "The metrics to log on shutdown, separated by commas; all metrics when not set. A filter with a"
                            + " wildcard, such as camel.exchanges.*, matches every metric whose name contains the filter"
                            + " without the wildcard; other filters must equal the name.")
    private String logMetricsOnShutdownFilters;

    @Metadata(defaultValue = "/observe/metrics",
              description = "The path of the HTTP endpoint for Prometheus scraping, on the management HTTP server"
                            + " (camel.management.port), served when camel.management.metricsEnabled is true.")
    private String path = "/observe/metrics";

    public MetricsConfigurationProperties(MainConfigurationProperties parent) {
        this.parent = parent;
    }

    public MainConfigurationProperties end() {
        return parent;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Whether to enable Micrometer metrics, with camel-micrometer-prometheus, which must be on the classpath. Setting
     * any other camel.metrics option also enables it, unless this option is false.
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getNamingStrategy() {
        return namingStrategy;
    }

    /**
     * The naming style of the metrics: default uses the Micrometer naming convention (such as camel.exchanges.total),
     * legacy uses the older names in camel case (such as CamelExchangesTotal).
     */
    public void setNamingStrategy(String namingStrategy) {
        this.namingStrategy = namingStrategy;
    }

    public boolean isEnableRoutePolicy() {
        return enableRoutePolicy;
    }

    /**
     * Whether to capture the processing times and the exchange counts of the routes and the CamelContext, with the
     * MicrometerRoutePolicyFactory. routePolicyLevel selects which of them.
     */
    public void setEnableRoutePolicy(boolean enableRoutePolicy) {
        this.enableRoutePolicy = enableRoutePolicy;
    }

    public String getRoutePolicyLevel() {
        return routePolicyLevel;
    }

    /**
     * Which metrics the route policy captures: all (the CamelContext and each route), context (only the CamelContext)
     * or route (only each route).
     */
    public void setRoutePolicyLevel(String routePolicyLevel) {
        this.routePolicyLevel = routePolicyLevel;
    }

    public boolean isEnableMessageHistory() {
        return enableMessageHistory;
    }

    /**
     * Whether to capture the processing time of each node of the routes, with the MicrometerMessageHistoryFactory,
     * which also turns on message history. With many routes and nodes this creates many metrics, so it is off by
     * default.
     */
    public void setEnableMessageHistory(boolean enableMessageHistory) {
        this.enableMessageHistory = enableMessageHistory;
    }

    public boolean isEnableExchangeEventNotifier() {
        return enableExchangeEventNotifier;
    }

    /**
     * Whether to capture metrics of the exchange events, with the MicrometerExchangeEventNotifier: the time taken to
     * process an exchange and to send it to each endpoint, the inflight exchanges of each route and the timestamp of
     * the last exchange.
     */
    public void setEnableExchangeEventNotifier(boolean enableExchangeEventNotifier) {
        this.enableExchangeEventNotifier = enableExchangeEventNotifier;
    }

    public boolean isBaseEndpointURIExchangeEventNotifier() {
        return baseEndpointURIExchangeEventNotifier;
    }

    /**
     * Whether the endpointName tag of the exchange event metrics holds the endpoint URI without its query parameters
     * (true) or the full URI (false). The full URI can create many tags, for example with a dynamic to (toD), which
     * computes a URI for each message.
     */
    public void setBaseEndpointURIExchangeEventNotifier(boolean baseEndpointURIExchangeEventNotifier) {
        this.baseEndpointURIExchangeEventNotifier = baseEndpointURIExchangeEventNotifier;
    }

    public boolean isRecordLastExchangeTimestamp() {
        return recordLastExchangeTimestamp;
    }

    /**
     * Whether to record the last exchange processed timestamp as a Gauge metric (camel.exchanges.last.timestamp). Set
     * to false to disable this metric entirely.
     */
    public void setRecordLastExchangeTimestamp(boolean recordLastExchangeTimestamp) {
        this.recordLastExchangeTimestamp = recordLastExchangeTimestamp;
    }

    public boolean isEnableRouteEventNotifier() {
        return enableRouteEventNotifier;
    }

    /**
     * Whether to capture the number of routes added, running and reloaded, with the MicrometerRouteEventNotifier.
     */
    public void setEnableRouteEventNotifier(boolean enableRouteEventNotifier) {
        this.enableRouteEventNotifier = enableRouteEventNotifier;
    }

    public boolean isEnableInstrumentedThreadPoolFactory() {
        return enableInstrumentedThreadPoolFactory;
    }

    /**
     * Whether to capture metrics of the thread pools that Camel creates, by wrapping its thread pool factory with an
     * InstrumentedThreadPoolFactory.
     */
    public void setEnableInstrumentedThreadPoolFactory(boolean enableInstrumentedThreadPoolFactory) {
        this.enableInstrumentedThreadPoolFactory = enableInstrumentedThreadPoolFactory;
    }

    public boolean isClearOnReload() {
        return clearOnReload;
    }

    /**
     * Whether to remove the metrics of the routes (the Camel metrics with a routeId tag, except the camel.exchanges
     * ones) when routes are reloaded, such as when the Camel CLI reloads changed routes.
     */
    public void setClearOnReload(boolean clearOnReload) {
        this.clearOnReload = clearOnReload;
    }

    public boolean isSkipCamelInfo() {
        return skipCamelInfo;
    }

    /**
     * Skip the evaluation of app.info metric which contains runtime provider information (default, false).
     */
    public void setSkipCamelInfo(boolean skipCamelInfo) {
        this.skipCamelInfo = skipCamelInfo;
    }

    public boolean isLogMetricsOnShutdown() {
        return logMetricsOnShutdown;
    }

    /**
     * Whether to log the metrics when the application shuts down. This option works independently of
     * enableExchangeEventNotifier: the shutdown dump is produced even when the exchange event notifier is disabled.
     */
    public void setLogMetricsOnShutdown(boolean logMetricsOnShutdown) {
        this.logMetricsOnShutdown = logMetricsOnShutdown;
    }

    public String getLogMetricsOnShutdownFormat() {
        return logMetricsOnShutdownFormat;
    }

    /**
     * Format used to log metrics when application is shutting down. Either json (default) or prometheus format.
     */
    public void setLogMetricsOnShutdownFormat(String logMetricsOnShutdownFormat) {
        this.logMetricsOnShutdownFormat = logMetricsOnShutdownFormat;
    }

    public String getTextFormatVersion() {
        return textFormatVersion;
    }

    /**
     * The Prometheus text format of the scrape response: 0.0.4 (text/plain; version=0.0.4) or 1.0.0 (OpenMetrics,
     * application/openmetrics-text; version=1.0.0). A client that asks for application/openmetrics-text in its Accept
     * header gets 1.0.0.
     */
    public void setTextFormatVersion(String textFormatVersion) {
        this.textFormatVersion = textFormatVersion;
    }

    public String getBinders() {
        return binders;
    }

    /**
     * Micrometer binders to add, separated by commas, named after the binder class in dash case without the Metrics
     * suffix: class-loader, commons-object-pool2, file-descriptor, jvm-compilation, jvm-gc, jvm-heap-pressure,
     * jvm-info, jvm-memory, jvm-thread, jvm-thread-deadlock, log4j2, logback, processor and uptime. A name that matches
     * no binder is logged as a warning and ignored.
     */
    public void setBinders(String binders) {
        this.binders = binders;
    }

    public String getLogMetricsOnShutdownFilters() {
        return logMetricsOnShutdownFilters;
    }

    /**
     * The metrics to log on shutdown, separated by commas; all metrics when not set. A filter with a wildcard, such as
     * camel.exchanges.*, matches every metric whose name contains the filter without the wildcard; other filters must
     * equal the name.
     */
    public void setLogMetricsOnShutdownFilters(String logMetricsOnShutdownFilters) {
        this.logMetricsOnShutdownFilters = logMetricsOnShutdownFilters;
    }

    public String getPath() {
        return path;
    }

    /**
     * The path of the HTTP endpoint for Prometheus scraping, on the management HTTP server (camel.management.port),
     * served when camel.management.metricsEnabled is true.
     */
    public void setPath(String path) {
        this.path = path;
    }

    @Override
    public void close() {
        parent = null;
    }

    /**
     * Whether to capture the processing times and the exchange counts of the routes and the CamelContext, with the
     * MicrometerRoutePolicyFactory. routePolicyLevel selects which of them.
     */
    public MetricsConfigurationProperties withEnableRoutePolicy(boolean enableRoutePolicy) {
        this.enableRoutePolicy = enableRoutePolicy;
        return this;
    }

    /**
     * Which metrics the route policy captures: all (the CamelContext and each route), context (only the CamelContext)
     * or route (only each route).
     */
    public MetricsConfigurationProperties withRoutePolicyLevel(String routePolicyLevel) {
        this.routePolicyLevel = routePolicyLevel;
        return this;
    }

    /**
     * Whether to enable Micrometer metrics, with camel-micrometer-prometheus, which must be on the classpath. Setting
     * any other camel.metrics option also enables it, unless this option is false.
     */
    public MetricsConfigurationProperties withEnabled(boolean enabled) {
        this.enabled = enabled;
        return this;
    }

    /**
     * The naming style of the metrics: default uses the Micrometer naming convention (such as camel.exchanges.total),
     * legacy uses the older names in camel case (such as CamelExchangesTotal).
     */
    public MetricsConfigurationProperties withNamingStrategy(String namingStrategy) {
        this.namingStrategy = namingStrategy;
        return this;
    }

    /**
     * Whether to capture the processing time of each node of the routes, with the MicrometerMessageHistoryFactory,
     * which also turns on message history. With many routes and nodes this creates many metrics, so it is off by
     * default.
     */
    public MetricsConfigurationProperties withEnableMessageHistory(boolean enableMessageHistory) {
        this.enableMessageHistory = enableMessageHistory;
        return this;
    }

    /**
     * Whether to capture metrics of the exchange events, with the MicrometerExchangeEventNotifier: the time taken to
     * process an exchange and to send it to each endpoint, the inflight exchanges of each route and the timestamp of
     * the last exchange.
     */
    public MetricsConfigurationProperties withEnableExchangeEventNotifier(boolean enableExchangeEventNotifier) {
        this.enableExchangeEventNotifier = enableExchangeEventNotifier;
        return this;
    }

    /**
     * Set whether to enable the MicrometerRouteEventNotifier for capturing metrics on the total number of routes and
     * total number of routes running.
     */
    public MetricsConfigurationProperties witheEnableRouteEventNotifier(boolean enableRouteEventNotifier) {
        this.enableRouteEventNotifier = enableRouteEventNotifier;
        return this;
    }

    /**
     * Whether to capture metrics of the thread pools that Camel creates, by wrapping its thread pool factory with an
     * InstrumentedThreadPoolFactory.
     */
    public MetricsConfigurationProperties withEnableInstrumentedThreadPoolFactory(boolean enableInstrumentedThreadPoolFactory) {
        this.enableInstrumentedThreadPoolFactory = enableInstrumentedThreadPoolFactory;
        return this;
    }

    /**
     * Whether to remove the metrics of the routes (the Camel metrics with a routeId tag, except the camel.exchanges
     * ones) when routes are reloaded, such as when the Camel CLI reloads changed routes.
     */
    public MetricsConfigurationProperties withClearOnReload(boolean clearOnReload) {
        this.clearOnReload = clearOnReload;
        return this;
    }

    /**
     * Skip the evaluation of app.info metric which contains runtime provider information (default, false).
     */
    public MetricsConfigurationProperties withSkipCamelInfo(boolean skipCamelInfo) {
        this.skipCamelInfo = skipCamelInfo;
        return this;
    }

    /**
     * Whether to log the metrics when the application shuts down. This option works independently of
     * enableExchangeEventNotifier: the shutdown dump is produced even when the exchange event notifier is disabled.
     */
    public MetricsConfigurationProperties withLogMetricsOnShutdown(boolean logMetricsOnShutdown) {
        this.logMetricsOnShutdown = logMetricsOnShutdown;
        return this;
    }

    /**
     * Format used to log metrics when application is shutting down. Either json (default) or prometheus format.
     */
    public MetricsConfigurationProperties withLogMetricsOnShutdownFormat(String logMetricsOnShutdownFormat) {
        this.logMetricsOnShutdownFormat = logMetricsOnShutdownFormat;
        return this;
    }

    /**
     * The Prometheus text format of the scrape response: 0.0.4 (text/plain; version=0.0.4) or 1.0.0 (OpenMetrics,
     * application/openmetrics-text; version=1.0.0). A client that asks for application/openmetrics-text in its Accept
     * header gets 1.0.0.
     */
    public MetricsConfigurationProperties withTextFormatVersion(String textFormatVersion) {
        this.textFormatVersion = textFormatVersion;
        return this;
    }

    /**
     * Micrometer binders to add, separated by commas, named after the binder class in dash case without the Metrics
     * suffix: class-loader, commons-object-pool2, file-descriptor, jvm-compilation, jvm-gc, jvm-heap-pressure,
     * jvm-info, jvm-memory, jvm-thread, jvm-thread-deadlock, log4j2, logback, processor and uptime. A name that matches
     * no binder is logged as a warning and ignored.
     */
    public MetricsConfigurationProperties withBinders(String binders) {
        this.binders = binders;
        return this;
    }

    /**
     * The metrics to log on shutdown, separated by commas; all metrics when not set. A filter with a wildcard, such as
     * camel.exchanges.*, matches every metric whose name contains the filter without the wildcard; other filters must
     * equal the name.
     */
    public MetricsConfigurationProperties withLogMetricsOnShutdownFilters(String logMetricsOnShutdownFilters) {
        this.logMetricsOnShutdownFilters = logMetricsOnShutdownFilters;
        return this;
    }

    /**
     * Whether to record the last exchange processed timestamp as a Gauge metric (camel.exchanges.last.timestamp). Set
     * to false to disable this metric entirely.
     */
    public MetricsConfigurationProperties withRecordLastExchangeTimestamp(boolean recordLastExchangeTimestamp) {
        this.recordLastExchangeTimestamp = recordLastExchangeTimestamp;
        return this;
    }

}
