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

import org.apache.camel.ExchangeTestSupport;
import org.apache.camel.Expression;
import org.apache.camel.Predicate;
import org.apache.camel.language.simple.types.SimpleIllegalSyntaxException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests for the logical operators in SimplePredicateParser: how && and || combine, and parentheses (CAMEL-28468). Also
 * covers the bug where the right-hand token was reported as the left-hand token in the "does not support right hand
 * side token" error message.
 */
class SimplePredicateParserLogicalTest extends ExchangeTestSupport {

    @Test
    void testAndWithFunctionRightHandSide() {
        exchange.getIn().setBody("hello");
        exchange.getIn().setHeader("active", true);

        SimplePredicateParser parser = new SimplePredicateParser(
                context, "${body} == 'hello' && ${header.active} == true", true, null);
        Predicate predicate = parser.parsePredicate();
        predicate.init(context);

        assertThat(predicate.matches(exchange)).isTrue();
    }

    @Test
    void testOrWithBooleanZenRightHandSide() {
        // CAMEL-24376: boolean-zen shorthand must work as the right operand of ||
        exchange.getIn().setHeader("token", null);
        exchange.setProperty("forceNewSessionToken", true);

        SimplePredicateParser parser = new SimplePredicateParser(
                context, "${header.token} == null || ${exchangeProperty.forceNewSessionToken}", true, null);
        Predicate predicate = parser.parsePredicate();
        predicate.init(context);

        assertThat(predicate.matches(exchange)).isTrue();
    }

    @Test
    void testOrWithBooleanZenLeftHandSide() {
        exchange.getIn().setHeader("active", true);
        exchange.getIn().setBody("other");

        SimplePredicateParser parser = new SimplePredicateParser(
                context, "${header.active} || ${body} == 'hello'", true, null);
        Predicate predicate = parser.parsePredicate();
        predicate.init(context);

        assertThat(predicate.matches(exchange)).isTrue();
    }

    @Test
    void testAndWithBooleanZenOperands() {
        exchange.getIn().setHeader("enabled", true);
        exchange.setProperty("ready", true);

        SimplePredicateParser parser = new SimplePredicateParser(
                context, "${header.enabled} && ${exchangeProperty.ready}", true, null);
        Predicate predicate = parser.parsePredicate();
        predicate.init(context);

        assertThat(predicate.matches(exchange)).isTrue();

        exchange.setProperty("ready", false);
        assertThat(predicate.matches(exchange)).isFalse();
    }

    @Test
    void testOrWithBooleanZenFalseWhenBothOperandsFalse() {
        exchange.getIn().setHeader("token", "abc");
        exchange.setProperty("forceNewSessionToken", false);

        SimplePredicateParser parser = new SimplePredicateParser(
                context, "${header.token} == null || ${exchangeProperty.forceNewSessionToken}", true, null);
        Predicate predicate = parser.parsePredicate();
        predicate.init(context);

        assertThat(predicate.matches(exchange)).isFalse();
    }

    @Test
    void testStandaloneBooleanZenStillWorks() {
        exchange.getIn().setHeader("foo", "yes");

        SimplePredicateParser parser = new SimplePredicateParser(context, "${header.foo}", true, null);
        Predicate predicate = parser.parsePredicate();
        predicate.init(context);

        assertThat(predicate.matches(exchange)).isTrue();
    }

    @Test
    void testAndWithLiteralRightHandSide() {
        exchange.getIn().setBody("foo");

        SimplePredicateParser parser = new SimplePredicateParser(
                context, "${body} == 'foo' && ${body} != 'bar'", true, null);
        Predicate predicate = parser.parsePredicate();
        predicate.init(context);

        assertThat(predicate.matches(exchange)).isTrue();
    }

    @Test
    void testOrWithFunctionRightHandSide() {
        exchange.getIn().setBody("hello");
        exchange.getIn().setHeader("score", 5);

        SimplePredicateParser parser = new SimplePredicateParser(
                context, "${body} == 'world' || ${header.score} > 3", true, null);
        Predicate predicate = parser.parsePredicate();
        predicate.init(context);

        assertThat(predicate.matches(exchange)).isTrue();
    }

    @Test
    void testOrAllFalse() {
        exchange.getIn().setBody("hello");
        exchange.getIn().setHeader("score", 1);

        SimplePredicateParser parser = new SimplePredicateParser(
                context, "${body} == 'world' || ${header.score} > 3", true, null);
        Predicate predicate = parser.parsePredicate();
        predicate.init(context);

        assertThat(predicate.matches(exchange)).isFalse();
    }

    @Test
    void testAndWithNumericRightHandSide() {
        exchange.getIn().setBody(42);

        SimplePredicateParser parser = new SimplePredicateParser(
                context, "${body} > 10 && ${body} < 100", true, null);
        Predicate predicate = parser.parsePredicate();
        predicate.init(context);

        assertThat(predicate.matches(exchange)).isTrue();
    }

    @Test
    void testAndWithNullRightHandSide() {
        exchange.getIn().setBody("present");
        exchange.getIn().setHeader("tag", "x");

        SimplePredicateParser parser = new SimplePredicateParser(
                context, "${body} != null && ${header.tag} != null", true, null);
        Predicate predicate = parser.parsePredicate();
        predicate.init(context);

        assertThat(predicate.matches(exchange)).isTrue();
    }

    @Test
    void testChainedAndOrLogicalOperators() {
        exchange.getIn().setBody("alpha");
        exchange.getIn().setHeader("flag", true);

        SimplePredicateParser parser = new SimplePredicateParser(
                context, "${body} == 'alpha' && ${header.flag} == true || ${body} == 'beta'", true, null);
        Predicate predicate = parser.parsePredicate();
        predicate.init(context);

        assertThat(predicate.matches(exchange)).isTrue();
    }

    @Test
    void testAndBindsTighterThanOr() {
        // CAMEL-28468: a || b && c is a || (b && c), as in Java, and not (a || b) && c
        assertThat(matches("${header.a} == 'x' || ${header.b} == 'x' && ${header.c} == 'x'", "x", "y", "y")).isTrue();
        assertThat(matches("${header.a} == 'x' || ${header.b} == 'x' && ${header.c} == 'x'", "y", "x", "y")).isFalse();
        assertThat(matches("${header.a} == 'x' || ${header.b} == 'x' && ${header.c} == 'x'", "y", "x", "x")).isTrue();
        // the && on the left was already linked first
        assertThat(matches("${header.a} == 'x' && ${header.b} == 'x' || ${header.c} == 'x'", "y", "y", "x")).isTrue();
        assertThat(matches("${header.a} == 'x' && ${header.b} == 'x' || ${header.c} == 'x'", "x", "y", "y")).isFalse();
    }

    @Test
    void testAndBindsTighterThanOrOnBothSides() {
        // a && b || c && d is (a && b) || (c && d)
        String predicate = "${header.a} == 'x' && ${header.b} == 'x' || ${header.c} == 'x' && ${header.d} == 'x'";
        exchange.getIn().setHeader("d", "x");
        assertThat(matches(predicate, "x", "y", "x")).isTrue();
        assertThat(matches(predicate, "x", "x", "y")).isTrue();
        assertThat(matches(predicate, "x", "y", "y")).isFalse();
    }

    @Test
    void testAndBindsTighterThanOrWithNegationAndBooleanZen() {
        exchange.getIn().setHeader("flag", false);
        // ${header.a} == 'x' || (!${header.flag} && ${header.c} == 'x')
        assertThat(matches("${header.a} == 'x' || !${header.flag} && ${header.c} == 'x'", "y", "y", "x")).isTrue();
        assertThat(matches("${header.a} == 'x' || ${header.flag} && ${header.c} == 'x'", "y", "y", "x")).isFalse();
    }

    @Test
    void testAndBindsTighterThanOrInsideBraces() {
        // the predicate written inside one ${ } follows the same rule
        assertThat(matches("${header.a == 'x' || header.b == 'x' && header.c == 'x'}", "x", "y", "y")).isTrue();
    }

    @Test
    void testParenthesesGroup() {
        // CAMEL-28468: parentheses group a part of the predicate
        assertThat(matches("(${header.a} == 'x' || ${header.b} == 'x') && ${header.c} == 'x'", "x", "y", "y")).isFalse();
        assertThat(matches("(${header.a} == 'x' || ${header.b} == 'x') && ${header.c} == 'x'", "x", "y", "x")).isTrue();
        assertThat(matches("${header.a} == 'x' || (${header.b} == 'x' && ${header.c} == 'x')", "x", "y", "y")).isTrue();
        assertThat(matches("${header.c} == 'x' && (${header.a} == 'x' || ${header.b} == 'x')", "y", "x", "x")).isTrue();
        assertThat(matches("${header.c} == 'x' && (${header.a} == 'x' || ${header.b} == 'x')", "y", "y", "x")).isFalse();
    }

    @Test
    void testNestedParentheses() {
        exchange.getIn().setHeader("d", "x");
        String predicate = "((${header.a} == 'x' || ${header.b} == 'x') && (${header.c} == 'x' || ${header.d} == 'y'))";
        assertThat(matches(predicate, "y", "x", "x")).isTrue();
        assertThat(matches(predicate, "y", "x", "y")).isFalse();
        assertThat(matches("((${header.a} == 'x'))", "x", "y", "y")).isTrue();
    }

    @Test
    void testNegatedGroup() {
        assertThat(matches("!(${header.a} == 'x' || ${header.b} == 'x')", "y", "y", "y")).isTrue();
        assertThat(matches("!(${header.a} == 'x' || ${header.b} == 'x')", "y", "x", "y")).isFalse();
        assertThat(matches("${header.c} == 'x' && !(${header.a} == 'x' || ${header.b} == 'x')", "y", "y", "x")).isTrue();
        assertThat(matches("${header.c} == 'x' || !(${header.a} == 'x')", "x", "y", "y")).isFalse();
    }

    @Test
    void testGroupWithBooleanZenAndSpaces() {
        exchange.getIn().setHeader("flag", true);
        assertThat(matches("( ${header.flag} || ${header.a} == 'x' ) && ${header.c} == 'x'", "y", "y", "x")).isTrue();
        assertThat(matches("(${header.flag}) && (${header.a} == 'x')", "x", "y", "y")).isTrue();
    }

    @Test
    void testParenthesesInTextAreNotGroups() {
        exchange.getIn().setBody("(hello)");
        assertThat(matches("${body} == '(hello)'", "x", "y", "y")).isTrue();
        assertThat(matches("${body.substring(1)} == 'hello)'", "x", "y", "y")).isTrue();
        assertThat(matches("${body} contains '(' && ${body} contains ')'", "x", "y", "y")).isTrue();
        assertThat(matches("(${body} == \"(hello)\")", "x", "y", "y")).isTrue();
    }

    @Test
    void testUnbalancedParentheses() {
        assertThat(syntaxError("(${header.a} == 'x' || ${header.b} == 'x'")).contains("( has no ending )");
        assertThat(syntaxError("${header.a} == 'x')")).contains(") has no ( to close");
        assertThat(syntaxError("(${header.a} == 'x')) && ${header.b} == 'x'")).contains(") has no ( to close");
        assertThat(syntaxError("${header.a} == 'x' && ()")).contains("must hold one predicate");
    }

    @Test
    void testGroupNextToLineBreakOrTab() {
        // a predicate in XML or YAML is often split over lines: a tab or a line break next to a parenthesis is
        // whitespace, as a space is
        assertThat(matches("(${header.a} == 'q' || ${header.b} == 'y')\n  && ${header.c} == 'y'", "x", "y", "y")).isTrue();
        assertThat(matches("${header.c} == 'y' &&\t(${header.a} == 'q' || ${header.b} == 'y')", "x", "y", "y")).isTrue();
        assertThat(matches("${header.c} == 'y' &&\r\n(${header.a} == 'q' || ${header.b} == 'y')\r\n", "x", "y", "y"))
                .isTrue();
        assertThat(matches("(\n${header.a} == 'q'\n||\t${header.b} == 'y'\n)\n&& ${header.c} == 'y'", "x", "y", "y"))
                .isTrue();
        assertThat(matches("${header.c} == 'y' &&\n!(${header.a} == 'x' || ${header.b} == 'x')", "x", "y", "y")).isFalse();
        assertThat(matches("${header.c} == 'y' &&\t!${header.a}", "x", "y", "y")).isFalse();
        // in a literal a parenthesis next to whitespace is text
        exchange.getIn().setBody("a (b)\t(c) !x");
        assertThat(matches("${body} == 'a (b)\t(c) !x'", "x", "y", "y")).isTrue();
        assertThat(matches("(${body} == 'a (b)\t(c) !x' && ${header.a} == 'x')", "x", "y", "y")).isTrue();
    }

    @Test
    void testGroupsInsideBraces() {
        // CAMEL-28468: the parentheses group inside one ${ } too, as they do around the functions
        assertThat(matches("${header.a == 'x' || header.b == 'x' && header.c == 'x'}", "x", "y", "y")).isTrue();
        assertThat(matches("${(header.a == 'x' || header.b == 'x') && header.c == 'x'}", "x", "y", "y")).isFalse();
        assertThat(matches("${(header.a == 'x' || header.b == 'x') && header.c == 'x'}", "x", "y", "x")).isTrue();
        assertThat(matches("${header.c == 'x' && (header.a == 'x' || header.b == 'x')}", "y", "x", "x")).isTrue();
        assertThat(matches("${header.c == 'x' && (header.a == 'x' || header.b == 'x')}", "y", "y", "x")).isFalse();
        assertThat(matches("${(header.a == 'x' || header.b == 'x')}", "y", "x", "y")).isTrue();
        assertThat(matches("${(header.a == 'x' || header.b == 'x')}", "y", "y", "y")).isFalse();
    }

    @Test
    void testNestedAndNegatedGroupsInsideBraces() {
        exchange.getIn().setHeader("d", "x");
        String predicate = "${((header.a == 'x' || header.b == 'x') && (header.c == 'x' || header.d == 'y'))}";
        assertThat(matches(predicate, "y", "x", "x")).isTrue();
        assertThat(matches(predicate, "y", "x", "y")).isFalse();
        assertThat(matches("${!(header.a == 'x' || header.b == 'x')}", "y", "y", "y")).isTrue();
        assertThat(matches("${!(header.a == 'x' || header.b == 'x')}", "y", "x", "y")).isFalse();
        assertThat(matches("${header.c == 'x' && !(header.a == 'x' || header.b == 'x')}", "y", "y", "x")).isTrue();
        assertThat(matches("${header.c == 'x' && !(header.a == 'x' || header.b == 'x')}", "x", "y", "x")).isFalse();
    }

    @Test
    void testGroupsInTernaryCondition() {
        assertThat(evaluate("${header.a == 'x' || header.b == 'x' && header.c == 'x' ? 'yes' : 'no'}", "x", "y", "y"))
                .isEqualTo("yes");
        assertThat(evaluate("${(header.a == 'x' || header.b == 'x') && header.c == 'x' ? 'yes' : 'no'}", "x", "y", "y"))
                .isEqualTo("no");
        assertThat(evaluate("${(header.a == 'x' || header.b == 'x') && header.c == 'x' ? 'yes' : 'no'}", "x", "y", "x"))
                .isEqualTo("yes");
        assertThat(evaluate("${!(header.a == 'x' || header.b == 'x') ? 'yes' : 'no'}", "y", "y", "y")).isEqualTo("yes");
        assertThat(evaluate("${(header.a == 'x') ? 'yes' : 'no'}", "y", "y", "y")).isEqualTo("no");
    }

    @Test
    void testParenthesesOfFunctionsInsideBraces() {
        // a parenthesis of a method call or a function argument is not a group
        exchange.getIn().setBody("(hello)");
        assertThat(matches("${body.substring(1) == 'hello)'}", "x", "y", "y")).isTrue();
        assertThat(matches("${body.substring(1, 3) == 'he' && header.a == 'x'}", "x", "y", "y")).isTrue();
        assertThat(matches("${(body.substring(1) == 'hello)' || header.a == 'q') && header.b == 'y'}", "x", "y", "y"))
                .isTrue();
        assertThat(matches("${body.replace('h', 'j') == '(jello)' && (header.a == 'x')}", "x", "y", "y")).isTrue();
        assertThat(matches("${body == '(hello)' && (header.a == 'x')}", "x", "y", "y")).isTrue();
        assertThat(matches("${uppercase(${body}) == '(HELLO)'}", "x", "y", "y")).isTrue();
        assertThat(matches("${date:now:yyyy} > 2000 && (${header.a} == 'x')", "x", "y", "y")).isTrue();
        assertThat(matches("${date:now:yyyy > 2000 && (header.a == 'x')}", "x", "y", "y")).isTrue();
        assertThat(evaluate("${body.substring(1) == 'hello)' ? 'yes' : 'no'}", "x", "y", "y")).isEqualTo("yes");
        assertThat(evaluate("${body.substring(1)}", "x", "y", "y")).isEqualTo("hello)");
        assertThat(evaluate("${date:now:yyyy}", "x", "y", "y")).matches("\\d{4}");
    }

    @Test
    void testHeaderNameWithParentheses() {
        exchange.getIn().setHeader("my(header)", "x");
        assertThat(matches("${header[my(header)]} == 'x'", "x", "y", "y")).isTrue();
        assertThat(matches("(${header[my(header)]} == 'x')", "x", "y", "y")).isTrue();
        assertThat(matches("${header[my(header)] == 'x'}", "x", "y", "y")).isTrue();
        assertThat(matches("${(header[my(header)] == 'x' || header.a == 'q') && header.b == 'y'}", "x", "y", "y")).isTrue();
        assertThat(evaluate("${header[my(header)]}", "x", "y", "y")).isEqualTo("x");
    }

    private String evaluate(String expression, String a, String b, String c) {
        exchange.getIn().setHeader("a", a);
        exchange.getIn().setHeader("b", b);
        exchange.getIn().setHeader("c", c);
        Expression exp = context.resolveLanguage("simple").createExpression(expression);
        exp.init(context);
        return exp.evaluate(exchange, String.class);
    }

    private String syntaxError(String expression) {
        SimplePredicateParser parser = new SimplePredicateParser(context, expression, true, null);
        return assertThrows(SimpleIllegalSyntaxException.class, parser::parsePredicate).getMessage();
    }

    private boolean matches(String expression, String a, String b, String c) {
        exchange.getIn().setHeader("a", a);
        exchange.getIn().setHeader("b", b);
        exchange.getIn().setHeader("c", c);
        Predicate predicate = context.resolveLanguage("simple").createPredicate(expression);
        predicate.init(context);
        return predicate.matches(exchange);
    }

    @Test
    void testInvalidRightHandSideReportsRightToken() {
        // "&&" followed by a bare numeric (not a binary expression) is invalid syntax.
        // The error message must say "right hand side token 42" (the actual offending token),
        // not "right hand side token ==" (which would indicate the left-hand node was reported).
        SimplePredicateParser parser = new SimplePredicateParser(
                context, "${body} == 'foo' && 42", true, null);
        SimpleIllegalSyntaxException ex = assertThrows(SimpleIllegalSyntaxException.class, parser::parsePredicate);
        assertThat(ex.getMessage()).contains("right hand side token 42");
        assertThat(ex.getMessage()).doesNotContain("right hand side token ==");
    }
}
