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
import java.util.LinkedHashSet;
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
        Program program = new Program(integration, bounds, Map.of());
        Result result = Verifier.check(integration, bounds);
        List<String> out = new ArrayList<>();
        List<String> routes = integration.routes().stream().map(VerifyRoute::text).toList();
        field(out, routes.size() == 1 ? "Route" : "Routes", routes);
        field(out, "Models", List.of(models(program)));
        // distinct: the file consumer and an idempotent consumer may name the same repository
        field(out, "Assumed", program.models().stream().flatMap(m -> m.assumptions().stream()).distinct().toList());
        field(out, "Limits", result.limitations());
        field(out, "Bounds", List.of(bounds.text(program.input().noun())));
        out.add("");
        List<Property> failed = new ArrayList<>();
        for (Property property : result.properties()) {
            Verdict verdict = result.verdict(property);
            out.add(String.format("%-20s%-9s%s", property.title(), word(verdict), text(verdict, result)));
            if (verdict == Verdict.FAILED) {
                failed.add(property);
            }
        }
        out.add("");
        out.addAll(Story.wrap(
                "Guarantee: " + result.guarantee() + ". " + Story.capitalize(result.explanation()) + ".", "", ""));
        for (Property property : failed) {
            out.add("");
            String condition = result.condition(property) != null ? " (" + result.condition(property) + ")" : "";
            out.add((failed.size() == 1 ? "How it happens" : "How " + property.title() + " fails") + condition + ":");
            out.addAll(result.story(property));
        }
        if (!result.timedOut().isEmpty()) {
            out.add("");
            out.add("How NoDeadlock holds by the timeouts:");
            out.addAll(result.timedOut());
        }
        if (result.verdict(Property.NO_LOSS) != Verdict.NOT_CHECKED) {
            otherSettings(out, integration, bounds, program, result);
        }
        return String.join("\n", out) + "\n";
    }

    private static void otherSettings(
            List<String> out, VerifyIntegration integration, Bounds bounds, Program program, Result result) {
        // a list, not a map: two steps may have a setting with the same label
        List<Map.Entry<String, Result>> settings = new ArrayList<>();
        for (Model model : program.models()) {
            if (!(model instanceof Step step)) {
                continue;
            }
            for (Step.Variant variant : step.variants()) {
                settings.add(Map.entry(variant.label(),
                        Verifier.check(integration, bounds, Map.of(step, variant.step()))));
            }
        }
        // each answer for the repositories that may be persistent or in memory
        settings.addAll(result.answers().entrySet());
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

    private static String models(Program program) {
        Set<String> names = new LinkedHashSet<>();
        List<String> remote = new ArrayList<>();
        for (Model model : program.models()) {
            if (model.name() != null) {
                names.add(model.name());
            } else if (model instanceof RemoteSend send) {
                remote.add(send.text());
            }
        }
        String line = String.join(", ", names) + " (Camel " + Model.CAMEL_VERSION + ")";
        if (remote.size() == 1) {
            line += "; " + remote.get(0) + " is a remote send";
        } else if (remote.size() > 1) {
            line += "; " + String.join(", ", remote.subList(0, remote.size() - 1)) + " and "
                    + remote.get(remote.size() - 1) + " are remote sends";
        }
        return line;
    }

    private static void field(List<String> out, String name, List<String> entries) {
        for (int i = 0; i < entries.size(); i++) {
            out.addAll(Story.wrap(entries.get(i), i == 0 ? String.format("%-9s", name) : INDENT, INDENT));
        }
    }

    private static String word(Verdict verdict) {
        return switch (verdict) {
            case OK -> "ok";
            case FAILED -> "FAILED";
            case UNKNOWN -> "unknown";
            case NOT_CHECKED -> "n/a";
        };
    }

    private static String text(Verdict verdict, Result result) {
        return switch (verdict) {
            case OK -> "no counterexample within these bounds";
            case FAILED -> "counterexample below";
            case UNKNOWN -> "the state limit of " + result.stateLimit() + " states was reached, so there is no verdict";
            case NOT_CHECKED -> "not checked: " + result.notChecked() + " (see Limits)";
        };
    }
}
