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

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.LanguageTestSupport;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.language.simple.types.SimpleIllegalSyntaxException;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * The open points of CAMEL-29157: places where the documentation of the Simple language and the code disagree, and
 * behaviors of the parser that look like bugs. The number of each test is the number of the item in the ticket.
 * <p/>
 * Every test is disabled, as it fails today: it asserts what the item proposes, which is a proposal and not a decision.
 * When an item is fixed, enable its test. When an item is decided the other way (the behavior is intended, or the
 * documentation is changed), change or remove its test.
 * <p/>
 * To see that they all still fail, run the class with
 * {@code -Djunit.jupiter.conditions.deactivate=org.junit.*DisabledCondition}.
 */
public class SimpleKnownIssuesTest extends LanguageTestSupport {

    private static final String TICKET = "CAMEL-29157";

    @Override
    protected String getLanguageName() {
        return "simple";
    }

    @Override
    protected void populateExchange(Exchange exchange) {
        super.populateExchange(exchange);
        exchange.getIn().setBody("hello");
        exchange.getIn().setHeader("one", 1);
        exchange.getIn().setHeader("a", "v1");
        exchange.getIn().setHeader("t", true);
        exchange.getIn().setHeader("f", false);
    }

    // ---- 1. Documentation that disagrees with the code ----

    @Test
    @Disabled(TICKET + " 1.1: the function table lists isEmpty without parentheses")
    public void test1x1IsEmptyWithoutParentheses() {
        assertExpression("${isEmpty}", false);
    }

    @Test
    @Disabled(TICKET + " 1.2: the documentation uses pretty without parentheses")
    public void test1x2PrettyWithoutParentheses() {
        exchange.getIn().setBody("{\"a\": 1}");
        assertThat(evaluate("${pretty}")).isEqualTo(evaluate("${pretty()}"));
    }

    @Test
    @Disabled(TICKET + " 1.3: the documentation says that kindOfType(123) is number")
    public void test1x3KindOfTypeOfANumberLiteral() {
        assertExpression("${kindOfType(123)}", "number");
    }

    @Test
    @Disabled(TICKET + " 1.4: the documentation says that bodyOneLine removes all line breaks")
    public void test1x4BodyOneLineRemovesEveryLineBreak() {
        exchange.getIn().setBody("a\r\nb\nc\rd");
        assertExpression("${bodyOneLine}", "abcd");
    }

    @Test
    @Disabled(TICKET + " 1.5: the operators page shows a range without quotes")
    public void test1x5RangeWithoutQuotes() {
        assertPredicate("${header.bar} range 100..199", true);
        assertPredicate("${header.bar} range 200..299", false);
    }

    @Test
    @Disabled(TICKET + " 1.6: the operators page says to flip a comparison to compare as numbers")
    public void test1x6NumberOnTheLeftHandSide() {
        assertPredicate("100 < ${header.bar}", true);
        assertPredicate("200 < ${header.bar}", false);
    }

    @Test
    @Disabled(TICKET + " 1.7: the documentation shows pretty JSON with an indent of two spaces")
    public void test1x7PrettyJsonAsDocumented() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", "Jack");
        map.put("id", 123);
        exchange.getIn().setBody(map);
        assertExpression("${toPrettyJson()}", """
                {
                  "name": "Jack",
                  "id": 123
                }""");
    }

    // ---- 2. Exceptions of the JDK that escape ----

    @Test
    @Disabled(TICKET + " 2.1: safeQuote throws a NullPointerException for a null body")
    public void test2x1SafeQuoteOfNull() {
        exchange.getIn().setBody(null);
        assertThat(catchThrowable(() -> evaluate("${safeQuote()}"))).isNull();
    }

    @Test
    @Disabled(TICKET + " 2.2: a boolean compared with a number throws a ClassCastException")
    public void test2x2BooleanComparedWithANumber() {
        assertThat(catchThrowable(() -> matches("true < 1.5"))).isNotInstanceOf(ClassCastException.class);
    }

    // ---- 3. Predicates and expressions ----

    @Test
    @Disabled(TICKET + " 3.1: two predicates side by side are combined with AND")
    public void test3x1PredicatesSideBySide() {
        assertThatThrownBy(() -> matches("${header.one} == 1 'x'")).isInstanceOf(SimpleIllegalSyntaxException.class);
        assertThatThrownBy(() -> matches("${header.t} ${header.f}")).isInstanceOf(SimpleIllegalSyntaxException.class);
    }

    @Test
    @Disabled(TICKET + " 3.2: a later null-safe chain operator does not stop on null")
    public void test3x2NullSafeAsSecondChainOperator() {
        assertPredicate("${header.t} ~> ${header.missing} ?~> 'x' == 'x'", false);
    }

    @Test
    @Disabled(TICKET + " 3.3: the logical operators refuse a ternary or elvis operator")
    public void test3x3TernaryAndElvisAfterALogicalOperator() {
        assertThat(catchThrowable(() -> matches("${header.one} == 1 || ${header.one} == 2 ? 'a' : 'b'"))).isNull();
        assertThat(catchThrowable(() -> matches("${header.t} && ${header.f} ?: true"))).isNull();
    }

    @Test
    @Disabled(TICKET + " 3.4: a colon alone reports a ternary without a condition, with the position twice")
    public void test3x4ColonAlone() {
        assertThatThrownBy(() -> matches("${body} : 'a'"))
                .isInstanceOf(SimpleIllegalSyntaxException.class)
                .hasMessageNotContaining("has no condition")
                .hasMessageNotContaining("at index 8 at location 8");
    }

    @Test
    @Disabled(TICKET + " 3.5: comparisons can be chained")
    public void test3x5ChainedComparisons() {
        assertThatThrownBy(() -> matches("${header.one} == 1 == true")).isInstanceOf(SimpleIllegalSyntaxException.class);
    }

    @Test
    @Disabled(TICKET + " 3.6: what follows a chain and its whitespace is not checked")
    public void test3x6TextAfterAChain() {
        assertThatThrownBy(() -> evaluate("x ~> 'y' ${body")).isInstanceOf(SimpleIllegalSyntaxException.class);
        // refused like x ~> z is
        assertThatThrownBy(() -> evaluate("x ~> 'y'  ~> z")).isInstanceOf(SimpleIllegalSyntaxException.class);
    }

    @Test
    @Disabled(TICKET + " 3.7: a quoted value after a chain operator keeps its quotes")
    public void test3x7QuotedValueAfterAChain() {
        assertExpression("${body} ~> 'y'", "y");
    }

    @Test
    @Disabled(TICKET + " 3.8: text without quotes is accepted as a value")
    public void test3x8UnquotedText() {
        assertThatThrownBy(() -> matches("${header.a} == v1")).isInstanceOf(SimpleIllegalSyntaxException.class);
    }

    @Test
    @Disabled(TICKET + " 3.9: the error index is after the end of the text")
    public void test3x9ErrorIndexOfANumber() {
        String text = "${header.a} =~ 12";
        assertThatThrownBy(() -> matches(text))
                .isInstanceOfSatisfying(SimpleIllegalSyntaxException.class,
                        e -> assertThat(e.getIndex()).isEqualTo(text.indexOf("12")));
    }

    @Test
    @Disabled(TICKET + " 3.10: the increment operator is text when more text follows on the next line")
    public void test3x10IncrementBeforeALineBreak() {
        assertExpression("${header.one}++\nmore", "2\nmore");
    }

    @Test
    @Disabled(TICKET + " 3.11: a predicate that ends with the increment operator fails")
    public void test3x11PredicateThatEndsWithIncrement() {
        assertPredicate("${header.one}++", true);
    }

    @Test
    @Disabled(TICKET + " 3.12: the not operator does not work in front of $simple{")
    public void test3x12NotInFrontOfTheLongFunctionStart() {
        assertPredicate("!$simple{body}", false);
        assertPredicate("!$simple{header.missing}", true);
    }

    // ---- 4. Init blocks ----

    @Test
    @Disabled(TICKET + " 4.1: a custom function of an init block is known to every other expression")
    public void test4x1CustomFunctionStaysInTheContext() throws Exception {
        try (CamelContext fresh = new DefaultCamelContext()) {
            fresh.start();
            fresh.resolveLanguage("simple").createExpression("$init{ $g ~:= ${uppercase()}; }init$x").init(fresh);
            assertThatThrownBy(() -> fresh.resolveLanguage("simple").createExpression("${g()}").init(fresh))
                    .isInstanceOf(SimpleIllegalSyntaxException.class)
                    .hasMessageContaining("Unknown function");
        }
    }

    @Test
    @Disabled(TICKET + " 4.2: a semicolon directly followed by the next statement does not end the statement")
    public void test4x2SemicolonWithoutWhitespace() {
        assertExpression("$init{ $a := 1;$b := 2; }init$[${variable.a}][${variable.b}]", "[1][2]");
    }

    @Test
    @Disabled(TICKET + " 4.3: a statement without a semicolon takes the next line as its value")
    public void test4x3MissingSemicolonBetweenLines() {
        assertThatThrownBy(() -> evaluate("$init{\n$a := 1\n$b := 2;\n}init$[${variable.a}]"))
                .isInstanceOf(SimpleIllegalSyntaxException.class);
    }

    @Test
    @Disabled(TICKET + " 4.4: without a semicolon the value keeps the whitespace in front of the end of the block")
    public void test4x4MissingSemicolonAtTheEnd() {
        assertThatThrownBy(() -> evaluate("$init{ $a := 1 }init$[${variable.a}]"))
                .isInstanceOf(SimpleIllegalSyntaxException.class);
    }

    @Test
    @Disabled(TICKET + " 4.5: text that is not a statement is skipped")
    public void test4x5TextThatIsNotAStatement() {
        assertThatThrownBy(() -> evaluate("$init{ junk $a := 1; }init$[${variable.a}]"))
                .isInstanceOf(SimpleIllegalSyntaxException.class);
    }

    @Test
    @Disabled(TICKET + " 4.6: a statement whose function has no end is dropped")
    public void test4x6FunctionWithoutEnd() {
        assertThatThrownBy(() -> evaluate("$init{ $a := 1; $b := ${body; }init$[${variable.a}]"))
                .isInstanceOf(SimpleIllegalSyntaxException.class);
    }

    @Test
    @Disabled(TICKET + " 4.7: the block ends at the first end marker, also inside a quoted value")
    public void test4x7EndMarkerInAQuotedValue() {
        assertExpression("$init{ $a := 'x }init$ y'; }init$[${variable.a}]", "[x }init$ y]");
    }

    @Test
    @Disabled(TICKET + " 4.8: a variable name is replaced inside longer words")
    public void test4x8NameInsideALongerWord() {
        assertExpression("$init{ $a := 1; }init$[$ax] [$a]", "[$ax] [1]");
    }

    @Test
    @Disabled(TICKET + " 4.9: a value loses one quote at each end, not a pair")
    public void test4x9TwoQuotedValues() {
        assertThatThrownBy(() -> evaluate("$init{ $a := 'a' 'b'; }init$[${variable.a}]"))
                .isInstanceOf(SimpleIllegalSyntaxException.class);
    }

    @Test
    @Disabled(TICKET + " 4.10: null, a negative number and another variable are not accepted as a value")
    public void test4x10ValuesThatAreRefused() {
        assertExpression("$init{ $a := -1; }init$[${variable.a}]", "[-1]");
        assertExpression("$init{ $a := 1; $b := $a; }init$[${variable.b}]", "[1]");
        assertExpression("$init{ $a := null; }init$[${variable.a}]", "[]");
    }

    @Test
    @Disabled(TICKET + " 4.11: only one whitespace is allowed in front of the assignment operator")
    public void test4x11TwoSpacesBeforeTheOperator() {
        assertExpression("$init{ $a  := 1; }init$[${variable.a}]", "[1]");
    }

    @Test
    @Disabled(TICKET + " 4.12: the increment operator in front of the semicolon is text, and fails before a chain")
    public void test4x12IncrementInAValue() {
        // the bar header is 123
        assertExpression("$init{ $a := ${header.bar}++; }init$[${variable.a}]", "[124]");
        assertExpression("$init{ $a := ${header.bar}++ ~> ${uppercase()}; }init$[${variable.a}]", "[124]");
    }

    private Object evaluate(String expression) {
        return evaluateExpression(expression, null);
    }

    private boolean matches(String predicate) {
        return context.resolveLanguage("simple").createPredicate(predicate).matches(exchange);
    }

}
