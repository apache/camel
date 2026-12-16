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
package org.apache.camel.language.simple.functions;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.NoSuchLanguageException;
import org.apache.camel.Predicate;
import org.apache.camel.language.simple.MiscExpressionBuilder;
import org.apache.camel.language.simple.SimplePredicateExpression;
import org.apache.camel.language.simple.types.SimpleParserException;
import org.apache.camel.spi.Language;
import org.apache.camel.spi.SimpleLanguageFunctionFactory;
import org.apache.camel.support.ExpressionToPredicateAdapter;
import org.apache.camel.support.builder.ExpressionBuilder;
import org.apache.camel.util.StringHelper;

import static org.apache.camel.language.simple.SimpleFunctionHelper.ifStartsWithReturnRemainder;

/**
 * Built-in Simple functions that delegate evaluation to another Camel language: {@code ${jq(exp)}},
 * {@code ${jsonpath(exp)}}, {@code ${xpath(exp)}}, {@code ${simpleJsonpath(exp)}}.
 * <p>
 * All four functions support an optional input-source qualifier so the language operates on a header, exchange
 * property, or variable rather than the body: e.g. {@code ${jq(header:myHeader,.name)}}.
 * <p>
 * {@code ${semantic('name')}} delegates to a named evaluation whose declaration selects the input.
 */
public final class QueryLanguageFunctionFactory implements SimpleLanguageFunctionFactory {

    @Override
    public Expression createFunction(CamelContext camelContext, String function, int index) {
        String remainder;

        remainder = ifStartsWithReturnRemainder("semantic(", function);
        if (remainder != null) {
            if (!remainder.endsWith(")")) {
                throw new SimpleParserException("Valid syntax: ${semantic('evaluationName')}", index);
            }
            String argument = remainder.substring(0, remainder.length() - 1).strip();
            if (argument.length() < 3 || !(argument.startsWith("'") && argument.endsWith("'")
                    || argument.startsWith("\"") && argument.endsWith("\""))) {
                throw new SimpleParserException("Semantic requires one quoted evaluation name", index);
            }
            String name = argument.substring(1, argument.length() - 1);
            if (name.isBlank() || name.indexOf(argument.charAt(0)) >= 0) {
                throw new SimpleParserException("Semantic requires one quoted evaluation name", index);
            }
            Language semantic;
            try {
                semantic = camelContext.resolveLanguage("semantic");
            } catch (NoSuchLanguageException missing) {
                throw new SimpleParserException(
                        "The semantic function requires camel-semantic on the classpath", index);
            }
            Expression expression = semantic.createExpression("ref:" + name);
            return new SemanticExpression(expression, ExpressionToPredicateAdapter.toPredicate(expression));
        }

        remainder = ifStartsWithReturnRemainder("jq(", function);
        if (remainder != null) {
            return delegateLanguageExpression("jq", remainder, function, index);
        }

        remainder = ifStartsWithReturnRemainder("simpleJsonpath(", function);
        if (remainder != null) {
            return createSimpleJsonpathExpression(remainder, function, index);
        }

        remainder = ifStartsWithReturnRemainder("jsonpath(", function);
        if (remainder != null) {
            return delegateLanguageExpression("jsonpath", remainder, function, index);
        }

        remainder = ifStartsWithReturnRemainder("xpath(", function);
        if (remainder != null) {
            return delegateLanguageExpression("xpath", remainder, function, index);
        }

        return null;
    }

    private static Expression delegateLanguageExpression(String name, String remainder, String function, int index) {
        String exp = StringHelper.beforeLast(remainder, ")");
        if (exp == null) {
            throw new SimpleParserException("Valid syntax: ${" + name + "(exp)} was: " + function, index);
        }
        exp = StringHelper.removeLeadingAndEndingQuotes(exp);
        if (hasInputSource(exp)) {
            String[] inputAndExp = splitInputSource(exp);
            return ExpressionBuilder.singleInputLanguageExpression(name, inputAndExp[1], inputAndExp[0]);
        }
        return ExpressionBuilder.languageExpression(name, exp);
    }

    private static Expression createSimpleJsonpathExpression(String remainder, String function, int index) {
        String exp = StringHelper.beforeLast(remainder, ")");
        if (exp == null) {
            throw new SimpleParserException("Valid syntax: ${simpleJsonpath(exp)} was: " + function, index);
        }
        String input = null;
        exp = StringHelper.removeLeadingAndEndingQuotes(exp);
        if (hasInputSource(exp)) {
            String[] inputAndExp = splitInputSource(exp);
            input = inputAndExp[0];
            exp = inputAndExp[1];
        }
        return MiscExpressionBuilder.simpleJsonPathExpression(input, exp);
    }

    private record SemanticExpression(Expression expression, Predicate predicate) implements SimplePredicateExpression {
        @Override
        public void init(CamelContext context) {
            expression.init(context);
        }

        @Override
        public <T> T evaluate(Exchange exchange, Class<T> type) {
            return expression.evaluate(exchange, type);
        }

        @Override
        public boolean matches(Exchange exchange) {
            return predicate.matches(exchange);
        }
    }

    /**
     * Splits input,exp into the input source and the expression. The expression may be quoted, as in
     * ${jsonpath(header:order, '$.id')}: the quotes are removed, as they are when there is no input source.
     */
    private static String[] splitInputSource(String text) {
        String input = StringHelper.before(text, ",");
        String exp = StringHelper.after(text, ",");
        if (input != null) {
            input = input.trim();
        }
        if (exp != null) {
            exp = StringHelper.removeLeadingAndEndingQuotes(exp.trim());
        }
        return new String[] { input, exp };
    }

    private static boolean hasInputSource(String exp) {
        return exp.startsWith("header:") || exp.startsWith("property:")
                || exp.startsWith("exchangeProperty:") || exp.startsWith("variable:");
    }
}
