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
package org.apache.camel.language.simple.ast;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.Predicate;
import org.apache.camel.language.simple.types.LogicalOperatorType;
import org.apache.camel.language.simple.types.SimpleParserException;
import org.apache.camel.language.simple.types.SimpleToken;
import org.apache.camel.language.simple.types.UnaryOperatorType;
import org.apache.camel.support.ExpressionToPredicateAdapter;
import org.apache.camel.support.builder.PredicateBuilder;
import org.apache.camel.util.ObjectHelper;

/**
 * Represents a logical expression in the AST
 */
public class LogicalExpression extends BaseSimpleNode {

    private final LogicalOperatorType operator;
    private SimpleNode left;
    private SimpleNode right;

    public LogicalExpression(SimpleToken token) {
        super(token);
        operator = LogicalOperatorType.asOperator(token.getText());
    }

    @Override
    public String toString() {
        return left + " " + token.getText() + " " + right;
    }

    public boolean acceptLeftNode(SimpleNode lef) {
        if (!isValidPredicateOperand(lef)) {
            return false;
        }
        this.left = lef;
        return true;
    }

    public boolean acceptRightNode(SimpleNode right) {
        if (!isValidPredicateOperand(right)) {
            return false;
        }
        this.right = right;
        return true;
    }

    /**
     * Predicate operands for logical AND/OR include binary/logical expressions as well as boolean-zen shorthand
     * (standalone functions such as {@code ${header.active}} or {@code ${exchangeProperty.flag}}) that are evaluated
     * via {@link org.apache.camel.support.ExpressionToPredicateAdapter}.
     */
    private static boolean isValidPredicateOperand(SimpleNode node) {
        return node instanceof BinaryExpression
                || node instanceof LogicalExpression
                // a part of the predicate in parentheses (CAMEL-28468)
                || node instanceof GroupExpression
                || node instanceof SimpleFunctionStart
                // a negated function is a predicate too; ++ and -- are numeric (CAMEL-24984)
                || node instanceof UnaryExpression unary && unary.getOperator() == UnaryOperatorType.NOT;
    }

    public LogicalOperatorType getOperator() {
        return operator;
    }

    public SimpleNode getLeft() {
        return left;
    }

    public SimpleNode getRight() {
        return right;
    }

    @Override
    public Expression createExpression(CamelContext camelContext, String expression) {
        ObjectHelper.notNull(left, "left node", this);
        ObjectHelper.notNull(right, "right node", this);

        final Expression leftExp = left.createExpression(camelContext, expression);
        final Expression rightExp = right.createExpression(camelContext, expression);

        // build the predicate once, not for every message
        final Predicate leftPredicate = ExpressionToPredicateAdapter.toPredicate(leftExp);
        final Predicate rightPredicate = ExpressionToPredicateAdapter.toPredicate(rightExp);
        if (operator == LogicalOperatorType.AND) {
            return createExpression(PredicateBuilder.and(leftPredicate, rightPredicate));
        } else if (operator == LogicalOperatorType.OR) {
            return createExpression(PredicateBuilder.or(leftPredicate, rightPredicate));
        }

        throw new SimpleParserException("Unknown logical operator " + operator, token.getIndex());
    }

    private Expression createExpression(final Predicate predicate) {
        return new Expression() {
            @Override
            public <T> T evaluate(Exchange exchange, Class<T> type) {
                boolean answer = predicate.matches(exchange);
                return exchange.getContext().getTypeConverter().convertTo(type, answer);
            }

            @Override
            public String toString() {
                return left + " " + token.getText() + " " + right;
            }
        };
    }

}
