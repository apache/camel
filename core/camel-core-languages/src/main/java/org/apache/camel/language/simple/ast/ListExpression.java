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

import java.util.ArrayList;
import java.util.List;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.support.ExpressionAdapter;

/**
 * The values of {@code in} and {@code !in} written as a list in parentheses, as Python and SQL write them:
 * {@code ${header.country} in ('DK', 'SE')} (CAMEL-28474).
 */
public class ListExpression extends BaseSimpleNode {

    private final List<SimpleNode> values = new ArrayList<>();
    private final List<String> texts = new ArrayList<>();

    public ListExpression(GroupExpression group) {
        super(group.getToken());
        for (SimpleNode node : group.getNodes()) {
            if (node instanceof LiteralNode literal) {
                // the commas, and the numbers between them, which the parser keeps as text: 1,2,3
                addTexts(literal.getText());
            } else if (node instanceof NumericExpression numeric) {
                // a list of one number: as text too, so it compares as the numbers of a longer list do, and
                // (2.0000000000000001) is not read as the double 2.0
                addTexts(numeric.getText());
            } else {
                values.add(node);
            }
        }
    }

    private void addTexts(String text) {
        for (String part : text.split(",")) {
            if (!part.isBlank()) {
                texts.add(part.trim());
            }
        }
    }

    @Override
    public Expression createExpression(CamelContext camelContext, String expression) {
        final List<Expression> expressions = new ArrayList<>();
        for (SimpleNode node : values) {
            Expression exp = node.createExpression(camelContext, expression);
            if (exp != null) {
                expressions.add(exp);
            }
        }
        return new ExpressionAdapter() {
            @Override
            public void init(CamelContext context) {
                expressions.forEach(e -> e.init(context));
            }

            @Override
            public Object evaluate(Exchange exchange) {
                List<Object> answer = new ArrayList<>(texts);
                for (Expression exp : expressions) {
                    answer.add(exp.evaluate(exchange, Object.class));
                }
                return answer;
            }

            @Override
            public String toString() {
                return ListExpression.this.toString();
            }
        };
    }

    @Override
    public String toString() {
        List<Object> all = new ArrayList<>(texts);
        all.addAll(values);
        return all.toString().replace('[', '(').replace(']', ')');
    }
}
