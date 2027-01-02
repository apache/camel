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
import org.apache.camel.Predicate;
import org.apache.camel.language.simple.SimpleParserFactory;
import org.apache.camel.language.simple.SimplePredicateParser;
import org.apache.camel.language.simple.ast.BinaryExpression;
import org.apache.camel.language.simple.ast.GroupExpression;
import org.apache.camel.language.simple.ast.ListExpression;
import org.apache.camel.language.simple.ast.LogicalExpression;
import org.apache.camel.language.simple.ast.SimpleFunctionStart;
import org.apache.camel.language.simple.ast.SimpleNode;
import org.apache.camel.language.simple.ast.UnaryExpression;
import org.apache.camel.language.simple.types.BinaryOperatorType;
import org.apache.camel.language.simple.types.SimpleIllegalSyntaxException;
import org.apache.camel.language.simple.types.SimpleParserException;
import org.apache.camel.language.simple.types.UnaryOperatorType;
import org.apache.camel.support.ExpressionToPredicateAdapter;
import org.apache.camel.support.builder.PredicateBuilder;

/**
 * Experimental parser of the simple language as a Camel {@link Predicate}, selected by the {@code CamelSimpleParser}
 * option of the CamelContext. A {@link PrattLexer} reads the text into nodes in one pass, and a {@link PrattFolder}
 * folds the operators into a tree. The lexer describes the modes, the whitespace rules and which error wins.
 */
public class PrattPredicateParser extends AbstractPrattParser implements SimpleParserFactory.PredicateParser {

    public PrattPredicateParser(CamelContext camelContext, String expression, boolean allowEscape, boolean skipFileFunctions,
                                Map<String, Expression> cacheExpression) {
        super(camelContext, expression, allowEscape, skipFileFunctions, cacheExpression);
    }

    @Override
    public Predicate parsePredicate() {
        try {
            Expression init = parseInitBlock();
            Predicate pre = doParsePredicate();
            // include init block in expression
            if (init != null) {
                pre = PredicateBuilder.and(PredicateBuilder.alwaysTrue(init), pre);
            }
            return pre;
        } catch (SimpleParserException e) {
            // catch parser exception and turn that into a syntax exceptions
            throw new SimpleIllegalSyntaxException(expression, e.getIndex(), e.getMessage(), e);
        } catch (Exception e) {
            // include exception in rethrown exception
            throw new SimpleIllegalSyntaxException(expression, -1, e.getMessage(), e);
        }
    }

    /**
     * Reads the text into its tree of nodes. An init block is not handled here.
     */
    public List<SimpleNode> parseTokens() {
        List<SimpleNode> nodes = lex(true);
        PrattFolder.fold(nodes, this::prepareGroup);
        return nodes;
    }

    private Predicate doParsePredicate() {
        List<SimpleNode> nodes = parseTokens();

        List<Predicate> predicates = new ArrayList<>();
        for (SimpleNode node : nodes) {
            Expression exp = node.createExpression(camelContext, expression);
            if (exp != null) {
                predicates.add(ExpressionToPredicateAdapter.toPredicate(exp));
            }
        }
        if (predicates.isEmpty()) {
            // return a false predicate as response as there was nothing to parse
            return PredicateBuilder.constant(false);
        } else if (predicates.size() == 1) {
            return predicates.getFirst();
        } else {
            return PredicateBuilder.and(predicates);
        }
    }

    /**
     * The operand a group stands for: the list of in and !in, or the one predicate in the parentheses.
     */
    private SimpleNode prepareGroup(SimpleNode previous, GroupExpression group) {
        if (previous instanceof BinaryExpression binary
                && (binary.getOperator() == BinaryOperatorType.IN || binary.getOperator() == BinaryOperatorType.NOT_IN)) {
            return new ListExpression(group);
        }
        if (!"(".equals(group.getToken().getText())) {
            throw new SimpleParserException(SimplePredicateParser.BRACKETS_HINT, group.getToken().getIndex());
        }
        List<SimpleNode> inner = new ArrayList<>(group.getNodes());
        PrattFolder.fold(inner, this::prepareGroup);
        if (inner.size() != 1 || !isPredicate(inner.getFirst())) {
            throw new SimpleParserException(
                    "( ) must hold one predicate, such as (${header.a} == 'x' || ${header.b} == 'x')",
                    group.getToken().getIndex());
        }
        group.setNode(inner.getFirst());
        return group;
    }

    /** Whether the node is a predicate on its own, as the one in parentheses has to be. */
    private static boolean isPredicate(SimpleNode node) {
        return node instanceof BinaryExpression
                || node instanceof LogicalExpression
                || node instanceof GroupExpression
                || node instanceof SimpleFunctionStart
                || node instanceof UnaryExpression unary && unary.getOperator() == UnaryOperatorType.NOT;
    }
}
