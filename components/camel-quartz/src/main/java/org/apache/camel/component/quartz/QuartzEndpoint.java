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

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.AsyncProcessor;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.Route;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.util.ObjectHelper;
import org.quartz.Calendar;
import org.quartz.CronTrigger;
import org.quartz.Job;
import org.quartz.JobBuilder;
import org.quartz.JobDataMap;
import org.quartz.JobDetail;
import org.quartz.JobPersistenceException;
import org.quartz.ObjectAlreadyExistsException;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.SimpleTrigger;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;
import org.quartz.spi.OperableTrigger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.quartz.CronScheduleBuilder.cronSchedule;
import static org.quartz.SimpleScheduleBuilder.simpleSchedule;

/**
 * Generate messages on a schedule using the cron and simple triggers of the Quartz Scheduler.
 */
@UriEndpoint(firstVersion = "2.12.0", scheme = "quartz", title = "Quartz", syntax = "quartz:groupName/triggerName",
             remote = false, consumerOnly = true, category = { Category.SCHEDULING },
             headersClass = QuartzConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.NULL, description = "No body: the message only starts the route"))
public class QuartzEndpoint extends DefaultEndpoint {

    private static final Logger LOG = LoggerFactory.getLogger(QuartzEndpoint.class);

    private TriggerKey triggerKey;

    private volatile AsyncProcessor processor;

    // An internal variables to track whether a job has been in scheduler or not, and has it paused or not.
    private final AtomicBoolean jobAdded = new AtomicBoolean();
    private final AtomicBoolean jobPaused = new AtomicBoolean();

    @UriPath(description = "The trigger group, which is also the group of the job. The group and the trigger name"
                           + " identify the trigger in the scheduler, and must be unique. Without a group in the URI, the"
                           + " group is Camel_ followed by the management name of the CamelContext.",
             defaultValue = "Camel")
    private String groupName;
    @UriPath(description = "The name of the trigger, which is also the name of the job. The group and the trigger name"
                           + " identify the trigger in the scheduler, and must be unique.")
    @Metadata(required = true)
    private String triggerName;
    @UriParam(description = "The cron expression of a cron trigger, such as 0 0/5 12-18 ? * MON-FRI, with the fields"
                            + " second, minute, hour, day of month, month, day of week and an optional year (the syntax of"
                            + " the Quartz CronExpression). In the endpoint URI, a + can be used instead of a space. Without"
                            + " a cron expression, the endpoint uses a simple trigger (see trigger.repeatInterval and"
                            + " trigger.repeatCount).")
    private String cron;
    @UriParam(description = "Whether to use a stateful job, which Quartz does not run concurrently"
                            + " (@DisallowConcurrentExecution) and whose JobDataMap it stores again after each run"
                            + " (@PersistJobDataAfterExecution): a fire waits until the previous run of the job has"
                            + " completed. By default, the job runs again in another thread of the scheduler when the"
                            + " trigger fires before the previous run has completed.")
    private boolean stateful;
    @UriParam(label = "advanced",
              description = "Whether to start the route even if the trigger will never fire, such as a cron trigger whose"
                            + " cron expression only matches past times, or whose end time (trigger.endAt) has passed: the"
                            + " endpoint does not schedule the trigger then, and logs a WARN. By default, Quartz refuses to"
                            + " schedule such a trigger, and the route fails to start.")
    private boolean ignoreExpiredNextFireTime;
    @UriParam(defaultValue = "true",
              description = "Whether to remove the trigger from the scheduler (unschedule it) when the endpoint stops,"
                            + " such as when the route is removed or the CamelContext stops. Quartz then deletes the job too,"
                            + " unless it is durable (durableJob). With false, the trigger stays in the scheduler, paused,"
                            + " and the endpoint with the same group and trigger name resumes it when its route starts, also"
                            + " after a restart with a persistent job store. Cannot be true together with pauseJob. Not done"
                            + " with a clustered job store, or when the scheduler is already shut down.")
    private boolean deleteJob = true;
    @UriParam(description = "Whether to pause the trigger, and keep it in the scheduler, when the endpoint stops, such as"
                            + " when the route is removed or the CamelContext stops. Requires deleteJob=false: the route"
                            + " fails to start when both are true. The consumer already pauses the trigger when the route"
                            + " stops, so with deleteJob=false the trigger is also kept paused without this option. Not done"
                            + " with a clustered job store.")
    private boolean pauseJob;
    @UriParam(description = "Whether the job is durable: Quartz keeps it stored when no trigger points to it anymore, such"
                            + " as after the endpoint removed its trigger (deleteJob). A job that is not durable is deleted"
                            + " with its last trigger.")
    private boolean durableJob;
    @UriParam(description = "Whether the job requests recovery: when the scheduler stops abruptly (it crashes) while the"
                            + " job runs, Quartz runs the job again when the scheduler starts again, or on another node of a"
                            + " clustered scheduler (fail-over). This needs a persistent job store, such as the JDBC job"
                            + " store.")
    private boolean recoverableJob;
    @UriParam(label = "scheduler", defaultValue = "500", javaType = "java.time.Duration",
              description = "The delay of the start time of the trigger (the earliest time it fires) after the endpoint"
                            + " schedules it, when the scheduler is already started, such as for a route added after the"
                            + " CamelContext has started: this lets the consumer start before the job fires. When the"
                            + " scheduler is not started yet, the start time is the current time, so a simple trigger"
                            + " fires first when the component starts the scheduler. A negative value moves the start time into the"
                            + " past, also when the scheduler is not started yet. With a cron trigger, trigger.startAt"
                            + " replaces this start time.")
    private long triggerStartDelay = 500;
    @Deprecated
    @UriParam(label = "scheduler", defaultValue = "true",
              description = "Whether the component starts the Quartz scheduler once the CamelContext has started (and when"
                            + " a route is added later), unless the scheduler is already running. The scheduler is shared"
                            + " by the quartz endpoints: setting this option on an endpoint sets the option of the component,"
                            + " for all its endpoints.")
    @Metadata(deprecationNote = "Configure autoStartScheduler on the quartz component; the scheduler is shared by all"
                                + " quartz endpoints.")
    private boolean autoStartScheduler = true;
    @UriParam(label = "advanced",
              description = "Whether the JobDataMap of the job holds the name of the CamelContext, instead of its"
                            + " management name (the default). The job uses this name to find the CamelContext when it"
                            + " fires: the component registers the CamelContext in the scheduler context by its"
                            + " management name, and when no CamelContext is registered by the name of the job, the job"
                            + " uses the CamelContext with that name in the scheduler context.")
    private boolean usingFixedCamelContextName;
    @UriParam(label = "advanced",
              description = "Whether to prefix the trigger name, which is also the name of the job, with the id of the"
                            + " endpoint and an underscore, such as endpoint3_myTimer. The endpoint id is generated in the"
                            + " order the endpoints are created in the JVM, so it can differ after a restart. When not set"
                            + " on the endpoint, the option of the component is used.")
    private boolean prefixJobNameWithEndpointId;
    @UriParam(prefix = "trigger.", multiValue = true, label = "advanced",
              description = "Options of the Quartz trigger. A cron trigger supports timeZone (a java.util.TimeZone ID,"
                            + " such as Europe/Stockholm; an ID that Java does not know means GMT), startAt and endAt (a"
                            + " date in the format yyyy-MM-dd'T'HH:mm:ssz, such as 2026-11-30T14:00:00UTC). A simple"
                            + " trigger supports repeatCount (the number of times it repeats after the first fire: 0 fires"
                            + " once, -1, the default, repeats without limit) and repeatInterval (the time between two fires"
                            + " in milliseconds, 1000 by default, which must be greater than 0 when the trigger repeats). Any"
                            + " other option is set as a bean property of the trigger, such as misfireInstruction: the"
                            + " endpoint sets the misfire instruction to 1 (MISFIRE_INSTRUCTION_FIRE_NOW of a simple"
                            + " trigger, MISFIRE_INSTRUCTION_FIRE_ONCE_NOW of a cron trigger), instead of the smart policy"
                            + " (0) of Quartz. An option that the trigger does not have is ignored. When the scheduler starts after the start"
                            + " time of the trigger, the missed fire times fire one after the other. So with a short"
                            + " repeatInterval, the first fires can come faster than the interval.")
    private Map<String, Object> triggerParameters;
    @UriParam(prefix = "job.", multiValue = true, label = "advanced",
              description = "Options of the Quartz job (the JobDetail), set as its bean properties, such as description."
                            + " An option that the job does not have is ignored.")
    private Map<String, Object> jobParameters;
    @UriParam(label = "advanced",
              description = "A Quartz Calendar that excludes times from the schedule of the trigger, such as holidays: the"
                            + " trigger does not fire at a time that the calendar excludes. The endpoint adds it to the"
                            + " scheduler under the name CamelQuartzCustomCalendar_ followed by the group, an underscore and the trigger name, and deletes it"
                            + " when it removes the trigger (deleteJob).")
    private Calendar customCalendar;

    public QuartzEndpoint(String uri, QuartzComponent quartzComponent) {
        super(uri, quartzComponent);
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    public String getGroupName() {
        return triggerKey.getGroup();
    }

    public String getTriggerName() {
        return triggerKey.getName();
    }

    /**
     * The name of the trigger, which is also the name of the job. The group and the trigger name identify the trigger
     * in the scheduler, and must be unique.
     */
    public void setTriggerName(String triggerName) {
        this.triggerName = triggerName;
    }

    public String getCron() {
        return cron;
    }

    public boolean isStateful() {
        return stateful;
    }

    public boolean isIgnoreExpiredNextFireTime() {
        return ignoreExpiredNextFireTime;
    }

    /**
     * Whether to start the route even if the trigger will never fire, such as a cron trigger whose cron expression only
     * matches past times, or whose end time (trigger.endAt) has passed: the endpoint does not schedule the trigger
     * then, and logs a WARN. By default, Quartz refuses to schedule such a trigger, and the route fails to start.
     */
    public void setIgnoreExpiredNextFireTime(boolean ignoreExpiredNextFireTime) {
        this.ignoreExpiredNextFireTime = ignoreExpiredNextFireTime;
    }

    public long getTriggerStartDelay() {
        return triggerStartDelay;
    }

    public boolean isDeleteJob() {
        return deleteJob;
    }

    public boolean isPauseJob() {
        return pauseJob;
    }

    /**
     * Whether to pause the trigger, and keep it in the scheduler, when the endpoint stops, such as when the route is
     * removed or the CamelContext stops. Requires deleteJob=false: the route fails to start when both are true. The
     * consumer already pauses the trigger when the route stops, so with deleteJob=false the trigger is also kept paused
     * without this option. Not done with a clustered job store.
     */
    public void setPauseJob(boolean pauseJob) {
        this.pauseJob = pauseJob;
    }

    /**
     * The delay of the start time of the trigger (the earliest time it fires) after the endpoint schedules it, when the
     * scheduler is already started, such as for a route added after the CamelContext has started: this lets the
     * consumer start before the job fires. When the scheduler is not started yet, the start time is the current time,
     * so a simple trigger fires first when the component starts the scheduler. A negative value moves the start time
     * into the past, also when the scheduler is not started yet. With a cron trigger, trigger.startAt replaces this
     * start time.
     */
    public void setTriggerStartDelay(long triggerStartDelay) {
        this.triggerStartDelay = triggerStartDelay;
    }

    /**
     * Whether to remove the trigger from the scheduler (unschedule it) when the endpoint stops, such as when the route
     * is removed or the CamelContext stops. Quartz then deletes the job too, unless it is durable (durableJob). With
     * false, the trigger stays in the scheduler, paused, and the endpoint with the same group and trigger name resumes
     * it when its route starts, also after a restart with a persistent job store. Cannot be true together with
     * pauseJob. Not done with a clustered job store, or when the scheduler is already shut down.
     */
    public void setDeleteJob(boolean deleteJob) {
        this.deleteJob = deleteJob;
    }

    /**
     * Whether to use a stateful job, which Quartz does not run concurrently (@DisallowConcurrentExecution) and whose
     * JobDataMap it stores again after each run (@PersistJobDataAfterExecution): a fire waits until the previous run of
     * the job has completed. By default, the job runs again in another thread of the scheduler when the trigger fires
     * before the previous run has completed.
     */
    public void setStateful(boolean stateful) {
        this.stateful = stateful;
    }

    public boolean isDurableJob() {
        return durableJob;
    }

    /**
     * Whether the job is durable: Quartz keeps it stored when no trigger points to it anymore, such as after the
     * endpoint removed its trigger (deleteJob). A job that is not durable is deleted with its last trigger.
     */
    public void setDurableJob(boolean durableJob) {
        this.durableJob = durableJob;
    }

    public boolean isRecoverableJob() {
        return recoverableJob;
    }

    /**
     * Whether the job requests recovery: when the scheduler stops abruptly (it crashes) while the job runs, Quartz runs
     * the job again when the scheduler starts again, or on another node of a clustered scheduler (fail-over). This
     * needs a persistent job store, such as the JDBC job store.
     */
    public void setRecoverableJob(boolean recoverableJob) {
        this.recoverableJob = recoverableJob;
    }

    public boolean isUsingFixedCamelContextName() {
        return usingFixedCamelContextName;
    }

    /**
     * Whether the JobDataMap of the job holds the name of the CamelContext, instead of its management name (the
     * default). The job uses this name to find the CamelContext when it fires: the component registers the CamelContext
     * in the scheduler context by its management name, and when no CamelContext is registered by the name of the job,
     * the job uses the CamelContext with that name in the scheduler context.
     */
    public void setUsingFixedCamelContextName(boolean usingFixedCamelContextName) {
        this.usingFixedCamelContextName = usingFixedCamelContextName;
    }

    public Map<String, Object> getTriggerParameters() {
        return triggerParameters;
    }

    /**
     * Options of the Quartz trigger. A cron trigger supports timeZone (a java.util.TimeZone ID, such as
     * Europe/Stockholm; an ID that Java does not know means GMT), startAt and endAt (a date in the format
     * yyyy-MM-dd'T'HH:mm:ssz, such as 2026-11-30T14:00:00UTC). A simple trigger supports repeatCount (the number of
     * times it repeats after the first fire: 0 fires once, -1, the default, repeats without limit) and repeatInterval
     * (the time between two fires in milliseconds, 1000 by default, which must be greater than 0 when the trigger
     * repeats). Any other option is set as a bean property of the trigger, such as misfireInstruction: the endpoint
     * sets the misfire instruction to 1 (MISFIRE_INSTRUCTION_FIRE_NOW of a simple trigger,
     * MISFIRE_INSTRUCTION_FIRE_ONCE_NOW of a cron trigger), instead of the smart policy (0) of Quartz. An option that
     * the trigger does not have is ignored. When the scheduler starts after the start time of the trigger, the missed
     * fire times fire one after the other. So with a short repeatInterval, the first fires can come faster than the
     * interval.
     */
    public void setTriggerParameters(Map<String, Object> triggerParameters) {
        this.triggerParameters = triggerParameters;
    }

    public Map<String, Object> getJobParameters() {
        return jobParameters;
    }

    /**
     * Options of the Quartz job (the JobDetail), set as its bean properties, such as description. An option that the
     * job does not have is ignored.
     */
    public void setJobParameters(Map<String, Object> jobParameters) {
        this.jobParameters = jobParameters;
    }

    @Deprecated
    public boolean isAutoStartScheduler() {
        return autoStartScheduler;
    }

    /**
     * Whether the component starts the Quartz scheduler once the CamelContext has started (and when a route is added
     * later), unless the scheduler is already running. The scheduler is shared by the quartz endpoints: setting this
     * option on an endpoint sets the option of the component, for all its endpoints.
     */
    @Deprecated
    public void setAutoStartScheduler(boolean autoStartScheduler) {
        this.autoStartScheduler = autoStartScheduler;
    }

    public boolean isPrefixJobNameWithEndpointId() {
        return prefixJobNameWithEndpointId;
    }

    /**
     * Whether to prefix the trigger name, which is also the name of the job, with the id of the endpoint and an
     * underscore, such as endpoint3_myTimer. The endpoint id is generated in the order the endpoints are created in the
     * JVM, so it can differ after a restart. When not set on the endpoint, the option of the component is used.
     */
    public void setPrefixJobNameWithEndpointId(boolean prefixJobNameWithEndpointId) {
        this.prefixJobNameWithEndpointId = prefixJobNameWithEndpointId;
    }

    /**
     * The cron expression of a cron trigger, such as 0 0/5 12-18 ? * MON-FRI, with the fields second, minute, hour, day
     * of month, month, day of week and an optional year (the syntax of the Quartz CronExpression). In the endpoint URI,
     * a + can be used instead of a space. Without a cron expression, the endpoint uses a simple trigger (see
     * trigger.repeatInterval and trigger.repeatCount).
     */
    public void setCron(String cron) {
        this.cron = cron;
    }

    public TriggerKey getTriggerKey() {
        return triggerKey;
    }

    public void setTriggerKey(TriggerKey triggerKey) {
        this.triggerKey = triggerKey;
    }

    public Calendar getCustomCalendar() {
        return customCalendar;
    }

    /**
     * A Quartz Calendar that excludes times from the schedule of the trigger, such as holidays: the trigger does not
     * fire at a time that the calendar excludes. The endpoint adds it to the scheduler under the name
     * CamelQuartzCustomCalendar_ followed by the group, an underscore and the trigger name, and deletes it when it
     * removes the trigger (deleteJob).
     */
    public void setCustomCalendar(Calendar customCalendar) {
        this.customCalendar = customCalendar;
    }

    private String customCalendarName() {
        return QuartzConstants.QUARTZ_CAMEL_CUSTOM_CALENDAR + "_" + triggerKey.getGroup() + "_" + triggerKey.getName();
    }

    @Override
    public Producer createProducer() throws Exception {
        throw new UnsupportedOperationException("Quartz producer is not supported.");
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        QuartzConsumer result = new QuartzConsumer(this, processor);
        configureConsumer(result);
        return result;
    }

    @Override
    protected void doStart() throws Exception {
        if (isDeleteJob() && isPauseJob()) {
            throw new IllegalArgumentException("Cannot have both options deleteJob and pauseJob enabled");
        }
        if (ObjectHelper.isNotEmpty(customCalendar)) {
            getComponent().getScheduler().addCalendar(customCalendarName(), customCalendar, true, false);
        }
        addJobInScheduler();
    }

    @Override
    protected void doStop() throws Exception {
        removeJobInScheduler();
    }

    private void removeJobInScheduler() throws Exception {
        Scheduler scheduler = getComponent().getScheduler();
        if (scheduler == null) {
            return;
        }

        if (deleteJob) {
            boolean isClustered = scheduler.getMetaData().isJobStoreClustered();
            if (!scheduler.isShutdown() && !isClustered) {
                LOG.info("Deleting job {}", triggerKey);
                scheduler.unscheduleJob(triggerKey);

                jobAdded.set(false);
                if (ObjectHelper.isNotEmpty(customCalendar)) {
                    try {
                        scheduler.deleteCalendar(customCalendarName());
                    } catch (SchedulerException e) {
                        LOG.warn("Could not delete calendar {}: {}", customCalendarName(), e.getMessage(), e);
                    }
                }
            }
        } else if (pauseJob) {
            pauseTrigger();
        }

        // Decrement camel job count for this endpoint
        AtomicInteger number = (AtomicInteger) scheduler.getContext().get(QuartzConstants.QUARTZ_CAMEL_JOBS_COUNT);
        if (number != null) {
            number.decrementAndGet();
        }
    }

    private void addJobInScheduler() throws Exception {
        // Add or use existing trigger to/from scheduler
        Scheduler scheduler = getComponent().getScheduler();
        JobDetail jobDetail;
        Trigger oldTrigger = scheduler.getTrigger(triggerKey);
        boolean triggerExisted = oldTrigger != null;
        if (triggerExisted && !isRecoverableJob()) {
            ensureNoDupTriggerKey();
        }

        jobDetail = createJobDetail();
        Trigger trigger = createTrigger(jobDetail);

        QuartzHelper.updateJobDataMap(getCamelContext(), jobDetail, getEndpointUri(), isUsingFixedCamelContextName());

        boolean scheduled = true;
        if (triggerExisted) {
            // Reschedule job if trigger settings were changed
            if (hasTriggerChanged(oldTrigger, trigger)) {
                scheduler.rescheduleJob(triggerKey, trigger);
            }
            // the consumer pauses the trigger when it stops, and a trigger that is not deleted then (deleteJob=false, as
            // with pauseJob=true) stays paused: paused by the endpoint of a route that was removed and is added again,
            // or before a restart with a persistent job store. This endpoint resumes it when its consumer starts, as it
            // does for a trigger it paused itself, if a Camel endpoint paused it (see pauseTrigger): a trigger paused
            // outside Camel (the Quartz API, JMX) stays paused. A clustered job store is left as it is, as no trigger
            // is paused there
            if (!deleteJob && !scheduler.getMetaData().isJobStoreClustered()) {
                if (scheduler.getTriggerState(triggerKey) == Trigger.TriggerState.PAUSED) {
                    jobPaused.set(isPausedByCamel(scheduler));
                } else {
                    // resumed outside Camel meanwhile (or stopped between the marker and the pause)
                    markPausedByCamel(scheduler, false);
                }
            }
        } else {
            try {
                if (hasTriggerExpired(scheduler, trigger)) {
                    scheduled = false;
                    LOG.warn(
                            "Job {} (cron={}, triggerType={}, jobClass={}) not scheduled, because it will never fire in the future",
                            trigger.getKey(), cron, trigger.getClass().getSimpleName(),
                            jobDetail.getJobClass().getSimpleName());
                } else {
                    // Schedule it now. Remember that scheduler might not be started it, but we can schedule now.
                    scheduler.scheduleJob(jobDetail, trigger);
                }
            } catch (ObjectAlreadyExistsException ex) {
                Trigger storedTrigger = scheduler.getTrigger(triggerKey);
                JobDetail storedJob = null;
                if (storedTrigger == null) {
                    try {
                        storedJob = scheduler.getJobDetail(jobDetail.getKey());
                    } catch (JobPersistenceException e) {
                        // a persistent job store cannot read the stored job (its class or data cannot be loaded, or a
                        // database error): it is not taken as a Camel job
                        ex.addSuppressed(e);
                    }
                }
                if (storedJob != null && CamelJob.class.isAssignableFrom(storedJob.getJobClass())) {
                    // only the job is in the scheduler: Quartz keeps a durable job (durableJob=true) when its trigger
                    // is removed, as the endpoint does when it stops with deleteJob=true (the route is removed, such as
                    // by a reload, or CamelContext stops with a persistent job store). Store the job of this endpoint in
                    // its place (its data names this endpoint and CamelContext), with the trigger. Only a Camel job is
                    // replaced: a job of another class with the same name and group (such as one of the application,
                    // in a shared scheduler) is kept, and the start fails as before
                    LOG.debug("Job {} is in the scheduler without its trigger. Scheduling it again.", jobDetail.getKey());
                    scheduler.scheduleJob(jobDetail, Set.of(trigger), true);
                } else if (!(getComponent().isClustered())) {
                    throw ex;
                } else {
                    // some other VM may have stored the job & trigger in DB in clustered mode, in the mean time
                    trigger = storedTrigger;
                    if (trigger == null) {
                        throw new SchedulerException("Trigger could not be found in quartz scheduler.");
                    }
                }
            }
        }

        if (scheduled) {
            if (LOG.isInfoEnabled()) {
                Object nextFireTime = trigger.getNextFireTime();
                if (nextFireTime != null) {
                    nextFireTime = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ").format(nextFireTime);
                }
                LOG.info("Job {} (cron={}, triggerType={}, jobClass={}) is scheduled. Next fire date is {}",
                        trigger.getKey(), cron, trigger.getClass().getSimpleName(),
                        jobDetail.getJobClass().getSimpleName(), nextFireTime);
            }
        }

        // Increase camel job count for this endpoint
        AtomicInteger number = (AtomicInteger) scheduler.getContext().get(QuartzConstants.QUARTZ_CAMEL_JOBS_COUNT);
        if (number != null) {
            number.incrementAndGet();
        }

        jobAdded.set(true);
    }

    private boolean hasTriggerExpired(Scheduler scheduler, Trigger trigger) throws SchedulerException {
        Calendar cal = null;
        if (trigger.getCalendarName() != null) {
            cal = scheduler.getCalendar(trigger.getCalendarName());
        }
        OperableTrigger ot = (OperableTrigger) trigger;

        // check if current time is past the Trigger EndDate
        if (ot.getEndTime() != null && new Date().after(ot.getEndTime())) {
            return true;
        }
        // calculate whether the trigger can be triggered in the future
        Date ft = ot.computeFirstFireTime(cal);
        return (ft == null && ignoreExpiredNextFireTime);
    }

    private boolean hasTriggerChanged(Trigger oldTrigger, Trigger newTrigger) {
        if (newTrigger instanceof CronTrigger newCron && oldTrigger instanceof CronTrigger oldCron) {
            return !newCron.getCronExpression().equals(oldCron.getCronExpression());
        } else if (newTrigger instanceof SimpleTrigger newSimple && oldTrigger instanceof SimpleTrigger oldSimple) {
            return newSimple.getRepeatInterval() != oldSimple.getRepeatInterval()
                    || newSimple.getRepeatCount() != oldSimple.getRepeatCount();
        } else {
            return !newTrigger.getClass().equals(oldTrigger.getClass()) || !newTrigger.equals(oldTrigger);
        }
    }

    private void ensureNoDupTriggerKey() {
        for (Route route : getCamelContext().getRoutes()) {
            if (route.getEndpoint() instanceof QuartzEndpoint quartzEndpoint) {
                TriggerKey checkTriggerKey = quartzEndpoint.getTriggerKey();
                if (triggerKey.equals(checkTriggerKey)) {
                    throw new IllegalArgumentException("Trigger key " + triggerKey + " is already in use by " + quartzEndpoint);
                }
            }
        }
    }

    private Trigger createTrigger(JobDetail jobDetail) throws Exception {
        // use a defensive copy to keep the trigger parameters on the endpoint
        final Map<String, Object> copy = new HashMap<>(triggerParameters);

        final TriggerBuilder<Trigger> triggerBuilder = TriggerBuilder.newTrigger().withIdentity(triggerKey);

        if (getComponent().getScheduler().isStarted() || triggerStartDelay < 0) {
            triggerBuilder.startAt(new Date(System.currentTimeMillis() + triggerStartDelay));
        }
        if (cron != null) {
            LOG.debug("Creating CronTrigger: {}", cron);
            SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssz");
            final String startAt = (String) copy.get("startAt");
            if (startAt != null) {
                triggerBuilder.startAt(dateFormat.parse(startAt));
            }
            final String endAt = (String) copy.get("endAt");
            if (endAt != null) {
                Date endDate = dateFormat.parse(endAt);
                if (endDate.before(new Date()) && startAt == null && isIgnoreExpiredNextFireTime()) {
                    // Trigger Builder sets startAt to current time. Hence if startAt is null, necessary to add a valid value to honor ignoreExpiredNextFireTime
                    triggerBuilder.startAt(Date.from(endDate.toInstant().minusSeconds(1)));
                }
                triggerBuilder.endAt(endDate);
            }
            final String timeZone = (String) copy.get("timeZone");
            if (timeZone != null) {
                if (ObjectHelper.isNotEmpty(customCalendar)) {
                    triggerBuilder
                            .withSchedule(cronSchedule(cron)
                                    .withMisfireHandlingInstructionFireAndProceed()
                                    .inTimeZone(TimeZone.getTimeZone(timeZone)))
                            .modifiedByCalendar(customCalendarName());
                } else {
                    triggerBuilder
                            .withSchedule(cronSchedule(cron)
                                    .withMisfireHandlingInstructionFireAndProceed()
                                    .inTimeZone(TimeZone.getTimeZone(timeZone)));
                }
                jobDetail.getJobDataMap().put(QuartzConstants.QUARTZ_TRIGGER_CRON_TIMEZONE, timeZone);
            } else {
                if (ObjectHelper.isNotEmpty(customCalendar)) {
                    triggerBuilder
                            .withSchedule(cronSchedule(cron)
                                    .withMisfireHandlingInstructionFireAndProceed())
                            .modifiedByCalendar(customCalendarName());
                } else {
                    triggerBuilder
                            .withSchedule(cronSchedule(cron)
                                    .withMisfireHandlingInstructionFireAndProceed());
                }
            }

            // enrich job map with details
            jobDetail.getJobDataMap().put(QuartzConstants.QUARTZ_TRIGGER_TYPE, "cron");
            jobDetail.getJobDataMap().put(QuartzConstants.QUARTZ_TRIGGER_CRON_EXPRESSION, cron);
        } else {
            LOG.debug("Creating SimpleTrigger.");
            int repeat = SimpleTrigger.REPEAT_INDEFINITELY;
            String repeatString = (String) copy.get("repeatCount");
            if (repeatString != null) {
                repeat = EndpointHelper.resolveParameter(getCamelContext(), repeatString, Integer.class);
                // need to update the parameters
                copy.put("repeatCount", repeat);
            }

            // default use 1 sec interval
            long interval = 1000;
            String intervalString = (String) copy.get("repeatInterval");
            if (intervalString != null) {
                interval = EndpointHelper.resolveParameter(getCamelContext(), intervalString, Long.class);
                // need to update the parameters
                copy.put("repeatInterval", interval);
            }
            if (ObjectHelper.isNotEmpty(customCalendar)) {
                triggerBuilder
                        .withSchedule(simpleSchedule().withMisfireHandlingInstructionFireNow()
                                .withRepeatCount(repeat).withIntervalInMilliseconds(interval))
                        .modifiedByCalendar(customCalendarName());
            } else {
                triggerBuilder
                        .withSchedule(simpleSchedule().withMisfireHandlingInstructionFireNow()
                                .withRepeatCount(repeat).withIntervalInMilliseconds(interval));
            }

            // enrich job map with details
            jobDetail.getJobDataMap().put(QuartzConstants.QUARTZ_TRIGGER_TYPE, "simple");
            jobDetail.getJobDataMap().put(QuartzConstants.QUARTZ_TRIGGER_SIMPLE_REPEAT_COUNTER, String.valueOf(repeat));
            jobDetail.getJobDataMap().put(QuartzConstants.QUARTZ_TRIGGER_SIMPLE_REPEAT_INTERVAL, String.valueOf(interval));
        }

        final Trigger result = triggerBuilder.build();

        if (!copy.isEmpty()) {
            LOG.debug("Setting user extra triggerParameters {}", copy);
            setProperties(result, copy);
        }

        LOG.debug("Created trigger={}", result);
        return result;
    }

    private JobDetail createJobDetail() {
        // Camel endpoint timer will assume one to one for JobDetail and Trigger, so let's use same name as trigger
        String name = triggerKey.getName();
        String group = triggerKey.getGroup();
        Class<? extends Job> jobClass = stateful ? StatefulCamelJob.class : CamelJob.class;
        LOG.debug("Creating new {}.", jobClass.getSimpleName());

        JobBuilder builder = JobBuilder.newJob(jobClass)
                .withIdentity(name, group);

        if (durableJob) {
            builder = builder.storeDurably();
        }
        if (recoverableJob) {
            builder = builder.requestRecovery();
        }

        JobDetail result = builder.build();

        // Let user parameters to further set JobDetail properties.
        if (jobParameters != null && jobParameters.size() > 0) {
            // need to use a copy to keep the parameters on the endpoint
            Map<String, Object> copy = new HashMap<>(jobParameters);
            LOG.debug("Setting user extra jobParameters {}", copy);
            setProperties(result, copy);
        }

        LOG.debug("Created jobDetail={}", result);
        return result;
    }

    @Override
    public QuartzComponent getComponent() {
        return (QuartzComponent) super.getComponent();
    }

    public void pauseTrigger() throws Exception {
        Scheduler scheduler = getComponent().getScheduler();
        boolean isClustered = scheduler.getMetaData().isJobStoreClustered();

        if (jobPaused.get() || isClustered) {
            return;
        }

        if (!scheduler.isShutdown()) {
            if (scheduler.getTriggerState(triggerKey) == Trigger.TriggerState.PAUSED) {
                // paused outside Camel (the Quartz API, JMX) while the route ran: not a pause of Camel, so neither this
                // endpoint nor the next one with this trigger resumes it
                LOG.debug("Trigger {} is paused already, not by Camel", triggerKey);
                return;
            }
            jobPaused.set(true);
            LOG.info("Pausing trigger {}", triggerKey);
            // marked first, so the next endpoint with this trigger (the route added again, or started again with a
            // persistent job store) resumes it
            markPausedByCamel(scheduler, true);
            scheduler.pauseTrigger(triggerKey);
        } else {
            jobPaused.set(true);
        }
    }

    public void resumeTrigger() throws Exception {
        if (!jobPaused.get()) {
            return;
        }
        jobPaused.set(false);

        Scheduler scheduler = getComponent().getScheduler();
        if (scheduler != null) {
            LOG.info("Resuming trigger {}", triggerKey);
            scheduler.resumeTrigger(triggerKey);
            markPausedByCamel(scheduler, false);
        }
    }

    private boolean isPausedByCamel(Scheduler scheduler) throws SchedulerException {
        JobDetail job = jobOfTrigger(scheduler);
        return job != null && job.getJobDataMap().containsKey(QuartzConstants.QUARTZ_TRIGGER_PAUSED_BY_CAMEL);
    }

    // the marker is in the JobDataMap of the job: the one of the trigger can only be changed by rescheduling it, which
    // computes its fire times again
    private void markPausedByCamel(Scheduler scheduler, boolean paused) throws SchedulerException {
        JobDetail job = jobOfTrigger(scheduler);
        if (job == null || job.getJobDataMap().containsKey(QuartzConstants.QUARTZ_TRIGGER_PAUSED_BY_CAMEL) == paused) {
            return;
        }
        JobDataMap data = new JobDataMap(job.getJobDataMap());
        if (paused) {
            // a String, as a JDBC job store with useProperties=true only stores String values
            data.put(QuartzConstants.QUARTZ_TRIGGER_PAUSED_BY_CAMEL, "true");
        } else {
            data.remove(QuartzConstants.QUARTZ_TRIGGER_PAUSED_BY_CAMEL);
        }
        // replacing the job keeps its triggers and their state
        scheduler.addJob(job.getJobBuilder().setJobData(data).build(), true, true);
    }

    private JobDetail jobOfTrigger(Scheduler scheduler) throws SchedulerException {
        Trigger trigger = scheduler.getTrigger(triggerKey);
        return trigger != null ? scheduler.getJobDetail(trigger.getJobKey()) : null;
    }

    public void onConsumerStart(QuartzConsumer quartzConsumer) throws Exception {
        this.processor = quartzConsumer.getAsyncProcessor();
        if (!jobAdded.get()) {
            addJobInScheduler();
        } else {
            resumeTrigger();
        }
    }

    public void onConsumerStop(QuartzConsumer quartzConsumer) throws Exception {
        if (jobAdded.get()) {
            pauseTrigger();
        }
        this.processor = null;
    }

    AsyncProcessor getProcessor() {
        return this.processor;
    }
}
