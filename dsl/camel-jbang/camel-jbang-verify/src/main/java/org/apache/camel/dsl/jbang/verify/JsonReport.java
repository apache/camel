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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.dsl.jbang.verify.Result.Verdict;

/**
 * The output of a check as data for a JSON writer, for the TUI, the MCP server or a visual designer, so they need not
 * parse the text: the routes, the models, what is assumed, the limits, the bounds, the states and the time it took; per
 * property the verdict, the answer it fails in, and the steps of the run; the guarantee and why; and the other
 * settings. The steps are the numbered lines of the text, each on one line, and the line after them.
 */
public final class JsonReport {

    private JsonReport() {
    }

    /**
     * The report as maps, lists, strings and numbers, with the properties of {@code check} only.
     */
    public static Map<String, Object> render(VerifyIntegration integration, Bounds bounds, Set<Property> check) {
        return render(Report.check(integration, bounds), check);
    }

    static Map<String, Object> render(Report checked, Set<Property> check) {
        Bounds bounds = checked.bounds();
        Result result = checked.result();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("routes", checked.routes());
        out.put("models", checked.models());
        out.put("assumed", checked.assumed());
        out.put("limits", result.limitations());
        Map<String, Object> limits = new LinkedHashMap<>();
        limits.put("text", bounds.text(checked.noun()));
        limits.put("messages", bounds.messages().stream().map(m -> {
            Map<String, Object> message = new LinkedHashMap<>();
            message.put("name", m.name());
            message.put("body", m.body());
            message.put("records", m.parts());
            return message;
        }).toList());
        limits.put("crashes", bounds.crashes());
        limits.put("stops", bounds.stops());
        limits.put("failedCalls", bounds.failedCalls());
        limits.put("stateLimit", bounds.stateLimit());
        out.put("bounds", limits);
        out.put("states", result.states());
        out.put("millis", checked.millis());
        List<Object> properties = new ArrayList<>();
        for (Property property : result.properties()) {
            if (!check.contains(property)) {
                continue;
            }
            Verdict verdict = result.verdict(property);
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("property", property.title());
            p.put("verdict", verdict.name());
            p.put("text", TextReport.text(verdict, result));
            if (result.condition(property) != null) {
                p.put("condition", result.condition(property));
            }
            if (verdict == Verdict.FAILED) {
                p.put("steps", steps(result.story(property)));
            }
            properties.add(p);
        }
        out.put("properties", properties);
        boolean guarantee = Report.guarantee(check);
        if (guarantee) {
            out.put("guarantee", result.guarantee());
            out.put("explanation", result.explanation());
        }
        if (check.contains(Property.NO_DEADLOCK) && !result.timedOut().isEmpty()) {
            out.put("holdsByTimeouts", steps(result.timedOut()));
        }
        List<Object> settings = new ArrayList<>();
        for (Map.Entry<String, Result> setting : guarantee ? checked.settings() : List.<Map.Entry<String, Result>> of()) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("setting", setting.getKey());
            s.put("guarantee", setting.getValue().guarantee());
            s.put("explanation", setting.getValue().explanation());
            settings.add(s);
        }
        out.put("otherSettings", settings);
        return out;
    }

    /**
     * The lines of a story, as wrapped for the text, joined again: one entry per numbered step, and one for the line
     * that ends it.
     */
    static List<String> steps(List<String> lines) {
        List<String> steps = new ArrayList<>();
        StringBuilder step = null;
        boolean ending = false;
        for (String line : lines) {
            // a step is "  1. ..." with its next lines indented by five; the ending is indented by two, all its lines
            boolean starts = line.matches(" {2}\\d+\\. .*") || !ending && !line.startsWith("     ");
            if (step == null || starts) {
                if (step != null) {
                    steps.add(step.toString());
                }
                ending = !line.matches(" {2}\\d+\\. .*");
                step = new StringBuilder(line.strip());
            } else {
                step.append(' ').append(line.strip());
            }
        }
        if (step != null) {
            steps.add(step.toString());
        }
        return steps;
    }
}
