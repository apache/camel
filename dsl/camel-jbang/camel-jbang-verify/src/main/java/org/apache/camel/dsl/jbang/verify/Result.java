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

/**
 * The outcome of a check: a verdict per property, the run that breaks a property, and the guarantee of the route.
 */
public final class Result {

    /**
     * The verdict of a property.
     */
    public enum Verdict {
        /**
         * No counterexample within the bounds.
         */
        OK,
        /**
         * A run within the bounds breaks the property.
         */
        FAILED,
        /**
         * The state limit was reached before a counterexample was found, so there is no verdict.
         */
        UNKNOWN,
        /**
         * A step matches a limitation rule of its model, so the route is not checked.
         */
        NOT_CHECKED
    }

    private final List<String> limitations;
    private final Search.Explored explored;
    private final Story story;
    private final List<Property> properties;
    private final int stateLimit;

    Result(Program program, List<String> limitations, Search.Explored explored, int stateLimit) {
        this.limitations = List.copyOf(limitations);
        this.explored = explored;
        this.story = new Story(program);
        this.properties = program.properties();
        this.stateLimit = stateLimit;
    }

    /**
     * The properties checked: NoLoss and NoDuplicateEffect always, NoDeadlock when a send to seda can wait for its
     * reply, and GroupCompletes when a route aggregates.
     */
    public List<Property> properties() {
        return properties;
    }

    public Verdict verdict(Property property) {
        if (!limitations.isEmpty()) {
            return Verdict.NOT_CHECKED;
        }
        if (explored.runs().containsKey(property)) {
            return Verdict.FAILED;
        }
        return explored.limitReached() ? Verdict.UNKNOWN : Verdict.OK;
    }

    /**
     * The guarantee: at most once (no duplicate, a loss is possible), at least once (no loss, a duplicate is possible),
     * effectively once (no loss, and only idempotent effects can happen twice), or none.
     */
    public String guarantee() {
        Verdict loss = verdict(Property.NO_LOSS);
        Verdict duplicate = verdict(Property.NO_DUPLICATE_EFFECT);
        if (loss == Verdict.NOT_CHECKED) {
            return "not checked";
        } else if (loss == Verdict.FAILED && duplicate == Verdict.FAILED) {
            return "none";
        } else if (loss == Verdict.FAILED && duplicate == Verdict.OK) {
            return "at most once";
        } else if (loss == Verdict.OK && duplicate == Verdict.FAILED) {
            return "at least once";
        } else if (loss == Verdict.OK && duplicate == Verdict.OK) {
            return "effectively once";
        }
        return "unknown";
    }

    /**
     * Why the route gives its guarantee, in a few words that start in lower case.
     */
    public String explanation() {
        if (!limitations.isEmpty()) {
            return "a step is outside its model";
        }
        Search.Run loss = explored.runs().get(Property.NO_LOSS);
        Search.Run duplicate = explored.runs().get(Property.NO_DUPLICATE_EFFECT);
        return switch (guarantee()) {
            case "none" -> story.explain(loss, Property.NO_LOSS) + ", and "
                           + story.explain(duplicate, Property.NO_DUPLICATE_EFFECT);
            case "at most once" -> story.explain(loss, Property.NO_LOSS);
            case "at least once" -> story.explain(duplicate, Property.NO_DUPLICATE_EFFECT);
            case "effectively once" -> "no counterexample within these bounds";
            default -> "the state limit of " + stateLimit + " states was reached";
        };
    }

    /**
     * The story of the shortest run found that breaks the property, or an empty list.
     */
    public List<String> story(Property property) {
        Search.Run run = explored == null ? null : explored.runs().get(property);
        return run == null ? List.of() : story.lines(run, property);
    }

    /**
     * The story of the shortest run to a state where only the timeouts of the waits can run, which NoDeadlock holds by,
     * or an empty list.
     */
    public List<String> timedOut() {
        Search.Run run = explored == null ? null : explored.timedOut();
        return run == null || verdict(Property.NO_DEADLOCK) != Verdict.OK ? List.of() : story.timedOut(run);
    }

    /**
     * The steps of the shortest run found that breaks the property, or -1.
     */
    public int steps(Property property) {
        Search.Run run = explored == null ? null : explored.runs().get(property);
        return run == null ? -1 : run.steps().size();
    }

    /**
     * The limitation rules that the steps match, as "step: rule".
     */
    public List<String> limitations() {
        return limitations;
    }

    /**
     * The states the search visited.
     */
    public int states() {
        return explored == null ? 0 : explored.states();
    }

    public int stateLimit() {
        return stateLimit;
    }
}
