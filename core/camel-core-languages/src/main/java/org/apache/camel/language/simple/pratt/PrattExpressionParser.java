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
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Expression;
import org.apache.camel.language.simple.SimpleParserFactory;
import org.apache.camel.language.simple.ast.SimpleNode;
import org.apache.camel.language.simple.types.SimpleIllegalSyntaxException;
import org.apache.camel.language.simple.types.SimpleParserException;
import org.apache.camel.support.builder.ExpressionBuilder;

/**
 * Experimental parser of the simple language as a Camel {@link Expression}, selected by the {@code CamelSimpleParser}
 * option of the CamelContext. A {@link PrattLexer} reads the text into nodes in one pass, and a {@link PrattFolder}
 * folds the operators into a tree. The lexer describes the modes, the whitespace rules and which error wins.
 */
public class PrattExpressionParser extends AbstractPrattParser implements SimpleParserFactory.ExpressionParser {

    public PrattExpressionParser(CamelContext camelContext, String expression, boolean allowEscape, boolean skipFileFunctions,
                                 Map<String, Expression> cacheExpression) {
        super(camelContext, expression, allowEscape, skipFileFunctions, cacheExpression);
    }

    @Override
    public Expression parseExpression() {
        try {
            Expression init = parseInitBlock();
            Expression exp = doParseExpression();
            // include init block in expression
            if (init != null) {
                exp = ExpressionBuilder.concatExpression(List.of(init, exp));
            }
            return exp;
        } catch (SimpleParserException e) {
            // catch parser exception and turn that into a syntax exceptions
            throw new SimpleIllegalSyntaxException(expression, e.getIndex(), e.getMessage(), e);
        } catch (Exception e) {
            // include exception in rethrown exception
            throw new SimpleIllegalSyntaxException(expression, -1, e.getMessage(), e);
        }
    }

    private Expression doParseExpression() {
        List<SimpleNode> nodes = lex(false);
        // an expression has no groups
        PrattFolder.fold(nodes, (previous, group) -> group);

        List<Expression> expressions = new ArrayList<>();
        for (SimpleNode node : nodes) {
            Expression exp = node.createExpression(camelContext, expression);
            if (exp != null) {
                expressions.add(exp);
            }
        }
        if (expressions.isEmpty()) {
            // return an empty string as response as there was nothing to parse
            return ExpressionBuilder.constantExpression("");
        } else if (expressions.size() == 1) {
            return expressions.getFirst();
        } else {
            // concat expressions as evaluating an expression is like a template language
            return ExpressionBuilder.concatExpression(expressions, expression);
        }
    }
}
