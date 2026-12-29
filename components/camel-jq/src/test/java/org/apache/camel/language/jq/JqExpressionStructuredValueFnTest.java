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
package org.apache.camel.language.jq;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The header, property and variable functions return a Map, a List, and a JSON object or array as JSON, and any other
 * value as text (CAMEL-28980).
 */
public class JqExpressionStructuredValueFnTest extends JqTestSupport {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @ParameterizedTest
    @ValueSource(strings = { "header", "property", "variable" })
    public void testMap(String function) {
        Map<String, Object> student = new LinkedHashMap<>();
        student.put("name", "Ann");
        student.put("grades", List.of(7, 10));
        student.put("note", null);

        assertJq("{\"whole\":{\"name\":\"Ann\",\"grades\":[7,10],\"note\":null},\"name\":\"Ann\"}",
                "{ whole: %s(\"x\"), name: %s(\"x\").name }", function, student);
    }

    @ParameterizedTest
    @ValueSource(strings = { "header", "property", "variable" })
    public void testList(String function) {
        assertJq("[\"Ann\",\"Bob\"]", "[ %s(\"x\")[].name ]", function,
                List.of(Map.of("name", "Ann"), Map.of("name", "Bob")));
        assertJq("0", "%s(\"x\") | length", function, List.of());
    }

    @ParameterizedTest
    @ValueSource(strings = { "header", "property", "variable" })
    public void testJsonNode(String function) {
        assertJq("{\"name\":\"Ann\"}", "%s(\"x\")", function, MAPPER.readTree("{\"name\":\"Ann\"}"));
        assertJq("2", "%s(\"x\") | length", function, MAPPER.readTree("[1,2]"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "header", "property", "variable" })
    public void testOtherValuesAreText(String function) {
        assertJq("\"Ann\"", "%s(\"x\")", function, "Ann");
        assertJq("\"5\"", "%s(\"x\")", function, 5);
        assertJq("\"5\"", "%s(\"x\")", function, MAPPER.readTree("5"));
        assertJq("\"true\"", "%s(\"x\")", function, true);
        // JSON that is stored as text is text
        assertJq("\"{\\\"name\\\":\\\"Ann\\\"}\"", "%s(\"x\")", function, "{\"name\":\"Ann\"}");
        assertJq("\"Ann\"", "%s(\"x\") | fromjson | .name", function, "{\"name\":\"Ann\"}");
    }

    @ParameterizedTest
    @ValueSource(strings = { "header", "property", "variable" })
    public void testDefaultValue(String function) {
        assertJq("{\"name\":\"Ann\"}", "%s(\"x\"; \"none\")", function, Map.of("name", "Ann"));
        assertJq("\"Ann\"", "%s(\"x\"; [])", function, "Ann");
        assertJq("\"none\"", "%s(\"y\"; \"none\")", function, "Ann");
        assertJq("0", "%s(\"y\"; []) | length", function, "Ann");
        assertJq("{\"name\":\"none\"}", "%s(\"y\"; { name: \"none\" })", function, "Ann");
    }

    @Test
    public void testResultIsNotTheVariableOfTheExchange() {
        Map<String, Object> student = new LinkedHashMap<>(Map.of("name", "Ann"));
        assertJq("{\"name\":\"Bob\"}", "%s(\"x\") | .name = \"Bob\"", "variable", student);
        assertEquals(Map.of("name", "Ann"), student);
    }

    private void assertJq(String expected, String expression, String function, Object value) {
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody("{}");
        switch (function) {
            case "header" -> exchange.getMessage().setHeader("x", value);
            case "property" -> exchange.setProperty("x", value);
            default -> exchange.setVariable("x", value);
        }
        JqExpression jq = new JqExpression(expression.replace("%s", function));
        jq.init(context);
        assertEquals(MAPPER.readTree(expected), jq.evaluate(exchange));
    }
}
