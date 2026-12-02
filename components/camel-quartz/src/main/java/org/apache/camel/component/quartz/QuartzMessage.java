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

import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.support.DefaultMessage;
import org.quartz.JobExecutionContext;
import org.quartz.Trigger;

/**
 * A Camel message to be created upon each scheduled job execution.
 */
public class QuartzMessage extends DefaultMessage {

    private final JobExecutionContext jobExecutionContext;

    public QuartzMessage(Exchange exchange, JobExecutionContext jobExecutionContext) {
        super(exchange.getContext());
        this.jobExecutionContext = jobExecutionContext;
        setExchange(exchange);
        // do not set body as it should be null
    }

    public JobExecutionContext getJobExecutionContext() {
        return jobExecutionContext;
    }

    @Override
    protected boolean isPopulateHeadersSupported() {
        return true;
    }

    @Override
    protected void populateInitialHeaders(Map<String, Object> map) {
        super.populateInitialHeaders(map);
        if (jobExecutionContext != null) {
            map.put(QuartzConstants.CALENDAR, jobExecutionContext.getCalendar());
            map.put(QuartzConstants.FIRE_TIME, jobExecutionContext.getFireTime());
            map.put(QuartzConstants.JOB_DETAIL, jobExecutionContext.getJobDetail());
            map.put(QuartzConstants.JOB_INSTANCE, jobExecutionContext.getJobInstance());
            map.put(QuartzConstants.JOB_RUN_TIME, jobExecutionContext.getJobRunTime());
            map.put(QuartzConstants.MERGED_JOB_DATA_MAP, jobExecutionContext.getMergedJobDataMap());
            map.put(QuartzConstants.NEXT_FIRE_TIME, jobExecutionContext.getNextFireTime());
            map.put(QuartzConstants.PREVIOUS_FIRE_TIME, jobExecutionContext.getPreviousFireTime());
            map.put(QuartzConstants.REFIRE_COUNT, jobExecutionContext.getRefireCount());
            map.put(QuartzConstants.RESULT, jobExecutionContext.getResult());
            map.put(QuartzConstants.SCHEDULED_FIRE_TIME, jobExecutionContext.getScheduledFireTime());
            map.put(QuartzConstants.SCHEDULER, jobExecutionContext.getScheduler());
            Trigger trigger = jobExecutionContext.getTrigger();
            map.put(QuartzConstants.TRIGGER, trigger);
            map.put(QuartzConstants.TRIGGER_NAME, trigger.getKey().getName());
            map.put(QuartzConstants.TRIGGER_GROUP, trigger.getKey().getGroup());
            if (jobExecutionContext.getFireTime() != null) {
                map.put(QuartzConstants.MESSAGE_TIMESTAMP, jobExecutionContext.getFireTime().getTime());
            }
        }
    }

    @Override
    public DefaultMessage newInstance() {
        return new QuartzMessage(getExchange(), jobExecutionContext);
    }
}
