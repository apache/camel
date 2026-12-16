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

/**
 * A route: its consumer and its steps.
 *
 * @param input the consumer
 * @param steps the steps after it
 */
public record VerifyRoute(ConsumerModel input, List<Step> steps) {

    public VerifyRoute {
        steps = List.copyOf(steps);
    }

    public static VerifyRoute of(ConsumerModel input, Step... steps) {
        return new VerifyRoute(input, List.of(steps));
    }

    /**
     * The route as one line: the consumer and every step, the steps of a block in line.
     */
    public String text() {
        List<String> parts = new ArrayList<>();
        parts.add(input.text());
        flatten(steps, parts);
        return String.join(" -> ", parts);
    }

    private static void flatten(List<Step> steps, List<String> parts) {
        for (Step step : steps) {
            if (!step.text().isEmpty()) {
                // a rule of the route, which is not a step of it
                parts.add(step.text());
            }
            flatten(step.block(), parts);
        }
    }
}
