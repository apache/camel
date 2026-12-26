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
package org.apache.camel.component.chaos;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * The journal of an exploration (CAMEL-26773): an agent tries chaos rules on the integration for a time it was given,
 * and camel-chaos keeps what it did, so the report, the CLI and the TUI read it, and it survives the agent losing its
 * context. camel-chaos also enforces the time: a rule added while it runs ends at the deadline at the latest, and at
 * the deadline the rules are removed and the exploration is finished, whatever the agent does.
 * <p>
 * It has the baseline, the counts per route when it started, so the failures that were there before are not blamed on
 * chaos, the rules added while it ran, and its experiments (CAMEL-26774): a hypothesis and the rules that test it, one
 * at a time. The manager guards it with its lock.
 */
final class ChaosExploration {

    static final long DEFAULT_BUDGET = 10 * 60_000L;
    static final long MIN_BUDGET = 10_000L;
    static final long MAX_BUDGET = 2 * 60 * 60_000L;
    // the most refused experiments it keeps (the count goes on)
    static final int MAX_REFUSED = 50;

    /** How an exploration finished. */
    enum Finish {
        // finished before the deadline (finishExploration)
        FINISHED("finished"),
        // the time was up
        DEADLINE("deadline");

        final String key;

        Finish(String key) {
            this.key = key;
        }
    }

    final long startedAt;
    final long budget;
    final long deadline;
    final String focus;
    // the counts per route before its first rule (the run without faults), taken when the first rule is added:
    // completed, failed, kept by the consumer, handled, redeliveries
    private final Map<String, long[]> baseline = new LinkedHashMap<>();
    private long baselineAt;
    // the report was reset while it ran: the counts of the routes started again from zero
    private boolean baselineReset;
    // the ids of the rules added while it ran (a changed rule keeps its id)
    private final List<String> rules = new ArrayList<>();
    // the experiments, the open one last
    private final List<ChaosExperiment> experiments = new ArrayList<>();
    private long finishedAt;
    private Finish finishedBy;
    private int removed;
    // the experiments that were refused while it ran, as they did not begin (CAMEL-26807): the first MAX_REFUSED,
    // and how many in all
    private final List<JsonObject> refused = new ArrayList<>();
    private int refusedCount;

    ChaosExploration(long startedAt, long budget, String focus) {
        this.startedAt = startedAt;
        this.budget = budget;
        this.deadline = startedAt + budget;
        this.focus = focus != null && !focus.isBlank() ? focus.strip() : null;
    }

    boolean isRunning() {
        return finishedBy == null;
    }

    /** A rule added while it runs: the first one takes the baseline, the counts of the run without faults. */
    void ruleAdded(String id, Map<String, ChaosManager.RouteCounts> counts, long now) {
        if (baselineAt == 0) {
            baselineAt = now;
            counts.forEach((route, c) -> baseline.put(route, new long[] {
                    c.completed.sum(), c.failed.sum(), c.failedKept.sum(), c.handled.sum(), c.redeliveries.sum() }));
        }
        if (!rules.contains(id)) {
            rules.add(id);
        }
    }

    /** The counts of the routes were reset (a scenario was loaded): the baseline is zero from now on. */
    void reportReset() {
        baseline.clear();
        baselineReset = true;
        ChaosExperiment open = openExperiment();
        if (open != null) {
            open.reportReset();
        }
    }

    /** The experiment that is open, or null. */
    ChaosExperiment openExperiment() {
        ChaosExperiment last = experiments.isEmpty() ? null : experiments.get(experiments.size() - 1);
        return last != null && last.isOpen() ? last : null;
    }

    /** Begins an experiment with the rules just added for it (and taken in the rules tried). */
    ChaosExperiment beginExperiment(
            String hypothesis, List<String> ruleIds, Map<String, ChaosManager.RouteCounts> counts, long now) {
        ChaosExperiment experiment = new ChaosExperiment(experiments.size() + 1, hypothesis, ruleIds, counts, now);
        experiments.add(experiment);
        return experiment;
    }

    int experimentCount() {
        return experiments.size();
    }

    /** An experiment was refused while it ran (it did not begin), with the reason. */
    void refused(String hypothesis, String rules, String reason, long now) {
        refusedCount++;
        if (refused.size() < MAX_REFUSED) {
            JsonObject jo = new JsonObject();
            jo.put("at", now - startedAt);
            if (hypothesis != null && !hypothesis.isBlank()) {
                jo.put("hypothesis", hypothesis.strip());
            }
            jo.put("rules", rules);
            jo.put("reason", reason);
            refused.add(jo);
        }
    }

    void finished(long now, Finish by, int removedRules) {
        finishedAt = now;
        finishedBy = by;
        removed = removedRules;
    }

    JsonObject toJson(long now) {
        return toJson(now, id -> null, Map.of());
    }

    /**
     * As JSON, with the experiments: the rules of an open one are looked up by their id, and the counts of the routes
     * now give what it did so far.
     */
    JsonObject toJson(long now, Function<String, ChaosRule> rule, Map<String, ChaosManager.RouteCounts> counts) {
        JsonObject jo = new JsonObject();
        jo.put("running", isRunning());
        jo.put("startedAt", startedAt);
        jo.put("budget", budget);
        jo.put("deadline", deadline);
        if (isRunning()) {
            jo.put("timeLeft", Math.max(0, deadline - now));
        }
        if (focus != null) {
            jo.put("focus", focus);
        }
        if (baselineAt > 0) {
            jo.put("baselineAt", baselineAt);
        }
        JsonArray list = new JsonArray();
        baseline.forEach((route, c) -> {
            JsonObject r = new JsonObject();
            r.put("route", route);
            r.put("completed", c[0]);
            r.put("failed", c[1]);
            r.put("failedKeptByConsumer", c[2]);
            r.put("handled", c[3]);
            r.put("redeliveries", c[4]);
            list.add(r);
        });
        jo.put("baseline", list);
        if (baselineReset) {
            jo.put("baselineReset", true);
        }
        jo.put("rules", new JsonArray(rules));
        if (!isRunning()) {
            jo.put("finishedAt", finishedAt);
            jo.put("finishedBy", finishedBy.key);
            jo.put("removed", removed);
        }
        JsonArray tried = new JsonArray();
        for (ChaosExperiment experiment : experiments) {
            tried.add(experiment.toJson(rule, counts, now));
        }
        jo.put("experiments", tried);
        if (!refused.isEmpty()) {
            jo.put("refused", new JsonArray(refused));
        }
        jo.put("summary", summary(tried, now));
        return jo;
    }

    /**
     * The summary of the exploration (CAMEL-26807): the facts to compare explorations by (one model with another, a run
     * with the last one), with no weighted score. The experiments by verdict and the inconclusive ones by why, the
     * passes that rest on loose expectations only, the distinct gaps that the failures found (one gap found twice
     * counts once), the experiments that were refused, the time used and the share of it in experiments, and the share
     * of the experiments that told something: a FAIL, or a PASS that is not loose.
     */
    JsonObject summary(JsonArray tried, long now) {
        int pass = 0;
        int fail = 0;
        int inconclusive = 0;
        int open = 0;
        int loosePass = 0;
        long inExperiments = 0;
        Map<String, Integer> why = new LinkedHashMap<>();
        // the gaps, in the order found, with the experiments that found them
        Map<String, List<Integer>> gaps = new LinkedHashMap<>();
        for (Object o : tried) {
            JsonObject e = (JsonObject) o;
            inExperiments += e.getLongOrDefault("elapsed", 0);
            switch (e.getString("verdict")) {
                case ChaosExperiment.PASS -> {
                    pass++;
                    if (e.getBooleanOrDefault("loosePass", false)) {
                        loosePass++;
                    }
                }
                case ChaosExperiment.FAIL -> {
                    fail++;
                    List<Object> found = e.getCollection("gaps");
                    for (Object g : found != null ? found : List.of()) {
                        gaps.computeIfAbsent(String.valueOf(g), k -> new ArrayList<>()).add(e.getInteger("number"));
                    }
                }
                case ChaosExperiment.INCONCLUSIVE -> {
                    inconclusive++;
                    why.merge(e.getString("reasonKind"), 1, Integer::sum);
                }
                default -> open++;
            }
        }
        JsonObject jo = new JsonObject();
        jo.put("experiments", tried.size());
        jo.put("pass", pass);
        jo.put("fail", fail);
        jo.put("inconclusive", inconclusive);
        if (open > 0) {
            jo.put("open", open);
        }
        jo.put("inconclusiveBy", new JsonObject(why));
        jo.put("loosePass", loosePass);
        JsonArray list = new JsonArray();
        gaps.forEach((gap, numbers) -> {
            JsonObject g = new JsonObject();
            g.put("gap", gap);
            g.put("experiments", new JsonArray(numbers));
            list.add(g);
        });
        jo.put("gaps", list);
        jo.put("refused", refusedCount);
        long used = (isRunning() ? now : finishedAt) - startedAt;
        jo.put("budgetUsed", used);
        jo.put("inExperiments", inExperiments);
        if (used > 0) {
            jo.put("inExperimentsShare", Math.min(1d, (double) inExperiments / used));
        }
        int decided = pass + fail + inconclusive;
        if (decided > 0) {
            // the experiments that told something, of those that ended
            jo.put("telling", (double) (fail + pass - loosePass) / decided);
        }
        return jo;
    }

    int ruleCount() {
        return rules.size();
    }

    String text(long now) {
        return text(now, id -> null, Map.of());
    }

    String text(long now, Function<String, ChaosRule> rule, Map<String, ChaosManager.RouteCounts> counts) {
        StringBuilder sb = new StringBuilder();
        appendText(sb, now);
        JsonArray tried = new JsonArray();
        if (!experiments.isEmpty()) {
            sb.append("\n    experiments:");
            for (ChaosExperiment experiment : experiments) {
                sb.append(experiment.text(rule, counts, now));
                tried.add(experiment.toJson(rule, counts, now));
            }
        }
        for (JsonObject r : refused) {
            sb.append("\n    refused at +").append(ChaosRuleParser.printTime(r.getLong("at"))).append(": ")
                    .append(r.getString("reason"));
        }
        if (refusedCount > refused.size()) {
            sb.append("\n    refused: ").append(refusedCount - refused.size()).append(" more");
        }
        if (!experiments.isEmpty() || refusedCount > 0) {
            sb.append(summaryText(summary(tried, now)));
        }
        return sb.toString();
    }

    /** The summary in a line, and a line of the gaps, as the report prints them. */
    static String summaryText(JsonObject summary) {
        StringBuilder sb = new StringBuilder("\n    summary: ");
        int n = summary.getInteger("experiments");
        sb.append(n).append(n == 1 ? " experiment: " : " experiments: ").append(summary.getInteger("pass")).append(" PASS");
        int loose = summary.getInteger("loosePass");
        if (loose > 0) {
            sb.append(" (").append(loose).append(" loose)");
        }
        sb.append(", ").append(summary.getInteger("fail")).append(" FAIL, ").append(summary.getInteger("inconclusive"))
                .append(" INCONCLUSIVE");
        JsonObject why = (JsonObject) summary.get("inconclusiveBy");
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
        int refusedCount = summary.getInteger("refused");
        if (refusedCount > 0) {
            sb.append(", ").append(refusedCount).append(" refused");
        }
        if (summary.get("telling") instanceof Number telling) {
            sb.append("; telling ").append(Math.round(telling.doubleValue() * 100)).append('%');
        }
        sb.append("; ").append(ChaosRuleParser.printTime(summary.getLong("budgetUsed"))).append(" used");
        if (summary.get("inExperimentsShare") instanceof Number share) {
            sb.append(", ").append(Math.round(share.doubleValue() * 100)).append("% of it in experiments");
        }
        if (gapCount > 0) {
            StringJoiner sj = new StringJoiner(", ");
            for (Object o : gaps) {
                JsonObject g = (JsonObject) o;
                List<Object> numbers = g.getCollection("experiments");
                sj.add(g.getString("gap") + " (" + (numbers.size() == 1 ? "experiment " : "experiments ")
                       + numbers.stream().map(String::valueOf).collect(Collectors.joining(", ")) + ")");
            }
            sb.append("\n    gaps: ").append(sj);
        }
        return sb.toString();
    }

    private static String reasonWords(String kind) {
        return switch (kind == null ? "" : kind) {
            case ChaosExperiment.NEVER_FIRED_KIND -> "never fired";
            case ChaosExperiment.NO_MESSAGES_KIND -> "no messages";
            case ChaosExperiment.UNCOUNTED_FAILURES_KIND -> "failures not counted";
            case ChaosExperiment.NOT_DECIDED_KIND -> "not decided";
            default -> String.valueOf(kind);
        };
    }

    void appendText(StringBuilder sb, long now) {
        sb.append("\n  exploration: ");
        if (isRunning()) {
            sb.append("running, ").append(ChaosRuleParser.printTime(Math.max(0, deadline - now))).append(" left of ")
                    .append(ChaosRuleParser.printTime(budget));
        } else {
            sb.append(finishedBy == Finish.DEADLINE ? "finished at the deadline" : "finished")
                    .append(" after ").append(ChaosRuleParser.printTime(finishedAt - startedAt)).append(" of ")
                    .append(ChaosRuleParser.printTime(budget));
            if (removed > 0) {
                sb.append(", ").append(removed).append(removed == 1 ? " rule removed" : " rules removed");
            }
        }
        if (focus != null) {
            sb.append(" (focus: ").append(focus).append(')');
        }
        sb.append("\n    rules tried: ").append(rules.isEmpty() ? "none yet" : String.join(", ", rules));
        StringJoiner sj = new StringJoiner(", ");
        baseline.forEach((route, c) -> sj.add(route + " " + c[0] + " completed, " + c[1] + " failed"));
        sb.append("\n    baseline: ");
        if (baselineAt == 0) {
            sb.append("taken when the first rule is added");
        } else {
            sb.append(sj.length() == 0 ? "no exchanges" : sj.toString()).append(" in the ")
                    .append(ChaosRuleParser.printTime(baselineAt - startedAt)).append(" before the first rule");
        }
        if (baselineReset) {
            sb.append(" (the report was reset while it ran)");
        }
    }
}
