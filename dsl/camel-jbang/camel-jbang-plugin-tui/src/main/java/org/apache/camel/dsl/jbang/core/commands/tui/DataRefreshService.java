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

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Collectors;

import dev.tamboui.tui.TuiRunner;
import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.dsl.jbang.core.common.genai.SpanEntry;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * Manages all data refresh logic for the TUI monitor: integration scanning, infra services, traces, spans, errors, and
 * history data.
 * <p>
 * Extracted from {@link CamelMonitor} to reduce class size and isolate data-loading concerns from event handling and
 * rendering.
 */
class DataRefreshService {

    private static final long VANISH_DURATION_MS = 6000;
    private static final long LIVENESS_CHECK_INTERVAL_MS = 30_000;
    // the trace steps kept, of all exchanges together (the Inspect tab's Traces view groups them by exchange)
    static final int MAX_TRACES = 200;

    /**
     * Callback interface for operations that remain in {@link CamelMonitor} (UI state queries needed during refresh).
     */
    interface RefreshContext {
        int selectedTab();

        boolean isSwitchPopupVisible();

        String getPendingAutoSelect();

        void clearPendingAutoSelect();

        void onInfraAutoSelected(int tableIndex, String pid);

        boolean isInfraSelected();
    }

    // State
    private final AtomicReference<List<IntegrationInfo>> data = new AtomicReference<>(Collections.emptyList());
    private final AtomicReference<List<InfraInfo>> infraData = new AtomicReference<>(Collections.emptyList());
    private final Map<String, VanishingInfo> vanishing = new ConcurrentHashMap<>();
    private final Map<String, VanishingInfraInfo> vanishingInfra = new ConcurrentHashMap<>();

    // Sparkline/chart history for all metric families
    private final MetricsCollector metrics = new MetricsCollector();
    private final RateEstimator rates = new RateEstimator();
    // the WARN and ERROR lines of the logs per second, for the Timeline
    private final TimelineLog timelineLog = new TimelineLog();

    // Cached PID list -- full process scan throttled to every 2 seconds (1 second in burst mode)
    private volatile List<Long> cachedPids = Collections.emptyList();
    private volatile long lastFullScanTime;
    // counts the scans of every integration whose data has been published, so a reader can wait for the next one
    private final AtomicLong fullScansDone = new AtomicLong();
    private volatile long lastLivenessCheckTime;
    private volatile long forceFullScanUntil;
    private volatile long burstModeUntil;
    final Set<String> stoppingPids = ConcurrentHashMap.newKeySet();

    // Trace/history data -- shared between CamelMonitor and tabs
    private final AtomicReference<List<TraceEntry>> traces = new AtomicReference<>(Collections.emptyList());
    private final Map<String, Long> traceFilePositions = new ConcurrentHashMap<>();
    // OTel span data -- shared between CamelMonitor and SpansTab
    private final AtomicReference<List<SpanEntry>> otelSpans = new AtomicReference<>(List.of());
    private final AtomicReference<GenAiConsoleUsage> genAiUsage = new AtomicReference<>(GenAiConsoleUsage.NONE);
    private static final long GENAI_REFRESH_MS = 2000;
    private volatile long lastGenAiRefresh;

    private final Map<String, Integer> lastReloadCount = new ConcurrentHashMap<>();
    private volatile String reloadNotification;

    private volatile long lastRefresh;
    private final AtomicBoolean refreshInProgress = new AtomicBoolean(false);

    private MonitorContext ctx;
    private final String name;
    private final RefreshContext refreshCtx;
    private final Function<String, Path> statusFileResolver;
    private final Function<String, Path> errorFileResolver;

    DataRefreshService(
                       String name,
                       RefreshContext refreshCtx,
                       Function<String, Path> statusFileResolver,
                       Function<String, Path> errorFileResolver) {
        this.name = name;
        this.refreshCtx = refreshCtx;
        this.statusFileResolver = statusFileResolver;
        this.errorFileResolver = errorFileResolver;
    }

    /**
     * Set the monitor context. Called after construction to break the circular dependency between DataRefreshService
     * (owns the AtomicReferences) and MonitorContext (needs those references).
     */
    void setContext(MonitorContext ctx) {
        this.ctx = ctx;
    }

    // ---- Public accessors ----

    AtomicReference<List<IntegrationInfo>> data() {
        return data;
    }

    AtomicReference<List<InfraInfo>> infraData() {
        return infraData;
    }

    AtomicReference<List<TraceEntry>> traces() {
        return traces;
    }

    Map<String, Long> traceFilePositions() {
        return traceFilePositions;
    }

    AtomicReference<List<SpanEntry>> otelSpans() {
        return otelSpans;
    }

    /** The GenAI calls of the selected integration, for the AI usage view. */
    AtomicReference<GenAiConsoleUsage> genAiUsage() {
        return genAiUsage;
    }

    MetricsCollector metrics() {
        return metrics;
    }

    Set<String> stoppingPids() {
        return stoppingPids;
    }

    /** When the last refresh started, a {@link MonotonicClock} time. */
    long lastRefresh() {
        return lastRefresh;
    }

    // ---- Burst mode ----

    void enableBurstMode() {
        burstModeUntil = MonotonicClock.millis() + 20_000;
    }

    void forceFullScan() {
        forceFullScanUntil = MonotonicClock.millis() + 20_000;
    }

    /** How many scans of every integration have published their data. */
    long fullScansDone() {
        return fullScansDone.get();
    }

    boolean isBurstMode() {
        return MonotonicClock.millis() < burstModeUntil;
    }

    // ---- Refresh orchestration ----

    /**
     * Trigger an asynchronous data refresh. If a refresh is already in progress, the call is a no-op. Falls back to
     * synchronous refresh when no TUI runner is available.
     *
     * @param runner               the TUI runner for scheduling background work
     * @param logRefresher         callback to refresh log data (stays on CamelMonitor)
     * @param conditionalRefresher callback to refresh tab-conditional data (stays on CamelMonitor)
     */
    void refresh(TuiRunner runner, Runnable logRefresher, Runnable conditionalRefresher) {
        if (runner == null) {
            refreshSync(logRefresher, conditionalRefresher);
            return;
        }
        if (!refreshInProgress.compareAndSet(false, true)) {
            return;
        }
        lastRefresh = MonotonicClock.millis();
        ctx.backgroundExecutor.execute(() -> {
            try {
                refreshSync(logRefresher, conditionalRefresher);
            } finally {
                refreshInProgress.set(false);
            }
        });
    }

    /**
     * Perform a synchronous data refresh cycle: log data, integration scan, auto-select, and conditional tab data.
     */
    void refreshSync(Runnable logRefresher, Runnable conditionalRefresher) {
        lastRefresh = MonotonicClock.millis();
        try {
            logRefresher.run();
            boolean fullScan = scanIntegrations();
            List<IntegrationInfo> infos = data.get();
            handleAutoSelect(infos, fullScan);
            conditionalRefresher.run();
        } catch (Exception e) {
            // ignore refresh errors
        } finally {
            freshData.set(true);
        }
    }

    // ---- PID helpers ----

    List<Long> selectedPidAsList() {
        if (ctx.selectedPid == null) {
            return Collections.emptyList();
        }
        try {
            return List.of(Long.parseLong(ctx.selectedPid));
        } catch (NumberFormatException e) {
            return Collections.emptyList();
        }
    }

    // ---- Integration scanning ----

    private static final long MEMBERSHIP_CHECK_MS = 1000;
    private long lastMembershipCheck;
    private Set<Long> lastCandidates = Set.of();

    /**
     * Whether an integration started or stopped since the last look: a status file appeared or went away in the camel
     * directory, or an integration that was found has died. Checked about once a second.
     */
    boolean membershipChanged(long now) {
        if (now - lastMembershipCheck < MEMBERSHIP_CHECK_MS) {
            return false;
        }
        lastMembershipCheck = now;
        Set<Long> candidates = new HashSet<>(TuiHelper.findCandidatePids());
        boolean changed = !candidates.equals(lastCandidates);
        lastCandidates = candidates;
        if (changed) {
            return true;
        }
        for (Long pid : cachedPids) {
            if (!ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)) {
                return true;
            }
        }
        return false;
    }

    void setCachedPidsForTesting(List<Long> pids) {
        cachedPids = pids;
    }

    /** Whether a refresh brought new data since the last time it was asked: the screen then redraws at once. */
    boolean takeFreshData() {
        return freshData.getAndSet(false);
    }

    private final AtomicBoolean freshData = new AtomicBoolean();

    private boolean scanIntegrations() {
        List<IntegrationInfo> infos = new ArrayList<>();
        long now = MonotonicClock.millis();
        boolean wantFullScan = refreshCtx.selectedTab() == TabRegistry.TAB_OVERVIEW || refreshCtx.isSwitchPopupVisible()
                || cachedPids.isEmpty()
                || forceFullScanUntil > now;
        long scanInterval = isBurstMode() ? 1000 : 2000;
        // on the other tabs an integration that starts or stops is noticed too: from the status files of the
        // integrations, a directory listing, not the parsing of every status
        boolean fullScan = (wantFullScan && (now - lastFullScanTime >= scanInterval)) || membershipChanged(now);
        List<Long> pids;
        if (fullScan) {
            pids = findPids(name);
            cachedPids = pids;
            lastFullScanTime = now;
        } else {
            pids = cachedPids;
        }

        List<Long> refreshPids;
        boolean overviewTab = refreshCtx.selectedTab() == TabRegistry.TAB_OVERVIEW;
        if (!fullScan && ctx.selectedPid != null && !overviewTab) {
            try {
                refreshPids = List.of(Long.parseLong(ctx.selectedPid));
            } catch (NumberFormatException e) {
                refreshPids = pids;
            }
        } else {
            refreshPids = pids;
        }
        Map<String, IntegrationInfo> previousByPid = data.get().stream()
                .collect(Collectors.toMap(i -> i.pid, i -> i, (a, b) -> a));
        for (Long pid : refreshPids) {
            JsonObject root = loadStatus(pid);
            if (root != null) {
                ProcessHandle ph = ProcessHandle.of(pid).orElse(null);
                if (ph == null) {
                    continue;
                }
                IntegrationInfo info = StatusParser.parseIntegration(ph, root);
                if (info != null) {
                    info.statusWrittenAt = writtenAt(pid);
                }
                if (info != null && ctx != null) {
                    // the data type each Kamelet a step calls turns the body into (CAMEL-27475)
                    KameletInputs.attach(info);
                    ctx.chaosMarks.record(info);
                    ctx.timeline.record(info, info.statusWrittenAt);
                    mergeTimelineFile(pid);
                    timelineLog.read(info.pid, logFile(info), ctx.timeline);
                }
                if (info != null) {
                    IntegrationInfo prev = previousByPid.get(info.pid);
                    if (prev != null) {
                        info.errors = prev.errors;
                    }
                    StatusAge.observeCpu(info, prev, ph, now);
                    rates.fill(info, now);
                    infos.add(info);
                    recordHistories(info);
                    metrics.updateLoadMetrics(ph, info);
                    detectReload(info);
                }
            }
        }
        if (ctx != null) {
            Set<String> live = pids.stream().map(String::valueOf).collect(Collectors.toSet());
            ctx.chaosMarks.retain(live);
            ctx.timeline.retain(live);
            timelineLog.retain(live);
        }
        if (!fullScan && ctx.selectedPid != null && !overviewTab) {
            boolean checkLiveness = now - lastLivenessCheckTime >= LIVENESS_CHECK_INTERVAL_MS;
            if (checkLiveness) {
                lastLivenessCheckTime = now;
            }
            Set<String> refreshedPids = infos.stream().map(i -> i.pid).collect(Collectors.toSet());
            List<IntegrationInfo> previous = data.get();
            for (IntegrationInfo prev : previous) {
                if (prev.phantom) {
                    continue;
                }
                if (!prev.vanishing && !refreshedPids.contains(prev.pid)) {
                    if (checkLiveness) {
                        try {
                            long pid = Long.parseLong(prev.pid);
                            if (!ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)) {
                                continue;
                            }
                        } catch (NumberFormatException e) {
                            // keep it
                        }
                    }
                    infos.add(prev);
                }
            }
        }

        handleVanishing(infos, now);
        mergePhantoms(infos);
        rates.retain(infos.stream().map(i -> i.pid).collect(Collectors.toSet()));
        data.set(infos);
        if (fullScan) {
            fullScansDone.incrementAndGet();
        }
        return fullScan;
    }

    private void handleVanishing(List<IntegrationInfo> infos, long now) {
        Set<String> livePids = infos.stream().map(i -> i.pid).collect(Collectors.toSet());
        List<IntegrationInfo> previous = data.get();
        for (IntegrationInfo prev : previous) {
            if (prev.phantom) {
                continue;
            }
            if (!prev.vanishing && !livePids.contains(prev.pid) && !vanishing.containsKey(prev.pid)) {
                boolean wasExplicitStop = stoppingPids.remove(prev.pid);
                if (wasExplicitStop) {
                    metrics.removeVanished(prev.pid);
                    if (ctx != null) {
                        ctx.healthHistory.remove(prev.pid);
                    }
                } else {
                    vanishing.put(prev.pid, new VanishingInfo(prev, MonotonicClock.millis()));
                }
            }
        }

        Iterator<Map.Entry<String, VanishingInfo>> it = vanishing.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, VanishingInfo> entry = it.next();
            if (now - entry.getValue().startTime > VANISH_DURATION_MS) {
                it.remove();
                metrics.removeVanished(entry.getKey());
            } else if (!livePids.contains(entry.getKey())) {
                IntegrationInfo ghost = entry.getValue().info;
                ghost.vanishing = true;
                ghost.vanishStart = entry.getValue().startTime;
                infos.add(ghost);
            } else {
                it.remove();
            }
        }
    }

    /**
     * An opened project shows as Stopped until it runs; then its running app stands in for it (under the name the app
     * gives itself), and when the run ends the project is back as Stopped, still selected.
     */
    static void mergePhantoms(List<IntegrationInfo> infos, List<IntegrationInfo> phantoms, MonitorContext ctx) {
        // a run that is just ending (vanishing) still stands in for its project, so it is not shown twice
        Map<String, IntegrationInfo> liveDirs = infos.stream()
                .filter(i -> !i.phantom && i.directory != null)
                .collect(Collectors.toMap(i -> i.directory, i -> i, (a, b) -> a.vanishing ? b : a));
        for (IntegrationInfo phantom : phantoms) {
            IntegrationInfo live = phantom.sourceDir != null ? liveDirs.get(phantom.sourceDir) : null;
            if (live == null) {
                live = launchedApp(phantom, infos);
            }
            if (live != null) {
                if (phantom.pid.equals(ctx.selectedPid) && !live.vanishing) {
                    ctx.selectedPid = live.pid;
                }
                phantom.linkedPid = live.pid;
                phantom.startingSince = 0;
                live.openedAs = phantom.name;
            } else {
                if (phantom.linkedPid != null
                        && (ctx.selectedPid == null || ctx.selectedPid.equals(phantom.linkedPid))) {
                    // the run of the selected project ended: select the project again
                    ctx.selectedPid = phantom.pid;
                }
                phantom.linkedPid = null;
                if (phantom.startingSince > 0 && phantom.launchedProcess != null && !phantom.launchedProcess.isAlive()) {
                    // its run ended before its app showed up: the project is Stopped, not Starting for minutes
                    phantom.startingSince = 0;
                }
                infos.add(phantom);
            }
        }
    }

    /**
     * The app F10 launched for the project: the launched process or a descendant of it. A folder of route files runs
     * from the working directory of the monitor, or from a copy in .camel-jbang-run when a runtime is chosen, so its
     * app does not report the project folder as its directory (CAMEL-25417).
     */
    static IntegrationInfo launchedApp(IntegrationInfo phantom, List<IntegrationInfo> infos) {
        ProcessHandle launched = phantom.launchedProcess;
        if (launched == null) {
            return null;
        }
        java.util.Set<String> pids = new java.util.HashSet<>();
        pids.add(Long.toString(launched.pid()));
        launched.descendants().forEach(p -> pids.add(Long.toString(p.pid())));
        for (IntegrationInfo info : infos) {
            if (!info.phantom && info.pid != null && pids.contains(info.pid)) {
                return info;
            }
        }
        return null;
    }

    /**
     * Whether the integration is the one launched: an example is launched by its catalog name
     * (fail-well/circuit-breaker) and names itself without the category (circuit-breaker).
     */
    static boolean isLaunched(String launched, String name) {
        return name != null
                && (name.equalsIgnoreCase(launched) || name.equalsIgnoreCase(TuiHelper.stripCategory(launched)));
    }

    private void mergePhantoms(List<IntegrationInfo> infos) {
        mergePhantoms(infos, ctx.phantomIntegrations, ctx);
    }

    private void handleAutoSelect(List<IntegrationInfo> infos, boolean fullScan) {
        if (ctx.selectedPid != null && !refreshCtx.isInfraSelected()) {
            boolean stillAlive = infos.stream()
                    .anyMatch(i -> ctx.selectedPid.equals(i.pid) && !i.vanishing);
            if (!stillAlive) {
                infos.stream()
                        .filter(i -> ctx.selectedPid.equals(i.pid))
                        .findFirst().ifPresent(gone -> ctx.lastSelectedName = gone.name);
                ctx.selectedPid = null;
            }
        }

        String autoSelect = refreshCtx.getPendingAutoSelect();
        if (autoSelect != null) {
            for (IntegrationInfo info : infos) {
                if (!info.vanishing && isLaunched(autoSelect, info.name)) {
                    ctx.selectedPid = info.pid;
                    ctx.lastSelectedName = null;
                    refreshCtx.clearPendingAutoSelect();
                    break;
                }
            }
        }

        if (ctx.selectedPid == null && ctx.lastSelectedName != null && !refreshCtx.isInfraSelected()) {
            for (IntegrationInfo info : infos) {
                if (!info.vanishing && ctx.lastSelectedName.equalsIgnoreCase(info.name)) {
                    ctx.selectedPid = info.pid;
                    ctx.lastSelectedName = null;
                    break;
                }
            }
        }

        if (fullScan) {
            refreshInfraData();
        }

        if (ctx.selectedPid == null && !infraData.get().isEmpty()
                && infos.stream().allMatch(i -> i.vanishing)) {
            List<InfraInfo> infras = infraData.get();
            if (!infras.isEmpty()) {
                int firstInfraIndex = infos.size() + 1;
                refreshCtx.onInfraAutoSelected(firstInfraIndex, infras.get(0).pid);
            }
        }
    }

    // ---- Infra data ----

    private void refreshInfraData() {
        List<InfraInfo> infraInfos = new ArrayList<>();
        try {
            Path camelDir = CommandLineHelper.getCamelDir();
            if (Files.isDirectory(camelDir)) {
                try (var files = Files.list(camelDir)) {
                    List<Path> jsonFiles = files
                            .filter(p -> {
                                String n = p.getFileName().toString();
                                return n.startsWith("infra-") && n.endsWith(".json");
                            })
                            .toList();
                    for (Path jsonFile : jsonFiles) {
                        String fn = jsonFile.getFileName().toString();
                        // Format: infra-{alias}-{pid}.json
                        String withoutExt = fn.substring(0, fn.lastIndexOf('.'));
                        int lastDash = withoutExt.lastIndexOf('-');
                        if (lastDash <= 6) {
                            continue;
                        }
                        String alias = withoutExt.substring(6, lastDash);
                        String pidStr = withoutExt.substring(lastDash + 1);
                        long pid;
                        try {
                            pid = Long.parseLong(pidStr);
                        } catch (NumberFormatException e) {
                            continue;
                        }
                        boolean alive = ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
                        if (!alive) {
                            Files.deleteIfExists(jsonFile);
                            Path logFile = jsonFile.resolveSibling(
                                    fn.substring(0, fn.lastIndexOf('.')) + ".log");
                            Files.deleteIfExists(logFile);
                            continue;
                        }

                        InfraInfo info = new InfraInfo();
                        info.pid = pidStr;
                        info.alias = alias;
                        info.alive = alive;
                        try {
                            String json = Files.readString(jsonFile);
                            Object parsed = Jsoner.deserialize(json);
                            if (parsed instanceof Map<?, ?> map) {
                                for (Map.Entry<?, ?> e : map.entrySet()) {
                                    info.properties.put(String.valueOf(e.getKey()), e.getValue());
                                }
                            }
                        } catch (Exception e) {
                            // ignore parse errors
                        }
                        info.serviceVersion = StatusParser.objToString(info.properties.get("serviceVersion"));
                        info.description = StatusParser.objToString(info.properties.get("description"));
                        infraInfos.add(info);
                    }
                }
            }
        } catch (IOException e) {
            // ignore
        }

        // Handle vanishing infra services
        Set<String> liveInfraPids = infraInfos.stream().map(i -> i.pid).collect(Collectors.toSet());
        List<InfraInfo> previousInfra = infraData.get();
        for (InfraInfo prev : previousInfra) {
            if (!prev.vanishing && !liveInfraPids.contains(prev.pid) && !vanishingInfra.containsKey(prev.pid)) {
                vanishingInfra.put(prev.pid, new VanishingInfraInfo(prev, MonotonicClock.millis()));
            }
        }
        long now = MonotonicClock.millis();
        Iterator<Map.Entry<String, VanishingInfraInfo>> infraIt = vanishingInfra.entrySet().iterator();
        while (infraIt.hasNext()) {
            Map.Entry<String, VanishingInfraInfo> entry = infraIt.next();
            if (now - entry.getValue().startTime > VANISH_DURATION_MS) {
                infraIt.remove();
            } else if (!liveInfraPids.contains(entry.getKey())) {
                InfraInfo ghost = entry.getValue().info;
                ghost.vanishing = true;
                ghost.vanishStart = entry.getValue().startTime;
                infraInfos.add(ghost);
            } else {
                infraIt.remove();
            }
        }

        infraInfos.sort((a, b) -> a.alias.compareToIgnoreCase(b.alias));
        infraData.set(infraInfos);
    }

    // ---- Trace data ----

    void refreshTraceData(List<Long> pids) {
        List<TraceEntry> allTraces = new ArrayList<>(traces.get());

        for (Long pid : pids) {
            readTraceFile(Long.toString(pid), allTraces);
        }

        // Sort by timestamp
        allTraces.sort((a, b) -> {
            if (a.timestamp == null && b.timestamp == null) {
                return 0;
            }
            if (a.timestamp == null) {
                return -1;
            }
            if (b.timestamp == null) {
                return 1;
            }
            return a.timestamp.compareTo(b.timestamp);
        });

        // Keep only last MAX_TRACES
        if (allTraces.size() > MAX_TRACES) {
            allTraces = new ArrayList<>(allTraces.subList(allTraces.size() - MAX_TRACES, allTraces.size()));
        }

        traces.set(allTraces);
    }

    /**
     * Where to read a file that grows on from: the position read up to, or the start when the file is smaller than
     * that, as the integration started a new trace file when it was full (CAMEL-26929).
     */
    static long readFrom(long lastPos, long length) {
        return length < lastPos ? 0 : lastPos;
    }

    private void readTraceFile(String pid, List<TraceEntry> allTraces) {
        Path traceFile = CommandLineHelper.getCamelDir().resolve(pid + "-trace.json");
        if (!Files.exists(traceFile)) {
            return;
        }

        long lastPos = traceFilePositions.getOrDefault(pid, 0L);

        try (RandomAccessFile raf = new RandomAccessFile(traceFile.toFile(), "r")) {
            long length = raf.length();
            lastPos = readFrom(lastPos, length);
            if (length <= lastPos) {
                return; // no new data
            }

            raf.seek(lastPos);

            // Read remaining bytes
            byte[] remaining = new byte[(int) (length - lastPos)];
            raf.readFully(remaining);
            String content = new String(remaining, StandardCharsets.UTF_8);

            traceFilePositions.put(pid, length);

            // Each line is a JSON object: {"enabled":true,"traces":[...]}
            String[] lines = content.split("\n");
            for (String line : lines) {
                line = line.trim();
                if (line.isEmpty()) {
                    continue;
                }
                try {
                    JsonObject json = (JsonObject) Jsoner.deserialize(line);
                    if (json == null) {
                        continue;
                    }
                    Object tracesArray = json.get("traces");
                    if (tracesArray instanceof List<?> traceList) {
                        for (Object traceObj : traceList) {
                            if (traceObj instanceof JsonObject traceJson) {
                                TraceEntry entry = StatusParser.parseTraceEntry(traceJson, pid);
                                if (entry != null) {
                                    allTraces.add(entry);
                                }
                            }
                        }
                    } else {
                        // Fallback: try parsing the line itself as a trace entry
                        TraceEntry entry = StatusParser.parseTraceEntry(json, pid);
                        if (entry != null) {
                            allTraces.add(entry);
                        }
                    }
                } catch (Exception e) {
                    // skip malformed lines
                }
            }
        } catch (IOException e) {
            // ignore
        }
    }

    // ---- Span data ----

    void refreshSpanData() {
        String pid = ctx.selectedPid;
        if (pid == null) {
            return;
        }
        try {
            JsonObject action = new JsonObject();
            action.put("action", "span");
            action.put("dump", "true");
            action.put("limit", "500");

            JsonObject response = ctx.executeAction(pid, action, 3000);
            if (response != null) {
                Boolean enabled = response.getBoolean("enabled");
                if (enabled != null && enabled) {
                    JsonArray arr = response.getCollection("spans");
                    if (arr != null) {
                        List<SpanEntry> entries = new ArrayList<>();
                        for (Object o : arr) {
                            JsonObject spanObj = (JsonObject) o;
                            entries.add(SpanEntry.fromJson(spanObj));
                        }
                        otelSpans.set(entries);
                    }
                }
            }
        } catch (Exception e) {
            // ignore
        }
    }

    // ---- GenAI data ----

    /**
     * The GenAI calls of the selected integration, from the genai dev console of camel-ai-observability: when asked
     * {@code now}, else at most every {@value #GENAI_REFRESH_MS} millis.
     */
    void refreshGenAiData(boolean now) {
        String pid = ctx.selectedPid;
        long time = System.currentTimeMillis();
        if (pid == null || !now && time - lastGenAiRefresh < GENAI_REFRESH_MS) {
            return;
        }
        lastGenAiRefresh = time;
        try {
            JsonObject action = new JsonObject();
            action.put("action", "genai");
            action.put("limit", String.valueOf(GenAiConsoleUsage.LIMIT));
            genAiUsage.set(GenAiConsoleUsage.from(ctx.executeAction(pid, action, 3000)));
        } catch (Exception e) {
            // ignore
        }
    }

    // ---- Error data ----

    void refreshErrorData(List<Long> pids) {
        for (Long pid : pids) {
            IntegrationInfo sel = ctx.data.get().stream()
                    .filter(i -> String.valueOf(pid).equals(i.pid) && !i.vanishing)
                    .findFirst().orElse(null);
            if (sel == null) {
                continue;
            }
            try {
                JsonObject root = loadErrorFile(pid);
                if (root != null) {
                    List<ErrorInfo> parsed = StatusParser.parseErrors(root);
                    sel.errors = List.copyOf(parsed);
                }
            } catch (Exception e) {
                // ignore
            }
        }
    }

    // ---- History data ----

    /**
     * Load history data for the given PIDs and return the parsed entries. The caller is responsible for storing the
     * entries (e.g. on HistoryTab).
     */
    List<HistoryEntry> loadHistoryData(List<Long> pids) {
        List<HistoryEntry> allEntries = new ArrayList<>();
        for (Long pid : pids) {
            Path historyFile = CommandLineHelper.getCamelDir().resolve(pid + "-history.json");
            if (!Files.exists(historyFile)) {
                continue;
            }
            try {
                String content = Files.readString(historyFile);
                if (content == null || content.isBlank()) {
                    continue;
                }
                JsonObject json = (JsonObject) Jsoner.deserialize(content);
                Object tracesArray = json.get("traces");
                if (tracesArray instanceof List<?> traceList) {
                    for (Object traceObj : traceList) {
                        if (traceObj instanceof JsonObject traceJson) {
                            HistoryEntry entry = StatusParser.parseHistoryEntry(traceJson, Long.toString(pid));
                            if (entry != null) {
                                allEntries.add(entry);
                            }
                        }
                    }
                }
            } catch (Exception e) {
                // ignore
            }
        }
        return allEntries;
    }

    /**
     * Reads the timeline of the integrations once in full (the timeline action): the last seconds come with each
     * refresh ({@link #mergeTimelineFile(long)}).
     */
    void refreshTimelineData(List<Long> pids) {
        for (Long pid : pids) {
            String id = String.valueOf(pid);
            if (ctx.timeline.isFull(id)) {
                continue;
            }
            try {
                JsonObject action = new JsonObject();
                action.put("action", "timeline");
                action.put("seconds", String.valueOf(Timeline.SECONDS));
                ctx.timeline.merge(id, ctx.executeAction(id, action, 3000), true);
            } catch (Exception e) {
                // ignore
            }
        }
    }

    /** The log file of the integration: by its pid, else by its name (as Quarkus names it). */
    private static Path logFile(IntegrationInfo info) {
        Path dir = CommandLineHelper.getCamelDir();
        Path byPid = dir.resolve(info.pid + ".log");
        if (!Files.exists(byPid) && info.name != null) {
            Path byName = dir.resolve(info.name + ".log");
            if (Files.exists(byName)) {
                return byName;
            }
        }
        return byPid;
    }

    /** The last seconds of the timeline, which the integration writes each second. */
    private void mergeTimelineFile(long pid) {
        try {
            Path file = CommandLineHelper.getCamelDir().resolve(pid + "-timeline.json");
            if (Files.exists(file)) {
                String content = Files.readString(file);
                if (content != null && !content.isBlank()) {
                    ctx.timeline.merge(String.valueOf(pid), (JsonObject) Jsoner.deserialize(content), false);
                }
            }
        } catch (Exception e) {
            // ignore
        }
    }

    // ---- Helpers ----

    private void detectReload(IntegrationInfo info) {
        if (info.pid == null) {
            return;
        }
        // a reload that fails (a file with an error, a file that is gone) leaves the old routes running: say so
        String prevError = lastReloadError.put(info.pid, info.reloadError != null ? info.reloadError : "");
        if (info.reloadError != null && !info.reloadError.equals(prevError)) {
            String label = info.name != null ? info.name : info.pid;
            reloadFailedNotification = label + " reload failed: " + info.reloadError;
        }
        if (info.reloaded <= 0) {
            return;
        }
        Integer prev = lastReloadCount.put(info.pid, info.reloaded);
        if (prev != null && info.reloaded > prev) {
            String label = info.name != null ? info.name : info.pid;
            reloadNotification = label + " reloaded";
        }
    }

    private final Map<String, String> lastReloadError = new ConcurrentHashMap<>();
    private volatile String reloadFailedNotification;

    /** Why the latest reload failed, once: the old routes keep running, and nothing else says so. */
    String consumeReloadFailedNotification() {
        String msg = reloadFailedNotification;
        reloadFailedNotification = null;
        return msg;
    }

    String consumeReloadNotification() {
        String msg = reloadNotification;
        reloadNotification = null;
        return msg;
    }

    /**
     * The charts and strips of the integration go on by a second: from a status of late only, as one of then would draw
     * its last rate on and on.
     */
    void recordHistories(IntegrationInfo info) {
        if (StatusAge.stale(info)) {
            return;
        }
        metrics.updateThroughputHistory(info);
        metrics.updateEndpointHistory(info);
        metrics.updateServiceHistory(info);
        metrics.updateCbHistory(info);
        metrics.updateHeapHistory(info);
        if (ctx != null) {
            ctx.healthHistory.record(info, System.currentTimeMillis() / 1000);
        }
    }

    private List<Long> findPids(String name) {
        return TuiHelper.findPids(name, statusFileResolver);
    }

    private JsonObject loadStatus(long pid) {
        return TuiHelper.loadStatus(pid, statusFileResolver);
    }

    /**
     * When the integration wrote its status file: the timeline puts each status at the second it was written, so a read
     * that sees the same status again adds no second, and the seconds follow the clock of the integration.
     */
    private long writtenAt(long pid) {
        try {
            Path f = statusFileResolver.apply(Long.toString(pid));
            if (f != null) {
                return Files.getLastModifiedTime(f).toMillis();
            }
        } catch (Exception e) {
            // the time of the read then
        }
        return System.currentTimeMillis();
    }

    private JsonObject loadErrorFile(long pid) {
        return TuiHelper.loadStatus(pid, errorFileResolver);
    }

    record VanishingInfo(IntegrationInfo info, long startTime) {
    }

    record VanishingInfraInfo(InfraInfo info, long startTime) {
    }
}
