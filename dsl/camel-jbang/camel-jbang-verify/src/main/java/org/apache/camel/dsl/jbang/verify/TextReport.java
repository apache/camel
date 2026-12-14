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
 * and the guarantee with the other settings of the steps that have them.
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
        field(out, "Assumed", program.models().stream().flatMap(m -> m.assumptions().stream()).toList());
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
            out.add(failed.size() == 1 ? "How it happens:" : "How " + property.title() + " fails:");
            out.addAll(result.story(property));
        }
        if (!result.timedOut().isEmpty()) {
            out.add("");
            out.add("How NoDeadlock holds by the timeouts:");
            out.addAll(result.timedOut());
        }
        if (result.verdict(Property.NO_LOSS) != Verdict.NOT_CHECKED) {
            otherSettings(out, integration, bounds, program);
        }
        return String.join("\n", out) + "\n";
    }

    private static void otherSettings(List<String> out, VerifyIntegration integration, Bounds bounds, Program program) {
        List<String> lines = new ArrayList<>();
        int width = 20;
        for (Model model : program.models()) {
            if (model instanceof Step step) {
                for (Step.Variant variant : step.variants()) {
                    width = Math.max(width, variant.label().length() + 2);
                }
            }
        }
        for (Model model : program.models()) {
            if (!(model instanceof Step step)) {
                continue;
            }
            for (Step.Variant variant : step.variants()) {
                Result other = Verifier.check(integration, bounds, Map.of(step, variant.step()));
                String text = other.guarantee() + ": " + other.explanation();
                lines.addAll(Story.wrap(text, "  " + String.format("%-" + width + "s", variant.label()),
                        " ".repeat(width + 2)));
            }
        }
        if (!lines.isEmpty()) {
            out.add("");
            out.add("Other settings, same bounds:");
            out.addAll(lines);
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
            case NOT_CHECKED -> "not checked: a step is outside its model (see Limits)";
        };
    }
}
