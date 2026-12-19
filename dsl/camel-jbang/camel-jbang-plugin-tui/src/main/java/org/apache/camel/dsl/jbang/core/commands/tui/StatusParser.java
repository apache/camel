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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.net.URI;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.apache.camel.dsl.jbang.core.common.EndpointScope;
import org.apache.camel.dsl.jbang.core.common.ProcessHelper;
import org.apache.camel.dsl.jbang.run.common.VersionHelper;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

final class StatusParser {

    private StatusParser() {
    }

    record MessageData(
            Map<String, Object> headers,
            Map<String, String> headerTypes,
            String body,
            String bodyType,
            long bodySize,
            Map<String, Object> exchangeProperties,
            Map<String, String> exchangePropertyTypes,
            Map<String, Object> exchangeVariables,
            Map<String, String> exchangeVariableTypes,
            String bodyJson) {
    }

    /**
     * The JSON of a body that is data (a Map or a List), as the dump of the message gives it next to its text since
     * Camel 4.25 (CAMEL-28612), or null.
     */
    static String bodyJson(JsonObject body) {
        Object json = body.get("json");
        return json != null ? Jsoner.serialize(json) : null;
    }

    @SuppressWarnings("unchecked")
    static IntegrationInfo parseIntegration(ProcessHandle ph, JsonObject root) {
        JsonObject context = (JsonObject) root.get("context");
        if (context == null) {
            return null;
        }

        IntegrationInfo info = new IntegrationInfo();
        info.name = context.getString("name");
        if ("CamelJBang".equals(info.name)) {
            info.name = ProcessHelper.extractName(root, ph);
        }
        info.pid = Long.toString(ph.pid());
        info.uptime = extractSince(ph);
        info.ago = TimeUtils.printSince(info.uptime);
        info.contextStarted = context.getLongOrDefault("startTimestamp", 0L);
        info.state = context.getIntegerOrDefault("phase", 0);
        info.camelVersion = context.getString("version");
        info.profile = context.getString("profile");
        info.devMode = context.getBooleanOrDefault("devMode", false);

        parseRuntime(info, root, ph);
        parseStatistics(info, context);
        parseMemory(info, root);

        JsonObject gc = (JsonObject) root.get("gc");
        if (gc != null) {
            info.gcCollectionCount = gc.getLongOrDefault("collectionCount", 0L);
            info.gcCollectionTime = gc.getLongOrDefault("collectionTime", 0L);
        }

        JsonObject classLoading = (JsonObject) root.get("classLoading");
        if (classLoading != null) {
            info.loadedClassCount = classLoading.getIntegerOrDefault("loadedClassCount", 0);
            info.totalLoadedClassCount = classLoading.getLongOrDefault("totalLoadedClassCount", 0L);
        }

        JsonObject threads = (JsonObject) root.get("threads");
        if (threads != null) {
            info.threadCount = threads.getIntegerOrDefault("threadCount", 0);
            info.peakThreadCount = threads.getIntegerOrDefault("peakThreadCount", 0);
        }

        parseLogger(info, root);
        parseRoutes(info, root);
        parseHealthChecks(info, root);
        parseConsumers(info, root);
        enrichConsumersWithQuartz(info, root);
        parseProducers(info, root);
        parseEvents(info, root);
        parseRouteController(info, root);
        parseEndpoints(info, root);
        parseServices(info, root);
        parseInternalTasks(info, root);
        parseCircuitBreakers(info, root);
        info.chaos = ChaosInfo.parse(root.get("chaos") instanceof JsonObject chaos ? chaos : null);

        // Parse Kafka consumers
        parseKafkaSection(root, info);

        // the errors that happened, from the error registry: its size is the entries it kept, a few of each kind,
        // so the total when the integration says it (Camel 4.24)
        JsonObject errorsObj = (JsonObject) root.get("errors");
        if (errorsObj != null) {
            info.errorCount = errorsObj.get("total") instanceof Number total
                    ? (int) Math.min(Integer.MAX_VALUE, total.longValue()) : errorsObj.getIntegerOrDefault("size", 0);
            List<IntegrationInfo.ErrorKind> kinds = new ArrayList<>();
            if (errorsObj.get("kinds") instanceof List<?> list) {
                for (Object o : list) {
                    if (o instanceof JsonObject k) {
                        kinds.add(new IntegrationInfo.ErrorKind(
                                k.getString("routeId"), k.getString("exceptionType"), k.getLongOrDefault("count", 1)));
                    }
                }
            }
            info.errorKinds = List.copyOf(kinds);
            info.lastErrorTimestamp = errorsObj.getLongOrDefault("lastTimestamp", 0L);
        }

        parseInflight(info, root);
        parseBlocked(info, root);
        parseMicrometer(info, root);
        parseRests(info, root);
        parsePlatformHttp(info, root);
        parseProperties(info, root);
        parseDataSources(info, root);
        parseSqlTrace(info, root);
        parseDevConsoles(info, root);

        JsonObject trObj = (JsonObject) root.get("transformers");
        if (trObj != null) {
            info.transformerCount = trObj.getIntegerOrDefault("size", 0);
        }

        parseVaults(info, root);

        return info;
    }

    /**
     * Platform, runtime and JVM information.
     */
    private static void parseRuntime(IntegrationInfo info, JsonObject root, ProcessHandle ph) {
        JsonObject runtime = (JsonObject) root.get("runtime");
        info.platform = runtime != null ? runtime.getString("platform") : null;
        info.platformVersion = runtime != null ? runtime.getString("platformVersion") : null;
        if ("Camel".equals(info.platform)) {
            String cl = ph.info().commandLine().orElse("");
            if (cl.contains("main.CamelJBang run")) {
                info.platform = "JBang";
                if (info.platformVersion == null) {
                    info.platformVersion = VersionHelper.getJBangVersion();
                }
            }
        }
        info.directory = runtime != null ? runtime.getString("directory") : null;
        info.javaVersion = runtime != null ? runtime.getString("javaVersion") : null;
        info.javaVendor = runtime != null ? runtime.getString("javaVendor") : null;
        info.javaVmName = runtime != null ? runtime.getString("javaVmName") : null;
        info.readmeFiles = runtime != null ? runtime.getString("readmeFiles") : null;
    }

    /**
     * Exchange statistics from the context section.
     */
    @SuppressWarnings("unchecked")
    private static void parseStatistics(IntegrationInfo info, JsonObject context) {
        Map<String, ?> stats = context.getMap("statistics");
        if (stats != null) {
            Object thp = stats.get("exchangesThroughput");
            if (thp != null) {
                info.throughput = thp.toString();
            }
            info.exchangesTotal = objToLong(stats.get("exchangesTotal"));
            info.failed = objToLong(stats.get("exchangesFailed"));
            info.inflight = objToLong(stats.get("exchangesInflight"));
            info.inflightLoad01 = objToString(stats.get("load01"));
            info.inflightLoad05 = objToString(stats.get("load05"));
            info.inflightLoad15 = objToString(stats.get("load15"));
            info.meanTime = Math.max(0, objToLong(stats.get("meanProcessingTime")));
            info.maxTime = Math.max(0, objToLong(stats.get("maxProcessingTime")));
            info.minTime = Math.max(0, objToLong(stats.get("minProcessingTime")));
            info.p50Time = objToLong(stats.get("p50ProcessingTime"));
            info.p95Time = objToLong(stats.get("p95ProcessingTime"));
            info.p99Time = objToLong(stats.get("p99ProcessingTime"));
            info.last = objToString(stats.get("lastProcessingTime"));
            info.lastTime = Math.max(0, objToLong(stats.get("lastProcessingTime")));
            info.delta = objToString(stats.get("deltaProcessingTime"));
            info.deltaTime = objToLong(stats.get("deltaProcessingTime"));
            long tsStarted = objToLong(stats.get("lastCreatedExchangeTimestamp"));
            if (tsStarted > 0) {
                info.sinceLastStarted = TimeUtils.printSince(tsStarted);
            }
            long tsCompleted = objToLong(stats.get("lastCompletedExchangeTimestamp"));
            if (tsCompleted > 0) {
                info.sinceLastCompleted = TimeUtils.printSince(tsCompleted);
            }
            long tsFailed = objToLong(stats.get("lastFailedExchangeTimestamp"));
            if (tsFailed > 0) {
                info.sinceLastFailed = TimeUtils.printSince(tsFailed);
            }
            Map<String, ?> reloadStats = (Map<String, ?>) stats.get("reload");
            if (reloadStats != null) {
                info.reloaded = (int) objToLong(reloadStats.get("reloaded"));
                Map<String, ?> lastError = (Map<String, ?>) reloadStats.get("lastError");
                info.reloadError = lastError != null ? (String) lastError.get("message") : null;
            }
        }
    }

    /**
     * Heap, old-gen and metaspace memory usage.
     */
    private static void parseMemory(IntegrationInfo info, JsonObject root) {
        JsonObject mem = (JsonObject) root.get("memory");
        if (mem != null) {
            info.heapMemUsed = mem.getLongOrDefault("heapMemoryUsed", 0L);
            info.heapMemCommitted = mem.getLongOrDefault("heapMemoryCommitted", 0L);
            info.heapMemMax = mem.getLongOrDefault("heapMemoryMax", 0L);
            info.nonHeapMemUsed = mem.getLongOrDefault("nonHeapMemoryUsed", 0L);
            info.nonHeapMemCommitted = mem.getLongOrDefault("nonHeapMemoryCommitted", 0L);
            info.oldGenUsed = mem.getLongOrDefault("oldGenUsed", 0L);
            info.oldGenCommitted = mem.getLongOrDefault("oldGenCommitted", 0L);
            info.oldGenMax = mem.getLongOrDefault("oldGenMax", 0L);
            info.metaspaceUsed = mem.getLongOrDefault("metaspaceUsed", 0L);
            info.metaspaceCommitted = mem.getLongOrDefault("metaspaceCommitted", 0L);
            info.metaspaceMax = mem.getLongOrDefault("metaspaceMax", 0L);
        }
    }

    /**
     * Root logger level.
     */
    private static void parseLogger(IntegrationInfo info, JsonObject root) {
        JsonObject logger = (JsonObject) root.get("logger");
        if (logger != null) {
            JsonObject levels = (JsonObject) logger.get("levels");
            if (levels != null) {
                info.rootLogLevel = levels.getString("root");
            }
        }
    }

    /**
     * Routes and their processors with statistics.
     */
    static void parseRoutes(IntegrationInfo info, JsonObject root) {
        JsonArray routes = (JsonArray) root.get("routes");
        if (routes != null) {
            for (Object r : routes) {
                JsonObject rj = (JsonObject) r;
                RouteInfo ri = new RouteInfo();
                ri.routeId = rj.getString("routeId");
                ri.description = rj.getString("description");
                ri.source = rj.getString("source");
                ri.group = rj.getString("group");
                ri.from = masked(rj, "from");
                ri.state = rj.getString("state");
                ri.supportsSuspension = rj.getBooleanOrDefault("supportsSuspension", false);
                ri.uptime = rj.getString("uptime");
                // the steps reached with more than one body type, and with more than one kind (CAMEL-25750)
                ri.variedBodyTypes = rj.getIntegerOrDefault("variedBodyTypes", 0);
                ri.mixedBodyKinds = rj.getIntegerOrDefault("mixedBodyKinds", 0);
                // the route as written, and how many times it was added again changed in this run (CAMEL-25771)
                ri.checksum = rj.getString("checksum");
                ri.revision = rj.getIntegerOrDefault("revision", 0);

                Map<String, ?> rs = rj.getMap("statistics");
                ri.statistics = rs;
                if (rs != null) {
                    ri.coverage = objToString(rs.get("coverage"));
                    ri.throughput = objToString(rs.get("exchangesThroughput"));
                    ri.total = objToLong(rs.get("exchangesTotal"));
                    ri.failed = objToLong(rs.get("exchangesFailed"));
                    ri.failuresHandled = objToLong(rs.get("failuresHandled"));
                    ri.redeliveries = objToLong(rs.get("redeliveries"));
                    ri.inflight = objToLong(rs.get("exchangesInflight"));
                    ri.meanTime = Math.max(0, objToLong(rs.get("meanProcessingTime")));
                    ri.minTime = Math.max(0, objToLong(rs.get("minProcessingTime")));
                    ri.maxTime = Math.max(0, objToLong(rs.get("maxProcessingTime")));
                    ri.lastTime = Math.max(0, objToLong(rs.get("lastProcessingTime")));
                    ri.deltaTime = objToLong(rs.get("deltaProcessingTime"));
                    ri.p50Time = objToLong(rs.get("p50ProcessingTime"));
                    ri.p95Time = objToLong(rs.get("p95ProcessingTime"));
                    ri.p99Time = objToLong(rs.get("p99ProcessingTime"));
                    ri.load01 = objToString(rs.get("load01"));
                    ri.load05 = objToString(rs.get("load05"));
                    ri.load15 = objToString(rs.get("load15"));
                    long tsStarted = objToLong(rs.get("lastCreatedExchangeTimestamp"));
                    if (tsStarted > 0) {
                        ri.sinceLastStarted = TimeUtils.printSince(tsStarted);
                    }
                    long tsCompleted = objToLong(rs.get("lastCompletedExchangeTimestamp"));
                    if (tsCompleted > 0) {
                        ri.sinceLastCompleted = TimeUtils.printSince(tsCompleted);
                    }
                    long tsFailed = objToLong(rs.get("lastFailedExchangeTimestamp"));
                    if (tsFailed > 0) {
                        ri.sinceLastFailed = TimeUtils.printSince(tsFailed);
                    }
                }

                // Parse processors
                JsonArray procs = (JsonArray) rj.get("processors");
                if (procs != null) {
                    for (Object p : procs) {
                        JsonObject pj = (JsonObject) p;
                        ProcessorInfo pi = new ProcessorInfo();
                        pi.id = pj.getString("id");
                        pi.nodePrefixId = pj.getString("nodePrefixId");
                        pi.processor = pj.getString("processor");
                        pi.source = pj.getString("source");
                        pi.level = pj.getIntegerOrDefault("level", 0);
                        pi.uri = masked(pj, "uri");
                        // the body types the step has been reached with, and their kinds (CAMEL-25750)
                        pi.bodyTypes = stringList(pj.get("bodyTypes"));
                        pi.bodyKinds = stringList(pj.get("bodyKinds"));
                        pi.bodyFormats = stringList(pj.get("bodyFormats"));

                        Map<String, ?> ps = pj.getMap("statistics");
                        pi.statistics = ps;
                        if (ps != null) {
                            pi.total = objToLong(ps.get("exchangesTotal"));
                            pi.failed = objToLong(ps.get("exchangesFailed"));
                            pi.failuresHandled = objToLong(ps.get("failuresHandled"));
                            pi.redeliveries = objToLong(ps.get("redeliveries"));
                            pi.meanTime = Math.max(0, objToLong(ps.get("meanProcessingTime")));
                            pi.minTime = Math.max(0, objToLong(ps.get("minProcessingTime")));
                            pi.maxTime = Math.max(0, objToLong(ps.get("maxProcessingTime")));
                            pi.lastTime = objToLong(ps.get("lastProcessingTime"));
                            pi.deltaTime = objToLong(ps.get("deltaProcessingTime"));
                            pi.p50Time = objToLong(ps.get("p50ProcessingTime"));
                            pi.p95Time = objToLong(ps.get("p95ProcessingTime"));
                            pi.p99Time = objToLong(ps.get("p99ProcessingTime"));
                            pi.inflight = objToLong(ps.get("exchangesInflight"));
                            pi.throughput = objToString(ps.get("exchangesThroughput"));
                            long tsStarted = objToLong(ps.get("lastCreatedExchangeTimestamp"));
                            if (tsStarted > 0) {
                                pi.sinceLastStarted = TimeUtils.printSince(tsStarted);
                            }
                            long tsCompleted = objToLong(ps.get("lastCompletedExchangeTimestamp"));
                            if (tsCompleted > 0) {
                                pi.sinceLastCompleted = TimeUtils.printSince(tsCompleted);
                            }
                            long tsFailed = objToLong(ps.get("lastFailedExchangeTimestamp"));
                            if (tsFailed > 0) {
                                pi.sinceLastFailed = TimeUtils.printSince(tsFailed);
                            }
                        }

                        ri.processors.add(pi);
                    }
                }

                info.routes.add(ri);
            }
            info.routeTotal = info.routes.size();
            info.routeStarted = (int) info.routes.stream().filter(r -> "Started".equals(r.state)).count();
        }
    }

    /**
     * Health checks and ready status.
     */
    private static void parseHealthChecks(IntegrationInfo info, JsonObject root) {
        JsonObject healthChecks = (JsonObject) root.get("healthChecks");
        if (healthChecks != null) {
            Boolean rdy = (Boolean) healthChecks.get("ready");
            info.ready = Boolean.TRUE.equals(rdy) ? "1/1" : "0/1";
            info.healthReady = rdy;
            info.healthLive = healthChecks.get("live") instanceof Boolean live ? live : null;
            JsonArray checks = (JsonArray) healthChecks.get("checks");
            if (checks != null) {
                for (Object c : checks) {
                    JsonObject cj = (JsonObject) c;
                    HealthCheckInfo hc = new HealthCheckInfo();
                    hc.group = cj.getString("group");
                    hc.name = cj.getString("id");
                    hc.state = cj.getString("state");
                    hc.readiness = cj.getBooleanOrDefault("readiness", false);
                    hc.liveness = cj.getBooleanOrDefault("liveness", false);
                    hc.message = cj.getString("message");
                    JsonObject details = (JsonObject) cj.get("details");
                    if (hc.message == null && details != null && details.containsKey("failure.error.message")) {
                        hc.message = details.getString("failure.error.message");
                    }
                    if (details != null) {
                        healthDetails(hc, details);
                    }
                    if (cj.get("stackTrace") instanceof JsonArray trace) {
                        hc.stackTrace = trace.stream().map(String::valueOf).toList();
                    }
                    addHealthCheck(info.healthChecks, hc);
                }
            }
        }
    }

    /** When the check went to its state, when it was last UP, and how often it ran and failed, from its details. */
    static void healthDetails(HealthCheckInfo hc, JsonObject details) {
        hc.since = epochMillis(details.getString("UP".equals(hc.state) ? "success.start.time" : "failure.start.time"));
        hc.lastUp = epochMillis(details.getString("success.time"));
        hc.lastFailure = epochMillis(details.getString("failure.time"));
        hc.invocations = TuiHelper.objToLong(details.get("invocation.count"));
        hc.failures = TuiHelper.objToLong(details.get("failure.count"));
        Map<String, String> all = new LinkedHashMap<>();
        details.forEach((k, v) -> all.put(k, String.valueOf(v)));
        hc.details = all;
    }

    /** A time as the health check details have it (2026-11-09T17:02:42.44+01:00[Europe/Copenhagen]); 0 when not. */
    static long epochMillis(String time) {
        if (time == null || time.isBlank()) {
            return 0;
        }
        try {
            return ZonedDateTime.parse(time).toInstant().toEpochMilli();
        } catch (DateTimeParseException e) {
            return 0;
        }
    }

    /**
     * A check that runs for both readiness and liveness (context) is reported once per kind: one row for it, with the
     * worse state.
     */
    static void addHealthCheck(List<HealthCheckInfo> checks, HealthCheckInfo hc) {
        for (HealthCheckInfo known : checks) {
            if (Objects.equals(known.group, hc.group) && Objects.equals(known.name, hc.name)) {
                known.readiness |= hc.readiness;
                known.liveness |= hc.liveness;
                known.invocations = Math.max(known.invocations, hc.invocations);
                known.failures = Math.max(known.failures, hc.failures);
                known.lastFailure = Math.max(known.lastFailure, hc.lastFailure);
                if (!"DOWN".equals(known.state) && hc.state != null && !"UP".equals(hc.state)) {
                    known.state = hc.state;
                    known.message = hc.message != null ? hc.message : known.message;
                    known.stackTrace = hc.stackTrace;
                    known.details = hc.details;
                    known.since = hc.since;
                    known.lastUp = hc.lastUp;
                }
                return;
            }
        }
        checks.add(hc);
    }

    /**
     * Consumers.
     */
    private static void parseConsumers(IntegrationInfo info, JsonObject root) {
        JsonObject consumersObj = (JsonObject) root.get("consumers");
        if (consumersObj != null) {
            JsonArray consumerList = (JsonArray) consumersObj.get("consumers");
            if (consumerList != null) {
                for (Object c : consumerList) {
                    JsonObject cj = (JsonObject) c;
                    ConsumerInfo ci = new ConsumerInfo();
                    ci.id = cj.getString("id");
                    ci.uri = masked(cj, "uri");
                    ci.state = cj.getString("state");
                    // the consumers console says clazz (class in older versions)
                    ci.className = cj.getStringOrDefault("clazz", cj.getString("class"));
                    ci.scheduled = Boolean.TRUE.equals(cj.get("scheduled"));
                    // only a scheduled poll consumer has a scheduler: at=poll of camel-chaos hooks its polls
                    ci.polls = cj.get("schedulerClass") != null;
                    ci.remote = Boolean.TRUE.equals(cj.get("remote"));
                    ci.inflight = cj.getIntegerOrDefault("inflight", 0);
                    ci.polling = Boolean.TRUE.equals(cj.get("polling"));
                    ci.totalCounter = cj.getLong("totalCounter");
                    for (RouteInfo r : info.routes) {
                        if (r.routeId != null && r.routeId.equals(ci.id)) {
                            ci.total = r.total;
                            break;
                        }
                    }
                    ci.delay = cj.getLong("delay");
                    ci.period = cj.getLong("period");
                    JsonObject cStats = (JsonObject) cj.get("statistics");
                    if (cStats != null) {
                        Object last = cStats.get("lastCreatedExchangeTimestamp");
                        if (last != null) {
                            ci.sinceLastStarted = TimeUtils.printSince(Long.parseLong(last.toString()));
                        }
                        last = cStats.get("lastCompletedExchangeTimestamp");
                        if (last != null) {
                            ci.sinceLastCompleted = TimeUtils.printSince(Long.parseLong(last.toString()));
                        }
                        last = cStats.get("lastFailedExchangeTimestamp");
                        if (last != null) {
                            ci.sinceLastFailed = TimeUtils.printSince(Long.parseLong(last.toString()));
                        }
                    }
                    info.consumers.add(ci);
                }
            }
        }
    }

    /**
     * Enriches consumers with quartz trigger schedule data.
     */
    private static void enrichConsumersWithQuartz(IntegrationInfo info, JsonObject root) {
        JsonObject quartzObj = (JsonObject) root.get("quartz");
        if (quartzObj != null) {
            JsonArray triggers = (JsonArray) quartzObj.get("triggers");
            if (triggers != null) {
                for (Object t : triggers) {
                    JsonObject tj = (JsonObject) t;
                    String routeId = tj.getString("routeId");
                    if (routeId != null) {
                        for (ConsumerInfo ci : info.consumers) {
                            if (routeId.equals(ci.id)) {
                                String cron = tj.getString("cron");
                                if (cron != null) {
                                    ci.schedule = cron;
                                } else {
                                    String interval = tj.getString("repeatInterval");
                                    if (interval != null) {
                                        ci.schedule = interval;
                                    }
                                }
                                break;
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Producers.
     */
    private static void parseProducers(IntegrationInfo info, JsonObject root) {
        JsonObject producersObj = (JsonObject) root.get("producers");
        if (producersObj != null) {
            JsonArray producerList = (JsonArray) producersObj.get("producers");
            if (producerList != null) {
                for (Object p : producerList) {
                    JsonObject pj = (JsonObject) p;
                    ProducerInfo pi = new ProducerInfo();
                    pi.uri = masked(pj, "uri");
                    pi.state = pj.getString("state");
                    pi.className = pj.getStringOrDefault("clazz", pj.getString("class"));
                    pi.routeId = pj.getString("routeId");
                    pi.stepId = pj.getString("stepId");
                    pi.remote = Boolean.TRUE.equals(pj.get("remote"));
                    pi.singleton = Boolean.TRUE.equals(pj.get("singleton"));
                    info.producers.add(pi);
                }
            }
        }
    }

    /**
     * Events.
     */
    private static void parseEvents(IntegrationInfo info, JsonObject root) {
        JsonObject eventsObj = (JsonObject) root.get("events");
        if (eventsObj != null) {
            parseEventArray(eventsObj, "events", "general", info);
            parseEventArray(eventsObj, "routeEvents", "route", info);
            parseEventArray(eventsObj, "exchangeEvents", "exchange", info);
        }
    }

    /**
     * Route controller state.
     */
    private static void parseRouteController(IntegrationInfo info, JsonObject root) {
        JsonObject rcObj = (JsonObject) root.get("routeController");
        if (rcObj != null) {
            info.routeControllerType = rcObj.getString("controller");
            info.routeControllerUnhealthy = Boolean.TRUE.equals(rcObj.get("unhealthyRoutes"));
            info.routeControllerRestartingRoutes = rcObj.getIntegerOrDefault("restartingRoutes", 0);
            info.routeControllerExhaustedRoutes = rcObj.getIntegerOrDefault("exhaustedRoutes", 0);
            JsonArray rcRoutes = (JsonArray) rcObj.get("routes");
            if (rcRoutes != null) {
                for (Object r : rcRoutes) {
                    JsonObject rj = (JsonObject) r;
                    RouteControllerInfo rc = new RouteControllerInfo();
                    rc.routeId = rj.getString("routeId");
                    rc.status = rj.getString("status");
                    rc.uri = masked(rj, "uri");
                    rc.supervising = rj.getString("supervising");
                    rc.attempts = rj.getLongOrDefault("attempts", 0);
                    rc.lastAttempt = rj.getLongOrDefault("lastAttempt", 0);
                    rc.nextAttempt = rj.getLongOrDefault("nextAttempt", 0);
                    rc.elapsed = rj.getLongOrDefault("elapsed", 0);
                    rc.error = rj.getString("error");
                    info.routeControllerRoutes.add(rc);
                }
            }
        }
    }

    /**
     * Endpoints (the top-level "endpoints" object holds a nested "endpoints" array).
     */
    private static void parseEndpoints(IntegrationInfo info, JsonObject root) {
        JsonObject endpointsObj = (JsonObject) root.get("endpoints");
        if (endpointsObj != null) {
            JsonArray endpointList = (JsonArray) endpointsObj.get("endpoints");
            if (endpointList != null) {
                for (Object e : endpointList) {
                    JsonObject ej = (JsonObject) e;
                    EndpointInfo ep = new EndpointInfo();
                    ep.uri = masked(ej, "uri");
                    ep.direction = ej.getString("direction");
                    ep.routeId = ej.getString("routeId");
                    ep.hits = TuiHelper.objToLong(ej.get("hits"));
                    ep.stub = Boolean.TRUE.equals(ej.get("stub"));
                    ep.remote = !Boolean.FALSE.equals(ej.get("remote"));
                    ep.minBodySize = TuiHelper.objToLong(ej.get("minBodySize"));
                    ep.maxBodySize = TuiHelper.objToLong(ej.get("maxBodySize"));
                    ep.meanBodySize = TuiHelper.objToLong(ej.get("meanBodySize"));
                    ep.minHeadersSize = TuiHelper.objToLong(ej.get("minHeadersSize"));
                    ep.maxHeadersSize = TuiHelper.objToLong(ej.get("maxHeadersSize"));
                    ep.meanHeadersSize = TuiHelper.objToLong(ej.get("meanHeadersSize"));
                    if (ep.uri != null) {
                        int idx = ep.uri.indexOf(':');
                        ep.component = idx > 0 ? ep.uri.substring(0, idx) : ep.uri;
                    }
                    // here on the refresh thread, as the first look at the catalog loads it
                    ep.scope = EndpointScope.of(ep.uri, ep.remote);
                    info.endpoints.add(ep);
                }
            }
        }
    }

    /**
     * Network services from the service dev console.
     */
    private static void parseServices(IntegrationInfo info, JsonObject root) {
        JsonObject serviceObj = (JsonObject) root.get("services");
        if (serviceObj != null) {
            JsonArray serviceList = (JsonArray) serviceObj.get("services");
            if (serviceList != null) {
                for (Object s : serviceList) {
                    JsonObject sj = (JsonObject) s;
                    ServiceInfo si = new ServiceInfo();
                    si.component = sj.getString("component");
                    si.direction = sj.getString("direction");
                    si.hosted = Boolean.TRUE.equals(sj.get("hosted"));
                    si.protocol = sj.getString("protocol");
                    si.serviceUrl = masked(sj, "serviceUrl");
                    si.endpointUri = masked(sj, "endpointUri");
                    si.routeId = sj.getString("routeId");
                    si.hits = TuiHelper.objToLong(sj.get("hits"));
                    info.services.add(si);
                }
            }
        }
    }

    /**
     * Internal tasks.
     */
    private static void parseInternalTasks(IntegrationInfo info, JsonObject root) {
        JsonObject internalTasksObj = (JsonObject) root.get("internal-tasks");
        if (internalTasksObj != null) {
            JsonArray taskArr = (JsonArray) internalTasksObj.get("tasks");
            if (taskArr != null) {
                for (Object t : taskArr) {
                    JsonObject tj = (JsonObject) t;
                    InternalTaskInfo ti = new InternalTaskInfo();
                    ti.name = tj.getString("name");
                    ti.status = tj.getString("status");
                    ti.attempting = tj.getBooleanOrDefault("attempting", false);
                    ti.attempts = tj.getLongOrDefault("attempts", 0);
                    ti.delay = tj.getLongOrDefault("delay", 0);
                    ti.elapsed = tj.getLongOrDefault("elapsed", 0);
                    ti.firstTime = tj.getLongOrDefault("firstTime", 0);
                    ti.lastTime = tj.getLongOrDefault("lastTime", 0);
                    ti.nextTime = tj.getLongOrDefault("nextTime", 0);
                    ti.error = tj.getString("error");
                    info.internalTasks.add(ti);
                }
            }
        }
    }

    /**
     * Circuit breakers (resilience4j, fault-tolerance, core) enriched with processor statistics.
     */
    private static void parseCircuitBreakers(IntegrationInfo info, JsonObject root) {
        parseCbSection(root, "resilience4j", info);
        parseCbSection(root, "fault-tolerance", info);
        parseCbSection(root, "circuit-breaker", info);

        // Enrich circuit breakers with processor statistics (matched by id)
        for (CircuitBreakerInfo cb : info.circuitBreakers) {
            if (cb.id != null) {
                for (RouteInfo ri : info.routes) {
                    for (ProcessorInfo pi : ri.processors) {
                        if (cb.id.equals(pi.id)) {
                            cb.total = pi.total;
                            cb.totalFailed = pi.failed;
                            cb.meanTime = pi.meanTime;
                            cb.minTime = pi.minTime;
                            cb.maxTime = pi.maxTime;
                            cb.inflight = pi.inflight;
                            cb.sinceLastStarted = pi.sinceLastStarted;
                            cb.sinceLastSuccess = pi.sinceLastCompleted;
                            cb.sinceLastFail = pi.sinceLastFailed;
                            break;
                        }
                    }
                }
            }
        }
    }

    /**
     * Inflight exchanges.
     */
    private static void parseInflight(IntegrationInfo info, JsonObject root) {
        JsonObject inflightObj = (JsonObject) root.get("inflight");
        if (inflightObj != null) {
            info.inflightBrowseEnabled = inflightObj.getBooleanOrDefault("inflightBrowseEnabled", false);
            int inflightCount = inflightObj.getIntegerOrDefault("inflight", 0);
            if (inflightCount > 0) {
                JsonArray inflArr = (JsonArray) inflightObj.get("exchanges");
                if (inflArr != null) {
                    for (Object ie : inflArr) {
                        JsonObject ij = (JsonObject) ie;
                        InflightInfo ii = new InflightInfo();
                        ii.exchangeId = ij.getString("exchangeId");
                        ii.fromRouteId = ij.getString("fromRouteId");
                        Boolean remote = ij.getBoolean("fromRemoteEndpoint");
                        ii.fromRemoteEndpoint = remote != null && remote;
                        ii.atRouteId = ij.getString("atRouteId");
                        ii.nodeId = ij.getString("nodeId");
                        ii.elapsed = ij.getLongOrDefault("elapsed", 0L);
                        ii.duration = ij.getLongOrDefault("duration", 0L);
                        ii.blocked = false;
                        info.inflightExchanges.add(ii);
                    }
                }
            }
        }
    }

    /**
     * Blocked exchanges.
     */
    private static void parseBlocked(IntegrationInfo info, JsonObject root) {
        JsonObject blockedObj = (JsonObject) root.get("blocked");
        if (blockedObj != null) {
            int blockedCount = blockedObj.getIntegerOrDefault("blocked", 0);
            if (blockedCount > 0) {
                JsonArray blkArr = (JsonArray) blockedObj.get("exchanges");
                if (blkArr != null) {
                    for (Object be : blkArr) {
                        JsonObject bj = (JsonObject) be;
                        InflightInfo ii = new InflightInfo();
                        ii.exchangeId = bj.getString("exchangeId");
                        ii.atRouteId = bj.getString("routeId");
                        ii.nodeId = bj.getString("nodeId");
                        ii.duration = bj.getLongOrDefault("duration", 0L);
                        ii.blocked = true;
                        info.inflightExchanges.add(ii);
                    }
                }
            }
        }
    }

    /**
     * Micrometer metrics.
     */
    private static void parseMicrometer(IntegrationInfo info, JsonObject root) {
        JsonObject micrometerObj = (JsonObject) root.get("micrometer");
        if (micrometerObj != null) {
            parseMicrometerMeters(micrometerObj, "counters", "counter", info);
            parseMicrometerMeters(micrometerObj, "gauges", "gauge", info);
            parseMicrometerMeters(micrometerObj, "timers", "timer", info);
            parseMicrometerMeters(micrometerObj, "longTaskTimers", "longTaskTimer", info);
            parseMicrometerMeters(micrometerObj, "distribution", "distribution", info);
        }
    }

    /**
     * REST DSL services.
     */
    private static void parseRests(IntegrationInfo info, JsonObject root) {
        JsonObject restsObj = (JsonObject) root.get("rests");
        if (restsObj != null) {
            JsonArray restList = (JsonArray) restsObj.get("rests");
            if (restList != null) {
                for (Object r : restList) {
                    JsonObject rj = (JsonObject) r;
                    HttpEndpointInfo ep = new HttpEndpointInfo();
                    ep.fromRest = true;
                    ep.url = masked(rj, "url");
                    ep.method = rj.getString("method");
                    if (ep.method != null) {
                        ep.method = ep.method.toUpperCase(Locale.ENGLISH);
                    }
                    ep.consumes = rj.getString("consumes");
                    ep.produces = rj.getString("produces");
                    ep.description = rj.getString("description");
                    ep.contractFirst = Boolean.TRUE.equals(rj.get("contractFirst"));
                    ep.specification = Boolean.TRUE.equals(rj.get("specification"));
                    ep.routeId = rj.getString("routeId");
                    ep.operationId = rj.getString("operationId");
                    ep.specificationUri = rj.getString("specificationUri");
                    ep.state = rj.getString("state");
                    ep.inType = rj.getString("inType");
                    ep.outType = rj.getString("outType");
                    Long h = rj.getLong("hits");
                    if (h != null) {
                        ep.hits = h;
                    }
                    ep.path = extractPath(ep.url);
                    info.httpEndpoints.add(ep);
                }
            }
        }
    }

    /**
     * Platform-HTTP services.
     */
    private static void parsePlatformHttp(IntegrationInfo info, JsonObject root) {
        JsonObject phpObj = (JsonObject) root.get("platform-http");
        if (phpObj != null) {
            info.httpServer = phpObj.getString("server");
            parseHttpEndpoints(phpObj, "endpoints", false, info);
            parseHttpEndpoints(phpObj, "managementEndpoints", true, info);
        }

        fixRestUrlPorts(info);
    }

    /**
     * An endpoint URI or URL of the status, with its secrets masked as Camel masks them in its own logs
     * (password=xxxxxx): the integration gives some as configured (the endpoints and services it has, with
     * password=RAW(admin)), and the screens are not only for the developer of the integration.
     */
    static String masked(JsonObject json, String key) {
        String value = json.getString(key);
        return value != null ? URISupport.sanitizeUri(value) : null;
    }

    /**
     * Configuration properties.
     */
    private static void parseProperties(IntegrationInfo info, JsonObject root) {
        JsonObject propsObj = (JsonObject) root.get("properties");
        if (propsObj != null) {
            JsonArray propArr = (JsonArray) propsObj.get("properties");
            if (propArr != null) {
                for (Object p : propArr) {
                    JsonObject pj = (JsonObject) p;
                    String key = pj.getString("key");
                    if ("camel.jbang.kameletsVersion".equals(key)) {
                        // the Kamelets the integration runs, for what they take (CAMEL-27475)
                        info.kameletsVersion = objToString(pj.get("value"));
                    }
                    if (key != null && !key.startsWith("camel.jbang.")) {
                        ConfigurationTab.ConfigProperty cp = new ConfigurationTab.ConfigProperty();
                        cp.key = key;
                        cp.value = objToString(pj.get("value"));
                        cp.defaultValue = pj.getString("defaultValue");
                        cp.source = pj.getString("source");
                        cp.location = pj.getString("location");
                        info.configProperties.add(cp);
                    }
                }
                info.configProperties.sort(ConfigurationTab::compareCamelFirst);
            }
        }
    }

    /**
     * DataSources.
     */
    private static void parseDataSources(IntegrationInfo info, JsonObject root) {
        JsonObject dsObj = (JsonObject) root.get("dataSources");
        if (dsObj != null) {
            JsonArray dsList = (JsonArray) dsObj.get("dataSources");
            if (dsList != null) {
                for (Object d : dsList) {
                    JsonObject dj = (JsonObject) d;
                    DataSourceInfo di = new DataSourceInfo();
                    di.name = dj.getString("name");
                    di.type = dj.getString("type");
                    di.poolType = dj.getString("poolType");
                    di.poolName = dj.getString("poolName");
                    di.active = dj.getIntegerOrDefault("active", 0);
                    di.idle = dj.getIntegerOrDefault("idle", 0);
                    di.total = dj.getIntegerOrDefault("total", 0);
                    di.waiting = dj.getIntegerOrDefault("waiting", 0);
                    di.maxPoolSize = dj.getIntegerOrDefault("maxPoolSize", 0);
                    di.maxUsed = dj.getIntegerOrDefault("maxUsed", 0);
                    di.leakDetection = dj.getIntegerOrDefault("leakDetection", 0);
                    di.created = dj.getIntegerOrDefault("created", 0);
                    info.dataSources.add(di);
                }
            }
        }
    }

    /**
     * SQL trace statements.
     */
    private static void parseSqlTrace(IntegrationInfo info, JsonObject root) {
        JsonObject sqlTraceObj = (JsonObject) root.get("sqlTrace");
        if (sqlTraceObj != null) {
            JsonObject summary = (JsonObject) sqlTraceObj.get("summary");
            if (summary != null) {
                info.sqlTraceTotal = summary.getLongOrDefault("totalQueries", 0);
                info.sqlTraceAvgTime = summary.getLongOrDefault("avgTime", 0);
                info.sqlTraceSlowestTime = summary.getLongOrDefault("slowestTime", 0);
                info.sqlTraceSlowCount = summary.getLongOrDefault("slowCount", 0);
                info.sqlTraceFailedCount = summary.getLongOrDefault("failedCount", 0);
            }
            JsonArray stmts = (JsonArray) sqlTraceObj.get("statements");
            if (stmts != null) {
                for (Object s : stmts) {
                    JsonObject sj = (JsonObject) s;
                    SqlTraceInfo si = new SqlTraceInfo();
                    si.exchangeId = sj.getString("exchangeId");
                    si.routeId = sj.getString("routeId");
                    si.nodeId = sj.getString("nodeId");
                    si.location = sj.getString("location");
                    si.query = sj.getString("query");
                    si.category = sj.getString("category");
                    si.endpoint = sj.getString("endpoint");
                    si.timestamp = sj.getLongOrDefault("timestamp", 0);
                    si.duration = sj.getLongOrDefault("duration", 0);
                    si.rowCount = sj.getIntegerOrDefault("rowCount", 0);
                    si.updateCount = sj.getIntegerOrDefault("updateCount", 0);
                    si.failed = sj.getBooleanOrDefault("failed", false);
                    info.sqlTraceStatements.add(si);
                }
            }
        }
    }

    /**
     * Registered dev console IDs and browseable-endpoints flag.
     */
    private static void parseDevConsoles(IntegrationInfo info, JsonObject root) {
        JsonArray devConsolesArr = (JsonArray) root.get("devConsoles");
        if (devConsolesArr != null) {
            Set<String> ids = new LinkedHashSet<>();
            for (Object o : devConsolesArr) {
                ids.add(o.toString());
            }
            info.devConsoles = Set.copyOf(ids);
        }
        if (root.containsKey("hasBrowseableEndpoints")) {
            info.hasBrowseableEndpoints = root.getBooleanOrDefault("hasBrowseableEndpoints", false);
        }
    }

    /**
     * Vault secrets, configmaps and Hashicorp state.
     */
    private static void parseVaults(IntegrationInfo info, JsonObject root) {
        JsonObject vaults = (JsonObject) root.get("vaults");
        if (vaults != null) {
            parseVaultSecrets(vaults, "aws-secrets", "AWS", info, true);
            parseVaultSecrets(vaults, "gcp-secrets", "GCP", info, false);
            parseVaultSecrets(vaults, "azure-secrets", "Azure", info, false);
            parseVaultSecrets(vaults, "ibm-secrets", "IBM", info, false);
            parseVaultSecrets(vaults, "kubernetes-secrets", "Kubernetes", info, false);
            parseVaultConfigmaps(vaults, info);
            parseVaultHashicorp(vaults, info);
        }
    }

    static TraceEntry parseTraceEntry(JsonObject json, String pid) {
        TraceEntry entry = new TraceEntry();
        entry.pid = pid;
        entry.uid = stringValue(json.get("uid"));
        entry.exchangeId = json.getString("exchangeId");
        entry.routeId = json.getString("routeId");
        entry.nodeId = json.getString("nodeId");
        entry.nodeShortName = json.getString("nodeShortName");
        entry.location = json.getString("location");
        entry.nodeLabel = json.getString("nodeLabel");
        entry.threadName = json.getString("threadName");
        entry.first = json.getBooleanOrDefault("first", false);
        entry.last = json.getBooleanOrDefault("last", false);
        entry.nodeLevel = json.getIntegerOrDefault("nodeLevel", 0);

        boolean done = Boolean.TRUE.equals(json.get("done"));
        boolean failed = Boolean.TRUE.equals(json.get("failed"));
        entry.failed = failed;
        if (entry.failed) {
            entry.status = "Failed";
        } else if (done) {
            entry.status = "Done";
        } else {
            entry.status = "Processing";
        }

        Object elapsedObj = json.get("elapsed");
        if (elapsedObj instanceof Number n) {
            entry.elapsed = n.longValue();
        } else if (elapsedObj != null) {
            try {
                entry.elapsed = Long.parseLong(elapsedObj.toString());
            } catch (NumberFormatException e) {
                // ignore
            }
        }

        Object tsObj = json.get("timestamp");
        if (tsObj instanceof Number n) {
            long epochMs = n.longValue();
            if (entry.last && entry.elapsed > 0) {
                epochMs += entry.elapsed;
            }
            entry.epochMs = epochMs;
            entry.timestamp = Instant.ofEpochMilli(epochMs)
                    .atZone(ZoneId.systemDefault())
                    .toLocalTime().toString();
            if (entry.timestamp.length() > 12) {
                entry.timestamp = entry.timestamp.substring(0, 12);
            }
        } else if (tsObj != null) {
            entry.timestamp = tsObj.toString();
        }

        entry.remoteEndpoint = json.getBooleanOrDefault("remoteEndpoint", false);
        entry.stubEndpoint = json.getBooleanOrDefault("stubEndpoint", false);

        if (entry.first || entry.last) {
            entry.nodeLevel = Math.max(0, entry.nodeLevel - 1);
        }
        String indent = "  ".repeat(entry.nodeLevel);
        if (entry.first) {
            if (entry.stubEndpoint) {
                entry.direction = "~-->";
            } else {
                entry.direction = entry.remoteEndpoint ? "*-->" : "*-> ";
            }
            String uri = masked(json, "endpointUri");
            if (uri != null) {
                entry.processor = indent + "from[" + uri + "]";
            } else {
                entry.processor = indent + (entry.nodeLabel != null ? entry.nodeLabel : "");
            }
        } else if (entry.last) {
            if (entry.stubEndpoint) {
                entry.direction = "<--~";
            } else {
                entry.direction = entry.remoteEndpoint ? "<--*" : "<-* ";
            }
            entry.processor = indent + (entry.nodeLabel != null ? entry.nodeLabel : "");
        } else {
            if (entry.stubEndpoint) {
                entry.direction = "~-->";
            } else if (entry.remoteEndpoint) {
                entry.direction = "--->";
            } else {
                entry.direction = "    ";
            }
            entry.processor = indent + (entry.nodeLabel != null ? entry.nodeLabel : "");
        }

        Object msgObj = json.get("message");
        if (msgObj instanceof JsonObject message) {
            MessageData md = parseMessage(message);
            entry.headers = md.headers();
            entry.headerTypes = md.headerTypes();
            entry.body = md.body();
            entry.bodyType = md.bodyType();
            entry.bodySize = md.bodySize();
            entry.bodyJson = md.bodyJson();
            if (entry.body != null) {
                entry.bodyPreview = entry.body.replace("\n", " ").replace("\r", "");
            }
            entry.exchangeProperties = md.exchangeProperties();
            entry.exchangePropertyTypes = md.exchangePropertyTypes();
            entry.exchangeVariables = md.exchangeVariables();
            entry.exchangeVariableTypes = md.exchangeVariableTypes();
        }

        Object excObj = json.get("exception");
        if (excObj instanceof JsonObject excJson) {
            String msg = excJson.getString("message");
            entry.exception = msg != null ? Jsoner.unescape(msg) : null;
            String st = excJson.getString("stackTrace");
            if (st != null && !st.isEmpty()) {
                String ust = Jsoner.unescape(st);
                entry.exception = entry.exception != null ? entry.exception + "\n" + ust : ust;
            }
        }

        return entry;
    }

    static HistoryEntry parseHistoryEntry(JsonObject json, String pid) {
        HistoryEntry entry = new HistoryEntry();
        entry.pid = pid;
        entry.exchangeId = json.getString("exchangeId");
        entry.routeId = json.getString("routeId");
        entry.fromRouteId = json.getString("fromRouteId");
        entry.nodeId = json.getString("nodeId");
        entry.nodeShortName = json.getString("nodeShortName");
        entry.nodeLabel = json.getString("nodeLabel");
        entry.location = json.getString("location");
        entry.threadName = json.getString("threadName");
        entry.first = json.getBooleanOrDefault("first", false);
        entry.last = json.getBooleanOrDefault("last", false);
        entry.failed = json.getBooleanOrDefault("failed", false);
        entry.nodeLevel = json.getIntegerOrDefault("nodeLevel", 0);

        entry.remoteEndpoint = json.getBooleanOrDefault("remoteEndpoint", false);
        entry.stubEndpoint = json.getBooleanOrDefault("stubEndpoint", false);

        Object elapsedObj = json.get("elapsed");
        if (elapsedObj instanceof Number n) {
            entry.elapsed = n.longValue();
        } else {
            entry.elapsed = -1;
        }

        if (entry.first) {
            if (entry.stubEndpoint) {
                entry.direction = "~-->";
            } else {
                entry.direction = entry.remoteEndpoint ? "*-->" : "*-> ";
            }
        } else if (entry.last) {
            if (entry.stubEndpoint) {
                entry.direction = "<--~";
            } else {
                entry.direction = entry.remoteEndpoint ? "<--*" : "<-* ";
            }
        } else {
            if (entry.stubEndpoint) {
                entry.direction = "~-->";
            } else if (entry.remoteEndpoint) {
                entry.direction = "--->";
            } else {
                entry.direction = "    ";
            }
        }

        if (entry.first || entry.last) {
            entry.nodeLevel = Math.max(0, entry.nodeLevel - 1);
        }
        String indent = "  ".repeat(entry.nodeLevel);
        if (entry.first) {
            String uri = masked(json, "endpointUri");
            if (uri != null) {
                entry.processor = indent + "from[" + uri + "]";
            } else {
                entry.processor = indent + (entry.nodeLabel != null ? entry.nodeLabel : "");
            }
        } else {
            entry.processor = indent + (entry.nodeLabel != null ? entry.nodeLabel : "");
        }

        Object tsObj = json.get("timestamp");
        if (tsObj instanceof Number n) {
            long epochMs = n.longValue();
            if (entry.last && entry.elapsed > 0) {
                epochMs += entry.elapsed;
            }
            entry.epochMs = epochMs;
            entry.timestamp = Instant.ofEpochMilli(epochMs)
                    .atZone(ZoneId.systemDefault())
                    .toLocalTime().toString();
            if (entry.timestamp.length() > 12) {
                entry.timestamp = entry.timestamp.substring(0, 12);
            }
        }

        Object msgObj = json.get("message");
        if (msgObj instanceof JsonObject message) {
            MessageData md = parseMessage(message);
            entry.headers = md.headers();
            entry.headerTypes = md.headerTypes();
            entry.body = md.body();
            entry.bodyType = md.bodyType();
            entry.bodySize = md.bodySize();
            entry.bodyJson = md.bodyJson();
            entry.exchangeProperties = md.exchangeProperties();
            entry.exchangePropertyTypes = md.exchangePropertyTypes();
            entry.exchangeVariables = md.exchangeVariables();
            entry.exchangeVariableTypes = md.exchangeVariableTypes();
        }

        Object excObj = json.get("exception");
        if (excObj instanceof JsonObject excJson) {
            String msg = excJson.getString("message");
            entry.exception = msg != null ? Jsoner.unescape(msg) : null;
            String st = excJson.getString("stackTrace");
            if (st != null && !st.isEmpty()) {
                String ust = Jsoner.unescape(st);
                entry.exception = entry.exception != null ? entry.exception + "\n" + ust : ust;
            }
        }

        return entry;
    }

    /**
     * The body as the app sent it: Camel JSON-escapes the body value of a message dump (MessageHelper), so a JSON body
     * arrives as {\"orderId\":...}. Unescaped once here, so every view and tool shows the real body.
     */
    static String bodyText(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString();
        try {
            return Jsoner.unescape(text);
        } catch (Exception e) {
            return text;
        }
    }

    @SuppressWarnings("unchecked")
    static MessageData parseMessage(JsonObject message) {
        Map<String, Object> headers = null;
        Map<String, String> headerTypes = null;
        String body = null;
        String bodyType = null;
        long bodySize = -1;
        Map<String, Object> exchangeProperties = null;
        Map<String, String> exchangePropertyTypes = null;
        Map<String, Object> exchangeVariables = null;
        Map<String, String> exchangeVariableTypes = null;

        Object headersObj = message.get("headers");
        if (headersObj instanceof List<?> headerList) {
            headers = new LinkedHashMap<>();
            headerTypes = new LinkedHashMap<>();
            for (Object h : headerList) {
                if (h instanceof JsonObject hObj) {
                    String key = String.valueOf(hObj.get("key"));
                    headers.put(key, hObj.get("value"));
                    Object type = hObj.get("type");
                    if (type != null) {
                        headerTypes.put(key, TuiHelper.shortTypeName(type.toString()));
                    }
                }
            }
        } else if (headersObj instanceof Map) {
            headers = new LinkedHashMap<>((Map<String, Object>) headersObj);
        }

        String bodyJson = null;
        Object bodyObj = message.get("body");
        if (bodyObj instanceof JsonObject bj) {
            body = bodyText(bj.get("value"));
            bodyJson = bodyJson(bj);
            bodyType = TuiHelper.shortTypeName(bj.getString("type"));
            if (bj.get("size") instanceof Number n) {
                bodySize = n.longValue();
            }
        } else if (bodyObj != null) {
            body = bodyObj.toString();
        }

        Object propsObj = message.get("exchangeProperties");
        if (propsObj instanceof List<?> propList) {
            exchangeProperties = new LinkedHashMap<>();
            exchangePropertyTypes = new LinkedHashMap<>();
            for (Object p : propList) {
                if (p instanceof JsonObject pObj) {
                    String key = String.valueOf(pObj.get("key"));
                    exchangeProperties.put(key, pObj.get("value"));
                    Object type = pObj.get("type");
                    if (type != null) {
                        exchangePropertyTypes.put(key, TuiHelper.shortTypeName(type.toString()));
                    }
                }
            }
        } else if (propsObj instanceof Map) {
            exchangeProperties = new LinkedHashMap<>((Map<String, Object>) propsObj);
        }

        Object varsObj = message.get("exchangeVariables");
        if (varsObj instanceof List<?> varList) {
            exchangeVariables = new LinkedHashMap<>();
            exchangeVariableTypes = new LinkedHashMap<>();
            for (Object v : varList) {
                if (v instanceof JsonObject vObj) {
                    String key = String.valueOf(vObj.get("key"));
                    exchangeVariables.put(key, vObj.get("value"));
                    Object type = vObj.get("type");
                    if (type != null) {
                        exchangeVariableTypes.put(key, TuiHelper.shortTypeName(type.toString()));
                    }
                }
            }
        } else if (varsObj instanceof Map) {
            exchangeVariables = new LinkedHashMap<>((Map<String, Object>) varsObj);
        }

        return new MessageData(
                headers, headerTypes, body, bodyType, bodySize,
                exchangeProperties, exchangePropertyTypes, exchangeVariables, exchangeVariableTypes, bodyJson);
    }

    @SuppressWarnings("unchecked")
    static void parseKvArray(JsonArray arr, Map<String, Object> values, Map<String, String> types) {
        if (arr == null) {
            return;
        }
        for (Object o : arr) {
            JsonObject jo = (JsonObject) o;
            String key = jo.getString("key");
            if (key != null) {
                values.put(key, jo.get("value"));
                String type = jo.getString("type");
                if (type != null) {
                    types.put(key, TuiHelper.shortTypeName(type));
                }
            }
        }
    }

    private static void parseHttpEndpoints(JsonObject phpObj, String key, boolean management, IntegrationInfo info) {
        JsonArray arr = (JsonArray) phpObj.get(key);
        if (arr == null) {
            return;
        }
        for (Object e : arr) {
            JsonObject ej = (JsonObject) e;
            HttpEndpointInfo ep = new HttpEndpointInfo();
            ep.fromRest = false;
            ep.management = management;
            ep.server = phpObj.getString("server");
            ep.url = masked(ej, "url");
            ep.path = ej.getString("path");
            ep.method = ej.getString("verbs");
            ep.consumes = ej.getString("consumes");
            ep.produces = ej.getString("produces");
            info.httpEndpoints.add(ep);
        }
    }

    private static void fixRestUrlPorts(IntegrationInfo info) {
        String baseWithPort = null;
        for (HttpEndpointInfo ep : info.httpEndpoints) {
            if (!ep.fromRest && ep.url != null) {
                try {
                    URI uri = URI.create(ep.url);
                    if (uri.getPort() > 0) {
                        baseWithPort = uri.getScheme() + "://" + uri.getHost() + ":" + uri.getPort();
                        break;
                    }
                } catch (Exception e) {
                    // ignore
                }
            }
        }
        if (baseWithPort == null) {
            return;
        }
        for (HttpEndpointInfo ep : info.httpEndpoints) {
            if (ep.fromRest && ep.url != null) {
                String path = extractPath(ep.url);
                if (path != null) {
                    int schemeEnd = ep.url.indexOf("://");
                    if (schemeEnd > 0) {
                        String hostPart = ep.url.substring(schemeEnd + 3);
                        int slash = hostPart.indexOf('/');
                        if (slash > 0) {
                            hostPart = hostPart.substring(0, slash);
                        }
                        if (!hostPart.contains(":")) {
                            ep.url = baseWithPort + path;
                        }
                    }
                }
            }
        }
    }

    private static String extractPath(String url) {
        if (url == null) {
            return null;
        }
        int idx = url.indexOf("://");
        if (idx < 0) {
            return url;
        }
        int slash = url.indexOf('/', idx + 3);
        return slash >= 0 ? url.substring(slash) : "/";
    }

    private static void parseCbSection(JsonObject root, String key, IntegrationInfo info) {
        JsonObject section = (JsonObject) root.get(key);
        if (section == null) {
            return;
        }
        JsonArray breakers = (JsonArray) section.get("circuitBreakers");
        if (breakers == null) {
            return;
        }
        String component = switch (key) {
            case "resilience4j" -> "resilience4j";
            case "fault-tolerance" -> "fault-tolerance";
            default -> "core";
        };
        for (Object b : breakers) {
            JsonObject bj = (JsonObject) b;
            CircuitBreakerInfo cb = new CircuitBreakerInfo();
            cb.component = component;
            cb.routeId = bj.getString("routeId");
            cb.id = bj.getString("id");
            cb.state = bj.getString("state");
            cb.bufferedCalls = bj.getIntegerOrDefault("bufferedCalls", 0);
            cb.successfulCalls = TuiHelper.objToLong(bj.get("successfulCalls"));
            cb.failedCalls = TuiHelper.objToLong(bj.get("failedCalls"));
            cb.notPermittedCalls = TuiHelper.objToLong(bj.get("notPermittedCalls"));
            cb.fallbackCalls = TuiHelper.objToLong(bj.get("fallbackCalls"));
            cb.timedOutCalls = TuiHelper.objToLong(bj.get("timedOutCalls"));
            cb.bulkheadRejectedCalls = TuiHelper.objToLong(bj.get("bulkheadRejectedCalls"));
            Object fr = bj.get("failureRate");
            cb.failureRate = fr instanceof Number n ? n.doubleValue() : -1;
            if (bj.get("configuration") instanceof JsonObject conf) {
                cb.configuration = new LinkedHashMap<>(conf);
            }
            info.circuitBreakers.add(cb);
        }
    }

    private static void parseKafkaSection(JsonObject root, IntegrationInfo info) {
        JsonObject kafkaObj = (JsonObject) root.get("kafka");
        if (kafkaObj == null) {
            return;
        }
        JsonArray consumers = (JsonArray) kafkaObj.get("kafkaConsumers");
        if (consumers == null) {
            return;
        }
        for (Object c : consumers) {
            JsonObject cj = (JsonObject) c;
            String routeId = cj.getString("routeId");
            String uri = masked(cj, "uri");
            JsonArray workers = (JsonArray) cj.get("workers");
            if (workers != null) {
                for (Object w : workers) {
                    JsonObject wo = (JsonObject) w;
                    KafkaConsumerInfo ki = new KafkaConsumerInfo();
                    ki.routeId = routeId;
                    ki.uri = uri;
                    ki.threadId = wo.getString("threadId");
                    ki.state = wo.getString("state");
                    ki.lastError = wo.getString("lastError");
                    ki.groupId = wo.getString("groupId");
                    ki.groupInstanceId = wo.getString("groupInstanceId");
                    ki.memberId = wo.getString("memberId");
                    ki.generationId = wo.getIntegerOrDefault("generationId", 0);
                    ki.lastTopic = wo.getString("lastTopic");
                    ki.lastPartition = wo.getIntegerOrDefault("lastPartition", 0);
                    ki.lastOffset = wo.getLongOrDefault("lastOffset", 0);
                    info.kafkaConsumers.add(ki);
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void parseMicrometerMeters(
            JsonObject micrometerObj, String section, String type, IntegrationInfo info) {
        JsonArray arr = (JsonArray) micrometerObj.get(section);
        if (arr == null) {
            return;
        }
        for (Object o : arr) {
            JsonObject jo = (JsonObject) o;
            MicrometerMeterInfo m = new MicrometerMeterInfo();
            m.type = type;
            m.name = jo.getString("name");
            m.description = jo.getString("description");
            JsonArray tagsArr = (JsonArray) jo.get("tags");
            if (tagsArr != null) {
                for (Object t : tagsArr) {
                    JsonObject tj = (JsonObject) t;
                    m.tags.add(new String[] { tj.getString("key"), tj.getString("value") });
                }
            }
            switch (type) {
                case "counter":
                    m.count = TuiHelper.objToLong(jo.get("count"));
                    break;
                case "gauge":
                    Object v = jo.get("value");
                    m.value = v instanceof Number n ? n.doubleValue() : null;
                    break;
                case "timer":
                    m.count = TuiHelper.objToLong(jo.get("count"));
                    m.mean = TuiHelper.objToLong(jo.get("mean"));
                    m.max = TuiHelper.objToLong(jo.get("max"));
                    m.total = TuiHelper.objToLong(jo.get("total"));
                    break;
                case "longTaskTimer":
                    Object at = jo.get("activeTasks");
                    m.activeTasks = at instanceof Number n ? n.intValue() : null;
                    m.mean = TuiHelper.objToLong(jo.get("mean"));
                    m.max = TuiHelper.objToLong(jo.get("max"));
                    m.total = TuiHelper.objToLong(jo.get("duration"));
                    break;
                case "distribution":
                    m.count = TuiHelper.objToLong(jo.get("count"));
                    Object dm = jo.get("mean");
                    m.meanDouble = dm instanceof Number n ? n.doubleValue() : null;
                    Object dx = jo.get("max");
                    m.maxDouble = dx instanceof Number n ? n.doubleValue() : null;
                    Object dt = jo.get("totalAmount");
                    m.totalDouble = dt instanceof Number n ? n.doubleValue() : null;
                    break;
                default:
                    break;
            }
            info.meters.add(m);
        }
    }

    static long extractSince(ProcessHandle ph) {
        return ph.info().startInstant().map(Instant::toEpochMilli).orElse(0L);
    }

    @SuppressWarnings("unchecked")
    static List<ErrorInfo> parseErrors(JsonObject root) {
        JsonArray errorList = (JsonArray) root.get("errors");
        if (errorList == null) {
            return List.of();
        }
        List<ErrorInfo> parsed = new ArrayList<>();
        for (Object e : errorList) {
            JsonObject ej = (JsonObject) e;
            ErrorInfo ei = new ErrorInfo();
            ei.routeId = ej.getString("routeId");
            ei.nodeId = ej.getString("nodeId");
            ei.exchangeId = ej.getString("exchangeId");
            ei.handled = Boolean.TRUE.equals(ej.get("handled"));
            Long rc = ej.getLong("repeatCount");
            ei.repeatCount = rc != null ? rc : 1;
            Long rf = ej.getLong("repeatFirstTimestamp");
            if (rf != null) {
                ei.repeatFirstTimestamp = rf;
            }
            Long ts = ej.getLong("timestamp");
            if (ts != null) {
                ei.timestamp = ts;
            }
            ei.location = ej.getString("location");
            ei.threadName = ej.getString("threadName");
            Long elapsed = ej.getLong("elapsed");
            if (elapsed != null) {
                ei.elapsed = elapsed;
            }
            ei.endpointUri = masked(ej, "endpointUri");
            ei.fromEndpointUri = masked(ej, "fromEndpointUri");
            JsonObject ex = (JsonObject) ej.get("exception");
            if (ex != null) {
                ei.exceptionType = ex.getString("type");
                ei.exceptionMessage = ex.getString("message");
                ei.stackTrace = ex.getString("stackTrace");
            }
            Object mhObj = ej.get("messageHistory");
            if (mhObj instanceof JsonArray mhArr) {
                ei.messageHistory = new String[mhArr.size()];
                for (int i = 0; i < mhArr.size(); i++) {
                    ei.messageHistory[i] = mhArr.get(i).toString();
                }
            }
            JsonObject msg = (JsonObject) ej.get("message");
            if (msg != null) {
                Object bodyObj = msg.get("body");
                if (bodyObj instanceof JsonObject bodyJson) {
                    ei.body = bodyText(bodyJson.get("value"));
                    ei.bodyJson = bodyJson(bodyJson);
                    ei.bodyType = TuiHelper.shortTypeName(bodyJson.getString("type"));
                    if (bodyJson.get("size") instanceof Number n) {
                        ei.bodySize = n.longValue();
                    }
                } else if (bodyObj != null) {
                    ei.body = bodyObj.toString();
                }
                JsonArray hdrs = msg.getCollection("headers");
                if (hdrs != null) {
                    parseKvArray(hdrs, ei.headers, ei.headerTypes);
                }
            }
            JsonArray props = ej.getCollection("exchangeProperties");
            if (props != null) {
                parseKvArray(props, ei.properties, ei.propertyTypes);
            }
            JsonArray vars = ej.getCollection("exchangeVariables");
            if (vars != null) {
                parseKvArray(vars, ei.variables, ei.variableTypes);
            }
            parsed.add(ei);
        }
        return parsed;
    }

    static String stringValue(Object obj) {
        return obj != null ? obj.toString() : null;
    }

    static String objToString(Object o) {
        return o != null ? o.toString() : "";
    }

    static long objToLong(Object o) {
        return TuiHelper.objToLong(o);
    }

    /** The strings of a JSON array, or an empty list. */
    static List<String> stringList(Object o) {
        if (!(o instanceof List<?> list) || list.isEmpty()) {
            return List.of();
        }
        List<String> answer = new ArrayList<>(list.size());
        for (Object item : list) {
            answer.add(String.valueOf(item));
        }
        return answer;
    }

    private static void parseVaultSecrets(
            JsonObject vaults, String key, String vaultName, IntegrationInfo info, boolean hasRegion) {
        JsonObject vo = (JsonObject) vaults.get(key);
        if (vo == null) {
            return;
        }
        long lastCheck = vo.getLongOrDefault("lastCheckTimestamp", 0);
        long lastReload = vo.getLongOrDefault("lastReloadTimestamp", 0);
        String region = hasRegion ? vo.getString("region") : null;
        JsonArray arr = (JsonArray) vo.get("secrets");
        if (arr != null) {
            for (int i = 0; i < arr.size(); i++) {
                JsonObject jo = (JsonObject) arr.get(i);
                VaultSecretInfo vi = new VaultSecretInfo();
                vi.vault = vaultName;
                vi.region = region;
                vi.secret = jo.getString("name");
                vi.timestamp = jo.getLongOrDefault("timestamp", 0);
                vi.lastCheck = lastCheck;
                vi.lastReload = lastReload;
                info.vaultSecrets.add(vi);
            }
        }
    }

    private static void parseVaultConfigmaps(JsonObject vaults, IntegrationInfo info) {
        JsonObject vo = (JsonObject) vaults.get("kubernetes-configmaps");
        if (vo == null) {
            return;
        }
        long lastCheck = vo.getLongOrDefault("startCheckTimestamp", 0);
        long lastReload = vo.getLongOrDefault("lastReloadTimestamp", 0);
        JsonArray arr = (JsonArray) vo.get("configmaps");
        if (arr != null) {
            for (int i = 0; i < arr.size(); i++) {
                JsonObject jo = (JsonObject) arr.get(i);
                VaultSecretInfo vi = new VaultSecretInfo();
                vi.vault = "Kubernetes-cm";
                vi.secret = jo.getString("name");
                vi.timestamp = jo.getLongOrDefault("timestamp", 0);
                vi.lastCheck = lastCheck;
                vi.lastReload = lastReload;
                info.vaultSecrets.add(vi);
            }
        }
    }

    private static void parseVaultHashicorp(JsonObject vaults, IntegrationInfo info) {
        JsonObject vo = (JsonObject) vaults.get("hashicorp-secrets");
        if (vo == null) {
            return;
        }
        VaultSecretInfo vi = new VaultSecretInfo();
        vi.vault = "Hashicorp";
        vi.lastCheck = vo.getLongOrDefault("startCheckTimestamp", 0);
        vi.lastReload = vo.getLongOrDefault("lastReloadTimestamp", 0);
        info.vaultSecrets.add(vi);
    }

    private static void parseEventArray(JsonObject eventsObj, String arrayKey, String category, IntegrationInfo info) {
        JsonArray arr = (JsonArray) eventsObj.get(arrayKey);
        if (arr != null) {
            for (Object e : arr) {
                JsonObject ej = (JsonObject) e;
                EventInfo ei = new EventInfo();
                ei.type = ej.getString("type");
                ei.category = category;
                ei.timestamp = ej.getLongOrDefault("timestamp", 0);
                ei.exchangeId = ej.getString("exchangeId");
                ei.message = ej.getString("message");
                info.events.add(ei);
            }
        }
    }
}
