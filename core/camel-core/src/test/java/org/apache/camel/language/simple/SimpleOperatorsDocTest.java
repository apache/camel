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

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

import org.apache.camel.LanguageTestSupport;
import org.apache.camel.language.simple.types.SimpleIllegalSyntaxException;
import org.apache.camel.spi.Registry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Examples of the "Built-in Operators" page of the Simple language (simple-operators.adoc), each with the result that
 * the page gives for it. A failure here means that the page and the language no longer agree: fix the one that is
 * wrong.
 * <p/>
 * Examples that do not work today are in {@link SimpleKnownIssuesTest}, and those of the init block operators are on
 * the "Advanced" page, see {@link SimpleInitBlockTest} and {@link SimpleInitBlockFunctionTest}.
 */
public class SimpleOperatorsDocTest extends LanguageTestSupport {

    @Override
    protected String getLanguageName() {
        return "simple";
    }

    @Override
    protected Registry createCamelRegistry() throws Exception {
        Registry registry = super.createCamelRegistry();
        registry.bind("orderService", new OrderService());
        return registry;
    }

    // ---- Where the operators go ----

    @Test
    public void testInsideOrOutsideTheBraces() {
        for (Object body : new Object[] { List.of("a"), new ArrayList<>() }) {
            boolean expected = !((List<?>) body).isEmpty();
            exchange.getIn().setBody(body);
            // both mean the same thing
            assertPredicate("${body != null && body.size() > 0}", expected);
            assertPredicate("${body} != null && ${body.size()} > 0", expected);
        }

        // inside the braces the answer is a value, so it can be used in a template
        exchange.getIn().setHeader("n", 5);
        assertExpression("Over three: ${header.n > 3}", "Over three: true");
        exchange.getIn().setHeader("n", 2);
        assertExpression("Over three: ${header.n > 3}", "Over three: false");
    }

    @Test
    public void testOperatorNeedsWhitespace() {
        // no whitespace around the minus: a header name and a date pattern
        exchange.getIn().setHeader("Content-Length", 512);
        assertExpression("${header.Content-Length}", 512);
        String before = today("yyyy-MM-dd");
        assertThat(evaluate("${date:now:yyyy-MM-dd}")).isIn(before, today("yyyy-MM-dd"));
    }

    // ---- Comparison Operators ----

    @Test
    public void testRegularExpressionOperators() {
        exchange.getIn().setHeader("country", "DK-2200");
        exchange.getIn().setHeader("pattern", "^DK");

        // =~ matches a part of the value, ==~ and regex the whole value
        assertPredicate("${header.country} =~ 'DK|SE'", true);
        assertPredicate("${header.country} ==~ 'DK|SE'", false);
        assertPredicate("${header.country} regex 'DK|SE'", false);
        assertPredicate("${header.country} ==~ 'DK-\\d+'", true);
        assertPredicate("${header.country} regex 'DK-\\d+'", true);
        assertPredicate("${header.country} !regex 'DK-\\d+'", false);

        // the right-hand side can be a function
        assertPredicate("${header.country} =~ ${header.pattern}", true);

        // !=~ matches no part of the value, also written as !~
        assertPredicate("${header.country} !=~ 'DK|SE'", false);
        assertPredicate("${header.country} !~ 'DK|SE'", false);
        assertPredicate("${header.country} !=~ 'NO|FI'", true);
        assertPredicate("${header.country} !~ 'NO|FI'", true);
    }

    @Test
    public void testDigitsAreComparedAsNumbers() {
        exchange.getIn().setHeader("Account1", "0001");
        exchange.getIn().setHeader("Account2", "001");

        // compared as numbers
        assertPredicate("${header.Account1} == ${header.Account2}", true);
        // compared as text
        assertPredicate("${header.Account1} equals ${header.Account2}", false);
        assertPredicate("${header.Account1} !equals ${header.Account2}", true);
        assertPredicate("${header.Account1} equals '0001'", true);
    }

    @Test
    public void testEqualsAndIgnoreCase() {
        exchange.getIn().setHeader("foo", "FOO");
        assertPredicate("${header.foo} == 'foo'", false);
        assertPredicate("${header.foo} equalsIgnoreCase 'foo'", true);
        assertPredicate("${header.foo} !equalsIgnoreCase 'foo'", false);

        exchange.getIn().setHeader("foo", "foo");
        assertPredicate("${header.foo} == 'foo'", true);
    }

    @Test
    public void testRightSideIsConvertedToTheLeftSide() {
        exchange.getIn().setHeader("bar", 100);
        assertPredicate("${header.bar} == '100'", true);
        assertPredicate("${header.bar} == 100", true);
        assertPredicate("${header.bar} > 100", false);
        assertPredicate("${header.bar} >= 100", true);
    }

    @Test
    public void testNull() {
        assertPredicate("${header.baz} == null", true);
        assertPredicate("${header.baz} != null", false);

        exchange.getIn().setHeader("baz", "x");
        assertPredicate("${header.baz} == null", false);
        assertPredicate("${header.baz} != null", true);
    }

    @Test
    public void testRightSideIsAFunction() {
        exchange.getIn().setHeader("date", "19990101");
        assertPredicate("${header.date} == ${date:now:yyyyMMdd}", false);
        String before = today("yyyyMMdd");
        exchange.getIn().setHeader("date", before);
        boolean same = matches("${header.date} == ${date:now:yyyyMMdd}");
        // true, unless the day changed while the test ran
        assertThat(same || !before.equals(today("yyyyMMdd"))).isTrue();

        exchange.getIn().setHeader("type", "widget");
        assertPredicate("${header.type} == ${bean:orderService?method=getOrderType}", true);
        exchange.getIn().setHeader("type", "gadget");
        assertPredicate("${header.type} == ${bean:orderService?method=getOrderType}", false);
    }

    @Test
    public void testContainsAndRegex() {
        exchange.getIn().setHeader("title", "Camel in Action");
        assertPredicate("${header.title} contains 'Camel'", true);
        assertPredicate("${header.title} contains 'camel'", false);
        assertPredicate("${header.title} containsIgnoreCase 'camel'", true);
        assertPredicate("${header.title} !contains 'Donkey'", true);
        assertPredicate("${header.title} startsWith 'Camel'", true);
        assertPredicate("${header.title} endsWith 'Action'", true);

        // a 4-digit value
        exchange.getIn().setHeader("number", "1234");
        assertPredicate("${header.number} regex '\\d{4}'", true);
        exchange.getIn().setHeader("number", "12345");
        assertPredicate("${header.number} regex '\\d{4}'", false);
    }

    @Test
    public void testIn() {
        for (String type : new String[] { "gold", "silver", "bronze" }) {
            boolean expected = !"bronze".equals(type);
            exchange.getIn().setHeader("type", type);
            assertPredicate("${header.type} in ('gold', 'silver')", expected);
            assertPredicate("${header.type} in ['gold', 'silver']", expected);
            // the spaces after a comma are not part of a value
            assertPredicate("${header.type} in 'gold, silver'", expected);
            assertPredicate("${header.type} !in ('gold', 'silver')", !expected);
            assertPredicate("${header.type} not in ('gold', 'silver')", !expected);
        }

        exchange.getIn().setHeader("number", 2);
        assertPredicate("${header.number} in (1, 2, 3)", true);
        // numbers may be negative
        assertPredicate("${header.number} in (-1, 0)", false);
        exchange.getIn().setHeader("number", -1);
        assertPredicate("${header.number} in (-1, 0)", true);
        assertPredicate("${header.number} in (1, 2, 3)", false);
    }

    @Test
    public void testInComparesNumbersByValue() {
        // an Integer header with value 2 is not in '2.5,3.5', and it is in '2.0,3.0'
        exchange.getIn().setHeader("number", 2);
        assertPredicate("${header.number} in '2.5,3.5'", false);
        assertPredicate("${header.number} in '2.0,3.0'", true);
    }

    @Test
    public void testInWithAnEmptyValue() {
        // a double comma is an empty value: a set of four values
        exchange.getIn().setHeader("medal", "");
        assertPredicate("${header.medal} in ',,bronze,silver,gold'", true);
        assertPredicate("${header.medal} in 'bronze,silver,gold'", false);
        exchange.getIn().setHeader("medal", "silver");
        assertPredicate("${header.medal} in ',,bronze,silver,gold'", true);
    }

    @Test
    public void testInListNeedsCommas() {
        exchange.getIn().setHeader("number", 2);
        // (1 2) is an error, not a list
        assertThatThrownBy(() -> matches("${header.number} in (1 2)"))
                .hasStackTraceContaining("(1 2)");
    }

    @Test
    public void testIs() {
        exchange.getIn().setHeader("type", "gold");
        assertPredicate("${header.type} is 'java.lang.String'", true);
        assertPredicate("${header.type} is 'String'", true);
        assertPredicate("${header.type} !is 'String'", false);
        assertPredicate("${header.type} is 'Integer'", false);
        // a primitive type never matches, as a value is always an object
        assertPredicate("${header.bar} is 'Integer'", true);
        assertPredicate("${header.bar} is 'int'", false);
        // any other type needs its fully qualified class name
        assertPredicate("${header.bar} is 'java.lang.Number'", true);

        assertPredicate("${header.missing} is null", true);
        assertPredicate("${header.type} is null", false);
        assertPredicate("${header.type} !is null", true);

        exchange.getIn().setBody(List.of(1));
        assertPredicate("${body} is 'List'", true);
        assertPredicate("${body} is 'Collection'", true);
        assertPredicate("${body} is 'Map'", false);
        exchange.getIn().setBody(Map.of("a", 1));
        assertPredicate("${body} is 'Map'", true);
        exchange.getIn().setBody(new String[] { "a" });
        assertPredicate("${body} is 'String[]'", true);
        assertPredicate("${body} is 'Object[]'", true);
        exchange.getIn().setBody(new byte[] { 1 });
        assertPredicate("${body} is 'byte[]'", true);

        // a JSON text is a String, not a List or a Map
        exchange.getIn().setBody("[1, 2]");
        assertPredicate("${body} is 'List'", false);
        assertPredicate("${body} is 'String'", true);
    }

    @Test
    public void testRange() {
        // from and end are inclusive
        for (int number : new int[] { 99, 100, 150, 199, 200 }) {
            boolean expected = number >= 100 && number <= 199;
            exchange.getIn().setHeader("number", number);
            assertPredicate("${header.number} range '100..199'", expected);
            assertPredicate("${header.number} !range '100..199'", !expected);
        }
    }

    // ---- Numeric Operators ----

    @Test
    public void testIncrementAndDecrement() {
        exchange.getIn().setHeader("myNumber", 10);
        assertPredicate("${header.myNumber}++ > 10", true);
        assertPredicate("${header.myNumber}-- < 10", true);
        assertPredicate("${header.myNumber}++ > 11", false);

        // the value returned is 101, and the header itself is not changed
        exchange.getIn().setHeader("bar", 100);
        assertExpression("${header.bar}++", 101);
        assertExpression("${header.bar}--", 99);
        assertThat(exchange.getIn().getHeader("bar")).isEqualTo(100);
    }

    @Test
    public void testNoArithmeticOperators() {
        exchange.getIn().setHeader("myNumber", 10);

        // add with the sum function, and subtract with a negative number
        assertPredicate("${sum(${header.myNumber},5)} > 10", true);
        assertPredicate("${sum(${header.myNumber},-5)} < 10", true);
        assertPredicate("${sum(${header.myNumber},-5)} > 10", false);

        // arithmetic inside the braces fails with an error that says what to write
        assertThatThrownBy(() -> evaluate("${header.myNumber + 5}")).hasStackTraceContaining("sum");
        assertThatThrownBy(() -> evaluate("${header.myNumber * 2}")).hasStackTraceContaining("arithmetic");

        // the text outside a function is plain text
        assertExpression("${header.myNumber} + 5", "10 + 5");
    }

    @Test
    public void testNamesThatLookLikeArithmetic() {
        exchange.getIn().setHeader("a + 1", "brackets");
        exchange.getIn().setHeader("item-1", "minus");
        exchange.getIn().setHeader("a/2", "slash");
        exchange.getIn().setHeader("a + b", "word");

        // such a name is read with brackets
        assertExpression("${header[a + 1]}", "brackets");
        // a minus or slash without spaces is part of the name
        assertExpression("${header.item-1}", "minus");
        assertExpression("${header.a/2}", "slash");
        // a word that is not a function is part of the name too
        assertExpression("${header.a + b}", "word");
    }

    // ---- Ternary Operator ----

    @Test
    public void testTernary() {
        exchange.getIn().setHeader("foo", 5);
        assertExpression("${header.foo > 0 ? 'positive' : 'negative'}", "positive");
        assertThat(evaluate("${header.foo > 0 ? 1 : 0}")).hasToString("1");
        assertThat(evaluate("${header.foo > 0 ? ${header.foo} : null}")).isEqualTo(5);

        exchange.getIn().setHeader("foo", -5);
        assertExpression("${header.foo > 0 ? 'positive' : 'negative'}", "negative");
        assertThat(evaluate("${header.foo > 0 ? 1 : 0}")).hasToString("0");
        assertThat(evaluate("${header.foo > 0 ? ${header.foo} : null}")).isNull();
    }

    @Test
    public void testTernaryWithSeveralComparisons() {
        exchange.getIn().setHeader("age", 30);
        exchange.getIn().setHeader("country", "DK");
        assertExpression("${header.age > 18 && header.country == 'DK' ? 'yes' : 'no'}", "yes");

        exchange.getIn().setHeader("country", "SE");
        assertExpression("${header.age > 18 && header.country == 'DK' ? 'yes' : 'no'}", "no");
        assertExpression("${header.age > 18 || header.country == 'DK' ? 'yes' : 'no'}", "yes");
    }

    @Test
    public void testNestedTernary() {
        String grade = "${header.score >= 90 ? 'A' : ${header.score >= 80 ? 'B' : 'C'}}";
        exchange.getIn().setHeader("score", 95);
        assertExpression(grade, "A");
        exchange.getIn().setHeader("score", 85);
        assertExpression(grade, "B");
        exchange.getIn().setHeader("score", 50);
        assertExpression(grade, "C");
    }

    @Test
    public void testTernaryOutsideTheBracesIsText() {
        // not a ternary: only the two functions are evaluated, and the rest is copied as-is
        exchange.getIn().setBody(List.of("x"));
        assertExpression("${body.size()} == 0 ? ${null} : ${body[0]}", "1 == 0 ?  : x");
    }

    // ---- Elvis Operator ----

    @Test
    public void testElvis() {
        assertExpression("${header.username} ?: 'Guest'", "Guest");
        assertExpression("${header.username ?: 'Guest'}", "Guest");
        assertExpression("Hello ${header.nickname ?: ${header.username} ?: 'Guest'}", "Hello Guest");

        exchange.getIn().setHeader("username", "scott");
        assertExpression("${header.username} ?: 'Guest'", "scott");
        assertExpression("${header.username ?: 'Guest'}", "scott");
        assertExpression("Hello ${header.nickname ?: ${header.username} ?: 'Guest'}", "Hello scott");

        exchange.getIn().setHeader("nickname", "tiger");
        assertExpression("Hello ${header.nickname ?: ${header.username} ?: 'Guest'}", "Hello tiger");

        // an empty value falls back
        exchange.getIn().setHeader("username", "");
        assertExpression("${header.username ?: 'Guest'}", "Guest");

        // as in a SQL parameter
        assertExpression("select * from orders limit ${header.limit ?: 10}", "select * from orders limit 10");
    }

    @Test
    public void testElvisNeedsASpaceOnBothSides() {
        exchange.getIn().setHeader("limit", 5);
        exchange.getIn().setHeader("limit ?:10", "another header");

        // reads a header named "limit ?:10"
        assertExpression("${header.limit ?:10}", "another header");
        // the ?:10 is text after the header
        assertExpression("${header.limit} ?:10", "5 ?:10");
    }

    // ---- Chain Operator ----

    @Test
    public void testChain() {
        exchange.getIn().setBody("Hello World");
        assertExpression("${substringAfter('Hello')} ~> ${trim()} ~> ${uppercase()}", "WORLD");
        // the message body is not changed
        assertThat(exchange.getIn().getBody()).isEqualTo("Hello World");
    }

    @Test
    public void testNullSafeChain() {
        exchange.getIn().setBody("Hello World");
        // there is nothing after Camel, so the chain does not continue
        assertThat(evaluate("${substringAfter('Camel')} ?~> ${uppercase()}")).isNull();
        assertExpression("${substringAfter('Hello')} ?~> ${trim()} ?~> ${uppercase()}", "WORLD");
    }

    @Test
    public void testChainWithParam() {
        exchange.getIn().setBody("   Hello World from the Camel ");

        assertExpression("${trim()} ~> ${replace('Hello','Hi')} ~> ${split(' ')} ~> ${size()}", 5);
        assertExpression("${trim()} ~> ${replace('Hello','Hi',$param)} ~> ${split($param,' ')} ~> ${size($param)}", 5);
        assertExpression("${trim()} ~> ${replace('Hello','Hi',$param)}", "Hi World from the Camel");
    }

    // ---- Boolean Operators ----

    @Test
    public void testAndBindsTighterThanOr() {
        String plain = "${header.level} == 'gold' || ${header.level} == 'silver' && ${header.country} == 'DK'";
        String grouped = "(${header.level} == 'gold' || ${header.level} == 'silver') && ${header.country} == 'DK'";
        String inBraces = "${(header.level == 'gold' || header.level == 'silver') && header.country == 'DK'}";
        String ternary = "${(header.level == 'gold' || header.level == 'silver') && header.country == 'DK' ? 'yes' : 'no'}";

        // a || (b && c): true for a gold customer, and for a silver customer in DK
        assertLevelAndCountry(plain, "gold", "SE", true);
        assertLevelAndCountry(plain, "gold", "DK", true);
        assertLevelAndCountry(plain, "silver", "DK", true);
        assertLevelAndCountry(plain, "silver", "SE", false);
        assertLevelAndCountry(plain, "bronze", "DK", false);

        // parentheses decide the order: a gold or silver customer, in DK
        for (String predicate : new String[] { grouped, inBraces }) {
            assertLevelAndCountry(predicate, "gold", "SE", false);
            assertLevelAndCountry(predicate, "gold", "DK", true);
            assertLevelAndCountry(predicate, "silver", "DK", true);
            assertLevelAndCountry(predicate, "silver", "SE", false);
            assertLevelAndCountry(predicate, "bronze", "DK", false);
        }

        exchange.getIn().setHeader("level", "gold");
        exchange.getIn().setHeader("country", "SE");
        assertExpression(ternary, "no");
        exchange.getIn().setHeader("country", "DK");
        assertExpression(ternary, "yes");
    }

    @Test
    public void testNotNegatesAGroup() {
        for (String country : new String[] { "DK", "SE", "NO" }) {
            boolean expected = "NO".equals(country);
            exchange.getIn().setHeader("country", country);
            assertPredicate("${body} != null && !(${header.country} == 'DK' || ${header.country} == 'SE')", expected);
            assertPredicate("${!(header.country == 'DK' || header.country == 'SE')}", expected);
        }
    }

    @Test
    public void testParenthesisInALiteralOrAFunctionIsNotAGroup() {
        exchange.getIn().setBody("(x)");
        assertPredicate("${body} == '(x)'", true);
        assertPredicate("${body.substring(1)} == 'x)'", true);

        // a predicate can be split over lines
        exchange.getIn().setHeader("level", "silver");
        exchange.getIn().setHeader("country", "DK");
        assertPredicate("""
                (
                    ${header.level} == 'gold'
                    || ${header.level} == 'silver'
                )
                && ${header.country} == 'DK'""", true);
    }

    @Test
    public void testAndOrNotWords() {
        exchange.getIn().setHeader("country", "DK");
        exchange.getIn().setHeader("blocked", false);
        assertPredicate("${header.country} in ('DK', 'SE') and not ${header.blocked}", true);
        exchange.getIn().setHeader("blocked", true);
        assertPredicate("${header.country} in ('DK', 'SE') and not ${header.blocked}", false);
        exchange.getIn().setHeader("blocked", false);
        exchange.getIn().setHeader("country", "NO");
        assertPredicate("${header.country} in ('DK', 'SE') and not ${header.blocked}", false);

        for (String level : new String[] { "gold", "silver", "bronze" }) {
            exchange.getIn().setHeader("level", level);
            assertPredicate("not (${header.level} == 'gold' or ${header.level} == 'silver')", "bronze".equals(level));
        }
    }

    @Test
    public void testNot() {
        // the body is not empty, and the foo header is abc
        assertPredicate("!${body.isEmpty()}", true);
        assertPredicate("${!body.isEmpty()}", true);
        assertPredicate("!${body.isEmpty()} && ${header.foo} == 'abc'", true);
        assertPredicate("${!body.isEmpty() && header.foo == 'abc'}", true);
        assertPredicate("!${body.isEmpty()} && ${header.foo} == 'bar'", false);
        assertPredicate("${!body.isEmpty() && header.foo == 'bar'}", false);

        // a missing header is false, so its opposite is true
        assertPredicate("!${header.missing}", true);
        // a body that is set is true
        assertPredicate("!${body}", false);

        exchange.getIn().setBody("");
        assertPredicate("!${body.isEmpty()}", false);
        assertPredicate("${!body.isEmpty()}", false);
        // double negation works inside the braces
        assertPredicate("${!!body.isEmpty()}", true);

        // in an expression a ! is ordinary text
        exchange.getIn().setBody("World");
        assertExpression("Hello ${body}!", "Hello World!");
    }

    @Test
    public void testWhereNotDoesNotWork() {
        // ! negates a function or a group, not a comparison
        assertThatThrownBy(() -> matches("!${body} == 'x'")).isInstanceOf(SimpleIllegalSyntaxException.class);
        assertPredicate("!(${body} == 'x')", true);
        assertPredicate("${body} != 'x'", true);
        // it cannot be the right hand side of a comparison
        assertThatThrownBy(() -> matches("${body} == !${header.foo}")).isInstanceOf(SimpleIllegalSyntaxException.class);
        // with a space the ! is not the operator
        assertThatThrownBy(() -> matches("! ${body.isEmpty()}")).isInstanceOf(SimpleIllegalSyntaxException.class);
        // double negation only works inside the braces
        assertThatThrownBy(() -> matches("!!${body.isEmpty()}")).isInstanceOf(SimpleIllegalSyntaxException.class);
    }

    // ---- Combining multiple expression using AND / OR Operator ----

    @Test
    public void testCombineWithAndOr() {
        String and = "${header.title} contains 'Camel' && ${header.type} == 'gold'";
        String or = "${header.title} contains 'Camel' || ${header.type} == 'gold'";

        exchange.getIn().setHeader("title", "Camel in Action");
        exchange.getIn().setHeader("type", "gold");
        assertPredicate(and, true);
        assertPredicate(or, true);

        exchange.getIn().setHeader("type", "silver");
        assertPredicate(and, false);
        assertPredicate(or, true);

        exchange.getIn().setHeader("title", "Donkey in Action");
        assertPredicate(and, false);
        assertPredicate(or, false);
    }

    @Test
    public void testOperatorsAsWrittenInXml() {
        // the predicate of the XML examples, after the XML parser has read &lt; and &amp;&amp;
        exchange.getIn().setHeader("amount", 50);
        exchange.getIn().setHeader("country", "DK");
        assertPredicate("${header.amount} < 100 && ${header.country} == 'DK'", true);
        assertPredicate("${header.amount} < 100 and ${header.country} == 'DK'", true);

        exchange.getIn().setHeader("amount", 100);
        assertPredicate("${header.amount} < 100 && ${header.country} == 'DK'", false);
        assertPredicate("${header.amount} < 100 and ${header.country} == 'DK'", false);
        assertPredicate("${header.amount} <= 100 and ${header.country} == 'DK'", true);
    }

    private void assertLevelAndCountry(String predicate, String level, String country, boolean expected) {
        exchange.getIn().setHeader("level", level);
        exchange.getIn().setHeader("country", country);
        assertPredicate(predicate, expected);
    }

    private Object evaluate(String expression) {
        return evaluateExpression(expression, null);
    }

    private boolean matches(String predicate) {
        return context.resolveLanguage("simple").createPredicate(predicate).matches(exchange);
    }

    private static String today(String pattern) {
        return new SimpleDateFormat(pattern).format(new Date());
    }

    public static final class OrderService {

        public String getOrderType() {
            return "widget";
        }
    }

}
