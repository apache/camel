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
package org.apache.camel.dsl.jbang.core.commands.test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Arguments;
import org.aesh.command.option.Option;
import org.apache.camel.dsl.jbang.core.commands.CamelCommand;
import org.apache.camel.dsl.jbang.core.commands.ai.CitrusTestDocs;
import org.apache.camel.dsl.jbang.core.common.JsonOutput;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * The Citrus YAML test DSL, as the MCP tool camel_catalog_doc answers name=citrus-test: its actions and the keys of
 * each, its endpoints, beans, functions and validation matchers, so a model that only has a shell can look it up
 * (CAMEL-27525).
 */
@CommandDefinition(name = "doc",
                   description = "Show the Citrus YAML test DSL: the actions and their keys, the endpoints, functions and"
                                 + " validation matchers",
                   generateHelp = true)
public class TestDoc extends CamelCommand {

    @Arguments(description = "What to show: an action (http, http:sendRequest, camel:cli:run), endpoints,"
                             + " endpoints:<type>, configuration, functions, matchers, or a function or matcher by"
                             + " name (default: the DSL with its actions)",
               paramLabel = "page")
    List<String> page = new ArrayList<>();

    @Option(name = "all", hasValue = false, description = "Show the advanced keys of an action or endpoint too")
    boolean all;

    @Option(name = "json", hasValue = false,
            description = "Output in JSON format, as the MCP tool camel_catalog_doc answers name=citrus-test")
    boolean jsonOutput;

    @Override
    public Integer doCall() throws Exception {
        String name = page.isEmpty() ? null : String.join(" ", page);
        JsonObject answer = forShell(CitrusTestDocs.doc(name, all));
        if (jsonOutput) {
            JsonOutput.print(printer(), answer);
        } else {
            printer().println(text(answer));
        }
        return answer.containsKey("error") ? 1 : 0;
    }

    /**
     * The answer with its hints for the shell: the pages of camel_catalog_doc name=citrus-test are pages of camel test
     * doc, and its includeOptions=all is --all. The hint to the example projects goes, as only an MCP tool lists the
     * ones with a Citrus test.
     */
    @SuppressWarnings("unchecked")
    static <T> T forShell(T value) {
        if (value instanceof String s) {
            return (T) s.replace("camel_catalog_doc name=citrus-test docPage=", "camel test doc ")
                    .replace("camel_catalog_doc name=citrus-test", "camel test doc")
                    .replace("docPage=", "camel test doc ")
                    .replace("includeOptions=all", "--all");
        }
        if (value instanceof JsonObject o) {
            JsonObject answer = new JsonObject();
            o.forEach((k, v) -> {
                if (!"examplesHint".equals(k)) {
                    answer.put(k, forShell(v));
                }
            });
            return (T) answer;
        }
        if (value instanceof JsonArray a) {
            JsonArray answer = new JsonArray();
            a.forEach(v -> answer.add(forShell(v)));
            return (T) answer;
        }
        return value;
    }

    /** The answer as text: its title, then each field, a list of names on one line, the YAML as a block. */
    static String text(JsonObject answer) {
        StringBuilder sb = new StringBuilder();
        Object title = answer.get("title");
        if (title != null) {
            sb.append(title).append("\n\n");
        }
        for (Map.Entry<String, Object> e : answer.entrySet()) {
            if (!"title".equals(e.getKey()) && !"kind".equals(e.getKey())) {
                field(sb, "", e.getKey(), e.getValue());
            }
        }
        return sb.toString().stripTrailing();
    }

    private static void field(StringBuilder sb, String indent, String key, Object value) {
        if (value instanceof JsonObject o) {
            sb.append(indent).append(key).append(":\n");
            o.forEach((k, v) -> field(sb, indent + "  ", k, v));
        } else if (value instanceof JsonArray a) {
            if (a.stream().allMatch(v -> !(v instanceof JsonObject) && !(v instanceof JsonArray))) {
                sb.append(indent).append(key).append(": ");
                sb.append(String.join(", ", a.stream().map(String::valueOf).toList())).append('\n');
            } else {
                sb.append(indent).append(key).append(":\n");
                for (Object v : a) {
                    item(sb, indent + "  ", v);
                }
            }
        } else if (value instanceof String s && s.contains("\n")) {
            sb.append(indent).append(key).append(":\n");
            for (String line : s.stripTrailing().split("\n")) {
                sb.append(indent).append("  ").append(line).append('\n');
            }
        } else if (value != null) {
            sb.append(indent).append(key).append(": ").append(value).append('\n');
        }
    }

    /** An item of a list: an object with a name as "- name: description", then its other fields below it. */
    private static void item(StringBuilder sb, String indent, Object value) {
        if (value instanceof JsonObject o && o.get("name") != null) {
            sb.append(indent).append("- ").append(o.get("name"));
            Object description = o.get("description");
            if (description instanceof String d && !d.contains("\n")) {
                sb.append(": ").append(d);
            }
            sb.append('\n');
            o.forEach((k, v) -> {
                if (!"name".equals(k) && !("description".equals(k) && v instanceof String d && !d.contains("\n"))) {
                    field(sb, indent + "    ", k, v);
                }
            });
        } else if (value instanceof JsonObject o) {
            sb.append(indent).append("-\n");
            o.forEach((k, v) -> field(sb, indent + "    ", k, v));
        } else {
            sb.append(indent).append("- ").append(value).append('\n');
        }
    }
}
