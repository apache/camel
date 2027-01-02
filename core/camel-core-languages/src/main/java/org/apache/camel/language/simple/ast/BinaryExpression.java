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
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.Predicate;
import org.apache.camel.language.simple.types.BinaryOperatorType;
import org.apache.camel.language.simple.types.SimpleIllegalSyntaxException;
import org.apache.camel.language.simple.types.SimpleParserException;
import org.apache.camel.language.simple.types.SimpleToken;
import org.apache.camel.language.simple.types.UnaryOperatorType;
import org.apache.camel.support.ObjectHelper;
import org.apache.camel.support.builder.ExpressionBuilder;
import org.apache.camel.support.builder.PredicateBuilder;
import org.apache.camel.support.builder.ValueBuilder;

/**
 * Represents a binary expression in the AST.
 */
public class BinaryExpression extends BaseSimpleNode {

    // this is special for the range operator where you define the range as from..to (where from and to are numbers)
    private static final Pattern RANGE_PATTERN = Pattern.compile("^(\\d+)(\\.\\.)(\\d+)$");

    private final BinaryOperatorType operator;
    private SimpleNode left;
    private SimpleNode right;

    public BinaryExpression(SimpleToken token) {
        super(token);
        operator = BinaryOperatorType.asOperator(token.getText());
    }

    @Override
    public String toString() {
        return left + " " + token.getText() + " " + right;
    }

    public boolean acceptLeftNode(SimpleNode lef) {
        if (lef instanceof UnaryExpression unary && unary.getOperator() == UnaryOperatorType.NOT) {
            // ! negates a function, not a comparison: !${body} == 'x' would read as neither of the two things it
            // could mean, so it is refused and the negated operator is offered instead (CAMEL-24984)
            throw new SimpleParserException(
                    "! cannot be compared: it negates a function, not a comparison"
                                            + (negatedOperator() != null
                                                    ? ": write ${...} " + negatedOperator() + " value"
                                                    : ": compare the other way round"),
                    getToken().getIndex());
        }
        this.left = lef;
        return true;
    }

    /** The operators that have one saying the opposite; the comparisons do not, and answer null. */
    private static final Set<String> NEGATED = Set.of(
            "==", "=~", "containsIgnoreCase", "contains", "endsWith", "equals", "equalsIgnoreCase", "in", "is", "range",
            "regex", "startsWith");

    /**
     * The operator that says the opposite of this one, or null when it has none: {@code >} and the other comparisons
     * are negated by using the opposite comparison, not by putting a ! in front of them.
     */
    private String negatedOperator() {
        String text = operator.toString();
        if (!NEGATED.contains(text)) {
            return null;
        }
        return "==".equals(text) ? "!=" : "!" + text;
    }

    public boolean acceptRightNode(SimpleNode right) {
        this.right = right;
        return true;
    }

    public BinaryOperatorType getOperator() {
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
        org.apache.camel.util.ObjectHelper.notNull(left, "left node", this);
        org.apache.camel.util.ObjectHelper.notNull(right, "right node", this);

        final Expression leftExp = left.createExpression(camelContext, expression);
        final Expression rightExp = right.createExpression(camelContext, expression);

        if (operator == BinaryOperatorType.EQ) {
            return createExpression(camelContext, leftExp, rightExp, PredicateBuilder.isEqualTo(leftExp, rightExp));
        } else if (operator == BinaryOperatorType.EQ_IGNORE) {
            return createExpression(camelContext, leftExp, rightExp, PredicateBuilder.isEqualToIgnoreCase(leftExp, rightExp));
        } else if (operator == BinaryOperatorType.GT) {
            return createExpression(camelContext, leftExp, rightExp, PredicateBuilder.isGreaterThan(leftExp, rightExp));
        } else if (operator == BinaryOperatorType.GTE) {
            return createExpression(camelContext, leftExp, rightExp,
                    PredicateBuilder.isGreaterThanOrEqualTo(leftExp, rightExp));
        } else if (operator == BinaryOperatorType.LT) {
            return createExpression(camelContext, leftExp, rightExp, PredicateBuilder.isLessThan(leftExp, rightExp));
        } else if (operator == BinaryOperatorType.LTE) {
            return createExpression(camelContext, leftExp, rightExp, PredicateBuilder.isLessThanOrEqualTo(leftExp, rightExp));
        } else if (operator == BinaryOperatorType.NOT_EQ) {
            return createExpression(camelContext, leftExp, rightExp, PredicateBuilder.isNotEqualTo(leftExp, rightExp));
        } else if (operator == BinaryOperatorType.NOT_EQ_IGNORE) {
            return createExpression(camelContext, leftExp, rightExp,
                    PredicateBuilder.not(PredicateBuilder.isEqualToIgnoreCase(leftExp, rightExp)));
        } else if (operator == BinaryOperatorType.CONTAINS) {
            return createExpression(camelContext, leftExp, rightExp, PredicateBuilder.contains(leftExp, rightExp));
        } else if (operator == BinaryOperatorType.NOT_CONTAINS) {
            return createExpression(camelContext, leftExp, rightExp,
                    PredicateBuilder.not(PredicateBuilder.contains(leftExp, rightExp)));
        } else if (operator == BinaryOperatorType.CONTAINS_IGNORECASE) {
            return createExpression(camelContext, leftExp, rightExp, PredicateBuilder.containsIgnoreCase(leftExp, rightExp));
        } else if (operator == BinaryOperatorType.NOT_CONTAINS_IGNORECASE) {
            return createExpression(camelContext, leftExp, rightExp,
                    PredicateBuilder.not(PredicateBuilder.containsIgnoreCase(leftExp, rightExp)));
        } else if (operator == BinaryOperatorType.IS && right instanceof NullExpression) {
            // is null, as Python and SQL write it (CAMEL-28474)
            return createExpression(camelContext, leftExp, rightExp, PredicateBuilder.isNull(leftExp));
        } else if (operator == BinaryOperatorType.NOT_IS && right instanceof NullExpression) {
            return createExpression(camelContext, leftExp, rightExp, PredicateBuilder.isNotNull(leftExp));
        } else if (operator == BinaryOperatorType.IS || operator == BinaryOperatorType.NOT_IS) {
            return createIsExpression(camelContext, expression, leftExp, rightExp);
        } else if (operator == BinaryOperatorType.REGEX_FIND || operator == BinaryOperatorType.NOT_REGEX_FIND) {
            return createRegexFindExpression(camelContext, leftExp, rightExp);
        } else if (operator == BinaryOperatorType.REGEX || operator == BinaryOperatorType.NOT_REGEX) {
            return createRegexExpression(camelContext, leftExp, rightExp);
        } else if (operator == BinaryOperatorType.IN || operator == BinaryOperatorType.NOT_IN) {
            return createInExpression(camelContext, leftExp, rightExp);
        } else if (operator == BinaryOperatorType.RANGE || operator == BinaryOperatorType.NOT_RANGE) {
            return createRangeExpression(camelContext, expression, leftExp, rightExp);
        } else if (operator == BinaryOperatorType.STARTS_WITH) {
            return createExpression(camelContext, leftExp, rightExp, PredicateBuilder.startsWith(leftExp, rightExp));
        } else if (operator == BinaryOperatorType.NOT_STARTS_WITH) {
            return createExpression(camelContext, leftExp, rightExp,
                    PredicateBuilder.not(PredicateBuilder.startsWith(leftExp, rightExp)));
        } else if (operator == BinaryOperatorType.ENDS_WITH) {
            return createExpression(camelContext, leftExp, rightExp, PredicateBuilder.endsWith(leftExp, rightExp));
        } else if (operator == BinaryOperatorType.NOT_ENDS_WITH) {
            return createExpression(camelContext, leftExp, rightExp,
                    PredicateBuilder.not(PredicateBuilder.endsWith(leftExp, rightExp)));
        } else if (operator == BinaryOperatorType.EQUALS) {
            return createExpression(camelContext, leftExp, rightExp, PredicateBuilder.equalsString(leftExp, rightExp));
        } else if (operator == BinaryOperatorType.NOT_EQUALS) {
            return createExpression(camelContext, leftExp, rightExp,
                    PredicateBuilder.not(PredicateBuilder.equalsString(leftExp, rightExp)));
        }

        throw new SimpleParserException("Unknown binary operator " + operator, token.getIndex());
    }

    private Expression createIsExpression(
            final CamelContext camelContext, final String expression, final Expression leftExp, final Expression rightExp) {
        return new Expression() {
            // the java.util types found by their short name, as the lookup of the short name itself fails each time and
            // that is expensive. Names that are not found are not kept, as the right side can come from the message
            private final Map<String, Class<?>> javaUtilTypes = new ConcurrentHashMap<>();

            @Override
            public <T> T evaluate(Exchange exchange, Class<T> type) {

                String name = rightExp.evaluate(exchange, String.class);
                if (name == null || "null".equals(name)) {
                    throwMissingClass();
                }
                Class<?> rightType = javaUtilTypes.get(name);
                if (rightType == null) {
                    rightType = camelContext.getClassResolver().resolveClass(name);
                    if (rightType == null && name.indexOf('.') == -1) {
                        // the short name of a java.util type, such as List or Map (CAMEL-28713)
                        String javaUtilName = "java.util." + name;
                        rightType = camelContext.getClassResolver().resolveClass(javaUtilName);
                        // the class resolver ignores characters that are not valid in a class name, so only keep the
                        // exact name, otherwise List! and List!! would be kept as well
                        if (rightType != null && javaUtilName.equals(rightType.getTypeName())) {
                            javaUtilTypes.put(name, rightType);
                        }
                    }
                }
                if (rightType == null) {
                    throwClassNotFound(name);
                }

                Predicate predicate = PredicateBuilder.isInstanceOf(leftExp, rightType);
                if (operator == BinaryOperatorType.NOT_IS) {
                    predicate = PredicateBuilder.not(predicate);
                }
                boolean answer = predicate.matches(exchange);

                return camelContext.getTypeConverter().convertTo(type, answer);
            }

            private void throwClassNotFound(String name) {
                String hint = name.indexOf('.') == -1 ? " (use the fully qualified class name, e.g. java.lang.Number)" : "";
                throw new SimpleIllegalSyntaxException(
                        expression, right.getToken().getIndex(),
                        operator + " operator cannot find class with name: " + name + hint);
            }

            private void throwMissingClass() {
                throw new SimpleIllegalSyntaxException(
                        expression, right.getToken().getIndex(),
                        operator + " operator cannot accept null. A class type must be provided.");
            }

            @Override
            public String toString() {
                return left + " " + token.getText() + " " + right;
            }
        };
    }

    private Expression createRegexExpression(
            final CamelContext camelContext, final Expression leftExp, final Expression rightExp) {
        // a quoted literal is compiled once, here, so a bad one fails when the predicate is created (CAMEL-28474)
        final Pattern literal = compileLiteralPattern();
        if (literal != null) {
            Predicate predicate = PredicateBuilder.regex(leftExp, literal);
            if (operator == BinaryOperatorType.NOT_REGEX) {
                predicate = PredicateBuilder.not(predicate);
            }
            return createExpression(camelContext, leftExp, rightExp, predicate);
        }
        return new Expression() {
            @Override
            public <T> T evaluate(Exchange exchange, Class<T> type) {
                // reg ex should use String pattern, so we evaluate the right hand side as a String
                String pattern = rightExp.evaluate(exchange, String.class);
                // no pattern (such as a missing header) matches nothing
                Predicate predicate = pattern != null
                        ? PredicateBuilder.regex(leftExp, pattern) : PredicateBuilder.constant(false);
                if (operator == BinaryOperatorType.NOT_REGEX) {
                    predicate = PredicateBuilder.not(predicate);
                }
                boolean answer = predicate.matches(exchange);
                return camelContext.getTypeConverter().convertTo(type, answer);
            }

            @Override
            public String toString() {
                return left + " " + token.getText() + " " + right;
            }
        };
    }

    /**
     * =~ is true when the regex matches a part of the value, as in Groovy, Perl, Ruby and Bash, where regex (and ==~)
     * must match the whole value (CAMEL-28474).
     */
    private Expression createRegexFindExpression(
            final CamelContext camelContext, final Expression leftExp, final Expression rightExp) {
        // a quoted literal is compiled once, here, so a bad one fails when the predicate is created
        final Pattern literal = compileLiteralPattern();
        return new Expression() {
            @Override
            public <T> T evaluate(Exchange exchange, Class<T> type) {
                Pattern pattern = literal;
                if (pattern == null) {
                    String text = rightExp.evaluate(exchange, String.class);
                    pattern = text != null ? Pattern.compile(text) : null;
                }
                String value = leftExp.evaluate(exchange, String.class);
                // no pattern (such as a missing header), or no value, matches nothing
                boolean answer = pattern != null && value != null && pattern.matcher(value).find();
                if (operator == BinaryOperatorType.NOT_REGEX_FIND) {
                    answer = !answer;
                }
                return camelContext.getTypeConverter().convertTo(type, answer);
            }

            @Override
            public String toString() {
                return left + " " + token.getText() + " " + right;
            }
        };
    }

    /**
     * The regex of the right hand side when it is a quoted literal, compiled; null when it is a function, which is
     * evaluated for each message.
     */
    private Pattern compileLiteralPattern() {
        String text = literalText(right);
        if (text == null) {
            return null;
        }
        try {
            return Pattern.compile(text);
        } catch (PatternSyntaxException e) {
            String message = token.getText() + " needs a valid regular expression on the right hand side: "
                             + e.getDescription() + " near index " + e.getIndex() + " of " + text;
            if (text.contains("${")) {
                // the literal of a regex is text as written, so a function in it is not evaluated
                message += ". The regular expression is the quoted text as written, where ${...} is not a function:"
                           + " write a function on its own, such as " + token.getText() + " ${header.pattern}";
            }
            throw new SimpleParserException(message, right.getToken().getIndex());
        }
    }

    /** The text of a quoted literal that holds no function, or null. */
    private static String literalText(SimpleNode node) {
        CompositeNodes block;
        if (node instanceof SingleQuoteStart single) {
            block = single.getBlock();
        } else if (node instanceof DoubleQuoteStart dubble) {
            block = dubble.getBlock();
        } else {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (SimpleNode child : block.getChildren()) {
            if (!(child instanceof LiteralNode literal)) {
                return null;
            }
            sb.append(literal.getText());
        }
        return sb.toString();
    }

    private Expression createInExpression(
            final CamelContext camelContext, final Expression leftExp, final Expression rightExp) {
        return new Expression() {
            @Override
            public <T> T evaluate(Exchange exchange, Class<T> type) {
                // okay the in operator is a bit more complex as we need to build a list of values
                // from the right hand side expression.
                // each element on the right hand side must be separated by comma (default for create iterator)
                Object rightValue = rightExp.evaluate(exchange, Object.class);
                Iterator<?> it = ObjectHelper.createIterator(rightValue);
                List<Object> values = new ArrayList<>();
                while (it.hasNext()) {
                    Object value = it.next();
                    // 'DK, SE' is DK and SE: the space after a comma is not part of the value, any other space is, so
                    // ' SE ' is the value ' SE ' as before (CAMEL-28474)
                    if (rightValue instanceof String && value instanceof String text && !values.isEmpty()) {
                        value = text.stripLeading();
                    }
                    values.add(value);
                }
                // then reuse value builder to create the in predicate with the list of values
                ValueBuilder vb = new ValueBuilder(leftExp);
                Predicate predicate = vb.in(values.toArray());
                if (operator == BinaryOperatorType.NOT_IN) {
                    predicate = PredicateBuilder.not(predicate);
                }
                boolean answer = predicate.matches(exchange);
                return camelContext.getTypeConverter().convertTo(type, answer);
            }

            @Override
            public String toString() {
                return left + " " + token.getText() + " " + right;
            }
        };
    }

    private Expression createRangeExpression(
            final CamelContext camelContext, final String expression, final Expression leftExp, final Expression rightExp) {
        return new Expression() {
            @Override
            public <T> T evaluate(Exchange exchange, Class<T> type) {
                Predicate predicate;

                String range = rightExp.evaluate(exchange, String.class);
                Matcher matcher = range != null ? RANGE_PATTERN.matcher(range) : null;
                if (range == null) {
                    // no range (such as a missing header) contains nothing
                    predicate = PredicateBuilder.constant(false);
                } else if (matcher.matches()) {
                    // wrap as constant expression for the from and to values
                    Expression from = ExpressionBuilder.constantExpression(matcher.group(1));
                    Expression to = ExpressionBuilder.constantExpression(matcher.group(3));

                    // build a compound predicate for the range
                    predicate = PredicateBuilder.isGreaterThanOrEqualTo(leftExp, from);
                    predicate = PredicateBuilder.and(predicate, PredicateBuilder.isLessThanOrEqualTo(leftExp, to));
                } else {
                    throw new SimpleIllegalSyntaxException(
                            expression, right.getToken().getIndex(),
                            operator + " operator is not valid. Valid syntax:'from..to' (where from and to are numbers).");
                }
                if (operator == BinaryOperatorType.NOT_RANGE) {
                    predicate = PredicateBuilder.not(predicate);
                }

                boolean answer = predicate.matches(exchange);
                return camelContext.getTypeConverter().convertTo(type, answer);
            }

            @Override
            public String toString() {
                return left + " " + token.getText() + " " + right;
            }
        };
    }

    private Expression createExpression(
            final CamelContext camelContext, final Expression left, final Expression right, final Predicate predicate) {
        return new Expression() {
            @Override
            public <T> T evaluate(Exchange exchange, Class<T> type) {
                boolean answer = predicate.matches(exchange);
                return camelContext.getTypeConverter().convertTo(type, answer);
            }

            @Override
            public String toString() {
                return left + " " + token.getText() + " " + right;
            }
        };
    }
}
