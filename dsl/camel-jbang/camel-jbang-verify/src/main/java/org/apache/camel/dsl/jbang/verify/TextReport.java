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
package org.apache.camel.dsl.jbang.verify;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.dsl.jbang.verify.Result.Verdict;

/**
 * The text output of a check, in the layout of "Using it" in {@code design/verify.adoc}: the routes, the models, what
 * is assumed and the bounds; a verdict per property checked and the guarantee; the story of each property that fails;
 * and the guarantee with the other settings of the steps that have them. For a repository that may be persistent or in
 * memory, the verdicts and the guarantee are the worse of the two answers, and each answer is printed with the other
 * settings.
 */
public final class TextReport {

    private static final String INDENT = " ".repeat(9);

    private TextReport() {
    }

    public static String render(VerifyRoute route, Bounds bounds) {
        return render(VerifyIntegration.of(route), bounds);
    }

    public static String render(VerifyIntegration integration, Bounds bounds) {
        return render(integration, bounds, Set.of(Property.values()));
    }

    /**
     * The report, with the verdict lines and the stories of the given properties only, as {@code --check} asks.
     */
    public static String render(VerifyIntegration integration, Bounds bounds, Set<Property> check) {
        return render(Report.check(integration, bounds), check);
    }

    static String render(Report checked, Set<Property> check) {
        Result result = checked.result();
        List<String> out = new ArrayList<>();
        field(out, checked.routes().size() == 1 ? "Route" : "Routes", checked.routes());
        field(out, "Models", List.of(checked.models()));
        field(out, "Assumed", checked.assumed());
        field(out, "Limits", result.limitations());
        field(out, "Bounds", List.of(checked.bounds().text(checked.noun())));
        out.add("");
        List<Property> failed = new ArrayList<>();
        for (Property property : result.properties()) {
            if (!check.contains(property)) {
                continue;
            }
            Verdict verdict = result.verdict(property);
            out.add(String.format("%-20s%-9s%s", property.title(), word(verdict), text(verdict, result)));
            if (verdict == Verdict.FAILED) {
                failed.add(property);
            }
        }
        boolean guarantee = Report.guarantee(check);
        if (guarantee) {
            out.add("");
            out.addAll(Story.wrap(
                    "Guarantee: " + result.guarantee() + ". " + Story.capitalize(result.explanation()) + ".", "", ""));
        }
        for (Property property : failed) {
            out.add("");
            String condition = result.condition(property) != null ? " (" + result.condition(property) + ")" : "";
            out.add((failed.size() == 1 ? "How it happens" : "How " + property.title() + " fails") + condition + ":");
            out.addAll(result.story(property));
        }
        if (check.contains(Property.NO_DEADLOCK) && !result.timedOut().isEmpty()) {
            out.add("");
            out.add("How NoDeadlock holds by the timeouts:");
            out.addAll(result.timedOut());
        }
        if (guarantee) {
            otherSettings(out, checked.settings());
        }
        return String.join("\n", out) + "\n";
    }

    private static void otherSettings(List<String> out, List<Map.Entry<String, Result>> settings) {
        if (settings.isEmpty()) {
            return;
        }
        // the labels in a column, at least 20 wide
        int width = Math.max(20, settings.stream().mapToInt(e -> e.getKey().length()).max().orElse(0) + 1);
        out.add("");
        out.add("Other settings, same bounds:");
        for (Map.Entry<String, Result> setting : settings) {
            Result other = setting.getValue();
            out.addAll(Story.wrap(other.guarantee() + ": " + other.explanation(),
                    "  " + String.format("%-" + width + "s", setting.getKey()), " ".repeat(width + 2)));
        }
    }

    private static void field(List<String> out, String name, List<String> entries) {
        for (int i = 0; i < entries.size(); i++) {
            out.addAll(Story.wrap(entries.get(i), i == 0 ? String.format("%-9s", name) : INDENT, INDENT));
        }
    }

    static String word(Verdict verdict) {
        return switch (verdict) {
            case OK -> "ok";
            case FAILED -> "FAILED";
            case UNKNOWN -> "unknown";
            case NOT_CHECKED -> "n/a";
        };
    }

    static String text(Verdict verdict, Result result) {
        return switch (verdict) {
            case OK -> "no counterexample within these bounds";
            case FAILED -> "counterexample below";
            case UNKNOWN -> "the state limit of " + result.stateLimit() + " states was reached, so there is no verdict";
            case NOT_CHECKED -> "not checked: " + result.notCheckedReason() + " (see Limits)";
        };
    }
}
