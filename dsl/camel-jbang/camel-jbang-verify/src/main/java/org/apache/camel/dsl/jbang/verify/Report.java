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
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A check of the routes with all that its reports print: the routes, the models, what is assumed, the limits and the
 * bounds, the result, and the result with each other setting of the steps that have one. {@link #text} prints it as
 * {@link TextReport} does, and {@link #json} gives it as data for a JSON writer ({@link JsonReport}).
 */
public final class Report {

    private final List<String> routes;
    private final String models;
    private final List<String> assumed;
    private final String noun;
    private final Bounds bounds;
    private final Result result;
    private final List<Map.Entry<String, Result>> settings;
    private final long millis;

    private Report(List<String> routes, String models, List<String> assumed, String noun, Bounds bounds, Result result,
                   List<Map.Entry<String, Result>> settings, long millis) {
        this.routes = routes;
        this.models = models;
        this.assumed = assumed;
        this.noun = noun;
        this.bounds = bounds;
        this.result = result;
        this.settings = settings;
        this.millis = millis;
    }

    /**
     * Checks the routes within the bounds, and the routes with each other setting of their steps.
     */
    public static Report check(VerifyIntegration integration, Bounds bounds) {
        return check(integration, bounds, EnumSet.allOf(Property.class));
    }

    /**
     * Checks the routes within the bounds, and, when the report prints the guarantee for the properties it prints
     * ({@link #guarantee(Set)}), the routes with each other setting of their steps, which only that part shows.
     */
    public static Report check(VerifyIntegration integration, Bounds bounds, Set<Property> check) {
        long start = System.nanoTime();
        Program program = new Program(integration, bounds, Map.of());
        Result result = Verifier.check(integration, bounds);
        List<String> routes = integration.routes().stream().map(VerifyRoute::text).toList();
        // distinct: the file consumer and an idempotent consumer may name the same repository
        List<String> assumed = program.models().stream().flatMap(m -> m.assumptions().stream()).distinct().toList();
        List<Map.Entry<String, Result>> settings = new ArrayList<>();
        if (guarantee(check) && result.verdict(Property.NO_LOSS) != Result.Verdict.NOT_CHECKED) {
            // a list, not a map: two steps may have a setting with the same label
            for (Model model : program.models()) {
                if (model instanceof Step step) {
                    for (Step.Variant variant : step.variants()) {
                        settings.add(Map.entry(variant.label(),
                                Verifier.check(integration, bounds, Map.of(step, variant.step()))));
                    }
                }
            }
            // each answer for the repositories that may be persistent or in memory
            settings.addAll(result.answers().entrySet());
        }
        long millis = (System.nanoTime() - start) / 1_000_000;
        return new Report(
                routes, models(program), assumed, program.input().noun(), bounds, result,
                List.copyOf(settings), millis);
    }

    /**
     * Whether the guarantee is printed: it is the answer of NoLoss and NoDuplicateEffect together, so only when both
     * are checked, as are the other settings, which differ in it.
     */
    static boolean guarantee(Set<Property> check) {
        return check.contains(Property.NO_LOSS) && check.contains(Property.NO_DUPLICATE_EFFECT);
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
        List<String> parts = new ArrayList<>();
        if (!names.isEmpty()) {
            parts.add(String.join(", ", names) + " (Camel " + Model.CAMEL_VERSION + ")");
        }
        if (remote.size() == 1) {
            parts.add(remote.get(0) + " is a remote send");
        } else if (remote.size() > 1) {
            parts.add(String.join(", ", remote.subList(0, remote.size() - 1)) + " and " + remote.get(remote.size() - 1)
                      + " are remote sends");
        }
        return parts.isEmpty() ? "none" : String.join("; ", parts);
    }

    List<String> routes() {
        return routes;
    }

    String models() {
        return models;
    }

    List<String> assumed() {
        return assumed;
    }

    /** What a message of the input is called, such as "file". */
    String noun() {
        return noun;
    }

    Bounds bounds() {
        return bounds;
    }

    public Result result() {
        return result;
    }

    /**
     * The text report, with the verdict lines and the stories of the given properties only.
     */
    public String text(Set<Property> check) {
        return TextReport.render(this, check);
    }

    /**
     * The report as maps, lists, strings and numbers for a JSON writer, with the given properties only.
     */
    public Map<String, Object> json(Set<Property> check) {
        return JsonReport.render(this, check);
    }

    /** The result with each other setting, by its label, as "eager=false" or "memory repository". */
    List<Map.Entry<String, Result>> settings() {
        return settings;
    }

    /** The time the check and the checks of the other settings took. */
    long millis() {
        return millis;
    }
}
