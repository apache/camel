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
import java.util.function.BiFunction;

import org.apache.camel.language.simple.ast.BinaryExpression;
import org.apache.camel.language.simple.ast.ChainExpression;
import org.apache.camel.language.simple.ast.GroupExpression;
import org.apache.camel.language.simple.ast.LogicalExpression;
import org.apache.camel.language.simple.ast.OtherExpression;
import org.apache.camel.language.simple.ast.SimpleNode;
import org.apache.camel.language.simple.ast.TernaryExpression;
import org.apache.camel.language.simple.ast.UnaryExpression;
import org.apache.camel.language.simple.types.LogicalOperatorType;
import org.apache.camel.language.simple.types.SimpleParserException;
import org.apache.camel.language.simple.types.UnaryOperatorType;

/**
 * Experimental precedence-climbing (Pratt) parser over the flat list of nodes of the Simple language, used by the
 * parsers that are selected with the CamelSimpleParser option. It links the operator nodes with their operands in one
 * pass, driven by the {@link BindingPower} table.
 * <p>
 * It builds the same tree, and reports the same errors, as the passes of the classic parser, which fold the whole list
 * once per precedence level. Two rules follow from that:
 * <ul>
 * <li>An operator is only an operator when no tighter operator follows it directly. Otherwise, the tighter one takes it
 * as its left hand side, as in {@code a == ~> b}.</li>
 * <li>When there are several errors, the one of the tightest level wins, and then the leftmost. So an error is only
 * thrown when the whole list has been parsed. The errors of a group are thrown at once, as a group is the tightest
 * level.</li>
 * </ul>
 */
final class PrattFolder {

    /**
     * How tightly an operator binds its operands: a later constant binds tighter. All binary operators associate to the
     * left.
     */
    private enum BindingPower {
        /** Not an infix or postfix operator: an operand, or the prefix operator NOT. */
        NONE,
        /** {@code ||} */
        OR,
        /** {@code &&} */
        AND,
        /** {@code ?:} */
        ELVIS,
        /** {@code ? :} */
        TERNARY,
        /** Comparisons such as {@code ==} and {@code contains} */
        BINARY,
        /** {@code ++} and {@code --} in the value of a statement of an init block, where a chain binds tighter */
        STATEMENT_UNARY,
        /** {@code ~>} and {@code ?~>} */
        CHAIN,
        /** {@code ++} and {@code --}, and the prefix {@code !} */
        UNARY
        // a group ( ... ) binds tightest of all: it is one operand, which is parsed on its own when it is read
    }

    private final List<SimpleNode> input;
    private final BiFunction<SimpleNode, GroupExpression, SimpleNode> groups;
    // the power of ++ and --
    private final BindingPower postfix;
    private int position;
    private SimpleParserException error;
    private BindingPower errorPower;

    private PrattFolder(List<SimpleNode> input, BiFunction<SimpleNode, GroupExpression, SimpleNode> groups,
                        BindingPower postfix) {
        this.input = input;
        this.groups = groups;
        this.postfix = postfix;
    }

    /**
     * Folds the flat list of nodes, in place, into the trees it holds.
     *
     * @param nodes  the nodes, with the blocks already prepared
     * @param groups turns a group into its operand, given the node in front of it (null at the start)
     */
    static void fold(List<SimpleNode> nodes, BiFunction<SimpleNode, GroupExpression, SimpleNode> groups) {
        new PrattFolder(nodes, groups, BindingPower.UNARY).fold();
    }

    /**
     * As {@link #fold(List, BiFunction)}, for the nodes of the value of a statement in an init block, where {@code ++}
     * and {@code --} bind looser than a chain. There are no groups there.
     */
    static void foldStatementValue(List<SimpleNode> nodes) {
        new PrattFolder(nodes, (previous, group) -> group, BindingPower.STATEMENT_UNARY).fold();
    }

    private void fold() {
        List<SimpleNode> answer = new ArrayList<>();
        while (position < input.size()) {
            // operands without an operator between them stay side by side
            answer.add(parse(BindingPower.NONE));
        }
        if (error != null) {
            throw error;
        }
        input.clear();
        input.addAll(answer);
    }

    /**
     * Parses one operand together with all the operators that bind tighter than the given power.
     */
    private SimpleNode parse(BindingPower min) {
        SimpleNode left = prefix();
        while (position < input.size()) {
            BindingPower power = operatorAt(position);
            if (power.compareTo(min) <= 0) {
                break;
            }
            left = infix(left, power);
        }
        return left;
    }

    private SimpleNode prefix() {
        int start = position;
        // the start of the list is the only place where an operator can be without a left hand side
        BindingPower leading = start == 0 ? operatorAt(0) : BindingPower.NONE;
        SimpleNode node = take();
        if (isNot(node)) {
            // NOT takes the node that follows it, whatever it is
            if (position < input.size()) {
                ((UnaryExpression) node).acceptRight(take());
            } else {
                fail(BindingPower.UNARY, "Unary operator ! has no token to negate on its right hand side", node);
            }
        } else if (leading == BindingPower.TERNARY) {
            fail(leading, "Ternary operator ? has no condition", node);
        } else if (leading != BindingPower.NONE) {
            fail(leading, name(node) + " has no left hand side token", node);
        }
        return node;
    }

    private SimpleNode infix(SimpleNode left, BindingPower power) {
        SimpleNode operator = take();
        return switch (power) {
            case UNARY, STATEMENT_UNARY -> {
                ((UnaryExpression) operator).acceptLeft(left);
                yield operator;
            }
            case TERNARY -> ternary(left, (TernaryExpression) operator);
            default -> binary(left, operator, power);
        };
    }

    private SimpleNode binary(SimpleNode left, SimpleNode operator, BindingPower power) {
        // a chain after a chain appends to it, and then its own operator is not used
        ChainExpression chain = power == BindingPower.CHAIN && left instanceof ChainExpression c ? c : null;
        SimpleNode right = position < input.size() ? parse(power) : null;

        if (chain == null) {
            try {
                if (!acceptLeft(operator, left)) {
                    fail(power, name(operator) + " does not support left hand side token " + left.getToken(), operator);
                }
            } catch (SimpleParserException e) {
                fail(power, e);
            }
        }
        if (right == null) {
            fail(power, name(operator) + " has no right hand side token", operator);
            return operator;
        }
        if (chain != null) {
            chain.acceptRightNode(right);
            return chain;
        }
        if (!acceptRight(operator, right)) {
            fail(power, name(operator) + " does not support right hand side token " + right.getToken(), operator);
        }
        return operator;
    }

    private SimpleNode ternary(SimpleNode condition, TernaryExpression ternary) {
        if (position >= input.size()) {
            return ternaryFail(condition, "Ternary operator ? has no true value", ternary);
        }
        SimpleNode trueValue = parse(BindingPower.TERNARY);
        if (position >= input.size()) {
            return ternaryFail(condition, "Ternary operator ? has no : operator", ternary);
        }
        SimpleNode colon = parse(BindingPower.TERNARY);
        if (!(colon instanceof TernaryExpression) || !":".equals(colon.getToken().getText())) {
            return ternaryFail(condition, "Ternary operator ? must be followed by :", ternary);
        }
        if (position >= input.size()) {
            return ternaryFail(condition, "Ternary operator : has no false value", ternary);
        }
        SimpleNode falseValue = parse(BindingPower.TERNARY);

        // these accept any node
        ternary.acceptCondition(condition);
        ternary.acceptTrueValue(trueValue);
        ternary.acceptFalseValue(falseValue);
        return ternary;
    }

    private SimpleNode ternaryFail(SimpleNode condition, String message, SimpleNode ternary) {
        fail(BindingPower.TERNARY, message, ternary);
        return condition;
    }

    private SimpleNode take() {
        SimpleNode node = input.get(position);
        if (node instanceof GroupExpression group) {
            node = groups.apply(position > 0 ? input.get(position - 1) : null, group);
        }
        position++;
        return node;
    }

    /**
     * The binding power of the node at the index as an infix or postfix operator, or NONE when it is an operand: either
     * because of what it is, or because a tighter operator follows it and takes it as its left hand side.
     */
    private BindingPower operatorAt(int index) {
        BindingPower power = bindingPower(input.get(index));
        if (power != BindingPower.NONE && index + 1 < input.size() && operatorAt(index + 1).compareTo(power) > 0) {
            return BindingPower.NONE;
        }
        return power;
    }

    private BindingPower bindingPower(SimpleNode node) {
        if (node instanceof UnaryExpression) {
            return isNot(node) ? BindingPower.NONE : postfix;
        } else if (node instanceof ChainExpression) {
            return BindingPower.CHAIN;
        } else if (node instanceof BinaryExpression) {
            return BindingPower.BINARY;
        } else if (node instanceof TernaryExpression) {
            // the : is not an operator on its own, the ? reads it
            return "?".equals(node.getToken().getText()) ? BindingPower.TERNARY : BindingPower.NONE;
        } else if (node instanceof OtherExpression) {
            return BindingPower.ELVIS;
        } else if (node instanceof LogicalExpression logical) {
            return logical.getOperator() == LogicalOperatorType.AND ? BindingPower.AND : BindingPower.OR;
        }
        return BindingPower.NONE;
    }

    private static boolean isNot(SimpleNode node) {
        return node instanceof UnaryExpression unary && unary.getOperator() == UnaryOperatorType.NOT;
    }

    private static boolean acceptLeft(SimpleNode operator, SimpleNode left) {
        if (operator instanceof ChainExpression chain) {
            return chain.acceptLeftNode(left);
        } else if (operator instanceof BinaryExpression binary) {
            return binary.acceptLeftNode(left);
        } else if (operator instanceof OtherExpression other) {
            return other.acceptLeftNode(left);
        }
        return ((LogicalExpression) operator).acceptLeftNode(left);
    }

    private static boolean acceptRight(SimpleNode operator, SimpleNode right) {
        if (operator instanceof ChainExpression chain) {
            return chain.acceptRightNode(right);
        } else if (operator instanceof BinaryExpression binary) {
            return binary.acceptRightNode(right);
        } else if (operator instanceof OtherExpression other) {
            return other.acceptRightNode(right);
        }
        return ((LogicalExpression) operator).acceptRightNode(right);
    }

    /** How an error message names the operator. */
    private static String name(SimpleNode operator) {
        if (operator instanceof UnaryExpression unary) {
            return "Unary operator " + unary.getOperator();
        } else if (operator instanceof ChainExpression chain) {
            return "Chain operator " + chain.getOperator();
        } else if (operator instanceof BinaryExpression binary) {
            return "Binary operator " + binary.getOperator();
        } else if (operator instanceof OtherExpression other) {
            return "Other operator " + other.getOperator();
        }
        return "Logical operator " + ((LogicalExpression) operator).getOperator();
    }

    private void fail(BindingPower power, String message, SimpleNode node) {
        fail(power, new SimpleParserException(message, node.getToken().getIndex()));
    }

    private void fail(BindingPower power, SimpleParserException cause) {
        // the tightest level wins, and then the first one
        if (error == null || power.compareTo(errorPower) > 0) {
            error = cause;
            errorPower = power;
        }
    }
}
