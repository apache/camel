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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import org.apache.camel.Expression;
import org.apache.camel.language.simple.ast.BinaryExpression;
import org.apache.camel.language.simple.ast.Block;
import org.apache.camel.language.simple.ast.BlockEnd;
import org.apache.camel.language.simple.ast.BlockStart;
import org.apache.camel.language.simple.ast.BooleanExpression;
import org.apache.camel.language.simple.ast.ChainExpression;
import org.apache.camel.language.simple.ast.DoubleQuoteEnd;
import org.apache.camel.language.simple.ast.DoubleQuoteStart;
import org.apache.camel.language.simple.ast.GroupEnd;
import org.apache.camel.language.simple.ast.GroupExpression;
import org.apache.camel.language.simple.ast.InitBlockExpression;
import org.apache.camel.language.simple.ast.LiteralExpression;
import org.apache.camel.language.simple.ast.LogicalExpression;
import org.apache.camel.language.simple.ast.NullExpression;
import org.apache.camel.language.simple.ast.NumericExpression;
import org.apache.camel.language.simple.ast.OtherExpression;
import org.apache.camel.language.simple.ast.SimpleFunctionEnd;
import org.apache.camel.language.simple.ast.SimpleFunctionStart;
import org.apache.camel.language.simple.ast.SimpleNode;
import org.apache.camel.language.simple.ast.SingleQuoteEnd;
import org.apache.camel.language.simple.ast.SingleQuoteStart;
import org.apache.camel.language.simple.ast.TernaryExpression;
import org.apache.camel.language.simple.ast.UnaryExpression;
import org.apache.camel.language.simple.types.SimpleParserException;
import org.apache.camel.language.simple.types.SimpleToken;
import org.apache.camel.language.simple.types.SimpleTokenType;
import org.apache.camel.language.simple.types.TokenType;

/**
 * Makes the nodes from the tokens of the {@link PrattLexer}, one token at a time: it drops the whitespace that has no
 * meaning, joins the tokens that are plain text into one literal, and puts the nodes of a function, a quoted text or a
 * group into the node that starts it.
 * <p>
 * An error found here does not stop the lexer, as a grammar error further on in the text wins over it. It is thrown by
 * {@link #finish()}: first an error in making a node, then a function, quote or group without an end, then a node that
 * is in a block which cannot hold it.
 */
final class PrattNodeBuilder {

    private final boolean predicate;
    private final boolean skipFileFunctions;
    private final Map<String, Expression> cacheExpression;

    // the nodes at the top level, and the blocks that are open
    private final List<SimpleNode> nodes = new ArrayList<>();
    private final Deque<Block> blocks = new ArrayDeque<>();
    // the node that was made last, at whatever level
    private SimpleNode last;
    // the literal text that is being joined
    private LiteralExpression literal;

    private RuntimeException nodeError;
    private SimpleParserException blockError;

    // state of the whitespace rules
    private boolean whitespaceSingle;
    private boolean whitespaceDouble;
    private int whitespaceFunctions;
    private String heldWhitespace;
    private int heldIndex;
    private boolean dropWhitespace;

    // what is open, when making the nodes
    private int functions;
    private int groups;
    private final Deque<String> groupOpenings = new ArrayDeque<>();
    private boolean single;
    private boolean dubble;
    private SimpleNode lastSingle;
    private SimpleNode lastDouble;
    private SimpleNode lastFunction;
    private SimpleNode lastGroup;

    PrattNodeBuilder(boolean predicate, boolean skipFileFunctions, Map<String, Expression> cacheExpression) {
        this.predicate = predicate;
        this.skipFileFunctions = skipFileFunctions;
        this.cacheExpression = cacheExpression;
    }

    void token(TokenType type, String text, int index) {
        if (predicate) {
            predicateToken(type, text, index);
        } else {
            templateToken(type, text, index);
        }
    }

    /** In a predicate whitespace means something only in a quoted text or a function. */
    private void predicateToken(TokenType type, String text, int index) {
        if (type == TokenType.singleQuote && !whitespaceDouble) {
            whitespaceSingle = !whitespaceSingle;
        } else if (type == TokenType.doubleQuote && !whitespaceSingle) {
            whitespaceDouble = !whitespaceDouble;
        } else if (!whitespaceSingle && !whitespaceDouble) {
            if (type == TokenType.functionStart) {
                whitespaceFunctions++;
            } else if (type == TokenType.functionEnd) {
                if (whitespaceFunctions > 0) {
                    whitespaceFunctions--;
                }
            } else if (type == TokenType.whiteSpace && whitespaceFunctions == 0) {
                return;
            }
        }
        add(type, text, index);
    }

    /**
     * In an expression whitespace is text, except the one character on each side of a chain operator, and of an elvis
     * operator that is not in a function. In an init block the same goes for := and ~:=, and the one character in front
     * of a name is dropped too. So a whitespace is held back until the token after it is known.
     */
    private void templateToken(TokenType type, String text, int index) {
        if (type == TokenType.whiteSpace) {
            if (dropWhitespace) {
                dropWhitespace = false;
            } else {
                addHeldWhitespace();
                heldWhitespace = text;
                heldIndex = index;
            }
            return;
        }
        if (type == TokenType.functionStart) {
            whitespaceFunctions++;
        } else if (type == TokenType.functionEnd && whitespaceFunctions > 0) {
            whitespaceFunctions--;
        }
        dropWhitespace = type == TokenType.chainOperator || type == TokenType.initOperator
                || type == TokenType.otherOperator && whitespaceFunctions == 0;
        if (dropWhitespace || type == TokenType.initVariable) {
            heldWhitespace = null;
        } else {
            addHeldWhitespace();
        }
        add(type, text, index);
    }

    private void addHeldWhitespace() {
        if (heldWhitespace != null) {
            add(TokenType.whiteSpace, heldWhitespace, heldIndex);
            heldWhitespace = null;
        }
    }

    private void add(TokenType type, String text, int index) {
        if (nodeError != null) {
            return;
        }
        try {
            if (type == TokenType.initVariable) {
                // the name of a variable or function starts a literal of its own
                addLiteral();
            }
            SimpleNode node = predicate ? predicateNode(type, text, index) : templateNode(type, text, index);
            if (node != null) {
                addLiteral();
                addNode(node);
            } else {
                // plain text, which is joined into one literal with the token of its first part
                if (literal == null) {
                    literal = new LiteralExpression(simpleToken(type, text, index));
                }
                literal.addText(text);
            }
        } catch (RuntimeException e) {
            nodeError = e;
        }
    }

    private static SimpleToken simpleToken(TokenType type, String text, int index) {
        return new SimpleToken(new SimpleTokenType(type, text), index);
    }

    private SimpleNode templateNode(TokenType type, String text, int index) {
        return switch (type) {
            case functionStart -> startFunction(type, text, index);
            case functionEnd -> endFunction(type, text, index);
            // only directly after the end of a function, otherwise it is text
            case unaryOperator -> last instanceof SimpleFunctionEnd
                    ? new UnaryExpression(simpleToken(type, text, index)) : null;
            case chainOperator -> new ChainExpression(simpleToken(type, text, index));
            // in a function the elvis operator is part of its text
            case otherOperator -> functions > 0 ? null : new OtherExpression(simpleToken(type, text, index));
            case initOperator -> new InitBlockExpression(simpleToken(type, text, index));
            default -> null;
        };
    }

    private SimpleNode predicateNode(TokenType type, String text, int index) {
        if (type == TokenType.functionStart) {
            return startFunction(type, text, index);
        } else if (type == TokenType.functionEnd && functions > 0) {
            return endFunction(type, text, index);
        }
        if (functions > 0) {
            // all is text in a function
            return null;
        }
        if (type == TokenType.singleQuote) {
            single = !single;
            SimpleToken token = simpleToken(type, text, index);
            return single ? new SingleQuoteStart(token) : new SingleQuoteEnd(token);
        } else if (type == TokenType.doubleQuote) {
            dubble = !dubble;
            SimpleToken token = simpleToken(type, text, index);
            return dubble ? new DoubleQuoteStart(token) : new DoubleQuoteEnd(token);
        }
        if (single || dubble) {
            return null;
        }
        return switch (type) {
            case unaryOperator -> new UnaryExpression(simpleToken(type, text, index));
            case binaryOperator -> new BinaryExpression(simpleToken(type, text, index));
            case ternaryOperator -> new TernaryExpression(simpleToken(type, text, index));
            case otherOperator -> new OtherExpression(simpleToken(type, text, index));
            case chainOperator -> new ChainExpression(simpleToken(type, text, index));
            case logicalOperator -> new LogicalExpression(simpleToken(type, text, index));
            case nullValue -> new NullExpression(simpleToken(type, text, index));
            case booleanValue -> new BooleanExpression(simpleToken(type, text, index));
            case groupStart -> startGroup(type, text, index);
            case groupEnd -> endGroup(type, text, index);
            default -> null;
        };
    }

    private SimpleNode startFunction(TokenType type, String text, int index) {
        functions++;
        return new SimpleFunctionStart(simpleToken(type, text, index), cacheExpression, skipFileFunctions);
    }

    /** A } without a function to end is text. */
    private SimpleNode endFunction(TokenType type, String text, int index) {
        if (functions == 0) {
            return null;
        }
        functions--;
        return new SimpleFunctionEnd(simpleToken(type, text, index));
    }

    private SimpleNode startGroup(TokenType type, String text, int index) {
        groups++;
        groupOpenings.push(text);
        return new GroupExpression(simpleToken(type, text, index));
    }

    private SimpleNode endGroup(TokenType type, String text, int index) {
        if (groups == 0) {
            throw new SimpleParserException(text + " has no " + ("]".equals(text) ? "[" : "(") + " to close", index);
        }
        groups--;
        String open = groupOpenings.pop();
        String close = "[".equals(open) ? "]" : ")";
        if (!close.equals(text)) {
            throw new SimpleParserException(open + " is closed by " + text + ": ( is closed by ) and [ by ]", index);
        }
        return new GroupEnd(simpleToken(type, text, index));
    }

    private void addLiteral() {
        if (literal == null) {
            return;
        }
        SimpleNode node = literal;
        // in a predicate, text that is a number and not directly after an opening quote is a number
        if (predicate && !(last instanceof SingleQuoteStart || last instanceof DoubleQuoteStart)
                && NumericExpression.isNumericValue(literal.getText())) {
            node = new NumericExpression(literal.getToken(), literal.getText());
        }
        literal = null;
        addNode(node);
    }

    private void addNode(SimpleNode node) {
        last = node;
        if (node instanceof SingleQuoteStart) {
            lastSingle = node;
        } else if (node instanceof DoubleQuoteStart) {
            lastDouble = node;
        } else if (node instanceof SimpleFunctionStart) {
            lastFunction = node;
        } else if (node instanceof GroupExpression) {
            lastGroup = node;
        }

        if (blockError != null) {
            return;
        }
        if (node instanceof BlockStart start) {
            blocks.push(start);
        } else if (node instanceof BlockEnd) {
            // the end is not kept: the block is complete and goes into the one around it
            if (blocks.isEmpty()) {
                blockError = new SimpleParserException(
                        node.getToken().getType().getType() + " has no matching start token", node.getToken().getIndex());
            } else {
                accept(blocks.pop());
            }
        } else {
            accept(node);
        }
    }

    private void accept(SimpleNode node) {
        Block block = blocks.peek();
        if (block == null) {
            nodes.add(node);
        } else if (!block.acceptAndAddNode(node)) {
            blockError = new SimpleParserException(
                    block.getToken().getType() + " cannot accept " + node.getToken().getType(), node.getToken().getIndex());
        }
    }

    /**
     * The nodes at the top level, after the end of the text.
     *
     * @throws SimpleParserException the first of the errors that were found
     */
    List<SimpleNode> finish() {
        addHeldWhitespace();
        if (nodeError == null) {
            try {
                addLiteral();
            } catch (RuntimeException e) {
                nodeError = e;
            }
        }
        if (nodeError != null) {
            throw nodeError;
        }
        // an expression reports none of these: its grammar has already checked the functions
        if (predicate) {
            if (single) {
                throw new SimpleParserException("single quote has no ending quote", lastSingle.getToken().getIndex());
            }
            if (dubble) {
                throw new SimpleParserException("double quote has no ending quote", lastDouble.getToken().getIndex());
            }
            if (functions > 0) {
                throw new SimpleParserException(
                        "function has no ending token: missing } to close ${...}", lastFunction.getToken().getIndex());
            }
            if (groups > 0) {
                throw new SimpleParserException("( has no ending ) to close it", lastGroup.getToken().getIndex());
            }
        }
        if (blockError != null) {
            throw blockError;
        }
        return nodes;
    }
}
