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

import java.util.List;
import java.util.Map;

/**
 * Walks the steps of a model one at a time, as the search would: each call takes the first successor whose first event
 * is of the given type, so a test can check what each step of a model does to the state.
 */
final class Walk {

    private final Search search;
    State state;
    List<Event> events = List.of();

    Walk(VerifyRoute route, Bounds bounds) {
        this(VerifyIntegration.of(route), bounds);
    }

    Walk(VerifyIntegration integration, Bounds bounds) {
        search = new Search(new Program(integration, bounds, Map.of()), bounds);
        state = search.start();
    }

    Walk take(Class<? extends Event> type) {
        for (Change change : search.successors(state)) {
            if (!change.events.isEmpty() && type.isInstance(change.events.get(0))) {
                state = change.state();
                events = List.copyOf(change.events);
                return this;
            }
        }
        throw new AssertionError("No step starts with " + type.getSimpleName() + ", only " + next());
    }

    /**
     * The types of the first events of the steps that can come next.
     */
    List<String> next() {
        return search.successors(state).stream()
                .map(c -> c.events.isEmpty() ? "nothing" : c.events.get(0).getClass().getSimpleName()).toList();
    }

    Map<String, String> keys(String repository) {
        return state.keys().getOrDefault(repository, Map.of());
    }
}
