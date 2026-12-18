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
package org.apache.camel.dsl.jbang.core.commands;

import java.util.List;

import org.apache.camel.dsl.jbang.core.commands.DebugMessageEdit.Change;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DebugMessageEditTest {

    private static JsonObject message(String body, String bodyType) {
        JsonArray headers = new JsonArray();
        headers.add(header("num", "java.lang.Integer", 1));
        headers.add(header("name", "java.lang.String", "Camel"));
        headers.add(header("multi", "java.lang.String", "a\nb"));
        JsonArray variables = new JsonArray();
        variables.add(header("count", "java.lang.Long", 5L));
        JsonArray properties = new JsonArray();
        properties.add(header("CamelToEndpoint", "java.lang.String", "mock://result"));
        properties.add(header("flag", "java.lang.Boolean", true));
        JsonObject message = new JsonObject();
        message.put("headers", headers);
        message.put("exchangeVariables", variables);
        message.put("exchangeProperties", properties);
        JsonObject jb = new JsonObject();
        jb.put("type", bodyType);
        if (body != null) {
            // the debugger escapes the body text in the JSON
            jb.put("value", Jsoner.escape(body));
        }
        message.put("body", jb);
        return message;
    }

    private static JsonObject header(String key, String type, Object value) {
        JsonObject jo = new JsonObject();
        jo.put("key", key);
        jo.put("type", type);
        jo.put("value", value);
        return jo;
    }

    @Test
    void unchangedTextHasNoChanges() {
        DebugMessageEdit edit = new DebugMessageEdit(message("Hello \"World\"\n# not a comment", "java.lang.String"));
        String text = edit.toText("to1", "route1");

        assertThat(text).contains("node to1 of route route1", "--- headers ---\nnum: 1\nname: Camel\n",
                "--- variables ---\ncount: 5\n", "--- properties ---\nCamelToEndpoint: mock://result\nflag: true\n",
                "The header multi has more than one line",
                "--- body ---\nHello \"World\"\n# not a comment\n");
        assertThat(text).doesNotContain("multi: ");
        assertThat(edit.changes(text)).isEmpty();
        // an empty file keeps the message
        assertThat(edit.changes("")).isEmpty();
    }

    @Test
    void changedHeadersAndBody() {
        DebugMessageEdit edit = new DebugMessageEdit(message("Hello", "java.lang.String"));
        String text = edit.toText("to1", "route1")
                .replace("num: 1\n", "num: 42\n")
                .replace("name: Camel\n", "added: a: b\n")
                .replace("--- body ---\nHello\n", "--- body ---\nBye\n# still the body\n");

        List<Change> changes = edit.changes(text);

        assertThat(changes).containsExactly(
                new Change("removeheader", "name", null, null),
                new Change("setheader", "num", "42", "java.lang.Integer"),
                new Change("setheader", "added", "a: b", null),
                new Change("setbody", null, "Bye\n# still the body", "java.lang.String"));
    }

    @Test
    void changedVariablesAndProperties() {
        DebugMessageEdit edit = new DebugMessageEdit(message("Hello", "java.lang.String"));
        String text = edit.toText("to1", "route1")
                .replace("count: 5\n", "count: 6\nmore: yes\n")
                .replace("flag: true\n", "");

        List<Change> changes = edit.changes(text);

        assertThat(changes).containsExactly(
                new Change("setvariable", "count", "6", "java.lang.Long"),
                new Change("setvariable", "more", "yes", null),
                new Change("removeproperty", "flag", null, null));
        assertThat(changes.get(0).what()).isEqualTo("variable count");
        assertThat(changes.get(2).what()).isEqualTo("exchange property flag");
        assertThat(new Change("setbody", null, "x", null).what()).isEqualTo("body");
    }

    @Test
    void nullBody() {
        DebugMessageEdit edit = new DebugMessageEdit(message(null, "null"));
        String text = edit.toText("to1", null);

        assertThat(edit.changes(text)).isEmpty();
        assertThat(edit.changes(text.replace("--- body ---\n\n", "--- body ---\nHi\n")))
                .containsExactly(new Change("setbody", null, "Hi", null));
    }

    @Test
    void partialBodyIsMarked() {
        DebugMessageEdit edit = new DebugMessageEdit(
                message("[Body is instance of java.io.InputStream]", "java.io.BufferedInputStream"));

        assertThat(edit.toText("to1", "route1")).contains("is not all of the body");
    }

    @Test
    void windowsLineBreaks() {
        DebugMessageEdit edit = new DebugMessageEdit(message("Hello", "java.lang.String"));
        String text = edit.toText("to1", "route1").replace("\n", "\r\n");

        assertThat(edit.changes(text)).isEmpty();
    }

    @Test
    void invalidText() {
        DebugMessageEdit edit = new DebugMessageEdit(message("Hello", "java.lang.String"));
        String text = edit.toText("to1", "route1");

        assertThatThrownBy(() -> edit.changes(text.replace("--- body ---\n", "")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("--- body ---");
        assertThatThrownBy(() -> edit.changes(text.replace("num: 1\n", "num 1\n")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("num 1");
        assertThatThrownBy(() -> edit.changes(text.replace("--- variables ---\n", "")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("--- variables ---");
        assertThatThrownBy(() -> edit.changes(text.replace("--- headers ---\n", "")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not in a section");
    }
}
