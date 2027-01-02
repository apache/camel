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
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Expression;
import org.apache.camel.language.simple.ast.SimpleNode;

/**
 * What the experimental expression and predicate parsers share. An init block (<code>$init{ }init$</code>) is parsed by
 * {@link PrattInitBlock}, and the {@link PrattLexer} reads the text after it. An instance parses one text, once.
 */
abstract class AbstractPrattParser {

    protected final CamelContext camelContext;
    /** The text that is parsed: after an init block, what follows it. */
    protected String expression;
    private final boolean allowEscape;
    private final boolean skipFileFunctions;
    private final Map<String, Expression> cacheExpression;

    AbstractPrattParser(CamelContext camelContext, String expression, boolean allowEscape, boolean skipFileFunctions,
                        Map<String, Expression> cacheExpression) {
        this.camelContext = camelContext;
        this.expression = expression;
        this.allowEscape = allowEscape;
        this.skipFileFunctions = skipFileFunctions;
        this.cacheExpression = cacheExpression;
    }

    /**
     * Parses the init block, when there is one, and removes it from the text.
     *
     * @return the expression of the init block, or null
     */
    Expression parseInitBlock() {
        if (!PrattInitBlock.isPresent(expression)) {
            return null;
        }
        PrattInitBlock block = new PrattInitBlock(camelContext, allowEscape, skipFileFunctions, cacheExpression);
        // the init block may only define functions ($f ~:= ...) and then there is no init expression
        Expression init = block.parse(expression);
        this.expression = block.rewriteRest(expression);
        return init;
    }

    List<SimpleNode> lex(boolean predicate) {
        return PrattLexer.lex(expression, predicate, allowEscape, skipFileFunctions, cacheExpression);
    }
}
