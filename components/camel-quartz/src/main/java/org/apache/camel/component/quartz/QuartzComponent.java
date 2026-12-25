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
package org.apache.camel.component.quartz;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.ExtendedStartupListener;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.PropertiesHelper;
import org.apache.camel.util.StringHelper;
import org.quartz.Scheduler;
import org.quartz.SchedulerContext;
import org.quartz.SchedulerException;
import org.quartz.SchedulerFactory;
import org.quartz.TriggerKey;
import org.quartz.impl.StdSchedulerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * This component will hold a Quartz Scheduler that will provide a scheduled timer based endpoint that generate a
 * QuartzMessage to a route.
 */
@Component("quartz")
public class QuartzComponent extends DefaultComponent implements ExtendedStartupListener {

    private static final Logger LOG = LoggerFactory.getLogger(QuartzComponent.class);

    private final List<SchedulerInitTask> schedulerInitTasks = new ArrayList<>();
    private volatile boolean schedulerInitTasksDone;
    private volatile boolean shouldStopScheduler;
    private volatile boolean schedulerStartedByComponent;

    @Metadata(label = "advanced", autowired = true,
              description = "The Quartz scheduler to use, instead of the one that the component creates. When not set, the"
                            + " single Scheduler in the registry is used, such as the one of spring-boot-starter-quartz."
                            + " The component does not configure this scheduler (the options properties, propertiesRef,"
                            + " propertiesFile, schedulerFactory, enableJmx, prefixInstanceName and interruptJobsOnShutdown"
                            + " are not used) and does not shut it down. It starts it once the routes have started, unless"
                            + " autoStartScheduler is false or the scheduler is already running.")
    private Scheduler scheduler;
    @Metadata(label = "advanced",
              description = "The Quartz SchedulerFactory that creates the scheduler, instead of a StdSchedulerFactory"
                            + " configured from the scheduler properties. The options properties, propertiesRef,"
                            + " propertiesFile, enableJmx and prefixInstanceName are then not used.")
    private SchedulerFactory schedulerFactory;
    @Metadata(description = "The name of a java.util.Properties or Map in the registry with the Quartz scheduler"
                            + " properties, used when the properties option is not set. It replaces the default file"
                            + " org/quartz/quartz.properties as a whole, like the properties option, and takes precedence"
                            + " over propertiesFile.")
    private String propertiesRef;
    @Metadata(description = "The Quartz scheduler properties (the org.quartz. keys, such as"
                            + " org.quartz.threadPool.threadCount) for the scheduler that the component creates. They"
                            + " replace the default file org/quartz/quartz.properties of the Quartz JAR as a whole (they are"
                            + " not merged with it), so they must hold every setting that Quartz needs, such as the thread"
                            + " count of the thread pool. Takes precedence over propertiesRef and propertiesFile.")
    private Map properties;
    @Metadata(supportFileReference = true,
              description = "The file with the Quartz scheduler properties, used when neither properties nor"
                            + " propertiesRef is set. Loaded from the classpath by default; use the file: prefix for a file"
                            + " on the file system. It replaces the default file org/quartz/quartz.properties as a whole."
                            + " Without any of these options, the component loads org/quartz/quartz.properties from the"
                            + " Quartz JAR, and not a quartz.properties at the root of the classpath or the file of the"
                            + " org.quartz.properties system property, as Quartz itself does.")
    private String propertiesFile;
    @Metadata(label = "scheduler", defaultValue = "true",
              description = "Whether the component starts the Quartz scheduler once the CamelContext has started (and"
                            + " when a route is added later), unless the scheduler is already running. With false, the"
                            + " scheduler stays in standby mode, and no trigger fires, until it is started in another way,"
                            + " such as with the Quartz API or JMX.")
    private boolean autoStartScheduler = true;
    @Metadata(label = "scheduler",
              description = "Whether to interrupt the running jobs when the component shuts down the scheduler that it"
                            + " created, instead of waiting for them to complete. The component sets the Quartz property"
                            + " org.quartz.scheduler.interruptJobsOnShutdown and shuts the scheduler down without waiting:"
                            + " an interrupted job stops the routing of its exchange and fails it with a"
                            + " RejectedExecutionException. Use with care, as it is often better to let the jobs complete"
                            + " and shut down gracefully, as the scheduler does by default.")
    private boolean interruptJobsOnShutdown;
    @Metadata(defaultValue = "true",
              description = "Whether to register the Quartz scheduler in JMX, so it can be managed from JMX: the component"
                            + " sets the Quartz property org.quartz.scheduler.jmx.export to true, unless the scheduler"
                            + " properties set it already. Only used for the scheduler that the component creates from the"
                            + " scheduler properties.")
    private boolean enableJmx = true;
    @Metadata(description = "Whether to prefix the trigger name, which is also the name of the job, with the id of the"
                            + " endpoint and an underscore, such as endpoint3_myTimer. The endpoint id is generated in the"
                            + " order the endpoints are created in the JVM, so it can differ after a restart. This is the"
                            + " default for the endpoints, and an endpoint can set the option for itself.")
    private boolean prefixJobNameWithEndpointId;
    @Metadata(defaultValue = "true",
              description = "Whether to add the management name of the CamelContext to the instance name of the Quartz"
                            + " scheduler (the Quartz property org.quartz.scheduler.instanceName), such as"
                            + " DefaultQuartzScheduler-camel-1, so each CamelContext has a scheduler of its own. Quartz"
                            + " returns the scheduler it already has in the JVM for an instance name, so with false, the"
                            + " CamelContexts that use the same scheduler properties share one scheduler. Only used for the"
                            + " scheduler that the component creates from the scheduler properties.")
    private boolean prefixInstanceName = true;
    @UriParam(label = "advanced")
    private boolean ignoreExpiredNextFireTime;

    public QuartzComponent() {
    }

    public QuartzComponent(CamelContext camelContext) {
        super(camelContext);
    }

    public boolean isAutoStartScheduler() {
        return autoStartScheduler;
    }

    /**
     * Whether the component starts the Quartz scheduler once the CamelContext has started (and when a route is added
     * later), unless the scheduler is already running. With false, the scheduler stays in standby mode, and no trigger
     * fires, until it is started in another way, such as with the Quartz API or JMX.
     */
    public void setAutoStartScheduler(boolean autoStartScheduler) {
        this.autoStartScheduler = autoStartScheduler;
    }

    public boolean isPrefixJobNameWithEndpointId() {
        return prefixJobNameWithEndpointId;
    }

    /**
     * Whether to prefix the trigger name, which is also the name of the job, with the id of the endpoint and an
     * underscore, such as endpoint3_myTimer. The endpoint id is generated in the order the endpoints are created in the
     * JVM, so it can differ after a restart. This is the default for the endpoints, and an endpoint can set the option
     * for itself.
     */
    public void setPrefixJobNameWithEndpointId(boolean prefixJobNameWithEndpointId) {
        this.prefixJobNameWithEndpointId = prefixJobNameWithEndpointId;
    }

    public boolean isEnableJmx() {
        return enableJmx;
    }

    /**
     * Whether to register the Quartz scheduler in JMX, so it can be managed from JMX: the component sets the Quartz
     * property org.quartz.scheduler.jmx.export to true, unless the scheduler properties set it already. Only used for
     * the scheduler that the component creates from the scheduler properties.
     */
    public void setEnableJmx(boolean enableJmx) {
        this.enableJmx = enableJmx;
    }

    public String getPropertiesRef() {
        return propertiesRef;
    }

    /**
     * The name of a java.util.Properties or Map in the registry with the Quartz scheduler properties, used when the
     * properties option is not set. It replaces the default file org/quartz/quartz.properties as a whole, like the
     * properties option, and takes precedence over propertiesFile.
     */
    public void setPropertiesRef(String propertiesRef) {
        this.propertiesRef = propertiesRef;
    }

    public Map getProperties() {
        return properties;
    }

    /**
     * The Quartz scheduler properties (the org.quartz. keys, such as org.quartz.threadPool.threadCount) for the
     * scheduler that the component creates. They replace the default file org/quartz/quartz.properties of the Quartz
     * JAR as a whole (they are not merged with it), so they must hold every setting that Quartz needs, such as the
     * thread count of the thread pool. Takes precedence over propertiesRef and propertiesFile.
     */
    public void setProperties(Map properties) {
        this.properties = properties;
    }

    public String getPropertiesFile() {
        return propertiesFile;
    }

    /**
     * The file with the Quartz scheduler properties, used when neither properties nor propertiesRef is set. Loaded from
     * the classpath by default; use the file: prefix for a file on the file system. It replaces the default file
     * org/quartz/quartz.properties as a whole. Without any of these options, the component loads
     * org/quartz/quartz.properties from the Quartz JAR, and not a quartz.properties at the root of the classpath or the
     * file of the org.quartz.properties system property, as Quartz itself does.
     */
    public void setPropertiesFile(String propertiesFile) {
        this.propertiesFile = propertiesFile;
    }

    public boolean isPrefixInstanceName() {
        return prefixInstanceName;
    }

    /**
     * Whether to add the management name of the CamelContext to the instance name of the Quartz scheduler (the Quartz
     * property org.quartz.scheduler.instanceName), such as DefaultQuartzScheduler-camel-1, so each CamelContext has a
     * scheduler of its own. Quartz returns the scheduler it already has in the JVM for an instance name, so with false,
     * the CamelContexts that use the same scheduler properties share one scheduler. Only used for the scheduler that
     * the component creates from the scheduler properties.
     */
    public void setPrefixInstanceName(boolean prefixInstanceName) {
        this.prefixInstanceName = prefixInstanceName;
    }

    public boolean isInterruptJobsOnShutdown() {
        return interruptJobsOnShutdown;
    }

    /**
     * Whether to interrupt the running jobs when the component shuts down the scheduler that it created, instead of
     * waiting for them to complete. The component sets the Quartz property org.quartz.scheduler.interruptJobsOnShutdown
     * and shuts the scheduler down without waiting: an interrupted job stops the routing of its exchange and fails it
     * with a RejectedExecutionException. Use with care, as it is often better to let the jobs complete and shut down
     * gracefully, as the scheduler does by default.
     */
    public void setInterruptJobsOnShutdown(boolean interruptJobsOnShutdown) {
        this.interruptJobsOnShutdown = interruptJobsOnShutdown;
    }

    public boolean isIgnoreExpiredNextFireTime() {
        return ignoreExpiredNextFireTime;
    }

    /**
     * Whether to ignore quartz cannot schedule a trigger because the trigger will never fire in the future. This can
     * happen when using a cron trigger configured to only run in the past.
     *
     * By default, Quartz will fail to schedule the trigger and therefore fail to start the Camel route. You can set
     * this to true which then logs a WARN and then ignore the problem, meaning that the route will never fire in the
     * future.
     */
    public void setIgnoreExpiredNextFireTime(boolean ignoreExpiredNextFireTime) {
        this.ignoreExpiredNextFireTime = ignoreExpiredNextFireTime;
    }

    public SchedulerFactory getSchedulerFactory() {
        if (schedulerFactory == null) {
            try {
                schedulerFactory = createSchedulerFactory();
            } catch (SchedulerException e) {
                throw new RuntimeException(e);
            }
        }
        return schedulerFactory;
    }

    private SchedulerFactory createSchedulerFactory() throws SchedulerException {
        SchedulerFactory answer;

        Properties prop = loadProperties();
        if (prop != null) {

            // force disabling update checker (will do online check over the internet)
            prop.put("org.quartz.scheduler.skipUpdateCheck", "true");
            prop.put("org.terracotta.quartz.skipUpdateCheck", "true");

            // camel context name will be a suffix to use one scheduler per context
            if (isPrefixInstanceName()) {
                String instName = createInstanceName(prop);
                prop.setProperty(StdSchedulerFactory.PROP_SCHED_INSTANCE_NAME, instName);
            }

            if (isInterruptJobsOnShutdown()) {
                prop.setProperty(StdSchedulerFactory.PROP_SCHED_INTERRUPT_JOBS_ON_SHUTDOWN, "true");
            }

            // enable jmx unless configured to not do so
            if (enableJmx && !prop.containsKey("org.quartz.scheduler.jmx.export")) {
                prop.put("org.quartz.scheduler.jmx.export", "true");
                LOG.info("Setting org.quartz.scheduler.jmx.export=true to ensure QuartzScheduler(s) will be enlisted in JMX");
            }

            answer = new StdSchedulerFactory(prop);
        } else {
            // read default props to be able to use a single scheduler per camel context
            // if we need more than one scheduler per context use setScheduler(Scheduler)
            // or setFactory(SchedulerFactory) methods
            warnIfQuartzPropertiesFileIsIgnored();

            // must use classloader from StdSchedulerFactory to work even in OSGi
            InputStream is = StdSchedulerFactory.class.getClassLoader().getResourceAsStream("org/quartz/quartz.properties");
            if (is == null) {
                throw new SchedulerException("Quartz properties file not found in classpath: org/quartz/quartz.properties");
            }
            prop = new Properties();
            try {
                prop.load(is);
            } catch (IOException e) {
                throw new SchedulerException(
                        "Error loading Quartz properties file from classpath: org/quartz/quartz.properties", e);
            } finally {
                IOHelper.close(is);
            }

            // camel context name will be a suffix to use one scheduler per context
            if (isPrefixInstanceName()) {
                // camel context name will be a suffix to use one scheduler per context
                String instName = createInstanceName(prop);
                prop.setProperty(StdSchedulerFactory.PROP_SCHED_INSTANCE_NAME, instName);
            }

            // force disabling update checker (will do online check over the internet)
            prop.put("org.quartz.scheduler.skipUpdateCheck", "true");
            prop.put("org.terracotta.quartz.skipUpdateCheck", "true");

            if (isInterruptJobsOnShutdown()) {
                prop.setProperty(StdSchedulerFactory.PROP_SCHED_INTERRUPT_JOBS_ON_SHUTDOWN, "true");
            }

            // enable jmx unless configured to not do so
            if (enableJmx && !prop.containsKey("org.quartz.scheduler.jmx.export")) {
                prop.put("org.quartz.scheduler.jmx.export", "true");
                LOG.info("Setting org.quartz.scheduler.jmx.export=true to ensure QuartzScheduler(s) will be enlisted in JMX");
            }

            answer = new StdSchedulerFactory(prop);
        }

        if (LOG.isDebugEnabled()) {
            String name = prop.getProperty(StdSchedulerFactory.PROP_SCHED_INSTANCE_NAME);
            LOG.debug("Creating SchedulerFactory: {} with properties: {}", name, prop);
        }
        return answer;
    }

    /**
     * Called when none of the options properties, propertiesRef or propertiesFile is set, so this component loads only
     * org/quartz/quartz.properties. Logs a WARN when a file that Quartz itself would read instead is ignored: when the
     * org.quartz.properties system property is set (the file it names is not checked), or else when a quartz.properties
     * is at the root of the classpath.
     */
    private void warnIfQuartzPropertiesFileIsIgnored() {
        String requestedFile = System.getProperty(StdSchedulerFactory.PROPERTIES_FILE);
        if (requestedFile != null) {
            LOG.warn("The system property {}={} is ignored by the quartz component, which loads org/quartz/quartz.properties"
                     + " unless one of the options properties, propertiesRef or propertiesFile is set."
                     + " Set propertiesFile to use this file (with the file: prefix for a file on the file system),"
                     + " or set propertiesFile=classpath:org/quartz/quartz.properties to keep the default.",
                    StdSchedulerFactory.PROPERTIES_FILE, requestedFile);
        } else if (getCamelContext().getClassResolver().loadResourceAsURL("quartz.properties") != null) {
            LOG.warn("The quartz.properties at the root of the classpath is ignored by the quartz component, which loads"
                     + " org/quartz/quartz.properties unless one of the options properties, propertiesRef or propertiesFile"
                     + " is set. Set propertiesFile=classpath:quartz.properties to use it,"
                     + " or set propertiesFile=classpath:org/quartz/quartz.properties to keep the default.");
        }
    }

    protected String createInstanceName(Properties prop) {
        String instName = prop.getProperty(StdSchedulerFactory.PROP_SCHED_INSTANCE_NAME);

        // camel context name will be a suffix to use one scheduler per context
        String identity = QuartzHelper.getQuartzContextName(getCamelContext());
        if (identity != null) {
            if (instName == null) {
                instName = "scheduler-" + identity;
            } else {
                instName = instName + "-" + identity;
            }
        }
        return instName;
    }

    /**
     * Is the quartz scheduler clustered?
     */
    public boolean isClustered() throws SchedulerException {
        return getScheduler().getMetaData().isJobStoreClustered();
    }

    private Properties loadProperties() throws SchedulerException {
        Properties answer = null;
        if (getProperties() != null) {
            answer = new Properties();
            answer.putAll(getProperties());
        }
        if (answer == null && getPropertiesRef() != null) {
            Map map = CamelContextHelper.mandatoryLookup(getCamelContext(), getPropertiesRef(), Map.class);
            answer = new Properties();
            answer.putAll(map);
        }
        if (answer == null && getPropertiesFile() != null) {
            LOG.info("Loading Quartz properties file from: {}", getPropertiesFile());
            InputStream is = null;
            try {
                is = ResourceHelper.resolveMandatoryResourceAsInputStream(getCamelContext(), getPropertiesFile());
                answer = new Properties();
                answer.load(is);
            } catch (IOException e) {
                throw new SchedulerException("Error loading Quartz properties file: " + getPropertiesFile(), e);
            } finally {
                IOHelper.close(is);
            }
        }
        return answer;
    }

    /**
     * The Quartz SchedulerFactory that creates the scheduler, instead of a StdSchedulerFactory configured from the
     * scheduler properties. The options properties, propertiesRef, propertiesFile, enableJmx and prefixInstanceName are
     * then not used.
     */
    public void setSchedulerFactory(SchedulerFactory schedulerFactory) {
        this.schedulerFactory = schedulerFactory;
    }

    public Scheduler getScheduler() {
        return scheduler;
    }

    /**
     * Adds a task to be executed as part of initializing and starting the scheduler; or executes the task if the
     * scheduler has already been started.
     */
    public void addScheduleInitTask(SchedulerInitTask task) {
        if (schedulerInitTasksDone) {
            // task already done then run the task now
            try {
                task.initializeTask(scheduler);
            } catch (Exception e) {
                throw RuntimeCamelException.wrapRuntimeException(e);
            }
        } else {
            this.schedulerInitTasks.add(task);
        }
    }

    /**
     * The Quartz scheduler to use, instead of the one that the component creates. When not set, the single Scheduler in
     * the registry is used, such as the one of spring-boot-starter-quartz. The component does not configure this
     * scheduler (the options properties, propertiesRef, propertiesFile, schedulerFactory, enableJmx, prefixInstanceName
     * and interruptJobsOnShutdown are not used) and does not shut it down. It starts it once the routes have started,
     * unless autoStartScheduler is false or the scheduler is already running.
     */
    public void setScheduler(Scheduler scheduler) {
        this.scheduler = scheduler;
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        Boolean autoStartScheduler = getAndRemoveParameter(parameters, "autoStartScheduler", Boolean.class);
        if (autoStartScheduler != null) {
            this.autoStartScheduler = autoStartScheduler;
        }
        // the endpoint option applies to this endpoint only, and the component option is the default
        Boolean prefix = getAndRemoveParameter(parameters, "prefixJobNameWithEndpointId", Boolean.class);
        boolean prefixJobNameWithEndpointId = prefix != null ? prefix : this.prefixJobNameWithEndpointId;

        // Extract trigger.XXX and job.XXX properties to be set on the endpoint below
        Map<String, Object> triggerParameters = PropertiesHelper.extractProperties(parameters, "trigger.");
        Map<String, Object> jobParameters = PropertiesHelper.extractProperties(parameters, "job.");

        // Create quartz endpoint
        QuartzEndpoint result = new QuartzEndpoint(uri, this);
        TriggerKey triggerKey = createTriggerKey(uri, remaining, result, prefixJobNameWithEndpointId);
        result.setTriggerKey(triggerKey);
        result.setTriggerParameters(triggerParameters);
        result.setJobParameters(jobParameters);
        if (autoStartScheduler != null) {
            result.setAutoStartScheduler(autoStartScheduler);
        }
        result.setPrefixJobNameWithEndpointId(prefixJobNameWithEndpointId);
        // special for cron where we replace + as space
        String cron = getAndRemoveParameter(parameters, "cron", String.class);
        if (cron != null) {
            // replace + as space
            cron = cron.replace('+', ' ');
            result.setCron(cron);
        }
        result.setIgnoreExpiredNextFireTime(ignoreExpiredNextFireTime);
        setProperties(result, parameters);
        return result;
    }

    private TriggerKey createTriggerKey(
            String uri, String remaining, QuartzEndpoint endpoint, boolean prefixJobNameWithEndpointId)
            throws Exception {
        // Parse uri for trigger name and group
        URI u = new URI(uri);
        String path = StringHelper.after(u.getPath(), "/");
        String host = u.getHost();

        // host can be null if the uri did contain invalid host characters such as an underscore
        if (host == null) {
            host = StringHelper.before(remaining, "/");
            if (host == null) {
                host = remaining;
            }
        }

        // Trigger group can be optional, if so set it to this context's unique name
        String name;
        String group;
        if (ObjectHelper.isNotEmpty(path) && ObjectHelper.isNotEmpty(host)) {
            group = host;
            name = path;
        } else {
            String camelContextName = QuartzHelper.getQuartzContextName(getCamelContext());
            group = camelContextName == null ? "Camel" : "Camel_" + camelContextName;
            name = ObjectHelper.isNotEmpty(path) ? path : host;
        }

        if (prefixJobNameWithEndpointId) {
            name = endpoint.getId() + "_" + name;
        }

        return new TriggerKey(name, group);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        if (scheduler == null) {
            createAndInitScheduler();
        } else if (!shouldStopScheduler) {
            // a scheduler set on this component, or autowired from the registry, can already run (Spring starts the
            // scheduler of spring-boot-starter-quartz before Camel), and the endpoints add their jobs when they start:
            // store the CamelContext now, so their jobs find it before onCamelContextFullyStarted
            storeCamelContextInQuartzContext();
            warnIfSchedulerOptionsAreIgnored();
            warnIfSchedulerIsRunning();
        }
    }

    /**
     * Called when the scheduler was set on this component, or autowired from the registry: the options that configure
     * the scheduler this component creates are not used.
     */
    private void warnIfSchedulerOptionsAreIgnored() throws SchedulerException {
        List<String> ignored = new ArrayList<>(3);
        if (properties != null) {
            ignored.add("properties");
        }
        if (propertiesRef != null) {
            ignored.add("propertiesRef");
        }
        if (propertiesFile != null) {
            ignored.add("propertiesFile");
        }
        if (!ignored.isEmpty()) {
            LOG.warn("The options {} of the quartz component are ignored, as the Quartz scheduler {} is set on the component"
                     + " or autowired from the registry. Configure that scheduler instead.",
                    String.join(", ", ignored), scheduler.getSchedulerName());
        }
    }

    /**
     * Called when the scheduler was set on this component, or autowired from the registry. When it already runs, a job
     * that fires before the consumer of its route has started is lost (the route is not started yet, or this component
     * is not started yet for a trigger in a persistent job store). No WARN for a scheduler that this component started,
     * before a restart of the CamelContext.
     */
    private void warnIfSchedulerIsRunning() throws SchedulerException {
        if (!schedulerStartedByComponent && scheduler.isStarted() && !scheduler.isInStandbyMode()) {
            LOG.warn("The Quartz scheduler {} set on the quartz component or autowired from the registry is already running,"
                     + " so a trigger that fires before its route has started is lost."
                     + " Let the quartz component start the scheduler once the routes have started"
                     + " (autoStartScheduler=true, the default): with spring-boot-starter-quartz,"
                     + " set spring.quartz.auto-startup=false.",
                    scheduler.getSchedulerName());
        }
    }

    private void createAndInitScheduler() throws SchedulerException {
        LOG.debug("Creating and initializing Quartz scheduler");
        shouldStopScheduler = true;
        scheduler = createScheduler();

        SchedulerContext quartzContext = storeCamelContextInQuartzContext();

        // Set camel job counts to zero. We needed this to prevent shutdown in case there are multiple Camel contexts
        // that have not completed yet, and the last one with job counts to zero will eventually shut down.
        quartzContext.computeIfAbsent(QuartzConstants.QUARTZ_CAMEL_JOBS_COUNT, k -> new AtomicInteger());
    }

    private SchedulerContext storeCamelContextInQuartzContext() throws SchedulerException {
        // Store CamelContext into QuartzContext space
        SchedulerContext quartzContext = scheduler.getContext();
        String camelContextName = QuartzHelper.getQuartzContextName(getCamelContext());
        LOG.debug("Storing camelContextName={} into Quartz Context space", camelContextName);
        quartzContext.put(QuartzConstants.QUARTZ_CAMEL_CONTEXT + "-" + camelContextName, getCamelContext());
        return quartzContext;
    }

    private Scheduler createScheduler() throws SchedulerException {
        return getSchedulerFactory().getScheduler();
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();

        if (scheduler != null && shouldStopScheduler) {
            if (isInterruptJobsOnShutdown()) {
                LOG.info("Shutting down Quartz scheduler (will interrupts jobs to shutdown quicker)");
                scheduler.shutdown(false);
                scheduler = null;
            } else {
                AtomicInteger number = (AtomicInteger) scheduler.getContext().get(QuartzConstants.QUARTZ_CAMEL_JOBS_COUNT);
                if (number != null && number.get() > 0) {
                    LOG.info("Cannot shutdown Quartz scheduler: {} as there are still {} jobs registered",
                            scheduler.getSchedulerName(), number.get());
                } else {
                    LOG.info("Shutting down Quartz scheduler (will wait for all jobs to complete first)");
                    scheduler.shutdown(true);
                    scheduler = null;
                }
            }
        }
    }

    @Override
    public void onCamelContextStarted(CamelContext context, boolean alreadyStarted) throws Exception {
        if (alreadyStarted) {
            // a route may have been added or starter after CamelContext is started, so ensure we start the scheduler
            doStartScheduler();
        }
    }

    @Override
    public void onCamelContextFullyStarted(CamelContext context, boolean alreadyStarted) throws Exception {
        doStartScheduler();
    }

    protected void doStartScheduler() throws Exception {
        // If Camel has already started and then user adds a route dynamically, we need to ensure
        // to create and init the scheduler first.
        if (scheduler == null) {
            createAndInitScheduler();
        } else {
            // in case custom scheduler was injected (i.e., created elsewhere); we may need to add
            // current camel context to quartz context so jobs have access
            storeCamelContextInQuartzContext();
        }

        // initialize scheduler tasks
        for (SchedulerInitTask task : schedulerInitTasks) {
            task.initializeTask(scheduler);
        }
        // cleanup tasks as they need only to be triggered once
        schedulerInitTasks.clear();
        schedulerInitTasksDone = true;

        // Now the scheduler is ready, let's see how we should start it.
        if (!autoStartScheduler) {
            LOG.info("Not starting Quartz scheduler: {} because autoStartScheduler is set to false", scheduler);
        } else {
            if (scheduler.isStarted()) {
                LOG.info("The Quartz scheduler: {} has already been started", scheduler);
            } else {
                LOG.info("Starting Quartz scheduler: {}", scheduler);
                scheduler.start();
                schedulerStartedByComponent = true;
            }
        }
    }
}
