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
package org.apache.camel.impl.console;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

import javax.management.MBeanServer;
import javax.management.ObjectName;

import org.apache.camel.Route;
import org.apache.camel.api.management.ManagedCamelContext;
import org.apache.camel.api.management.mbean.ManagedConsumerMBean;
import org.apache.camel.api.management.mbean.ManagedRouteMBean;
import org.apache.camel.api.management.mbean.ManagedSchedulePollConsumerMBean;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.ScheduledPollConsumer;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.json.JsonRecordSupport;

@DevConsole(name = "consumer", displayName = "Consumers",
            description = "The consumers of the routes, with their state, inflight exchanges, polling or timer settings and counters, and the exchange statistics of their route")
public class ConsumerDevConsole extends AbstractDevConsole {

    public record Statistics(
            @Metadata(description = "How long the route has been idle, in milliseconds since the last exchange completed or failed; -1 when an exchange is inflight or none has completed yet") long idleSince,
            @Metadata(description = "Total number of exchanges") long exchangesTotal,
            @Metadata(description = "Number of failed exchanges") long exchangesFailed,
            @Metadata(description = "Number of inflight exchanges") long exchangesInflight,
            @Metadata(description = "Mean processing time in milliseconds") long meanProcessingTime,
            @Metadata(description = "Max processing time in milliseconds") long maxProcessingTime,
            @Metadata(description = "Min processing time in milliseconds") long minProcessingTime,
            @Metadata(description = "50th percentile processing time in milliseconds (only present when available)") Long p50ProcessingTime,
            @Metadata(description = "95th percentile processing time in milliseconds (only present when available)") Long p95ProcessingTime,
            @Metadata(description = "99th percentile processing time in milliseconds (only present when available)") Long p99ProcessingTime,
            @Metadata(description = "Processing time in milliseconds of the last exchange (only present once an exchange has completed)") Long lastProcessingTime,
            @Metadata(description = "Difference in processing time in milliseconds since the previous exchange (only present once an exchange has completed)") Long deltaProcessingTime,
            @Metadata(description = "Epoch time in milliseconds the last exchange was created (only present once an exchange has been created)") Long lastCreatedExchangeTimestamp,
            @Metadata(description = "Epoch time in milliseconds the last exchange completed (only present once an exchange has completed)") Long lastCompletedExchangeTimestamp,
            @Metadata(description = "Epoch time in milliseconds the last exchange failure was handled (only present once one has occurred)") Long lastFailureHandledExchangeTimestamp,
            @Metadata(description = "Epoch time in milliseconds the last exchange failed (only present once one has occurred)") Long lastFailedExchangeTimestamp) {
    }

    public record ConsumerEntry(
            @Metadata(description = "The route ID") String id,
            @Metadata(description = "The endpoint URI") String uri,
            @Metadata(description = "The consumer state") String state,
            @Metadata(description = "The simple class name of the consumer, such as TimerConsumer") String clazz,
            @Metadata(description = "Whether the endpoint connects to a remote system") boolean remote,
            @Metadata(description = "Whether the consumer hosts a service, such as an HTTP server") boolean hosted,
            @Metadata(description = "Number of inflight exchanges") int inflight,
            @Metadata(description = "Whether the consumer is scheduled (a scheduled poll consumer or a timer consumer)") boolean scheduled,
            @Metadata(description = "Whether the consumer is polling right now (only present for scheduled poll consumers or timer consumers)") Boolean polling,
            @Metadata(description = "Whether the first poll has completed (only present for scheduled poll consumers)") Boolean firstPollDone,
            @Metadata(description = "Whether the scheduler has started (only present for scheduled poll consumers)") Boolean schedulerStarted,
            @Metadata(description = "The scheduler class name (only present for scheduled poll consumers)") String schedulerClass,
            @Metadata(description = "Maximum number of polls (or timer fires); 0 means no limit (only present for scheduled poll consumers or timer consumers)") Long repeatCount,
            @Metadata(description = "Whether the delay counts from the end of the previous poll (fixed delay) instead of from its start (fixed rate) (only present for scheduled poll consumers)") Boolean fixedDelay,
            @Metadata(description = "The delay before the first poll, in the time unit (only present for scheduled poll consumers)") Long initialDelay,
            @Metadata(description = "The delay between polls, in the time unit; for a timer consumer the delay before the first fire, in milliseconds (only present for scheduled poll consumers or timer consumers)") Long delay,
            @Metadata(description = "The time unit of the delay (only present for scheduled poll consumers)") String timeUnit,
            @Metadata(description = "Whether the consumer polls again right away when the previous poll returned messages (only present for scheduled poll consumers)") Boolean greedy,
            @Metadata(description = "The logging level of the log line written at the start and end of each poll (only present for scheduled poll consumers or timer consumers)") String runningLoggingLevel,
            @Metadata(description = "Total number of polls, or of fires of a timer (only present for scheduled poll consumers or timer consumers)") Long totalCounter,
            @Metadata(description = "Number of polls in a row that failed, reset to 0 by a successful poll (only present for scheduled poll consumers)") Long errorCounter,
            @Metadata(description = "Number of polls in a row that succeeded, reset to 0 by a failed poll (only present for scheduled poll consumers)") Long successCounter,
            @Metadata(description = "Number of polls skipped so far in the current backoff (only present for scheduled poll consumers)") Long backoffCounter,
            @Metadata(description = "Number of polls to skip when backing off; 0 means backoff is off (only present for scheduled poll consumers)") Long backoffMultiplier,
            @Metadata(description = "Number of failed polls in a row before the consumer backs off; 0 means not in use (only present for scheduled poll consumers)") Long backoffErrorThreshold,
            @Metadata(description = "Number of polls in a row without messages before the consumer backs off; 0 means not in use (only present for scheduled poll consumers)") Long backoffIdleThreshold,
            @Metadata(description = "Epoch time in milliseconds of the last poll (only present for scheduled poll consumers that have polled since they were started)") Long lastPollTimestamp,
            @Metadata(description = "Epoch time in milliseconds of the last poll that polled messages (only present for scheduled poll consumers that have polled messages since they were started)") Long lastPollMessagesTimestamp,
            @Metadata(description = "Number of messages the last poll that polled messages gave (only present for scheduled poll consumers that have polled messages since they were started)") Integer lastPollMessagesCount,
            @Metadata(description = "The timer name (only present for camel-timer consumers)") String timerName,
            @Metadata(description = "Whether the timer fires at a fixed rate instead of with a fixed delay after the previous fire (only present for camel-timer consumers)") Boolean fixedRate,
            @Metadata(description = "Milliseconds between the fires of the timer (only present for camel-timer consumers)") Long period,
            @Metadata(description = "Runtime statistics for the route") Statistics statistics) {
    }

    public record Response(@Metadata(description = "The consumers") List<ConsumerEntry> consumers) {
    }

    public ConsumerDevConsole() {
        super("camel", "consumer", "Consumers",
              "The consumers of the routes, with their state, inflight exchanges, polling or timer settings and counters, and the exchange statistics of their route");
    }

    @Override
    protected String doCallText(Map<String, Object> options) {
        StringBuilder sb = new StringBuilder();

        ManagedCamelContext mcc = getCamelContext().getCamelContextExtension().getContextPlugin(ManagedCamelContext.class);
        if (mcc != null) {
            for (Route route : getCamelContext().getRoutes()) {
                String id = route.getId();
                ManagedConsumerMBean mc = mcc.getManagedConsumer(id);
                if (mc != null) {
                    Integer inflight = mc.getInflightExchanges();
                    if (inflight == null) {
                        inflight = 0;
                    }

                    if (!sb.isEmpty()) {
                        sb.append("\n");
                    }
                    sb.append(String.format("%n    Id: %s", id));
                    sb.append(String.format("%n    Uri: %s", mc.getEndpointUri()));
                    sb.append(String.format("%n    State: %s", mc.getState()));
                    sb.append(String.format("%n    Class: %s", mc.getServiceType()));
                    sb.append(String.format("%n    Remote: %b", mc.isRemoteEndpoint()));
                    sb.append(String.format("%n    Hosted: %b", mc.isHostedService()));
                    sb.append(String.format("%n    Inflight: %d", inflight));
                    ManagedSchedulePollConsumerMBean mpc = scheduledPollConsumer(mcc, route);
                    if (mpc != null) {
                        sb.append(String.format("%n    Polling: %s", mpc.isPolling()));
                        sb.append(String.format("%n    First Poll Done: %s", mpc.isFirstPollDone()));
                        sb.append(String.format("%n    Scheduler Started: %s", mpc.isSchedulerStarted()));
                        sb.append(String.format("%n    Scheduler Class: %s", mpc.getSchedulerClassName()));
                        sb.append(String.format("%n    Repeat Count: %s", mpc.getRepeatCount()));
                        sb.append(String.format("%n    Fixed Delay: %s", mpc.isUseFixedDelay()));
                        sb.append(String.format("%n    Greedy: %s", mpc.isGreedy()));
                        sb.append(String.format("%n    Running Logging Level: %s", mpc.getRunningLoggingLevel()));
                        sb.append(String.format("%n    Send Empty Message When Idle: %s", mpc.isSendEmptyMessageWhenIdle()));
                        sb.append(String.format("%n    Counter (total: %d success: %d error: %d)",
                                mpc.getCounter(), mpc.getSuccessCounter(), mpc.getErrorCounter()));
                        sb.append(String.format("%n    Delay (initial: %d delay: %d unit: %s)",
                                mpc.getInitialDelay(), mpc.getDelay(), mpc.getTimeUnit()));
                        sb.append(String.format(
                                "\n    Backoff(counter: %d multiplier: %d errorThreshold: %d, idleThreshold: %d )",
                                mpc.getBackoffCounter(), mpc.getBackoffMultiplier(), mpc.getBackoffErrorThreshold(),
                                mpc.getBackoffIdleThreshold()));
                        Date lastPoll = mpc.getLastPollTimestamp();
                        sb.append(
                                String.format("%n    Last Poll: %s", lastPoll != null ? printAgo(lastPoll.getTime()) : "none"));
                        Date lastMessages = mpc.getLastPollMessagesTimestamp();
                        sb.append(String.format("%n    Last Poll With Messages: %s",
                                lastMessages != null
                                        ? printAgo(lastMessages.getTime()) + " (messages: " + mpc.getLastPollMessagesCount()
                                          + ")"
                                        : "none"));
                    }
                    if ("TimerConsumer".equals(mc.getServiceType())) {
                        // need to use JMX to gather details for camel-timer consumer
                        try {
                            MBeanServer ms = ManagementFactory.getPlatformMBeanServer();
                            ObjectName on = getCamelContext().getManagementStrategy().getManagementObjectNameStrategy()
                                    .getObjectNameForConsumer(getCamelContext(),
                                            route.getConsumer());
                            if (ms.isRegistered(on)) {
                                String timerName = (String) ms.getAttribute(on, "TimerName");
                                Long counter = (Long) ms.getAttribute(on, "Counter");
                                Boolean polling = (Boolean) ms.getAttribute(on, "Polling");
                                Boolean fixedRate = (Boolean) ms.getAttribute(on, "FixedRate");
                                Long delay = (Long) ms.getAttribute(on, "Delay");
                                Long period = (Long) ms.getAttribute(on, "Period");
                                Long repeatCount = (Long) ms.getAttribute(on, "RepeatCount");
                                String runLoggingLevel = (String) ms.getAttribute(on, "RunLoggingLevel");

                                sb.append(String.format("%n    Timer Name: %s", timerName));
                                sb.append(String.format("%n    Polling: %s", polling));
                                sb.append(String.format("%n    Fixed Rate: %s", fixedRate));
                                if (delay != null) {
                                    sb.append(String.format("%n    Delay: %s", delay));
                                }
                                if (period != null) {
                                    sb.append(String.format("%n    Period: %s", period));
                                }
                                if (repeatCount != null) {
                                    sb.append(String.format("%n    Repeat Count: %s", repeatCount));
                                }
                                sb.append(String.format("%n    Running Logging Level: %s", runLoggingLevel));
                                sb.append(String.format("%n    Counter (total: %s)", counter));

                            }
                        } catch (Exception e) {
                            // ignore
                        }
                    }
                }
            }
        }

        return sb.toString();
    }

    /**
     * The managed scheduled poll consumer of the route, or null if it is not a scheduled poll consumer. The managed
     * consumer is a proxy of the interface it is asked for, so it is not an instance of the scheduled poll interface.
     */
    private static ManagedSchedulePollConsumerMBean scheduledPollConsumer(ManagedCamelContext mcc, Route route) {
        if (route.getConsumer() instanceof ScheduledPollConsumer) {
            return mcc.getManagedConsumer(route.getId(), ManagedSchedulePollConsumerMBean.class);
        }
        return null;
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        final List<ConsumerEntry> list = new ArrayList<>();

        ManagedCamelContext mcc = getCamelContext().getCamelContextExtension().getContextPlugin(ManagedCamelContext.class);
        if (mcc != null) {
            for (Route route : getCamelContext().getRoutes()) {
                String id = route.getId();
                ManagedRouteMBean mr = mcc.getManagedRoute(id);
                ManagedConsumerMBean mc = mcc.getManagedConsumer(id);
                if (mr != null && mc != null) {
                    Integer inflightObj = mc.getInflightExchanges();
                    int inflight = inflightObj != null ? inflightObj : 0;

                    boolean scheduled = false;
                    Boolean polling = null;
                    Boolean firstPollDone = null;
                    Boolean schedulerStarted = null;
                    String schedulerClass = null;
                    Long repeatCount = null;
                    Boolean fixedDelay = null;
                    Long initialDelay = null;
                    Long delay = null;
                    String timeUnit = null;
                    Boolean greedy = null;
                    String runningLoggingLevel = null;
                    Long totalCounter = null;
                    Long errorCounter = null;
                    Long successCounter = null;
                    Long backoffCounter = null;
                    Long backoffMultiplier = null;
                    Long backoffErrorThreshold = null;
                    Long backoffIdleThreshold = null;
                    Long lastPollTimestamp = null;
                    Long lastPollMessagesTimestamp = null;
                    Integer lastPollMessagesCount = null;
                    String timerName = null;
                    Boolean fixedRate = null;
                    Long period = null;

                    ManagedSchedulePollConsumerMBean mpc = scheduledPollConsumer(mcc, route);
                    if (mpc != null) {
                        scheduled = true;
                        polling = mpc.isPolling();
                        firstPollDone = mpc.isFirstPollDone();
                        schedulerStarted = mpc.isSchedulerStarted();
                        schedulerClass = mpc.getSchedulerClassName();
                        repeatCount = mpc.getRepeatCount();
                        fixedDelay = mpc.isUseFixedDelay();
                        initialDelay = mpc.getInitialDelay();
                        delay = mpc.getDelay();
                        timeUnit = mpc.getTimeUnit();
                        greedy = mpc.isGreedy();
                        runningLoggingLevel = mpc.getRunningLoggingLevel();
                        totalCounter = mpc.getCounter();
                        errorCounter = mpc.getErrorCounter();
                        successCounter = mpc.getSuccessCounter();
                        backoffCounter = (long) mpc.getBackoffCounter();
                        backoffMultiplier = (long) mpc.getBackoffMultiplier();
                        backoffErrorThreshold = (long) mpc.getBackoffErrorThreshold();
                        backoffIdleThreshold = (long) mpc.getBackoffIdleThreshold();
                        lastPollTimestamp = timestampOf(mpc.getLastPollTimestamp());
                        lastPollMessagesTimestamp = timestampOf(mpc.getLastPollMessagesTimestamp());
                        if (lastPollMessagesTimestamp != null) {
                            lastPollMessagesCount = mpc.getLastPollMessagesCount();
                        }
                    }
                    if ("TimerConsumer".equals(mc.getServiceType())) {
                        scheduled = true;
                        // need to use JMX to gather details for camel-timer consumer
                        try {
                            MBeanServer ms = ManagementFactory.getPlatformMBeanServer();
                            ObjectName on = getCamelContext().getManagementStrategy().getManagementObjectNameStrategy()
                                    .getObjectNameForConsumer(getCamelContext(),
                                            route.getConsumer());
                            if (ms.isRegistered(on)) {
                                timerName = (String) ms.getAttribute(on, "TimerName");
                                totalCounter = (Long) ms.getAttribute(on, "Counter");
                                polling = (Boolean) ms.getAttribute(on, "Polling");
                                fixedRate = (Boolean) ms.getAttribute(on, "FixedRate");
                                delay = (Long) ms.getAttribute(on, "Delay");
                                period = (Long) ms.getAttribute(on, "Period");
                                repeatCount = (Long) ms.getAttribute(on, "RepeatCount");
                                runningLoggingLevel = (String) ms.getAttribute(on, "RunLoggingLevel");
                            }
                        } catch (Exception e) {
                            // ignore
                        }
                    }

                    Statistics stats = toStatistics(mr);

                    list.add(new ConsumerEntry(
                            id, mc.getEndpointUri(), mc.getState(), mc.getServiceType(), mc.isRemoteEndpoint(),
                            mc.isHostedService(), inflight, scheduled, polling, firstPollDone, schedulerStarted,
                            schedulerClass, repeatCount, fixedDelay, initialDelay, delay, timeUnit, greedy,
                            runningLoggingLevel, totalCounter, errorCounter, successCounter, backoffCounter,
                            backoffMultiplier, backoffErrorThreshold, backoffIdleThreshold, lastPollTimestamp,
                            lastPollMessagesTimestamp, lastPollMessagesCount, timerName, fixedRate,
                            period, stats));
                }
            }
        }

        Response response = new Response(list);
        return JsonRecordSupport.toJsonObject(response);
    }

    private static Statistics toStatistics(ManagedRouteMBean mr) {
        Long p50 = null;
        Long p95 = null;
        Long p99 = null;
        if (mr.getProcessingTimeP50() >= 0) {
            p50 = mr.getProcessingTimeP50();
            p95 = mr.getProcessingTimeP95();
            p99 = mr.getProcessingTimeP99();
        }

        Long lastProcessingTime = null;
        Long deltaProcessingTime = null;
        if (mr.getExchangesTotal() > 0) {
            lastProcessingTime = mr.getLastProcessingTime();
            deltaProcessingTime = mr.getDeltaProcessingTime();
        }

        Long lastCreated = timestampOf(mr.getLastExchangeCreatedTimestamp());
        Long lastCompleted = timestampOf(mr.getLastExchangeCompletedTimestamp());
        Long lastFailureHandled = timestampOf(mr.getLastExchangeFailureHandledTimestamp());
        Long lastFailed = timestampOf(mr.getLastExchangeFailureTimestamp());

        return new Statistics(
                mr.getIdleSince(), mr.getExchangesTotal(), mr.getExchangesFailed(), mr.getExchangesInflight(),
                mr.getMeanProcessingTime(), mr.getMaxProcessingTime(), mr.getMinProcessingTime(),
                p50, p95, p99, lastProcessingTime, deltaProcessingTime,
                lastCreated, lastCompleted, lastFailureHandled, lastFailed);
    }

    /**
     * How long ago the given time was, such as 47s ago, or 500ms ago under a second.
     */
    static String printAgo(long time) {
        return printAgo(time, System.currentTimeMillis());
    }

    static String printAgo(long time, long now) {
        long age = now - time;
        return TimeUtils.printDuration(age, age < 1000) + " ago";
    }

    private static Long timestampOf(Date date) {
        return date != null ? date.getTime() : null;
    }

}
