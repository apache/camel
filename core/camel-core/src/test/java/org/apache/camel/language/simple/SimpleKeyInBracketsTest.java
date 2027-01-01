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
package org.apache.camel.language.simple;

import java.util.List;
import java.util.Map;

import org.apache.camel.LanguageTestSupport;
import org.apache.camel.language.bean.RuntimeBeanExpressionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * CAMEL-29139: a name in brackets can be followed by a key in brackets, which reads the same value as when the name is
 * written with a dot. The brackets around a name are only removed when they belong together.
 */
public class SimpleKeyInBracketsTest extends LanguageTestSupport {

    private static final Map<String, Object> DATA = Map.of("a", 5, "b c", 6, "list", List.of("x", "y"));

    @Override
    protected String getLanguageName() {
        return "simple";
    }

    @BeforeEach
    public void prepareMessage() {
        set("H", DATA);
        set("my.name", DATA);
        exchange.getIn().setHeader("k", "H");
    }

    private void set(String name, Object value) {
        exchange.getIn().setHeader(name, value);
        exchange.setVariable(name, value);
        exchange.setProperty(name, value);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "header", "headers", "in.header", "in.headers", "variable", "variables", "exchangeProperty",
            "header.", "header:", "header?", "variable.", "variable:", "variable?",
            "exchangeProperty.", "exchangeProperty:", "exchangeProperty?" })
    public void testKeyAfterNameInBrackets(String function) {
        assertExpression("${" + function + "[H][a]}", 5);
        assertExpression("${" + function + "['H'][a]}", 5);
        assertExpression("${" + function + "[\"H\"][a]}", 5);
        assertExpression("${" + function + "['H']['a']}", 5);
        assertExpression("${" + function + "['H']['b c']}", 6);
        assertExpression("${" + function + "[my.name][a]}", 5);
        assertExpression("${" + function + "['my.name']['a']}", 5);
        assertExpression("${" + function + "[H]?[a]}", 5);
        assertExpression("${" + function + "[H][list][1]}", "y");
        assertExpression("${" + function + "[H].list[0]}", "x");
        assertExpression("${" + function + "[H].get('list')[last]}", "y");
        assertExpression("${" + function + "[${header.k}][a]}", 5);
        assertExpression("${" + function + "[${header[k]}][a]}", 5);

        // no such key, and no such name
        assertExpression("${" + function + "[H][x]}", null);
        assertExpression("${" + function + "[H]?[x]}", null);
        assertExpression("${" + function + "[unknown][a]}", null);

        assertPredicate("${" + function + "[H][a]} == 5", true);
        assertPredicate("${" + function + "[H][a] == 5}", true);
        assertPredicate("${" + function + "[H][a]} == 6", false);
    }

    @ParameterizedTest
    @ValueSource(strings = { "header", "headers", "in.header", "in.headers", "variable", "variables", "exchangeProperty" })
    public void testOneNameInBrackets(String function) {
        // a name can have brackets, a quote or a function in it, and is still one name
        for (String name : new String[] { "foo", "some key", "a.b", "a[b]", "x[0].y", "[z]", "it's", "a]b", "a][b" }) {
            set(name, "value of " + name);
        }
        for (String name : new String[] { "foo", "some key", "a.b", "a[b]", "x[0].y", "[z]", "it's" }) {
            assertExpression("${" + function + "[" + name + "]}", "value of " + name);
        }
        for (String name : new String[] { "foo", "some key", "a.b", "a[b]", "a]b", "a][b" }) {
            assertExpression("${" + function + "['" + name + "']}", "value of " + name);
        }
        assertExpression("${" + function + "[\"a][b\"]}", "value of a][b");
        // without quotes this is the key b of a
        assertExpression("${" + function + "[a][b]}", null);

        assertExpression("${" + function + "[H].size}", 3);
        assertExpression("${" + function + "[${header[k]}]}", DATA);
    }

    @ParameterizedTest
    @ValueSource(strings = { "header", "headers", "in.header", "in.headers", "variable", "variables", "exchangeProperty" })
    public void testNameWithBracketsFollowedByKey(String function) {
        set("x[0]", DATA);
        set("x", "another value");
        assertExpression("${" + function + "['x[0]'][a]}", 5);
        assertExpression("${" + function + "['x[0]'].size}", 3);
        // needs the quotes, and must not give the value of x without them
        assertExpression("${" + function + "[x[0]][a]}", null);
    }

    @ParameterizedTest
    @ValueSource(strings = { "header", "headers", "in.header", "in.headers", "variable", "variables", "exchangeProperty" })
    public void testNameWithLeadingOperatorFollowedByKey(String function) {
        // in brackets these characters are part of the name, so the value of order must not be used
        set("order", Map.of("a", "another value"));
        for (String name : new String[] { ".order", "?order", "?.order" }) {
            assertExpression("${" + function + "['" + name + "'][a]}", null);
            assertExpression("${" + function + "['" + name + "'].size}", null);
            set(name, DATA);
            assertExpression("${" + function + "['" + name + "'][a]}", 5);
            assertExpression("${" + function + "['" + name + "'].size}", 3);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "header", "headers", "in.header", "in.headers", "variable", "variables", "exchangeProperty" })
    public void testNameWithQuoteFollowedByKey(String function) {
        set("it's", DATA);
        set("a\"b", DATA);
        assertExpression("${" + function + "[\"it's\"][a]}", 5);
        assertExpression("${" + function + "['a\"b'][a]}", 5);
    }

    @ParameterizedTest
    @ValueSource(strings = { "header", "variable", "exchangeProperty" })
    public void testFailsAsNameWithDot(String function) {
        set("text", "hello");
        for (String name : new String[] { "[H]", ".H" }) {
            RuntimeBeanExpressionException e = assertThrows(RuntimeBeanExpressionException.class,
                    () -> assertExpression("${" + function + name + ".list[9]}", null));
            assertInstanceOf(IndexOutOfBoundsException.class, e.getCause());
            assertThrows(RuntimeBeanExpressionException.class,
                    () -> assertExpression("${" + function + name + "[x][a]}", null));
            assertThrows(RuntimeBeanExpressionException.class,
                    () -> assertExpression("${" + function + name + ".unknown[0]}", null));
        }
        for (String name : new String[] { "[text]", ".text" }) {
            assertThrows(RuntimeBeanExpressionException.class,
                    () -> assertExpression("${" + function + name + "[a]}", null));
        }
    }

    @Test
    public void testSameAsNameWithDot() {
        for (String function : new String[] { "header", "variable", "exchangeProperty" }) {
            assertExpression("${" + function + ".H[a]}", 5);
            assertExpression("${" + function + ".H.list[0]}", "x");
        }
    }
}
