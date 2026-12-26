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
package org.apache.camel.dsl.jbang.core.commands.ai;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.dsl.jbang.assist.CitrusAssist;
import org.apache.camel.dsl.jbang.assist.CompletionItem;
import org.apache.camel.dsl.jbang.assist.DocEntry;
import org.apache.camel.dsl.jbang.assist.XmlCompletions;
import org.apache.camel.dsl.jbang.core.commands.ai.CitrusFunctionDocs.Kind;
import org.apache.camel.tooling.model.CitrusCatalogItemModel;
import tools.jackson.databind.JsonNode;

/**
 * What the editors of the Camel CLI (the Source tab of the TUI, camel edit) complete and document a Citrus test with
 * (CAMEL-28887): the keys of the test schema of Citrus, which the checks of a test use ({@link CitrusTestChecks}), and
 * the functions and validation matchers of the Citrus catalog with their arguments in the order of a call
 * ({@link CitrusFunctionDocs}). Where the cursor is, camel-jbang-code-assist finds.
 */
public final class CitrusTestAssist implements CitrusAssist {

    private static final CitrusTestAssist INSTANCE = new CitrusTestAssist();
    private static final String TEST_ACTIONS = "/definitions/TestActions";
    private static final String ADVANCED = "advanced";

    /** A node of the schema, and the action it is in (http, sendRequest), as the action catalog names it. */
    private record Walk(JsonNode node, List<String> action) {
    }

    private CitrusTestAssist() {
    }

    /** The assist, which reads the test schema and catalog of the Citrus version of the CLI. */
    public static CitrusAssist get() {
        return INSTANCE;
    }

    @Override
    public List<CompletionItem> keys(String path, Set<String> existing) {
        Walk walk = walk(path);
        if (walk == null) {
            return List.of();
        }
        JsonNode node = stepInto(walk.node());
        Set<String> required = new HashSet<>();
        JsonNode req = CitrusTestDocs.value(node, "required");
        if (req != null && req.isArray()) {
            req.forEach(r -> required.add(r.asString("")));
        }
        List<CompletionItem> answer = new ArrayList<>();
        List<CompletionItem> advanced = new ArrayList<>();
        for (Map.Entry<String, JsonNode> e : CitrusTestDocs.properties(node).entrySet()) {
            if (existing.contains(e.getKey())) {
                continue;
            }
            JsonNode v = e.getValue();
            boolean adv = CitrusTestDocs.isAdvanced(v);
            JsonNode def = CitrusTestDocs.value(v, "default");
            CompletionItem item = new CompletionItem(
                    e.getKey(), CitrusTestDocs.describe(v), kind(v), def != null ? def.asString("") : null, false, null,
                    adv ? ADVANCED : null, required.contains(e.getKey()));
            (adv ? advanced : answer).add(item);
        }
        // the required keys first, the advanced ones last
        answer.sort((a, b) -> Boolean.compare(b.required(), a.required()));
        answer.addAll(advanced);
        return answer;
    }

    @Override
    public List<CompletionItem> values(String path, String key) {
        Walk walk = walk(path);
        JsonNode node = walk != null ? CitrusTestDocs.properties(stepInto(walk.node())).get(key) : null;
        if (node == null) {
            return List.of();
        }
        String description = CitrusTestDocs.describe(node);
        List<CompletionItem> answer = new ArrayList<>();
        JsonNode values = CitrusTestDocs.value(node, "enum");
        if (values != null && values.isArray()) {
            values.forEach(v -> answer.add(new CompletionItem(v.asString(""), description, "enum", null, false, null, null)));
        } else if ("boolean".equals(CitrusTestDocs.type(node))) {
            answer.add(new CompletionItem("true", description, "boolean", null, false, null, null));
            answer.add(new CompletionItem("false", description, "boolean", null, false, null, null));
        }
        return answer;
    }

    @Override
    public List<CompletionItem> functions() {
        return calls(Kind.FUNCTION);
    }

    @Override
    public List<CompletionItem> matchers() {
        return calls(Kind.MATCHER);
    }

    @Override
    public boolean isList(String path) {
        Walk walk = walk(path);
        if (walk == null || path == null || path.isEmpty()) {
            return false;
        }
        JsonNode items = CitrusTestDocs.items(walk.node());
        return CitrusTestDocs.isActions(walk.node())
                || items != null && (CitrusTestDocs.isActions(items) || !CitrusTestDocs.properties(items).isEmpty());
    }

    @Override
    public List<DocEntry> keyDoc(String path, String key) {
        Walk walk = walk(path);
        if (walk == null) {
            return List.of();
        }
        JsonNode node = CitrusTestDocs.properties(stepInto(walk.node())).get(key);
        if (node == null) {
            return List.of();
        }
        // an action, or an action of a group (http: sendRequest), with the module it is in
        List<String> action = new ArrayList<>(stepsIntoActions(walk.node()) ? List.of() : walk.action());
        action.add(key);
        CitrusCatalogItemModel entry = CitrusTestChecks.catalog().getActions().get(String.join(":", action));
        String title = entry != null ? String.join(":", action) : key;
        // one line each, as the quick doc panel shows them: the description, then the facts
        String facts = "Type: " + kind(node);
        if (entry != null && entry.getModule() != null && !entry.getModule().isBlank()) {
            facts += "   Module: " + entry.getModule();
        }
        String description = CitrusTestDocs.describe(node);
        return description.isEmpty()
                ? List.of(DocEntry.withTitle(title, facts))
                : List.of(DocEntry.withTitle(title, description), DocEntry.withTitle(title, facts));
    }

    @Override
    public List<DocEntry> functionDoc(String name) {
        return doc(Kind.FUNCTION, name);
    }

    @Override
    public List<DocEntry> matcherDoc(String name) {
        return doc(Kind.MATCHER, name);
    }

    /**
     * The functions or matchers, each to insert with its parentheses (the cursor in them when it takes arguments), and
     * the closing @ of a matcher; the call with the arguments in order before the description.
     */
    private static List<CompletionItem> calls(Kind kind) {
        List<CompletionItem> answer = new ArrayList<>();
        for (String name : CitrusFunctionDocs.names(kind)) {
            CitrusCatalogItemModel entry = CitrusFunctionDocs.entry(kind, name);
            Map<String, String[]> args = CitrusFunctionDocs.arguments(kind, entry);
            String call = CitrusFunctionDocs.call(kind, name, args);
            String insert = name + "(" + (args.isEmpty() ? "" : String.valueOf(XmlCompletions.CARET)) + ")";
            if (kind == Kind.MATCHER) {
                insert = "ignore".equals(name) ? "ignore@" : insert + "@";
            }
            String description = entry.getDescription() != null ? entry.getDescription().strip() : "";
            String module = entry.getModule();
            answer.add(new CompletionItem(
                    name, description.isEmpty() ? call : call + "\n" + description, null, null, false, null,
                    module != null && !"citrus-base".equals(module) ? module : null, false, insert));
        }
        return answer;
    }

    /**
     * The doc of a function or matcher, one line each as the quick doc panel shows them (it has three): the call with
     * the description, the arguments, and the module.
     */
    private static List<DocEntry> doc(Kind kind, String name) {
        CitrusCatalogItemModel entry = CitrusFunctionDocs.entry(kind, name);
        if (entry == null) {
            return List.of();
        }
        String title = (kind == Kind.FUNCTION ? "Citrus function " : "Citrus validation matcher ") + entry.getName();
        Map<String, String[]> args = CitrusFunctionDocs.arguments(kind, entry);
        String head = CitrusFunctionDocs.call(kind, entry.getName(), args);
        if (entry.getDescription() != null && !entry.getDescription().isBlank()) {
            head += " — " + entry.getDescription().strip();
        }
        List<DocEntry> answer = new ArrayList<>();
        answer.add(DocEntry.withTitle(title, head));
        List<String> arguments = new ArrayList<>();
        for (Map.Entry<String, String[]> a : args.entrySet()) {
            String doc = a.getValue()[1];
            arguments.add(a.getKey() + " (" + a.getValue()[0] + ")" + (doc.isEmpty() ? "" : ": " + doc));
        }
        if (!arguments.isEmpty()) {
            answer.add(DocEntry.withTitle(title, String.join("   ", arguments)));
        }
        if (entry.getModule() != null && !"citrus-base".equals(entry.getModule())) {
            answer.add(DocEntry.withTitle(title, "Module: " + entry.getModule()));
        }
        return answer;
    }

    /**
     * The node of the schema at a path, the items of a list going by the key of the list; null when the test schema
     * cannot be had or has no such keys.
     */
    private static Walk walk(String path) {
        JsonNode model = CitrusTestChecks.schema().model();
        if (model == null) {
            return null;
        }
        JsonNode node = model;
        List<String> action = new ArrayList<>();
        if (path != null && !path.isEmpty()) {
            for (String key : path.split("/")) {
                if (stepsIntoActions(node)) {
                    action.clear();
                }
                node = CitrusTestDocs.properties(stepInto(node)).get(key);
                if (node == null) {
                    return null;
                }
                action.add(key);
            }
        }
        return new Walk(node, action);
    }

    /** The map whose keys go under a node: the actions of a list of actions, the item of a list, the node itself. */
    private static JsonNode stepInto(JsonNode node) {
        if (stepsIntoActions(node)) {
            return CitrusTestChecks.schema().model().at(TEST_ACTIONS);
        }
        JsonNode items = CitrusTestDocs.items(node);
        return items != null ? items : node;
    }

    /** Whether the keys under a node are test actions. */
    private static boolean stepsIntoActions(JsonNode node) {
        if (CitrusTestDocs.isActions(node)) {
            return true;
        }
        JsonNode items = CitrusTestDocs.items(node);
        return items != null && CitrusTestDocs.isActions(items);
    }

    /** What a key holds, which says what is inserted after it: a list, a map, or the type of its value. */
    private static String kind(JsonNode node) {
        if (CitrusTestDocs.isActions(node) || CitrusTestDocs.items(node) != null) {
            return "array";
        }
        if (!CitrusTestDocs.properties(node).isEmpty()) {
            return "object";
        }
        return CitrusTestDocs.type(node);
    }
}
