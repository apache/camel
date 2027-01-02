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

import java.util.HashMap;
import java.util.Map;

import org.apache.camel.LoggingLevel;
import org.apache.camel.ManagementMBeansLevel;
import org.apache.camel.ManagementStatisticsLevel;
import org.apache.camel.StartupSummaryLevel;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.Tracer;

/**
 * Common set of configuration options used by Camel Main, Camel Spring Boot and other runtimes.
 */
public abstract class DefaultConfigurationProperties<T> {

    @Metadata(description = "Sets the name of the CamelContext.")
    private String name;

    @Metadata(description = "Sets the description (intended for humans) of the Camel application.")
    private String description;

    @Metadata(enums = "dev,test,prod",
              description = "The Camel profile to run with: dev, test or prod. The dev profile turns on developer features"
                            + " by default, such as the developer console, tracing on standby, message history and extra"
                            + " runtime statistics, which add a little overhead. In Camel Main the prod profile sets the"
                            + " security policy (camel.security.policy) to fail, and Camel Main also loads"
                            + " classpath:application-{profile}.properties when it exists. When not set, no profile is active.")
    private String profile;

    @Metadata(defaultValue = "Default", enums = "Verbose,Default,Brief,Oneline,Off",
              description = "Controls the level of information logged during startup (and shutdown) of CamelContext.")
    private StartupSummaryLevel startupSummaryLevel;

    @Metadata(description = "How long, in seconds, to run before Camel stops: the JVM shuts down, or only the routes stop"
                            + " when durationMaxAction is stop. Use -1 to stop right after startup. The default 0 runs until"
                            + " Camel is stopped.")
    private int durationMaxSeconds;

    @Metadata(description = "How long to run before Camel stops, as a duration with a time unit such as 15s, 2m or 1h (a"
                            + " plain number is seconds). An alias of durationMaxSeconds that accepts a unit;"
                            + " durationMaxAction decides whether the JVM shuts down or only the routes stop.")
    private String duration;

    @Metadata(description = "How long, in seconds, Camel can be idle (no message created or completed, and no inflight"
                            + " message) before it stops: the JVM shuts down, or only the routes stop when durationMaxAction"
                            + " is stop. The default 0 turns this off.")
    private int durationMaxIdleSeconds;

    @Metadata(description = "How many messages (completed or failed exchanges) to process before Camel stops: the JVM shuts"
                            + " down, or only the routes stop when durationMaxAction is stop. The default 0 turns this off.")
    private int durationMaxMessages;

    @Metadata(defaultValue = "shutdown", enums = "shutdown,stop",
              description = "Controls whether the Camel application should shutdown the JVM, or stop all routes, when"
                            + " duration max is triggered.")
    private String durationMaxAction = "shutdown";

    @Metadata(description = "Timeout in seconds to graceful shutdown all the Camel routes.")
    private int shutdownTimeout = 45;

    @Metadata(description = "Whether Camel should try to suppress logging during shutdown and timeout was triggered, meaning"
                            + " forced shutdown is happening. And during forced shutdown we want to avoid logging"
                            + " errors/warnings et all in the logs as a side-effect of the forced timeout. Notice the suppress"
                            + " is a best effort as there may still be some logs coming from 3rd party libraries and whatnot,"
                            + " which Camel cannot control. This option is default false.")
    private boolean shutdownSuppressLoggingOnTimeout;

    @Metadata(description = "Whether to force the shutdown of the routes whose consumers did not stop within"
                            + " shutdownTimeout. When false, those routes are left running, and are halted abruptly when"
                            + " CamelContext has been shut down.")
    private boolean shutdownNowOnTimeout = true;

    @Metadata(description = "Sets whether routes should be shutdown in reverse or the same order as they were started.")
    private boolean shutdownRoutesInReverseOrder = true;

    @Metadata(description = "Whether to log, at INFO level, the inflight exchanges that are still running when a graceful"
                            + " shutdown times out (otherwise they are only logged at DEBUG level). This requires"
                            + " inflightRepositoryBrowseEnabled to be enabled.")
    private boolean shutdownLogInflightExchangesOnTimeout = true;

    @Metadata(description = "Sets whether the inflight repository should allow browsing each inflight exchange. This is by"
                            + " default disabled as there is a very slight performance overhead when enabled.")
    private boolean inflightRepositoryBrowseEnabled;

    @Metadata(description = "Comma-separated locations of additional properties files to load from the file system (not the"
                            + " classpath), each a directory with a file name pattern such as /var/app/secret/*.properties."
                            + " Their properties take precedence over the application properties, except the camel.main"
                            + " options, which are already applied. Use it for configuration mounted in containers, such as"
                            + " secrets.")
    private String fileConfigurations;

    @Metadata(description = "Whether JMX management is enabled (requires camel-management on the classpath).")
    private boolean jmxEnabled = true;

    @Metadata(enums = "classic,default,short,simple,off", defaultValue = "default",
              description = "The UUID generator Camel uses for the ids of exchanges, messages and other objects: default (32"
                            + " characters), short (16 characters), classic (32 characters or longer, as in Camel 2.x), simple"
                            + " (an incrementing counter, unique only within the CamelContext), or off (no ids for exchanges,"
                            + " only for performance profiling).")
    private String uuidGenerator = "default";

    @Metadata(description = "The maximum number of producers (one per endpoint) that the ProducerTemplate created by the"
                            + " runtime keeps in its cache. Only used by Camel Spring Boot, for the template beans that it"
                            + " creates. In Camel Main, set the global option CamelMaximumCachePoolSize instead, which is the"
                            + " default of all the producer and consumer caches.")
    private int producerTemplateCacheSize = 1000;

    @Metadata(description = "The maximum number of consumers (one per endpoint) that the ConsumerTemplate created by the"
                            + " runtime keeps in its cache. Only used by Camel Spring Boot, for the template bean that it"
                            + " creates. In Camel Main, set the global option CamelMaximumCachePoolSize instead, which is the"
                            + " default of all the producer and consumer caches.")
    private int consumerTemplateCacheSize = 1000;

    @Metadata(description = "Whether to load custom type converters by scanning classpath. This is used for backwards"
                            + " compatibility with Camel 2.x. It's recommended to migrate to use fast type converter loading"
                            + " by setting Converter(generateLoader = true) on your custom type converter classes.")
    private boolean loadTypeConverters;

    @Metadata(description = "Whether to load custom health checks by scanning the classpath for"
                            + " META-INF/services/org/apache/camel/health-check/*-check files.")
    private boolean loadHealthChecks;

    @Metadata(security = "insecure:dev",
              description = "Whether to enable developer console (requires camel-console on classpath). The developer"
                            + " console is only for assisting during development. This is NOT for production usage.")
    private boolean devConsoleEnabled;

    @Metadata(description = "Whether to support JBang style //DEPS to specify additional dependencies when running Camel CLI",
              deprecationNote = "//DEPS lines in route files are deprecated, and will be removed in a future release."
                                + " Declare the dependencies in application.properties (camel.jbang.dependencies) or"
                                + " with camel run --dep instead.")
    private boolean modeline;

    @Metadata(defaultValue = "true",
              description = "Whether to log a WARN when YAML DSL routes use compact (shorthand) notation instead of the"
                            + " canonical (explicit/normalized) form. The canonical style is recommended as it is more tooling"
                            + " and AI friendly. Use Camel CLI to normalize existing routes: camel validate normalize"
                            + " &lt;file&gt;")
    private boolean yamlDslCompactNotationWarn = true;

    @Metadata(description = "The maximum number of characters of the message body to include when Camel logs a message, such"
                            + " as in the log component and the error handler; a longer body is clipped. Use 0 for no limit"
                            + " (the maxChars option of the log component still applies to the whole log message), and -1 to"
                            + " not log the body at all. When not set, the default limit of each logger applies.")
    private int logDebugMaxChars;
    // 0 is a value of its own (no limit)
    private boolean logDebugMaxCharsConfigured;

    @Metadata(description = "Sets whether stream caching is enabled or not. While stream types (like StreamSource,"
                            + " InputStream and Reader) are commonly used in messaging for performance reasons, they also have"
                            + " an important drawback: they can only be read once. In order to be able to work with message"
                            + " content multiple times, the stream needs to be cached. Streams are cached in memory only (by"
                            + " default). If streamCachingSpoolEnabled=true, then, for large stream messages (over 128 KB by"
                            + " default) will be cached in a temporary file instead, and Camel will handle deleting the"
                            + " temporary file once the cached stream is no longer necessary. Default is true.")
    private boolean streamCachingEnabled = true;

    @Metadata(description = "Comma-separated class names of the message body types that may be stream cached (a subclass"
                            + " matches too); bodies of other types are not cached. When neither this nor"
                            + " streamCachingDenyClasses is set, every type that Camel can convert to a stream cache is"
                            + " cached.")
    private String streamCachingAllowClasses;

    @Metadata(description = "Comma-separated class names of the message body types that are not stream cached (a subclass"
                            + " matches too). It takes precedence over streamCachingAllowClasses.")
    private String streamCachingDenyClasses;

    @Metadata(description = "To enable stream caching spooling to disk. This means, for large stream messages (over 128 KB"
                            + " by default) will be cached in a temporary file instead, and Camel will handle deleting the"
                            + " temporary file once the cached stream is no longer necessary. Default is false.")
    private boolean streamCachingSpoolEnabled;

    @Metadata(description = "Sets the stream caching spool (temporary) directory to use for overflow and spooling to disk."
                            + " If no spool directory has been explicit configured, then a temporary directory is created in"
                            + " the java.io.tmpdir directory.")
    private String streamCachingSpoolDirectory;

    @Metadata(description = "Sets a stream caching cipher name to use when spooling to disk to write with encryption. By"
                            + " default the data is not encrypted.")
    private String streamCachingSpoolCipher;

    @Metadata(description = "Stream caching threshold in bytes when overflow to disk is activated. The default threshold is"
                            + " 128kb. Use -1 to disable overflow to disk.")
    private long streamCachingSpoolThreshold;

    @Metadata(description = "Sets a percentage (1-99) of used heap memory threshold to activate stream caching spooling to"
                            + " disk.")
    private int streamCachingSpoolUsedHeapMemoryThreshold;

    @Metadata(defaultValue = "Max", enums = "Committed,Max",
              description = "Which heap size the streamCachingSpoolUsedHeapMemoryThreshold percentage is taken of: Max (the"
                            + " maximum heap size, the default) or Committed (the heap memory the JVM has committed).")
    private String streamCachingSpoolUsedHeapMemoryLimit;

    @Metadata(description = "Sets whether if just any of the org.apache.camel.spi.StreamCachingStrategy.SpoolRule rules"
                            + " returns true then shouldSpoolCache(long) returns true, to allow spooling to disk. If this"
                            + " option is false, then all the org.apache.camel.spi.StreamCachingStrategy.SpoolRule must return"
                            + " true. The default value is false which means that all the rules must return true.")
    private boolean streamCachingAnySpoolRules;

    @Metadata(label = "advanced",
              description = "Sets custom rules (org.apache.camel.spi.StreamCachingStrategy.SpoolRule) for deciding when to"
                            + " spool to disk. Multiple rules can be separated by comma.")
    private String streamCachingSpoolRules;

    @Metadata(description = "The size in bytes of the buffers allocated for in-memory stream caches. The default is 16384.")
    private int streamCachingBufferSize;

    @Metadata(description = "Whether to remove stream caching temporary directory when stopping. This option is default"
                            + " true.")
    private boolean streamCachingRemoveSpoolDirectoryWhenStopping = true;

    @Metadata(description = "Sets whether stream caching statistics is enabled.")
    private boolean streamCachingStatisticsEnabled;

    @Metadata(description = "Sets whether message size observation is enabled (default is false). When enabled, Camel will"
                            + " compute the size of message body and headers (in bytes) per endpoint (for both IN and OUT"
                            + " directions) and make this available via JMX MBeans (min/max/mean body size and headers size).")
    private boolean messageSizeEnabled;

    @Metadata(description = "Sets whether type converter statistics is enabled. By default the type converter utilization"
                            + " statistics is disabled. Notice: If enabled then there is a slight performance impact under"
                            + " very heavy load.")
    private boolean typeConverterStatisticsEnabled;

    @Metadata(description = "Sets whether tracing is enabled or not. Default is false.")
    private boolean tracing;

    @Metadata(description = "Whether to set tracing on standby. If on standby then the tracer is installed and made"
                            + " available. Then the tracer can be enabled later at runtime via JMX or via"
                            + " Tracer#setEnabled(boolean).")
    private boolean tracingStandby;

    @Metadata(description = "Whether tracing should trace inner details from route templates (or kamelets). Turning this on"
                            + " increases the verbosity of tracing by including events from internal routes in the templates"
                            + " or kamelets. Default is false.")
    private boolean tracingTemplates;

    @Metadata(description = "Tracing pattern to match which node EIPs to trace. For example to match all To EIP nodes, use"
                            + " to*. The pattern matches by node and route id's Multiple patterns can be separated by comma.")
    private String tracingPattern;

    @Metadata(defaultValue = "%-4.4s [%-12.12s] [%-33.33s]",
              description = "To use a custom tracing logging format. The default format (arrow, routeId, label) is: %-4.4s"
                            + " [%-12.12s] [%-33.33s]")
    private String tracingLoggingFormat;

    @Metadata(description = "Whether to capture precise source location:line-number for all EIPs in Camel routes. Enabling"
                            + " this will impact parsing Java based routes (also Groovy etc.) on startup as this uses JDK"
                            + " StackTraceElement to calculate the location from the Camel route, which comes with a"
                            + " performance cost. This only impact startup, not the performance of the routes at runtime.")
    private boolean sourceLocationEnabled;

    @Metadata(description = "Sets whether message history is enabled or not. Default is false.")
    private boolean messageHistory;

    @Metadata(description = "Whether to mask sensitive values, such as passwords, in what the Log EIP and the log component"
                            + " log. A route or a log endpoint can override it. The default is false.")
    private boolean logMask;

    @Metadata(description = "Sets whether to log exhausted message body with message history. Default is false.")
    private boolean logExhaustedMessageBody;

    @Metadata(description = "The global name to use for Log EIP. The name is by default the routeId or the source:line if"
                            + " source location is enabled. You can also specify the name using tokens: ${class} - the logger"
                            + " class name (org.apache.camel.processor.LogProcessor) ${contextId} - the camel context id"
                            + " ${routeId} - the route id ${groupId} - the route group id ${nodeId} - the node id"
                            + " ${nodePrefixId} - the node prefix id ${source} - the source:line (source location must be"
                            + " enabled) ${source.name} - the source filename (source location must be enabled) ${source.line}"
                            + " - the source line number (source location must be enabled). For example to use the route and"
                            + " node id you can specify the name as: ${routeId}/${nodeId}")
    private String logName;

    @Metadata(description = "To configure the language to use for Log EIP. By default, the simple language is used. However,"
                            + " Camel also supports other languages such as groovy.")
    private String logLanguage;

    @Metadata(description = "Camel comes with a default set of sensitive keywords which are automatically masked. This"
                            + " option allows to add additional custom keywords to be masked as well. Multiple keywords can be"
                            + " separated by comma.")
    private String additionalSensitiveKeywords;

    @Metadata(description = "Whether Camel starts the routes automatically when it starts. When false, no route is started"
                            + " (CamelContext itself is always started), and you start the routes yourself, for example with"
                            + " CamelContext.getRouteController().startRoute(String). The default is true.")
    private boolean autoStartup = true;

    @Metadata(description = "Comma-separated patterns of the routes that are not started automatically when Camel starts. A"
                            + " pattern matches the route id or the endpoint URI of the route input, by exact match, wildcard"
                            + " or regular expression; for example kafka*,jms* excludes the routes that consume from Kafka or"
                            + " JMS.")
    private String autoStartupExcludePattern;

    @Metadata(description = "Sets whether to allow access to the original message from Camel's error handler, or from"
                            + " org.apache.camel.spi.UnitOfWork.getOriginalInMessage(). Turning this off can optimize"
                            + " performance, as defensive copy of the original message is not needed. Default is false.")
    private boolean allowUseOriginalMessage;

    @Metadata(description = "Whether to use case sensitive or insensitive headers. Important: When using case sensitive"
                            + " (this is set to false). Then the map is case sensitive which means headers such as"
                            + " content-type and Content-Type are two different keys which can be a problem for some protocols"
                            + " such as HTTP based, which rely on case insensitive headers. However case sensitive"
                            + " implementations can yield faster performance. Therefore use case sensitive implementation with"
                            + " care. Default is true.")
    private boolean caseInsensitiveHeaders = true;

    @Metadata(description = "Whether autowiring is enabled. This is used for automatic autowiring options (the option must"
                            + " be marked as autowired) by looking up in the registry to find if there is a single instance of"
                            + " matching type, which then gets configured on the component. This can be used for automatic"
                            + " configuring JDBC data sources, JMS connection factories, AWS Clients, etc. Default is true.")
    private boolean autowiredEnabled = true;

    @Metadata(description = "Sets whether endpoint runtime statistics is enabled (gathers runtime usage of each incoming and"
                            + " outgoing endpoints). The default value is false.")
    private boolean endpointRuntimeStatisticsEnabled;

    @Metadata(description = "Sets whether Camel load (inflight messages, not cpu) statistics is enabled (something like the"
                            + " unix load average). The statistics requires to have camel-management on the classpath as JMX"
                            + " is required. The default value is false.")
    private boolean loadStatisticsEnabled;

    @Metadata(description = "Whether the producer should be started lazy (on the first message). By starting lazy you can"
                            + " use this to allow CamelContext and routes to startup in situations where a producer may"
                            + " otherwise fail during starting and cause the route to fail being started. By deferring this"
                            + " startup to be lazy then the startup failure can be handled during routing messages via Camel's"
                            + " routing error handlers. Beware that when the first message is processed then creating and"
                            + " starting the producer may take a little time and prolong the total processing time of the"
                            + " processing. The default value is false.")
    private boolean endpointLazyStartProducer;

    @Metadata(description = "Allows for bridging the consumer to the Camel routing Error Handler, which means any exceptions"
                            + " occurred while the consumer is trying to pickup incoming messages, or the likes, will now be"
                            + " processed as a message and handled by the routing Error Handler. By default the consumer will"
                            + " use the org.apache.camel.spi.ExceptionHandler to deal with exceptions, that will be logged at"
                            + " WARN/ERROR level and ignored. The default value is false.")
    private boolean endpointBridgeErrorHandler;

    @Metadata(description = "Whether to enable using data type on Camel messages. Data type are automatic turned on if one"
                            + " or more routes has been explicit configured with input and output types. Otherwise data type"
                            + " is default off.")
    private boolean useDataType;

    @Metadata(description = "Whether to set the breadcrumbId header on each incoming message that does not have one, to the"
                            + " exchange id, so the message can be tracked across routes and systems. The default is false.")
    private boolean useBreadcrumb;

    @Metadata(description = "Can be used to turn off bean post processing. Be careful to turn this off, as this means that"
                            + " beans that use Camel annotations such as org.apache.camel.EndpointInject,"
                            + " org.apache.camel.ProducerTemplate, org.apache.camel.Produce, org.apache.camel.Consume etc will"
                            + " not be injected and in use. Turning this off should only be done if you are sure you do not"
                            + " use any of these Camel features. Not all runtimes allow turning this off. The default value is"
                            + " true (enabled).")
    private boolean beanPostProcessorEnabled = true;

    @Metadata(defaultValue = "Default", enums = "ContextOnly,RoutesOnly,Default",
              description = "Which Camel objects are registered as JMX MBeans: ContextOnly (only the CamelContext),"
                            + " RoutesOnly (the CamelContext and the routes) or Default (the CamelContext, the routes and the"
                            + " processors).")
    private ManagementMBeansLevel jmxManagementMBeansLevel = ManagementMBeansLevel.Default;

    @Metadata(defaultValue = "Default", enums = "Extended,Default,RoutesOnly,Off",
              description = "The level of the JMX performance statistics: Extended (additional statistics), Default (the"
                            + " CamelContext, routes and processors), RoutesOnly (only the CamelContext and routes) or Off.")
    private ManagementStatisticsLevel jmxManagementStatisticsLevel = ManagementStatisticsLevel.Default;

    @Metadata(description = "The pattern for the name of the CamelContext in its JMX object names. Tokens: #name# and"
                            + " #camelId# (the CamelContext name) and #counter# (an incrementing counter). The default is"
                            + " #name#.")
    private String jmxManagementNamePattern = "#name#";

    @Metadata(description = "Whether to allow updating routes at runtime via JMX using the ManagedRouteMBean. This is"
                            + " disabled by default, but can be enabled for development and troubleshooting purposes, such as"
                            + " updating routes in an existing running Camel via JMX and other tools.")
    private boolean jmxUpdateRouteEnabled;

    @Metadata(description = "Whether routes created by Kamelets should be registered for JMX management. Enabling this"
                            + " allows to have fine-grained monitoring and management of every route created via Kamelets."
                            + " This is default disabled as a Kamelet is intended as a component (black-box) and its"
                            + " implementation details as Camel route makes the overall management and monitoring of Camel"
                            + " applications more verbose. During development of Kamelets then enabling this will make it"
                            + " possible for developers to do fine-grained performance inspection and identify potential"
                            + " bottlenecks in the Kamelet routes. However, for production usage then keeping this disabled is"
                            + " recommended.")
    private boolean jmxManagementRegisterRoutesCreateByKamelet;

    @Metadata(description = "Whether routes created by route templates (not Kamelets) should be registered for JMX"
                            + " management. Enabling this allows to have fine-grained monitoring and management of every route"
                            + " created via route templates. This is default enabled (unlike Kamelets) as routes created via"
                            + " templates is regarded as standard routes, and should be available for management and"
                            + " monitoring.")
    private boolean jmxManagementRegisterRoutesCreateByTemplate = true;

    @Metadata(description = "Whether to include timestamps for all emitted Camel Events. Enabling this allows to know"
                            + " fine-grained at what time each event was emitted, which can be used for reporting to report"
                            + " exactly the time of the events. This is by default false to avoid the overhead of including"
                            + " this information.")
    private boolean camelEventsTimestampEnabled;
    @Deprecated(since = "4.19.0")
    @Metadata(description = "To turn on MDC logging (deprecated, use camel-mdc component instead)")
    private boolean useMdcLogging;
    @Deprecated(since = "4.19.0")
    @Metadata(description = "Sets the pattern used for determine which custom MDC keys to propagate during message routing"
                            + " when the routing engine continues routing asynchronously for the given message. Setting this"
                            + " pattern to * will propagate all custom keys. Or setting the pattern to foo*,bar* will"
                            + " propagate any keys starting with either foo or bar. Notice that a set of standard Camel MDC"
                            + " keys are always propagated which starts with camel. as key name. The match rules are applied"
                            + " in this order (case insensitive): 1. exact match, returns true 2. wildcard match (pattern ends"
                            + " with a * and the name starts with the pattern), returns true 3. regular expression match,"
                            + " returns true 4. otherwise returns false Deprecated, use camel-mdc component instead")
    private String mdcLoggingKeysPattern;

    @Metadata(description = "Sets the thread name pattern used for creating the full thread name. The default pattern is:"
                            + " Camel (#camelId#) thread ##counter# - #name# Where #camelId# is the name of the CamelContext."
                            + " and #counter# is a unique incrementing counter. and #name# is the regular thread name. You can"
                            + " also use #longName# which is the long thread name which can includes endpoint parameters etc.")
    private String threadNamePattern;

    @Metadata(description = "Comma-separated patterns of the routes to include; a route that matches none of them is not"
                            + " added. A pattern matches the route id or the endpoint URI of the route input, by exact match,"
                            + " wildcard or regular expression; for example foo* includes the routes whose id starts with foo."
                            + " routeFilterExcludePattern takes precedence.")
    private String routeFilterIncludePattern;

    @Metadata(description = "Comma-separated patterns of the routes to exclude; a matching route is not added, for example"
                            + " jms:* excludes the routes that consume from JMS. A pattern matches the route id or the"
                            + " endpoint URI of the route input, by exact match, wildcard or regular expression. It takes"
                            + " precedence over routeFilterIncludePattern.")
    private String routeFilterExcludePattern;

    @Metadata(description = "Whether to log, at INFO level when Camel stops, how many times bean introspection (Java"
                            + " reflection) was used; otherwise it is logged at DEBUG level. The default is false.")
    private boolean beanIntrospectionExtendedStatistics;

    @Metadata(description = "Sets the logging level used by bean introspection, logging activity of its usage. The default"
                            + " is TRACE.")
    private LoggingLevel beanIntrospectionLoggingLevel;

    @Metadata(description = "Used for enabling context reloading. If enabled then Camel allow external systems such as"
                            + " security vaults (AWS secrets manager, etc.) to trigger refreshing Camel by updating property"
                            + " placeholders and reload all existing routes to take changes into effect.")
    private boolean contextReloadEnabled;

    @Metadata(description = "Whether the routes collector is enabled or not. When enabled Camel will auto-discover routes"
                            + " (RouteBuilder instances from the registry and also load additional routes from the file"
                            + " system). The routes collector is default enabled.")
    private boolean routesCollectorEnabled = true;

    @Metadata(description = "Whether the routes collector should ignore any errors during loading and compiling routes. This"
                            + " is only intended for development or tooling.")
    private boolean routesCollectorIgnoreLoadingError;

    @Metadata(label = "advanced",
              description = "Work directory for compiler. Can be used to write compiled classes or other resources.")
    private String compileWorkDir;

    @Metadata(description = "Used for inclusive filtering RouteBuilder classes which are collected from the registry or via"
                            + " classpath scanning. The exclusive filtering takes precedence over inclusive filtering. The"
                            + " pattern is using Ant-path style pattern. Multiple patterns can be specified separated by"
                            + " comma. For example to include all classes starting with Foo use: &#42;&#42;/Foo* To include"
                            + " all routes from a specific package use: com/mycompany/foo/&#42; To include all routes from a"
                            + " specific package and its sub-packages use double wildcards: com/mycompany/foo/&#42;&#42; And"
                            + " to include all routes from two specific packages use:"
                            + " com/mycompany/foo/&#42;,com/mycompany/stuff/&#42;")
    private String javaRoutesIncludePattern;

    @Metadata(description = "Used for exclusive filtering RouteBuilder classes which are collected from the registry or via"
                            + " classpath scanning. The exclusive filtering takes precedence over inclusive filtering. The"
                            + " pattern is using Ant-path style pattern. Multiple patterns can be specified separated by"
                            + " comma. For example to exclude all classes starting with Bar use: &#42;&#42;/Bar&#42; To"
                            + " exclude all routes from a specific package use: com/mycompany/bar/&#42; To exclude all routes"
                            + " from a specific package and its sub-packages use double wildcards:"
                            + " com/mycompany/bar/&#42;&#42; And to exclude all routes from two specific packages use:"
                            + " com/mycompany/bar/&#42;,com/mycompany/stuff/&#42;")
    private String javaRoutesExcludePattern;

    @Metadata(description = "Used for inclusive filtering of routes from directories. The exclusive filtering takes"
                            + " precedence over inclusive filtering. The pattern is using Ant-path style pattern. Multiple"
                            + " patterns can be specified separated by comma, as example, to include all the routes from a"
                            + " directory whose name contains foo use: &#42;&#42;/*foo*.")
    private String routesIncludePattern = "classpath:camel/*,classpath:camel-template/*,classpath:camel-rest/*";

    @Metadata(description = "Used for exclusive filtering of routes from directories. The exclusive filtering takes"
                            + " precedence over inclusive filtering. The pattern is using Ant-path style pattern. Multiple"
                            + " patterns can be specified separated by comma, as example, to exclude all the routes from a"
                            + " directory whose name contains foo use: &#42;&#42;/*foo*.")
    private String routesExcludePattern;

    @Metadata(description = "Used for enabling automatic routes reloading. If enabled then Camel will watch for file changes"
                            + " in the given reload directory, and trigger reloading routes if files are changed.")
    private boolean routesReloadEnabled;

    @Metadata(defaultValue = "src/main/resources/camel",
              description = "Directory to scan for route changes. Camel cannot scan the classpath, so this must be"
                            + " configured to a file directory. Development with Maven as build tool, you can configure the"
                            + " directory to be src/main/resources to scan for Camel routes in XML or YAML files.")
    private String routesReloadDirectory = "src/main/resources/camel";

    @Metadata(description = "Whether the directory to scan should include sub directories. Depending on the number of sub"
                            + " directories, then this can cause the JVM to startup slower as Camel uses the JDK file-watch"
                            + " service to scan for file changes.")
    private boolean routesReloadDirectoryRecursive;

    @Metadata(description = "Comma-separated Ant-style patterns of the files in the reload directory to watch for changes,"
                            + " such as *.yaml,*.xml (the default when not set). A pattern that starts with ! excludes what it"
                            + " matches, such as *,!inbox/** to watch every file except the files under the inbox folder.")
    private String routesReloadPattern;

    @Metadata(defaultValue = "true",
              description = "When reloading routes should all existing routes be stopped and removed. By default, Camel will"
                            + " stop and remove all existing routes before reloading routes. This ensures that only the"
                            + " reloaded routes will be active. If disabled then only routes with the same route id is"
                            + " updated, and any existing routes are continued to run.")
    private boolean routesReloadRemoveAllRoutes = true;

    @Metadata(description = "Whether to restart max duration when routes are reloaded. For example if max duration is 60"
                            + " seconds, and a route is reloaded after 25 seconds, then this will restart the count and wait"
                            + " 60 seconds again.")
    private boolean routesReloadRestartDuration;

    @Metadata(defaultValue = "2000",
              description = "How often to scan the reload directory for changed files, in millis. A change is reloaded at"
                            + " the next scan, so a shorter interval reloads it sooner. A longer interval groups more of one"
                            + " save together: two files saved a second apart are one change at 2000 and two at 1000.")
    private long routesReloadInterval = 2000;

    @Metadata(description = "Directories to scan for groovy source to be pre-compiled. For example: scripts/*.groovy will"
                            + " scan inside the classpath folder scripts for all groovy source files. By default, sources are"
                            + " scanned from the classpath, but you can prefix with file: to use file system. The directories"
                            + " are using Ant-path style pattern, and multiple directories can be specified separated by"
                            + " comma. This requires having camel-groovy JAR on the classpath.")
    private String groovyScriptPattern = "classpath:camel-groovy/*,classpath:camel-groovy-compiled/*";

    @Metadata(label = "advanced",
              description = "Whether to preload existing compiled Groovy sources from the compileWorkDir option on startup."
                            + " This can be enabled to avoid compiling sources that already has been compiled during a build"
                            + " phase.")
    private boolean groovyPreloadCompiled;
    @Deprecated(since = "4.23.0")
    @Metadata(defaultValue = "default", enums = "default,prototype,pooled",
              deprecationNote = "Exchange pooling is deprecated and will be removed in a future release.",
              description = "Controls whether to pool (reuse) exchanges or create new exchanges (prototype). Using pooled"
                            + " will reduce JVM garbage collection overhead by avoiding to re-create Exchange instances per"
                            + " message each consumer receives. The default is prototype mode.")
    private String exchangeFactory = "default";
    @Deprecated(since = "4.23.0")
    @Metadata(description = "The capacity the pool (for each consumer) uses for storing exchanges. The default capacity is"
                            + " 100.",
              deprecationNote = "Exchange pooling is deprecated and will be removed in a future release.")
    private int exchangeFactoryCapacity = 100;
    @Deprecated(since = "4.23.0")
    @Metadata(description = "Configures whether statistics is enabled on exchange factory.",
              deprecationNote = "Exchange pooling is deprecated and will be removed in a future release.")
    private boolean exchangeFactoryStatisticsEnabled;

    @Metadata(enums = "xml,yaml,java,json,png",
              description = "The format to dump all loaded routes (including rests and route templates) in during startup:"
                            + " xml, yaml or java (Camel DSL, which needs camel-xml-io, camel-yaml-io or camel-java-io on the"
                            + " classpath), json (the structure of the routes for tooling, not Camel DSL), or png (route"
                            + " diagram images, saved to camel-route-diagrams.png or to the dumpRoutesOutput folder, which"
                            + " needs camel-diagram on the classpath). The dump may include sensitive values configured in the"
                            + " endpoints, so it is meant for development and troubleshooting, not for production.")
    private String dumpRoutes;

    @Metadata(description = "Controls what to include in output for route dumping. Possible values: all, routes, rests,"
                            + " routeConfigurations, routeTemplates, beans, dataFormats. Multiple values can be separated by"
                            + " comma. Default is routes.")
    private String dumpRoutesInclude = "routes";

    @Metadata(description = "Whether to log route dumps to Logger")
    private boolean dumpRoutesLog = true;

    @Metadata(description = "Whether to resolve property placeholders in the dumped output. Default is true.")
    private boolean dumpRoutesResolvePlaceholders = true;

    @Metadata(description = "When dumping routes to YAML format, then this option controls whether endpoint URIs should be"
                            + " expanded into a key/value parameters.")
    private boolean dumpRoutesUriAsParameters;

    @Metadata(description = "Whether to include auto generated IDs in the dumped output. Default is false.")
    private boolean dumpRoutesGeneratedIds;

    @Metadata(description = "The file or directory to save the route dumps to. A file gets all the content; a directory gets"
                            + " one or more files, named after the source files of the routes, or auto generated names.")
    private String dumpRoutesOutput;

    @Metadata(description = "Sets global options that can be referenced in the camel context Important: This has nothing to"
                            + " do with property placeholders, and is just a plain set of key/value pairs which are used to"
                            + " configure global options on CamelContext, such as a maximum debug logging length etc.")
    private Map<String, String> globalOptions;
    // startup recorder
    @Metadata(enums = "false,off,java-flight-recorder,jfr,logging,backlog",
              description = "To use startup recorder for capturing execution time during starting Camel. The recorder can be"
                            + " one of: false (or off), logging, backlog, java-flight-recorder (or jfr).")
    private String startupRecorder;

    @Metadata(description = "To filter out sub steps at a maximum depth. Use -1 for no maximum. Use 0 for no sub steps. Use"
                            + " 1 for max 1 sub step, and so forth. The default is -1.")
    private int startupRecorderMaxDepth = -1;

    @Metadata(description = "To enable Java Flight Recorder to start a recording and automatic dump the recording to disk"
                            + " after startup is complete. This requires that camel-jfr is on the classpath, and to enable"
                            + " this option.")
    private boolean startupRecorderRecording;

    @Metadata(description = "To also instrument the running Camel application, and not only its startup, by emitting Java"
                            + " Flight Recorder events for every exchange, route and processor. This requires that camel-jfr"
                            + " is on the classpath, and to enable this option. The runtime events are only captured while a"
                            + " recording is active. As they are emitted per message they add overhead, so this is turned off"
                            + " by default.")
    private boolean startupRecorderRuntimeEnabled;

    @Metadata(description = "To use a specific Java Flight Recorder profile configuration, such as default or profile. The"
                            + " default is default.")
    private String startupRecorderProfile = "default";

    @Metadata(description = "How long time to run the startup recorder. Use 0 (default) to keep the recorder running until"
                            + " the JVM is exited. Use -1 to stop the recorder right after Camel has been started (to only"
                            + " focus on potential Camel startup performance bottlenecks) Use a positive value to keep"
                            + " recording for N seconds. When the recorder is stopped then the recording is auto saved to disk"
                            + " (note: save to disk can be disabled by setting startupRecorderDir to false)")
    private long startupRecorderDuration;

    @Metadata(description = "Directory to store the recording. By default the current directory will be used. Use false to"
                            + " turn off saving recording to disk.")
    private String startupRecorderDir;

    @Metadata(description = "Comma-separated directories with configuration mounted from a cloud platform, such as"
                            + " Kubernetes ConfigMaps and Secrets. Camel walks each directory (including sub directories) and"
                            + " loads every .properties file, and every other file as one property named after the file, with"
                            + " the file content as the value. These properties take precedence over the application"
                            + " properties.")
    private String cloudPropertiesLocation;

    // getter and setters
    // --------------------------------------------------------------

    public String getName() {
        return name;
    }

    /**
     * Sets the name of the CamelContext.
     */
    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    /**
     * Sets the description (intended for humans) of the Camel application.
     */
    public void setDescription(String description) {
        this.description = description;
    }

    public String getProfile() {
        return profile;
    }

    /**
     * The Camel profile to run with: dev, test or prod. The dev profile turns on developer features by default, such as
     * the developer console, tracing on standby, message history and extra runtime statistics, which add a little
     * overhead. In Camel Main the prod profile sets the security policy (camel.security.policy) to fail, and Camel Main
     * also loads classpath:application-{profile}.properties when it exists. When not set, no profile is active.
     */
    public void setProfile(String profile) {
        this.profile = profile;
    }

    public StartupSummaryLevel getStartupSummaryLevel() {
        return startupSummaryLevel;
    }

    /**
     * Controls the level of information logged during startup (and shutdown) of CamelContext.
     */
    public void setStartupSummaryLevel(StartupSummaryLevel startupSummaryLevel) {
        this.startupSummaryLevel = startupSummaryLevel;
    }

    public int getDurationMaxSeconds() {
        return durationMaxSeconds;
    }

    /**
     * How long, in seconds, to run before Camel stops: the JVM shuts down, or only the routes stop when
     * durationMaxAction is stop. Use -1 to stop right after startup. The default 0 runs until Camel is stopped.
     */
    public void setDurationMaxSeconds(int durationMaxSeconds) {
        this.durationMaxSeconds = durationMaxSeconds;
    }

    public String getDuration() {
        return duration;
    }

    /**
     * How long to run before Camel stops, as a duration with a time unit such as 15s, 2m or 1h (a plain number is
     * seconds). An alias of durationMaxSeconds that accepts a unit; durationMaxAction decides whether the JVM shuts
     * down or only the routes stop.
     */
    public void setDuration(String duration) {
        this.duration = duration;
        if (duration != null && !duration.isBlank()) {
            String text = duration.trim();
            if (text.matches("\\d+")) {
                // a plain number is seconds, as durationMaxSeconds
                this.durationMaxSeconds = Integer.parseInt(text);
            } else {
                long millis = org.apache.camel.util.TimeUtils.toMilliSeconds(text);
                this.durationMaxSeconds = (int) Math.max(1, (millis + 999) / 1000);
            }
        }
    }

    public int getDurationMaxIdleSeconds() {
        return durationMaxIdleSeconds;
    }

    /**
     * How long, in seconds, Camel can be idle (no message created or completed, and no inflight message) before it
     * stops: the JVM shuts down, or only the routes stop when durationMaxAction is stop. The default 0 turns this off.
     */
    public void setDurationMaxIdleSeconds(int durationMaxIdleSeconds) {
        this.durationMaxIdleSeconds = durationMaxIdleSeconds;
    }

    public int getDurationMaxMessages() {
        return durationMaxMessages;
    }

    /**
     * How many messages (completed or failed exchanges) to process before Camel stops: the JVM shuts down, or only the
     * routes stop when durationMaxAction is stop. The default 0 turns this off.
     */
    public void setDurationMaxMessages(int durationMaxMessages) {
        this.durationMaxMessages = durationMaxMessages;
    }

    public String getDurationMaxAction() {
        return durationMaxAction;
    }

    /**
     * Controls whether the Camel application should shutdown the JVM, or stop all routes, when duration max is
     * triggered.
     */
    public void setDurationMaxAction(String durationMaxAction) {
        this.durationMaxAction = durationMaxAction;
    }

    public int getShutdownTimeout() {
        return shutdownTimeout;
    }

    /**
     * Timeout in seconds to graceful shutdown all the Camel routes.
     */
    public void setShutdownTimeout(int shutdownTimeout) {
        this.shutdownTimeout = shutdownTimeout;
    }

    public boolean isShutdownSuppressLoggingOnTimeout() {
        return shutdownSuppressLoggingOnTimeout;
    }

    /**
     * Whether Camel should try to suppress logging during shutdown and timeout was triggered, meaning forced shutdown
     * is happening. And during forced shutdown we want to avoid logging errors/warnings et all in the logs as a
     * side-effect of the forced timeout. Notice the suppress is a best effort as there may still be some logs coming
     * from 3rd party libraries and whatnot, which Camel cannot control. This option is default false.
     */
    public void setShutdownSuppressLoggingOnTimeout(boolean shutdownSuppressLoggingOnTimeout) {
        this.shutdownSuppressLoggingOnTimeout = shutdownSuppressLoggingOnTimeout;
    }

    public boolean isShutdownNowOnTimeout() {
        return shutdownNowOnTimeout;
    }

    /**
     * Whether to force the shutdown of the routes whose consumers did not stop within shutdownTimeout. When false,
     * those routes are left running, and are halted abruptly when CamelContext has been shut down.
     */
    public void setShutdownNowOnTimeout(boolean shutdownNowOnTimeout) {
        this.shutdownNowOnTimeout = shutdownNowOnTimeout;
    }

    public boolean isShutdownRoutesInReverseOrder() {
        return shutdownRoutesInReverseOrder;
    }

    /**
     * Sets whether routes should be shutdown in reverse or the same order as they were started.
     */
    public void setShutdownRoutesInReverseOrder(boolean shutdownRoutesInReverseOrder) {
        this.shutdownRoutesInReverseOrder = shutdownRoutesInReverseOrder;
    }

    public boolean isShutdownLogInflightExchangesOnTimeout() {
        return shutdownLogInflightExchangesOnTimeout;
    }

    /**
     * Whether to log, at INFO level, the inflight exchanges that are still running when a graceful shutdown times out
     * (otherwise they are only logged at DEBUG level). This requires inflightRepositoryBrowseEnabled to be enabled.
     */
    public void setShutdownLogInflightExchangesOnTimeout(boolean shutdownLogInflightExchangesOnTimeout) {
        this.shutdownLogInflightExchangesOnTimeout = shutdownLogInflightExchangesOnTimeout;
    }

    public boolean isInflightRepositoryBrowseEnabled() {
        return inflightRepositoryBrowseEnabled;
    }

    /**
     * Sets whether the inflight repository should allow browsing each inflight exchange. This is by default disabled as
     * there is a very slight performance overhead when enabled.
     */
    public void setInflightRepositoryBrowseEnabled(boolean inflightRepositoryBrowseEnabled) {
        this.inflightRepositoryBrowseEnabled = inflightRepositoryBrowseEnabled;
    }

    public String getFileConfigurations() {
        return fileConfigurations;
    }

    /**
     * Comma-separated locations of additional properties files to load from the file system (not the classpath), each a
     * directory with a file name pattern such as /var/app/secret/*.properties. Their properties take precedence over
     * the application properties, except the camel.main options, which are already applied. Use it for configuration
     * mounted in containers, such as secrets.
     */
    public void setFileConfigurations(String fileConfigurations) {
        this.fileConfigurations = fileConfigurations;
    }

    public boolean isJmxEnabled() {
        return jmxEnabled;
    }

    /**
     * Whether JMX management is enabled (requires camel-management on the classpath).
     */
    public void setJmxEnabled(boolean jmxEnabled) {
        this.jmxEnabled = jmxEnabled;
    }

    public String getUuidGenerator() {
        return uuidGenerator;
    }

    /**
     * The UUID generator Camel uses for the ids of exchanges, messages and other objects: default (32 characters),
     * short (16 characters), classic (32 characters or longer, as in Camel 2.x), simple (an incrementing counter,
     * unique only within the CamelContext), or off (no ids for exchanges, only for performance profiling).
     */
    public void setUuidGenerator(String uuidGenerator) {
        this.uuidGenerator = uuidGenerator;
    }

    public int getProducerTemplateCacheSize() {
        return producerTemplateCacheSize;
    }

    /**
     * The maximum number of producers (one per endpoint) that the ProducerTemplate created by the runtime keeps in its
     * cache. Only used by Camel Spring Boot, for the template beans that it creates. In Camel Main, set the global
     * option CamelMaximumCachePoolSize instead, which is the default of all the producer and consumer caches.
     */
    public void setProducerTemplateCacheSize(int producerTemplateCacheSize) {
        this.producerTemplateCacheSize = producerTemplateCacheSize;
    }

    public int getConsumerTemplateCacheSize() {
        return consumerTemplateCacheSize;
    }

    /**
     * The maximum number of consumers (one per endpoint) that the ConsumerTemplate created by the runtime keeps in its
     * cache. Only used by Camel Spring Boot, for the template bean that it creates. In Camel Main, set the global
     * option CamelMaximumCachePoolSize instead, which is the default of all the producer and consumer caches.
     */
    public void setConsumerTemplateCacheSize(int consumerTemplateCacheSize) {
        this.consumerTemplateCacheSize = consumerTemplateCacheSize;
    }

    public boolean isLoadTypeConverters() {
        return loadTypeConverters;
    }

    /**
     * Whether to load custom type converters by scanning classpath. This is used for backwards compatibility with Camel
     * 2.x. It's recommended to migrate to use fast type converter loading by setting Converter(generateLoader = true)
     * on your custom type converter classes.
     */
    public void setLoadTypeConverters(boolean loadTypeConverters) {
        this.loadTypeConverters = loadTypeConverters;
    }

    public boolean isLoadHealthChecks() {
        return loadHealthChecks;
    }

    /**
     * Whether to load custom health checks by scanning the classpath for
     * META-INF/services/org/apache/camel/health-check/*-check files.
     */
    public void setLoadHealthChecks(boolean loadHealthChecks) {
        this.loadHealthChecks = loadHealthChecks;
    }

    public boolean isDevConsoleEnabled() {
        return devConsoleEnabled;
    }

    /**
     * Whether to enable developer console (requires camel-console on classpath). The developer console is only for
     * assisting during development. This is NOT for production usage.
     */
    public void setDevConsoleEnabled(boolean devConsoleEnabled) {
        this.devConsoleEnabled = devConsoleEnabled;
    }

    @Deprecated(since = "4.25.0")
    public boolean isModeline() {
        return modeline;
    }

    /**
     * Whether to support JBang style //DEPS to specify additional dependencies when running Camel CLI
     *
     * @deprecated //DEPS lines in route files are deprecated, and will be removed in a future release. Declare the
     *             dependencies in application.properties (camel.jbang.dependencies) or with camel run --dep instead.
     */
    @Deprecated(since = "4.25.0")
    public void setModeline(boolean modeline) {
        this.modeline = modeline;
    }

    public boolean isYamlDslCompactNotationWarn() {
        return yamlDslCompactNotationWarn;
    }

    /**
     * Whether to log a WARN when YAML DSL routes use compact (shorthand) notation instead of the canonical
     * (explicit/normalized) form. The canonical style is recommended as it is more tooling and AI friendly. Use Camel
     * CLI to normalize existing routes: camel validate normalize &lt;file&gt;
     */
    public void setYamlDslCompactNotationWarn(boolean yamlDslCompactNotationWarn) {
        this.yamlDslCompactNotationWarn = yamlDslCompactNotationWarn;
    }

    public int getLogDebugMaxChars() {
        return logDebugMaxChars;
    }

    /**
     * The maximum number of characters of the message body to include when Camel logs a message, such as in the log
     * component and the error handler; a longer body is clipped. Use 0 for no limit (the maxChars option of the log
     * component still applies to the whole log message), and -1 to not log the body at all. When not set, the default
     * limit of each logger applies.
     */
    public void setLogDebugMaxChars(int logDebugMaxChars) {
        this.logDebugMaxChars = logDebugMaxChars;
        this.logDebugMaxCharsConfigured = true;
    }

    /**
     * Whether logDebugMaxChars is configured, as 0 means no limit.
     */
    boolean hasLogDebugMaxChars() {
        return logDebugMaxCharsConfigured;
    }

    public boolean isStreamCachingEnabled() {
        return streamCachingEnabled;
    }

    /**
     * Sets whether stream caching is enabled or not. While stream types (like StreamSource, InputStream and Reader) are
     * commonly used in messaging for performance reasons, they also have an important drawback: they can only be read
     * once. In order to be able to work with message content multiple times, the stream needs to be cached. Streams are
     * cached in memory only (by default). If streamCachingSpoolEnabled=true, then, for large stream messages (over 128
     * KB by default) will be cached in a temporary file instead, and Camel will handle deleting the temporary file once
     * the cached stream is no longer necessary. Default is true.
     */
    public void setStreamCachingEnabled(boolean streamCachingEnabled) {
        this.streamCachingEnabled = streamCachingEnabled;
    }

    public String getStreamCachingAllowClasses() {
        return streamCachingAllowClasses;
    }

    /**
     * Comma-separated class names of the message body types that may be stream cached (a subclass matches too); bodies
     * of other types are not cached. When neither this nor streamCachingDenyClasses is set, every type that Camel can
     * convert to a stream cache is cached.
     */
    public void setStreamCachingAllowClasses(String streamCachingAllowClasses) {
        this.streamCachingAllowClasses = streamCachingAllowClasses;
    }

    public String getStreamCachingDenyClasses() {
        return streamCachingDenyClasses;
    }

    /**
     * Comma-separated class names of the message body types that are not stream cached (a subclass matches too). It
     * takes precedence over streamCachingAllowClasses.
     */
    public void setStreamCachingDenyClasses(String streamCachingDenyClasses) {
        this.streamCachingDenyClasses = streamCachingDenyClasses;
    }

    public boolean isStreamCachingSpoolEnabled() {
        return streamCachingSpoolEnabled;
    }

    /**
     * To enable stream caching spooling to disk. This means, for large stream messages (over 128 KB by default) will be
     * cached in a temporary file instead, and Camel will handle deleting the temporary file once the cached stream is
     * no longer necessary. Default is false.
     */
    public void setStreamCachingSpoolEnabled(boolean streamCachingSpoolEnabled) {
        this.streamCachingSpoolEnabled = streamCachingSpoolEnabled;
    }

    public String getStreamCachingSpoolDirectory() {
        return streamCachingSpoolDirectory;
    }

    /**
     * Sets the stream caching spool (temporary) directory to use for overflow and spooling to disk. If no spool
     * directory has been explicit configured, then a temporary directory is created in the java.io.tmpdir directory.
     */
    public void setStreamCachingSpoolDirectory(String streamCachingSpoolDirectory) {
        this.streamCachingSpoolDirectory = streamCachingSpoolDirectory;
    }

    public String getStreamCachingSpoolCipher() {
        return streamCachingSpoolCipher;
    }

    /**
     * Sets a stream caching cipher name to use when spooling to disk to write with encryption. By default the data is
     * not encrypted.
     */
    public void setStreamCachingSpoolCipher(String streamCachingSpoolCipher) {
        this.streamCachingSpoolCipher = streamCachingSpoolCipher;
    }

    public long getStreamCachingSpoolThreshold() {
        return streamCachingSpoolThreshold;
    }

    /**
     * Stream caching threshold in bytes when overflow to disk is activated. The default threshold is 128kb. Use -1 to
     * disable overflow to disk.
     */
    public void setStreamCachingSpoolThreshold(long streamCachingSpoolThreshold) {
        this.streamCachingSpoolThreshold = streamCachingSpoolThreshold;
    }

    public int getStreamCachingSpoolUsedHeapMemoryThreshold() {
        return streamCachingSpoolUsedHeapMemoryThreshold;
    }

    /**
     * Sets a percentage (1-99) of used heap memory threshold to activate stream caching spooling to disk.
     */
    public void setStreamCachingSpoolUsedHeapMemoryThreshold(int streamCachingSpoolUsedHeapMemoryThreshold) {
        this.streamCachingSpoolUsedHeapMemoryThreshold = streamCachingSpoolUsedHeapMemoryThreshold;
    }

    public String getStreamCachingSpoolUsedHeapMemoryLimit() {
        return streamCachingSpoolUsedHeapMemoryLimit;
    }

    /**
     * Which heap size the streamCachingSpoolUsedHeapMemoryThreshold percentage is taken of: Max (the maximum heap size,
     * the default) or Committed (the heap memory the JVM has committed).
     */
    public void setStreamCachingSpoolUsedHeapMemoryLimit(String streamCachingSpoolUsedHeapMemoryLimit) {
        this.streamCachingSpoolUsedHeapMemoryLimit = streamCachingSpoolUsedHeapMemoryLimit;
    }

    public boolean isStreamCachingAnySpoolRules() {
        return streamCachingAnySpoolRules;
    }

    /**
     * Sets whether if just any of the org.apache.camel.spi.StreamCachingStrategy.SpoolRule rules returns true then
     * shouldSpoolCache(long) returns true, to allow spooling to disk. If this option is false, then all the
     * org.apache.camel.spi.StreamCachingStrategy.SpoolRule must return true. The default value is false which means
     * that all the rules must return true.
     */
    public void setStreamCachingAnySpoolRules(boolean streamCachingAnySpoolRules) {
        this.streamCachingAnySpoolRules = streamCachingAnySpoolRules;
    }

    public String getStreamCachingSpoolRules() {
        return streamCachingSpoolRules;
    }

    /**
     * Sets custom rules (org.apache.camel.spi.StreamCachingStrategy.SpoolRule) for deciding when to spool to disk.
     * Multiple rules can be separated by comma.
     */
    public void setStreamCachingSpoolRules(String streamCachingSpoolRules) {
        this.streamCachingSpoolRules = streamCachingSpoolRules;
    }

    public int getStreamCachingBufferSize() {
        return streamCachingBufferSize;
    }

    /**
     * The size in bytes of the buffers allocated for in-memory stream caches. The default is 16384.
     */
    public void setStreamCachingBufferSize(int streamCachingBufferSize) {
        this.streamCachingBufferSize = streamCachingBufferSize;
    }

    public boolean isStreamCachingRemoveSpoolDirectoryWhenStopping() {
        return streamCachingRemoveSpoolDirectoryWhenStopping;
    }

    /**
     * Whether to remove stream caching temporary directory when stopping. This option is default true.
     */
    public void setStreamCachingRemoveSpoolDirectoryWhenStopping(boolean streamCachingRemoveSpoolDirectoryWhenStopping) {
        this.streamCachingRemoveSpoolDirectoryWhenStopping = streamCachingRemoveSpoolDirectoryWhenStopping;
    }

    public boolean isStreamCachingStatisticsEnabled() {
        return streamCachingStatisticsEnabled;
    }

    /**
     * Sets whether stream caching statistics is enabled.
     */
    public void setStreamCachingStatisticsEnabled(boolean streamCachingStatisticsEnabled) {
        this.streamCachingStatisticsEnabled = streamCachingStatisticsEnabled;
    }

    public boolean isMessageSizeEnabled() {
        return messageSizeEnabled;
    }

    /**
     * Sets whether message size observation is enabled (default is false). When enabled, Camel will compute the size of
     * message body and headers (in bytes) per endpoint (for both IN and OUT directions) and make this available via JMX
     * MBeans (min/max/mean body size and headers size).
     */
    public void setMessageSizeEnabled(boolean messageSizeEnabled) {
        this.messageSizeEnabled = messageSizeEnabled;
    }

    public boolean isTypeConverterStatisticsEnabled() {
        return typeConverterStatisticsEnabled;
    }

    /**
     * Sets whether type converter statistics is enabled. By default the type converter utilization statistics is
     * disabled. Notice: If enabled then there is a slight performance impact under very heavy load.
     */
    public void setTypeConverterStatisticsEnabled(boolean typeConverterStatisticsEnabled) {
        this.typeConverterStatisticsEnabled = typeConverterStatisticsEnabled;
    }

    public boolean isTracing() {
        return tracing;
    }

    /**
     * Sets whether tracing is enabled or not. Default is false.
     */
    public void setTracing(boolean tracing) {
        this.tracing = tracing;
    }

    public boolean isTracingStandby() {
        return tracingStandby;
    }

    /**
     * Whether to set tracing on standby. If on standby then the tracer is installed and made available. Then the tracer
     * can be enabled later at runtime via JMX or via Tracer#setEnabled(boolean).
     */
    public void setTracingStandby(boolean tracingStandby) {
        this.tracingStandby = tracingStandby;
    }

    public boolean isTracingTemplates() {
        return tracingTemplates;
    }

    /**
     * Whether tracing should trace inner details from route templates (or kamelets). Turning this on increases the
     * verbosity of tracing by including events from internal routes in the templates or kamelets. Default is false.
     */
    public void setTracingTemplates(boolean tracingTemplates) {
        this.tracingTemplates = tracingTemplates;
    }

    public String getTracingPattern() {
        return tracingPattern;
    }

    /**
     * Tracing pattern to match which node EIPs to trace. For example to match all To EIP nodes, use to*. The pattern
     * matches by node and route id's Multiple patterns can be separated by comma.
     */
    public void setTracingPattern(String tracingPattern) {
        this.tracingPattern = tracingPattern;
    }

    public String getTracingLoggingFormat() {
        return tracingLoggingFormat;
    }

    /**
     * To use a custom tracing logging format. The default format (arrow, routeId, label) is: %-4.4s [%-12.12s]
     * [%-33.33s]
     */
    public void setTracingLoggingFormat(String format) {
        tracingLoggingFormat = format;
    }

    public boolean isMessageHistory() {
        return messageHistory;
    }

    /**
     * Sets whether message history is enabled or not. Default is false.
     */
    public void setMessageHistory(boolean messageHistory) {
        this.messageHistory = messageHistory;
    }

    public boolean isSourceLocationEnabled() {
        return sourceLocationEnabled;
    }

    /**
     * Whether to capture precise source location:line-number for all EIPs in Camel routes. Enabling this will impact
     * parsing Java based routes (also Groovy etc.) on startup as this uses JDK StackTraceElement to calculate the
     * location from the Camel route, which comes with a performance cost. This only impact startup, not the performance
     * of the routes at runtime.
     */
    public void setSourceLocationEnabled(boolean sourceLocationEnabled) {
        this.sourceLocationEnabled = sourceLocationEnabled;
    }

    public boolean isLogMask() {
        return logMask;
    }

    /**
     * Whether to mask sensitive values, such as passwords, in what the Log EIP and the log component log. A route or a
     * log endpoint can override it. The default is false.
     */
    public void setLogMask(boolean logMask) {
        this.logMask = logMask;
    }

    public boolean isLogExhaustedMessageBody() {
        return logExhaustedMessageBody;
    }

    /**
     * Sets whether to log exhausted message body with message history. Default is false.
     */
    public void setLogExhaustedMessageBody(boolean logExhaustedMessageBody) {
        this.logExhaustedMessageBody = logExhaustedMessageBody;
    }

    public String getLogName() {
        return logName;
    }

    /**
     * The global name to use for Log EIP. The name is by default the routeId or the source:line if source location is
     * enabled. You can also specify the name using tokens: ${class} - the logger class name
     * (org.apache.camel.processor.LogProcessor) ${contextId} - the camel context id ${routeId} - the route id
     * ${groupId} - the route group id ${nodeId} - the node id ${nodePrefixId} - the node prefix id ${source} - the
     * source:line (source location must be enabled) ${source.name} - the source filename (source location must be
     * enabled) ${source.line} - the source line number (source location must be enabled). For example to use the route
     * and node id you can specify the name as: ${routeId}/${nodeId}
     */
    public void setLogName(String logName) {
        this.logName = logName;
    }

    public String getLogLanguage() {
        return logLanguage;
    }

    /**
     * To configure the language to use for Log EIP. By default, the simple language is used. However, Camel also
     * supports other languages such as groovy.
     */
    public void setLogLanguage(String logLanguage) {
        this.logLanguage = logLanguage;
    }

    public String getAdditionalSensitiveKeywords() {
        return additionalSensitiveKeywords;
    }

    /**
     * Camel comes with a default set of sensitive keywords which are automatically masked. This option allows to add
     * additional custom keywords to be masked as well. Multiple keywords can be separated by comma.
     */
    public void setAdditionalSensitiveKeywords(String additionalSensitiveKeywords) {
        this.additionalSensitiveKeywords = additionalSensitiveKeywords;
    }

    public boolean isAutoStartup() {
        return autoStartup;
    }

    /**
     * Whether Camel starts the routes automatically when it starts. When false, no route is started (CamelContext
     * itself is always started), and you start the routes yourself, for example with
     * CamelContext.getRouteController().startRoute(String). The default is true.
     */
    public void setAutoStartup(boolean autoStartup) {
        this.autoStartup = autoStartup;
    }

    public String getAutoStartupExcludePattern() {
        return autoStartupExcludePattern;
    }

    /**
     * Comma-separated patterns of the routes that are not started automatically when Camel starts. A pattern matches
     * the route id or the endpoint URI of the route input, by exact match, wildcard or regular expression; for example
     * kafka*,jms* excludes the routes that consume from Kafka or JMS.
     */
    public void setAutoStartupExcludePattern(String autoStartupExcludePattern) {
        this.autoStartupExcludePattern = autoStartupExcludePattern;
    }

    public boolean isAllowUseOriginalMessage() {
        return allowUseOriginalMessage;
    }

    /**
     * Sets whether to allow access to the original message from Camel's error handler, or from
     * org.apache.camel.spi.UnitOfWork.getOriginalInMessage(). Turning this off can optimize performance, as defensive
     * copy of the original message is not needed. Default is false.
     */
    public void setAllowUseOriginalMessage(boolean allowUseOriginalMessage) {
        this.allowUseOriginalMessage = allowUseOriginalMessage;
    }

    public boolean isCaseInsensitiveHeaders() {
        return caseInsensitiveHeaders;
    }

    /**
     * Whether to use case sensitive or insensitive headers. Important: When using case sensitive (this is set to
     * false). Then the map is case sensitive which means headers such as content-type and Content-Type are two
     * different keys which can be a problem for some protocols such as HTTP based, which rely on case insensitive
     * headers. However case sensitive implementations can yield faster performance. Therefore use case sensitive
     * implementation with care. Default is true.
     */
    public void setCaseInsensitiveHeaders(boolean caseInsensitiveHeaders) {
        this.caseInsensitiveHeaders = caseInsensitiveHeaders;
    }

    public boolean isAutowiredEnabled() {
        return autowiredEnabled;
    }

    /**
     * Whether autowiring is enabled. This is used for automatic autowiring options (the option must be marked as
     * autowired) by looking up in the registry to find if there is a single instance of matching type, which then gets
     * configured on the component. This can be used for automatic configuring JDBC data sources, JMS connection
     * factories, AWS Clients, etc. Default is true.
     */
    public void setAutowiredEnabled(boolean autowiredEnabled) {
        this.autowiredEnabled = autowiredEnabled;
    }

    public boolean isEndpointRuntimeStatisticsEnabled() {
        return endpointRuntimeStatisticsEnabled;
    }

    /**
     * Sets whether endpoint runtime statistics is enabled (gathers runtime usage of each incoming and outgoing
     * endpoints). The default value is false.
     */
    public void setEndpointRuntimeStatisticsEnabled(boolean endpointRuntimeStatisticsEnabled) {
        this.endpointRuntimeStatisticsEnabled = endpointRuntimeStatisticsEnabled;
    }

    public boolean isLoadStatisticsEnabled() {
        return loadStatisticsEnabled;
    }

    /**
     * Sets whether Camel load (inflight messages, not cpu) statistics is enabled (something like the unix load
     * average). The statistics requires to have camel-management on the classpath as JMX is required. The default value
     * is false.
     */
    public void setLoadStatisticsEnabled(boolean loadStatisticsEnabled) {
        this.loadStatisticsEnabled = loadStatisticsEnabled;
    }

    public boolean isEndpointLazyStartProducer() {
        return endpointLazyStartProducer;
    }

    /**
     * Whether the producer should be started lazy (on the first message). By starting lazy you can use this to allow
     * CamelContext and routes to startup in situations where a producer may otherwise fail during starting and cause
     * the route to fail being started. By deferring this startup to be lazy then the startup failure can be handled
     * during routing messages via Camel's routing error handlers. Beware that when the first message is processed then
     * creating and starting the producer may take a little time and prolong the total processing time of the
     * processing. The default value is false.
     */
    public void setEndpointLazyStartProducer(boolean endpointLazyStartProducer) {
        this.endpointLazyStartProducer = endpointLazyStartProducer;
    }

    public boolean isEndpointBridgeErrorHandler() {
        return endpointBridgeErrorHandler;
    }

    /**
     * Allows for bridging the consumer to the Camel routing Error Handler, which means any exceptions occurred while
     * the consumer is trying to pickup incoming messages, or the likes, will now be processed as a message and handled
     * by the routing Error Handler. By default the consumer will use the org.apache.camel.spi.ExceptionHandler to deal
     * with exceptions, that will be logged at WARN/ERROR level and ignored. The default value is false.
     */
    public void setEndpointBridgeErrorHandler(boolean endpointBridgeErrorHandler) {
        this.endpointBridgeErrorHandler = endpointBridgeErrorHandler;
    }

    public boolean isUseDataType() {
        return useDataType;
    }

    /**
     * Whether to enable using data type on Camel messages. Data type are automatic turned on if one or more routes has
     * been explicit configured with input and output types. Otherwise data type is default off.
     */
    public void setUseDataType(boolean useDataType) {
        this.useDataType = useDataType;
    }

    public boolean isUseBreadcrumb() {
        return useBreadcrumb;
    }

    /**
     * Whether to set the breadcrumbId header on each incoming message that does not have one, to the exchange id, so
     * the message can be tracked across routes and systems. The default is false.
     */
    public void setUseBreadcrumb(boolean useBreadcrumb) {
        this.useBreadcrumb = useBreadcrumb;
    }

    public boolean isBeanPostProcessorEnabled() {
        return beanPostProcessorEnabled;
    }

    /**
     * Can be used to turn off bean post processing. Be careful to turn this off, as this means that beans that use
     * Camel annotations such as org.apache.camel.EndpointInject, org.apache.camel.ProducerTemplate,
     * org.apache.camel.Produce, org.apache.camel.Consume etc will not be injected and in use. Turning this off should
     * only be done if you are sure you do not use any of these Camel features. Not all runtimes allow turning this off.
     * The default value is true (enabled).
     */
    public void setBeanPostProcessorEnabled(boolean beanPostProcessorEnabled) {
        this.beanPostProcessorEnabled = beanPostProcessorEnabled;
    }

    public ManagementMBeansLevel getJmxManagementMBeansLevel() {
        return jmxManagementMBeansLevel;
    }

    /**
     * Which Camel objects are registered as JMX MBeans: ContextOnly (only the CamelContext), RoutesOnly (the
     * CamelContext and the routes) or Default (the CamelContext, the routes and the processors).
     */
    public void setJmxManagementMBeansLevel(ManagementMBeansLevel jmxManagementMBeansLevel) {
        this.jmxManagementMBeansLevel = jmxManagementMBeansLevel;
    }

    public ManagementStatisticsLevel getJmxManagementStatisticsLevel() {
        return jmxManagementStatisticsLevel;
    }

    /**
     * The level of the JMX performance statistics: Extended (additional statistics), Default (the CamelContext, routes
     * and processors), RoutesOnly (only the CamelContext and routes) or Off.
     */
    public void setJmxManagementStatisticsLevel(ManagementStatisticsLevel jmxManagementStatisticsLevel) {
        this.jmxManagementStatisticsLevel = jmxManagementStatisticsLevel;
    }

    public String getJmxManagementNamePattern() {
        return jmxManagementNamePattern;
    }

    /**
     * The pattern for the name of the CamelContext in its JMX object names. Tokens: #name# and #camelId# (the
     * CamelContext name) and #counter# (an incrementing counter). The default is #name#.
     */
    public void setJmxManagementNamePattern(String jmxManagementNamePattern) {
        this.jmxManagementNamePattern = jmxManagementNamePattern;
    }

    public boolean isJmxManagementRegisterRoutesCreateByKamelet() {
        return jmxManagementRegisterRoutesCreateByKamelet;
    }

    /**
     * Whether routes created by Kamelets should be registered for JMX management. Enabling this allows to have
     * fine-grained monitoring and management of every route created via Kamelets. This is default disabled as a Kamelet
     * is intended as a component (black-box) and its implementation details as Camel route makes the overall management
     * and monitoring of Camel applications more verbose. During development of Kamelets then enabling this will make it
     * possible for developers to do fine-grained performance inspection and identify potential bottlenecks in the
     * Kamelet routes. However, for production usage then keeping this disabled is recommended.
     */
    public void setJmxManagementRegisterRoutesCreateByKamelet(boolean jmxManagementRegisterRoutesCreateByKamelet) {
        this.jmxManagementRegisterRoutesCreateByKamelet = jmxManagementRegisterRoutesCreateByKamelet;
    }

    public boolean isJmxManagementRegisterRoutesCreateByTemplate() {
        return jmxManagementRegisterRoutesCreateByTemplate;
    }

    /**
     * Whether routes created by route templates (not Kamelets) should be registered for JMX management. Enabling this
     * allows to have fine-grained monitoring and management of every route created via route templates. This is default
     * enabled (unlike Kamelets) as routes created via templates is regarded as standard routes, and should be available
     * for management and monitoring.
     */
    public void setJmxManagementRegisterRoutesCreateByTemplate(boolean jmxManagementRegisterRoutesCreateByTemplate) {
        this.jmxManagementRegisterRoutesCreateByTemplate = jmxManagementRegisterRoutesCreateByTemplate;
    }

    public boolean isCamelEventsTimestampEnabled() {
        return camelEventsTimestampEnabled;
    }

    /**
     * Whether to include timestamps for all emitted Camel Events. Enabling this allows to know fine-grained at what
     * time each event was emitted, which can be used for reporting to report exactly the time of the events. This is by
     * default false to avoid the overhead of including this information.
     */
    public void setCamelEventsTimestampEnabled(boolean camelEventsTimestampEnabled) {
        this.camelEventsTimestampEnabled = camelEventsTimestampEnabled;
    }

    @Deprecated(since = "4.19.0")
    public boolean isUseMdcLogging() {
        return useMdcLogging;
    }

    /**
     * To turn on MDC logging (deprecated, use camel-mdc component instead)
     */
    @Deprecated(since = "4.19.0")
    public void setUseMdcLogging(boolean useMdcLogging) {
        this.useMdcLogging = useMdcLogging;
    }

    @Deprecated(since = "4.19.0")
    public String getMdcLoggingKeysPattern() {
        return mdcLoggingKeysPattern;
    }

    /**
     * Sets the pattern used for determine which custom MDC keys to propagate during message routing when the routing
     * engine continues routing asynchronously for the given message. Setting this pattern to * will propagate all
     * custom keys. Or setting the pattern to foo*,bar* will propagate any keys starting with either foo or bar. Notice
     * that a set of standard Camel MDC keys are always propagated which starts with camel. as key name. The match rules
     * are applied in this order (case insensitive): 1. exact match, returns true 2. wildcard match (pattern ends with a
     * * and the name starts with the pattern), returns true 3. regular expression match, returns true 4. otherwise
     * returns false Deprecated, use camel-mdc component instead
     */
    @Deprecated(since = "4.19.0")
    public void setMdcLoggingKeysPattern(String mdcLoggingKeysPattern) {
        this.mdcLoggingKeysPattern = mdcLoggingKeysPattern;
    }

    public String getThreadNamePattern() {
        return threadNamePattern;
    }

    /**
     * Sets the thread name pattern used for creating the full thread name. The default pattern is: Camel (#camelId#)
     * thread ##counter# - #name# Where #camelId# is the name of the CamelContext. and #counter# is a unique
     * incrementing counter. and #name# is the regular thread name. You can also use #longName# which is the long thread
     * name which can includes endpoint parameters etc.
     */
    public void setThreadNamePattern(String threadNamePattern) {
        this.threadNamePattern = threadNamePattern;
    }

    public String getRouteFilterIncludePattern() {
        return routeFilterIncludePattern;
    }

    /**
     * Comma-separated patterns of the routes to include; a route that matches none of them is not added. A pattern
     * matches the route id or the endpoint URI of the route input, by exact match, wildcard or regular expression; for
     * example foo* includes the routes whose id starts with foo. routeFilterExcludePattern takes precedence.
     */
    public void setRouteFilterIncludePattern(String include) {
        this.routeFilterIncludePattern = include;
    }

    public String getRouteFilterExcludePattern() {
        return routeFilterExcludePattern;
    }

    /**
     * Comma-separated patterns of the routes to exclude; a matching route is not added, for example jms:* excludes the
     * routes that consume from JMS. A pattern matches the route id or the endpoint URI of the route input, by exact
     * match, wildcard or regular expression. It takes precedence over routeFilterIncludePattern.
     */
    public void setRouteFilterExcludePattern(String exclude) {
        this.routeFilterExcludePattern = exclude;
    }

    public boolean isBeanIntrospectionExtendedStatistics() {
        return beanIntrospectionExtendedStatistics;
    }

    /**
     * Whether to log, at INFO level when Camel stops, how many times bean introspection (Java reflection) was used;
     * otherwise it is logged at DEBUG level. The default is false.
     */
    public void setBeanIntrospectionExtendedStatistics(boolean beanIntrospectionExtendedStatistics) {
        this.beanIntrospectionExtendedStatistics = beanIntrospectionExtendedStatistics;
    }

    public LoggingLevel getBeanIntrospectionLoggingLevel() {
        return beanIntrospectionLoggingLevel;
    }

    /**
     * Sets the logging level used by bean introspection, logging activity of its usage. The default is TRACE.
     */
    public void setBeanIntrospectionLoggingLevel(LoggingLevel beanIntrospectionLoggingLevel) {
        this.beanIntrospectionLoggingLevel = beanIntrospectionLoggingLevel;
    }

    public boolean isRoutesCollectorEnabled() {
        return routesCollectorEnabled;
    }

    /**
     * Whether the routes collector is enabled or not. When enabled Camel will auto-discover routes (RouteBuilder
     * instances from the registry and also load additional routes from the file system). The routes collector is
     * default enabled.
     */
    public void setRoutesCollectorEnabled(boolean routesCollectorEnabled) {
        this.routesCollectorEnabled = routesCollectorEnabled;
    }

    public boolean isRoutesCollectorIgnoreLoadingError() {
        return routesCollectorIgnoreLoadingError;
    }

    /**
     * Whether the routes collector should ignore any errors during loading and compiling routes. This is only intended
     * for development or tooling.
     */
    public void setRoutesCollectorIgnoreLoadingError(boolean routesCollectorIgnoreLoadingError) {
        this.routesCollectorIgnoreLoadingError = routesCollectorIgnoreLoadingError;
    }

    public String getCompileWorkDir() {
        return compileWorkDir;
    }

    /**
     * Work directory for compiler. Can be used to write compiled classes or other resources.
     */
    public void setCompileWorkDir(String compileWorkDir) {
        this.compileWorkDir = compileWorkDir;
    }

    public String getJavaRoutesIncludePattern() {
        return javaRoutesIncludePattern;
    }

    /**
     * Used for inclusive filtering RouteBuilder classes which are collected from the registry or via classpath
     * scanning. The exclusive filtering takes precedence over inclusive filtering. The pattern is using Ant-path style
     * pattern. Multiple patterns can be specified separated by comma. For example to include all classes starting with
     * Foo use: &#42;&#42;/Foo* To include all routes from a specific package use: com/mycompany/foo/&#42; To include
     * all routes from a specific package and its sub-packages use double wildcards: com/mycompany/foo/&#42;&#42; And to
     * include all routes from two specific packages use: com/mycompany/foo/&#42;,com/mycompany/stuff/&#42;
     */
    public void setJavaRoutesIncludePattern(String javaRoutesIncludePattern) {
        this.javaRoutesIncludePattern = javaRoutesIncludePattern;
    }

    public String getJavaRoutesExcludePattern() {
        return javaRoutesExcludePattern;
    }

    /**
     * Used for exclusive filtering RouteBuilder classes which are collected from the registry or via classpath
     * scanning. The exclusive filtering takes precedence over inclusive filtering. The pattern is using Ant-path style
     * pattern. Multiple patterns can be specified separated by comma. For example to exclude all classes starting with
     * Bar use: &#42;&#42;/Bar&#42; To exclude all routes from a specific package use: com/mycompany/bar/&#42; To
     * exclude all routes from a specific package and its sub-packages use double wildcards:
     * com/mycompany/bar/&#42;&#42; And to exclude all routes from two specific packages use:
     * com/mycompany/bar/&#42;,com/mycompany/stuff/&#42;
     */
    public void setJavaRoutesExcludePattern(String javaRoutesExcludePattern) {
        this.javaRoutesExcludePattern = javaRoutesExcludePattern;
    }

    public String getRoutesIncludePattern() {
        return routesIncludePattern;
    }

    /**
     * Used for inclusive filtering of routes from directories. The exclusive filtering takes precedence over inclusive
     * filtering. The pattern is using Ant-path style pattern. Multiple patterns can be specified separated by comma, as
     * example, to include all the routes from a directory whose name contains foo use: &#42;&#42;/*foo*.
     */
    public void setRoutesIncludePattern(String routesIncludePattern) {
        this.routesIncludePattern = routesIncludePattern;
    }

    public String getRoutesExcludePattern() {
        return routesExcludePattern;
    }

    /**
     * Used for exclusive filtering of routes from directories. The exclusive filtering takes precedence over inclusive
     * filtering. The pattern is using Ant-path style pattern. Multiple patterns can be specified separated by comma, as
     * example, to exclude all the routes from a directory whose name contains foo use: &#42;&#42;/*foo*.
     */
    public void setRoutesExcludePattern(String routesExcludePattern) {
        this.routesExcludePattern = routesExcludePattern;
    }

    public boolean isRoutesReloadEnabled() {
        return routesReloadEnabled;
    }

    /**
     * Used for enabling automatic routes reloading. If enabled then Camel will watch for file changes in the given
     * reload directory, and trigger reloading routes if files are changed.
     */
    public void setRoutesReloadEnabled(boolean routesReloadEnabled) {
        this.routesReloadEnabled = routesReloadEnabled;
    }

    public boolean isContextReloadEnabled() {
        return contextReloadEnabled;
    }

    /**
     * Used for enabling context reloading. If enabled then Camel allow external systems such as security vaults (AWS
     * secrets manager, etc.) to trigger refreshing Camel by updating property placeholders and reload all existing
     * routes to take changes into effect.
     */
    public void setContextReloadEnabled(boolean contextReloadEnabled) {
        this.contextReloadEnabled = contextReloadEnabled;
    }

    public String getRoutesReloadDirectory() {
        return routesReloadDirectory;
    }

    /**
     * Directory to scan for route changes. Camel cannot scan the classpath, so this must be configured to a file
     * directory. Development with Maven as build tool, you can configure the directory to be src/main/resources to scan
     * for Camel routes in XML or YAML files.
     */
    public void setRoutesReloadDirectory(String routesReloadDirectory) {
        this.routesReloadDirectory = routesReloadDirectory;
    }

    public boolean isRoutesReloadDirectoryRecursive() {
        return routesReloadDirectoryRecursive;
    }

    /**
     * Whether the directory to scan should include sub directories. Depending on the number of sub directories, then
     * this can cause the JVM to startup slower as Camel uses the JDK file-watch service to scan for file changes.
     */
    public void setRoutesReloadDirectoryRecursive(boolean routesReloadDirectoryRecursive) {
        this.routesReloadDirectoryRecursive = routesReloadDirectoryRecursive;
    }

    public String getRoutesReloadPattern() {
        return routesReloadPattern;
    }

    /**
     * Comma-separated Ant-style patterns of the files in the reload directory to watch for changes, such as
     * *.yaml,*.xml (the default when not set). A pattern that starts with ! excludes what it matches, such as
     * *,!inbox/** to watch every file except the files under the inbox folder.
     */
    public void setRoutesReloadPattern(String routesReloadPattern) {
        this.routesReloadPattern = routesReloadPattern;
    }

    public boolean isRoutesReloadRemoveAllRoutes() {
        return routesReloadRemoveAllRoutes;
    }

    /**
     * When reloading routes should all existing routes be stopped and removed. By default, Camel will stop and remove
     * all existing routes before reloading routes. This ensures that only the reloaded routes will be active. If
     * disabled then only routes with the same route id is updated, and any existing routes are continued to run.
     */
    public void setRoutesReloadRemoveAllRoutes(boolean routesReloadRemoveAllRoutes) {
        this.routesReloadRemoveAllRoutes = routesReloadRemoveAllRoutes;
    }

    public boolean isRoutesReloadRestartDuration() {
        return routesReloadRestartDuration;
    }

    /**
     * Whether to restart max duration when routes are reloaded. For example if max duration is 60 seconds, and a route
     * is reloaded after 25 seconds, then this will restart the count and wait 60 seconds again.
     */
    public void setRoutesReloadRestartDuration(boolean routesReloadRestartDuration) {
        this.routesReloadRestartDuration = routesReloadRestartDuration;
    }

    public long getRoutesReloadInterval() {
        return routesReloadInterval;
    }

    /**
     * How often to scan the reload directory for changed files, in millis. A change is reloaded at the next scan, so a
     * shorter interval reloads it sooner. A longer interval groups more of one save together: two files saved a second
     * apart are one change at 2000 and two at 1000.
     */
    public void setRoutesReloadInterval(long routesReloadInterval) {
        this.routesReloadInterval = routesReloadInterval;
    }

    public boolean isJmxUpdateRouteEnabled() {
        return jmxUpdateRouteEnabled;
    }

    /**
     * Whether to allow updating routes at runtime via JMX using the ManagedRouteMBean. This is disabled by default, but
     * can be enabled for development and troubleshooting purposes, such as updating routes in an existing running Camel
     * via JMX and other tools.
     */
    public void setJmxUpdateRouteEnabled(boolean jmxUpdateRouteEnabled) {
        this.jmxUpdateRouteEnabled = jmxUpdateRouteEnabled;
    }

    public String getGroovyScriptPattern() {
        return groovyScriptPattern;
    }

    /**
     * Directories to scan for groovy source to be pre-compiled. For example: scripts/*.groovy will scan inside the
     * classpath folder scripts for all groovy source files. By default, sources are scanned from the classpath, but you
     * can prefix with file: to use file system. The directories are using Ant-path style pattern, and multiple
     * directories can be specified separated by comma. This requires having camel-groovy JAR on the classpath.
     */
    public void setGroovyScriptPattern(String groovyScriptPattern) {
        this.groovyScriptPattern = groovyScriptPattern;
    }

    public boolean isGroovyPreloadCompiled() {
        return groovyPreloadCompiled;
    }

    /**
     * Whether to preload existing compiled Groovy sources from the compileWorkDir option on startup. This can be
     * enabled to avoid compiling sources that already has been compiled during a build phase.
     */
    public void setGroovyPreloadCompiled(boolean groovyPreloadCompiled) {
        this.groovyPreloadCompiled = groovyPreloadCompiled;
    }

    @Deprecated(since = "4.23.0")
    public String getExchangeFactory() {
        return exchangeFactory;
    }

    /**
     * Controls whether to pool (reuse) exchanges or create new exchanges (prototype). Using pooled will reduce JVM
     * garbage collection overhead by avoiding to re-create Exchange instances per message each consumer receives. The
     * default is prototype mode.
     *
     * @deprecated Exchange pooling is deprecated and will be removed in a future release.
     */
    @Deprecated(since = "4.23.0")
    public void setExchangeFactory(String exchangeFactory) {
        this.exchangeFactory = exchangeFactory;
    }

    @Deprecated(since = "4.23.0")
    public int getExchangeFactoryCapacity() {
        return exchangeFactoryCapacity;
    }

    /**
     * The capacity the pool (for each consumer) uses for storing exchanges. The default capacity is 100.
     *
     * @deprecated Exchange pooling is deprecated and will be removed in a future release.
     */
    @Deprecated(since = "4.23.0")
    public void setExchangeFactoryCapacity(int exchangeFactoryCapacity) {
        this.exchangeFactoryCapacity = exchangeFactoryCapacity;
    }

    @Deprecated(since = "4.23.0")
    public boolean isExchangeFactoryStatisticsEnabled() {
        return exchangeFactoryStatisticsEnabled;
    }

    /**
     * Configures whether statistics is enabled on exchange factory.
     *
     * @deprecated Exchange pooling is deprecated and will be removed in a future release.
     */
    @Deprecated(since = "4.23.0")
    public void setExchangeFactoryStatisticsEnabled(boolean exchangeFactoryStatisticsEnabled) {
        this.exchangeFactoryStatisticsEnabled = exchangeFactoryStatisticsEnabled;
    }

    public String getDumpRoutes() {
        return dumpRoutes;
    }

    /**
     * The format to dump all loaded routes (including rests and route templates) in during startup: xml, yaml or java
     * (Camel DSL, which needs camel-xml-io, camel-yaml-io or camel-java-io on the classpath), json (the structure of
     * the routes for tooling, not Camel DSL), or png (route diagram images, saved to camel-route-diagrams.png or to the
     * dumpRoutesOutput folder, which needs camel-diagram on the classpath). The dump may include sensitive values
     * configured in the endpoints, so it is meant for development and troubleshooting, not for production.
     */
    public void setDumpRoutes(String dumpRoutes) {
        this.dumpRoutes = dumpRoutes;
    }

    public String getDumpRoutesInclude() {
        return dumpRoutesInclude;
    }

    /**
     * Controls what to include in output for route dumping. Possible values: all, routes, rests, routeConfigurations,
     * routeTemplates, beans, dataFormats. Multiple values can be separated by comma. Default is routes.
     */
    public void setDumpRoutesInclude(String dumpRoutesInclude) {
        this.dumpRoutesInclude = dumpRoutesInclude;
    }

    public boolean isDumpRoutesLog() {
        return dumpRoutesLog;
    }

    /**
     * Whether to log route dumps to Logger
     */
    public void setDumpRoutesLog(boolean dumpRoutesLog) {
        this.dumpRoutesLog = dumpRoutesLog;
    }

    public boolean isDumpRoutesResolvePlaceholders() {
        return dumpRoutesResolvePlaceholders;
    }

    /**
     * Whether to resolve property placeholders in the dumped output. Default is true.
     */
    public void setDumpRoutesResolvePlaceholders(boolean dumpRoutesResolvePlaceholders) {
        this.dumpRoutesResolvePlaceholders = dumpRoutesResolvePlaceholders;
    }

    public boolean isDumpRoutesUriAsParameters() {
        return dumpRoutesUriAsParameters;
    }

    /**
     * When dumping routes to YAML format, then this option controls whether endpoint URIs should be expanded into a
     * key/value parameters.
     */
    public void setDumpRoutesUriAsParameters(boolean dumpRoutesUriAsParameters) {
        this.dumpRoutesUriAsParameters = dumpRoutesUriAsParameters;
    }

    public boolean isDumpRoutesGeneratedIds() {
        return dumpRoutesGeneratedIds;
    }

    /**
     * Whether to include auto generated IDs in the dumped output. Default is false.
     */
    public void setDumpRoutesGeneratedIds(boolean dumpRoutesGeneratedIds) {
        this.dumpRoutesGeneratedIds = dumpRoutesGeneratedIds;
    }

    public String getDumpRoutesOutput() {
        return dumpRoutesOutput;
    }

    /**
     * The file or directory to save the route dumps to. A file gets all the content; a directory gets one or more
     * files, named after the source files of the routes, or auto generated names.
     */
    public void setDumpRoutesOutput(String dumpRoutesOutput) {
        this.dumpRoutesOutput = dumpRoutesOutput;
    }

    public Map<String, String> getGlobalOptions() {
        return globalOptions;
    }

    /**
     * Sets global options that can be referenced in the camel context Important: This has nothing to do with property
     * placeholders, and is just a plain set of key/value pairs which are used to configure global options on
     * CamelContext, such as a maximum debug logging length etc.
     */
    public void setGlobalOptions(Map<String, String> globalOptions) {
        this.globalOptions = globalOptions;
    }

    /**
     * Adds global options that can be referenced in the camel context
     * <p>
     * <b>Important:</b> This has nothing to do with property placeholders, and is just a plain set of key/value pairs
     * which are used to configure global options on CamelContext, such as a maximum debug logging length etc.
     */
    public void addGlobalOption(String key, Object value) {
        if (this.globalOptions == null) {
            this.globalOptions = new HashMap<>();
        }
        this.globalOptions.put(key, value.toString());
    }

    public String getStartupRecorder() {
        return startupRecorder;
    }

    /**
     * To use startup recorder for capturing execution time during starting Camel. The recorder can be one of: false (or
     * off), logging, backlog, java-flight-recorder (or jfr).
     */
    public void setStartupRecorder(String startupRecorder) {
        this.startupRecorder = startupRecorder;
    }

    public int getStartupRecorderMaxDepth() {
        return startupRecorderMaxDepth;
    }

    /**
     * To filter out sub steps at a maximum depth. Use -1 for no maximum. Use 0 for no sub steps. Use 1 for max 1 sub
     * step, and so forth. The default is -1.
     */
    public void setStartupRecorderMaxDepth(int startupRecorderMaxDepth) {
        this.startupRecorderMaxDepth = startupRecorderMaxDepth;
    }

    public boolean isStartupRecorderRecording() {
        return startupRecorderRecording;
    }

    /**
     * To enable Java Flight Recorder to start a recording and automatic dump the recording to disk after startup is
     * complete. This requires that camel-jfr is on the classpath, and to enable this option.
     */
    public void setStartupRecorderRecording(boolean startupRecorderRecording) {
        this.startupRecorderRecording = startupRecorderRecording;
    }

    public boolean isStartupRecorderRuntimeEnabled() {
        return startupRecorderRuntimeEnabled;
    }

    /**
     * To also instrument the running Camel application, and not only its startup, by emitting Java Flight Recorder
     * events for every exchange, route and processor. This requires that camel-jfr is on the classpath, and to enable
     * this option. The runtime events are only captured while a recording is active. As they are emitted per message
     * they add overhead, so this is turned off by default.
     */
    public void setStartupRecorderRuntimeEnabled(boolean startupRecorderRuntimeEnabled) {
        this.startupRecorderRuntimeEnabled = startupRecorderRuntimeEnabled;
    }

    public String getStartupRecorderProfile() {
        return startupRecorderProfile;
    }

    /**
     * To use a specific Java Flight Recorder profile configuration, such as default or profile. The default is default.
     */
    public void setStartupRecorderProfile(String startupRecorderProfile) {
        this.startupRecorderProfile = startupRecorderProfile;
    }

    public long getStartupRecorderDuration() {
        return startupRecorderDuration;
    }

    /**
     * How long time to run the startup recorder. Use 0 (default) to keep the recorder running until the JVM is exited.
     * Use -1 to stop the recorder right after Camel has been started (to only focus on potential Camel startup
     * performance bottlenecks) Use a positive value to keep recording for N seconds. When the recorder is stopped then
     * the recording is auto saved to disk (note: save to disk can be disabled by setting startupRecorderDir to false)
     */
    public void setStartupRecorderDuration(long startupRecorderDuration) {
        this.startupRecorderDuration = startupRecorderDuration;
    }

    public String getStartupRecorderDir() {
        return startupRecorderDir;
    }

    /**
     * Directory to store the recording. By default the current directory will be used. Use false to turn off saving
     * recording to disk.
     */
    public void setStartupRecorderDir(String startupRecorderDir) {
        this.startupRecorderDir = startupRecorderDir;
    }

    public String getCloudPropertiesLocation() {
        return cloudPropertiesLocation;
    }

    /**
     * Comma-separated directories with configuration mounted from a cloud platform, such as Kubernetes ConfigMaps and
     * Secrets. Camel walks each directory (including sub directories) and loads every .properties file, and every other
     * file as one property named after the file, with the file content as the value. These properties take precedence
     * over the application properties.
     */
    public void setCloudPropertiesLocation(String cloudPropertiesLocation) {
        this.cloudPropertiesLocation = cloudPropertiesLocation;
    }

    // fluent builders
    // --------------------------------------------------------------

    /**
     * Sets the name of the CamelContext.
     */
    public T withName(String name) {
        this.name = name;
        return (T) this;
    }

    /**
     * Sets the description (intended for humans) of the Camel application.
     */
    public T withDescription(String description) {
        this.description = description;
        return (T) this;
    }

    /**
     * The Camel profile to run with: dev, test or prod. The dev profile turns on developer features by default, such as
     * the developer console, tracing on standby, message history and extra runtime statistics, which add a little
     * overhead. In Camel Main the prod profile sets the security policy (camel.security.policy) to fail, and Camel Main
     * also loads classpath:application-{profile}.properties when it exists. When not set, no profile is active.
     */
    public T withProfile(String profile) {
        this.profile = profile;
        return (T) this;
    }

    /**
     * How long to run before Camel stops, as a duration with a time unit such as 15s, 2m or 1h (a plain number is
     * seconds). An alias of durationMaxSeconds that accepts a unit; durationMaxAction decides whether the JVM shuts
     * down or only the routes stop.
     */
    public T withDuration(String duration) {
        setDuration(duration);
        return (T) this;
    }

    /**
     * How long, in seconds, to run before Camel stops: the JVM shuts down, or only the routes stop when
     * durationMaxAction is stop. Use -1 to stop right after startup. The default 0 runs until Camel is stopped.
     */
    public T withDurationMaxSeconds(int durationMaxSeconds) {
        this.durationMaxSeconds = durationMaxSeconds;
        return (T) this;
    }

    /**
     * How long, in seconds, Camel can be idle (no message created or completed, and no inflight message) before it
     * stops: the JVM shuts down, or only the routes stop when durationMaxAction is stop. The default 0 turns this off.
     */
    public T withDurationMaxIdleSeconds(int durationMaxIdleSeconds) {
        this.durationMaxIdleSeconds = durationMaxIdleSeconds;
        return (T) this;
    }

    /**
     * How many messages (completed or failed exchanges) to process before Camel stops: the JVM shuts down, or only the
     * routes stop when durationMaxAction is stop. The default 0 turns this off.
     */
    public T withDurationMaxMessages(int durationMaxMessages) {
        this.durationMaxMessages = durationMaxMessages;
        return (T) this;
    }

    /**
     * Controls whether the Camel application should shutdown the JVM, or stop all routes, when duration max is
     * triggered.
     */
    public T withDurationMaxAction(String durationMaxAction) {
        this.durationMaxAction = durationMaxAction;
        return (T) this;
    }

    /**
     * Timeout in seconds to graceful shutdown all the Camel routes.
     */
    public T withShutdownTimeout(int shutdownTimeout) {
        this.shutdownTimeout = shutdownTimeout;
        return (T) this;
    }

    /**
     * Whether Camel should try to suppress logging during shutdown and timeout was triggered, meaning forced shutdown
     * is happening. And during forced shutdown we want to avoid logging errors/warnings et all in the logs as a
     * side-effect of the forced timeout. Notice the suppress is a best effort as there may still be some logs coming
     * from 3rd party libraries and whatnot, which Camel cannot control. This option is default false.
     */
    public T withShutdownSuppressLoggingOnTimeout(boolean shutdownSuppressLoggingOnTimeout) {
        this.shutdownSuppressLoggingOnTimeout = shutdownSuppressLoggingOnTimeout;
        return (T) this;
    }

    /**
     * Whether to force the shutdown of the routes whose consumers did not stop within shutdownTimeout. When false,
     * those routes are left running, and are halted abruptly when CamelContext has been shut down.
     */
    public T withShutdownNowOnTimeout(boolean shutdownNowOnTimeout) {
        this.shutdownNowOnTimeout = shutdownNowOnTimeout;
        return (T) this;
    }

    /**
     * Sets whether routes should be shutdown in reverse or the same order as they were started.
     */
    public T withShutdownRoutesInReverseOrder(boolean shutdownRoutesInReverseOrder) {
        this.shutdownRoutesInReverseOrder = shutdownRoutesInReverseOrder;
        return (T) this;
    }

    /**
     * Whether to log, at INFO level, the inflight exchanges that are still running when a graceful shutdown times out
     * (otherwise they are only logged at DEBUG level). This requires inflightRepositoryBrowseEnabled to be enabled.
     */
    public T withShutdownLogInflightExchangesOnTimeout(boolean shutdownLogInflightExchangesOnTimeout) {
        this.shutdownLogInflightExchangesOnTimeout = shutdownLogInflightExchangesOnTimeout;
        return (T) this;
    }

    /**
     * Sets whether the inflight repository should allow browsing each inflight exchange. This is by default disabled as
     * there is a very slight performance overhead when enabled.
     */
    public T withInflightRepositoryBrowseEnabled(boolean inflightRepositoryBrowseEnabled) {
        this.inflightRepositoryBrowseEnabled = inflightRepositoryBrowseEnabled;
        return (T) this;
    }

    /**
     * Comma-separated locations of additional properties files to load from the file system (not the classpath), each a
     * directory with a file name pattern such as /var/app/secret/*.properties. Their properties take precedence over
     * the application properties, except the camel.main options, which are already applied. Use it for configuration
     * mounted in containers, such as secrets.
     */
    public T withFileConfigurations(String fileConfigurations) {
        this.fileConfigurations = fileConfigurations;
        return (T) this;
    }

    /**
     * Whether JMX management is enabled (requires camel-management on the classpath).
     */
    public T withJmxEnabled(boolean jmxEnabled) {
        this.jmxEnabled = jmxEnabled;
        return (T) this;
    }

    /**
     * The maximum number of producers (one per endpoint) that the ProducerTemplate created by the runtime keeps in its
     * cache. Only used by Camel Spring Boot, for the template beans that it creates. In Camel Main, set the global
     * option CamelMaximumCachePoolSize instead, which is the default of all the producer and consumer caches.
     */
    public T withProducerTemplateCacheSize(int producerTemplateCacheSize) {
        this.producerTemplateCacheSize = producerTemplateCacheSize;
        return (T) this;
    }

    /**
     * The maximum number of consumers (one per endpoint) that the ConsumerTemplate created by the runtime keeps in its
     * cache. Only used by Camel Spring Boot, for the template bean that it creates. In Camel Main, set the global
     * option CamelMaximumCachePoolSize instead, which is the default of all the producer and consumer caches.
     */
    public T withConsumerTemplateCacheSize(int consumerTemplateCacheSize) {
        this.consumerTemplateCacheSize = consumerTemplateCacheSize;
        return (T) this;
    }

    /**
     * Whether to load custom type converters by scanning classpath. This is used for backwards compatibility with Camel
     * 2.x. It's recommended to migrate to use fast type converter loading by setting Converter(generateLoader = true)
     * on your custom type converter classes.
     */
    public T withLoadTypeConverters(boolean loadTypeConverters) {
        this.loadTypeConverters = loadTypeConverters;
        return (T) this;
    }

    /**
     * Whether to load custom health checks by scanning the classpath for
     * META-INF/services/org/apache/camel/health-check/*-check files.
     */
    public T withLoadHealthChecks(boolean loadHealthChecks) {
        this.loadHealthChecks = loadHealthChecks;
        return (T) this;
    }

    /**
     * Whether to support JBang style //DEPS to specify additional dependencies when running Camel CLI
     *
     * @deprecated //DEPS lines in route files are deprecated, and will be removed in a future release. Declare the
     *             dependencies in application.properties (camel.jbang.dependencies) or with camel run --dep instead.
     */
    @Deprecated(since = "4.25.0")
    public T withModeline(boolean modeline) {
        this.modeline = modeline;
        return (T) this;
    }

    /**
     * Whether to log a WARN when YAML DSL routes use compact (shorthand) notation instead of the canonical
     * (explicit/normalized) form. The canonical style is recommended as it is more tooling and AI friendly. Use Camel
     * CLI to normalize existing routes: camel validate normalize &lt;file&gt;
     */
    public T withYamlDslCompactNotationWarn(boolean yamlDslCompactNotationWarn) {
        this.yamlDslCompactNotationWarn = yamlDslCompactNotationWarn;
        return (T) this;
    }

    /**
     * Whether to enable developer console (requires camel-console on classpath). The developer console is only for
     * assisting during development. This is NOT for production usage.
     */
    public T withDevConsoleEnabled(boolean devConsoleEnabled) {
        this.devConsoleEnabled = devConsoleEnabled;
        return (T) this;
    }

    /**
     * The maximum number of characters of the message body to include when Camel logs a message, such as in the log
     * component and the error handler; a longer body is clipped. Use 0 for no limit (the maxChars option of the log
     * component still applies to the whole log message), and -1 to not log the body at all. When not set, the default
     * limit of each logger applies.
     */
    public T withLogDebugMaxChars(int logDebugMaxChars) {
        setLogDebugMaxChars(logDebugMaxChars);
        return (T) this;
    }

    /**
     * Sets whether stream caching is enabled or not. While stream types (like StreamSource, InputStream and Reader) are
     * commonly used in messaging for performance reasons, they also have an important drawback: they can only be read
     * once. In order to be able to work with message content multiple times, the stream needs to be cached. Streams are
     * cached in memory only (by default). If streamCachingSpoolEnabled=true, then, for large stream messages (over 128
     * KB by default) will be cached in a temporary file instead, and Camel will handle deleting the temporary file once
     * the cached stream is no longer necessary. Default is true.
     */
    public T withStreamCachingEnabled(boolean streamCachingEnabled) {
        this.streamCachingEnabled = streamCachingEnabled;
        return (T) this;
    }

    /**
     * Comma-separated class names of the message body types that may be stream cached (a subclass matches too); bodies
     * of other types are not cached. When neither this nor streamCachingDenyClasses is set, every type that Camel can
     * convert to a stream cache is cached.
     */
    public T withStreamCachingAllowClasses(String streamCachingAllowClasses) {
        this.streamCachingAllowClasses = streamCachingAllowClasses;
        return (T) this;
    }

    /**
     * Comma-separated class names of the message body types that are not stream cached (a subclass matches too). It
     * takes precedence over streamCachingAllowClasses.
     */
    public T withStreamCachingDenyClasses(String streamCachingDenyClasses) {
        this.streamCachingDenyClasses = streamCachingDenyClasses;
        return (T) this;
    }

    /**
     * To enable stream caching spooling to disk. This means, for large stream messages (over 128 KB by default) will be
     * cached in a temporary file instead, and Camel will handle deleting the temporary file once the cached stream is
     * no longer necessary. Default is false.
     */
    public T withStreamCachingSpoolEnabled(boolean streamCachingSpoolEnabled) {
        this.streamCachingSpoolEnabled = streamCachingSpoolEnabled;
        return (T) this;
    }

    /**
     * Sets the stream caching spool (temporary) directory to use for overflow and spooling to disk. If no spool
     * directory has been explicit configured, then a temporary directory is created in the java.io.tmpdir directory.
     */
    public T withStreamCachingSpoolDirectory(String streamCachingSpoolDirectory) {
        this.streamCachingSpoolDirectory = streamCachingSpoolDirectory;
        return (T) this;
    }

    /**
     * Sets a stream caching cipher name to use when spooling to disk to write with encryption. By default the data is
     * not encrypted.
     */
    public T withStreamCachingSpoolCipher(String streamCachingSpoolCipher) {
        this.streamCachingSpoolCipher = streamCachingSpoolCipher;
        return (T) this;
    }

    /**
     * Stream caching threshold in bytes when overflow to disk is activated. The default threshold is 128kb. Use -1 to
     * disable overflow to disk.
     */
    public T withStreamCachingSpoolThreshold(long streamCachingSpoolThreshold) {
        this.streamCachingSpoolThreshold = streamCachingSpoolThreshold;
        return (T) this;
    }

    /**
     * Sets a percentage (1-99) of used heap memory threshold to activate stream caching spooling to disk.
     */
    public T withStreamCachingSpoolUsedHeapMemoryThreshold(int streamCachingSpoolUsedHeapMemoryThreshold) {
        this.streamCachingSpoolUsedHeapMemoryThreshold = streamCachingSpoolUsedHeapMemoryThreshold;
        return (T) this;
    }

    /**
     * Which heap size the streamCachingSpoolUsedHeapMemoryThreshold percentage is taken of: Max (the maximum heap size,
     * the default) or Committed (the heap memory the JVM has committed).
     */
    public T withStreamCachingSpoolUsedHeapMemoryLimit(String streamCachingSpoolUsedHeapMemoryLimit) {
        this.streamCachingSpoolUsedHeapMemoryLimit = streamCachingSpoolUsedHeapMemoryLimit;
        return (T) this;
    }

    /**
     * Sets whether if just any of the org.apache.camel.spi.StreamCachingStrategy.SpoolRule rules returns true then
     * shouldSpoolCache(long) returns true, to allow spooling to disk. If this option is false, then all the
     * org.apache.camel.spi.StreamCachingStrategy.SpoolRule must return true. The default value is false which means
     * that all the rules must return true.
     */
    public T withStreamCachingAnySpoolRules(boolean streamCachingAnySpoolRules) {
        this.streamCachingAnySpoolRules = streamCachingAnySpoolRules;
        return (T) this;
    }

    /**
     * Sets custom rules (org.apache.camel.spi.StreamCachingStrategy.SpoolRule) for deciding when to spool to disk.
     * Multiple rules can be separated by comma.
     */
    public T withStreamCachingAnySpoolRules(String streamCachingSpoolRules) {
        this.streamCachingSpoolRules = streamCachingSpoolRules;
        return (T) this;
    }

    /**
     * The size in bytes of the buffers allocated for in-memory stream caches. The default is 16384.
     */
    public T withStreamCachingBufferSize(int streamCachingBufferSize) {
        this.streamCachingBufferSize = streamCachingBufferSize;
        return (T) this;
    }

    /**
     * Whether to remove stream caching temporary directory when stopping. This option is default true.
     */
    public T withStreamCachingRemoveSpoolDirectoryWhenStopping(boolean streamCachingRemoveSpoolDirectoryWhenStopping) {
        this.streamCachingRemoveSpoolDirectoryWhenStopping = streamCachingRemoveSpoolDirectoryWhenStopping;
        return (T) this;
    }

    /**
     * Sets whether stream caching statistics is enabled.
     */
    public T withStreamCachingStatisticsEnabled(boolean streamCachingStatisticsEnabled) {
        this.streamCachingStatisticsEnabled = streamCachingStatisticsEnabled;
        return (T) this;
    }

    /**
     * Sets whether message size observation is enabled (default is false). When enabled, Camel will compute the size of
     * message body and headers (in bytes) per endpoint (for both IN and OUT directions) and make this available via JMX
     * MBeans (min/max/mean body size and headers size).
     */
    public T withMessageSizeEnabled(boolean messageSizeEnabled) {
        this.messageSizeEnabled = messageSizeEnabled;
        return (T) this;
    }

    /**
     * Sets whether type converter statistics is enabled. By default the type converter utilization statistics is
     * disabled. Notice: If enabled then there is a slight performance impact under very heavy load.
     */
    public T withTypeConverterStatisticsEnabled(boolean typeConverterStatisticsEnabled) {
        this.typeConverterStatisticsEnabled = typeConverterStatisticsEnabled;
        return (T) this;
    }

    /**
     * Sets whether tracing is enabled or not. Default is false.
     */
    public T withTracing(boolean tracing) {
        this.tracing = tracing;
        return (T) this;
    }

    /**
     * Whether to set tracing on standby. If on standby then the tracer is installed and made available. Then the tracer
     * can be enabled later at runtime via JMX or via Tracer#setEnabled(boolean).
     */
    public T withTracingStandby(boolean tracingStandby) {
        this.tracingStandby = tracingStandby;
        return (T) this;
    }

    /**
     * Whether tracing should trace inner details from route templates (or kamelets). Turning this on increases the
     * verbosity of tracing by including events from internal routes in the templates or kamelets. Default is false.
     */
    public T withTracingTemplates(boolean tracingTemplates) {
        this.tracingTemplates = tracingTemplates;
        return (T) this;
    }

    /**
     * Sets whether message history is enabled or not. Default is false.
     */
    public T withMessageHistory(boolean messageHistory) {
        this.messageHistory = messageHistory;
        return (T) this;
    }

    /**
     * Whether to capture precise source location:line-number for all EIPs in Camel routes. Enabling this will impact
     * parsing Java based routes (also Groovy etc.) on startup as this uses JDK StackTraceElement to calculate the
     * location from the Camel route, which comes with a performance cost. This only impact startup, not the performance
     * of the routes at runtime.
     */
    public T withSourceLocationEnabled(boolean sourceLocationEnabled) {
        this.sourceLocationEnabled = sourceLocationEnabled;
        return (T) this;
    }

    /**
     * Whether to mask sensitive values, such as passwords, in what the Log EIP and the log component log. A route or a
     * log endpoint can override it. The default is false.
     */
    public T withLogMask(boolean logMask) {
        this.logMask = logMask;
        return (T) this;
    }

    /**
     * Sets whether to log exhausted message body with message history. Default is false.
     */
    public T withLogExhaustedMessageBody(boolean logExhaustedMessageBody) {
        this.logExhaustedMessageBody = logExhaustedMessageBody;
        return (T) this;
    }

    /**
     * The global name to use for Log EIP. The name is by default the routeId or the source:line if source location is
     * enabled. You can also specify the name using tokens: ${class} - the logger class name
     * (org.apache.camel.processor.LogProcessor) ${contextId} - the camel context id ${routeId} - the route id
     * ${groupId} - the route group id ${nodeId} - the node id ${nodePrefixId} - the node prefix id ${source} - the
     * source:line (source location must be enabled) ${source.name} - the source filename (source location must be
     * enabled) ${source.line} - the source line number (source location must be enabled). For example to use the route
     * and node id you can specify the name as: ${routeId}/${nodeId}
     */
    public T withLogName(String logName) {
        this.logName = logName;
        return (T) this;
    }

    /**
     * To configure the language to use for Log EIP. By default, the simple language is used. However, Camel also
     * supports other languages such as groovy.
     */
    public T withLogLanguage(String logLanguage) {
        this.logLanguage = logLanguage;
        return (T) this;
    }

    /**
     * Camel comes with a default set of sensitive keywords which are automatically masked. This option allows to add
     * additional custom keywords to be masked as well. Multiple keywords can be separated by comma.
     */
    public T withAdditionalSensitiveKeywords(String additionalSensitiveKeywords) {
        this.additionalSensitiveKeywords = additionalSensitiveKeywords;
        return (T) this;
    }

    /**
     * Whether Camel starts the routes automatically when it starts. When false, no route is started (CamelContext
     * itself is always started), and you start the routes yourself, for example with
     * CamelContext.getRouteController().startRoute(String). The default is true.
     */
    public T withAutoStartup(boolean autoStartup) {
        this.autoStartup = autoStartup;
        return (T) this;
    }

    /**
     * Comma-separated patterns of the routes that are not started automatically when Camel starts. A pattern matches
     * the route id or the endpoint URI of the route input, by exact match, wildcard or regular expression; for example
     * kafka*,jms* excludes the routes that consume from Kafka or JMS.
     */
    public T withAutoStartupExcludePattern(String autoStartupExcludePattern) {
        this.autoStartupExcludePattern = autoStartupExcludePattern;
        return (T) this;
    }

    /**
     * Sets whether to allow access to the original message from Camel's error handler, or from
     * org.apache.camel.spi.UnitOfWork.getOriginalInMessage(). Turning this off can optimize performance, as defensive
     * copy of the original message is not needed. Default is false.
     */
    public T withAllowUseOriginalMessage(boolean allowUseOriginalMessage) {
        this.allowUseOriginalMessage = allowUseOriginalMessage;
        return (T) this;
    }

    /**
     * Whether to use case sensitive or insensitive headers. Important: When using case sensitive (this is set to
     * false). Then the map is case sensitive which means headers such as content-type and Content-Type are two
     * different keys which can be a problem for some protocols such as HTTP based, which rely on case insensitive
     * headers. However case sensitive implementations can yield faster performance. Therefore use case sensitive
     * implementation with care. Default is true.
     */
    public T withCaseInsensitiveHeaders(boolean caseInsensitiveHeaders) {
        this.caseInsensitiveHeaders = caseInsensitiveHeaders;
        return (T) this;
    }

    /**
     * Sets whether endpoint runtime statistics is enabled (gathers runtime usage of each incoming and outgoing
     * endpoints). The default value is false.
     */
    public T withEndpointRuntimeStatisticsEnabled(boolean endpointRuntimeStatisticsEnabled) {
        this.endpointRuntimeStatisticsEnabled = endpointRuntimeStatisticsEnabled;
        return (T) this;
    }

    /**
     * Sets whether Camel load (inflight messages, not cpu) statistics is enabled (something like the unix load
     * average). The statistics requires to have camel-management on the classpath as JMX is required. The default value
     * is false.
     */
    public T withLoadStatisticsEnabled(boolean loadStatisticsEnabled) {
        this.loadStatisticsEnabled = loadStatisticsEnabled;
        return (T) this;
    }

    /**
     * Whether the producer should be started lazy (on the first message). By starting lazy you can use this to allow
     * CamelContext and routes to startup in situations where a producer may otherwise fail during starting and cause
     * the route to fail being started. By deferring this startup to be lazy then the startup failure can be handled
     * during routing messages via Camel's routing error handlers. Beware that when the first message is processed then
     * creating and starting the producer may take a little time and prolong the total processing time of the
     * processing. The default value is false.
     */
    public T withEndpointLazyStartProducer(boolean endpointLazyStartProducer) {
        this.endpointLazyStartProducer = endpointLazyStartProducer;
        return (T) this;
    }

    /**
     * Allows for bridging the consumer to the Camel routing Error Handler, which means any exceptions occurred while
     * the consumer is trying to pickup incoming messages, or the likes, will now be processed as a message and handled
     * by the routing Error Handler. By default the consumer will use the org.apache.camel.spi.ExceptionHandler to deal
     * with exceptions, that will be logged at WARN/ERROR level and ignored. The default value is false.
     */
    public T withEndpointBridgeErrorHandler(boolean endpointBridgeErrorHandler) {
        this.endpointBridgeErrorHandler = endpointBridgeErrorHandler;
        return (T) this;
    }

    /**
     * Whether to enable using data type on Camel messages. Data type are automatic turned on if one or more routes has
     * been explicit configured with input and output types. Otherwise data type is default off.
     */
    public T withUseDataType(boolean useDataType) {
        this.useDataType = useDataType;
        return (T) this;
    }

    /**
     * Whether to set the breadcrumbId header on each incoming message that does not have one, to the exchange id, so
     * the message can be tracked across routes and systems. The default is false.
     */
    public T withUseBreadcrumb(boolean useBreadcrumb) {
        this.useBreadcrumb = useBreadcrumb;
        return (T) this;
    }

    /**
     * Can be used to turn off bean post processing. Be careful to turn this off, as this means that beans that use
     * Camel annotations such as org.apache.camel.EndpointInject, org.apache.camel.ProducerTemplate,
     * org.apache.camel.Produce, org.apache.camel.Consume etc will not be injected and in use. Turning this off should
     * only be done if you are sure you do not use any of these Camel features. Not all runtimes allow turning this off.
     * The default value is true (enabled).
     */
    public T withBeanPostProcessorEnabled(boolean beanPostProcessorEnabled) {
        this.beanPostProcessorEnabled = beanPostProcessorEnabled;
        return (T) this;
    }

    /**
     * Which Camel objects are registered as JMX MBeans: ContextOnly (only the CamelContext), RoutesOnly (the
     * CamelContext and the routes) or Default (the CamelContext, the routes and the processors).
     */
    public T withJmxManagementMBeansLevel(ManagementMBeansLevel jmxManagementMBeansLevel) {
        this.jmxManagementMBeansLevel = jmxManagementMBeansLevel;
        return (T) this;
    }

    /**
     * The level of the JMX performance statistics: Extended (additional statistics), Default (the CamelContext, routes
     * and processors), RoutesOnly (only the CamelContext and routes) or Off.
     */
    public T withJmxManagementStatisticsLevel(ManagementStatisticsLevel jmxManagementStatisticsLevel) {
        this.jmxManagementStatisticsLevel = jmxManagementStatisticsLevel;
        return (T) this;
    }

    /**
     * The pattern for the name of the CamelContext in its JMX object names. Tokens: #name# and #camelId# (the
     * CamelContext name) and #counter# (an incrementing counter). The default is #name#.
     */
    public T withJmxManagementNamePattern(String jmxManagementNamePattern) {
        this.jmxManagementNamePattern = jmxManagementNamePattern;
        return (T) this;
    }

    /**
     * Whether routes created by Kamelets should be registered for JMX management. Enabling this allows to have
     * fine-grained monitoring and management of every route created via Kamelets. This is default disabled as a Kamelet
     * is intended as a component (black-box) and its implementation details as Camel route makes the overall management
     * and monitoring of Camel applications more verbose. During development of Kamelets then enabling this will make it
     * possible for developers to do fine-grained performance inspection and identify potential bottlenecks in the
     * Kamelet routes. However, for production usage then keeping this disabled is recommended.
     */
    public T withJmxManagementRegisterRoutesCreateByKamelet(boolean jmxManagementRegisterRoutesCreateByKamelet) {
        this.jmxManagementRegisterRoutesCreateByKamelet = jmxManagementRegisterRoutesCreateByKamelet;
        return (T) this;
    }

    /**
     * Whether routes created by route templates (not Kamelets) should be registered for JMX management. Enabling this
     * allows to have fine-grained monitoring and management of every route created via route templates. This is default
     * enabled (unlike Kamelets) as routes created via templates is regarded as standard routes, and should be available
     * for management and monitoring.
     */
    public T withJmxManagementRegisterRoutesCreateByTemplate(boolean jmxManagementRegisterRoutesCreateByTemplate) {
        this.jmxManagementRegisterRoutesCreateByTemplate = jmxManagementRegisterRoutesCreateByTemplate;
        return (T) this;
    }

    /**
     * Whether to include timestamps for all emitted Camel Events. Enabling this allows to know fine-grained at what
     * time each event was emitted, which can be used for reporting to report exactly the time of the events. This is by
     * default false to avoid the overhead of including this information.
     */
    public T withCamelEventsTimestampEnabled(boolean camelEventsTimestampEnabled) {
        this.camelEventsTimestampEnabled = camelEventsTimestampEnabled;
        return (T) this;
    }

    /**
     * To turn on MDC logging (deprecated, use camel-mdc component instead)
     */
    @Deprecated(since = "4.19.0")
    public T withUseMdcLogging(boolean useMdcLogging) {
        this.useMdcLogging = useMdcLogging;
        return (T) this;
    }

    /**
     * Sets the thread name pattern used for creating the full thread name. The default pattern is: Camel (#camelId#)
     * thread ##counter# - #name# Where #camelId# is the name of the CamelContext. and #counter# is a unique
     * incrementing counter. and #name# is the regular thread name. You can also use #longName# which is the long thread
     * name which can includes endpoint parameters etc.
     */
    public T withThreadNamePattern(String threadNamePattern) {
        this.threadNamePattern = threadNamePattern;
        return (T) this;
    }

    /**
     * Comma-separated patterns of the routes to include; a route that matches none of them is not added. A pattern
     * matches the route id or the endpoint URI of the route input, by exact match, wildcard or regular expression; for
     * example foo* includes the routes whose id starts with foo. routeFilterExcludePattern takes precedence.
     */
    public T withRouteFilterIncludePattern(String routeFilterIncludePattern) {
        this.routeFilterIncludePattern = routeFilterIncludePattern;
        return (T) this;
    }

    /**
     * Comma-separated patterns of the routes to exclude; a matching route is not added, for example jms:* excludes the
     * routes that consume from JMS. A pattern matches the route id or the endpoint URI of the route input, by exact
     * match, wildcard or regular expression. It takes precedence over routeFilterIncludePattern.
     */
    public T withRouteFilterExcludePattern(String routeFilterExcludePattern) {
        this.routeFilterExcludePattern = routeFilterExcludePattern;
        return (T) this;
    }

    /**
     * Whether to log, at INFO level when Camel stops, how many times bean introspection (Java reflection) was used;
     * otherwise it is logged at DEBUG level. The default is false.
     */
    public T withBeanIntrospectionExtendedStatistics(boolean beanIntrospectionExtendedStatistics) {
        this.beanIntrospectionExtendedStatistics = beanIntrospectionExtendedStatistics;
        return (T) this;
    }

    /**
     * Sets the logging level used by bean introspection, logging activity of its usage. The default is TRACE.
     */
    public T withBeanIntrospectionLoggingLevel(LoggingLevel beanIntrospectionLoggingLevel) {
        this.beanIntrospectionLoggingLevel = beanIntrospectionLoggingLevel;
        return (T) this;
    }

    /**
     * Tracing pattern to match which node EIPs to trace. For example to match all To EIP nodes, use to*. The pattern
     * matches by node and route id's Multiple patterns can be separated by comma.
     */
    public T withTracingPattern(String tracingPattern) {
        this.tracingPattern = tracingPattern;
        return (T) this;
    }

    /**
     * To use a custom tracing logging format. The default format (arrow, routeId, label) is: %-4.4s [%-12.12s]
     * [%-33.33s]
     */
    public T withTracingLoggingFormat(String format) {
        this.tracingLoggingFormat = format;
        return (T) this;
    }

    /**
     * Sets the pattern used for determine which custom MDC keys to propagate during message routing when the routing
     * engine continues routing asynchronously for the given message. Setting this pattern to * will propagate all
     * custom keys. Or setting the pattern to foo*,bar* will propagate any keys starting with either foo or bar. Notice
     * that a set of standard Camel MDC keys are always propagated which starts with camel. as key name. The match rules
     * are applied in this order (case insensitive): 1. exact match, returns true 2. wildcard match (pattern ends with a
     * * and the name starts with the pattern), returns true 3. regular expression match, returns true 4. otherwise
     * returns false Deprecated, use camel-mdc component instead
     */
    @Deprecated(since = "4.19.0")
    public T withMdcLoggingKeysPattern(String mdcLoggingKeysPattern) {
        this.mdcLoggingKeysPattern = mdcLoggingKeysPattern;
        return (T) this;
    }

    /**
     * Whether the routes collector is enabled or not. When enabled Camel will auto-discover routes (RouteBuilder
     * instances from the registry and also load additional routes from the file system). The routes collector is
     * default enabled.
     */
    public T withRoutesCollectorEnabled(boolean routesCollectorEnabled) {
        this.routesCollectorEnabled = routesCollectorEnabled;
        return (T) this;
    }

    /**
     * Whether the routes collector should ignore any errors during loading and compiling routes. This is only intended
     * for development or tooling.
     */
    public T withRoutesCollectorIgnoreLoadingError(boolean routesCollectorIgnoreLoadingError) {
        this.routesCollectorIgnoreLoadingError = routesCollectorIgnoreLoadingError;
        return (T) this;
    }

    /**
     * Work directory for compiler. Can be used to write compiled classes or other resources.
     */
    public T withCompileWorkDir(String compileWorkDir) {
        this.compileWorkDir = compileWorkDir;
        return (T) this;
    }

    /**
     * Used for inclusive filtering RouteBuilder classes which are collected from the registry or via classpath
     * scanning. The exclusive filtering takes precedence over inclusive filtering. The pattern is using Ant-path style
     * pattern. Multiple patterns can be specified separated by comma. For example to include all classes starting with
     * Foo use: &#42;&#42;/Foo* To include all routes from a specific package use: com/mycompany/foo/&#42; To include
     * all routes from a specific package and its sub-packages use double wildcards: com/mycompany/foo/&#42;&#42; And to
     * include all routes from two specific packages use: com/mycompany/foo/&#42;,com/mycompany/stuff/&#42;
     */
    public T withJavaRoutesIncludePattern(String javaRoutesIncludePattern) {
        this.javaRoutesIncludePattern = javaRoutesIncludePattern;
        return (T) this;
    }

    /**
     * Used for exclusive filtering RouteBuilder classes which are collected from the registry or via classpath
     * scanning. The exclusive filtering takes precedence over inclusive filtering. The pattern is using Ant-path style
     * pattern. Multiple patterns can be specified separated by comma. For example to exclude all classes starting with
     * Bar use: &#42;&#42;/Bar&#42; To exclude all routes from a specific package use: com/mycompany/bar/&#42; To
     * exclude all routes from a specific package and its sub-packages use double wildcards:
     * com/mycompany/bar/&#42;&#42; And to exclude all routes from two specific packages use:
     * com/mycompany/bar/&#42;,com/mycompany/stuff/&#42;
     */
    public T withJavaRoutesExcludePattern(String javaRoutesExcludePattern) {
        this.javaRoutesExcludePattern = javaRoutesExcludePattern;
        return (T) this;
    }

    /**
     * Used for inclusive filtering of routes from directories. The exclusive filtering takes precedence over inclusive
     * filtering. The pattern is using Ant-path style pattern. Multiple patterns can be specified separated by comma, as
     * example, to include all the routes from a directory whose name contains foo use: &#42;&#42;/*foo*.
     */
    public T withRoutesIncludePattern(String routesIncludePattern) {
        this.routesIncludePattern = routesIncludePattern;
        return (T) this;
    }

    /**
     * Used for exclusive filtering of routes from directories. The exclusive filtering takes precedence over inclusive
     * filtering. The pattern is using Ant-path style pattern. Multiple patterns can be specified separated by comma, as
     * example, to exclude all the routes from a directory whose name contains foo use: &#42;&#42;/*foo*.
     */
    public T withRoutesExcludePattern(String routesExcludePattern) {
        this.routesExcludePattern = routesExcludePattern;
        return (T) this;
    }

    /**
     * Used for enabling context reloading. If enabled then Camel allow external systems such as security vaults (AWS
     * secrets manager, etc.) to trigger refreshing Camel by updating property placeholders and reload all existing
     * routes to take changes into effect.
     */
    public T withContextReloadEnabled(boolean contextReloadEnabled) {
        this.contextReloadEnabled = contextReloadEnabled;
        return (T) this;
    }

    /**
     * Used for enabling automatic routes reloading. If enabled then Camel will watch for file changes in the given
     * reload directory, and trigger reloading routes if files are changed.
     */
    public T withRoutesReloadEnabled(boolean routesReloadEnabled) {
        this.routesReloadEnabled = routesReloadEnabled;
        return (T) this;
    }

    /**
     * Directory to scan for route changes. Camel cannot scan the classpath, so this must be configured to a file
     * directory. Development with Maven as build tool, you can configure the directory to be src/main/resources to scan
     * for Camel routes in XML or YAML files.
     */
    public T withRoutesReloadDirectory(String routesReloadDirectory) {
        this.routesReloadDirectory = routesReloadDirectory;
        return (T) this;
    }

    /**
     * Whether the directory to scan should include sub directories. Depending on the number of sub directories, then
     * this can cause the JVM to startup slower as Camel uses the JDK file-watch service to scan for file changes.
     */
    public T withRoutesReloadDirectoryRecursive(boolean routesReloadDirectoryRecursive) {
        this.routesReloadDirectoryRecursive = routesReloadDirectoryRecursive;
        return (T) this;
    }

    /**
     * Comma-separated Ant-style patterns of the files in the reload directory to watch for changes, such as
     * *.yaml,*.xml (the default when not set). A pattern that starts with ! excludes what it matches, such as
     * *,!inbox/** to watch every file except the files under the inbox folder.
     */
    public T withRoutesReloadPattern(String routesReloadPattern) {
        this.routesReloadPattern = routesReloadPattern;
        return (T) this;
    }

    /**
     * When reloading routes should all existing routes be stopped and removed. By default, Camel will stop and remove
     * all existing routes before reloading routes. This ensures that only the reloaded routes will be active. If
     * disabled then only routes with the same route id is updated, and any existing routes are continued to run.
     */
    public T withRoutesReloadRemoveAllRoutes(boolean routesReloadRemoveAllRoutes) {
        this.routesReloadRemoveAllRoutes = routesReloadRemoveAllRoutes;
        return (T) this;
    }

    /**
     * Whether to restart max duration when routes are reloaded. For example if max duration is 60 seconds, and a route
     * is reloaded after 25 seconds, then this will restart the count and wait 60 seconds again.
     */
    public T withRoutesReloadRestartDuration(boolean routesReloadRestartDuration) {
        this.routesReloadRestartDuration = routesReloadRestartDuration;
        return (T) this;
    }

    /**
     * How often to scan the reload directory for changed files, in millis. A change is reloaded at the next scan, so a
     * shorter interval reloads it sooner. A longer interval groups more of one save together: two files saved a second
     * apart are one change at 2000 and two at 1000.
     */
    public T withRoutesReloadInterval(long routesReloadInterval) {
        this.routesReloadInterval = routesReloadInterval;
        return (T) this;
    }

    /**
     * Controls whether to pool (reuse) exchanges or create new exchanges (prototype). Using pooled will reduce JVM
     * garbage collection overhead by avoiding to re-create Exchange instances per message each consumer receives. The
     * default is prototype mode.
     *
     * @deprecated Exchange pooling is deprecated and will be removed in a future release.
     */
    @Deprecated(since = "4.23.0")
    public T withExchangeFactory(String exchangeFactory) {
        this.exchangeFactory = exchangeFactory;
        return (T) this;
    }

    /**
     * The capacity the pool (for each consumer) uses for storing exchanges. The default capacity is 100.
     *
     * @deprecated Exchange pooling is deprecated and will be removed in a future release.
     */
    @Deprecated(since = "4.23.0")
    public T withExchangeFactoryCapacity(int exchangeFactoryCapacity) {
        this.exchangeFactoryCapacity = exchangeFactoryCapacity;
        return (T) this;
    }

    /**
     * Configures whether statistics is enabled on exchange factory.
     *
     * @deprecated Exchange pooling is deprecated and will be removed in a future release.
     */
    @Deprecated(since = "4.23.0")
    public T withExchangeFactoryStatisticsEnabled(boolean exchangeFactoryStatisticsEnabled) {
        this.exchangeFactoryStatisticsEnabled = exchangeFactoryStatisticsEnabled;
        return (T) this;
    }

    /**
     * The format to dump all loaded routes (including rests and route templates) in during startup: xml, yaml or java
     * (Camel DSL, which needs camel-xml-io, camel-yaml-io or camel-java-io on the classpath), json (the structure of
     * the routes for tooling, not Camel DSL), or png (route diagram images, saved to camel-route-diagrams.png or to the
     * dumpRoutesOutput folder, which needs camel-diagram on the classpath). The dump may include sensitive values
     * configured in the endpoints, so it is meant for development and troubleshooting, not for production.
     */
    public T withDumpRoutes(String dumpRoutes) {
        this.dumpRoutes = dumpRoutes;
        return (T) this;
    }

    /**
     * Controls what to include in output for route dumping. Possible values: all, routes, rests, routeConfigurations,
     * routeTemplates, beans, dataFormats. Multiple values can be separated by comma. Default is routes.
     */
    public T withDumpRoutesInclude(String dumpRoutesInclude) {
        this.dumpRoutesInclude = dumpRoutesInclude;
        return (T) this;
    }

    /**
     * Whether to log route dumps to Logger
     */
    public T withDumpRoutesLog(boolean dumpRoutesLog) {
        this.dumpRoutesLog = dumpRoutesLog;
        return (T) this;
    }

    /**
     * Whether to resolve property placeholders in the dumped output. Default is true.
     */
    public T withDumpRoutesResolvePlaceholders(boolean dumpRoutesResolvePlaceholders) {
        this.dumpRoutesResolvePlaceholders = dumpRoutesResolvePlaceholders;
        return (T) this;
    }

    /**
     * When dumping routes to YAML format, then this option controls whether endpoint URIs should be expanded into a
     * key/value parameters.
     */
    public T withDumpRoutesUriAsParameters(boolean dumpRoutesUriAsParameters) {
        this.dumpRoutesUriAsParameters = dumpRoutesUriAsParameters;
        return (T) this;
    }

    /**
     * Whether to include auto generated IDs in the dumped output. Default is false.
     */
    public T withDumpRoutesGeneratedIds(boolean dumpRoutesGeneratedIds) {
        this.dumpRoutesGeneratedIds = dumpRoutesGeneratedIds;
        return (T) this;
    }

    /**
     * The file or directory to save the route dumps to. A file gets all the content; a directory gets one or more
     * files, named after the source files of the routes, or auto generated names.
     */
    public T withDumpRoutesOutput(String dumpRoutesOutput) {
        this.dumpRoutesOutput = dumpRoutesOutput;
        return (T) this;
    }

    /**
     * Sets global options that can be referenced in the camel context
     * <p>
     * <b>Important:</b> This has nothing to do with property placeholders, and is just a plain set of key/value pairs
     * which are used to configure global options on CamelContext, such as a maximum debug logging length etc.
     */
    public T withGlobalOptions(Map<String, String> globalOptions) {
        if (this.globalOptions == null) {
            this.globalOptions = new HashMap<>();
        }
        this.globalOptions.putAll(globalOptions);
        return (T) this;
    }

    /**
     * Sets global options that can be referenced in the camel context
     * <p>
     * <b>Important:</b> This has nothing to do with property placeholders, and is just a plain set of key/value pairs
     * which are used to configure global options on CamelContext, such as a maximum debug logging length etc.
     */
    public T withGlobalOption(String key, String value) {
        if (this.globalOptions == null) {
            this.globalOptions = new HashMap<>();
        }
        this.globalOptions.put(key, value);
        return (T) this;
    }

    /**
     * To use startup recorder for capturing execution time during starting Camel. The recorder can be one of: false (or
     * off), logging, backlog, java-flight-recorder (or jfr).
     */
    public T withStartupRecorder(String startupRecorder) {
        this.startupRecorder = startupRecorder;
        return (T) this;
    }

    /**
     * To filter out sub steps at a maximum depth. Use -1 for no maximum. Use 0 for no sub steps. Use 1 for max 1 sub
     * step, and so forth. The default is -1.
     */
    public T withStartupRecorderMaxDepth(int startupRecorderMaxDepth) {
        this.startupRecorderMaxDepth = startupRecorderMaxDepth;
        return (T) this;
    }

    /**
     * To enable Java Flight Recorder to start a recording and automatic dump the recording to disk after startup is
     * complete. This requires that camel-jfr is on the classpath, and to enable this option.
     */
    public T withStartupRecorderRecording(boolean startupRecorderRecording) {
        this.startupRecorderRecording = startupRecorderRecording;
        return (T) this;
    }

    /**
     * To also instrument the running Camel application, and not only its startup, by emitting Java Flight Recorder
     * events for every exchange, route and processor. This requires that camel-jfr is on the classpath, and to enable
     * this option. The runtime events are only captured while a recording is active. As they are emitted per message
     * they add overhead, so this is turned off by default.
     */
    public T withStartupRecorderRuntimeEnabled(boolean startupRecorderRuntimeEnabled) {
        this.startupRecorderRuntimeEnabled = startupRecorderRuntimeEnabled;
        return (T) this;
    }

    /**
     * To use a specific Java Flight Recorder profile configuration, such as default or profile. The default is default.
     */
    public T withStartupRecorderProfile(String startupRecorderProfile) {
        this.startupRecorderProfile = startupRecorderProfile;
        return (T) this;
    }

    /**
     * How long time to run the startup recorder. Use 0 (default) to keep the recorder running until the JVM is exited.
     * Use -1 to stop the recorder right after Camel has been started (to only focus on potential Camel startup
     * performance bottlenecks) Use a positive value to keep recording for N seconds. When the recorder is stopped then
     * the recording is auto saved to disk (note: save to disk can be disabled by setting startupRecorderDir to false)
     */
    public T withStartupRecorderDuration(long startupRecorderDuration) {
        this.startupRecorderDuration = startupRecorderDuration;
        return (T) this;
    }

    /**
     * Directory to store the recording. By default the current directory will be used. Use false to turn off saving
     * recording to disk.
     */
    public T withStartupRecorderDir(String startupRecorderDir) {
        this.startupRecorderDir = startupRecorderDir;
        return (T) this;
    }

    /**
     * Directories to scan for groovy source to be pre-compiled. For example: scripts/*.groovy will scan inside the
     * classpath folder scripts for all groovy source files. By default, sources are scanned from the classpath, but you
     * can prefix with file: to use file system. The directories are using Ant-path style pattern, and multiple
     * directories can be specified separated by comma. This requires having camel-groovy JAR on the classpath.
     */
    public T withGroovyScriptPattern(String groovyScriptPattern) {
        this.groovyScriptPattern = groovyScriptPattern;
        return (T) this;
    }

    /**
     * Whether to preload existing compiled Groovy sources from the compileWorkDir option on startup. This can be
     * enabled to avoid compiling sources that already has been compiled during a build phase.
     */
    public T withGroovyPreloadCompiled(boolean groovyPreloadCompiled) {
        this.groovyPreloadCompiled = groovyPreloadCompiled;
        return (T) this;
    }

    /**
     * Comma-separated directories with configuration mounted from a cloud platform, such as Kubernetes ConfigMaps and
     * Secrets. Camel walks each directory (including sub directories) and loads every .properties file, and every other
     * file as one property named after the file, with the file content as the value. These properties take precedence
     * over the application properties.
     */
    public T withCloudPropertiesLocation(String cloudPropertiesLocation) {
        this.cloudPropertiesLocation = cloudPropertiesLocation;
        return (T) this;
    }

    /**
     * @deprecated this method has no effect, use {@link #withCloudPropertiesLocation(String)}
     */
    @Deprecated(since = "4.23")
    public T withCloudPropertiesLocation(boolean dumpRoutesResolvePlaceholders) {
        return (T) this;
    }

}
