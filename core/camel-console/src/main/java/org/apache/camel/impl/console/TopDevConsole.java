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

import java.io.LineNumberReader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import org.apache.camel.Exchange;
import org.apache.camel.Route;
import org.apache.camel.api.management.ManagedCamelContext;
import org.apache.camel.api.management.mbean.ManagedPerformanceCounterMBean;
import org.apache.camel.api.management.mbean.ManagedProcessorMBean;
import org.apache.camel.api.management.mbean.ManagedRouteMBean;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.Resource;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.LoggerHelper;
import org.apache.camel.support.PatternHelper;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.json.JsonRecordSupport;
import org.apache.camel.util.json.Jsoner;

@DevConsole(name = "top", displayName = "Top Routes",
            description = "Lists the routes sorted by mean processing time, slowest first, with their exchange counts and processing times; with a route in the path, the processors of that route instead")
public class TopDevConsole extends AbstractDevConsole {

    public record Statistics(
            @Metadata(description = "Total number of exchanges") long exchangesTotal,
            @Metadata(description = "Number of failed exchanges") long exchangesFailed,
            @Metadata(description = "Number of inflight exchanges") long exchangesInflight,
            @Metadata(description = "Mean processing time in milliseconds") long meanProcessingTime,
            @Metadata(description = "Max processing time in milliseconds") long maxProcessingTime,
            @Metadata(description = "Min processing time in milliseconds") long minProcessingTime,
            @Metadata(description = "Processing time in milliseconds of the last exchange") long lastProcessingTime,
            @Metadata(description = "Difference in processing time in milliseconds since the previous exchange") long deltaProcessingTime,
            @Metadata(description = "Total accumulated processing time in milliseconds") long totalProcessingTime,
            @Metadata(description = "Messages per second throughput (only present when available)") String exchangesThroughput,
            @Metadata(description = "50th percentile processing time in milliseconds (only present when available)") Long p50ProcessingTime,
            @Metadata(description = "95th percentile processing time in milliseconds (only present when available)") Long p95ProcessingTime,
            @Metadata(description = "99th percentile processing time in milliseconds (only present when available)") Long p99ProcessingTime) {
    }

    public record CodeLine(
            @Metadata(description = "The source line number") int line,
            @Metadata(description = "Whether this is the line of the processor (only present when true)") Boolean match,
            @Metadata(description = "The source code line") String code) {
    }

    public record RouteEntry(
            @Metadata(description = "The route ID") String routeId,
            @Metadata(description = "The route's endpoint URI") String from,
            @Metadata(description = "The source location (only present when known)") String source,
            @Metadata(description = "The route state") String state,
            @Metadata(description = "Route uptime, human readable text") String uptime,
            @Metadata(description = "Runtime statistics") Statistics statistics) {
    }

    public record ProcessorEntry(
            @Metadata(description = "The route ID") String routeId,
            @Metadata(description = "The processor ID") String processorId,
            @Metadata(description = "The source location, optionally with a line number suffix (only present when known)") String location,
            @Metadata(description = "The source lines around the processor, from two lines before to two lines after (only present when known)") List<CodeLine> code,
            @Metadata(description = "Runtime statistics") Statistics statistics) {
    }

    public record Response(
            @Metadata(description = "The routes, slowest first (only present when the path names no route)") List<RouteEntry> routes,
            @Metadata(description = "The processors of the routes the path names, slowest first (only present when the path names a route)") List<ProcessorEntry> processors) {
    }

    /**
     * Only include the routes whose route id, endpoint URI, source location or source file name matches this pattern,
     * or, with a route in the path, the processors whose id or source location matches it (exact, wildcard such as foo*
     * or regular expression)
     */
    @Metadata(label = "query",
              description = "Only include the routes whose route id, endpoint URI, source location or source file name matches this pattern, or, with a route in the path, the processors whose id or source location matches it (exact, wildcard such as foo* or regular expression)",
              javaType = "java.lang.String")
    public static final String FILTER = "filter";

    /**
     * Maximum number of routes, or processors, to show
     */
    @Metadata(label = "query", description = "Maximum number of routes, or processors, to show",
              javaType = "java.lang.Integer")
    public static final String LIMIT = "limit";

    public TopDevConsole() {
        super("camel", "top", "Top Routes",
              "Lists the routes sorted by mean processing time, slowest first, with their exchange counts and processing times; with a route in the path, the processors of that route instead");
    }

    @Override
    protected String doCallText(Map<String, Object> options) {
        String path = optionString(options, Exchange.HTTP_PATH);
        String subPath = path != null ? StringHelper.after(path, "/") : null;
        String filter = optionString(options, FILTER);
        final int max = optionInt(options, LIMIT, Integer.MAX_VALUE);

        final StringBuilder sb = new StringBuilder();
        ManagedCamelContext mcc = getCamelContext().getCamelContextExtension().getContextPlugin(ManagedCamelContext.class);
        if (mcc != null) {
            if (subPath == null || subPath.isBlank()) {
                Function<ManagedRouteMBean, Object> task = mrb -> {
                    if (!sb.isEmpty()) {
                        sb.append("\n");
                    }
                    sb.append(String.format("    Route Id: %s", mrb.getRouteId()));
                    sb.append(String.format("%n    From: %s", mrb.getEndpointUri()));
                    if (mrb.getSourceLocation() != null) {
                        sb.append(String.format("%n    Source: %s", mrb.getSourceLocation()));
                    }
                    sb.append(String.format("%n    Total: %s", mrb.getExchangesTotal()));
                    sb.append(String.format("%n    Failed: %s", mrb.getExchangesFailed()));
                    sb.append(String.format("%n    Inflight: %s", mrb.getExchangesInflight()));
                    sb.append(String.format("%n    Mean Time: %s", TimeUtils.printDuration(mrb.getMeanProcessingTime(), true)));
                    sb.append(String.format("%n    Max Time: %s", TimeUtils.printDuration(mrb.getMaxProcessingTime(), true)));
                    sb.append(String.format("%n    Min Time: %s", TimeUtils.printDuration(mrb.getMinProcessingTime(), true)));
                    sb.append(
                            String.format("%n    Last Time: %s", TimeUtils.printDuration(mrb.getLastProcessingTime(), true)));
                    sb.append(
                            String.format("%n    Delta Time: %s", TimeUtils.printDuration(mrb.getDeltaProcessingTime(), true)));
                    sb.append(
                            String.format("%n    Total Time: %s", TimeUtils.printDuration(mrb.getTotalProcessingTime(), true)));
                    String thp = mrb.getThroughput();
                    if (thp != null && !thp.isEmpty()) {
                        sb.append(String.format("%n    Messages/Sec: %s", thp));
                    }
                    sb.append("\n");
                    return null;
                };
                topRoutes(filter, max, mcc, task);
            } else {
                Function<ManagedProcessorMBean, Object> task = mpb -> {
                    if (!sb.isEmpty()) {
                        sb.append("\n");
                    }
                    sb.append(String.format("    Route Id: %s", mpb.getRouteId()));
                    sb.append(String.format("%n    Processor Id: %s", mpb.getProcessorId()));
                    String loc = mpb.getSourceLocation();
                    StringBuilder code = new StringBuilder();
                    if (loc != null && mpb.getSourceLineNumber() != null) {
                        int line = mpb.getSourceLineNumber();
                        try {
                            loc = LoggerHelper.stripSourceLocationLineNumber(loc);
                            Resource resource = PluginHelper.getResourceLoader(getCamelContext()).resolveResource(loc);
                            if (resource != null) {
                                LineNumberReader reader = new LineNumberReader(resource.getReader());
                                for (int i = 1; i < line + 3; i++) {
                                    String t = reader.readLine();
                                    if (t != null) {
                                        int low = line - 2;
                                        int high = line + 4;
                                        if (i >= low && i <= high) {
                                            String arrow = i == line ? "-->" : "   ";
                                            code.append(String.format("%n        %s #%s %s", arrow, i, t));
                                        }
                                    }
                                }
                                IOHelper.close(reader);
                            }
                            loc += ":" + mpb.getSourceLineNumber();
                        } catch (Exception e) {
                            // ignore
                        }
                    }
                    if (loc != null) {
                        sb.append(String.format("%n    Source: %s", loc));
                        if (!code.isEmpty()) {
                            sb.append(code);
                        }
                    }
                    sb.append(String.format("%n    Total: %s", mpb.getExchangesTotal()));
                    sb.append(String.format("%n    Failed: %s", mpb.getExchangesFailed()));
                    sb.append(String.format("%n    Inflight: %s", mpb.getExchangesInflight()));
                    sb.append(String.format("%n    Mean Time: %s", TimeUtils.printDuration(mpb.getMeanProcessingTime(), true)));
                    sb.append(String.format("%n    Max Time: %s", TimeUtils.printDuration(mpb.getMaxProcessingTime(), true)));
                    sb.append(String.format("%n    Min Time: %s", TimeUtils.printDuration(mpb.getMinProcessingTime(), true)));
                    sb.append(
                            String.format("%n    Last Time: %s", TimeUtils.printDuration(mpb.getLastProcessingTime(), true)));
                    sb.append(
                            String.format("%n    Delta Time: %s", TimeUtils.printDuration(mpb.getDeltaProcessingTime(), true)));
                    sb.append(
                            String.format("%n    Total Time: %s", TimeUtils.printDuration(mpb.getTotalProcessingTime(), true)));
                    String thp = mpb.getThroughput();
                    if (thp != null && !thp.isEmpty()) {
                        sb.append(String.format("%n    Messages/Sec: %s", thp));
                    }
                    sb.append("\n");
                    return null;
                };
                topProcessors(filter, subPath, max, mcc, task);
            }
        }

        return sb.toString();
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        String path = optionString(options, Exchange.HTTP_PATH);
        String subPath = path != null ? StringHelper.after(path, "/") : null;
        String filter = optionString(options, FILTER);
        final int max = optionInt(options, LIMIT, Integer.MAX_VALUE);

        List<RouteEntry> routes = null;
        List<ProcessorEntry> processors = null;

        ManagedCamelContext mcc = getCamelContext().getCamelContextExtension().getContextPlugin(ManagedCamelContext.class);
        if (mcc != null) {
            if (subPath == null || subPath.isBlank()) {
                final List<RouteEntry> list = new ArrayList<>();
                Function<ManagedRouteMBean, Object> task = mrb -> {
                    list.add(new RouteEntry(
                            mrb.getRouteId(), mrb.getEndpointUri(), mrb.getSourceLocation(), mrb.getState(),
                            mrb.getUptime(), getStatsObject(mrb)));
                    return null;
                };
                topRoutes(filter, max, mcc, task);
                routes = list;
            } else {
                final List<ProcessorEntry> list = new ArrayList<>();
                Function<ManagedProcessorMBean, Object> task = mpb -> {
                    String loc = mpb.getSourceLocation();
                    List<CodeLine> code = null;
                    if (loc != null && mpb.getSourceLineNumber() != null) {
                        int line = mpb.getSourceLineNumber();
                        try {
                            loc = LoggerHelper.stripSourceLocationLineNumber(loc);
                            Resource resource = PluginHelper.getResourceLoader(getCamelContext()).resolveResource(loc);
                            if (resource != null) {
                                code = new ArrayList<>();
                                LineNumberReader reader = new LineNumberReader(resource.getReader());
                                for (int i = 1; i < line + 3; i++) {
                                    String t = reader.readLine();
                                    if (t != null) {
                                        int low = line - 2;
                                        int high = line + 4;
                                        if (i >= low && i <= high) {
                                            Boolean match = line == i ? true : null;
                                            code.add(new CodeLine(i, match, Jsoner.escape(t)));
                                        }
                                    }
                                }
                                IOHelper.close(reader);
                                if (code.isEmpty()) {
                                    code = null;
                                }
                            }
                            loc += ":" + mpb.getSourceLineNumber();
                        } catch (Exception e) {
                            // ignore
                        }
                    }

                    list.add(new ProcessorEntry(
                            mpb.getRouteId(), mpb.getProcessorId(), loc, code, getStatsObject(mpb)));
                    return null;
                };
                topProcessors(filter, subPath, max, mcc, task);
                processors = list;
            }
        }

        Response response = new Response(routes, processors);
        return JsonRecordSupport.toJsonObject(response);
    }

    private static Statistics getStatsObject(ManagedPerformanceCounterMBean mbean) {
        String thp = mbean.getThroughput();
        String throughput = thp != null && !thp.isEmpty() ? thp : null;

        Long p50 = null;
        Long p95 = null;
        Long p99 = null;
        if (mbean.getProcessingTimeP50() >= 0) {
            p50 = mbean.getProcessingTimeP50();
            p95 = mbean.getProcessingTimeP95();
            p99 = mbean.getProcessingTimeP99();
        }

        return new Statistics(
                mbean.getExchangesTotal(), mbean.getExchangesFailed(), mbean.getExchangesInflight(),
                mbean.getMeanProcessingTime(), mbean.getMaxProcessingTime(), mbean.getMinProcessingTime(),
                mbean.getLastProcessingTime(), mbean.getDeltaProcessingTime(), mbean.getTotalProcessingTime(),
                throughput, p50, p95, p99);
    }

    private void topRoutes(
            String filter, int max, ManagedCamelContext mcc,
            Function<ManagedRouteMBean, Object> task) {
        List<Route> routes = getCamelContext().getRoutes();
        routes.stream()
                .map(route -> mcc.getManagedRoute(route.getRouteId()))
                .filter(Objects::nonNull)
                .filter(r -> acceptRoute(r, filter))
                .sorted(TopDevConsole::top)
                .limit(max)
                .forEach(task::apply);
    }

    private void topProcessors(
            String filter, String subPath, int max, ManagedCamelContext mcc,
            Function<ManagedProcessorMBean, Object> task) {
        List<Route> routes = getCamelContext().getRoutes();
        Collection<String> ids = new ArrayList<>();

        routes.stream()
                .map(route -> mcc.getManagedRoute(route.getRouteId()))
                .filter(Objects::nonNull)
                .filter(r -> acceptRoute(r, subPath))
                .forEach(r -> {
                    try {
                        ids.addAll(r.processorIds());
                    } catch (Exception e) {
                        // ignore
                    }
                });

        ids.stream()
                .map(mcc::getManagedProcessor)
                .filter(p -> acceptProcessor(p, filter))
                .sorted(TopDevConsole::top)
                .limit(max)
                .forEach(task::apply);
    }

    private static boolean acceptRoute(ManagedRouteMBean mrb, String filter) {
        if (filter == null || filter.isBlank()) {
            return true;
        }

        String onlyName = LoggerHelper.sourceNameOnly(mrb.getSourceLocation());
        return PatternHelper.matchPattern(mrb.getRouteId(), filter)
                || PatternHelper.matchPattern(mrb.getEndpointUri(), filter)
                || PatternHelper.matchPattern(mrb.getSourceLocationShort(), filter)
                || PatternHelper.matchPattern(onlyName, filter);
    }

    private static boolean acceptProcessor(ManagedProcessorMBean mpb, String filter) {
        if (filter == null || filter.isBlank()) {
            return true;
        }

        return PatternHelper.matchPattern(mpb.getProcessorId(), filter)
                || PatternHelper.matchPattern(mpb.getSourceLocation(), filter);
    }

    private static int top(ManagedPerformanceCounterMBean o1, ManagedPerformanceCounterMBean o2) {
        // sort for highest mean value as we want the slowest in the top
        long m1 = o1.getMeanProcessingTime();
        long m2 = o2.getMeanProcessingTime();
        if (m1 < m2) {
            return 1;
        } else if (m1 > m2) {
            return -1;
        } else {
            return 0;
        }
    }

}
