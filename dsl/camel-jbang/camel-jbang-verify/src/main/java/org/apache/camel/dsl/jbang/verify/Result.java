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
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The outcome of a check: a verdict per property, the run that breaks a property, and the guarantee of the route.
 * <p>
 * When a repository of the route may be persistent or in memory ({@link Repository#either()}), the check has one answer
 * for each, and each verdict is the worse of the answers: a property fails when it fails in one of them. The guarantee
 * follows from these verdicts, and the run of a property that fails is the one of the first answer in which it fails.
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

    /**
     * The check of one answer: with each repository that may be either taken persistent, or in memory when it is in
     * {@code inMemory}.
     */
    private record Answer(Set<String> inMemory, Search.Explored explored, Story story) {
    }

    private final List<String> limitations;
    private final boolean ofTheRoutes;
    private final List<String> either;
    private final List<Answer> answers;
    private final List<Property> properties;
    private final int stateLimit;

    Result(Program program, List<String> limitations, Search.Explored explored, int stateLimit) {
        this(limitations, false, List.of(), List.of(new Answer(Set.of(), explored, new Story(program))),
             program.properties(), stateLimit);
    }

    /**
     * A result that is not checked for a limitation rule of the routes as a whole, not of one of their steps, such as
     * more repositories that may be persistent or in memory than the check combines.
     */
    static Result notChecked(Program program, String rule, int stateLimit) {
        return new Result(
                List.of(rule), true, List.of(), List.of(new Answer(Set.of(), null, new Story(program))),
                program.properties(), stateLimit);
    }

    private Result(List<String> limitations, boolean ofTheRoutes, List<String> either, List<Answer> answers,
                   List<Property> properties, int stateLimit) {
        this.limitations = List.copyOf(limitations);
        this.ofTheRoutes = ofTheRoutes;
        this.either = List.copyOf(either);
        this.answers = List.copyOf(answers);
        this.properties = List.copyOf(properties);
        this.stateLimit = stateLimit;
    }

    /**
     * The properties checked: NoLoss and NoDuplicateEffect always, NoDeadlock when a send to seda can wait for its
     * reply, and GroupCompletes when a route aggregates.
     */
    public List<Property> properties() {
        return properties;
    }

    /**
     * The results of the answers for the repositories {@code either}, which may be persistent or in memory, as one
     * result: each verdict is the worse of the answers.
     *
     * @param either   the names of the repositories that may be either
     * @param inMemory for each result, the repositories that are in memory in it
     * @param results  the result of each answer; when one has a limitation, the routes are not checked, and that result
     *                 is the one returned
     */
    static Result worst(List<String> either, List<Set<String>> inMemory, List<Result> results) {
        for (Result result : results) {
            if (!result.limitations.isEmpty()) {
                // an answer that is not checked has no search to take the worse of
                return result;
            }
        }
        List<Answer> all = new ArrayList<>();
        for (int i = 0; i < results.size(); i++) {
            Answer one = results.get(i).answers.get(0);
            all.add(new Answer(Set.copyOf(inMemory.get(i)), one.explored(), one.story()));
        }
        return new Result(List.of(), false, either, all, results.get(0).properties, results.get(0).stateLimit);
    }

    /**
     * The verdict of a property: the worse of the answers, failed before unknown before ok.
     */
    public Verdict verdict(Property property) {
        if (!limitations.isEmpty()) {
            return Verdict.NOT_CHECKED;
        }
        if (answers.stream().anyMatch(a -> a.explored().runs().containsKey(property))) {
            return Verdict.FAILED;
        }
        return answers.stream().anyMatch(a -> a.explored().limitReached()) ? Verdict.UNKNOWN : Verdict.OK;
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
            return notCheckedReason();
        }
        return switch (guarantee()) {
            case "none" -> explain(Property.NO_LOSS) + ", and " + explain(Property.NO_DUPLICATE_EFFECT);
            case "at most once" -> explain(Property.NO_LOSS);
            case "at least once" -> explain(Property.NO_DUPLICATE_EFFECT);
            case "effectively once" -> "no counterexample within these bounds";
            default -> "the state limit of " + stateLimit + " states was reached";
        };
    }

    /**
     * Why the routes are not checked, in a few words that start in lower case: a step is outside its model, or the
     * routes as a whole are, for a limitation rule of the routes such as more repositories that may be either than the
     * check combines.
     */
    public String notCheckedReason() {
        return ofTheRoutes ? "the routes as a whole are outside the model" : "a step is outside its model";
    }

    private String explain(Property property) {
        // called for a property whose verdict is FAILED, so one answer has a run that breaks it
        Answer answer = Objects.requireNonNull(failing(property), () -> "no answer breaks " + property);
        String text = answer.story().explain(answer.explored().runs().get(property), property);
        String condition = condition(property);
        return condition == null ? text : text + " (" + condition + ")";
    }

    /**
     * The first answer whose run breaks the property, or null.
     */
    private Answer failing(Property property) {
        if (!limitations.isEmpty()) {
            return null;
        }
        return answers.stream().filter(a -> a.explored().runs().containsKey(property)).findFirst().orElse(null);
    }

    /**
     * For a route with repositories that may be persistent or in memory, the answer in which the property fails, as
     * "with keys in memory"; null when the property fails in every answer, or in none, or the route has no such
     * repository.
     */
    public String condition(Property property) {
        Answer answer = failing(property);
        if (answer == null || either.isEmpty()
                || answers.stream().allMatch(a -> a.explored().runs().containsKey(property))) {
            return null;
        }
        return "with " + kinds(answer.inMemory());
    }

    private String kinds(Set<String> inMemory) {
        return either.stream().map(name -> name + (inMemory.contains(name) ? " in memory" : " persistent"))
                .collect(Collectors.joining(", "));
    }

    /**
     * Each answer as a result of its own, for a route with repositories that may be persistent or in memory, by a
     * label: "persistent repository" and "memory repository" for one such repository, else its kinds as "keys in
     * memory, names persistent". Empty for a route without one.
     */
    Map<String, Result> answers() {
        Map<String, Result> each = new LinkedHashMap<>();
        if (either.isEmpty()) {
            return each;
        }
        for (Answer answer : answers) {
            String label = either.size() > 1
                    ? kinds(answer.inMemory())
                    : answer.inMemory().isEmpty() ? "persistent repository" : "memory repository";
            each.put(label, new Result(limitations, ofTheRoutes, List.of(), List.of(answer), properties, stateLimit));
        }
        return each;
    }

    /**
     * The story of the shortest run found that breaks the property, or an empty list.
     */
    public List<String> story(Property property) {
        Answer answer = failing(property);
        return answer == null ? List.of() : answer.story().lines(answer.explored().runs().get(property), property);
    }

    /**
     * The story of the shortest run to a state where only the timeouts of the waits can run, which NoDeadlock holds by,
     * in the first answer that has one, or an empty list.
     */
    public List<String> timedOut() {
        if (verdict(Property.NO_DEADLOCK) != Verdict.OK) {
            return List.of();
        }
        for (Answer answer : answers) {
            Search.Run run = answer.explored() == null ? null : answer.explored().timedOut();
            if (run != null) {
                return answer.story().timedOut(run);
            }
        }
        return List.of();
    }

    /**
     * The steps of the shortest run found that breaks the property, or -1.
     */
    public int steps(Property property) {
        Answer answer = failing(property);
        return answer == null ? -1 : answer.explored().runs().get(property).steps().size();
    }

    /**
     * The limitation rules that the steps match, as "step: rule".
     */
    public List<String> limitations() {
        return limitations;
    }

    /**
     * The states the search visited, over every answer.
     */
    public int states() {
        return answers.stream().filter(a -> a.explored() != null).mapToInt(a -> a.explored().states()).sum();
    }

    public int stateLimit() {
        return stateLimit;
    }
}
