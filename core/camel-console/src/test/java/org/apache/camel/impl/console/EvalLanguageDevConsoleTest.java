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
package org.apache.camel.impl.console;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.camel.console.DevConsole;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class EvalLanguageDevConsoleTest extends AbstractDevConsoleTest {

    @Test
    public void testEvalWithBody() {
        DevConsole con = assertConsoleExists("eval-language", "camel");

        JsonObject out = callJson(con, Map.of(
                "language", "simple",
                "template", "${body}",
                "body", "Hello World"));

        Assertions.assertEquals("success", out.getString("status"));
        Assertions.assertEquals("Hello World", out.getString("result"));
    }

    @Test
    public void testEvalWithHeaders() {
        DevConsole con = assertConsoleExists("eval-language", "camel");

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("myKey", "myValue");

        JsonObject out = callJson(con, Map.of(
                "language", "simple",
                "template", "${header.myKey}",
                "body", "",
                "headers", headers));

        Assertions.assertEquals("success", out.getString("status"));
        Assertions.assertEquals("myValue", out.getString("result"));
    }

    @Test
    public void testEvalWithVariables() {
        DevConsole con = assertConsoleExists("eval-language", "camel");

        Map<String, String> variables = new LinkedHashMap<>();
        variables.put("foo", "bar");

        JsonObject out = callJson(con, Map.of(
                "language", "simple",
                "template", "${variable.foo}",
                "body", "",
                "variables", variables));

        Assertions.assertEquals("success", out.getString("status"));
        Assertions.assertEquals("bar", out.getString("result"));
    }

    @Test
    public void testEvalResolvesPropertyPlaceholders() {
        DevConsole con = assertConsoleExists("eval-language", "camel");
        context.getPropertiesComponent().addInitialProperty("myThreshold", "30");

        JsonObject out = callJson(con, Map.of(
                "language", "simple",
                "template", "{{myThreshold}}",
                "body", ""));
        Assertions.assertEquals("success", out.getString("status"));
        Assertions.assertEquals("30", out.getString("result"));

        out = callJson(con, Map.of(
                "language", "simple",
                "template", "${body} >= {{myThreshold}}",
                "predicate", "true",
                "body", "42"));
        Assertions.assertEquals("success", out.getString("status"));
        Assertions.assertEquals("true", out.getString("result"));

        out = callJson(con, Map.of(
                "language", "simple",
                "template", "{{unknownKey}}",
                "body", ""));
        Assertions.assertEquals("failed", out.getString("status"));
    }

    @Test
    public void testEvalPredicate() {
        DevConsole con = assertConsoleExists("eval-language", "camel");

        JsonObject out = callJson(con, Map.of(
                "language", "simple",
                "template", "${body} == 'Hello'",
                "body", "Hello",
                "predicate", true));

        Assertions.assertEquals("success", out.getString("status"));
        Assertions.assertEquals("true", out.getString("result"));
    }

    @Test
    public void testEvalWithResultType() {
        DevConsole con = assertConsoleExists("eval-language", "camel");

        // the resultType goes to the language as in a route: the body as an Integer
        JsonObject out = callJson(con, Map.of(
                "language", "simple",
                "template", "${body}",
                "body", "0042",
                "resultType", "java.lang.Integer"));
        Assertions.assertEquals("success", out.getString("status"));
        Assertions.assertEquals("42", out.getString("result"));

        // the short name of a java.lang class, as a route resolves it
        out = callJson(con, Map.of(
                "language", "simple",
                "template", "${body}",
                "body", "0042",
                "resultType", "Integer"));
        Assertions.assertEquals("42", out.getString("result"));

        out = callJson(con, Map.of(
                "language", "simple",
                "template", "${body}",
                "body", "0042",
                "resultType", "com.example.NoSuchType"));
        Assertions.assertEquals("failed", out.getString("status"));
        JsonObject exception = out.getMap("exception");
        Assertions.assertTrue(exception.getString("message").contains("com.example.NoSuchType"));

        String text = callText(con, Map.of(
                "language", "simple",
                "template", "${body}",
                "body", "0042",
                "resultType", "java.lang.Integer"));
        Assertions.assertTrue(text.endsWith("\n42"), text);
    }

    @Test
    public void testEvalTextWithUnknownResultType() {
        DevConsole con = assertConsoleExists("eval-language", "camel");

        // the text output reports the error, as the json output does, instead of throwing
        String text = callText(con, Map.of(
                "language", "simple",
                "template", "${body}",
                "body", "0042",
                "resultType", "com.example.NoSuchType"));
        Assertions.assertTrue(text.contains("com.example.NoSuchType"), text);
    }

    @Test
    public void testEvalWithBodyAndVariables() {
        DevConsole con = assertConsoleExists("eval-language", "camel");

        Map<String, String> variables = new LinkedHashMap<>();
        variables.put("greeting", "Hi");

        JsonObject out = callJson(con, Map.of(
                "language", "simple",
                "template", "${variable.greeting} ${body}",
                "body", "World",
                "variables", variables));

        Assertions.assertEquals("success", out.getString("status"));
        Assertions.assertEquals("Hi World", out.getString("result"));
    }

    @Test
    public void testEvalWithOptionsOfTheLanguage() {
        DevConsole con = assertConsoleExists("eval-language", "camel");

        // CAMEL-28604: an option of the language as a route sets it, on the model of the expression
        JsonObject out = callJson(con, Map.of(
                "language", "simple",
                "template", " ${body} ",
                "body", "abc",
                "options", Map.of("trim", false)));
        Assertions.assertEquals("success", out.getString("status"));
        Assertions.assertEquals(" abc ", out.getString("result"));

        // with the resultType, as in a route, also as an option
        out = callJson(con, Map.of(
                "language", "simple",
                "template", "${body}",
                "body", "0042",
                "resultType", "java.lang.Integer",
                "options", Map.of("trim", true)));
        Assertions.assertEquals("42", out.getString("result"));
        out = callJson(con, Map.of(
                "language", "simple",
                "template", "${body}",
                "body", "0042",
                "options", Map.of("resultType", "java.lang.Integer")));
        Assertions.assertEquals("42", out.getString("result"));

        // a predicate
        out = callJson(con, Map.of(
                "language", "simple",
                "template", "${body} == 'abc'",
                "body", "abc",
                "predicate", "true",
                "options", Map.of("trim", true)));
        Assertions.assertEquals("true", out.getString("result"));

        // an option the language does not have is named in the error
        out = callJson(con, Map.of(
                "language", "simple",
                "template", "${body}",
                "body", "abc",
                "options", Map.of("nope", "x")));
        Assertions.assertEquals("failed", out.getString("status"));
        JsonObject failure = out.getMap("exception");
        Assertions.assertTrue(failure.getString("message").contains("nope"), failure.getString("message"));
    }
}
