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

import java.util.List;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Predicate;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.language.simple.SimpleParserFactory;
import org.apache.camel.language.simple.ast.BinaryExpression;
import org.apache.camel.language.simple.ast.LogicalExpression;
import org.apache.camel.language.simple.ast.OtherExpression;
import org.apache.camel.language.simple.ast.SimpleNode;
import org.apache.camel.language.simple.types.SimpleIllegalSyntaxException;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The precedence and associativity of the operators in the experimental Pratt parser. Every case has another result
 * when the operators are grouped the other way.
 */
class PrattBindingPowerTest {

    private CamelContext context;
    private Exchange exchange;

    @BeforeEach
    void setUp() {
        context = new DefaultCamelContext();
        context.getGlobalOptions().put(SimpleParserFactory.OPTION, "pratt");
        context.start();
        exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("t", true);
        exchange.getMessage().setHeader("f", false);
        exchange.getMessage().setHeader("one", 1);
        exchange.getMessage().setHeader("five", 5);
        exchange.getMessage().setHeader("padded", "  abc  ");
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', quoteCharacter = '~', textBlock = """
            # a group before OR: (t || f) && f
            (${header.t} || ${header.f}) && ${header.f}; false
            # AND before OR: t || (f && f), and (f && f) || t
            ${header.t} || ${header.f} && ${header.f}; true
            ${header.f} && ${header.f} || ${header.t}; true
            # ternary before elvis: (t ? false : 'x') ?: true
            ${header.t} ? false : 'x' ?: true; true
            # binary before ternary: (one == 2) ? false : true
            ${header.one} == 2 ? false : true; true
            # chain before binary: 'abc' == (padded ~> trim())
            'abc' == ${header.padded} ~> ${trim()}; true
            # unary before chain: (five++) ~> body, and not ++ taken as the left hand side of the chain
            ${header.five}++ ~> ${body} == 6; true
            # binary operators associate to the left: (one == 2) == false
            ${header.one} == 2 == false; true
            # the ternary operator associates to the left: (t ? false : true) ? false : true
            ${header.t} ? false : true ? false : true; true
            # a chain after a chain appends to the first one, whose operator is used: ?~> is ignored here
            ${header.t} ~> ${header.missing} ?~> 'x' == 'x'; true
            """)
    void groups(String text, boolean expected) {
        Predicate predicate = context.resolveLanguage("simple").createPredicate(text);
        predicate.init(context);

        assertThat(predicate.matches(exchange)).isEqualTo(expected);
    }

    @Test
    void elvisBindsTighterThanAnd() {
        // f && (t ?: t): the elvis is not a predicate, so AND cannot take it
        assertThatThrownBy(() -> context.resolveLanguage("simple")
                .createPredicate("${header.f} && ${header.t} ?: ${header.t}"))
                .isInstanceOf(SimpleIllegalSyntaxException.class)
                .hasMessageContaining("Logical operator && does not support right hand side token");
    }

    @Test
    void notBindsTighterThanBinary() {
        // (!t) == true, which is refused, and not !(t == true)
        assertThatThrownBy(() -> context.resolveLanguage("simple").createPredicate("!${header.t} == true"))
                .isInstanceOf(SimpleIllegalSyntaxException.class)
                .hasMessageContaining("! cannot be compared");
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', quoteCharacter = '~', value = {
            "${header.t} && ${header.f} && ${header.t}",
            "${header.t} || ${header.f} || ${header.t}"
    })
    void logicalOperatorsAssociateToTheLeft(String text) {
        SimpleNode root = parse(text);

        // the result is the same either way, so look at the tree
        assertThat(root).isInstanceOfSatisfying(LogicalExpression.class, logical -> {
            assertThat(logical.getLeft()).isInstanceOf(LogicalExpression.class);
            assertThat(logical.getRight()).isNotInstanceOf(LogicalExpression.class);
        });
    }

    @Test
    void elvisAssociatesToTheLeft() {
        assertThat(parse("${header.t} ?: ${header.f} ?: ${header.t}"))
                .isInstanceOfSatisfying(OtherExpression.class, elvis -> {
                    assertThat(elvis.getLeft()).isInstanceOf(OtherExpression.class);
                    assertThat(elvis.getRight()).isNotInstanceOf(OtherExpression.class);
                });
    }

    @Test
    void binaryOperatorsAssociateToTheLeft() {
        assertThat(parse("${header.one} == 2 == false"))
                .isInstanceOfSatisfying(BinaryExpression.class,
                        binary -> assertThat(binary.getLeft()).isInstanceOf(BinaryExpression.class));
    }

    private SimpleNode parse(String text) {
        List<SimpleNode> nodes
                = ((PrattPredicateParser) SimpleParserFactory.newPredicateParser(context, text, true, false, null))
                        .parseTokens();
        assertThat(nodes).hasSize(1);
        return nodes.get(0);
    }
}
