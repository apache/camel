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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import org.apache.camel.CamelContext;
import org.apache.camel.Expression;
import org.apache.camel.Predicate;
import org.apache.camel.language.simple.ast.BinaryExpression;
import org.apache.camel.language.simple.ast.BooleanExpression;
import org.apache.camel.language.simple.ast.ChainExpression;
import org.apache.camel.language.simple.ast.DoubleQuoteEnd;
import org.apache.camel.language.simple.ast.DoubleQuoteStart;
import org.apache.camel.language.simple.ast.GroupEnd;
import org.apache.camel.language.simple.ast.GroupExpression;
import org.apache.camel.language.simple.ast.ListExpression;
import org.apache.camel.language.simple.ast.LiteralExpression;
import org.apache.camel.language.simple.ast.LiteralNode;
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
import org.apache.camel.language.simple.types.BinaryOperatorType;
import org.apache.camel.language.simple.types.ChainOperatorType;
import org.apache.camel.language.simple.types.LogicalOperatorType;
import org.apache.camel.language.simple.types.OtherOperatorType;
import org.apache.camel.language.simple.types.SimpleIllegalSyntaxException;
import org.apache.camel.language.simple.types.SimpleParserException;
import org.apache.camel.language.simple.types.SimpleToken;
import org.apache.camel.language.simple.types.TokenType;
import org.apache.camel.language.simple.types.UnaryOperatorType;
import org.apache.camel.support.ExpressionToPredicateAdapter;
import org.apache.camel.support.builder.PredicateBuilder;

/**
 * A parser to parse simple language as a Camel {@link Predicate}
 */
public class SimplePredicateParser extends BaseSimpleParser implements SimpleParserFactory.PredicateParser {

    public static final String BRACKETS_HINT
            = "[ ] holds the list of in or !in, such as ${header.country} in ['DK', 'SE']: group a predicate with ( )";

    /** A number in a list: digits, with a decimal part. */
    private static final Pattern LIST_NUMBER = Pattern.compile("\\d+(\\.\\d+)?");

    {
        // a ! in front of a function negates it, in a predicate only (CAMEL-24984)
        tokenizer.setNotOperator(true);
    }

    // use caches to avoid re-parsing the same expressions over and over again
    private final Map<String, Expression> cacheExpression;
    // the ( or [ of the groups that are open while the nodes are created
    private final Deque<String> groupOpenings = new ArrayDeque<>();
    private boolean skipFileFunctions;

    public SimplePredicateParser(CamelContext camelContext, String expression,
                                 boolean allowEscape,
                                 Map<String, Expression> cacheExpression) {
        this(camelContext, expression, allowEscape, false, cacheExpression);
    }

    public SimplePredicateParser(CamelContext camelContext, String expression,
                                 boolean allowEscape, boolean skipFileFunctions,
                                 Map<String, Expression> cacheExpression) {
        super(camelContext, expression, allowEscape);
        this.cacheExpression = cacheExpression;
        this.skipFileFunctions = skipFileFunctions;
    }

    @Override
    public Predicate parsePredicate() {
        try {
            Expression init = null;
            // are there init block then parse this part only, and change the expression to clip out the init block afterwards
            if (SimpleInitBlockTokenizer.hasInitBlock(expression)) {
                SimpleInitBlockParser initParser
                        = new SimpleInitBlockParser(camelContext, expression, allowEscape, skipFileFunctions, cacheExpression);
                init = initParser.parseExpression();
                // the init block may only define functions ($f ~:= ...) and then there is no init expression
                this.expression = initParser.rewriteExpressionAfterInitBlock(expression);
            }

            parseTokens();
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
     * First step parsing into a list of nodes.
     */
    public List<SimpleNode> parseTokens() {
        clear();
        // parse using the following grammar
        nextToken();
        while (!token.getType().isEol()) {
            // predicate supports quotes, functions, operators and whitespaces
            if (!singleQuotedLiteralWithFunctionsText()
                    && !doubleQuotedLiteralWithFunctionsText()
                    && !functionText()
                    && !unaryOperator()
                    && !binaryOperator()
                    && !ternaryOperator()
                    && !chainOperator()
                    && !otherOperator()
                    && !logicalOperator()
                    && !groupOperator()
                    && !isBooleanValue()
                    && !token.getType().isWhitespace()
                    && !token.getType().isEol()) {
                // okay the symbol was not one of the above, so its not supported
                // use the previous index as that is where the problem is
                throw new SimpleParserException(SimpleSyntaxHints.unexpectedToken(expression, previousIndex), previousIndex);
            }
            // take the next token
            nextToken();
        }

        // now after parsing we need a bit of work to do, to make it easier to turn the tokens
        // into and ast, and then from the ast, to Camel predicate(s).
        // hence why there is a number of tasks going on below to accomplish this

        // remove any ignorable white space tokens
        removeIgnorableWhiteSpaceTokens();
        // turn the tokens into the ast model
        parseTokensAndCreateNodes();
        // compact and stack blocks (eg function start/end, quotes start/end, groups, etc.)
        prepareBlocks(nodes);
        // compact and stack the operators, in the groups first and then around them
        prepareExpressions(nodes);

        return nodes;
    }

    private void prepareExpressions(List<SimpleNode> nodes) {
        // what is in parentheses becomes one predicate first (CAMEL-28468)
        prepareGroups(nodes);
        // compact and stack unary expressions
        prepareUnaryExpressions(nodes);
        // compact and stack chain expressions
        prepareChainExpression(nodes);
        // compact and stack binary expressions
        prepareBinaryExpressions(nodes);
        // compact and stack ternary expressions
        prepareTernaryExpressions(nodes);
        // compact and stack other expressions
        prepareOtherExpressions(nodes);
        // compact and stack logical expressions
        prepareLogicalExpressions(nodes);
    }

    /**
     * Prepares each group, the part of a predicate in parentheses, into the one predicate it holds.
     */
    private void prepareGroups(List<SimpleNode> nodes) {
        for (int i = 0; i < nodes.size(); i++) {
            SimpleNode node = nodes.get(i);
            if (node instanceof GroupExpression group && i > 0 && nodes.get(i - 1) instanceof BinaryExpression binary
                    && (binary.getOperator() == BinaryOperatorType.IN
                            || binary.getOperator() == BinaryOperatorType.NOT_IN)) {
                // the values of in and !in, as in ('DK', 'SE') (CAMEL-28474)
                nodes.set(i, new ListExpression(group));
            } else if (node instanceof GroupExpression group) {
                if (!"(".equals(group.getToken().getText())) {
                    // [ ] is only the list of in and !in (CAMEL-28474)
                    throw new SimpleParserException(BRACKETS_HINT, group.getToken().getIndex());
                }
                List<SimpleNode> inner = new ArrayList<>(group.getNodes());
                prepareExpressions(inner);
                if (inner.size() != 1 || !isPredicate(inner.get(0))) {
                    throw new SimpleParserException(
                            "( ) must hold one predicate, such as (${header.a} == 'x' || ${header.b} == 'x')",
                            group.getToken().getIndex());
                }
                group.setNode(inner.get(0));
            }
        }
    }

    private static boolean isPredicate(SimpleNode node) {
        return node instanceof BinaryExpression
                || node instanceof LogicalExpression
                || node instanceof GroupExpression
                || node instanceof SimpleFunctionStart
                || node instanceof UnaryExpression unary && unary.getOperator() == UnaryOperatorType.NOT;
    }

    /**
     * Second step parsing into a predicate
     */
    protected Predicate doParsePredicate() {
        // create and return as a Camel predicate
        List<Predicate> predicates = createPredicates();
        if (predicates.isEmpty()) {
            // return a false predicate as response as there was nothing to parse
            return PredicateBuilder.constant(false);
        } else if (predicates.size() == 1) {
            return predicates.get(0);
        } else {
            return PredicateBuilder.and(predicates);
        }
    }

    /**
     * Parses the tokens and creates the AST nodes.
     * <p>
     * After the initial parsing of the input (input -> tokens) then we parse again (tokens -> ast).
     * <p>
     * In this parsing the balance of the blocks is checked, so that each block has a matching start and end token. For
     * example a single quote block, or a function block etc.
     */
    protected void parseTokensAndCreateNodes() {
        // we loop the tokens and create a sequence of ast nodes

        // we need to keep a bit of state for keeping track of single and double quotes
        // which need to be balanced and have matching start/end pairs
        SimpleNode lastSingle = null;
        SimpleNode lastDouble = null;
        SimpleNode lastFunction = null;
        AtomicBoolean startSingle = new AtomicBoolean();
        AtomicBoolean startDouble = new AtomicBoolean();
        AtomicInteger startFunction = new AtomicInteger();
        AtomicInteger startGroup = new AtomicInteger();
        SimpleNode lastGroup = null;
        groupOpenings.clear();

        LiteralNode imageToken = null;
        for (SimpleToken token : tokens) {
            // break if eol
            if (token.getType().isEol()) {
                break;
            }

            // create a node from the token
            SimpleNode node = createNode(token, startSingle, startDouble, startFunction, startGroup);
            if (node != null) {
                // keep state of last single/double
                if (node instanceof SingleQuoteStart) {
                    lastSingle = node;
                } else if (node instanceof DoubleQuoteStart) {
                    lastDouble = node;
                } else if (node instanceof SimpleFunctionStart) {
                    lastFunction = node;
                } else if (node instanceof GroupExpression) {
                    lastGroup = node;
                }

                // a new token was created so the current image token need to be added first
                if (imageToken != null) {
                    addImageToken(imageToken);
                    imageToken = null;
                }
                // and then add the created node
                nodes.add(node);
                // continue to next
                continue;
            }

            // if no token was created then its a character/whitespace/escaped symbol
            // which we need to add together in the same image
            if (imageToken == null) {
                imageToken = new LiteralExpression(token);
            }
            imageToken.addText(token.getText());
        }

        // append any leftover image tokens (when we reached eol)
        if (imageToken != null) {
            addImageToken(imageToken);
        }

        // validate the single, double quote pairs and functions is in balance
        if (startSingle.get()) {
            int index = evalIndex(lastSingle);
            throw new SimpleParserException("single quote has no ending quote", index);
        }
        if (startDouble.get()) {
            int index = evalIndex(lastDouble);
            throw new SimpleParserException("double quote has no ending quote", index);
        }
        if (startFunction.get() > 0) {
            // we have a start function, but no ending function
            int index = evalIndex(lastFunction);
            throw new SimpleParserException("function has no ending token: missing } to close ${...}", index);
        }
        if (startGroup.get() > 0) {
            int index = evalIndex(lastGroup);
            throw new SimpleParserException("( has no ending ) to close it", index);
        }
    }

    private static int evalIndex(SimpleNode node) {
        return node != null ? node.getToken().getIndex() : 0;
    }

    private void addImageToken(LiteralNode imageToken) {
        // this can be many things but lets check if this is numeric based, then we can optimize this
        String text = imageToken.getText();

        // is this image from within a quoted block (single or double quoted)
        boolean quoted = false;
        if (!nodes.isEmpty()) {
            SimpleNode last = nodes.get(nodes.size() - 1);
            quoted = last instanceof SingleQuoteStart || last instanceof DoubleQuoteStart;
        }

        boolean numeric = false;
        if (!quoted) {
            // if the text is not in a quoted block (literal text), then lets see if
            // its numeric then we can optimize this
            numeric = NumericExpression.isNumericValue(text);
        }
        if (numeric) {
            nodes.add(new NumericExpression(imageToken.getToken(), text));
        } else {
            nodes.add(imageToken);
        }
    }

    /**
     * Creates a node from the given token
     *
     * @param  token         the token
     * @param  startSingle   state of single quoted blocks
     * @param  startDouble   state of double quoted blocks
     * @param  startFunction state of function blocks
     * @return               the created node, or <code>null</code> to let a default node be created instead.
     */
    private SimpleNode createNode(
            SimpleToken token, AtomicBoolean startSingle, AtomicBoolean startDouble,
            AtomicInteger startFunction, AtomicInteger startGroup) {
        if (token.getType().isFunctionStart()) {
            startFunction.incrementAndGet();
            return new SimpleFunctionStart(token, cacheExpression, skipFileFunctions);
        } else if (startFunction.get() > 0 && token.getType().isFunctionEnd()) {
            // there must be a start function already, to let this be an end function
            // (a } elsewhere, such as inside a quoted literal, is plain text)
            startFunction.decrementAndGet();
            return new SimpleFunctionEnd(token);
        }

        // if we are inside a function, then we do not support any other kind of tokens
        // as we want all the tokens to be literal instead
        if (startFunction.get() > 0) {
            return null;
        }

        // okay so far we also want to support quotes
        if (token.getType().isSingleQuote()) {
            return createSingleQuoted(token, startSingle);
        } else if (token.getType().isDoubleQuote()) {
            return createDoubleQuoted(token, startDouble);
        }

        // if we are inside a quote, then we do not support any further kind of tokens
        // as we want to only support embedded functions and all other kinds to be literal tokens
        if (startSingle.get() || startDouble.get()) {
            return null;
        }

        // okay we are not inside a function or quote, so we want to support operators
        // and the special null/boolean value as well
        if (token.getType().isUnary()) {
            return new UnaryExpression(token);
        } else if (token.getType().isBinary()) {
            return new BinaryExpression(token);
        } else if (token.getType().isTernary()) {
            return new TernaryExpression(token);
        } else if (token.getType().isOther()) {
            return new OtherExpression(token);
        } else if (token.getType().isChain()) {
            return new ChainExpression(token);
        } else if (token.getType().isLogical()) {
            return new LogicalExpression(token);
        } else if (token.getType().isNullValue()) {
            return new NullExpression(token);
        } else if (token.getType().isBooleanValue()) {
            return new BooleanExpression(token);
        } else if (token.getType().isGroupStart()) {
            startGroup.incrementAndGet();
            groupOpenings.push(token.getText());
            return new GroupExpression(token);
        } else if (token.getType().isGroupEnd()) {
            if (startGroup.get() == 0) {
                throw new SimpleParserException(
                        token.getText() + " has no " + ("]".equals(token.getText()) ? "[" : "(")
                                                + " to close",
                        token.getIndex());
            }
            startGroup.decrementAndGet();
            // ( is closed by ) and [ by ] (CAMEL-28474)
            String open = groupOpenings.pop();
            String close = "[".equals(open) ? "]" : ")";
            if (!close.equals(token.getText())) {
                throw new SimpleParserException(
                        open + " is closed by " + token.getText() + ": ( is closed by ) and [ by ]", token.getIndex());
            }
            return new GroupEnd(token);
        }

        // by returning null, we will let the parser determine what to do
        return null;
    }

    private static SimpleNode createDoubleQuoted(SimpleToken token, AtomicBoolean startDouble) {
        SimpleNode answer;
        boolean start = startDouble.get();
        if (!start) {
            answer = new DoubleQuoteStart(token);
        } else {
            answer = new DoubleQuoteEnd(token);
        }
        // flip state on start/end flag
        startDouble.set(!start);
        return answer;
    }

    private static SimpleNode createSingleQuoted(SimpleToken token, AtomicBoolean startSingle) {
        SimpleNode answer;
        boolean start = startSingle.get();
        if (!start) {
            answer = new SingleQuoteStart(token);
        } else {
            answer = new SingleQuoteEnd(token);
        }
        // flip state on start/end flag
        startSingle.set(!start);
        return answer;
    }

    /**
     * Removes any ignorable whitespace tokens.
     * <p>
     * During the initial parsing (input -> tokens), then there may be excessive whitespace tokens, which can safely be
     * removed, which makes the succeeding parsing easier.
     */
    private void removeIgnorableWhiteSpaceTokens() {
        // remove all ignored
        tokens.removeIf(t -> t.getType().isIgnore());

        // white space can be removed if its not part of a quoted text or within function(s)
        // a single quote inside double quotes (and vice versa) is text, such as ${body.replace("'", "")}
        boolean single = false;
        boolean dubble = false;
        int functionCount = 0;

        Iterator<SimpleToken> it = tokens.iterator();
        while (it.hasNext()) {
            SimpleToken token = it.next();
            if (token.getType().isSingleQuote() && !dubble) {
                single = !single;
            } else if (token.getType().isDoubleQuote() && !single) {
                dubble = !dubble;
            } else if (!single && !dubble) {
                if (token.getType().isFunctionStart()) {
                    functionCount++;
                } else if (token.getType().isFunctionEnd()) {
                    if (functionCount > 0) {
                        functionCount--;
                    }
                } else if (token.getType().isWhitespace() && functionCount == 0) {
                    it.remove();
                }
            }
        }
    }

    /**
     * Prepares binary expressions.
     * <p>
     * This process prepares the binary expressions in the AST. This is done by linking the binary operator with both
     * the right and left hand side nodes, to have the AST graph updated and prepared properly.
     * <p>
     * So when the AST node is later used to create the {@link Predicate}s to be used by Camel then the AST graph has a
     * linked and prepared graph of nodes which represent the input expression.
     */
    private void prepareBinaryExpressions(List<SimpleNode> nodes) {
        Deque<SimpleNode> stack = new ArrayDeque<>();

        SimpleNode left = null;
        for (int i = 0; i < nodes.size(); i++) {
            if (left == null) {
                left = i > 0 ? nodes.get(i - 1) : null;
            }
            SimpleNode token = nodes.get(i);
            SimpleNode right = i < nodes.size() - 1 ? nodes.get(i + 1) : null;

            if (token instanceof BinaryExpression binary) {
                // remember the binary operator
                String operator = binary.getOperator().toString();

                if (left == null) {
                    throw new SimpleParserException(
                            "Binary operator " + operator + " has no left hand side token", token.getToken().getIndex());
                }
                if (!binary.acceptLeftNode(left)) {
                    throw new SimpleParserException(
                            "Binary operator " + operator + " does not support left hand side token " + left.getToken(),
                            token.getToken().getIndex());
                }
                if (right == null) {
                    throw new SimpleParserException(
                            "Binary operator " + operator + " has no right hand side token", token.getToken().getIndex());
                }
                if (!binary.acceptRightNode(right)) {
                    throw new SimpleParserException(
                            "Binary operator " + operator + " does not support right hand side token " + right.getToken(),
                            token.getToken().getIndex());
                }

                // pop previous as we need to replace it with this binary operator
                stack.pop();
                stack.push(token);
                // advantage after the right hand side
                i++;
                // this token is now the left for the next loop
                left = token;
            } else {
                // clear left
                left = null;
                stack.push(token);
            }
        }

        nodes.clear();
        nodes.addAll(stack);
        // must reverse as it was added from a stack that is reverse
        Collections.reverse(nodes);
    }

    /**
     * Prepares logical expressions.
     * <p>
     * This process prepares the logical expressions in the AST. This is done by linking the logical operator with both
     * the right and left hand side nodes, to have the AST graph updated and prepared properly.
     * <p>
     * {@code &&} binds tighter than {@code ||}, as in Java: {@code a || b && c} is {@code a || (b && c)}. So the
     * {@code &&} operators are linked first, and then the {@code ||} operators, each from left to right (CAMEL-28468).
     * <p>
     * So when the AST node is later used to create the {@link Predicate}s to be used by Camel then the AST graph has a
     * linked and prepared graph of nodes which represent the input expression.
     */
    private void prepareLogicalExpressions(List<SimpleNode> nodes) {
        prepareLogicalExpressions(nodes, LogicalOperatorType.AND);
        prepareLogicalExpressions(nodes, LogicalOperatorType.OR);
    }

    private void prepareLogicalExpressions(List<SimpleNode> nodes, LogicalOperatorType type) {
        Deque<SimpleNode> stack = new ArrayDeque<>();

        SimpleNode left = null;
        for (int i = 0; i < nodes.size(); i++) {
            if (left == null) {
                left = i > 0 ? nodes.get(i - 1) : null;
            }
            SimpleNode token = nodes.get(i);
            SimpleNode right = i < nodes.size() - 1 ? nodes.get(i + 1) : null;

            if (token instanceof LogicalExpression logical && logical.getOperator() == type) {
                // remember the logical operator
                String operator = logical.getOperator().toString();

                if (left == null) {
                    throw new SimpleParserException(
                            "Logical operator " + operator + " has no left hand side token", token.getToken().getIndex());
                }
                if (!logical.acceptLeftNode(left)) {
                    throw new SimpleParserException(
                            "Logical operator " + operator + " does not support left hand side token " + left.getToken(),
                            token.getToken().getIndex());
                }
                if (right == null) {
                    throw new SimpleParserException(
                            "Logical operator " + operator + " has no right hand side token", token.getToken().getIndex());
                }
                if (!logical.acceptRightNode(right)) {
                    throw new SimpleParserException(
                            "Logical operator " + operator + " does not support right hand side token " + right.getToken(),
                            token.getToken().getIndex());
                }

                // pop previous as we need to replace it with this logical operator
                stack.pop();
                stack.push(token);
                // advantage after the right hand side
                i++;
                // this token is now the left for the next loop
                left = token;
            } else {
                // clear left
                left = null;
                stack.push(token);
            }
        }

        nodes.clear();
        nodes.addAll(stack);
        // must reverse as it was added from a stack that is reverse
        Collections.reverse(nodes);
    }

    /**
     * Creates the {@link Predicate}s from the AST nodes.
     *
     * @return the created {@link Predicate}s, is never <code>null</code>.
     */
    private List<Predicate> createPredicates() {
        List<Predicate> answer = new ArrayList<>();
        for (SimpleNode node : nodes) {
            Expression exp = node.createExpression(camelContext, expression);
            if (exp != null) {
                Predicate predicate = ExpressionToPredicateAdapter.toPredicate(exp);
                answer.add(predicate);
            }
        }
        return answer;
    }

    // --------------------------------------------------------------
    // grammar
    // --------------------------------------------------------------

    // the predicate parser understands a lot more than the expression parser
    // - boolean value = either true or false value (literal)
    // - single quoted = block of nodes enclosed by single quotes
    // - double quoted = block of nodes enclosed by double quotes
    // - single quoted with functions = block of nodes enclosed by single quotes allowing embedded functions
    // - double quoted with functions = block of nodes enclosed by double quotes allowing embedded functions
    // - function = simple functions such as ${body} etc
    // - numeric = numeric value
    // - boolean = boolean value
    // - null = null value
    // - unary operator = operator attached to the left hand side node
    // - binary operator = operator attached to both the left and right hand side nodes
    // - other operator = operator attached to both the left and right hand side nodes
    // - logical operator = operator attached to both the left and right hand side nodes

    protected boolean isBooleanValue() {
        if (accept(TokenType.booleanValue)) {
            return true;
        }
        return false;
    }

    protected boolean singleQuotedLiteralWithFunctionsText() {
        if (accept(TokenType.singleQuote)) {
            nextToken(TokenType.singleQuote, TokenType.eol, TokenType.functionStart, TokenType.functionEnd);
            while (!token.getType().isSingleQuote() && !token.getType().isEol()) {
                // we need to loop until we find the ending single quote, or the eol
                nextToken(TokenType.singleQuote, TokenType.eol, TokenType.functionStart, TokenType.functionEnd);
            }
            expect(TokenType.singleQuote);
            return true;
        }
        return false;
    }

    protected boolean singleQuotedLiteralText() {
        if (accept(TokenType.singleQuote)) {
            nextToken(TokenType.singleQuote, TokenType.eol);
            while (!token.getType().isSingleQuote() && !token.getType().isEol()) {
                // we need to loop until we find the ending single quote, or the eol
                nextToken(TokenType.singleQuote, TokenType.eol);
            }
            expect(TokenType.singleQuote);
            return true;
        }
        return false;
    }

    protected boolean doubleQuotedLiteralWithFunctionsText() {
        if (accept(TokenType.doubleQuote)) {
            nextToken(TokenType.doubleQuote, TokenType.eol, TokenType.functionStart, TokenType.functionEnd);
            while (!token.getType().isDoubleQuote() && !token.getType().isEol()) {
                // we need to loop until we find the ending double quote, or the eol
                nextToken(TokenType.doubleQuote, TokenType.eol, TokenType.functionStart, TokenType.functionEnd);
            }
            expect(TokenType.doubleQuote);
            return true;
        }
        return false;
    }

    protected boolean doubleQuotedLiteralText() {
        if (accept(TokenType.doubleQuote)) {
            nextToken(TokenType.doubleQuote, TokenType.eol);
            while (!token.getType().isDoubleQuote() && !token.getType().isEol()) {
                // we need to loop until we find the ending double quote, or the eol
                nextToken(TokenType.doubleQuote, TokenType.eol);
            }
            expect(TokenType.doubleQuote);
            return true;
        }
        return false;
    }

    protected boolean functionText() {
        if (accept(TokenType.functionStart)) {
            nextToken();
            while (!token.getType().isFunctionEnd() && !token.getType().isEol()) {
                if (token.getType().isFunctionStart()) {
                    // embedded function
                    functionText();
                }
                // we need to loop until we find the ending function quote, an embedded function, or the eol
                nextToken();
            }
            // if its not an embedded function then we expect the end token
            if (!token.getType().isFunctionStart()) {
                expect(TokenType.functionEnd);
            }
            return true;
        }
        return false;
    }

    protected boolean unaryOperator() {
        if (accept(TokenType.unaryOperator)) {
            if ("!".equals(token.getText()) || "not".equals(token.getText())) {
                // ! (or not) is written in front of what it negates, and the tokenizer only makes it an operator when
                // a function or a group follows it, so leave that to the next round of the grammar
                return true;
            }
            nextToken();
            // there should be a whitespace after the operator
            expect(TokenType.whiteSpace);
            return true;
        }
        return false;
    }

    protected boolean binaryOperator() {
        if (accept(TokenType.binaryOperator)) {
            // remember the binary operator
            BinaryOperatorType operatorType = BinaryOperatorType.asOperator(token.getText());

            nextToken();
            // there should be at least one whitespace after the operator
            expectAndAcceptMore(TokenType.whiteSpace);

            // okay a binary operator may not support all kind if preceding parameters, so we need to limit this
            BinaryOperatorType.ParameterType[] types = BinaryOperatorType.supportedParameterTypes(operatorType);

            // based on the parameter types the binary operator support, we need to set this state into
            // the following booleans so we know how to proceed in the grammar
            boolean literalWithFunctionsSupported;
            boolean literalSupported;
            boolean functionSupported;
            boolean numericSupported;
            boolean booleanSupported;
            boolean nullSupported;
            boolean minusSupported;
            if (types == null || types.length == 0) {
                literalWithFunctionsSupported = true;
                // favor literal with functions over literals without functions
                literalSupported = false;
                functionSupported = true;
                numericSupported = true;
                booleanSupported = true;
                nullSupported = true;
                minusSupported = true;
            } else {
                literalWithFunctionsSupported = false;
                literalSupported = false;
                functionSupported = false;
                numericSupported = false;
                booleanSupported = false;
                nullSupported = false;
                minusSupported = false;
                for (BinaryOperatorType.ParameterType parameterType : types) {
                    literalSupported |= parameterType.isLiteralSupported();
                    literalWithFunctionsSupported |= parameterType.isLiteralWithFunctionSupport();
                    functionSupported |= parameterType.isFunctionSupport();
                    numericSupported |= parameterType.isNumericValueSupported();
                    booleanSupported |= parameterType.isBooleanValueSupported();
                    nullSupported |= parameterType.isNullValueSupported();
                    minusSupported |= parameterType.isMinusValueSupported();
                }
            }

            // in and !in also take a list in parentheses, as Python and SQL write it: in ('DK', 'SE') (CAMEL-28474)
            boolean listSupported = operatorType == BinaryOperatorType.IN || operatorType == BinaryOperatorType.NOT_IN;

            // then we proceed in the grammar according to the parameter types supported by the given binary operator
            if ((listSupported && listValue())
                    || (literalWithFunctionsSupported && singleQuotedLiteralWithFunctionsText())
                    || (literalWithFunctionsSupported && doubleQuotedLiteralWithFunctionsText())
                    || (literalSupported && singleQuotedLiteralText())
                    || (literalSupported && doubleQuotedLiteralText())
                    || (functionSupported && functionText())
                    || (numericSupported && numericValue())
                    || (booleanSupported && booleanValue())
                    || (nullSupported && nullValue())
                    || (minusSupported && minusValue())) {
                // then after the right hand side value, there should be a whitespace if there is more tokens
                nextToken();
                if (!token.getType().isEol() && !token.getType().isGroupEnd()) {
                    expect(TokenType.whiteSpace);
                }
            } else {
                // say only the values this operator accepts, so =~ does not offer a number or null (CAMEL-28474)
                String forms = SimpleSyntaxHints.valueForms(literalSupported || literalWithFunctionsSupported,
                        numericSupported, booleanSupported, nullSupported, functionSupported);
                throw new SimpleParserException(
                        SimpleSyntaxHints.unsupportedOperand("Binary", operatorType, expression, token.getIndex(), forms),
                        token.getIndex());
            }
            return true;
        }
        return false;
    }

    protected boolean ternaryOperator() {
        if (accept(TokenType.ternaryOperator)) {
            nextToken();
            // there should be at least one whitespace after the operator
            expectAndAcceptMore(TokenType.whiteSpace);

            // then we expect either some quoted text, another function, or a numeric, boolean or null value
            if (singleQuotedLiteralWithFunctionsText()
                    || doubleQuotedLiteralWithFunctionsText()
                    || functionText()
                    || numericValue()
                    || booleanValue()
                    || nullValue()) {
                // then after the right hand side value, there should be a whitespace if there is more tokens
                nextToken();
                if (!token.getType().isEol() && !token.getType().isGroupEnd()) {
                    expect(TokenType.whiteSpace);
                }
            } else {
                throw new SimpleParserException(
                        SimpleSyntaxHints.unsupportedOperand("Ternary", "?:", expression, token.getIndex()), token.getIndex());
            }
            return true;
        }
        return false;
    }

    protected boolean otherOperator() {
        if (accept(TokenType.otherOperator)) {
            // remember the other operator
            OtherOperatorType operatorType = OtherOperatorType.asOperator(token.getText());

            nextToken();
            // there should be at least one whitespace after the operator
            expectAndAcceptMore(TokenType.whiteSpace);

            // then we expect either some quoted text, another function, or a numeric, boolean or null value
            if (singleQuotedLiteralWithFunctionsText()
                    || doubleQuotedLiteralWithFunctionsText()
                    || functionText()
                    || numericValue()
                    || booleanValue()
                    || nullValue()) {
                // then after the right hand side value, there should be a whitespace if there is more tokens
                nextToken();
                if (!token.getType().isEol() && !token.getType().isGroupEnd()) {
                    expect(TokenType.whiteSpace);
                }
            } else {
                throw new SimpleParserException(
                        SimpleSyntaxHints.unsupportedOperand("Other", operatorType, expression, token.getIndex()),
                        token.getIndex());
            }
            return true;
        }
        return false;
    }

    protected boolean chainOperator() {
        if (accept(TokenType.chainOperator)) {
            // remember the chain operator
            ChainOperatorType operatorType = ChainOperatorType.asOperator(token.getText());

            nextToken();
            // there should be at least one whitespace after the operator
            expectAndAcceptMore(TokenType.whiteSpace);

            // then we expect either some quoted text, another function, or a numeric, boolean or null value
            if (singleQuotedLiteralWithFunctionsText()
                    || doubleQuotedLiteralWithFunctionsText()
                    || functionText()
                    || numericValue()
                    || booleanValue()
                    || nullValue()) {
                // then after the right hand side value, there should be a whitespace if there is more tokens
                // (do not accept more, as the token after the whitespace, such as an operator, is parsed next)
                nextToken();
                if (!token.getType().isEol() && !token.getType().isGroupEnd()) {
                    expect(TokenType.whiteSpace);
                }
            } else {
                throw new SimpleParserException(
                        SimpleSyntaxHints.unsupportedOperand("Chain", operatorType, expression, token.getIndex()),
                        token.getIndex());
            }
            return true;
        }
        return false;
    }

    protected boolean logicalOperator() {
        if (accept(TokenType.logicalOperator)) {
            // remember the logical operator
            LogicalOperatorType operatorType = LogicalOperatorType.asOperator(token.getText());

            nextToken();
            // there should be at least one whitespace after the operator
            expectAndAcceptMore(TokenType.whiteSpace);

            // the right hand side may be negated, and the function it negates follows it (CAMEL-24984)
            if (accept(TokenType.unaryOperator) && "!".equals(token.getText())) {
                nextToken();
            } else if (accept(TokenType.unaryOperator) && "not".equals(token.getText())) {
                // not is followed by a space (CAMEL-28474)
                nextToken();
                expectAndAcceptMore(TokenType.whiteSpace);
            }
            // or it is a group, which the grammar takes from here (CAMEL-28468); only ( opens one, as [ ] is the list
            // of in and !in (CAMEL-28474)
            if (accept(TokenType.groupStart)) {
                if (!"(".equals(token.getText())) {
                    throw new SimpleParserException(BRACKETS_HINT, token.getIndex());
                }
                return true;
            }

            // then we expect either some quoted text, another function, or a numeric, boolean or null value
            if (singleQuotedLiteralWithFunctionsText()
                    || doubleQuotedLiteralWithFunctionsText()
                    || functionText()
                    || numericValue()
                    || booleanValue()
                    || nullValue()) {
                // then after the right hand side value, there should be a whitespace if there is more tokens
                nextToken();
                if (!token.getType().isEol() && !token.getType().isGroupEnd()) {
                    expect(TokenType.whiteSpace);
                }
            } else {
                throw new SimpleParserException(
                        SimpleSyntaxHints.unsupportedOperand("Logical", operatorType, expression, token.getIndex()),
                        token.getIndex());
            }
            return true;
        }
        return false;
    }

    /**
     * A list of values in parentheses or brackets, separated by commas: {@code ('DK', 'SE')}, {@code [1, -2, 3]} or
     * {@code (${header.a}, 'b')}. Each value is followed by a comma or by the end of the list, so a missing comma, as
     * in {@code (1 2)}, is an error and not another list.
     */
    protected boolean listValue() {
        if (!accept(TokenType.groupStart)) {
            return false;
        }
        int start = token.getIndex();
        String open = token.getText();
        String close = "[".equals(open) ? "]" : ")";
        nextToken();
        skipWhiteSpace();
        if (token.getType().isGroupEnd()) {
            // an empty list
            return listEnd(start, open, close);
        }
        while (true) {
            // a number holds the comma that follows it, as in 1,2, so it says whether one was taken
            boolean comma = listItem(start, open, close);
            nextToken();
            skipWhiteSpace();
            if (!comma && token.getType().isGroupEnd()) {
                return listEnd(start, open, close);
            } else if (!comma && ",".equals(token.getText())) {
                comma = true;
                nextToken();
                skipWhiteSpace();
            } else if (!comma && !token.getType().isEol()) {
                throw new SimpleParserException(
                        "The values in a list are separated by commas, such as ('DK', 'SE') or (1, 2): a comma is missing",
                        token.getIndex());
            }
            if (token.getType().isEol()) {
                throw new SimpleParserException(open + " has no ending " + close + " to close the list", start);
            }
            if (comma && (token.getType().isGroupEnd() || ",".equals(token.getText()))) {
                throw new SimpleParserException("A comma in a list must be followed by a value", token.getIndex());
            }
        }
    }

    private void skipWhiteSpace() {
        while (token.getType().isWhitespace()) {
            nextToken();
        }
    }

    private boolean listEnd(int start, String open, String close) {
        if (!close.equals(token.getText())) {
            throw new SimpleParserException(open + " has no ending " + close + " to close the list", start);
        }
        return true;
    }

    /**
     * One value of a list: a quoted literal, a function, a number (which may be negative), a boolean or null. Returns
     * whether the value took the comma after it, which a number does.
     */
    private boolean listItem(int start, String open, String close) {
        if (accept(TokenType.minusValue)) {
            // a negative number: the minus sign is written directly in front of the digits
            nextToken();
            if (!accept(TokenType.numericValue)) {
                throw new SimpleParserException(listHint(start, open, close), token.getIndex());
            }
            return listNumber();
        }
        if (accept(TokenType.numericValue)) {
            return listNumber();
        }
        if (singleQuotedLiteralWithFunctionsText()
                || doubleQuotedLiteralWithFunctionsText()
                || functionText()
                || booleanValue()
                || nullValue()) {
            return false;
        }
        if (token.getType().isEol()) {
            throw new SimpleParserException(open + " has no ending " + close + " to close the list", start);
        }
        throw new SimpleParserException(listHint(start, open, close), token.getIndex());
    }

    /**
     * The tokenizer reads 1,2,3 as one number, as a comma may be a decimal separator: in a list the commas separate the
     * numbers. Returns whether the token ends with a comma.
     */
    private boolean listNumber() {
        String text = token.getText();
        String[] parts = text.split(",", -1);
        for (int i = 0; i < parts.length; i++) {
            boolean last = i == parts.length - 1;
            if (parts[i].isEmpty() && !last) {
                throw new SimpleParserException("A comma in a list must be followed by a value", token.getIndex());
            }
            if (!parts[i].isEmpty() && !LIST_NUMBER.matcher(parts[i]).matches()) {
                throw new SimpleParserException(parts[i] + " in a list is not a number", token.getIndex());
            }
        }
        return text.endsWith(",");
    }

    /**
     * The message for a list with a value that is not one: when the list holds text without quotes, as in (DK, SE), it
     * shows the list with the text quoted, as Python, SQL and Groovy write it.
     */
    private String listHint(int start, String open, String close) {
        String hint = "A list in " + open + " " + close
                      + " holds values separated by commas, such as ('DK', 'SE'), ['DK', 'SE'], (1, 2) or (${header.a}, 'b')";
        int end = expression.indexOf(close, start);
        if (end < 0) {
            return hint;
        }
        StringJoiner quoted = new StringJoiner(", ", open, close);
        boolean unquoted = false;
        for (String part : expression.substring(start + 1, end).split(",")) {
            String value = part.trim();
            if (value.isEmpty() || value.startsWith("'") || value.startsWith("\"") || value.startsWith("${")
                    || value.matches("-?\\d+(\\.\\d+)?") || "true".equals(value) || "false".equals(value)
                    || "null".equals(value)) {
                quoted.add(value);
            } else {
                quoted.add("'" + value + "'");
                unquoted = true;
            }
        }
        return unquoted ? "Text values in a list must be quoted, as in Python, SQL and Groovy: write " + quoted : hint;
    }

    protected boolean groupOperator() {
        // a ( or ) of a group; the parser checks that they come in pairs, and the AST what is in them (CAMEL-28468)
        if ((accept(TokenType.groupStart) || accept(TokenType.groupEnd))
                && ("[".equals(token.getText()) || "]".equals(token.getText()))) {
            // the brackets of a list after in and !in are read by listValue, so these are somewhere else (CAMEL-28474)
            throw new SimpleParserException(BRACKETS_HINT, token.getIndex());
        }
        if (accept(TokenType.groupStart)) {
            return true;
        }
        if (accept(TokenType.groupEnd)) {
            nextToken();
            if (!token.getType().isEol() && !token.getType().isGroupEnd()) {
                expect(TokenType.whiteSpace);
            }
            return true;
        }
        return false;
    }

    protected boolean numericValue() {
        return accept(TokenType.numericValue);
        // no other tokens to check so do not use nextToken
    }

    protected boolean booleanValue() {
        return accept(TokenType.booleanValue);
        // no other tokens to check so do not use nextToken
    }

    protected boolean nullValue() {
        return accept(TokenType.nullValue);
        // no other tokens to check so do not use nextToken
    }

    protected boolean minusValue() {
        // note: this skips the current token without checking it is a minus sign, which is lenient on purpose
        // as routes may compare with unquoted text such as ${header.version} == v2
        nextToken();
        return accept(TokenType.numericValue);
        // no other tokens to check so do not use nextToken
    }

}
