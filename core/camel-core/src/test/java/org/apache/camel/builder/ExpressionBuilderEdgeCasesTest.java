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
package org.apache.camel.builder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.NoSuchVariableException;
import org.apache.camel.Predicate;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.ExpressionAdapter;
import org.apache.camel.support.builder.ExpressionBuilder;
import org.apache.camel.support.builder.PredicateBuilder;
import org.apache.camel.support.builder.ValueBuilder;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class ExpressionBuilderEdgeCasesTest extends ContextTestSupport {

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    private Object evaluate(Expression expression, Exchange exchange) {
        expression.init(context);
        return expression.evaluate(exchange, Object.class);
    }

    private boolean matches(Predicate predicate, Exchange exchange) {
        predicate.init(context);
        return predicate.matches(exchange);
    }

    @Test
    public void testLessThanWithBothNull() {
        Exchange exchange = new DefaultExchange(context);
        Predicate lessThan = PredicateBuilder.isLessThan(ExpressionBuilder.headerExpression("a"),
                ExpressionBuilder.headerExpression("b"));
        assertThat(matches(lessThan, exchange)).isFalse();
        assertThat(matches(context.resolveLanguage("simple").createPredicate("${header.a} < ${header.b}"), exchange))
                .isFalse();
        // null is equal to null
        assertThat(matches(context.resolveLanguage("simple").createPredicate("${header.a} <= ${header.b}"), exchange))
                .isTrue();
    }

    @Test
    public void testLanguagePredicateWithConcurrentExchanges() throws Exception {
        Predicate predicate = PredicateBuilder.language(ExpressionBuilder.headerExpression("value"), "simple",
                "${body} == 'A'");
        predicate.init(context);

        List<String> wrong = new CopyOnWriteArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            for (int i = 0; i < 5000; i++) {
                String value = i % 2 == 0 ? "A" : "B";
                pool.submit(() -> {
                    Exchange exchange = new DefaultExchange(context);
                    exchange.getMessage().setHeader("value", value);
                    if (predicate.matches(exchange) != "A".equals(value)) {
                        wrong.add(value);
                    }
                });
            }
        } finally {
            pool.shutdown();
        }
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        assertThat(wrong).isEmpty();
    }

    @Test
    public void testMissingVariableSourceIsMandatory() {
        Exchange exchange = new DefaultExchange(context);
        Expression source = ExpressionBuilder.singleInputExpression("variable:missing");
        assertThatThrownBy(() -> evaluate(source, exchange))
                .hasCauseInstanceOf(NoSuchVariableException.class);
    }

    @Test
    public void testInWithNullValue() {
        Exchange exchange = new DefaultExchange(context);
        Predicate in = new ValueBuilder(ExpressionBuilder.headerExpression("foo")).in("a", null);
        assertThat(matches(in, exchange)).isTrue();

        exchange.getMessage().setHeader("foo", "b");
        assertThat(matches(in, exchange)).isFalse();
    }

    @Test
    public void testJoinKeepsEmptyElements() {
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody(Arrays.asList("", "", "c"));
        assertThat(evaluate(context.resolveLanguage("simple").createExpression("${join(',')}"), exchange))
                .isEqualTo(",,c");
    }

    @Test
    public void testHeaderAndVariableAsArrayType() {
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("h", new byte[] { 1, 2 });
        exchange.setVariable("v", new byte[] { 3 });
        assertThat(evaluate(ExpressionBuilder.headerExpression("h", byte[].class), exchange))
                .isEqualTo(new byte[] { 1, 2 });
        assertThat(evaluate(ExpressionBuilder.variableExpression("v", byte[].class), exchange))
                .isEqualTo(new byte[] { 3 });
        exchange.getMessage().setHeader("ints", new int[] { 4, 5 });
        exchange.setVariable("matrix", new byte[][] { { 6 } });
        exchange.getMessage().setHeader("nested", new Nested[] { new Nested() });
        assertThat(evaluate(ExpressionBuilder.headerExpression("ints", int[].class), exchange))
                .isEqualTo(new int[] { 4, 5 });
        assertThat(evaluate(ExpressionBuilder.variableExpression("matrix", byte[][].class), exchange))
                .isEqualTo(new byte[][] { { 6 } });
        assertThat(evaluate(ExpressionBuilder.headerExpression("nested", Nested[].class), exchange))
                .isInstanceOf(Nested[].class);
    }

    @Test
    public void testConcatWithNullConstant() {
        Exchange exchange = new DefaultExchange(context);
        Expression concat = ExpressionBuilder.concatExpression(
                List.of(ExpressionBuilder.constantExpression(null), ExpressionBuilder.constantExpression("x")));
        assertThat(evaluate(concat, exchange)).isEqualTo("x");
    }

    @Test
    public void testConcatOfEachNumberOfParts() {
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("h1", "A");
        // text outside Latin-1 mixed with Latin-1 text
        exchange.getMessage().setHeader("h3", "Ç日本");
        exchange.getMessage().setHeader("h5", 5);
        // h2, h4 and h6 are missing, so they add nothing
        String[] headerTexts = { "A", "", "Ç日本", "", "5", "" };

        for (int size = 1; size <= headerTexts.length; size++) {
            // only functions: the concatenation without constants
            List<Expression> functions = new ArrayList<>();
            StringBuilder expectedFunctions = new StringBuilder();
            // functions and text: the concatenation that prepares its constants in init
            List<Expression> mixed = new ArrayList<>();
            StringBuilder expectedMixed = new StringBuilder();
            for (int i = 0; i < size; i++) {
                functions.add(ExpressionBuilder.headerExpression("h" + (i + 1)));
                expectedFunctions.append(headerTexts[i]);
                if (i % 2 == 0) {
                    mixed.add(ExpressionBuilder.constantExpression("<" + i + ">"));
                    expectedMixed.append("<").append(i).append(">");
                } else {
                    mixed.add(ExpressionBuilder.headerExpression("h" + i));
                    expectedMixed.append(headerTexts[i - 1]);
                }
            }

            Expression mixedBeforeInit = ExpressionBuilder.concatExpression(mixed);
            assertThat(mixedBeforeInit.evaluate(exchange, String.class)).as("%d parts before init", size)
                    .isEqualTo(expectedMixed.toString());
            assertThat(evaluate(ExpressionBuilder.concatExpression(mixed), exchange)).as("%d parts with constants", size)
                    .isEqualTo(expectedMixed.toString());
            Expression functionsBeforeInit = ExpressionBuilder.concatExpression(functions);
            assertThat(functionsBeforeInit.evaluate(exchange, String.class)).as("%d functions before init", size)
                    .isEqualTo(expectedFunctions.toString());
            assertThat(evaluate(ExpressionBuilder.concatExpression(functions), exchange)).as("%d functions", size)
                    .isEqualTo(expectedFunctions.toString());
        }
    }

    @Test
    public void testConcatWithoutTextIsEmpty() {
        Exchange exchange = new DefaultExchange(context);
        for (int size = 1; size <= 5; size++) {
            List<Expression> missing = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                missing.add(ExpressionBuilder.headerExpression("missing" + i));
            }
            assertThat(evaluate(ExpressionBuilder.concatExpression(missing), exchange)).isEqualTo("");
        }
    }

    @Test
    public void testConcatReturnsNewString() {
        Exchange exchange = new DefaultExchange(context);
        String value = new String("Hello");
        exchange.getMessage().setHeader("value", value);
        for (int size = 1; size <= 5; size++) {
            List<Expression> parts = new ArrayList<>();
            parts.add(ExpressionBuilder.headerExpression("value"));
            for (int i = 1; i < size; i++) {
                parts.add(ExpressionBuilder.headerExpression("missing" + i));
            }
            assertThat(evaluate(ExpressionBuilder.concatExpression(parts), exchange)).isEqualTo("Hello")
                    .isNotSameAs(value);
        }
    }

    @Test
    public void testConcatEvaluatesInOrderAndStopsAtFailure() {
        Exchange exchange = new DefaultExchange(context);
        for (int size = 2; size <= 6; size++) {
            List<String> evaluated = new ArrayList<>();
            List<Expression> parts = new ArrayList<>();
            int failing = size - 2;
            for (int i = 0; i < size; i++) {
                String name = "part" + i;
                boolean fail = i == failing;
                parts.add(new ExpressionAdapter() {
                    @Override
                    public Object evaluate(Exchange exchange) {
                        evaluated.add(name);
                        if (fail) {
                            throw new IllegalStateException("Forced failure of " + name);
                        }
                        return name;
                    }
                });
            }
            Expression concat = ExpressionBuilder.concatExpression(parts);
            assertThatThrownBy(() -> evaluate(concat, exchange)).isInstanceOf(IllegalStateException.class)
                    .hasMessage("Forced failure of part" + failing);
            List<String> expected = new ArrayList<>();
            for (int i = 0; i <= failing; i++) {
                expected.add("part" + i);
            }
            assertThat(evaluated).as("%d parts", size).isEqualTo(expected);
        }
    }

    @Test
    public void testConcatOfCollectionChangedDuringEvaluation() {
        Exchange exchange = new DefaultExchange(context);
        // as with a loop, the parts are read with one iterator while they are evaluated
        Queue<Expression> shrinking = new ConcurrentLinkedQueue<>();
        Expression c = textExpression("C", null);
        shrinking.add(textExpression("A", () -> shrinking.remove(c)));
        shrinking.add(textExpression("B", null));
        shrinking.add(c);
        assertThat(evaluate(ExpressionBuilder.concatExpression(shrinking), exchange)).isEqualTo("AB");

        Queue<Expression> growing = new ConcurrentLinkedQueue<>();
        growing.add(textExpression("A", () -> growing.add(textExpression("C", null))));
        growing.add(textExpression("B", null));
        assertThat(evaluate(ExpressionBuilder.concatExpression(growing), exchange)).isEqualTo("ABC");
    }

    @Test
    public void testConcatWithNullEntry() {
        Exchange exchange = new DefaultExchange(context);
        List<String> evaluated = new ArrayList<>();
        // expressions only: a null entry fails, and the parts after it are not evaluated
        Expression functions = ExpressionBuilder.concatExpression(Arrays.asList(
                textExpression("A", () -> evaluated.add("A")), null, textExpression("C", () -> evaluated.add("C"))));
        assertThatThrownBy(() -> functions.evaluate(exchange, String.class)).isInstanceOf(NullPointerException.class);
        assertThat(evaluated).containsExactly("A");
        // with constants, before init: a null entry adds nothing
        Expression mixed = ExpressionBuilder.concatExpression(Arrays.asList(
                ExpressionBuilder.constantExpression("x"), null, textExpression("A", null)));
        assertThat(mixed.evaluate(exchange, String.class)).isEqualTo("xA");
    }

    private static Expression textExpression(String text, Runnable onEvaluate) {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                if (onEvaluate != null) {
                    onEvaluate.run();
                }
                return text;
            }
        };
    }

    @Test
    public void testConcatOfCollectionThatIsNotList() {
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("a", "A");
        Collection<Expression> parts = new LinkedHashSet<>(
                List.of(
                        ExpressionBuilder.constantExpression("x"), ExpressionBuilder.headerExpression("a"),
                        ExpressionBuilder.constantExpression("y")));
        assertThat(evaluate(ExpressionBuilder.concatExpression(parts), exchange)).isEqualTo("xAy");
        Collection<Expression> functions = new LinkedHashSet<>(
                List.of(
                        ExpressionBuilder.headerExpression("a"), ExpressionBuilder.headerExpression("missing")));
        assertThat(evaluate(ExpressionBuilder.concatExpression(functions), exchange)).isEqualTo("A");
    }

    @Test
    public void testSimpleTemplates() {
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody("World");
        exchange.getMessage().setHeader("a", "A");
        exchange.getMessage().setHeader("c", "C");
        assertThat(evaluate(ExpressionBuilder.simpleExpression("Hello ${body}"), exchange)).isEqualTo("Hello World");
        assertThat(evaluate(ExpressionBuilder.simpleExpression("${body}!"), exchange)).isEqualTo("World!");
        assertThat(evaluate(ExpressionBuilder.simpleExpression("${header.a}${header.missing}"), exchange))
                .isEqualTo("A");
        assertThat(evaluate(ExpressionBuilder.simpleExpression("Hello ${body}!"), exchange)).isEqualTo("Hello World!");
        assertThat(evaluate(ExpressionBuilder.simpleExpression("${header.a}-${header.c}"), exchange)).isEqualTo("A-C");
        assertThat(evaluate(ExpressionBuilder.simpleExpression("<${header.a}|${header.missing}|${header.c}>"), exchange))
                .isEqualTo("<A||C>");
    }

    @Test
    public void testLanguageExpressionInitsItsInput() {
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("foo", "Hello");
        Expression expression = ExpressionBuilder.languageExpression(
                ExpressionBuilder.simpleExpression("${header.foo} World"), "simple", "${body}", String.class);
        assertThat(evaluate(expression, exchange)).isEqualTo("Hello World");
    }

    public static class Nested {
    }
}
