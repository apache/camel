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

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

/**
 * Provide some constants used in this component package.
 */
public final class QuartzConstants {
    public static final String QUARTZ_CAMEL_JOBS_COUNT = "CamelQuartzJobsCount";

    public static final String QUARTZ_ENDPOINT_URI = "CamelQuartzEndpoint";

    // Note: using the CamelContext management name to ensure its unique in the JVM
    public static final String QUARTZ_CAMEL_CONTEXT_NAME = "CamelQuartzCamelContextName";

    public static final String QUARTZ_CAMEL_CONTEXT = "CamelQuartzCamelContext";

    public static final String QUARTZ_TRIGGER_TYPE = "CamelQuartzTriggerType";
    public static final String QUARTZ_TRIGGER_CRON_EXPRESSION = "CamelQuartzTriggerCronExpression";
    public static final String QUARTZ_TRIGGER_CRON_TIMEZONE = "CamelQuartzTriggerCronTimeZone";
    public static final String QUARTZ_TRIGGER_SIMPLE_REPEAT_COUNTER = "CamelQuartzTriggerSimpleRepeatCounter";
    public static final String QUARTZ_TRIGGER_SIMPLE_REPEAT_INTERVAL = "CamelQuartzTriggerSimpleRepeatInterval";

    public static final String QUARTZ_CAMEL_CUSTOM_CALENDAR = "CamelQuartzCustomCalendar";

    // the key in the JobDataMap of the job of a trigger that a Camel endpoint paused when its consumer stopped
    public static final String QUARTZ_TRIGGER_PAUSED_BY_CAMEL = "CamelQuartzTriggerPausedByCamel";

    // the headers that the consumer sets from the JobExecutionContext of each fire of the trigger
    /**
     * The Quartz Calendar that excludes times from the schedule of the trigger, or null when the trigger has none.
     */
    @Metadata(label = "consumer",
              description = "The Quartz Calendar that excludes times from the schedule of the trigger, or null when the"
                            + " trigger has none.",
              javaType = "org.quartz.Calendar")
    public static final String CALENDAR = "calendar";
    /**
     * The time the trigger fired.
     */
    @Metadata(label = "consumer", description = "The time the trigger fired.", javaType = "java.util.Date")
    public static final String FIRE_TIME = "fireTime";
    /**
     * The Quartz JobDetail of the job that runs, with its key and JobDataMap.
     */
    @Metadata(label = "consumer", description = "The Quartz JobDetail of the job that runs, with its key and JobDataMap.",
              javaType = "org.quartz.JobDetail")
    public static final String JOB_DETAIL = "jobDetail";
    /**
     * The instance of the Quartz job that runs, a CamelJob that sends the message to the route.
     */
    @Metadata(label = "consumer",
              description = "The instance of the Quartz job that runs, a CamelJob that sends the message to the route.",
              javaType = "org.quartz.Job")
    public static final String JOB_INSTANCE = "jobInstance";
    /**
     * The time the job ran, in milliseconds, as Quartz reports it. Quartz sets it only once the job has completed, so
     * the route, which runs within the job, gets -1.
     */
    @Metadata(label = "consumer",
              description = "The time the job ran, in milliseconds, as Quartz reports it. Quartz sets it only once the job"
                            + " has completed, so the route, which runs within the job, gets -1.",
              javaType = "long")
    public static final String JOB_RUN_TIME = "jobRunTime";
    /**
     * The JobDataMap of the job merged with the JobDataMap of the trigger, whose values win.
     */
    @Metadata(label = "consumer",
              description = "The JobDataMap of the job merged with the JobDataMap of the trigger, whose values win.",
              javaType = "org.quartz.JobDataMap")
    public static final String MERGED_JOB_DATA_MAP = "mergedJobDataMap";
    /**
     * The time the trigger fires next, or null when it does not fire again.
     */
    @Metadata(label = "consumer",
              description = "The time the trigger fires next, or null when it does not fire again.",
              javaType = "java.util.Date")
    public static final String NEXT_FIRE_TIME = "nextFireTime";
    /**
     * The time the trigger fired before this fire, or null when this is its first fire.
     */
    @Metadata(label = "consumer",
              description = "The time the trigger fired before this fire, or null when this is its first fire.",
              javaType = "java.util.Date")
    public static final String PREVIOUS_FIRE_TIME = "previousFireTime";
    /**
     * The number of times Quartz has run this fire of the job again after a failure that asked for a refire, 0 for the
     * first run.
     */
    @Metadata(label = "consumer",
              description = "The number of times Quartz has run this fire of the job again after a failure that asked for a"
                            + " refire, 0 for the first run.",
              javaType = "int")
    public static final String REFIRE_COUNT = "refireCount";
    /**
     * The result of the job, as Quartz holds it in the JobExecutionContext. The Camel job sets no result, so it is
     * null.
     */
    @Metadata(label = "consumer",
              description = "The result of the job, as Quartz holds it in the JobExecutionContext. The Camel job sets no"
                            + " result, so it is null.",
              javaType = "Object")
    public static final String RESULT = "result";
    /**
     * The time the trigger was scheduled to fire. It is earlier than fireTime when the fire was delayed, such as by a
     * misfire.
     */
    @Metadata(label = "consumer",
              description = "The time the trigger was scheduled to fire. It is earlier than fireTime when the fire was"
                            + " delayed, such as by a misfire.",
              javaType = "java.util.Date")
    public static final String SCHEDULED_FIRE_TIME = "scheduledFireTime";
    /**
     * The Quartz Scheduler that runs the job.
     */
    @Metadata(label = "consumer", description = "The Quartz Scheduler that runs the job.", javaType = "org.quartz.Scheduler")
    public static final String SCHEDULER = "scheduler";
    /**
     * The Quartz Trigger that fired.
     */
    @Metadata(label = "consumer", description = "The Quartz Trigger that fired.", javaType = "org.quartz.Trigger")
    public static final String TRIGGER = "trigger";
    /**
     * The name of the trigger that fired: the triggerName of the endpoint URI, prefixed with the endpoint id when
     * prefixJobNameWithEndpointId is enabled.
     */
    @Metadata(label = "consumer",
              description = "The name of the trigger that fired: the triggerName of the endpoint URI, prefixed with the"
                            + " endpoint id when prefixJobNameWithEndpointId is enabled.",
              javaType = "String")
    public static final String TRIGGER_NAME = "triggerName";
    /**
     * The group of the trigger that fired: the groupName of the endpoint URI, or Camel (Camel_ and the name of the
     * CamelContext, when it has one) when the URI has no group.
     */
    @Metadata(label = "consumer",
              description = "The group of the trigger that fired: the groupName of the endpoint URI, or Camel (Camel_ and"
                            + " the name of the CamelContext, when it has one) when the URI has no group.",
              javaType = "String")
    public static final String TRIGGER_GROUP = "triggerGroup";
    /**
     * The time the trigger fired, in milliseconds since the epoch.
     */
    @Metadata(label = "consumer", description = "The time the trigger fired, in milliseconds since the epoch.",
              javaType = "long")
    public static final String MESSAGE_TIMESTAMP = Exchange.MESSAGE_TIMESTAMP;

    private QuartzConstants() {
        // Utility class
    }
}
