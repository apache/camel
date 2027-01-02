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

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Pattern;

import org.apache.camel.Expression;
import org.apache.camel.language.simple.SimplePredicateParser;
import org.apache.camel.language.simple.SimpleSyntaxHints;
import org.apache.camel.language.simple.ast.SimpleNode;
import org.apache.camel.language.simple.types.BinaryOperatorType;
import org.apache.camel.language.simple.types.ChainOperatorType;
import org.apache.camel.language.simple.types.LogicalOperatorType;
import org.apache.camel.language.simple.types.OtherOperatorType;
import org.apache.camel.language.simple.types.SimpleParserException;
import org.apache.camel.language.simple.types.TokenType;

/**
 * The single pass over the text of a Simple expression or predicate for the experimental parser that the
 * {@code CamelSimpleParser} option selects. It walks the text once by position, checks the grammar, and hands each
 * token to a {@link PrattNodeBuilder}, which makes the nodes that {@link PrattFolder} folds into the tree. The
 * language, the error messages and the error indexes are those of the classic parser.
 * <p>
 * <b>Modes.</b> The mode says how the text at the current position is read:
 * <ul>
 * <li>{@code TEMPLATE}: the text of an expression. Everything is literal text except functions, escapes and the few
 * operators an expression knows: {@code ++} and {@code --} after a function, {@code ~>}, {@code ?~>} and
 * {@code ?:}</li>
 * <li>{@code PREDICATE}: operands, operators, groups and lists</li>
 * <li>{@code STATEMENT}: inside an init block. As {@code TEMPLATE}, and in addition {@code $} that starts no function
 * starts a name, and there are {@code :=}, {@code ~:=} and a {@code ;} at the end of a line</li>
 * <li>{@code VALUE}: the value of a statement in an init block after its first token, up to the {@code ;} at the end of
 * a line. Only functions, quotes, numbers, booleans, whitespace, {@code ++}, {@code --}, {@code ~>}, {@code ?~>} and
 * {@code ?:} mean something, and there are no escapes</li>
 * <li>{@code FUNCTION}: inside <code>${ }</code>, up to the matching brace, counting nested functions. Quotes do not
 * hide a brace, an escape does</li>
 * <li>{@code QUOTED}: inside {@code '...'} or {@code "..."} as a value of an operator, where only the closing quote,
 * and for most operators the start and end of a function, mean something</li>
 * </ul>
 * Functions are the only thing that nests, so a depth counter is all that is kept besides the mode. In an init block
 * nothing is counted: functions are matched by the {@link PrattNodeBuilder} only.
 * <p>
 * <b>Whitespace.</b> It decides what is an operator:
 * <ul>
 * <li>an infix operator ({@code ==}, {@code contains}, {@code ~>}, {@code ?:}, {@code ?}, {@code :}, {@code and},
 * {@code or}, ...) needs a space (not a tab or a line break) on both sides, and something after the second one</li>
 * <li>{@code &&} and {@code ||} are found without spaces; as after every infix operator, the grammar then wants
 * whitespace after them</li>
 * <li>{@code ++} and {@code --} must follow a closing brace and be followed by a space or by nothing but blank
 * text</li>
 * <li>{@code !} and {@code not} are written in front of a function or a group, at the start or after whitespace or a
 * {@code (}</li>
 * <li>{@code (} and {@code [} open a group at the start or after whitespace, {@code (} or {@code !}, and {@code )} and
 * {@code ]} close one at the end or before whitespace, {@code )} or {@code ]}</li>
 * </ul>
 * {@code !}, {@code not}, {@code and}, {@code or} and groups exist only in a predicate.
 * <p>
 * <b>Errors.</b> The classic parser works in steps, and the error of an earlier step wins over one of a later step,
 * wherever they are in the text. A grammar error (the first step) is thrown here as soon as it is met, as the leftmost
 * one wins. An error in making or nesting the nodes is kept by the {@link PrattNodeBuilder} and thrown when the whole
 * text has passed the grammar. The errors of the operators come last, from {@link PrattFolder}.
 */
final class PrattLexer {

    private enum Mode {
        TEMPLATE,
        PREDICATE,
        STATEMENT,
        VALUE,
        FUNCTION,
        QUOTED
    }

    /** The tokens that mean something in the value of a statement of an init block. */
    private static final Set<TokenType> VALUE_TOKENS = EnumSet.of(
            TokenType.functionStart, TokenType.functionEnd, TokenType.unaryOperator, TokenType.chainOperator,
            TokenType.otherOperator, TokenType.whiteSpace, TokenType.numericValue, TokenType.booleanValue,
            TokenType.singleQuote, TokenType.doubleQuote, TokenType.initFunctionEnd);

    /** What the value of a statement may start with. */
    private static final List<TokenType> VALUE_STARTS = List.of(
            TokenType.functionStart, TokenType.singleQuote, TokenType.doubleQuote, TokenType.numericValue,
            TokenType.booleanValue);

    /** A number in a list: digits, with a decimal part. */
    private static final Pattern LIST_NUMBER = Pattern.compile("\\d+(\\.\\d+)?");

    private static final String[] ASCII = new String[128];

    static {
        for (char c = 0; c < ASCII.length; c++) {
            ASCII[c] = String.valueOf(c);
        }
    }

    private final String expression;
    private final int length;
    private final boolean allowEscape;
    /** The mode outside functions, quotes and values: {@code TEMPLATE}, {@code PREDICATE} or {@code STATEMENT}. */
    private final Mode base;
    private final PrattNodeBuilder builder;

    private Mode mode;
    // in QUOTED mode: the quote that ends it, and whether functions may be embedded
    private char quote;
    private boolean embeddedFunctions;

    // where the next token starts, and where the last one started
    private int position;
    private int previousIndex;

    // the current token; its index is not always where it starts (see numberToken and escapeToken)
    private TokenType type;
    private String text;
    private int tokenIndex;
    private int tokenLength;

    private PrattLexer(String expression, Mode base, boolean allowEscape, PrattNodeBuilder builder) {
        this.expression = expression;
        this.length = expression.length();
        this.allowEscape = allowEscape;
        this.base = base;
        this.mode = base;
        this.builder = builder;
    }

    /**
     * Reads the text into the nodes at the top level, with the functions, quoted texts and groups already holding their
     * children, but the operators not yet holding their operands.
     */
    static List<SimpleNode> lex(
            String expression, boolean predicate, boolean allowEscape, boolean skipFileFunctions,
            Map<String, Expression> cacheExpression) {
        PrattNodeBuilder builder = new PrattNodeBuilder(predicate, skipFileFunctions, cacheExpression);
        PrattLexer lexer
                = new PrattLexer(expression, predicate ? Mode.PREDICATE : Mode.TEMPLATE, allowEscape, builder);
        if (predicate) {
            lexer.predicate();
        } else {
            lexer.template();
        }
        return builder.finish();
    }

    /**
     * Reads the text of an init block, which is what is between <code>$init{</code> and <code>}init$</code>, into the
     * nodes at the top level. Names, := and ~:= and the parts of the values are all side by side.
     */
    static List<SimpleNode> lexInitBlock(
            String text, boolean allowEscape, boolean skipFileFunctions, Map<String, Expression> cacheExpression) {
        PrattNodeBuilder builder = new PrattNodeBuilder(false, skipFileFunctions, cacheExpression);
        new PrattLexer(text, Mode.STATEMENT, allowEscape, builder).initBlock();
        return builder.finish();
    }

    // --------------------------------------------------------------
    // grammar
    // --------------------------------------------------------------

    private void initBlock() {
        // the first token is kept, whatever it is
        next();
        while (type != TokenType.eol) {
            statement();
        }
    }

    /** {@code $name := value;} or {@code $name ~:= value;}, with whatever is in front of the name skipped. */
    private void statement() {
        while (type != TokenType.initVariable && type != TokenType.eol) {
            read();
        }
        if (type == TokenType.eol) {
            return;
        }
        // the $ of the name, which the builder gets a second time when it is the first token of the block
        emit();
        while (type != TokenType.whiteSpace && type != TokenType.eol) {
            next();
        }
        // one whitespace in front of the operator, and any number after it
        expect(TokenType.whiteSpace);
        next();
        expect(TokenType.initOperator);
        passOperator();
        if (!VALUE_STARTS.contains(type)) {
            throw new SimpleParserException(
                    "expected any symbol " + VALUE_STARTS + " but was " + type, previousIndex);
        }
        // the value is not checked here: it ends at a ; at the end of a line, which is dropped, or at the end
        mode = Mode.VALUE;
        while (type != TokenType.eol && type != TokenType.initFunctionEnd) {
            read();
            if (type != TokenType.eol && type != TokenType.initFunctionEnd) {
                emit();
            }
        }
        mode = base;
    }

    private void template() {
        next();
        while (type != TokenType.eol) {
            while (type != TokenType.functionStart && type != TokenType.functionEnd && type != TokenType.eol
                    && type != TokenType.otherOperator && type != TokenType.chainOperator) {
                next();
            }
            if (type == TokenType.functionStart) {
                function();
            }
            if (type == TokenType.chainOperator) {
                chain();
            }
            if (type == TokenType.otherOperator) {
                elvis();
            }
            // this takes the token after a chain and its whitespace without looking at it, as the classic parser does
            next();
        }
    }

    private void predicate() {
        next();
        while (type != TokenType.eol) {
            switch (type) {
                case singleQuote, doubleQuote -> quoted(true);
                case functionStart -> function();
                case unaryOperator -> unary();
                case binaryOperator -> binary();
                case ternaryOperator -> ternary();
                case chainOperator -> chain();
                case otherOperator -> elvis();
                case logicalOperator -> logical();
                case groupStart, groupEnd -> group();
                case booleanValue, whiteSpace -> {
                    // allowed on their own
                }
                default -> throw new SimpleParserException(
                        SimpleSyntaxHints.unexpectedToken(expression, previousIndex), previousIndex);
            }
            next();
        }
    }

    /** From the start of a function to its closing brace, which is the current token afterwards. */
    private void function() {
        mode = Mode.FUNCTION;
        int depth = 1;
        while (depth > 0) {
            next();
            if (type == TokenType.functionStart) {
                depth++;
            } else if (type == TokenType.functionEnd) {
                depth--;
            } else if (type == TokenType.eol) {
                expect(TokenType.functionEnd);
            }
        }
        mode = base;
    }

    /** From an opening quote to the closing one, which is the current token afterwards. */
    private void quoted(boolean functions) {
        TokenType closing = type;
        quote = text.charAt(0);
        embeddedFunctions = functions;
        mode = Mode.QUOTED;
        do {
            next();
        } while (type != closing && type != TokenType.eol);
        mode = base;
        expect(closing);
    }

    private boolean isQuote() {
        return type == TokenType.singleQuote || type == TokenType.doubleQuote;
    }

    /** The value of an operator that takes any kind of value: false when the current token is none. */
    private boolean value() {
        switch (type) {
            case singleQuote, doubleQuote -> quoted(true);
            case functionStart -> function();
            case numericValue, booleanValue, nullValue -> {
                // one token
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /** After the value of an operator there is whitespace, the end of a group, or the end of the text. */
    private void afterValue() {
        next();
        if (type != TokenType.eol && type != TokenType.groupEnd) {
            expect(TokenType.whiteSpace);
        }
    }

    /** The operator, which is the current token, and the whitespace after it. */
    private void passOperator() {
        next();
        expect(TokenType.whiteSpace);
        skipWhiteSpace();
    }

    private void chain() {
        ChainOperatorType operator = ChainOperatorType.asOperator(text);
        passOperator();
        if (!value()) {
            throw new SimpleParserException(
                    SimpleSyntaxHints.unsupportedOperand("Chain", operator, expression, tokenIndex), tokenIndex);
        }
        if (base == Mode.PREDICATE) {
            afterValue();
        } else {
            next();
            if (type != TokenType.eol) {
                // unlike the other operators, all of the whitespace is taken
                expect(TokenType.whiteSpace);
                skipWhiteSpace();
            }
        }
    }

    private void elvis() {
        OtherOperatorType operator = OtherOperatorType.asOperator(text);
        passOperator();
        if (!value()) {
            throw new SimpleParserException(
                    SimpleSyntaxHints.unsupportedOperand("Other", operator, expression, tokenIndex), tokenIndex);
        }
        afterValue();
    }

    private void ternary() {
        passOperator();
        if (!value()) {
            throw new SimpleParserException(
                    SimpleSyntaxHints.unsupportedOperand("Ternary", "?:", expression, tokenIndex), tokenIndex);
        }
        afterValue();
    }

    private void unary() {
        // ! and not are written in front of what they negate, which the next round of the grammar reads
        if (!"!".equals(text) && !"not".equals(text)) {
            next();
            expect(TokenType.whiteSpace);
        }
    }

    private void binary() {
        BinaryOperatorType operator = BinaryOperatorType.asOperator(text);
        passOperator();

        // the kinds of value the operator takes on its right hand side
        BinaryOperatorType.ParameterType[] types = BinaryOperatorType.supportedParameterTypes(operator);
        boolean any = types == null || types.length == 0;
        boolean literalWithFunctions = any;
        boolean literal = false;
        boolean function = any;
        boolean number = any;
        boolean bool = any;
        boolean nul = any;
        boolean minus = any;
        if (!any) {
            for (BinaryOperatorType.ParameterType parameterType : types) {
                literal |= parameterType.isLiteralSupported();
                literalWithFunctions |= parameterType.isLiteralWithFunctionSupport();
                function |= parameterType.isFunctionSupport();
                number |= parameterType.isNumericValueSupported();
                bool |= parameterType.isBooleanValueSupported();
                nul |= parameterType.isNullValueSupported();
                minus |= parameterType.isMinusValueSupported();
            }
        }

        boolean found;
        if ((operator == BinaryOperatorType.IN || operator == BinaryOperatorType.NOT_IN) && type == TokenType.groupStart) {
            list();
            found = true;
        } else if (isQuote() && (literalWithFunctions || literal)) {
            quoted(literalWithFunctions);
            found = true;
        } else {
            found = function && type == TokenType.functionStart
                    || number && type == TokenType.numericValue
                    || bool && type == TokenType.booleanValue
                    || nul && type == TokenType.nullValue;
            if (found && type == TokenType.functionStart) {
                function();
            } else if (!found && minus) {
                // the token is skipped without a check that it is a minus sign, so that == v2 is accepted
                next();
                found = type == TokenType.numericValue;
            }
        }
        if (!found) {
            String forms = SimpleSyntaxHints.valueForms(literal || literalWithFunctions, number, bool, nul, function);
            throw new SimpleParserException(
                    SimpleSyntaxHints.unsupportedOperand("Binary", operator, expression, tokenIndex, forms), tokenIndex);
        }
        afterValue();
    }

    private void logical() {
        LogicalOperatorType operator = LogicalOperatorType.asOperator(text);
        passOperator();

        // the right hand side may be negated
        if (type == TokenType.unaryOperator && "!".equals(text)) {
            next();
        } else if (type == TokenType.unaryOperator && "not".equals(text)) {
            passOperator();
        }
        // or it is a group, which the grammar takes from here
        if (type == TokenType.groupStart) {
            if (!"(".equals(text)) {
                throw new SimpleParserException(SimplePredicateParser.BRACKETS_HINT, tokenIndex);
            }
            return;
        }
        if (!value()) {
            throw new SimpleParserException(
                    SimpleSyntaxHints.unsupportedOperand("Logical", operator, expression, tokenIndex), tokenIndex);
        }
        afterValue();
    }

    private void group() {
        if ("[".equals(text) || "]".equals(text)) {
            // the brackets of a list are read by list, so these are somewhere else
            throw new SimpleParserException(SimplePredicateParser.BRACKETS_HINT, tokenIndex);
        }
        if (type == TokenType.groupEnd) {
            afterValue();
        }
    }

    /** The values of in and !in, in parentheses or brackets, separated by commas. */
    private void list() {
        int start = tokenIndex;
        String open = text;
        String close = "[".equals(open) ? "]" : ")";
        next();
        skipWhiteSpace();
        if (type == TokenType.groupEnd) {
            // an empty list
            listEnd(start, open, close);
            return;
        }
        while (true) {
            // a number holds the comma that follows it, as in 1,2, so it says whether one was taken
            boolean comma = listItem(start, open, close);
            next();
            skipWhiteSpace();
            if (!comma && type == TokenType.groupEnd) {
                listEnd(start, open, close);
                return;
            } else if (!comma && ",".equals(text)) {
                comma = true;
                next();
                skipWhiteSpace();
            } else if (!comma && type != TokenType.eol) {
                throw new SimpleParserException(
                        "The values in a list are separated by commas, such as ('DK', 'SE') or (1, 2): a comma is missing",
                        tokenIndex);
            }
            if (type == TokenType.eol) {
                throw new SimpleParserException(open + " has no ending " + close + " to close the list", start);
            }
            if (comma && (type == TokenType.groupEnd || ",".equals(text))) {
                throw new SimpleParserException("A comma in a list must be followed by a value", tokenIndex);
            }
        }
    }

    private void skipWhiteSpace() {
        while (type == TokenType.whiteSpace) {
            next();
        }
    }

    private void listEnd(int start, String open, String close) {
        if (!close.equals(text)) {
            throw new SimpleParserException(open + " has no ending " + close + " to close the list", start);
        }
    }

    /** One value of a list. Returns whether the value took the comma after it, which a number does. */
    private boolean listItem(int start, String open, String close) {
        if (type == TokenType.minusValue) {
            // a negative number: the minus sign is written directly in front of the digits
            next();
            if (type != TokenType.numericValue) {
                throw new SimpleParserException(listHint(start, open, close), tokenIndex);
            }
            return listNumber();
        }
        if (type == TokenType.numericValue) {
            return listNumber();
        }
        // a number was handled above, so this is any other value
        if (value()) {
            return false;
        }
        if (type == TokenType.eol) {
            throw new SimpleParserException(open + " has no ending " + close + " to close the list", start);
        }
        throw new SimpleParserException(listHint(start, open, close), tokenIndex);
    }

    /** A comma is read as part of a number, as a decimal separator: in a list it separates the numbers. */
    private boolean listNumber() {
        String[] parts = text.split(",", -1);
        for (int i = 0; i < parts.length; i++) {
            boolean last = i == parts.length - 1;
            if (parts[i].isEmpty() && !last) {
                throw new SimpleParserException("A comma in a list must be followed by a value", tokenIndex);
            }
            if (!parts[i].isEmpty() && !LIST_NUMBER.matcher(parts[i]).matches()) {
                throw new SimpleParserException(parts[i] + " in a list is not a number", tokenIndex);
            }
        }
        return text.endsWith(",");
    }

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

    private void expect(TokenType expected) {
        if (type == expected) {
            return;
        }
        // the previous index is where the problem is
        String hint = "";
        if (expected == TokenType.functionEnd && type == TokenType.eol) {
            hint = ": missing } to close the function";
        } else if (expected == TokenType.whiteSpace && type == TokenType.singleQuote) {
            hint = ": a literal that contains a single quote must be written with double quotes, e.g. \"it's\"";
        } else if (expected == TokenType.whiteSpace) {
            // a method or arithmetic after the closing brace of a function, rather than a missing space
            String after = SimpleSyntaxHints.afterFunction(expression, previousIndex);
            if (after == null) {
                after = SimpleSyntaxHints.arithmeticAfter(expression, previousIndex);
            }
            hint = after != null ? ": " + after : ": operators and values must be separated by a space";
        }
        throw new SimpleParserException("expected symbol " + expected + " but was " + type + hint, previousIndex);
    }

    // --------------------------------------------------------------
    // tokens
    // --------------------------------------------------------------

    /** Reads the token at the position, the way the mode says, and hands it to the builder. */
    private void next() {
        read();
        if (type != TokenType.eol) {
            emit();
        }
    }

    /** Hands the current token to the builder. */
    private void emit() {
        builder.token(type, text, tokenIndex);
    }

    /** Reads the token at the position, the way the mode says. */
    private void read() {
        if (position >= length) {
            type = TokenType.eol;
            text = null;
            tokenIndex = position;
            return;
        }
        if (mode == Mode.QUOTED) {
            quotedToken();
        } else if (mode == Mode.VALUE) {
            valueToken();
        } else {
            codeToken();
        }
        previousIndex = position;
        position += tokenLength;
    }

    private void valueToken() {
        char c = expression.charAt(position);
        if (c != '\\') {
            codeToken();
            if (VALUE_TOKENS.contains(type)) {
                return;
            }
        }
        characterToken(c);
    }

    private void quotedToken() {
        char c = expression.charAt(position);
        if (c == quote) {
            token(c == '\'' ? TokenType.singleQuote : TokenType.doubleQuote, ASCII[c]);
        } else if (!embeddedFunctions || !functionToken(c)) {
            characterToken(c);
        }
    }

    private boolean functionToken(char c) {
        if (c == '}') {
            token(TokenType.functionEnd, "}");
            return true;
        }
        return c == '$' && (word(TokenType.functionStart, "${") || word(TokenType.functionStart, "$simple{"));
    }

    /**
     * The token in all modes but QUOTED. In an init block there are more, which are tried last. Where several tokens
     * start with the same character, the longer ones are tried first.
     */
    private void codeToken() {
        char c = expression.charAt(position);
        if (Character.isDigit(c)) {
            numberToken();
            return;
        }
        boolean predicate = base == Mode.PREDICATE;
        boolean found = switch (c) {
            case '$', '}' -> functionToken(c);
            case ' ', '\t', '\n', '\r' -> token(TokenType.whiteSpace, ASCII[c]);
            case '\'' -> token(TokenType.singleQuote, "'");
            case '"' -> token(TokenType.doubleQuote, "\"");
            case '\\' -> escapeToken();
            case 't' -> word(TokenType.booleanValue, "true");
            case 'f' -> word(TokenType.booleanValue, "false");
            case 'n' -> word(TokenType.nullValue, "null") || binaryToken("not is") || binaryToken("not contains")
                    || binaryToken("not regex") || binaryToken("not in") || binaryToken("not range")
                    || predicate && (negates("not ${") || negates("not (")) && token(TokenType.unaryOperator, "not");
            case '=' -> binaryToken("==~") || binaryToken("==") || binaryToken("=~");
            case '>' -> binaryToken(">=") || binaryToken(">");
            case '<' -> binaryToken("<=") || binaryToken("<");
            case '!' -> binaryToken("!=~") || binaryToken("!=") || binaryToken("!is")
                    || binaryToken("!containsIgnoreCase") || binaryToken("!contains") || binaryToken("!~~")
                    || binaryToken("!~") || binaryToken("!regex") || binaryToken("!in") || binaryToken("!range")
                    || binaryToken("!startsWith") || binaryToken("!endsWith") || binaryToken("!equalsIgnoreCase")
                    || binaryToken("!equals")
                    || predicate && (negates("!${") || negates("!(")) && token(TokenType.unaryOperator, "!");
            case 'i' -> binaryToken("is") || binaryToken("in");
            case 'c' -> binaryToken("containsIgnoreCase") || binaryToken("contains");
            case '~' -> binaryToken("~~") || infix(TokenType.chainOperator, "~>");
            case 'r' -> binaryToken("regex") || binaryToken("range");
            case 's' -> binaryToken("startsWith") || binaryToken("starts with");
            case 'e' -> binaryToken("endsWith") || binaryToken("ends with") || binaryToken("equalsIgnoreCase")
                    || binaryToken("equals");
            case '?' -> infix(TokenType.otherOperator, "?:") || infix(TokenType.chainOperator, "?~>")
                    || infix(TokenType.ternaryOperator, "?");
            case ':' -> infix(TokenType.ternaryOperator, ":");
            case '+' -> postfix("++");
            case '-' -> postfix("--") || token(TokenType.minusValue, "-");
            case '&' -> word(TokenType.logicalOperator, "&&");
            case '|' -> word(TokenType.logicalOperator, "||");
            case 'a' -> predicate && infix(TokenType.logicalOperator, "and");
            case 'o' -> predicate && infix(TokenType.logicalOperator, "or");
            case '(', '[' -> predicate && opensGroup() && token(TokenType.groupStart, ASCII[c]);
            case ')', ']' -> predicate && closesGroup() && token(TokenType.groupEnd, ASCII[c]);
            default -> false;
        };
        if (!found && !(base == Mode.STATEMENT && initToken(c))) {
            characterToken(c);
        }
    }

    /** The tokens only an init block has. */
    private boolean initToken(char c) {
        return switch (c) {
            case '$' -> token(TokenType.initVariable, "$");
            case ':' -> word(TokenType.initOperator, ":=");
            case '~' -> word(TokenType.initOperator, "~:=");
            case ';' -> word(TokenType.initFunctionEnd, ";\n");
            default -> false;
        };
    }

    private boolean token(TokenType tokenType, String value) {
        type = tokenType;
        text = value;
        tokenIndex = position;
        tokenLength = value.length();
        return true;
    }

    private void characterToken(char c) {
        token(TokenType.character, c < ASCII.length ? ASCII[c] : String.valueOf(c));
    }

    /** Digits, with dots and commas after the first one. The index of this token is the position after it. */
    private void numberToken() {
        int end = position + 1;
        while (end < length) {
            char c = expression.charAt(end);
            if (!Character.isDigit(c) && c != '.' && c != ',') {
                break;
            }
            end++;
        }
        token(TokenType.numericValue, expression.substring(position, end));
        tokenIndex = end;
    }

    /**
     * A backslash. With escapes allowed and something after it, it is a character whose index is the position after the
     * backslash: a new line, tab, carriage return or brace takes both characters, before anything else the backslash is
     * itself and the next character is read on its own.
     */
    private boolean escapeToken() {
        if (!allowEscape || position >= length - 1) {
            return token(TokenType.escape, "\\");
        }
        String escaped = switch (expression.charAt(position + 1)) {
            case 'n' -> "\n";
            case 't' -> "\t";
            case 'r' -> "\r";
            case '}' -> "}";
            default -> null;
        };
        token(TokenType.character, escaped != null ? escaped : "\\");
        tokenIndex = position + 1;
        tokenLength = escaped != null ? 2 : 1;
        return true;
    }

    /** A token that is found wherever it is written. */
    private boolean word(TokenType tokenType, String value) {
        return expression.startsWith(value, position) && token(tokenType, value);
    }

    private boolean binaryToken(String value) {
        return infix(TokenType.binaryOperator, value);
    }

    /** An operator between two operands: a space on both sides, and something after the second one. */
    private boolean infix(TokenType tokenType, String value) {
        int end = position + value.length();
        return position >= 2 && end < length - 1
                && expression.charAt(position - 1) == ' ' && expression.charAt(end) == ' '
                && word(tokenType, value);
    }

    /** {@code ++} and {@code --}: after a closing brace, and before a space or nothing but blank text. */
    private boolean postfix(String value) {
        int end = position + value.length();
        return position >= 1 && expression.charAt(position - 1) == '}'
                && word(TokenType.unaryOperator, value)
                && (end < length && expression.charAt(end) == ' ' || blankFrom(end));
    }

    private boolean blankFrom(int start) {
        for (int i = start; i < length; i++) {
            if (!Character.isWhitespace(expression.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /** Whether a {@code !} or {@code not}, written as the given start of the text, negates what follows it. */
    private boolean negates(String start) {
        if (!expression.startsWith(start, position)) {
            return false;
        }
        if (position == 0) {
            return true;
        }
        char before = expression.charAt(position - 1);
        return Character.isWhitespace(before) || before == '(';
    }

    private boolean opensGroup() {
        if (position == 0) {
            return true;
        }
        char before = expression.charAt(position - 1);
        return Character.isWhitespace(before) || before == '(' || before == '!';
    }

    private boolean closesGroup() {
        if (position == length - 1) {
            return true;
        }
        char after = expression.charAt(position + 1);
        return Character.isWhitespace(after) || after == ')' || after == ']';
    }
}
