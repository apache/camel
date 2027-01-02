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

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Expression;
import org.apache.camel.Predicate;
import org.apache.camel.language.simple.pratt.PrattExpressionParser;
import org.apache.camel.language.simple.pratt.PrattPredicateParser;

/**
 * Creates the parsers of the Simple language.
 * <p>
 * There is an experimental parser beside the classic one, which is selected per CamelContext with the global option
 * {@value #OPTION}: {@code pratt} for the experimental parser, {@code classic} for the classic one. When the option is
 * not set, the JVM system property {@value #SYSTEM_PROPERTY} decides, with the same values. When neither is set, the
 * classic parser is used.
 */
public final class SimpleParserFactory {

    /** The global option of the CamelContext that selects the parser. */
    public static final String OPTION = "CamelSimpleParser";

    /** The JVM system property that selects the parser when the global option is not set. */
    public static final String SYSTEM_PROPERTY = "camel.simple.parser";

    private static final String PRATT = "pratt";

    private SimpleParserFactory() {
    }

    /** A parser of one text as an expression. */
    public interface ExpressionParser {
        Expression parseExpression();
    }

    /** A parser of one text as a predicate. */
    public interface PredicateParser {
        Predicate parsePredicate();
    }

    public static Expression parseExpression(
            CamelContext camelContext, String text, boolean allowEscape, boolean skipFileFunctions,
            Map<String, Expression> cacheExpression) {
        return newExpressionParser(camelContext, text, allowEscape, skipFileFunctions, cacheExpression).parseExpression();
    }

    public static Predicate parsePredicate(
            CamelContext camelContext, String text, boolean allowEscape, boolean skipFileFunctions,
            Map<String, Expression> cacheExpression) {
        return newPredicateParser(camelContext, text, allowEscape, skipFileFunctions, cacheExpression).parsePredicate();
    }

    public static ExpressionParser newExpressionParser(
            CamelContext camelContext, String text, boolean allowEscape, boolean skipFileFunctions,
            Map<String, Expression> cacheExpression) {
        return isPratt(camelContext)
                ? new PrattExpressionParser(camelContext, text, allowEscape, skipFileFunctions, cacheExpression)
                : new SimpleExpressionParser(camelContext, text, allowEscape, skipFileFunctions, cacheExpression);
    }

    public static PredicateParser newPredicateParser(
            CamelContext camelContext, String text, boolean allowEscape, boolean skipFileFunctions,
            Map<String, Expression> cacheExpression) {
        return isPratt(camelContext)
                ? new PrattPredicateParser(camelContext, text, allowEscape, skipFileFunctions, cacheExpression)
                : new SimplePredicateParser(camelContext, text, allowEscape, skipFileFunctions, cacheExpression);
    }

    private static boolean isPratt(CamelContext camelContext) {
        if (camelContext == null) {
            return false;
        }
        String parser = camelContext.getGlobalOption(OPTION);
        if (parser == null) {
            parser = System.getProperty(SYSTEM_PROPERTY);
        }
        return PRATT.equals(parser);
    }
}
