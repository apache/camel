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

import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.apache.camel.CamelContext;
import org.apache.camel.ContextEvents;
import org.apache.camel.Route;
import org.apache.camel.ServiceStatus;
import org.apache.camel.api.management.ManagedCamelContext;
import org.apache.camel.api.management.mbean.ManagedCamelContextMBean;
import org.apache.camel.clock.Clock;
import org.apache.camel.spi.ManagementAgent;
import org.apache.camel.spi.ManagementStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.ReloadStrategy;
import org.apache.camel.spi.ResourceReloadStrategy;
import org.apache.camel.spi.RouteController;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.ExceptionHelper;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.json.JsonRecordSupport;

@DevConsole(name = "context", displayName = "CamelContext",
            description = "The CamelContext name, version, state and uptime, with the number of routes, exchange statistics, load averages and reloads")
public class ContextDevConsole extends AbstractDevConsole {

    public record LastError(
            @Metadata(description = "The error message") String message,
            @Metadata(description = "The error stack trace, one entry per line") List<String> stackTrace) {
    }

    public record Reload(
            @Metadata(description = "Number of successful reloads") int reloaded,
            @Metadata(description = "Number of failed reloads") int failed,
            @Metadata(description = "The last reload error (only present when a reload has failed)") LastError lastError) {
    }

    public record Statistics(
            @Metadata(description = "Total number of routes (routes created by Kamelets are not counted unless the "
                                    + "management agent registers them)") int routesTotal,
            @Metadata(description = "Number of started routes (routes created by Kamelets are not counted unless the "
                                    + "management agent registers them)") int routesStarted,
            @Metadata(description = "Average number of inflight exchanges over the last minute, not CPU load (only present when available)") String load01,
            @Metadata(description = "Average number of inflight exchanges over the last 5 minutes, not CPU load (only present when available)") String load05,
            @Metadata(description = "Average number of inflight exchanges over the last 15 minutes, not CPU load (only present when available)") String load15,
            @Metadata(description = "Exchanges per second, averaged over the last minute (only present when available)") String exchangesThroughput,
            @Metadata(description = "How long the CamelContext has been idle, in milliseconds since the last exchange completed or failed; -1 when an exchange is inflight or none has completed yet") long idleSince,
            @Metadata(description = "Total number of exchanges") long exchangesTotal,
            @Metadata(description = "Number of failed exchanges") long exchangesFailed,
            @Metadata(description = "Number of inflight exchanges") long exchangesInflight,
            @Metadata(description = "Total number of exchanges from consumers of remote endpoints") long remoteExchangesTotal,
            @Metadata(description = "Number of failed exchanges from consumers of remote endpoints") long remoteExchangesFailed,
            @Metadata(description = "Number of inflight exchanges from consumers of remote endpoints") long remoteExchangesInflight,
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
            @Metadata(description = "Epoch time in milliseconds the last exchange failed (only present once one has occurred)") Long lastFailedExchangeTimestamp,
            @Metadata(description = "Statistics of the live reloads") Reload reload) {
    }

    public record Response(
            @Metadata(description = "The CamelContext name") String name,
            @Metadata(description = "The CamelContext description (only present when configured)") String description,
            @Metadata(description = "The active profile (only present when configured)") String profile,
            @Metadata(description = "The Camel version") String version,
            @Metadata(description = "The CamelContext state, such as Started or Stopped") String state,
            @Metadata(description = "The internal lifecycle status of the CamelContext as a number, finer grained than the state") int phase,
            @Metadata(description = "Epoch time in milliseconds the CamelContext was started (only present once started)") Long startTimestamp,
            @Metadata(description = "Uptime in milliseconds") long uptime,
            @Metadata(description = "Whether dev mode (live reload) is active") boolean devMode,
            @Metadata(description = "Runtime statistics (only present when management is enabled)") Statistics statistics) {
    }

    public ContextDevConsole() {
        super("camel", "context", "CamelContext",
              "The CamelContext name, version, state and uptime, with the number of routes, exchange statistics, load averages and reloads");
    }

    protected String doCallText(Map<String, Object> options) {
        StringBuilder sb = new StringBuilder();

        String profile = "";
        if (getCamelContext().getCamelContextExtension().getProfile() != null) {
            profile = " (profile: " + getCamelContext().getCamelContextExtension().getProfile() + ")";
        }
        sb.append(String.format("Apache Camel %s %s (%s)%s uptime %s", getCamelContext().getVersion(),
                getCamelContext().getStatus().name().toLowerCase(Locale.ROOT), getCamelContext().getName(),
                profile, CamelContextHelper.getUptime(getCamelContext())));
        if (getCamelContext().getDescription() != null) {
            sb.append(String.format("%n    %s", getCamelContext().getDescription()));
        }
        Clock startClock = getCamelContext().getClock().get(ContextEvents.START);
        if (startClock != null) {
            sb.append(String.format("%n    Started: %s", startClock.asDate()));
        }
        sb.append("\n");

        ManagedCamelContext mcc = getCamelContext().getCamelContextExtension().getContextPlugin(ManagedCamelContext.class);
        if (mcc != null) {
            ManagedCamelContextMBean mb = mcc.getManagedCamelContext();
            if (mb != null) {
                int[] routes = countRoutes(getCamelContext());
                sb.append(String.format("%n    Routes: %s (started: %s)", routes[0], routes[1]));

                int reloaded = 0;
                int reloadedFailed = 0;
                Set<ReloadStrategy> rs = getCamelContext().hasServices(ReloadStrategy.class);
                for (ReloadStrategy r : rs) {
                    reloaded += r.getReloadCounter();
                    reloadedFailed += r.getFailedCounter();
                }
                String load1 = getLoad1(mb);
                String load5 = getLoad5(mb);
                String load15 = getLoad15(mb);
                if (!load1.isEmpty() || !load5.isEmpty() || !load15.isEmpty()) {
                    sb.append(String.format("%n    Load Average: %s %s %s", load1, load5, load15));
                }
                String thp = getThroughput(mb);
                if (!thp.isEmpty()) {
                    sb.append(String.format("%n    Messages/Sec: %s", thp));
                }
                sb.append(String.format("%n    Total: %s/%s", mb.getRemoteExchangesTotal(), mb.getExchangesTotal()));
                sb.append(String.format("%n    Failed: %s/%s", mb.getRemoteExchangesFailed(), mb.getExchangesFailed()));
                sb.append(String.format("%n    Inflight: %s/%s", mb.getRemoteExchangesInflight(), mb.getExchangesInflight()));
                long idle = mb.getIdleSince();
                if (idle > 0) {
                    sb.append(String.format("%n    Idle Since: %s", TimeUtils.printDuration(idle)));
                } else {
                    sb.append(String.format("%n    Idle Since: %s", ""));
                }
                sb.append(String.format("%n    Reloaded: %s/%s", reloaded, reloadedFailed));
                boolean devMode = getCamelContext().hasService(ResourceReloadStrategy.class) != null;
                sb.append(String.format("%n    Dev Mode: %s", devMode));
                sb.append(String.format("%n    Mean Time: %s", TimeUtils.printDuration(mb.getMeanProcessingTime(), true)));
                sb.append(String.format("%n    Max Time: %s", TimeUtils.printDuration(mb.getMaxProcessingTime(), true)));
                sb.append(String.format("%n    Min Time: %s", TimeUtils.printDuration(mb.getMinProcessingTime(), true)));
                if (mb.getExchangesTotal() > 0) {
                    sb.append(String.format("%n    Last Time: %s", TimeUtils.printDuration(mb.getLastProcessingTime(), true)));
                    sb.append(
                            String.format("%n    Delta Time: %s", TimeUtils.printDuration(mb.getDeltaProcessingTime(), true)));
                }
                Date last = mb.getLastExchangeCreatedTimestamp();
                if (last != null) {
                    String ago = TimeUtils.printSince(last.getTime());
                    sb.append(String.format("%n    Since Last Started: %s", ago));
                }
                last = mb.getLastExchangeCompletedTimestamp();
                if (last != null) {
                    String ago = TimeUtils.printSince(last.getTime());
                    sb.append(String.format("%n    Since Last Completed: %s", ago));
                }
                last = mb.getLastExchangeFailureHandledTimestamp();
                if (last != null) {
                    String ago = TimeUtils.printSince(last.getTime());
                    sb.append(String.format("%n    Since Last Failure Handled: %s", ago));
                }
                last = mb.getLastExchangeFailureTimestamp();
                if (last != null) {
                    String ago = TimeUtils.printSince(last.getTime());
                    sb.append(String.format("%n    Since Last Failed: %s", ago));
                }
                sb.append("\n");
            }
        }

        return sb.toString();
    }

    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        String description = getCamelContext().getDescription();
        String profile = getCamelContext().getCamelContextExtension().getProfile();
        long uptimeMillis = getCamelContext().getUptime().toMillis();
        Clock startClock = getCamelContext().getClock().get(ContextEvents.START);
        Long startTimestamp = startClock != null ? startClock.getCreated() : null;
        int phase = getCamelContext().getCamelContextExtension().getStatusPhase();
        boolean devMode = getCamelContext().hasService(ResourceReloadStrategy.class) != null;

        Statistics stats = null;
        ManagedCamelContext mcc = getCamelContext().getCamelContextExtension().getContextPlugin(ManagedCamelContext.class);
        if (mcc != null) {
            ManagedCamelContextMBean mb = mcc.getManagedCamelContext();
            if (mb != null) {
                stats = buildStatistics(mb);
            }
        }

        Response response = new Response(
                getCamelContext().getName(), description, profile, getCamelContext().getVersion(),
                getCamelContext().getStatus().name(), phase, startTimestamp, uptimeMillis, devMode, stats);
        return JsonRecordSupport.toJsonObject(response);
    }

    /**
     * Counts routes the way the route console lists them. A Kamelet is implemented as a route inside the Kamelet, and
     * such routes are not registered with JMX by default, so the route console does not show them; they are left out
     * here too so the totals match what the routes list shows, unless the management agent is configured to register
     * Kamelet routes (in which case both include them). The MBean totals, by contrast, count every route.
     *
     * @return total and started route counts
     */
    static int[] countRoutes(CamelContext camelContext) {
        boolean includeKamelet = false;
        ManagementStrategy ms = camelContext.getManagementStrategy();
        ManagementAgent agent = ms != null ? ms.getManagementAgent() : null;
        if (agent != null && Boolean.TRUE.equals(agent.getRegisterRoutesCreateByKamelet())) {
            includeKamelet = true;
        }
        int total = 0;
        int started = 0;
        RouteController controller = camelContext.getRouteController();
        for (Route route : camelContext.getRoutes()) {
            if (!includeKamelet && route.isCreatedByKamelet()) {
                continue;
            }
            total++;
            ServiceStatus status = controller.getRouteStatus(route.getRouteId());
            if (status != null && status.isStarted()) {
                started++;
            }
        }
        return new int[] { total, started };
    }

    private Statistics buildStatistics(ManagedCamelContextMBean mb) {
        String load1 = getLoad1(mb);
        String load5 = getLoad5(mb);
        String load15 = getLoad15(mb);
        boolean hasLoad = !load1.isEmpty() || !load5.isEmpty() || !load15.isEmpty();

        String thp = getThroughput(mb);

        Long p50 = null;
        Long p95 = null;
        Long p99 = null;
        if (mb.getProcessingTimeP50() >= 0) {
            p50 = mb.getProcessingTimeP50();
            p95 = mb.getProcessingTimeP95();
            p99 = mb.getProcessingTimeP99();
        }

        Long lastProcessingTime = null;
        Long deltaProcessingTime = null;
        if (mb.getExchangesTotal() > 0) {
            lastProcessingTime = mb.getLastProcessingTime();
            deltaProcessingTime = mb.getDeltaProcessingTime();
        }

        Long lastCreated = timestampOf(mb.getLastExchangeCreatedTimestamp());
        Long lastCompleted = timestampOf(mb.getLastExchangeCompletedTimestamp());
        Long lastFailureHandled = timestampOf(mb.getLastExchangeFailureHandledTimestamp());
        Long lastFailed = timestampOf(mb.getLastExchangeFailureTimestamp());

        // reload stats
        int reloaded = 0;
        int reloadedFailed = 0;
        Exception reloadCause = null;
        Set<ReloadStrategy> rs = getCamelContext().hasServices(ReloadStrategy.class);
        for (ReloadStrategy r : rs) {
            reloaded += r.getReloadCounter();
            reloadedFailed += r.getFailedCounter();
            if (reloadCause == null) {
                reloadCause = r.getLastError();
            }
        }
        LastError lastError = null;
        if (reloadCause != null) {
            final String trace = ExceptionHelper.stackTraceToString(reloadCause);
            lastError = new LastError(reloadCause.getMessage(), Arrays.asList(trace.split("\n")));
        }
        Reload reload = new Reload(reloaded, reloadedFailed, lastError);

        int[] routes = countRoutes(getCamelContext());
        return new Statistics(
                routes[0], routes[1],
                hasLoad ? load1 : null, hasLoad ? load5 : null, hasLoad ? load15 : null,
                thp.isEmpty() ? null : thp,
                mb.getIdleSince(), mb.getExchangesTotal(), mb.getExchangesFailed(), mb.getExchangesInflight(),
                mb.getRemoteExchangesTotal(), mb.getRemoteExchangesFailed(), mb.getRemoteExchangesInflight(),
                mb.getMeanProcessingTime(), mb.getMaxProcessingTime(), mb.getMinProcessingTime(),
                p50, p95, p99, lastProcessingTime, deltaProcessingTime,
                lastCreated, lastCompleted, lastFailureHandled, lastFailed, reload);
    }

    private static Long timestampOf(Date date) {
        return date != null ? date.getTime() : null;
    }

    private String getLoad1(ManagedCamelContextMBean mb) {
        String s = mb.getLoad01();
        // lets use dot as separator
        s = s.replace(',', '.');
        return s;
    }

    private String getLoad5(ManagedCamelContextMBean mb) {
        String s = mb.getLoad05();
        // lets use dot as separator
        s = s.replace(',', '.');
        return s;
    }

    private String getLoad15(ManagedCamelContextMBean mb) {
        String s = mb.getLoad15();
        // lets use dot as separator
        s = s.replace(',', '.');
        return s;
    }

    private String getThroughput(ManagedCamelContextMBean mb) {
        String s = mb.getThroughput();
        // lets use dot as separator
        s = s.replace(',', '.');
        return s;
    }

}
