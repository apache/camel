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
package org.apache.camel.support;

import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.LoggingLevel;
import org.apache.camel.spi.PollingConsumerPollStrategy;
import org.apache.camel.spi.ScheduledPollConsumerScheduler;
import org.apache.camel.spi.UriParam;
import org.apache.camel.util.PropertiesHelper;

/**
 * A base class for {@link org.apache.camel.Endpoint} which creates a {@link ScheduledPollConsumer}
 */
public abstract class ScheduledPollEndpoint extends DefaultEndpoint {

    private static final String SPRING_SCHEDULER
            = "org.apache.camel.spring.pollingconsumer.SpringScheduledPollConsumerScheduler";
    private static final String QUARTZ_SCHEDULER = "org.apache.camel.pollconsumer.quartz.QuartzScheduledPollConsumerScheduler";

    private static final int DEFAULT_INITIAL_DELAY = 1000;
    private static final int DEFAULT_DELAY = 500;

    private transient ScheduledPollConsumerScheduler consumerScheduler;

    // if adding more options then align with org.apache.camel.support.ScheduledPollConsumer
    @UriParam(defaultValue = "true", label = "consumer,scheduler",
              description = "Whether the scheduler should be auto started.")
    private boolean startScheduler = true;
    @UriParam(defaultValue = "" + DEFAULT_INITIAL_DELAY, label = "consumer,scheduler",
              description = "Milliseconds before the first poll starts.")
    private long initialDelay = -1;
    @UriParam(defaultValue = "" + DEFAULT_DELAY, label = "consumer,scheduler",
              description = "Milliseconds before the next poll.")
    private long delay = -1;
    @UriParam(defaultValue = "MILLISECONDS", label = "consumer,scheduler",
              description = "Time unit for initialDelay and delay options.")
    private TimeUnit timeUnit = TimeUnit.MILLISECONDS;
    @UriParam(defaultValue = "true", label = "consumer,scheduler",
              description = "Controls if fixed delay or fixed rate is used. See ScheduledExecutorService in JDK for details.")
    private boolean useFixedDelay = true;
    @UriParam(label = "consumer,advanced",
              description = "A pluggable org.apache.camel.spi.PollingConsumerPollStrategy allowing you to provide your custom implementation"
                            + " to control error handling usually occurred during the poll operation before an Exchange have been created and being routed in Camel."
                            + " In other words the error occurred while the polling was gathering information, for instance access to a file network failed"
                            + " so Camel cannot access it to scan for files. The default implementation will log the caused exception at WARN level and ignore it.")
    private PollingConsumerPollStrategy pollStrategy;
    @UriParam(defaultValue = "TRACE", label = "consumer,scheduler",
              description = "The consumer logs a start/complete log line when it polls. This option allows you to configure the logging level for that.")
    private LoggingLevel runLoggingLevel = LoggingLevel.TRACE;
    @UriParam(label = "consumer",
              description = "If the polling consumer did not poll any files, you can enable this option to send an empty message (no body) instead.")
    private boolean sendEmptyMessageWhenIdle;
    @UriParam(label = "consumer,scheduler",
              description = "If greedy is enabled, then the ScheduledPollConsumer will run immediately again, if the previous run polled 1 or more messages.")
    private boolean greedy;
    @UriParam(defaultValue = "none", label = "consumer,scheduler",
              description = "The scheduler that fires the polls of the consumer: none (the default) uses the built-in scheduler of the consumer,"
                            + " spring or quartz uses the scheduler of camel-spring or camel-quartz, and a reference such as #myScheduler"
                            + " uses a custom org.apache.camel.spi.ScheduledPollConsumerScheduler from the registry. With a scheduler"
                            + " other than none, the options initialDelay, useFixedDelay, timeUnit and scheduledExecutorService may not be in use.")
    private Object scheduler = "none";
    @UriParam(prefix = "scheduler.", multiValue = true, label = "consumer,scheduler",
              description = "To configure additional properties when using a custom scheduler or any of the Quartz, Spring based scheduler.")
    private Map<String, Object> schedulerProperties;
    @UriParam(label = "consumer,scheduler",
              description = "Allows for configuring a custom/shared thread pool to use for the consumer. By default each consumer has its own single threaded thread pool."
                            + " This option allows you to share a thread pool among multiple consumers.")
    private ScheduledExecutorService scheduledExecutorService;
    @UriParam(label = "consumer,scheduler",
              description = "To let the scheduled polling consumer backoff if there has been a number of subsequent idles/errors in a row."
                            + " The multiplier is then the number of polls that will be skipped before the next actual attempt is happening again."
                            + " When this option is in use then backoffIdleThreshold and/or backoffErrorThreshold must also be configured.")
    private int backoffMultiplier;
    @UriParam(label = "consumer,scheduler",
              description = "The number of subsequent idle polls that should happen before the backoffMultipler should kick-in.")
    private int backoffIdleThreshold;
    @UriParam(label = "consumer,scheduler",
              description = "The number of subsequent error polls (failed due some error) that should happen before the backoffMultipler should kick-in.")
    private int backoffErrorThreshold;
    @UriParam(label = "consumer,scheduler", defaultValue = "0",
              description = "Specifies a maximum limit of number of fires. So if you set it to 1, the scheduler will only fire once."
                            + " If you set it to 5, it will only fire five times. A value of zero or negative means fire forever.")
    private long repeatCount;
    @UriParam(label = "consumer,scheduler", defaultValue = "0", javaType = "java.time.Duration",
              description = "How long a poll may run before the health check of the consumer reports DOWN."
                            + " The health check is otherwise based on the polls that are done, so it stays UP while a poll hangs,"
                            + " for example on a read without timeout from a connection that went silent."
                            + " A poll includes routing the messages it polled, so set this above the longest poll you expect."
                            + " The poll is not interrupted. The value is in millis (not affected by timeUnit)."
                            + " The default 0 turns this off.")
    private long healthCheckMaxPollDuration;

    protected ScheduledPollEndpoint(String endpointUri, Component component) {
        super(endpointUri, component);
    }

    protected ScheduledPollEndpoint() {
    }

    @Override
    protected void configureConsumer(Consumer consumer) throws Exception {
        super.configureConsumer(consumer);
        doConfigureConsumer(consumer);
    }

    @Override
    public void configureProperties(Map<String, Object> options) {
        configureScheduledPollConsumerProperties(options);
        super.configureProperties(options);
    }

    protected void configureScheduledPollConsumerProperties(Map<String, Object> options) {
        // special for scheduled poll consumers as we want to allow end users to configure its options
        // from the URI parameters without the consumer. prefix
        if (!options.isEmpty()) {
            Map<String, Object> schedulerProperties = PropertiesHelper.extractProperties(options, "scheduler.");
            if (!schedulerProperties.isEmpty()) {
                setSchedulerProperties(schedulerProperties);
            }
        }

        // options take precedence
        Object schedulerKey = options.getOrDefault("scheduler", scheduler);
        if (schedulerKey != null) {
            if ("spring".equals(schedulerKey)) {
                // special for scheduler if its "spring" or "quartz"
                try {
                    Class<? extends ScheduledPollConsumerScheduler> clazz = getCamelContext().getClassResolver()
                            .resolveMandatoryClass(SPRING_SCHEDULER, ScheduledPollConsumerScheduler.class);
                    consumerScheduler = getCamelContext().getInjector().newInstance(clazz);
                } catch (ClassNotFoundException e) {
                    throw new IllegalArgumentException(
                            "Cannot load " + SPRING_SCHEDULER
                                                       + " from classpath. Make sure camel-spring.jar is on the classpath.",
                            e);
                }
            } else if ("quartz".equals(schedulerKey)) {
                // special for scheduler if its "spring" or "quartz"
                try {
                    Class<? extends ScheduledPollConsumerScheduler> clazz = getCamelContext().getClassResolver()
                            .resolveMandatoryClass(QUARTZ_SCHEDULER, ScheduledPollConsumerScheduler.class);
                    consumerScheduler = getCamelContext().getInjector().newInstance(clazz);
                } catch (ClassNotFoundException e) {
                    throw new IllegalArgumentException(
                            "Cannot load " + QUARTZ_SCHEDULER
                                                       + " from classpath. Make sure camel-quartz.jar is on the classpath.",
                            e);
                }
            } else if (!"none".equals(schedulerKey)) {
                if (schedulerKey instanceof String str) {
                    // must refer to a custom scheduler by the given name
                    if (EndpointHelper.isReferenceParameter(str)) {
                        str = str.substring(1);
                    }
                    consumerScheduler = CamelContextHelper.mandatoryLookup(getCamelContext(), str,
                            ScheduledPollConsumerScheduler.class);
                } else if (schedulerKey instanceof ScheduledPollConsumerScheduler scheduler) {
                    consumerScheduler = scheduler;
                } else {
                    throw new IllegalArgumentException(
                            "Scheduler must either be a reference to a custom scheduler or an ScheduledPollConsumerScheduler type, was: "
                                                       + schedulerKey.getClass().getName());
                }
            }
        }
    }

    protected void doConfigureConsumer(Consumer consumer) {
        if (consumer instanceof ScheduledPollConsumer spc) {
            spc.setBackoffErrorThreshold(backoffErrorThreshold);
            spc.setBackoffIdleThreshold(backoffIdleThreshold);
            spc.setBackoffMultiplier(backoffMultiplier);
            spc.setRepeatCount(repeatCount);
            spc.setHealthCheckMaxPollDuration(healthCheckMaxPollDuration);
            if (delay < 0) {
                // compute the default delay that are millis to use current time unit
                long value = timeUnit.convert(DEFAULT_DELAY, TimeUnit.MILLISECONDS);
                if (value <= 0) {
                    // delay must be at least 1
                    value = 1;
                }
                spc.setDelay(value);
            } else {
                spc.setDelay(delay);
            }
            spc.setGreedy(greedy);
            if (initialDelay < 0) {
                // compute the default delay that are millis to use current time unit
                long value = timeUnit.convert(DEFAULT_INITIAL_DELAY, TimeUnit.MILLISECONDS);
                spc.setInitialDelay(value);
            } else {
                spc.setInitialDelay(initialDelay);
            }
            spc.setPollStrategy(pollStrategy);
            spc.setRunLoggingLevel(runLoggingLevel);
            spc.setScheduledExecutorService(scheduledExecutorService);
            spc.setSendEmptyMessageWhenIdle(sendEmptyMessageWhenIdle);
            spc.setTimeUnit(timeUnit);
            spc.setUseFixedDelay(useFixedDelay);
            spc.setStartScheduler(startScheduler);
            spc.setScheduler(consumerScheduler);
            spc.setSchedulerProperties(schedulerProperties);
        }
    }

    public boolean isStartScheduler() {
        return startScheduler;
    }

    /**
     * Whether the scheduler should be auto started.
     */
    public void setStartScheduler(boolean startScheduler) {
        this.startScheduler = startScheduler;
    }

    public long getInitialDelay() {
        return initialDelay;
    }

    /**
     * Milliseconds before the first poll starts.
     */
    public void setInitialDelay(long initialDelay) {
        this.initialDelay = initialDelay;
    }

    public long getDelay() {
        return delay;
    }

    /**
     * Milliseconds before the next poll.
     */
    public void setDelay(long delay) {
        this.delay = delay;
    }

    /**
     * Gets the default delay.
     */
    public long getDefaultDelay() {
        return DEFAULT_DELAY;
    }

    public TimeUnit getTimeUnit() {
        return timeUnit;
    }

    /**
     * Time unit for initialDelay and delay options.
     */
    public void setTimeUnit(TimeUnit timeUnit) {
        this.timeUnit = timeUnit;
    }

    public boolean isUseFixedDelay() {
        return useFixedDelay;
    }

    /**
     * Controls if fixed delay or fixed rate is used. See ScheduledExecutorService in JDK for details.
     */
    public void setUseFixedDelay(boolean useFixedDelay) {
        this.useFixedDelay = useFixedDelay;
    }

    public PollingConsumerPollStrategy getPollStrategy() {
        return pollStrategy;
    }

    /**
     * A pluggable org.apache.camel.spi.PollingConsumerPollStrategy allowing you to provide your custom implementation
     * to control error handling usually occurred during the poll operation before an Exchange have been created and
     * being routed in Camel. In other words the error occurred while the polling was gathering information, for
     * instance access to a file network failed so Camel cannot access it to scan for files. The default implementation
     * will log the caused exception at WARN level and ignore it.
     */
    public void setPollStrategy(PollingConsumerPollStrategy pollStrategy) {
        this.pollStrategy = pollStrategy;
        // we are allowed to change poll strategy
    }

    public LoggingLevel getRunLoggingLevel() {
        return runLoggingLevel;
    }

    /**
     * The consumer logs a start/complete log line when it polls. This option allows you to configure the logging level
     * for that.
     */
    public void setRunLoggingLevel(LoggingLevel runLoggingLevel) {
        this.runLoggingLevel = runLoggingLevel;
    }

    public boolean isSendEmptyMessageWhenIdle() {
        return sendEmptyMessageWhenIdle;
    }

    /**
     * If the polling consumer did not poll any files, you can enable this option to send an empty message (no body)
     * instead.
     */
    public void setSendEmptyMessageWhenIdle(boolean sendEmptyMessageWhenIdle) {
        this.sendEmptyMessageWhenIdle = sendEmptyMessageWhenIdle;
    }

    public boolean isGreedy() {
        return greedy;
    }

    /**
     * If greedy is enabled, then the ScheduledPollConsumer will run immediately again, if the previous run polled 1 or
     * more messages.
     */
    public void setGreedy(boolean greedy) {
        this.greedy = greedy;
    }

    /**
     * The scheduler that fires the polls of the consumer: none (the default) uses the built-in scheduler of the
     * consumer, spring or quartz uses the scheduler of camel-spring or camel-quartz, and a reference such as
     * #myScheduler uses a custom org.apache.camel.spi.ScheduledPollConsumerScheduler from the registry. With a
     * scheduler other than none, the options initialDelay, useFixedDelay, timeUnit and scheduledExecutorService may not
     * be in use.
     */
    public void setScheduler(Object schedulerName) {
        this.scheduler = schedulerName;
    }

    public Object getScheduler() {
        return scheduler;
    }

    public Map<String, Object> getSchedulerProperties() {
        return schedulerProperties;
    }

    /**
     * To configure additional properties when using a custom scheduler or any of the Quartz, Spring based scheduler.
     */
    public void setSchedulerProperties(Map<String, Object> schedulerProperties) {
        this.schedulerProperties = schedulerProperties;
    }

    public ScheduledExecutorService getScheduledExecutorService() {
        return scheduledExecutorService;
    }

    /**
     * Allows for configuring a custom/shared thread pool to use for the consumer. By default each consumer has its own
     * single threaded thread pool. This option allows you to share a thread pool among multiple consumers.
     */
    public void setScheduledExecutorService(ScheduledExecutorService scheduledExecutorService) {
        this.scheduledExecutorService = scheduledExecutorService;
    }

    public int getBackoffMultiplier() {
        return backoffMultiplier;
    }

    /**
     * To let the scheduled polling consumer backoff if there has been a number of subsequent idles/errors in a row. The
     * multiplier is then the number of polls that will be skipped before the next actual attempt is happening again.
     * When this option is in use then backoffIdleThreshold and/or backoffErrorThreshold must also be configured.
     */
    public void setBackoffMultiplier(int backoffMultiplier) {
        this.backoffMultiplier = backoffMultiplier;
    }

    public int getBackoffIdleThreshold() {
        return backoffIdleThreshold;
    }

    /**
     * The number of subsequent idle polls that should happen before the backoffMultipler should kick-in.
     */
    public void setBackoffIdleThreshold(int backoffIdleThreshold) {
        this.backoffIdleThreshold = backoffIdleThreshold;
    }

    public int getBackoffErrorThreshold() {
        return backoffErrorThreshold;
    }

    /**
     * The number of subsequent error polls (failed due some error) that should happen before the backoffMultipler
     * should kick-in.
     */
    public void setBackoffErrorThreshold(int backoffErrorThreshold) {
        this.backoffErrorThreshold = backoffErrorThreshold;
    }

    public long getRepeatCount() {
        return repeatCount;
    }

    /**
     * Specifies a maximum limit of number of fires. So if you set it to 1, the scheduler will only fire once. If you
     * set it to 5, it will only fire five times. A value of zero or negative means fire forever.
     */
    public void setRepeatCount(long repeatCount) {
        this.repeatCount = repeatCount;
    }

    public long getHealthCheckMaxPollDuration() {
        return healthCheckMaxPollDuration;
    }

    /**
     * How long a poll may run before the health check of the consumer reports DOWN. The health check is otherwise based
     * on the polls that are done, so it stays UP while a poll hangs, for example on a read without timeout from a
     * connection that went silent. A poll includes routing the messages it polled, so set this above the longest poll
     * you expect. The poll is not interrupted. The value is in millis (not affected by timeUnit). The default 0 turns
     * this off.
     *
     * @since 4.24
     */
    public void setHealthCheckMaxPollDuration(long healthCheckMaxPollDuration) {
        this.healthCheckMaxPollDuration = healthCheckMaxPollDuration;
    }

}
