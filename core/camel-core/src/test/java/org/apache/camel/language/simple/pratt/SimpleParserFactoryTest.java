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

import java.util.ArrayList;
import java.util.List;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.language.simple.SimpleExpressionParser;
import org.apache.camel.language.simple.SimpleParserFactory;
import org.apache.camel.language.simple.SimplePredicateParser;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockedStatic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockStatic;

/**
 * Tests which Simple parser the factory chooses. Isolated as it changes a JVM system property.
 */
@Isolated
class SimpleParserFactoryTest {

    private CamelContext context;
    private String property;

    @BeforeEach
    void setUp() {
        property = System.getProperty(SimpleParserFactory.SYSTEM_PROPERTY);
        System.clearProperty(SimpleParserFactory.SYSTEM_PROPERTY);
        context = new DefaultCamelContext();
        context.start();
    }

    @AfterEach
    void tearDown() {
        context.stop();
        if (property == null) {
            System.clearProperty(SimpleParserFactory.SYSTEM_PROPERTY);
        } else {
            System.setProperty(SimpleParserFactory.SYSTEM_PROPERTY, property);
        }
    }

    @ParameterizedTest
    @CsvSource(nullValues = "unset", value = {
            // option, system property, whether the Pratt parser is chosen
            "unset,   unset,   false",
            "pratt,   unset,   true",
            "classic, unset,   false",
            "unset,   pratt,   true",
            "unset,   classic, false",
            "classic, pratt,   false",
            "pratt,   classic, true"
    })
    void choosesTheParser(String option, String systemProperty, boolean pratt) {
        if (option != null) {
            context.getGlobalOptions().put(SimpleParserFactory.OPTION, option);
        }
        if (systemProperty != null) {
            System.setProperty(SimpleParserFactory.SYSTEM_PROPERTY, systemProperty);
        }

        assertThat(SimpleParserFactory.newPredicateParser(context, "true", true, false, null).getClass())
                .isEqualTo(pratt ? PrattPredicateParser.class : SimplePredicateParser.class);
        assertThat(SimpleParserFactory.newExpressionParser(context, "a", true, false, null).getClass())
                .isEqualTo(pratt ? PrattExpressionParser.class : SimpleExpressionParser.class);
    }

    @Test
    void noCamelContextMeansClassic() {
        System.setProperty(SimpleParserFactory.SYSTEM_PROPERTY, "pratt");

        assertThat(SimpleParserFactory.newPredicateParser(null, "true", true, false, null).getClass())
                .isEqualTo(SimplePredicateParser.class);
        assertThat(SimpleParserFactory.newExpressionParser(null, "a", true, false, null).getClass())
                .isEqualTo(SimpleExpressionParser.class);
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', quoteCharacter = '~', value = {
            // a predicate inside the braces
            "${header.a > 1}; true; PrattPredicateParser",
            // the elvis operator inside the braces
            "${header.missing ?: 'x'}; x; PrattExpressionParser",
            // the condition and the values of a ternary inside the braces
            "${header.a > 1 ? header.a : 'small'}; 2; PrattPredicateParser,PrattExpressionParser"
    })
    void nestedParsingUsesTheChosenParser(String text, String expected, String nested) {
        context.getGlobalOptions().put(SimpleParserFactory.OPTION, "pratt");
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("a", 2);

        List<String> parsers = new ArrayList<>();
        String answer;
        // spies on the factory, to see the parsers that are created while the outer one parses
        try (MockedStatic<SimpleParserFactory> spy = mockStatic(SimpleParserFactory.class, invocation -> {
            Object created = invocation.callRealMethod();
            if (created instanceof SimpleParserFactory.ExpressionParser
                    || created instanceof SimpleParserFactory.PredicateParser) {
                parsers.add(created.getClass().getSimpleName());
            }
            return created;
        })) {
            Expression expression = context.resolveLanguage("simple").createExpression(text);
            expression.init(context);
            answer = expression.evaluate(exchange, String.class);
        }

        assertThat(answer).isEqualTo(expected);
        // the first is the parser of the text itself
        assertThat(parsers).first().isEqualTo("PrattExpressionParser");
        assertThat(parsers.subList(1, parsers.size())).contains(nested.split(","))
                .allMatch(name -> name.startsWith("Pratt"));
    }
}
