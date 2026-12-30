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
package org.apache.camel.dsl.jbang.core.commands.action;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import org.apache.camel.impl.debugger.BacklogTracerCalls;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * Compares what a route sends to external systems now with what was recorded (CAMEL-29029): another body or header, a
 * call that is no longer made, and one that was not recorded. Many routes give no answer, and end by such a call.
 *
 * @param differences what is sent now that is not the same
 * @param changes     the calls that are no longer made, or were not recorded
 * @param notRestored what the route did not get as it was recorded
 * @param gone        the endpoints of the recorded calls that were not made
 * @param steps       every call, recorded or new
 */
public record CallsComparison(
        List<ReplyComparison.Difference> differences, List<Change> changes, List<String> notRestored, Set<String> gone,
        List<Step> steps) {

    /** How the calls to an endpoint are not as recorded. */
    public enum Kind {
        /** It is called, and was not. */
        NEW("now calls %s, which was not recorded"),
        /** It was called, and is not. */
        GONE("no longer calls %s"),
        MORE("calls %s more often than recorded"),
        LESS("calls %s less often than recorded");

        private final String text;

        Kind(String text) {
            this.text = text;
        }
    }

    /** How a call went. */
    public enum State {
        SAME,
        /** It was sent something else than recorded. */
        DIFFERENT,
        /** It was not recorded. */
        NEW,
        /** It is no longer made. */
        GONE
    }

    /** A call to an external system. */
    public record Step(String endpoint, State state) {
    }

    /** The calls to an endpoint that are not as recorded. */
    public record Change(String endpoint, Kind kind) {

        /** What changed, as a sentence. */
        public String text() {
            return kind.text.formatted(show(endpoint));
        }
    }

    /**
     * @param calls      the recorded calls of the message
     * @param played     what the integration tells about them
     * @param comparison what to leave out
     * @param external   whether the component with that scheme is one of an external system: the stub of any other one
     *                   is not in a recording
     */
    static CallsComparison of(
            JsonArray calls, JsonObject played, ReplyComparison comparison, Predicate<String> external) {
        List<ReplyComparison.Difference> differences = new ArrayList<>();
        Set<Change> changes = new LinkedHashSet<>();
        List<String> notRestored = new ArrayList<>(texts(played, "notRestored"));
        List<Step> added = new ArrayList<>();
        for (JsonObject jo : objects(played, "notRecorded")) {
            String endpoint = jo.getString("endpoint");
            if (calls.size() >= BacklogTracerCalls.MAX_CALLS) {
                notRestored.add("the answer of " + show(endpoint) + " (only the first " + BacklogTracerCalls.MAX_CALLS
                                + " calls are recorded)");
            } else if (external.test(endpoint.replaceFirst("^stub:(//)?", "").replaceFirst(":.*$", ""))) {
                // also when the calls are ignored, as the route got no answer
                changes.add(new Change(endpoint, jo.getBooleanOrDefault("again", false) ? Kind.MORE : Kind.NEW));
                added.add(new Step(endpoint, State.NEW));
            }
        }
        Set<Integer> notCalled = new LinkedHashSet<>();
        if (played.get("notCalled") instanceof JsonArray array) {
            array.forEach(i -> notCalled.add(((Number) i).intValue()));
        }
        Set<String> gone = new LinkedHashSet<>();
        notCalled.forEach(i -> gone.add(((JsonObject) calls.get(i)).getString("endpoint")));
        Set<Integer> different = new LinkedHashSet<>();
        if (!comparison.isIgnoreCalls()) {
            Set<String> called = new LinkedHashSet<>();
            for (int i = 0; i < calls.size(); i++) {
                if (!notCalled.contains(i)) {
                    called.add(address(calls, i));
                }
            }
            notCalled.stream().map(i -> address(calls, i))
                    .forEach(e -> changes.add(new Change(e, called.contains(e) ? Kind.LESS : Kind.GONE)));
            for (JsonObject jo : objects(played, "changed")) {
                int index = jo.getInteger("call");
                JsonObject call = (JsonObject) calls.get(index);
                List<ReplyComparison.Difference> found
                        = comparison.compareCall(call.getMap("request"), jo, address(calls, index));
                if (!found.isEmpty()) {
                    different.add(index);
                    differences.addAll(found);
                }
            }
        }
        List<Step> steps = new ArrayList<>();
        for (int i = 0; i < calls.size(); i++) {
            steps.add(new Step(
                    address(calls, i),
                    notCalled.contains(i) ? State.GONE : different.contains(i) ? State.DIFFERENT : State.SAME));
        }
        steps.addAll(added);
        return new CallsComparison(differences, List.copyOf(changes), notRestored, gone, List.copyOf(steps));
    }

    boolean isSame() {
        return differences.isEmpty() && changes.isEmpty();
    }

    /** The endpoint as text to read: sql://select * from item for sql://select%20*%20from%20item. */
    public static String show(String endpoint) {
        String text = endpoint;
        try {
            text = URLDecoder.decode(endpoint.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            // it has a % of its own
        }
        return CamelReplayAction.cap(text, 100);
    }

    /**
     * The endpoint of a recorded call. Camel keeps one HTTP endpoint for the addresses of a dynamic call (toD), so the
     * path and the query that the route gave are in the headers.
     */
    private static String address(JsonArray calls, int index) {
        JsonObject call = (JsonObject) calls.get(index);
        String endpoint = call.getString("endpoint");
        if (call.get("request") instanceof JsonObject request && request.get("headers") instanceof JsonObject headers
                && request.get("changedHeaders") instanceof JsonArray changed && endpoint.startsWith("http")) {
            String address = StringHelper.before(endpoint, "?", endpoint);
            String options = StringHelper.after(endpoint, "?");
            if (changed.contains("CamelHttpPath") && headers.get("CamelHttpPath") instanceof String path
                    && !path.isEmpty()) {
                address = address.replaceFirst("/+$", "") + "/" + path.replaceFirst("^/+", "");
            }
            if (changed.contains("CamelHttpQuery") && headers.get("CamelHttpQuery") instanceof String query
                    && !query.isEmpty()) {
                options = options != null ? query + "&" + options : query;
            }
            return options != null ? address + "?" + options : address;
        }
        return endpoint;
    }

    private static List<JsonObject> objects(JsonObject jo, String key) {
        return jo.get(key) instanceof JsonArray array
                ? array.stream().map(JsonObject.class::cast).toList() : List.of();
    }

    private static List<String> texts(JsonObject jo, String key) {
        return jo.get(key) instanceof JsonArray array ? array.stream().map(String::valueOf).toList() : List.of();
    }
}
