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

/**
 * Checks routes for NoLoss and NoDuplicateEffect, and for NoDeadlock and GroupCompletes where they apply, against
 * crashes, graceful stops, restarts and failed calls within the bounds. It runs nothing: it searches the states of the
 * models of its steps.
 * <p>
 * A repository that the route files leave open, persistent or in memory ({@link Repository#either()}), is checked both
 * ways, and each verdict is the worse of the two, as for a bean or a processor in {@code design/verify.adoc}: a route
 * whose repository may be emptied by a crash does not get the guarantee of a persistent one. Each combination is a
 * search of its own, so routes with more than {@value #MAX_EITHER} such repositories are not checked.
 */
public final class Verifier {

    /** The most repositories that may be persistent or in memory in one route: 2^4 searches. */
    static final int MAX_EITHER = 4;

    private Verifier() {
    }

    public static Result check(VerifyRoute route, Bounds bounds) {
        return check(VerifyIntegration.of(route), bounds, Map.of());
    }

    public static Result check(VerifyIntegration integration, Bounds bounds) {
        return check(integration, bounds, Map.of());
    }

    /**
     * Checks the routes with each step that is a key of {@code replace} replaced by its value, for the other settings
     * of a step. A repository that may be persistent or in memory, in any route, is checked both ways, each with every
     * other such repository both ways, and each verdict is the worse of these answers.
     */
    static Result check(VerifyIntegration integration, Bounds bounds, Map<Step, Step> replace) {
        Program program = new Program(integration, bounds, replace);
        List<String> either = program.eitherRepositories();
        if (either.size() > MAX_EITHER) {
            // each combination is a search of its own: past a few, the routes are not checked
            String rule = "the route: " + either.size() + " repositories may be persistent or in memory ("
                          + String.join(", ", either) + "), more than the " + MAX_EITHER
                          + " whose combinations the check runs";
            return Result.notChecked(program, rule, bounds.stateLimit());
        }
        Result persistent = check(integration, bounds, replace, Set.of());
        if (either.isEmpty() || !persistent.limitations().isEmpty()) {
            return persistent;
        }
        List<Set<String>> kinds = new ArrayList<>();
        List<Result> results = new ArrayList<>();
        for (int mask = 0; mask < 1 << either.size(); mask++) {
            Set<String> inMemory = new LinkedHashSet<>();
            for (int i = 0; i < either.size(); i++) {
                if ((mask & 1 << i) != 0) {
                    inMemory.add(either.get(i));
                }
            }
            kinds.add(inMemory);
            results.add(mask == 0 ? persistent : check(integration, bounds, replace, inMemory));
        }
        return Result.worst(either, kinds, results);
    }

    private static Result check(
            VerifyIntegration integration, Bounds bounds, Map<Step, Step> replace, Set<String> inMemory) {
        Program program = new Program(integration, bounds, replace, inMemory);
        List<String> limitations = new ArrayList<>(program.limitations());
        for (Model model : program.models()) {
            model.limitations().forEach(rule -> limitations.add(model.text().isEmpty() ? rule : model.text() + ": " + rule));
        }
        if (!limitations.isEmpty()) {
            // a rule of two steps with the same text, such as the onException of a route builder on each of its routes
            return new Result(program, limitations.stream().distinct().toList(), null, bounds.stateLimit());
        }
        return new Result(program, List.of(), new Search(program, bounds).run(), bounds.stateLimit());
    }
}
