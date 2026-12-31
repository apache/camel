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
package org.apache.camel.dsl.jbang.core.commands.action;

import java.awt.image.BufferedImage;
import java.io.LineNumberReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import com.github.freva.asciitable.AsciiTable;
import com.github.freva.asciitable.Column;
import com.github.freva.asciitable.HorizontalAlign;
import com.github.freva.asciitable.OverflowBehaviour;
import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.diagram.RouteDiagramAsciiRenderer;
import org.apache.camel.diagram.RouteDiagramHelper;
import org.apache.camel.diagram.RouteDiagramLayoutEngine;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.LayoutRoute;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.NodeLabelMode;
import org.apache.camel.diagram.RouteDiagramLayoutEngine.RouteInfo;
import org.apache.camel.diagram.RouteDiagramRenderer;
import org.apache.camel.diagram.RouteDiagramRenderer.DiagramColors;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.EnvironmentHelper;
import org.apache.camel.dsl.jbang.core.common.JsonOutput;
import org.apache.camel.dsl.jbang.core.common.ProcessFinder;
import org.apache.camel.dsl.jbang.core.common.ProcessFinder.CamelProcess;
import org.apache.camel.dsl.jbang.core.common.TerminalWidthHelper;
import org.apache.camel.support.LoggerHelper;
import org.apache.camel.tooling.model.ComponentModel;
import org.apache.camel.tooling.model.EipModel;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.jline.jansi.Ansi;
import org.jline.keymap.KeyMap;
import org.jline.terminal.Size;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;
import org.jline.terminal.impl.TerminalGraphics;
import org.jline.terminal.impl.TerminalGraphicsManager;
import org.jline.utils.AttributedString;
import org.jline.utils.AttributedStyle;
import org.jline.utils.InfoCmp;

@CommandDefinition(name = "history", description = "History of latest completed exchange", generateHelp = true)
public class CamelHistoryAction extends ActionWatchCommand {

    private static final int IT_MAX_ROWS = 10;

    @Argument(description = "Name or pid of running Camel integration")
    String name = "*";

    @Option(name = "it", hasValue = false, description = "Interactive mode for enhanced history information")
    boolean it;

    @Option(name = "source", hasValue = false, description = "Prefer to display source filename/code instead of IDs")
    boolean source;

    @Option(name = "mask", hasValue = false,
            description = "Whether to mask endpoint URIs to avoid printing sensitive information such as password or access keys")
    boolean mask;

    @Option(name = "depth",
            description = "Depth of tracing. 0=Created+Completed. 1=All events on 1st route, 2=All events on 1st+2nd depth, and so on. 9 = all events on every depth.",
            defaultValue = "9")
    int depth;

    @Option(name = "limit-split", description = "Limit Split to a maximum number of entries to be displayed")
    int limitSplit;

    @Option(name = "timestamp", hasValue = false, description = "Print timestamp.", defaultValue = "true")
    boolean timestamp = true;

    @Option(name = "ago", hasValue = false, description = "Use ago instead of yyyy-MM-dd HH:mm:ss in timestamp.")
    boolean ago;

    @Option(name = "show-exchange-properties", hasValue = false, description = "Show exchange properties in debug messages",
            defaultValue = "false")
    boolean showExchangeProperties;

    @Option(name = "show-exchange-variables", hasValue = false, description = "Show exchange variables in debug messages",
            defaultValue = "true")
    boolean showExchangeVariables = true;

    @Option(name = "show-headers", hasValue = false, description = "Show message headers in debug messages",
            defaultValue = "true")
    boolean showHeaders = true;

    @Option(name = "show-body", hasValue = false, description = "Show message body in debug messages", defaultValue = "true")
    boolean showBody = true;

    @Option(name = "show-exception", hasValue = false, description = "Show exception and stacktrace for failed messages",
            defaultValue = "true")
    boolean showException = true;

    @Option(name = "pretty", hasValue = false, description = "Pretty print message body when using JSon or XML format")
    boolean pretty;

    @Option(name = "json", hasValue = false, description = "Output in JSON Format")
    boolean jsonOutput;

    @Option(name = "logging-color", hasValue = false, description = "Use colored logging", defaultValue = "true")
    boolean loggingColor = true;

    @Option(name = "diagram", hasValue = false, description = "Display a route diagram with the message path highlighted")
    boolean diagram;

    @Option(name = "theme", description = "Diagram color theme (ascii, unicode, dark, light, colorful, transparent, or custom)",
            defaultValue = "unicode")
    String theme = "unicode";

    @Mixin
    ActionTimeoutMixin timeoutOption;

    private MessageTableHelper tableHelper;
    private final CamelCatalog camelCatalog = new DefaultCamelCatalog(true);

    @Override
    public Integer doCall() throws Exception {
        // no ANSI codes of colors in a file or a pipe, unless --logging-color is given
        loggingColor = colorOutput(loggingColor);
        if (it) {
            // cannot run in watch mode for interactive
            watch = false;
            if (!jsonOutput) {
                requireInteractiveTerminal("camel get history --it");
            }
        }
        return super.doCall();
    }

    /**
     * The entry with the pid and the name of its integration first, as the other listings have them (CAMEL-26929).
     */
    private static Object withIntegration(Object entry, CamelProcess process) {
        if (entry instanceof JsonObject jo) {
            JsonObject answer = new JsonObject();
            answer.put("pid", process.pid());
            answer.put("name", process.name());
            answer.putAll(jo);
            return answer;
        }
        return entry;
    }

    @Override
    public Integer doWatchCall() throws Exception {
        if (name == null) {
            name = "*";
        }

        if (jsonOutput) {
            // one document: the history of every matching integration (a line of the history file is one entry)
            List<Object> entries = new ArrayList<>();
            for (CamelProcess process : findProcesses(name)) {
                Path p = getMessageHistoryFile(Long.toString(process.pid()));
                if (Files.exists(p)) {
                    for (String line : Files.readAllLines(p)) {
                        if (!line.isBlank()) {
                            Object entry = Jsoner.deserialize(line, (JsonObject) null);
                            if (entry == null) {
                                entry = Jsoner.deserialize(line, (JsonArray) null);
                            }
                            if (entry instanceof JsonArray array) {
                                for (Object e : array) {
                                    entries.add(withIntegration(e, process));
                                }
                            } else if (entry != null) {
                                entries.add(withIntegration(entry, process));
                            }
                        }
                    }
                }
            }
            if (mask) {
                // the endpoints without their secrets, as in the table
                for (Object entry : entries) {
                    if (entry instanceof JsonObject jo) {
                        if (jo.get("traces") instanceof JsonArray traces) {
                            traces.forEach(CamelHistoryAction::maskTrace);
                        } else {
                            maskTrace(jo);
                        }
                    }
                }
            }
            JsonOutput.printList(printer(), entries);
            return 0;
        }

        List<List<Row>> pids = loadRows();

        if (!pids.isEmpty()) {
            if (diagram) {
                if (pids.size() > 1) {
                    throw CliException.usage("--diagram shows the history of one integration, and " + pids.size()
                                             + " integrations have one: give the name or pid of the integration");
                }
                List<Row> rows = pids.get(0);
                long pid = rows.get(0).pid;
                return doDiagramCall(pid, rows);
            }
            if (it) {
                if (pids.size() > 1) {
                    throw CliException.usage("--it shows the history of one integration, and " + pids.size()
                                             + " integrations have one: give the name or pid of the integration");
                }
                return doInteractiveCall(pids.get(0));
            }
            if (watch) {
                clearScreen();
            }
            for (List<Row> rows : pids) {
                Row first = rows.get(0);
                String ago = TimeUtils.printSince(first.timestamp);
                Row last = rows.get(rows.size() - 1);
                String status = last.failed ? "failed" : "success";
                String elapsed = TimeUtils.printDuration(last.elapsed, true);
                String s = String.format("Message History of last completed (id:%s status:%s elapsed:%s ago:%s pid:%d name:%s)",
                        first.exchangeId, status, elapsed, ago, first.pid, first.name);
                printer().println(s);

                int tw = terminalWidth();
                int fixedWidth = 6 + 20 + 10 + 12; // direction + ID + ELAPSED + EXCHANGE
                int borderOverhead = TerminalWidthHelper.noBorderOverhead(6);
                int flexTotal = tw - fixedWidth - borderOverhead;
                int processorWidth = TerminalWidthHelper.flexWidth(tw, fixedWidth + 60, borderOverhead, 20, 55);
                int messageWidth = TerminalWidthHelper.flexWidth(tw, fixedWidth + processorWidth, borderOverhead, 20, 60);

                printer().println(AsciiTable.getTable(AsciiTable.NO_BORDERS, rows, Arrays.asList(
                        new Column().header("").dataAlign(HorizontalAlign.LEFT)
                                .minWidth(6).maxWidth(6)
                                .with(this::getDirection),
                        new Column().header("ID").dataAlign(HorizontalAlign.LEFT)
                                .minWidth(10).maxWidth(20, OverflowBehaviour.ELLIPSIS_RIGHT)
                                .with(this::getId),
                        new Column().header("PROCESSOR").dataAlign(HorizontalAlign.LEFT)
                                .minWidth(20).maxWidth(processorWidth, OverflowBehaviour.ELLIPSIS_RIGHT)
                                .with(this::getProcessor),
                        new Column().header("ELAPSED").dataAlign(HorizontalAlign.RIGHT)
                                .maxWidth(10, OverflowBehaviour.ELLIPSIS_RIGHT)
                                .with(r -> "" + r.elapsed),
                        new Column().header("EXCHANGE").headerAlign(HorizontalAlign.RIGHT).dataAlign(HorizontalAlign.RIGHT)
                                .maxWidth(12, OverflowBehaviour.ELLIPSIS_RIGHT)
                                .with(this::getExchangeId),
                        new Column().header("").dataAlign(HorizontalAlign.LEFT)
                                .maxWidth(messageWidth, OverflowBehaviour.NEWLINE)
                                .with(this::getMessage))));

                JsonObject cause = last.exception;
                if (cause != null) {
                    String st = cause.getString("stackTrace");
                    if (st != null) {
                        st = Jsoner.unescape(st);
                    }
                    if (st != null) {
                        printer().println();
                        printer().println("Stacktrace");
                        printer().println("-".repeat(80));
                        String text = Ansi.ansi().fgRed().a(st).reset().toString();
                        printer().println(text);
                        printer().println();
                    }
                }
                printer().println();
            }
        }

        return 0;
    }

    private Integer doInteractiveCall(List<Row> rows) throws Exception {
        AtomicInteger rowIndex = new AtomicInteger();
        AtomicInteger pageIndex = new AtomicInteger();
        AtomicBoolean quit = new AtomicBoolean();

        tableHelper = new MessageTableHelper();
        tableHelper.setPretty(pretty);
        tableHelper.setLoggingColor(loggingColor);
        tableHelper.setShowHeaders(showHeaders);
        tableHelper.setShowExchangeProperties(showExchangeProperties);
        tableHelper.setShowExchangeVariables(showExchangeVariables);

        try (InteractiveTerminal t = new InteractiveTerminal()) {
            t.sigint(() -> quit.set(true));
            t.addKeyBinding("quit", KeyMap.ctrl('c'), "q");
            t.addKeyBinding("refresh", InfoCmp.Capability.key_f5);
            t.addKeyBinding("down", InfoCmp.Capability.key_down);
            t.addKeyBinding("up", InfoCmp.Capability.key_up);
            t.addKeyBinding("pgdn", InfoCmp.Capability.key_npage);
            t.addKeyBinding("pgup", InfoCmp.Capability.key_ppage);
            t.addKeyBinding("home", InfoCmp.Capability.key_home);
            t.addKeyBinding("end", InfoCmp.Capability.key_end);
            t.start();

            t.clearDisplay();
            t.updateDisplay(interactiveContent(rows, rowIndex, pageIndex, t.size()));
            t.flush();

            // how many lines to jump per page
            int pageSize = t.size().getRows() - IT_MAX_ROWS;

            do {
                String operation = t.readNextKeyBinding();
                if (operation != null) {
                    switch (operation) {
                        case "quit" -> quit.set(true);
                        case "up" -> {
                            if (rowIndex.get() > 0) {
                                rowIndex.addAndGet(-1);
                            }
                        }
                        case "down" -> {
                            if (rowIndex.get() < rows.size() - 1) {
                                rowIndex.addAndGet(1);
                            }
                        }
                        case "pgup" -> {
                            if (rowIndex.get() > 0) {
                                rowIndex.addAndGet(-IT_MAX_ROWS);
                            }
                            if (rowIndex.get() < 0) {
                                rowIndex.set(0);
                            }
                        }
                        case "pgdn" -> {
                            if (rowIndex.get() < rows.size() - 1) {
                                rowIndex.addAndGet(IT_MAX_ROWS);
                            }
                            if (rowIndex.get() > rows.size() - 1) {
                                rowIndex.set(rows.size() - 1);
                            }
                        }
                        case "end" -> pageIndex.addAndGet(pageSize);
                        case "home" -> {
                            pageIndex.addAndGet(-pageSize);
                            if (pageIndex.get() < 0) {
                                pageIndex.set(0);
                            }
                        }
                        case "refresh" -> {
                            var reloaded = loadRows();
                            if (reloaded.size() == 1) {
                                rows = reloaded.get(0);
                            }
                            rowIndex.set(0);
                        }
                    }
                    t.clearDisplay();
                    t.updateDisplay(interactiveContent(rows, rowIndex, pageIndex, t.size()));
                    t.flush();
                }
            } while (!quit.get());
        }

        return 0;
    }

    private Integer doDiagramCall(long pid, List<Row> rows) throws Exception {
        System.setProperty("java.awt.headless", "true");

        // extract node IDs and route order from history
        Set<String> nodeIds = new LinkedHashSet<>();
        Set<String> routeOrderSet = new LinkedHashSet<>();
        for (Row r : rows) {
            if (r.nodeId != null) {
                nodeIds.add(r.nodeId);
            }
            if (r.routeId != null) {
                routeOrderSet.add(r.routeId);
            }
        }

        if (nodeIds.isEmpty()) {
            printer().printErr("No node IDs found in message history");
            return CliExitCode.FAILURE;
        }

        // auto-detect style from exchange status
        Row last = rows.get(rows.size() - 1);
        RouteDiagramHelper.HighlightStyle hlStyle = last.failed
                ? RouteDiagramHelper.HighlightStyle.FAIL
                : RouteDiagramHelper.HighlightStyle.SUCCESS;

        // request route structure from the running process
        JsonObject structureJson = executeAction(ProcessFinder.requireOne(Long.toString(pid)), "route-structure", action -> {
            action.put("filter", "*");
            action.put("brief", false);
            action.put("metric", false);
        });

        List<RouteInfo> routes = RouteDiagramHelper.parseRoutes(structureJson);
        if (routes.isEmpty()) {
            printer().printErr("No routes found");
            return CliExitCode.FAILURE;
        }

        // add structural parent node IDs for each route that has highlighted nodes
        // (the history trace only has processor nodeIds, not structural route/from
        // or scope EIP nodes like circuitBreaker, filter, split, doTry, etc.)
        for (RouteInfo route : routes) {
            boolean routeHasHighlight = route.nodes.stream().anyMatch(n -> n.id != null && nodeIds.contains(n.id));
            if (routeHasHighlight) {
                addParentNodes(route.nodes, nodeIds);
            }
        }

        // filter and order routes by highlighted path
        RouteDiagramHelper.HighlightInfo highlightInfo
                = new RouteDiagramHelper.HighlightInfo(nodeIds, new ArrayList<>(routeOrderSet), hlStyle);
        routes = RouteDiagramHelper.filterAndOrderRoutes(routes, highlightInfo);
        if (routes.isEmpty()) {
            printer().printErr("No routes contain highlighted nodes from message history");
            return CliExitCode.FAILURE;
        }

        // layout
        RouteDiagramLayoutEngine engine
                = new RouteDiagramLayoutEngine(180, 12, NodeLabelMode.BOTH);
        engine.setCardStyle(!isTextTheme());

        List<LayoutRoute> layoutRoutes = new ArrayList<>();
        int currentY = RouteDiagramLayoutEngine.PADDING;
        for (RouteInfo route : routes) {
            LayoutRoute lr = engine.layoutRoute(route, currentY);
            layoutRoutes.add(lr);
            currentY = lr.maxY + RouteDiagramLayoutEngine.V_GAP;
        }

        boolean textMode = isTextTheme();
        if (textMode) {
            RouteDiagramAsciiRenderer asciiRenderer
                    = new RouteDiagramAsciiRenderer(engine.getNodeWidth(), isUnicodeTheme());
            String ascii = EnvironmentHelper.isColorEnabled()
                    ? asciiRenderer.renderDiagramAnsi(layoutRoutes, currentY, nodeIds, hlStyle)
                    : asciiRenderer.renderDiagram(layoutRoutes, currentY, nodeIds, hlStyle);
            printer().println(ascii);
        } else {
            DiagramColors colors = DiagramColors.parse(theme);
            RouteDiagramRenderer renderer = new RouteDiagramRenderer(
                    engine.getNodeWidth(), 12 * RouteDiagramLayoutEngine.SCALE, false);

            BufferedImage image;
            try {
                image = renderer.renderDiagram(layoutRoutes, currentY, colors, nodeIds, hlStyle);
            } catch (IllegalStateException e) {
                printer().printErr(e.getMessage());
                return CliExitCode.FAILURE;
            }

            try (Terminal terminal = TerminalBuilder.builder().system(true).build()) {
                TerminalGraphics tg = TerminalGraphicsManager.getBestProtocol(terminal).orElse(null);
                if (tg == null) {
                    printer().printErr(
                            "Terminal does not support graphics. Use --theme=ascii or --theme=unicode for text output.");
                    return CliExitCode.USAGE;
                }
                TerminalGraphics.ImageOptions opts = new TerminalGraphics.ImageOptions().preserveAspectRatio(true);
                tg.displayImage(terminal, image, opts);
                terminal.writer().println();
                terminal.flush();
            }
        }
        return 0;
    }

    private static void maskTrace(Object trace) {
        if (trace instanceof JsonObject jo) {
            for (String key : List.of("endpointUri", "nodeLabel")) {
                if (jo.get(key) instanceof String text) {
                    jo.put(key, URISupport.sanitizeUri(text));
                }
            }
        }
    }

    private static void addParentNodes(List<RouteDiagramLayoutEngine.NodeInfo> nodes, Set<String> nodeIds) {
        // walk the flat node list and add any parent node whose children contain highlighted nodes
        // this bridges gaps in the arrow chain for scope EIPs (circuitBreaker, filter, split, etc.)
        // and structural nodes (route, from)
        for (int i = 0; i < nodes.size(); i++) {
            RouteDiagramLayoutEngine.NodeInfo node = nodes.get(i);
            if (node.id == null || nodeIds.contains(node.id)) {
                continue;
            }
            // check if any child (higher level following this node) is highlighted
            boolean hasHighlightedChild = false;
            for (int j = i + 1; j < nodes.size(); j++) {
                RouteDiagramLayoutEngine.NodeInfo child = nodes.get(j);
                if (child.level <= node.level) {
                    break;
                }
                if (child.id != null && nodeIds.contains(child.id)) {
                    hasHighlightedChild = true;
                    break;
                }
            }
            if (hasHighlightedChild) {
                nodeIds.add(node.id);
            }
        }
    }

    private boolean isTextTheme() {
        return "ascii".equalsIgnoreCase(theme) || "unicode".equalsIgnoreCase(theme);
    }

    private boolean isUnicodeTheme() {
        return "unicode".equalsIgnoreCase(theme);
    }

    private List<AttributedString> interactiveContent(
            List<Row> rows, AtomicInteger rowIndex, AtomicInteger pageIndex, Size size) {
        List<AttributedString> answer = new ArrayList<>();

        // top message
        Row first = rows.get(0);
        String ago = TimeUtils.printSince(first.timestamp);
        Row last = rows.get(rows.size() - 1);
        String status = last.failed ? "failed" : "success";
        if (loggingColor) {
            status = Ansi.ansi().fg(last.failed ? Ansi.Color.RED : Ansi.Color.GREEN).a(status).reset().toString();
        }
        String elapsed = TimeUtils.printDuration(last.elapsed, true);
        String s = String.format("    Message History of last completed (id:%s status:%s elapsed:%s ago:%s pid:%d name:%s)",
                first.exchangeId, status, elapsed, ago, first.pid, first.name);
        answer.add(new AttributedString(s));
        answer.add(new AttributedString(""));

        // build full table with all data so the table sizing are always the same when scrolling
        int tw = terminalWidth();
        int itFixedWidth = 6 + 20 + 10 + 12; // direction + ID + ELAPSED + EXCHANGE
        int itBorderOverhead = TerminalWidthHelper.noBorderOverhead(6);
        int itProcessorWidth = TerminalWidthHelper.flexWidth(tw, itFixedWidth, itBorderOverhead, 20, 55);

        String table = AsciiTable.getTable(AsciiTable.NO_BORDERS, rows, Arrays.asList(
                new Column().header("").dataAlign(HorizontalAlign.LEFT)
                        .minWidth(6).maxWidth(6)
                        .with(this::getDirection),
                new Column().header("ID").dataAlign(HorizontalAlign.LEFT)
                        .minWidth(10).maxWidth(20, OverflowBehaviour.ELLIPSIS_RIGHT)
                        .with(this::getId),
                new Column().header("PROCESSOR").dataAlign(HorizontalAlign.LEFT)
                        .minWidth(20).maxWidth(itProcessorWidth, OverflowBehaviour.ELLIPSIS_RIGHT)
                        .with(this::getProcessor),
                new Column().header("ELAPSED").dataAlign(HorizontalAlign.RIGHT)
                        .maxWidth(10, OverflowBehaviour.ELLIPSIS_RIGHT)
                        .with(this::getElapsed),
                new Column().header("EXCHANGE").headerAlign(HorizontalAlign.RIGHT).dataAlign(HorizontalAlign.RIGHT)
                        .maxWidth(12, OverflowBehaviour.ELLIPSIS_RIGHT)
                        .with(this::getExchangeId),
                new Column().header("").dataAlign(HorizontalAlign.LEFT)
                        .maxWidth(Integer.MAX_VALUE) // capture all in single line
                        .with(this::getMessage)));

        // styles for highlighting the selected row
        var faint = AttributedStyle.DEFAULT.faint();
        var bold = AttributedStyle.DEFAULT.bold();
        var normal = AttributedStyle.DEFAULT;
        var select = AttributedStyle.DEFAULT
                .background(loggingColor ? AttributedStyle.BLUE : AttributedStyle.BRIGHT)
                .foreground(AttributedStyle.WHITE)
                .bold();

        // calculate the max width from all the message traces
        int maxLength = 0;
        String[] lines = table.split(System.lineSeparator());
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            maxLength = Math.max(maxLength, line.length());
        }

        // calculate top table max size
        int maxRows = Math.min(IT_MAX_ROWS, rows.size());

        // table header
        answer.add(new AttributedString(lines[0], bold));

        // slice top table with maximum IT_MAX_ROWS number of rows
        int rowPos = rowIndex.get();
        List<AttributedString> pending = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            int j = i - 1;
            String line = lines[i];
            AttributedStyle style;
            if (j < rowPos) {
                style = normal;
            } else if (j == rowPos) {
                style = select;
            } else {
                style = normal;
            }
            pending.add(new AttributedString(line, style));
        }
        if (rows.size() <= IT_MAX_ROWS) {
            // show all rows as there are no need to scroll
            answer.addAll(pending);
        } else if (rowPos < IT_MAX_ROWS) {
            // show all rows as we are in the top before scrolling
            answer.addAll(pending.subList(0, IT_MAX_ROWS));
        } else {
            // scroll down to add 1 new row
            answer.addAll(pending.subList(rowPos - (IT_MAX_ROWS - 1), rowPos + 1));
        }

        // detailed data for current selected row
        // need to pre-calculate how much lines of this data can be visibly shown
        // in the bottom panel
        int pagePos = pageIndex.get();
        Row r = rows.get(rowIndex.get());
        table = getDataAsTable(r);
        lines = table.split(System.lineSeparator());
        // how many lines for bottom panel
        int maxBottom = size.getRows() - Math.min(maxRows, rows.size());
        if (lines.length < maxBottom) {
            pagePos = 0;
            pageIndex.set(pagePos);
        }
        if (pagePos > lines.length - maxBottom) {
            pagePos = Math.max(0, lines.length - maxBottom);
            pageIndex.set(pagePos);
        }

        // are there more rows?
        boolean moreRows = rows.size() > IT_MAX_ROWS && rowPos + 1 < rows.size();

        // calculate page index/total
        int p1 = (int) Math.ceil((double) pagePos / maxBottom) + 1;
        int p2 = (int) Math.ceil((double) lines.length / maxBottom);

        // status panel in the middle
        String help = String.format("   row:%d/%d (\u2191\u2193pgup/pgdn)   page:%d/%d (home/end)    f5=refresh    q=quit",
                rowPos + 1, rows.size(), p1, p2);
        String pad = StringHelper.padString(maxLength - help.length(), 1);
        if (moreRows) {
            answer.add(new AttributedString("       ...", faint));
        } else {
            answer.add(new AttributedString(""));
        }
        answer.add(new AttributedString(help + pad, AttributedStyle.INVERSE));
        answer.add(new AttributedString(""));

        // bottom header
        String header = rowDetailedHeader(r);
        answer.add(AttributedString.fromAnsi(header));
        answer.add(new AttributedString(""));

        // slice bottom panel to show selected page
        pending.clear();
        for (String line : lines) {
            pending.add(AttributedString.fromAnsi(line));
        }
        if (pagePos > 0 && pagePos < pending.size()) {
            pending = pending.subList(pagePos, pending.size());
        }
        if (pending.size() > maxBottom) {
            pending = pending.subList(0, maxBottom);
        }
        answer.addAll(pending);

        return answer;
    }

    private String getDataAsTable(Row r) {
        return tableHelper.getDataAsTable(r.exchangeId, r.exchangePattern, r.aggregate, r.endpoint, r.endpointService,
                r.message, r.exception);
    }

    private String rowDetailedHeader(Row row) {
        StringBuilder sb = new StringBuilder();

        if (timestamp) {
            String ts;
            if (ago) {
                ts = String.format("%12s", TimeUtils.printSince(row.timestamp) + " ago");
            } else {
                SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS");
                ts = sdf.format(new Date(row.timestamp));
            }
            if (loggingColor) {
                sb.append(Ansi.ansi().fgBrightDefault().a(Ansi.Attribute.INTENSITY_FAINT).a(ts).reset());
            } else {
                sb.append(ts);
            }
            sb.append("  ");
        }
        // pid
        String p = String.format("%5.5s", row.pid);
        if (loggingColor) {
            sb.append(Ansi.ansi().fgMagenta().a(p).reset());
            sb.append(Ansi.ansi().fgBrightDefault().a(Ansi.Attribute.INTENSITY_FAINT).a(" --- ").reset());
        } else {
            sb.append(p);
            sb.append(" --- ");
        }
        // thread name
        String tn = row.threadName;
        if (tn.length() > 25) {
            tn = tn.substring(tn.length() - 25);
        }
        tn = String.format("[%25.25s]", tn);
        if (loggingColor) {
            sb.append(Ansi.ansi().fgBrightDefault().a(Ansi.Attribute.INTENSITY_FAINT).a(tn).reset());
        } else {
            sb.append(tn);
        }
        sb.append(" ");
        // node ids or source location
        String ids;
        if (source) {
            ids = location(row.location);
        } else {
            ids = row.routeId + "/" + getId(row);
        }
        if (ids.length() > 40) {
            ids = ids.substring(ids.length() - 40);
        }
        ids = String.format("%40.40s", ids);
        if (loggingColor) {
            sb.append(Ansi.ansi().fgCyan().a(ids).reset());
        } else {
            sb.append(ids);
        }
        sb.append(" : ");
        // uuid
        String u = String.format("%5.5s", row.uid);
        if (loggingColor) {
            sb.append(Ansi.ansi().fgMagenta().a(u).reset());
        } else {
            sb.append(u);
        }
        sb.append(" - ");
        // status
        sb.append(getStatus(row));
        // elapsed
        String e = getElapsed(row);
        if (e != null) {
            if (loggingColor) {
                sb.append(Ansi.ansi().fgBrightDefault().a(" (" + e + ")").reset());
            } else {
                sb.append("(").append(e).append(")");
            }
        }
        return sb.toString();
    }

    private String getElapsed(Row r) {
        if (r.exchangeId != null) {
            return TimeUtils.printDuration(r.elapsed, true);
        }
        return null;
    }

    private String getStatus(Row r) {
        boolean remote = r.endpoint != null && r.endpoint.getBooleanOrDefault("remote", false);
        boolean original = r.fromRouteId != null && r.fromRouteId.equals(r.routeId);

        if (r.first) {
            String s = original ? "Created" : remote ? "Sent" : "Processed";
            if (loggingColor) {
                return Ansi.ansi().fg(Ansi.Color.GREEN).a(s).reset().toString();
            } else {
                return s;
            }
        } else if (r.last) {
            String s = original ? "Completed" : remote ? "Sent" : "Processed";
            String done = s + (r.exception != null ? " (exception)" : r.failed ? " (failed)" : " (success)");
            if (loggingColor) {
                return Ansi.ansi().fg(r.failed ? Ansi.Color.RED : Ansi.Color.GREEN).a(done).reset().toString();
            } else {
                return done;
            }
        }
        if (!r.done) {
            if (loggingColor) {
                return Ansi.ansi().fg(Ansi.Color.BLUE).a("Breakpoint").reset().toString();
            } else {
                return "Breakpoint";
            }
        } else if (r.failed) {
            String fail = r.exception != null ? "Exception" : "Failed";
            if (loggingColor) {
                return Ansi.ansi().fg(Ansi.Color.RED).a(fail).reset().toString();
            } else {
                return fail;
            }
        } else {
            String s = remote ? "Sent" : "Processed";
            if (loggingColor) {
                return Ansi.ansi().fg(Ansi.Color.GREEN).a(s).reset().toString();
            } else {
                return s;
            }
        }
    }

    private static String location(String loc) {
        // shorten path as there is no much space (there are no scheme as add fake)
        return LoggerHelper.sourceNameOnly("file:" + FileUtil.stripPath(loc));
    }

    private boolean filterDepth(Row r) {
        if (depth >= 9) {
            return true;
        }
        if (depth == 0) {
            // special with only created/completed
            return r.nodeLevel == 1 && (r.first || r.last);
        }
        return r.nodeLevel <= depth;
    }

    private boolean filterSplit(Row r) {
        if (limitSplit <= 0) {
            return true;
        }
        JsonArray arr = r.message.getCollection("exchangeProperties");
        if (arr != null) {
            for (Object o : arr) {
                JsonObject jo = (JsonObject) o;
                if ("CamelSplitIndex".equals(jo.getString("key"))) {
                    long idx = jo.getLongOrDefault("value", Long.MAX_VALUE);
                    return idx < limitSplit;
                }
            }
        }
        return true;
    }

    private String getId(Row r) {
        String answer;
        if (source && r.location != null) {
            answer = r.location;
        } else {
            if (r.routeId != null && r.nodeId != null) {
                answer = r.routeId + "/" + r.nodeId;
            } else if (r.nodeId == null) {
                answer = r.routeId;
            } else {
                answer = r.nodeId;
            }
        }
        return answer;
    }

    private String getProcessor(Row r) {
        if (r.endpoint != null && (r.first || r.last)) {
            return "from[" + r.endpoint.getString("endpoint") + "]";
        } else if (r.nodeLabel != null) {
            return StringHelper.padString(r.nodeLevel, 2) + r.nodeLabel;
        } else {
            return r.nodeId;
        }
    }

    private String getDirection(Row r) {
        boolean original = r.routeId != null && r.routeId.equals(r.fromRouteId);
        if (r.first) {
            return original ? "*-->" : " -->";
        } else if (r.last) {
            return original ? "*<--" : " <--";
        } else {
            return null;
        }
    }

    private String getExchangeId(Row r) {
        if (r.exchangeId == null) {
            return null;
        }
        String id = r.exchangeId.substring(r.exchangeId.length() - 4);
        String cid = r.correlationExchangeId;
        if (cid != null) {
            cid = cid.substring(cid.length() - 4);
            return String.format("%s/%s", id, cid);
        } else {
            return String.format("%s", id);
        }
    }

    private String getMessage(Row r) {
        boolean original = r.routeId != null && r.routeId.equals(r.fromRouteId);
        if (r.failed && !r.last) {
            // the exception is left out with --show-exception=false
            return r.exception != null ? "Exception: " + r.exception.getString("message") : "Failed";
        }
        if (r.last && original) {
            return r.failed ? "Failed" : "Success";
        }
        return r.summary;
    }

    protected List<List<Row>> loadRows() throws Exception {
        List<List<Row>> answer = new ArrayList<>();
        for (CamelProcess process : findProcesses(name)) {
            long pid = process.pid();
            Path p = getMessageHistoryFile(Long.toString(pid));
            if (Files.exists(p)) {
                String line;
                LineNumberReader reader = new LineNumberReader(Files.newBufferedReader(p));
                try {
                    List<Row> rows = new ArrayList<>();
                    do {
                        line = reader.readLine();
                        List<Row> load = parseTraceLine(pid, line);
                        if (load != null) {
                            rows.addAll(load);
                        }
                    } while (line != null);
                    if (!rows.isEmpty()) {
                        answer.add(rows);
                    }
                } catch (Exception e) {
                    // ignore
                } finally {
                    IOHelper.close(reader);
                }
            }
        }
        return answer;
    }

    private List<Row> parseTraceLine(long pid, String line) {
        JsonObject root = null;
        try {
            root = (JsonObject) Jsoner.deserialize(line);
        } catch (Exception e) {
            // ignore
        }
        if (root != null) {
            List<Row> rows = new ArrayList<>();
            String name = root.getString("name");
            JsonArray arr = root.getCollection("traces");
            if (arr != null) {
                for (Object o : arr) {
                    Row row = new Row();
                    row.pid = pid;
                    row.name = name;
                    JsonObject jo = (JsonObject) o;
                    row.uid = jo.getLong("uid");
                    row.first = jo.getBoolean("first");
                    row.last = jo.getBoolean("last");
                    row.location = jo.getString("location");
                    row.fromRouteId = jo.getString("fromRouteId");
                    row.routeId = jo.getString("routeId");
                    row.nodeId = jo.getString("nodeId");
                    row.nodeParentId = jo.getString("nodeParentId");
                    row.nodeParentWhenId = jo.getString("nodeParentWhenId");
                    row.nodeParentWhenLabel = jo.getString("nodeParentWhenLabel");
                    row.nodeShortName = jo.getString("nodeShortName");
                    row.nodeLabel = jo.getString("nodeLabel");
                    if (mask) {
                        row.nodeLabel = URISupport.sanitizeUri(row.nodeLabel);
                    }
                    row.nodeLevel = jo.getIntegerOrDefault("nodeLevel", 0);
                    if ("aggregate".equals(jo.getString("nodeShortName"))) {
                        row.aggregate = new JsonObject();
                        row.aggregate.put("nodeLabel", jo.getString("nodeLabel"));
                    }
                    String uri = jo.getString("endpointUri");
                    if (uri != null) {
                        row.endpoint = new JsonObject();
                        if (mask) {
                            uri = URISupport.sanitizeUri(uri);
                        }
                        row.endpoint.put("endpoint", uri);
                        row.endpoint.put("remote", jo.getBooleanOrDefault("remoteEndpoint", true));
                    }
                    JsonObject es = jo.getMap("endpointService");
                    if (es != null) {
                        row.endpointService = es;
                    }
                    Long ts = jo.getLong("timestamp");
                    if (ts != null) {
                        row.timestamp = ts;
                    }
                    row.elapsed = jo.getLong("elapsed");
                    row.failed = jo.getBoolean("failed");
                    row.done = jo.getBoolean("done");
                    row.threadName = jo.getString("threadName");
                    row.message = jo.getMap("message");
                    row.exception = jo.getMap("exception");
                    row.exchangeId = jo.getString("exchangeId");
                    row.correlationExchangeId = jo.getString("correlationExchangeId");
                    row.exchangePattern = row.message.getString("exchangePattern");
                    // we should exchangeId/pattern elsewhere
                    row.message.remove("exchangeId");
                    row.message.remove("exchangePattern");
                    if (!showBody) {
                        row.message.remove("body");
                    }
                    if (!showException) {
                        row.exception = null;
                    }
                    List<JsonObject> codeLines = jo.getCollection("code");
                    if (codeLines != null) {
                        for (JsonObject cl : codeLines) {
                            Code code = new Code();
                            code.line = cl.getInteger("line");
                            code.match = cl.getBooleanOrDefault("match", false);
                            code.code = cl.getString("code");
                            row.code.add(code);
                        }
                    }
                    rows.add(row);
                }

                // enhance rows by analysis the history to enrich endpoints and EIPs with summary
                analyseRows(rows);
            }

            List<Row> answer = new ArrayList<>();
            for (Row r : rows) {
                if (filterDepth(r) && filterSplit(r)) {
                    answer.add(r);
                }
            }
            return answer;
        }
        return null;
    }

    private void analyseRows(List<Row> rows) {
        for (int i = 0; i < rows.size() - 1; i++) {
            Row r = rows.get(i);
            Row next = i > 0 && i < rows.size() + 2 ? rows.get(i + 1) : null;

            String uri = r.endpoint != null ? r.endpoint.getString("endpoint") : null;
            Row t = uri != null && r.first ? r : next; // if sending to endpoint then we should find details in the next step as they are response
            if (uri != null && t != null) {
                StringJoiner sj = new StringJoiner(" ");
                var map = extractComponentModel(uri, t);
                // special for file / http
                String fn = map.remove("CamelFileName");
                String fs = map.remove("CamelFileLength");
                String hn = map.remove("CamelHttpResponseCode");
                String hs = map.remove("CamelHttpResponseText");
                if (fn != null && fs != null) {
                    sj.add("File: " + fn + " (" + fs + " bytes)");
                } else if (fn != null) {
                    sj.add("File: " + fn);
                } else if (hn != null && hs != null) {
                    sj.add(hn + "=" + hs);
                }
                map.forEach((k, v) -> {
                    String line = k + "=" + v;
                    sj.add(line);
                });
                r.summary = sj.toString();
            } else if ("filter".equals(r.nodeShortName)) {
                if (next != null && r.nodeId != null && r.nodeId.equals(next.nodeParentId)) {
                    r.summary = "Filter: true";
                } else {
                    r.summary = "Filter: false";
                }
            } else if ("choice".equals(r.nodeShortName)) {
                if (next != null && r.nodeId != null && r.nodeId.equals(next.nodeParentId)) {
                    if (next.nodeParentWhenLabel != null) {
                        r.summary = "Choice: " + next.nodeParentWhenLabel;
                    }
                }
            } else if ("split".equals(r.nodeShortName)) {
                if (next != null && r.nodeId != null && r.nodeId.equals(next.nodeParentId)) {
                    var map = extractEipModel("split", next);
                    String sv = map.remove("CamelSplitSize");
                    r.summary = "Split (" + sv + ")";
                }
            } else if ("aggregate".equals(r.nodeShortName)) {
                if (r.first) {
                    var map = extractEipModel("aggregate", r);
                    String ak = map.remove("CamelAggregatedCorrelationKey");
                    String as = map.remove("CamelAggregatedSize");
                    r.summary = "Aggregate (key:" + ak + " size:" + as + ")";
                }
            }
        }
    }

    private Map<String, String> extractComponentModel(String uri, Row r) {
        Map<String, String> answer = new LinkedHashMap<>();

        String scheme = StringHelper.before(uri, ":");
        if (scheme != null) {
            ComponentModel cm = camelCatalog.componentModel(scheme);
            if (cm != null) {
                for (var eh : cm.getEndpointHeaders()) {
                    if (eh.isImportant()) {
                        JsonArray arr = r.message.getCollection("headers");
                        if (arr != null) {
                            for (Object o : arr) {
                                JsonObject jo = (JsonObject) o;
                                String key = jo.getString("key");
                                if (key.equals(eh.getName())) {
                                    answer.put(key, jo.getString("value"));
                                }
                            }
                        }
                    }
                }
            }
        }

        return answer;
    }

    private Map<String, String> extractEipModel(String eip, Row r) {
        Map<String, String> answer = new LinkedHashMap<>();

        EipModel em = camelCatalog.eipModel(eip);
        if (em != null) {
            for (var ep : em.getExchangeProperties()) {
                if (ep.isImportant()) {
                    JsonArray arr = r.message.getCollection("exchangeProperties");
                    if (arr != null) {
                        for (Object o : arr) {
                            JsonObject jo = (JsonObject) o;
                            String key = jo.getString("key");
                            if (key.equals(ep.getName())) {
                                answer.put(key, jo.getString("value"));
                            }
                        }
                    }
                    arr = r.message.getCollection("headers");
                    if (arr != null) {
                        for (Object o : arr) {
                            JsonObject jo = (JsonObject) o;
                            String key = jo.getString("key");
                            if (key.equals(ep.getName())) {
                                answer.put(key, jo.getString("value"));
                            }
                        }
                    }
                }
            }
        }
        return answer;
    }

    private static class Row {
        long pid;
        String name;
        boolean first;
        boolean last;
        long uid;
        String exchangeId;
        String correlationExchangeId;
        String exchangePattern;
        String threadName;
        String location;
        String fromRouteId;
        String routeId;
        String nodeId;
        String nodeParentId;
        String nodeParentWhenId;
        String nodeParentWhenLabel;
        String nodeShortName;
        String nodeLabel;
        int nodeLevel;
        long timestamp;
        long elapsed;
        boolean done;
        boolean failed;
        JsonObject aggregate;
        JsonObject endpoint;
        JsonObject endpointService;
        JsonObject message;
        JsonObject exception;
        String summary;
        List<Code> code = new ArrayList<>();
    }

    private static class Code {
        int line;
        String code;
        boolean match;
    }

}
