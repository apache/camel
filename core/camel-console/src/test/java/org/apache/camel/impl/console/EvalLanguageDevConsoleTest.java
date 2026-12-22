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

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.Predicate;
import org.apache.camel.console.DevConsole;
import org.apache.camel.support.ExpressionSupport;
import org.apache.camel.support.LanguageSupport;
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
        // the value, then its class (CAMEL-28597)
        Assertions.assertTrue(text.endsWith("\n42\n(java.lang.Integer)"), text);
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

    /**
     * The class and shape of the result go with its text: as text a List of one Map reads almost as the Map
     * (CAMEL-28597).
     */
    @Test
    public void testEvalGivesTheClassAndShapeOfTheResult() {
        DevConsole con = assertConsoleExists("eval-language", "camel");

        Map<String, Object> line = new LinkedHashMap<>();
        line.put("sku", "CAMEL-MUG");
        line.put("qty", 3);
        Map<String, Object> headers = new LinkedHashMap<>();
        headers.put("line", line);
        headers.put("lines", new ArrayList<>(List.of(line)));
        headers.put("qty", 3);

        JsonObject out = callJson(con, Map.of("template", "${header.line}", "body", "", "headers", headers));
        Assertions.assertEquals("success", out.getString("status"));
        Assertions.assertEquals("{sku=CAMEL-MUG, qty=3}", out.getString("result"));
        Assertions.assertEquals("java.util.LinkedHashMap", out.getString("resultClass"));
        Assertions.assertEquals("a Map of 2 keys: sku, qty", out.getString("resultShape"));
        // and as JSON, which the text of a Map is not
        Assertions.assertEquals("{\"sku\":\"CAMEL-MUG\",\"qty\":3}", out.getString("resultJson"));

        out = callJson(con, Map.of("template", "${header.lines}", "body", "", "headers", headers));
        Assertions.assertEquals("[{sku=CAMEL-MUG, qty=3}]", out.getString("result"));
        Assertions.assertEquals("java.util.ArrayList", out.getString("resultClass"));
        Assertions.assertEquals("a List of 1 element, a Map of 2 keys: sku, qty", out.getString("resultShape"));
        Assertions.assertEquals("[{\"sku\":\"CAMEL-MUG\",\"qty\":3}]", out.getString("resultJson"));

        // a value that is not data has its class only
        out = callJson(con, Map.of("template", "${header.qty}", "body", "", "headers", headers));
        Assertions.assertEquals("3", out.getString("result"));
        Assertions.assertEquals("java.lang.Integer", out.getString("resultClass"));
        Assertions.assertNull(out.get("resultShape"));
        Assertions.assertNull(out.get("resultJson"));

        // a predicate and a null result have neither
        out = callJson(con, Map.of("template", "${header.qty} > 2", "body", "", "headers", headers, "predicate", true));
        Assertions.assertEquals("true", out.getString("result"));
        Assertions.assertNull(out.get("resultClass"));
        out = callJson(con, Map.of("template", "${header.missing}", "body", ""));
        Assertions.assertEquals("success", out.getString("status"));
        Assertions.assertNull(out.get("resultClass"));

        // the text mode says it too
        String text = callText(con, Map.of("template", "${header.lines}", "body", "", "headers", headers));
        Assertions.assertTrue(text.endsWith("(java.util.ArrayList: a List of 1 element, a Map of 2 keys: sku, qty)"), text);
    }

    @Test
    public void testEvalResultJsonOnlyForDataJsonCanHold() {
        DevConsole con = assertConsoleExists("eval-language", "camel");

        Map<String, Object> headers = new LinkedHashMap<>();
        headers.put("when", Map.of("at", new Date(0)));
        headers.put("ids", new int[] { 1, 2 });

        // a Map with a value JSON does not have: its text only
        JsonObject out = callJson(con, Map.of("template", "${header.when}", "body", "", "headers", headers));
        Assertions.assertEquals("success", out.getString("status"));
        Assertions.assertNotNull(out.get("resultShape"));
        Assertions.assertNull(out.get("resultJson"));

        // an array is data
        out = callJson(con, Map.of("template", "${header.ids}", "body", "", "headers", headers));
        Assertions.assertEquals("[1,2]", out.getString("resultJson"));
    }

    /**
     * CAMEL-28806: the console inits the expression and the predicate, as a route does. xquery compiles its query in
     * init, and failed with "config is null" on every evaluation in an integration.
     */
    @Test
    public void testEvalInitsTheExpression() {
        context.getRegistry().bind("needs-init", new NeedsInitLanguage());
        DevConsole con = assertConsoleExists("eval-language", "camel");

        JsonObject out = callJson(con, Map.of("language", "needs-init", "template", "hello", "body", ""));
        Assertions.assertEquals("success", out.getString("status"), out.toJson());
        Assertions.assertEquals("hello", out.getString("result"));

        out = callJson(con, Map.of("language", "needs-init", "template", "hello", "body", "", "predicate", "true"));
        Assertions.assertEquals("success", out.getString("status"), out.toJson());
        Assertions.assertEquals("true", out.getString("result"));
    }

    /** A language whose expressions fail unless they are initialized, as those of xquery do. */
    private static final class NeedsInitLanguage extends LanguageSupport {

        @Override
        public Predicate createPredicate(String expression) {
            return (Predicate) createExpression(expression);
        }

        @Override
        public Expression createExpression(String expression) {
            return new ExpressionSupport() {
                private boolean initialized;

                @Override
                public void init(CamelContext context) {
                    initialized = true;
                }

                @Override
                public <T> T evaluate(Exchange exchange, Class<T> type) {
                    if (!initialized) {
                        throw new IllegalStateException("not initialized");
                    }
                    return exchange.getContext().getTypeConverter().convertTo(type, expression);
                }

                @Override
                public boolean matches(Exchange exchange) {
                    return evaluate(exchange, Object.class) != null;
                }

                @Override
                protected String assertionFailureMessage(Exchange exchange) {
                    return expression;
                }
            };
        }
    }
}
