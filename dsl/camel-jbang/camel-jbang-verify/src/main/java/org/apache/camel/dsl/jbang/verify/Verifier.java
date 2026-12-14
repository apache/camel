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

/**
 * Checks a route for NoLoss and NoDuplicateEffect, against crashes, graceful stops, restarts and failed calls within
 * the bounds. It runs nothing: it searches the states of the models of its steps.
 */
public final class Verifier {

    private Verifier() {
    }

    public static Result check(VerifyRoute route, Bounds bounds) {
        return check(route, bounds, Map.of());
    }

    /**
     * Checks the route with each step that is a key of {@code replace} replaced by its value, for the other settings of
     * a step.
     */
    static Result check(VerifyRoute route, Bounds bounds, Map<Step, Step> replace) {
        Program program = new Program(route, bounds, replace);
        List<String> limitations = new ArrayList<>();
        for (Model model : program.models()) {
            model.limitations().forEach(rule -> limitations.add(model.text() + ": " + rule));
        }
        if (!limitations.isEmpty()) {
            return new Result(program, limitations, null, bounds.stateLimit());
        }
        return new Result(program, List.of(), new Search(program, bounds).run(), bounds.stateLimit());
    }
}
