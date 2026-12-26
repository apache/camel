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
package org.apache.camel.dsl.jbang.core.commands.process;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.stream.Collectors;

import com.github.freva.asciitable.AsciiTable;
import com.github.freva.asciitable.Column;
import com.github.freva.asciitable.HorizontalAlign;
import com.github.freva.asciitable.OverflowBehaviour;
import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Option;
import org.apache.camel.dsl.jbang.core.common.PidNameAgeCompletionCandidates;
import org.apache.camel.dsl.jbang.core.common.ProcessHelper;
import org.apache.camel.dsl.jbang.core.common.RowSort;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

@CommandDefinition(name = "chaos", description = "Get the chaos rules of running integrations, or their report (camel-chaos)",
                   generateHelp = true,
                   footer = {
                           "Lists the current rules of the integrations that have camel-chaos switched on:",
                           "id, version, state, matches, the faults that fired, the observed rate, when a",
                           "rule last fired, the effect of its faults on the exchanges, and the rule with",
                           "what it does in plain words. With --report it shows the report instead: the",
                           "verdict, the seed, all rules (also the removed and replaced versions), the",
                           "counts per route, the recent faults and the reasons of a FAIL.",
                           "",
                           "Examples:",
                           "  camel get chaos",
                           "  camel get chaos myApp --report",
                           "  camel get chaos myApp --report --json" })
public class ListChaos extends ProcessWatchCommand {

    private static final RowSort<Row> ORDER = RowSort.<Row> integration(r -> r.pid, r -> r.name, r -> r.uptime);

    // the keys of a rule with its live state, besides its counts, that --json copies when the rule has them
    private static final List<String> LIVE_KEYS = List.of(
            "lostAtDlq", "startsIn", "rate", "observedRate", "nextFireIn", "burstEndsIn", "nextBurstIn", "lastFiredAgo",
            "faultsLastMinute", "faultsPerSecond", "effect");

    @Argument(description = "Name or pid of running Camel integration")
    String name = "*";

    @Option(name = "report", hasValue = false,
            description = "Show the report: verdict, seed, all rules, the counts per route, the recent faults")
    boolean report;

    @Option(name = "sort", description = "Sort by pid, name or age", defaultValue = "pid",
            completer = PidNameAgeCompletionCandidates.class)
    String sort;

    @Override
    public Integer doProcessWatchCall() throws Exception {
        List<Row> integrations = new ArrayList<>();
        forEachIntegration(name, (ph, root) -> {
            JsonObject context = (JsonObject) root.get("context");
            if (context == null) {
                return;
            }
            Row row = new Row();
            row.name = context.getString("name");
            if ("CamelJBang".equals(row.name)) {
                row.name = ProcessHelper.extractName(root, ph);
            }
            row.pid = Long.toString(ph.pid());
            row.uptime = extractSince(ph);
            // the chaos dev console, as the CLI connector puts it in the status (only with camel-chaos)
            row.chaos = (JsonObject) root.get("chaos");
            integrations.add(row);
        });
        integrations.sort(ORDER.comparator(sort));

        if (report) {
            printReports(integrations);
        } else {
            printRules(integrations);
        }
        return 0;
    }

    private void printRules(List<Row> integrations) {
        List<RuleRow> rows = new ArrayList<>();
        for (Row integration : integrations) {
            if (!integration.isOn()) {
                continue;
            }
            JsonArray rules = integration.chaos.getCollection("rules");
            if (rules != null) {
                for (Object o : rules) {
                    rows.add(new RuleRow(integration, (JsonObject) o));
                }
            }
        }
        if (jsonOutput) {
            printer().println(Jsoner.serialize(rows.stream().map(r -> {
                JsonObject jo = new JsonObject();
                jo.put("pid", JsonValues.pid(r.integration.pid));
                jo.put("name", r.integration.name);
                jo.put("id", r.rule.getString("id"));
                jo.put("version", r.rule.get("version"));
                jo.put("state", r.rule.getString("state"));
                jo.put("rule", r.rule.getString("rule"));
                if (r.rule.get("description") != null) {
                    jo.put("description", r.rule.getString("description"));
                }
                jo.put("hooks", r.rule.get("hooks"));
                jo.put("matches", r.rule.get("matches"));
                jo.put("fired", r.rule.get("fired"));
                jo.put("skipped", r.rule.get("skipped"));
                if (r.rule.get("endsIn") != null) {
                    jo.put("endsIn", r.rule.get("endsIn"));
                }
                if (r.rule.get("expectation") != null) {
                    jo.put("expectation", r.rule.get("expectation"));
                }
                if (r.rule.get("lifecycle") != null) {
                    jo.put("lifecycle", r.rule.get("lifecycle"));
                }
                if (r.rule.get("skippedReasons") != null) {
                    jo.put("skippedReasons", r.rule.get("skippedReasons"));
                }
                // the live state of the rule
                for (String key : LIVE_KEYS) {
                    if (r.rule.get(key) != null) {
                        jo.put(key, r.rule.get(key));
                    }
                }
                return jo;
            }).toList()));
            return;
        }
        if (rows.isEmpty()) {
            printNothing(integrations, false);
            return;
        }
        boolean notes = rows.stream().anyMatch(r -> !note(r.rule).isEmpty());
        boolean rates = rows.stream().anyMatch(r -> !rate(r.rule).isEmpty());
        boolean effects = rows.stream().anyMatch(r -> !effect(r.rule).isEmpty());
        printer().println(AsciiTable.getTable(AsciiTable.NO_BORDERS, rows, List.of(
                new Column().header("PID").headerAlign(HorizontalAlign.CENTER).with(r -> r.integration.pid),
                new Column().header("NAME").dataAlign(HorizontalAlign.LEFT).maxWidth(30, OverflowBehaviour.ELLIPSIS_RIGHT)
                        .with(r -> r.integration.name),
                new Column().header("ID").dataAlign(HorizontalAlign.LEFT).with(r -> r.rule.getString("id")),
                new Column().header("VER").headerAlign(HorizontalAlign.RIGHT).dataAlign(HorizontalAlign.RIGHT)
                        .with(r -> String.valueOf(r.rule.get("version"))),
                new Column().header("STATE").dataAlign(HorizontalAlign.LEFT).with(r -> r.rule.getString("state")),
                new Column().header("MATCHES").headerAlign(HorizontalAlign.RIGHT).dataAlign(HorizontalAlign.RIGHT)
                        .with(r -> String.valueOf(r.rule.get("matches"))),
                new Column().header("FIRED").headerAlign(HorizontalAlign.RIGHT).dataAlign(HorizontalAlign.RIGHT)
                        .with(r -> Long.toString(fired(r.rule))),
                new Column().header("SKIPPED").headerAlign(HorizontalAlign.RIGHT).dataAlign(HorizontalAlign.RIGHT)
                        .with(r -> String.valueOf(r.rule.get("skipped"))),
                new Column().header("RATE").visible(rates).headerAlign(HorizontalAlign.RIGHT)
                        .dataAlign(HorizontalAlign.RIGHT).with(r -> rate(r.rule)),
                new Column().header("LAST").headerAlign(HorizontalAlign.RIGHT).dataAlign(HorizontalAlign.RIGHT)
                        .with(r -> lastFired(r.rule)),
                new Column().header("ENDS IN").headerAlign(HorizontalAlign.RIGHT).dataAlign(HorizontalAlign.RIGHT)
                        .with(r -> endsIn(r.rule)),
                new Column().header("EFFECT").visible(effects).dataAlign(HorizontalAlign.LEFT)
                        .maxWidth(40, OverflowBehaviour.NEWLINE).with(r -> effect(r.rule)),
                new Column().header("NOTE").visible(notes).dataAlign(HorizontalAlign.LEFT)
                        .maxWidth(40, OverflowBehaviour.NEWLINE).with(r -> note(r.rule)),
                new Column().header("RULE").dataAlign(HorizontalAlign.LEFT).maxWidth(80, OverflowBehaviour.NEWLINE)
                        .with(r -> ruleText(r.rule)))));
    }

    private void printReports(List<Row> integrations) {
        if (jsonOutput) {
            JsonArray answer = new JsonArray();
            for (Row integration : integrations) {
                if (integration.isOn()) {
                    JsonObject jo = new JsonObject();
                    jo.put("pid", JsonValues.pid(integration.pid));
                    jo.put("name", integration.name);
                    jo.put("report", integration.chaos.get("report"));
                    answer.add(jo);
                }
            }
            printer().println(Jsoner.serialize(answer));
            return;
        }
        boolean any = false;
        for (Row integration : integrations) {
            JsonObject report = integration.isOn() ? (JsonObject) integration.chaos.get("report") : null;
            if (report == null) {
                continue;
            }
            if (any) {
                printer().println();
            }
            any = true;
            printReport(integration, report);
        }
        if (!any) {
            printNothing(integrations, true);
        }
    }

    private void printReport(Row integration, JsonObject report) {
        StringBuilder head = new StringBuilder();
        head.append(integration.name).append(" (pid ").append(integration.pid).append("): ")
                .append(report.getString("verdict"));
        if (!report.getBooleanOrDefault("final", true)) {
            head.append(" (not final: an expectation is pending)");
        }
        printer().println(head.toString());
        // where a given seed came from: camel.chaos.seed, or a scenario
        String seedFrom = report.getStringOrDefault("seedFrom",
                report.getBooleanOrDefault("seedGiven", false) ? "camel.chaos.seed" : null);
        printer().println("  seed: " + report.get("seed")
                          + (seedFrom != null ? " (" + seedFrom + ")" : " (picked at startup)"));
        printer().println("  lost: " + report.get("lost"));
        JsonArray reasons = report.getCollection("reasons");
        if (reasons != null) {
            for (Object reason : reasons) {
                printer().println("  FAIL: " + reason);
            }
        }
        JsonArray rules = report.getCollection("rules");
        if (rules != null && !rules.isEmpty()) {
            List<JsonObject> list = rules.stream().map(JsonObject.class::cast).toList();
            boolean notes = list.stream().anyMatch(r -> !note(r).isEmpty());
            boolean effects = list.stream().anyMatch(r -> !effect(r).isEmpty());
            printer().println(AsciiTable.getTable(AsciiTable.NO_BORDERS, list, List.of(
                    new Column().header("ID").dataAlign(HorizontalAlign.LEFT).with(r -> r.getString("id")),
                    new Column().header("VER").headerAlign(HorizontalAlign.RIGHT).dataAlign(HorizontalAlign.RIGHT)
                            .with(r -> String.valueOf(r.get("version"))),
                    new Column().header("STATE").dataAlign(HorizontalAlign.LEFT).with(r -> r.getString("state")),
                    new Column().header("MATCHES").headerAlign(HorizontalAlign.RIGHT).dataAlign(HorizontalAlign.RIGHT)
                            .with(r -> String.valueOf(r.get("matches"))),
                    new Column().header("FIRED").headerAlign(HorizontalAlign.RIGHT).dataAlign(HorizontalAlign.RIGHT)
                            .with(r -> Long.toString(fired(r))),
                    new Column().header("SKIPPED").headerAlign(HorizontalAlign.RIGHT).dataAlign(HorizontalAlign.RIGHT)
                            .with(r -> String.valueOf(r.get("skipped"))),
                    new Column().header("EXPECT").dataAlign(HorizontalAlign.LEFT).with(ListChaos::expectation),
                    new Column().header("EFFECT").visible(effects).dataAlign(HorizontalAlign.LEFT)
                            .maxWidth(40, OverflowBehaviour.NEWLINE).with(ListChaos::effect),
                    new Column().header("NOTE").visible(notes).dataAlign(HorizontalAlign.LEFT)
                            .maxWidth(40, OverflowBehaviour.NEWLINE).with(ListChaos::note),
                    new Column().header("RULE").dataAlign(HorizontalAlign.LEFT).maxWidth(80, OverflowBehaviour.NEWLINE)
                            .with(ListChaos::ruleText))));
        }
        JsonArray routes = report.getCollection("routes");
        if (routes != null && !routes.isEmpty()) {
            List<JsonObject> list = routes.stream().map(JsonObject.class::cast).toList();
            printer().println(AsciiTable.getTable(AsciiTable.NO_BORDERS, list, List.of(
                    new Column().header("ROUTE").dataAlign(HorizontalAlign.LEFT).with(ListChaos::routeName),
                    new Column().header("COMPLETED").headerAlign(HorizontalAlign.RIGHT).dataAlign(HorizontalAlign.RIGHT)
                            .with(r -> String.valueOf(r.get("completed"))),
                    new Column().header("FAILED").headerAlign(HorizontalAlign.RIGHT).dataAlign(HorizontalAlign.RIGHT)
                            .with(r -> String.valueOf(r.get("failed"))),
                    new Column().header("KEPT").headerAlign(HorizontalAlign.RIGHT).dataAlign(HorizontalAlign.RIGHT)
                            .with(r -> String.valueOf(r.get("failedKeptByConsumer"))),
                    new Column().header("HANDLED").headerAlign(HorizontalAlign.RIGHT).dataAlign(HorizontalAlign.RIGHT)
                            .with(r -> String.valueOf(r.get("handled"))),
                    new Column().header("REDELIVERIES").headerAlign(HorizontalAlign.RIGHT)
                            .dataAlign(HorizontalAlign.RIGHT)
                            .with(r -> String.valueOf(r.get("redeliveries"))))));
            if (list.stream().anyMatch(r -> r.getString("stubbedConsumer") != null)) {
                printer().println("  a stub does not read a kept message again, as the component it stands in for would");
            }
        }
        JsonArray recent = report.getCollection("recentFaults");
        if (recent != null && !recent.isEmpty()) {
            List<JsonObject> list = recent.stream().map(JsonObject.class::cast).toList();
            printer().println("  recent faults:");
            printer().println(AsciiTable.getTable(AsciiTable.NO_BORDERS, list, List.of(
                    new Column().header("AGO").headerAlign(HorizontalAlign.RIGHT).dataAlign(HorizontalAlign.RIGHT)
                            .with(r -> r.get("ago") instanceof Number n ? TimeUtils.printDuration(n.longValue()) : ""),
                    new Column().header("RULE").dataAlign(HorizontalAlign.LEFT).with(r -> r.getString("rule")),
                    new Column().header("FAULT").dataAlign(HorizontalAlign.LEFT).with(r -> r.getString("fault")),
                    new Column().header("HOOK").dataAlign(HorizontalAlign.LEFT)
                            .with(r -> r.getStringOrDefault("hook", "")),
                    new Column().header("ROUTE").dataAlign(HorizontalAlign.LEFT)
                            .with(r -> r.getStringOrDefault("route", "")),
                    new Column().header("AT").dataAlign(HorizontalAlign.LEFT)
                            .maxWidth(50, OverflowBehaviour.ELLIPSIS_RIGHT)
                            .with(r -> r.getStringOrDefault("endpoint", r.getStringOrDefault("step", ""))),
                    new Column().header("EXCHANGE").dataAlign(HorizontalAlign.LEFT)
                            .with(r -> r.getStringOrDefault("exchangeId", "")))));
        }
        printTried(report);
        printExploration(report);
    }

    /**
     * The exploration running now or the last one (CAMEL-26773): its time, the rules tried, the baseline before its
     * first rule, and its experiments (CAMEL-26774).
     */
    private void printExploration(JsonObject report) {
        JsonObject exploration = report.getMap("exploration");
        if (exploration == null) {
            return;
        }
        StringBuilder sb = new StringBuilder("  exploration: ");
        long budget = exploration.getLongOrDefault("budget", 0);
        if (exploration.getBooleanOrDefault("running", false)) {
            sb.append("running, ").append(TimeUtils.printDuration(exploration.getLongOrDefault("timeLeft", 0)))
                    .append(" left of ").append(TimeUtils.printDuration(budget));
        } else {
            sb.append("deadline".equals(exploration.getString("finishedBy")) ? "finished at the deadline" : "finished")
                    .append(" (").append(TimeUtils.printDuration(budget)).append(')');
        }
        String focus = exploration.getString("focus");
        if (focus != null) {
            sb.append(", focus: ").append(focus);
        }
        printer().println(sb.toString());
        List<Object> rules = exploration.getCollection("rules");
        printer().println("    rules tried: "
                          + (rules == null || rules.isEmpty()
                                  ? "none yet" : rules.stream().map(String::valueOf).collect(Collectors.joining(", "))));
        if (!exploration.containsKey("baselineAt")) {
            printer().println("    baseline: taken when the first rule is added");
        } else {
            printer().println(
                    "    baseline (before the first rule): " + routeCounts(exploration.getCollection("baseline")));
        }
        List<Object> experiments = exploration.getCollection("experiments");
        if (experiments != null && !experiments.isEmpty()) {
            printer().println("    experiments:");
            for (Object o : experiments) {
                printExperiment((JsonObject) o);
            }
        }
        summaryLines(exploration, "    ").forEach(printer()::println);
    }

    /**
     * The summary of an exploration (CAMEL-26807), as camel get chaos --report and camel cmd chaos-explore print it:
     * the experiments by verdict, the inconclusive ones by why and the loose passes, the distinct gaps, the experiments
     * that were refused, and the time; nothing before the first experiment, or from a camel-chaos without it.
     *
     * @param indent the indent of the lines
     */
    public static List<String> summaryLines(JsonObject exploration, String indent) {
        List<String> lines = new ArrayList<>();
        JsonObject summary = exploration.getMap("summary");
        if (summary == null
                || summary.getIntegerOrDefault("experiments", 0) == 0 && summary.getIntegerOrDefault("refused", 0) == 0) {
            return lines;
        }
        List<Object> refused = exploration.getCollection("refused");
        if (refused != null) {
            for (Object o : refused) {
                JsonObject r = (JsonObject) o;
                lines.add(indent + "refused at +" + TimeUtils.printDuration(r.getLongOrDefault("at", 0)) + ": "
                          + r.getString("reason"));
            }
        }
        int n = summary.getIntegerOrDefault("experiments", 0);
        StringBuilder sb = new StringBuilder(indent).append("summary: ").append(n)
                .append(n == 1 ? " experiment: " : " experiments: ").append(summary.getIntegerOrDefault("pass", 0))
                .append(" PASS");
        int loose = summary.getIntegerOrDefault("loosePass", 0);
        if (loose > 0) {
            sb.append(" (").append(loose).append(" loose)");
        }
        sb.append(", ").append(summary.getIntegerOrDefault("fail", 0)).append(" FAIL, ")
                .append(summary.getIntegerOrDefault("inconclusive", 0)).append(" INCONCLUSIVE");
        JsonObject why = summary.getMap("inconclusiveBy");
        if (why != null && !why.isEmpty()) {
            StringJoiner sj = new StringJoiner(", ", " (", ")");
            why.forEach((kind, count) -> sj.add(count + " " + reasonWords(kind)));
            sb.append(sj);
        }
        int open = summary.getIntegerOrDefault("open", 0);
        if (open > 0) {
            sb.append(", ").append(open).append(" open");
        }
        List<Object> gaps = summary.getCollection("gaps");
        int gapCount = gaps != null ? gaps.size() : 0;
        sb.append("; ").append(gapCount).append(gapCount == 1 ? " gap" : " gaps");
        int refusedCount = summary.getIntegerOrDefault("refused", 0);
        if (refusedCount > 0) {
            sb.append(", ").append(refusedCount).append(" refused");
        }
        if (summary.get("telling") instanceof Number telling) {
            sb.append("; telling ").append(Math.round(telling.doubleValue() * 100)).append('%');
        }
        sb.append("; ").append(TimeUtils.printDuration(summary.getLongOrDefault("budgetUsed", 0))).append(" used");
        if (summary.get("inExperimentsShare") instanceof Number share) {
            sb.append(", ").append(Math.round(share.doubleValue() * 100)).append("% of it in experiments");
        }
        lines.add(sb.toString());
        if (gapCount > 0) {
            StringJoiner sj = new StringJoiner(", ");
            for (Object o : gaps) {
                JsonObject g = (JsonObject) o;
                List<Object> numbers = g.getCollection("experiments");
                sj.add(g.getString("gap") + " (" + (numbers.size() == 1 ? "experiment " : "experiments ")
                       + numbers.stream().map(String::valueOf).collect(Collectors.joining(", ")) + ")");
            }
            lines.add(indent + "gaps: " + sj);
        }
        return lines;
    }

    private static String reasonWords(String kind) {
        return switch (String.valueOf(kind)) {
            case "neverFired" -> "never fired";
            case "noMessages" -> "no messages";
            case "uncountedFailures" -> "failures not counted";
            case "notDecided" -> "not decided";
            default -> kind;
        };
    }

    /** An experiment: its verdict and hypothesis, its rules, its expectations, and what the routes did meanwhile. */
    private void printExperiment(JsonObject experiment) {
        experimentLines(experiment, "      ").forEach(printer()::println);
    }

    /**
     * The lines of an experiment, as camel get chaos --report and camel cmd chaos-experiment print it: its verdict and
     * hypothesis, its rules and how long it ran, its expectations, what the routes did meanwhile, and its note.
     *
     * @param indent the indent of the first line; the others are indented two more
     */
    public static List<String> experimentLines(JsonObject experiment, String indent) {
        List<String> lines = new ArrayList<>();
        StringBuilder sb = new StringBuilder(indent).append(experiment.getIntegerOrDefault("number", 0)).append(' ')
                .append(experiment.getString("verdict"));
        String hypothesis = experiment.getString("hypothesis");
        if (hypothesis != null) {
            sb.append("  ").append(hypothesis);
        }
        List<Object> rules = experiment.getCollection("rules");
        sb.append(" (").append(rules == null ? "" : rules.stream().map(String::valueOf).collect(Collectors.joining(", ")))
                .append(", ");
        String elapsed = TimeUtils.printDuration(experiment.getLongOrDefault("elapsed", 0));
        if (experiment.getBooleanOrDefault("open", false)) {
            sb.append("running for ").append(elapsed);
        } else {
            String by = experiment.getString("endedBy");
            sb.append("deadline".equals(by)
                    ? "ended at the deadline" : "finished".equals(by) ? "ended with the exploration" : "ended")
                    .append(" after ").append(elapsed);
        }
        lines.add(sb.append(')').toString());
        String more = indent + "  ";
        List<Object> expectations = experiment.getCollection("expectations");
        if (expectations != null) {
            for (Object o : expectations) {
                JsonObject x = (JsonObject) o;
                lines.add(more + "expect " + x.getString("expect") + ": " + x.getString("state") + ", "
                          + x.getString("value")
                          + (x.getBooleanOrDefault("loose", false)
                                  ? " (loose: the counts start with the experiment, so 0 is the bound)" : ""));
            }
        }
        String reason = experiment.getString("reason");
        if (reason != null) {
            lines.add(more + "inconclusive: " + reason);
        }
        if (experiment.getBooleanOrDefault("loosePass", false)) {
            lines.add(more + "loose pass: it held only by loose expectations");
        }
        long lost = experiment.getLongOrDefault("lostAtDeadLetterChannel", 0);
        if (lost > 0) {
            lines.add(more + "lost at the dead letter channel: " + lost + (lost == 1 ? " message" : " messages")
                      + ", handled there without being delivered");
        }
        JsonObject alsoFailed = (JsonObject) experiment.get("alsoFailed");
        if (alsoFailed != null && !alsoFailed.isEmpty()) {
            StringJoiner also = new StringJoiner(", ");
            alsoFailed.forEach((route, n) -> also.add(route + " " + n));
            lines.add(more + "also failed, in no expectation: " + also);
        }
        List<Object> routes = experiment.getCollection("routes");
        if (routes != null && !routes.isEmpty()) {
            lines.add(more + "routes: " + routeCounts(routes));
        }
        String note = experiment.getString("note");
        if (note != null) {
            lines.add(more + "note: " + note);
        }
        return lines;
    }

    private static String routeCounts(List<Object> routes) {
        StringJoiner sj = new StringJoiner(", ");
        if (routes != null) {
            for (Object o : routes) {
                JsonObject route = (JsonObject) o;
                sj.add(route.getString("route") + " " + route.getLongOrDefault("completed", 0) + " completed, "
                       + route.getLongOrDefault("failed", 0) + " failed");
            }
        }
        return sj.length() == 0 ? "no exchanges" : sj.toString();
    }

    /**
     * What has been tried per route (CAMEL-26728): a row per kind of fault, with the rules, the faults in the route and
     * how the exchanges came out, and the kinds the suggestions offer that no rule tried yet.
     */
    private void printTried(JsonObject report) {
        JsonArray tried = report.getCollection("tried");
        if (tried == null || tried.isEmpty()) {
            return;
        }
        List<String[]> rows = new ArrayList<>();
        for (Object o : tried) {
            JsonObject route = (JsonObject) o;
            JsonArray kinds = route.getCollection("kinds");
            if (kinds != null) {
                for (Object k : kinds) {
                    JsonObject kind = (JsonObject) k;
                    List<Object> rules = kind.getCollection("rules");
                    List<Object> expectations = kind.getCollection("expectations");
                    rows.add(new String[] {
                            route.getString("route"), kind.getString("kind"),
                            rules != null ? rules.stream().map(String::valueOf).collect(Collectors.joining(", ")) : "",
                            String.valueOf(kind.get("fired")),
                            kind.get("recovered") + " recovered, " + kind.get("handled") + " handled, " + kind.get("failed")
                                                               + " failed"
                                                               + (expectations != null && !expectations.isEmpty()
                                                                       ? "; expect "
                                                                         + expectations.stream().map(String::valueOf)
                                                                                 .collect(Collectors.joining(", "))
                                                                       : "") });
                }
            }
            List<Object> notTried = route.getCollection("notTried");
            if (notTried != null && !notTried.isEmpty()) {
                rows.add(new String[] {
                        route.getString("route"),
                        notTried.stream().map(String::valueOf).collect(Collectors.joining(", ")), "", "", "not tried yet" });
            }
        }
        printer().println("  tried, per route:");
        printer().println(AsciiTable.getTable(AsciiTable.NO_BORDERS, rows, List.of(
                new Column().header("ROUTE").dataAlign(HorizontalAlign.LEFT).with(r -> r[0]),
                new Column().header("KIND").dataAlign(HorizontalAlign.LEFT).maxWidth(40, OverflowBehaviour.NEWLINE)
                        .with(r -> r[1]),
                new Column().header("RULES").dataAlign(HorizontalAlign.LEFT).with(r -> r[2]),
                new Column().header("FIRED").headerAlign(HorizontalAlign.RIGHT).dataAlign(HorizontalAlign.RIGHT)
                        .with(r -> r[3]),
                new Column().header("OUTCOME").dataAlign(HorizontalAlign.LEFT).maxWidth(60, OverflowBehaviour.NEWLINE)
                        .with(r -> r[4]))));
    }

    /**
     * Without a rule to show, says why on stderr, so the output stays empty: for each integration where chaos is off
     * the reason, for each one where it is on that it has no rules, and when no integration has camel-chaos at all,
     * that.
     */
    private void printNothing(List<Row> integrations, boolean report) {
        boolean any = false;
        for (Row integration : integrations) {
            if (integration.chaos == null) {
                continue;
            }
            any = true;
            String prefix = integration.name + " (pid " + integration.pid + "): ";
            if (!integration.isOn()) {
                printer().printDiagnostic(prefix + integration.chaos.getStringOrDefault("reason", "chaos is off"));
            } else if (!report) {
                printer().printDiagnostic(prefix + "no chaos rules (add one with camel cmd chaos-add)");
            }
        }
        if (!any && !integrations.isEmpty()) {
            printer().printDiagnostic("No running integration has camel-chaos: run it with camel run --chaos");
        }
    }

    /**
     * What a person should know about a rule, besides its counts: when a rule that waits starts, the bursts of a
     * {@code rate=burst:} rule, what a lifecycle rule did to its route (in which round of {@code repeat=}), and why the
     * rule did nothing when it was skipped.
     */
    static String note(JsonObject rule) {
        StringJoiner sj = new StringJoiner("; ");
        if (rule.get("startsIn") instanceof Number n) {
            sj.add("starts in " + TimeUtils.printDuration(n.longValue()));
        }
        if (rule.get("burstEndsIn") instanceof Number n) {
            sj.add("in a burst for " + TimeUtils.printDuration(n.longValue()));
        } else if (rule.get("nextBurstIn") instanceof Number n) {
            sj.add("next burst in " + TimeUtils.printDuration(n.longValue()));
        }
        if (rule.get("lifecycle") instanceof JsonObject l) {
            String state = l.getString("state");
            // a route, or a service of camel infra (CAMEL-26806)
            String target = l.getString("service") != null
                    ? "service " + l.getString("service") : "route " + l.getString("route");
            StringBuilder sb = new StringBuilder(target).append(' ').append(state);
            if (l.get("repeat") instanceof Number repeat && l.get("round") instanceof Number round
                    && round.intValue() > 0) {
                sb.append(" (round ").append(round).append(" of ").append(repeat).append(')');
            }
            if (l.get("actsIn") instanceof Number n) {
                sb.append(", acts in ").append(TimeUtils.printDuration(n.longValue()));
            } else if (l.get("backIn") instanceof Number n) {
                sb.append(", back in ").append(TimeUtils.printDuration(n.longValue()));
            } else if ("back".equals(state) && l.get("downAt") instanceof Number down
                    && l.get("backAt") instanceof Number back) {
                sb.append(" after ").append(TimeUtils.printDuration(back.longValue() - down.longValue()));
            }
            if (l.getString("reason") != null) {
                sb.append(": ").append(l.getString("reason"));
            }
            sj.add(sb);
        }
        if (rule.get("skippedReasons") instanceof Map<?, ?> reasons && rule.get("lifecycle") == null) {
            reasons.forEach((reason, count) -> sj.add("skipped " + count + ": " + reason));
        }
        return sj.toString();
    }

    /** The route of the report, and the component its consumer is a stub of (camel run --stub). */
    static String routeName(JsonObject route) {
        String stub = route.getString("stubbedConsumer");
        return route.getString("route") + (stub != null ? " (stub of " + stub + ")" : "");
    }

    /** The rule, and below it the rule in plain words (an integration before Camel 4.24 has none). */
    static String ruleText(JsonObject rule) {
        String text = rule.getString("rule");
        String words = rule.getString("description");
        return words != null && !words.isBlank() ? text + "\n" + words : text;
    }

    private static long fired(JsonObject rule) {
        long total = 0;
        if (rule.get("fired") instanceof Map<?, ?> fired) {
            for (Object value : fired.values()) {
                if (value instanceof Number n) {
                    total += n.longValue();
                }
            }
        }
        return total;
    }

    /** The observed rate of a rule next to its own, such as {@code 4.8% of 5%}, for a rule with a rate below 100%. */
    static String rate(JsonObject rule) {
        if (rule.get("rate") instanceof Number rate && rate.doubleValue() < 1.0d
                && rule.get("observedRate") instanceof Number observed) {
            return percent(observed.doubleValue()) + " of " + percent(rate.doubleValue());
        }
        return "";
    }

    private static String percent(double share) {
        double tenths = Math.round(share * 1000) / 10.0d;
        return (tenths == Math.rint(tenths) ? Long.toString((long) tenths) : Double.toString(tenths)) + "%";
    }

    private static String lastFired(JsonObject rule) {
        return rule.get("lastFiredAgo") instanceof Number n ? TimeUtils.printDuration(n.longValue()) + " ago" : "";
    }

    /**
     * What the faults of a rule did to the exchanges, such as {@code 10 recovered, 2 handled, 1 in flight}; the counts
     * that are 0 are left out.
     */
    static String effect(JsonObject rule) {
        if (!(rule.get("effect") instanceof JsonObject e)) {
            return "";
        }
        StringJoiner sj = new StringJoiner(", ");
        for (String[] key : new String[][] {
                { "completed", "completed" }, { "recovered", "recovered" }, { "handled", "handled" },
                { "failed", "failed" }, { "inFlight", "in flight" } }) {
            if (e.get(key[0]) instanceof Number n && n.longValue() > 0) {
                sj.add(n + " " + key[1]);
            }
        }
        return sj.toString();
    }

    private static String endsIn(JsonObject rule) {
        return rule.get("endsIn") instanceof Number n ? TimeUtils.printDuration(n.longValue()) : "";
    }

    private static String expectation(JsonObject rule) {
        if (!(rule.get("expectation") instanceof JsonObject e)) {
            return "";
        }
        // orders:100 counts completed exchanges (at least that many); orders:handled<=0 names its kind and op
        String kind = e.getStringOrDefault("kind", "completed");
        String op = e.getStringOrDefault("op", ">=");
        Object value = e.get("value") != null ? e.get("value") : e.get("completed");
        StringBuilder sb = new StringBuilder();
        String spec = e.getString("spec");
        if (spec != null) {
            // as the rule writes it, such as orders:meanTime<=2s or orders->shipping:lost<=0 (CAMEL-26726)
            sb.append(spec);
        } else {
            sb.append(e.getString("route")).append(':');
            if (!"completed".equals(kind) || !">=".equals(op)) {
                sb.append(kind).append(op);
            }
            sb.append(e.get("count"));
        }
        sb.append(' ').append(e.getString("outcome")).append(" (");
        if (("meanTime".equals(kind) || "maxTime".equals(kind)) && value instanceof Number n) {
            // a time in milliseconds
            sb.append(TimeUtils.printDuration(n.longValue())).append(' ').append(kind);
        } else {
            sb.append(value).append(' ').append(kind);
        }
        if (e.get("timeLeft") instanceof Number n) {
            sb.append(", ").append(TimeUtils.printDuration(n.longValue())).append(" left");
        }
        return sb.append(')').toString();
    }

    private static class Row {
        String pid;
        String name;
        long uptime;
        JsonObject chaos;

        boolean isOn() {
            return chaos != null && chaos.getBooleanOrDefault("enabled", false);
        }
    }

    private record RuleRow(Row integration, JsonObject rule) {
    }
}
