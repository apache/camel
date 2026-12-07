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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * The Citrus YAML test DSL as the catalog tools answer it: what a test file is, its keys, its actions, a sample test,
 * and the keys of one action, all from the test schema of the Citrus catalog (the one {@link CitrusTestChecks} checks a
 * test with). A model asked to write a Citrus test searched the Camel catalog for it (camel_catalog_find citrus test
 * yaml, camel_catalog_sample citrus test) and found nothing, then read section after section of the citrus component
 * page, which is about a component of routes, until it ran out of tool calls without writing the test
 * (test-citrus-orders of the local-model benchmark, qwen4, Dec 2026: 12 of 12 runs).
 * <p/>
 * The schema is the documentation: each action and key has its description there. An action is shown as the YAML it is
 * written in, each key with its type and description as a comment, so the answer can be copied.
 */
public final class CitrusTestDocs {

    /** The name the catalog tools give the Citrus YAML test DSL (camel_catalog_doc name=citrus-test). */
    public static final String NAME = "citrus-test";

    /** What the answers are about, for the hints of other answers. */
    public static final String HINT = "A Citrus test (test/<name>.citrus.it.yaml, run with camel test run) is written in the"
                                      + " Citrus YAML test DSL, not with the citrus component: camel_catalog_doc"
                                      + " name=citrus-test describes it with a sample test, docPage=<action> (http,"
                                      + " http:sendRequest, camel:cli:run) gives the keys of an action, and"
                                      + " camel_catalog_sample name=citrus-test returns the sample test";

    private static final String SAMPLE_RESOURCE = "citrus-test-sample.yaml";
    /** How many actions of a group the overview names; docPage=<group> names them all. */
    private static final int MAX_SUB_ACTIONS = 8;
    /** How deep the keys under an action are shown. */
    private static final int MAX_DEPTH = 5;
    /** How many lines the YAML of an action may have; more are left out with a note. */
    private static final int MAX_LINES = 80;
    /** The method of an HTTP request that stands for the others in the YAML of an action. */
    private static final List<String> PREFERRED = List.of("POST", "GET");
    private static final Set<String> ACTION_REFS = Set.of("#/definitions/TestActions", "#/definitions/TestActionBuilder");

    private static final String ACTION_CATALOG = "citrus-catalog-aggregate-test-actions.json";
    private static final ObjectMapper JSON = JsonMapper.builderWithJackson2Defaults().build();

    private static volatile String sample;
    private static volatile Set<String> actionNames;

    private CitrusTestDocs() {
    }

    /**
     * Whether a name or kind of camel_catalog_doc or camel_catalog_sample asks for the Citrus YAML test DSL:
     * citrus-test, citrus test yaml, citrus yaml dsl, citrus-yaml; not citrus alone, which is the component.
     */
    public static boolean isCitrusTest(String name) {
        if (name == null) {
            return false;
        }
        String lower = name.trim().toLowerCase(Locale.ROOT);
        if (!lower.startsWith("citrus") || lower.equals("citrus")) {
            return false;
        }
        String rest = lower.substring("citrus".length()).replaceAll("[^a-z]+", " ").strip();
        return !rest.isEmpty() && List.of(rest.split(" ")).stream()
                .allMatch(w -> Set.of("test", "tests", "testing", "yaml", "dsl", "it", "case", "testcase", "file",
                        "action", "actions", "syntax", "sample", "example", "examples").contains(w));
    }

    /** Whether a find term is about Citrus tests: it names citrus, and is more than the component name alone. */
    public static boolean findsCitrusTest(String term) {
        if (term == null) {
            return false;
        }
        String lower = term.trim().toLowerCase(Locale.ROOT);
        return lower.contains("citrus") && (isCitrusTest(lower) || lower.contains("test") || lower.contains("yaml"));
    }

    /** The match camel_catalog_find adds for a term about Citrus tests. */
    public static JsonObject findMatch() {
        JsonObject o = new JsonObject();
        o.put("kind", NAME);
        o.put("name", NAME);
        o.put("title", "Citrus YAML test DSL");
        o.put("description", "How to write a Citrus test (test/<name>.citrus.it.yaml, run with camel test run): its"
                             + " keys, its actions and a sample test; camel_catalog_doc name=citrus-test");
        return o;
    }

    /**
     * The Citrus YAML test DSL (no action given), or the keys of one action, such as http, http:sendRequest,
     * camel:cli:run or "camel cli verify".
     *
     * @param action the action, or null for the DSL itself
     * @param all    whether to show the advanced keys too
     */
    public static JsonObject doc(String action, boolean all) {
        if (!CitrusTestChecks.hasSchema()) {
            JsonObject err = CatalogDocs.error("The test schema of Citrus " + CitrusTestChecks.version()
                                               + " could not be loaded (" + CitrusTestChecks.schemaProblem() + ")");
            err.put("sample", sample());
            return err;
        }
        if (action == null || action.isBlank() || isCitrusTest(action) || "main".equalsIgnoreCase(action.trim())) {
            return overview();
        }
        List<String> path = actionPath(action);
        if (path == null) {
            JsonObject err = CatalogDocs.error("Citrus " + CitrusTestChecks.version() + " has no test action '"
                                               + action.trim() + "'");
            err.put("actions", actionNames());
            err.put("hint", "docPage=<action>, with its group as http:sendRequest or camel:cli:run");
            return err;
        }
        return action(path, all);
    }

    /** Whether the text names an action of a Citrus test (http, http:sendRequest, camel cli run). */
    public static boolean isAction(String text) {
        return text != null && !text.isBlank() && CitrusTestChecks.hasSchema() && actionPath(text) != null;
    }

    /** The sample test, which the tests check against the test schema. */
    public static String sample() {
        String s = sample;
        if (s == null) {
            try (InputStream is = CitrusTestDocs.class.getResourceAsStream(SAMPLE_RESOURCE)) {
                s = is != null ? new String(is.readAllBytes(), StandardCharsets.UTF_8) : "";
            } catch (IOException e) {
                s = "";
            }
            sample = s;
        }
        return s;
    }

    /** The answer of camel_catalog_sample name=citrus-test. */
    public static JsonObject sampleAnswer(String name) {
        JsonObject answer = new JsonObject();
        answer.put("name", name != null ? name.trim() : NAME);
        answer.put("kind", NAME);
        answer.put("placement", placement());
        JsonObject one = new JsonObject();
        one.put("source", "Camel CLI, checked against the test schema of Citrus " + CitrusTestChecks.version());
        one.put("yaml", sample());
        answer.put("samples", new JsonArray(List.of(one)));
        answer.put("count", 1);
        answer.put("docHint", "camel_catalog_doc name=citrus-test lists the actions; docPage=<action> gives the keys of"
                              + " one");
        return answer;
    }

    private static String placement() {
        return "a file of its own, test/<name>.citrus.it.yaml in the project directory (camel test init <file> makes"
               + " one); run it with camel test run test/<name>.citrus.it.yaml from the project directory. The paths in"
               + " the test are relative to the test file: ../orders.camel.yaml, ../sample.json";
    }

    private static JsonObject overview() {
        JsonNode model = CitrusTestChecks.schema().model();
        JsonObject answer = new JsonObject();
        answer.put("kind", NAME);
        answer.put("name", NAME);
        answer.put("title", "Citrus YAML test DSL (Citrus " + CitrusTestChecks.version() + ")");
        answer.put("description", "A Citrus test is a YAML file with a name and a list of actions that run in order:"
                                  + " start the integration (camel: cli: run), send a request (http: sendRequest),"
                                  + " check the response (http: receiveResponse), check the log (camel: cli: verify).");
        answer.put("placement", placement());
        JsonObject keys = new JsonObject();
        JsonNode props = model.path("properties");
        for (String key : props.propertyNames()) {
            keys.put(key, description(props.get(key)));
        }
        answer.put("testKeys", keys);
        JsonArray actions = new JsonArray();
        JsonNode top = model.at("/definitions/TestActions/properties");
        for (String name : top.propertyNames()) {
            JsonObject o = new JsonObject();
            o.put("name", name);
            String d = description(top.get(name));
            if (!d.isEmpty()) {
                o.put("description", d);
            }
            List<String> subs = subActions(List.of(name));
            if (subs.size() > MAX_SUB_ACTIONS) {
                // playwright, selenium and kubernetes have dozens: docPage=<group> lists them all
                o.put("actions", new JsonArray(subs.subList(0, MAX_SUB_ACTIONS)));
                o.put("moreActions", subs.size() - MAX_SUB_ACTIONS);
            } else if (!subs.isEmpty()) {
                o.put("actions", new JsonArray(subs));
            }
            actions.add(o);
        }
        answer.put("actions", actions);
        answer.put("sample", sample());
        answer.put("actionHint", "camel_catalog_doc name=citrus-test docPage=<action> gives the keys of an action as"
                                 + " YAML: http:sendRequest, http:receiveResponse, camel:cli:run, camel:cli:verify");
        answer.put("examplesHint", "camel_catalog_examples filter=citrus lists the example projects with a Citrus test"
                                   + " (test/ has it)");
        return answer;
    }

    private static JsonObject action(List<String> path, boolean all) {
        JsonNode top = CitrusTestChecks.schema().model().at("/definitions/TestActions/properties");
        // the keys of each group on the way (http: client, server), then the action with its keys
        List<String> lines = new ArrayList<>();
        List<String> advanced = new ArrayList<>();
        JsonNode node = top.get(path.get(0));
        String indent = "  ";
        lines.add("- " + path.get(0) + ":" + comment(description(node), null));
        for (int i = 1; i < path.size(); i++) {
            Map<String, JsonNode> props = properties(node);
            List<String> siblings = subActions(path.subList(0, i));
            for (Map.Entry<String, JsonNode> e : props.entrySet()) {
                if (!e.getKey().equals(path.get(i)) && !siblings.contains(e.getKey()) && !isAdvanced(e.getValue())
                        && properties(e.getValue()).isEmpty()) {
                    lines.add(indent + e.getKey() + ": <" + type(e.getValue()) + ">"
                              + comment(description(e.getValue()), null));
                }
            }
            node = props.get(path.get(i));
            lines.add(indent + path.get(i) + ":" + comment(description(node), null));
            indent += "  ";
        }
        List<String> subs = subActions(path);
        if (subs.isEmpty()) {
            shape(node, indent, MAX_DEPTH, lines, advanced, String.join(".", path), all);
        } else {
            // a group: its own keys, and its actions by name, each asked for on its own
            Map<String, JsonNode> props = properties(node);
            for (Map.Entry<String, JsonNode> e : props.entrySet()) {
                if (!subs.contains(e.getKey()) && (all || !isAdvanced(e.getValue()))) {
                    lines.add(indent + e.getKey() + ": <" + type(e.getValue()) + ">"
                              + comment(describe(e.getValue()), null));
                } else if (!subs.contains(e.getKey())) {
                    advanced.add(String.join(".", path) + "." + e.getKey());
                }
            }
            for (String sub : subs) {
                lines.add(indent + sub + ": {...}" + comment(description(props.get(sub)), null));
            }
        }
        JsonObject answer = new JsonObject();
        answer.put("kind", NAME);
        answer.put("action", String.join(":", path));
        String d = description(node);
        if (!d.isEmpty()) {
            answer.put("description", d);
        }
        boolean cut = lines.size() > MAX_LINES;
        StringBuilder yaml = new StringBuilder();
        for (String line : cut ? lines.subList(0, MAX_LINES) : lines) {
            yaml.append(line).append('\n');
        }
        answer.put("yaml", yaml.toString());
        answer.put("note", "An item of actions: (or of finally:). Each key with its type and description; write the"
                           + " values, not the <type>. Text values in quotes.");
        if (cut) {
            answer.put("cut", "the YAML is cut at " + MAX_LINES + " lines");
        }
        if (!advanced.isEmpty()) {
            answer.put("advancedKeys", new JsonArray(advanced));
            answer.put("advancedHint", "includeOptions=all shows the advanced keys too");
        }
        if (!subs.isEmpty()) {
            answer.put("actions", new JsonArray(subs));
            answer.put("actionHint", "docPage=" + String.join(":", path) + ":" + subs.get(0) + " gives the keys of one");
        }
        return answer;
    }

    /** The YAML of the keys of a node, each with its type and description, the advanced ones left out unless all. */
    private static void shape(
            JsonNode node, String indent, int depth, List<String> lines, List<String> advanced, String path,
            boolean all) {
        Map<String, JsonNode> props = properties(node);
        // the keys with the same schema, such as the methods of an HTTP request, are shown once
        Map<String, List<String>> same = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> e : props.entrySet()) {
            String ref = refOf(e.getValue());
            String key = ref != null && !isActionRef(ref) ? ref : "key:" + e.getKey();
            same.computeIfAbsent(key, k -> new ArrayList<>()).add(e.getKey());
        }
        for (List<String> keys : same.values()) {
            String key = keys.get(0);
            for (String p : PREFERRED) {
                if (keys.contains(p)) {
                    key = p;
                    break;
                }
            }
            JsonNode value = props.get(key);
            if (!all && isAdvanced(value)) {
                advanced.add(path + "." + key);
                continue;
            }
            String others = null;
            if (keys.size() > 1) {
                List<String> rest = new ArrayList<>(keys);
                rest.remove(key);
                others = "or " + String.join(", ", rest);
            }
            String comment = comment(describe(value), others);
            if (isActions(value)) {
                lines.add(indent + key + ": [<test actions, as under actions:>]" + comment);
                continue;
            }
            JsonNode items = items(value);
            if (items != null) {
                Map<String, JsonNode> itemProps = properties(items);
                if (!itemProps.isEmpty() && depth > 0) {
                    lines.add(indent + key + ":" + comment);
                    int first = lines.size();
                    shape(items, indent + "    ", depth - 1, lines, advanced, path + "." + key + "[]", all);
                    if (lines.size() > first) {
                        String line = lines.get(first);
                        lines.set(first, indent + "  - " + line.substring(indent.length() + 4));
                    }
                } else {
                    lines.add(indent + key + ": [<" + type(items) + ">]" + comment);
                }
                continue;
            }
            if (!properties(value).isEmpty() && depth > 0) {
                lines.add(indent + key + ":" + comment);
                shape(value, indent + "  ", depth - 1, lines, advanced, path + "." + key, all);
            } else {
                lines.add(indent + key + ": <" + type(value) + ">" + comment);
            }
        }
    }

    /**
     * The path of an action in the schema, from its name as a model writes it (http:sendRequest, http sendRequest,
     * http.sendRequest, camel: cli: run, "camel cli verify"), any case; null when there is no such action.
     */
    static List<String> actionPath(String action) {
        String[] words = action.trim().split("[\\s:./]+");
        JsonNode node = CitrusTestChecks.schema().model().at("/definitions/TestActions");
        List<String> path = new ArrayList<>();
        for (String w : words) {
            if (w.isEmpty() || w.equals("-")) {
                continue;
            }
            String found = null;
            for (String key : properties(node).keySet()) {
                if (key.equalsIgnoreCase(w)) {
                    found = key;
                    break;
                }
            }
            if (found == null) {
                return null;
            }
            path.add(found);
            node = properties(node).get(found);
        }
        return path.isEmpty() ? null : path;
    }

    private static JsonArray actionNames() {
        JsonArray names = new JsonArray();
        CitrusTestChecks.schema().model().at("/definitions/TestActions/properties").propertyNames().forEach(names::add);
        return names;
    }

    /** The sub-actions of an action group (http: sendRequest, receiveResponse...; camel: cli...), from the catalog. */
    private static List<String> subActions(List<String> path) {
        String prefix = String.join(":", path) + ":";
        List<String> answer = new ArrayList<>();
        for (String name : actionCatalog()) {
            if (name.startsWith(prefix) && name.indexOf(':', prefix.length()) < 0) {
                answer.add(name.substring(prefix.length()));
            }
        }
        return answer;
    }

    /**
     * The names of the test actions in the action catalog of Citrus (http, http:sendRequest, camel:cli:run), which says
     * which keys of an action are actions of their own; the schema does not. Empty when it cannot be read.
     */
    static Set<String> actionCatalog() {
        Set<String> names = actionNames;
        if (names == null) {
            names = new LinkedHashSet<>();
            try {
                JsonNode catalog = JSON.readTree(CitrusTestChecks.read(CitrusTestChecks.version(), ACTION_CATALOG));
                catalog.propertyNames().forEach(names::add);
            } catch (Exception e) {
                // without it, an action is shown with its keys only
            }
            actionNames = names;
        }
        return names;
    }

    /** The properties of a node, through its references and branches (the methods of sendRequest are in a branch). */
    private static Map<String, JsonNode> properties(JsonNode node) {
        Map<String, JsonNode> answer = new LinkedHashMap<>();
        collect(node, answer, 0);
        return answer;
    }

    private static void collect(JsonNode node, Map<String, JsonNode> answer, int depth) {
        node = deref(node);
        if (node == null || !node.isObject() || depth > 8) {
            return;
        }
        JsonNode props = node.path("properties");
        for (String key : props.propertyNames()) {
            JsonNode v = props.get(key);
            JsonNode had = answer.get(key);
            if (had == null || !substantive(had) && substantive(v)) {
                answer.put(key, v);
            }
        }
        for (String composition : new String[] { "allOf", "anyOf", "oneOf" }) {
            for (JsonNode branch : node.path(composition)) {
                collect(branch, answer, depth + 1);
            }
        }
    }

    private static boolean substantive(JsonNode node) {
        return node != null && node.isObject() && !node.isEmpty();
    }

    /** The node a reference leads to; a reference to the test actions is kept, as they are not shown. */
    private static JsonNode deref(JsonNode node) {
        for (int i = 0; i < 20 && node != null && node.has("$ref"); i++) {
            String ref = node.get("$ref").asString("");
            if (isActionRef(ref) || !ref.startsWith("#")) {
                return node;
            }
            node = CitrusTestChecks.schema().model().at(ref.substring(1));
        }
        return node;
    }

    /** The reference of a node, directly or as the first part of an allOf. */
    private static String refOf(JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.has("$ref")) {
            return node.get("$ref").asString("");
        }
        for (JsonNode part : node.path("allOf")) {
            if (part.has("$ref")) {
                return part.get("$ref").asString("");
            }
        }
        return null;
    }

    private static boolean isActions(JsonNode node) {
        if (isActionRef(refOf(node))) {
            return true;
        }
        JsonNode items = node != null ? deref(node).path("items") : null;
        return items != null && !items.isMissingNode() && isActionRef(refOf(items));
    }

    /** Whether a reference is to the test actions (Set.of does not take null). */
    private static boolean isActionRef(String ref) {
        return ref != null && ACTION_REFS.contains(ref);
    }

    /** The items of a list, or null when the node is not a list. */
    private static JsonNode items(JsonNode node) {
        if (node == null) {
            return null;
        }
        for (JsonNode n : List.of(node, deref(node))) {
            if (n.has("items")) {
                return n.get("items");
            }
            for (JsonNode part : n.path("allOf")) {
                JsonNode d = deref(part);
                if (d.has("items")) {
                    return d.get("items");
                }
            }
        }
        return null;
    }

    /** A value of a node of the schema, from the node, its reference or the parts of an allOf. */
    private static JsonNode value(JsonNode node, String key) {
        if (node == null) {
            return null;
        }
        for (JsonNode n : List.of(node, deref(node))) {
            if (n.has(key)) {
                return n.get(key);
            }
            for (JsonNode part : n.path("allOf")) {
                JsonNode v = part.has(key) ? part.get(key) : deref(part).get(key);
                if (v != null) {
                    return v;
                }
            }
        }
        return null;
    }

    private static String description(JsonNode node) {
        JsonNode d = value(node, "description");
        return d != null ? d.asString("").strip() : "";
    }

    /** The description with the values it takes and its default. */
    private static String describe(JsonNode node) {
        StringBuilder sb = new StringBuilder(description(node));
        JsonNode e = value(node, "enum");
        if (e != null && e.isArray()) {
            List<String> values = new ArrayList<>();
            e.forEach(v -> values.add(v.asString("")));
            sb.append(sb.isEmpty() ? "" : " ").append("One of ").append(String.join(", ", values)).append('.');
        }
        JsonNode def = value(node, "default");
        if (def != null && !def.isNull()) {
            sb.append(sb.isEmpty() ? "" : " ").append("Default ").append(def.asString("")).append('.');
        }
        return sb.toString();
    }

    private static String type(JsonNode node) {
        JsonNode t = value(node, "type");
        return t != null && t.isString() ? t.asString("") : "value";
    }

    private static boolean isAdvanced(JsonNode node) {
        JsonNode c = value(node, "$comment");
        return c != null && c.asString("").contains("group:advanced");
    }

    private static String comment(String description, String more) {
        String text = description == null ? "" : description;
        if (more != null) {
            text = text.isEmpty() ? more : text + " (" + more + ")";
        }
        return text.isEmpty() ? "" : " # " + text.replace('\n', ' ');
    }
}
