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
package org.apache.camel.language.simple.pratt;

import java.util.Set;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.Predicate;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.language.simple.SimpleParserFactory;
import org.apache.camel.language.simple.types.SimpleIllegalSyntaxException;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.PluginHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.entry;

/**
 * The init block of the Simple language. Every test runs on both parsers, as the experimental one must do exactly what
 * the classic one does, including what looks like a bug.
 */
@ParameterizedClass
@ValueSource(strings = { "classic", "pratt" })
class PrattInitBlockTest {

    @Parameter
    String parser;

    private CamelContext context;
    private Exchange exchange;

    @BeforeEach
    void setUp() {
        context = new DefaultCamelContext();
        context.getGlobalOptions().put(SimpleParserFactory.OPTION, parser);
        context.start();
        exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("foo", "abc");
        exchange.getMessage().setHeader("bar", 123);
        exchange.getMessage().setBody("  hi  ");
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '"', textBlock = """
            # a quoted value can hold functions, and loses one quote at each end
            $init{ $a := 'x ${header.foo}'; }init$[$a]             | [x abc]
            # a number is text
            $init{ $a := 42; }init$${variable.a}                   | 42
            # ++ needs a space or nothing after it, so the ; makes it text
            $init{ $a := ${header.bar}++}init$$a                   | 124
            $init{ $a := ${header.bar}++; }init$$a                 | 123++
            $init{ $a := ${header.missing} ?: 'd'; }init$$a        | d
            $init{ $a := ${header.foo} ~> ${uppercase()}; }init$$a | ABC
            # a ; and a space end a statement on one line, and the longer name is replaced first
            $init{ $a := 'A'; $ab := 'B'; }init$$ab$a              | BA
            # a name is also replaced where it is the start of a longer word
            $init{ $a := 1; }init$$ax                              | 1x
            # a ; that nothing separates from the next statement is part of the value
            $init{ $a := 1;$b := 2; }init$$a                       | 1;$b := 2
            # without a ; the value takes the space in front of the end of the block
            $init{ $a := 1 }init$[$a]                              | [1 ]
            # text that is not a statement is skipped
            $init{ junk $a := 1; more }init$$a                     | 1
            # a statement with a function that is not closed is dropped
            $init{ $a := 1; $b := ${body; $c := 2; }init$$a$b      | 1$b
            # only a block at the start is a block
            x $init{ $a := 1; }init$                               | x $init{ $a := 1; }init$
            # and only one that has an end
            $init{ $a := 1;                                        | $init{ $a := 1;
            """)
    void evaluatesTheBlockAndTheRest(String text, String expected) {
        assertThat(evaluate(text)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "$init{ $a := 1; $b := ${variable.a}; }init$",
            "$init{\n  // $a := 2;\n  $a := 1; // $c := 3;\n  $b := ${variable.a};\n}init$\n",
            "$init{\r\n  $a := 1;\r\n  $b := ${variable.a};\r\n}init$\r\n" })
    void setsTheVariablesOfTheStatementsThatAreNotComments(String block) {
        assertThat(evaluate(block + "${variable.b}")).isEqualTo("1");
        assertThat(exchange.getVariables()).containsOnly(entry("a", "1"), entry("b", "1"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            $f()                   | HI
            ${f()}                 | HI
            ${function(f)}         | HI
            ${f(${header.foo})}    | ABC
            ${f('x')}              | X
            ${header.foo} ~> $f()  | ABC
            """)
    void definesAFunctionThatTheRestCalls(String call, String expected) {
        assertThat(evaluate("$init{ $f ~:= ${trim()} ~> ${uppercase()}; }init$" + call)).isEqualTo(expected);
        assertThat(functions()).containsExactly("f");
        assertThat(exchange.getVariables()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "$init{ $inner ~:= ${uppercase()}; $outer ~:= ${trim()} ~> $inner(); }init$$outer()",
            "$init{ $inner ~:= ${uppercase()}; $outer ~:= ${trim()} ~> ${function(inner)}; }init$$outer()" })
    void aFunctionCallsAnotherOne(String text) {
        assertThat(evaluate(text)).isEqualTo("HI");
        assertThat(functions()).containsExactlyInAnyOrder("inner", "outer");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            $init{ $a := 1; }init$$a == 1                                   | true
            $init{ $a := 1; }init$$a == 2                                   | false
            $init{ $a := ${header.foo}; }init$${header.foo} == $a           | true
            $init{ $f ~:= ${uppercase()}; }init$${f(${header.foo})} == 'ABC' | true
            """)
    void usesTheNamesInAPredicate(String text, boolean expected) {
        Predicate predicate = context.resolveLanguage("simple").createPredicate(text);
        predicate.init(context);

        assertThat(predicate.matches(exchange)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '"',
               textBlock = """
                       $init{ $a = 1; }init$     | expected symbol initOperator but was character  | 10
                       $init{ $a  := 1; }init$   | expected symbol initOperator but was whiteSpace | 10
                       $init{ $a }init$          | expected symbol initOperator but was eol        | 9
                       $init{ $a := null; }init$ | expected any symbol [functionStart, singleQuote, doubleQuote, numericValue, booleanValue] but was nullValue | 13
                       $init{ $a := -5; }init$   | expected any symbol [functionStart, singleQuote, doubleQuote, numericValue, booleanValue] but was minusValue | 13
                       # a name of the block cannot be a value on its own
                       $init{ $a := $b; }init$   | expected any symbol [functionStart, singleQuote, doubleQuote, numericValue, booleanValue] but was initVariable | 13
                       """)
    void reportsAStatementThatIsWrong(String text, String message, int index) {
        SimpleIllegalSyntaxException e = fails(text);

        assertThat(e.getShortMessage()).isEqualTo(message);
        assertThat(e.getIndex()).isEqualTo(index);
        assertThat(e.getExpression()).isEqualTo(text);
    }

    @ParameterizedTest
    @ValueSource(strings = { "x", "\nx", "\r\nx" })
    void anErrorAfterTheBlockPointsIntoTheRest(String rest) {
        SimpleIllegalSyntaxException e = fails("$init{ $a := 1; }init$" + rest + " ${nope}");

        // one line break after the block is skipped, and the index is in what is left
        assertThat(e.getExpression()).isEqualTo("x ${nope}");
        assertThat(e.getIndex()).isEqualTo(2);
    }

    @Test
    void aChainBindsTighterThanPlusPlusInAValue() {
        String value = "${header.bar}++ ~> ${uppercase()}";
        // the same text is fine outside a block, where ++ binds tighter than the chain
        assertThat(evaluate(value)).isEqualTo("124");

        // in a value the chain takes the ++ before it has its function, which then is missing
        SimpleIllegalSyntaxException e = fails("$init{ $a := " + value + "; }init$$a");

        assertThat(e.getShortMessage()).isEqualTo("left node must be specified on: ++");
        assertThat(e.getIndex()).isEqualTo(-1);
    }

    @Test
    void theFunctionsStayInTheCamelContext() {
        assertThat(fails("${shout()}").getShortMessage()).startsWith("Unknown function: shout()");

        context.resolveLanguage("simple").createExpression("$init{ $shout ~:= ${uppercase()}; }init$");

        // a later expression without an init block now knows the function
        assertThat(evaluate("${shout()}")).isEqualTo("  HI  ");
        assertThat(evaluate("${function(shout,${header.foo})}")).isEqualTo("ABC");
    }

    private String evaluate(String text) {
        Expression expression = context.resolveLanguage("simple").createExpression(text);
        expression.init(context);
        return expression.evaluate(exchange, String.class);
    }

    private SimpleIllegalSyntaxException fails(String text) {
        return catchThrowableOfType(SimpleIllegalSyntaxException.class,
                () -> context.resolveLanguage("simple").createExpression(text));
    }

    private Set<String> functions() {
        return PluginHelper.getSimpleFunctionRegistry(context).getCustomFunctionNames();
    }
}
