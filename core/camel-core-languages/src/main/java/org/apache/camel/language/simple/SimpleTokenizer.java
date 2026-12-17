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

import org.apache.camel.language.simple.types.SimpleToken;
import org.apache.camel.language.simple.types.SimpleTokenType;
import org.apache.camel.language.simple.types.TokenType;
import org.apache.camel.util.ObjectHelper;

/**
 * Tokenizer to create {@link SimpleToken} from the input.
 */
public class SimpleTokenizer {

    private static final String NOT_OPERATOR = "!";
    private static final String NOT_WORD = "not";

    private boolean notOperator;

    // keep this number in sync with tokens list
    private static final int NUMBER_OF_TOKENS = 70;

    private static final SimpleTokenType[] KNOWN_TOKENS = new SimpleTokenType[NUMBER_OF_TOKENS];

    // optimize to be able to quick check for start functions
    private static final String[] FUNCTION_START = new String[] { "${", "$simple{" };
    // optimize to be able to quick check for end function
    private static final String FUNCTION_END = "}";

    static {
        // add known tokens
        KNOWN_TOKENS[0] = new SimpleTokenType(TokenType.functionStart, FUNCTION_START[0]);
        KNOWN_TOKENS[1] = new SimpleTokenType(TokenType.functionStart, FUNCTION_START[1]);
        KNOWN_TOKENS[2] = new SimpleTokenType(TokenType.functionEnd, FUNCTION_END);
        KNOWN_TOKENS[3] = new SimpleTokenType(TokenType.whiteSpace, " ");
        KNOWN_TOKENS[4] = new SimpleTokenType(TokenType.whiteSpace, "\t");
        KNOWN_TOKENS[5] = new SimpleTokenType(TokenType.whiteSpace, "\n");
        KNOWN_TOKENS[6] = new SimpleTokenType(TokenType.whiteSpace, "\r");
        KNOWN_TOKENS[7] = new SimpleTokenType(TokenType.singleQuote, "'");
        KNOWN_TOKENS[8] = new SimpleTokenType(TokenType.doubleQuote, "\"");
        KNOWN_TOKENS[9] = new SimpleTokenType(TokenType.booleanValue, "true");
        KNOWN_TOKENS[10] = new SimpleTokenType(TokenType.booleanValue, "false");
        KNOWN_TOKENS[11] = new SimpleTokenType(TokenType.nullValue, "null");
        KNOWN_TOKENS[12] = new SimpleTokenType(TokenType.escape, "\\");

        // binary operators
        // a regex that matches the whole value, as in Groovy (CAMEL-28474)
        KNOWN_TOKENS[13] = new SimpleTokenType(TokenType.binaryOperator, "==~");
        KNOWN_TOKENS[14] = new SimpleTokenType(TokenType.binaryOperator, "==");
        KNOWN_TOKENS[15] = new SimpleTokenType(TokenType.binaryOperator, "=~");
        KNOWN_TOKENS[16] = new SimpleTokenType(TokenType.binaryOperator, ">=");
        KNOWN_TOKENS[17] = new SimpleTokenType(TokenType.binaryOperator, "<=");
        KNOWN_TOKENS[18] = new SimpleTokenType(TokenType.binaryOperator, ">");
        KNOWN_TOKENS[19] = new SimpleTokenType(TokenType.binaryOperator, "<");
        KNOWN_TOKENS[20] = new SimpleTokenType(TokenType.binaryOperator, "!=~");
        KNOWN_TOKENS[21] = new SimpleTokenType(TokenType.binaryOperator, "!=");
        KNOWN_TOKENS[22] = new SimpleTokenType(TokenType.binaryOperator, "not is");
        KNOWN_TOKENS[23] = new SimpleTokenType(TokenType.binaryOperator, "!is");
        KNOWN_TOKENS[24] = new SimpleTokenType(TokenType.binaryOperator, "is");
        KNOWN_TOKENS[25] = new SimpleTokenType(TokenType.binaryOperator, "not contains"); // deprecated
        KNOWN_TOKENS[26] = new SimpleTokenType(TokenType.binaryOperator, "!containsIgnoreCase");
        KNOWN_TOKENS[27] = new SimpleTokenType(TokenType.binaryOperator, "!contains");
        KNOWN_TOKENS[28] = new SimpleTokenType(TokenType.binaryOperator, "containsIgnoreCase");
        KNOWN_TOKENS[29] = new SimpleTokenType(TokenType.binaryOperator, "contains");
        KNOWN_TOKENS[30] = new SimpleTokenType(TokenType.binaryOperator, "!~~");
        // the negation of =~, as in Perl and Ruby (CAMEL-28474)
        KNOWN_TOKENS[31] = new SimpleTokenType(TokenType.binaryOperator, "!~");
        KNOWN_TOKENS[32] = new SimpleTokenType(TokenType.binaryOperator, "~~"); // deprecated
        KNOWN_TOKENS[33] = new SimpleTokenType(TokenType.binaryOperator, "not regex"); // deprecated
        KNOWN_TOKENS[34] = new SimpleTokenType(TokenType.binaryOperator, "!regex");
        KNOWN_TOKENS[35] = new SimpleTokenType(TokenType.binaryOperator, "regex");
        KNOWN_TOKENS[36] = new SimpleTokenType(TokenType.binaryOperator, "not in");
        KNOWN_TOKENS[37] = new SimpleTokenType(TokenType.binaryOperator, "!in");
        KNOWN_TOKENS[38] = new SimpleTokenType(TokenType.binaryOperator, "in");
        KNOWN_TOKENS[39] = new SimpleTokenType(TokenType.binaryOperator, "not range"); // deprecated
        KNOWN_TOKENS[40] = new SimpleTokenType(TokenType.binaryOperator, "!range");
        KNOWN_TOKENS[41] = new SimpleTokenType(TokenType.binaryOperator, "range");
        KNOWN_TOKENS[42] = new SimpleTokenType(TokenType.binaryOperator, "startsWith");
        KNOWN_TOKENS[43] = new SimpleTokenType(TokenType.binaryOperator, "starts with");
        KNOWN_TOKENS[44] = new SimpleTokenType(TokenType.binaryOperator, "!startsWith");
        KNOWN_TOKENS[45] = new SimpleTokenType(TokenType.binaryOperator, "endsWith");
        KNOWN_TOKENS[46] = new SimpleTokenType(TokenType.binaryOperator, "ends with");
        KNOWN_TOKENS[47] = new SimpleTokenType(TokenType.binaryOperator, "!endsWith");
        KNOWN_TOKENS[48] = new SimpleTokenType(TokenType.binaryOperator, "!equalsIgnoreCase");
        KNOWN_TOKENS[49] = new SimpleTokenType(TokenType.binaryOperator, "!equals");
        KNOWN_TOKENS[50] = new SimpleTokenType(TokenType.binaryOperator, "equalsIgnoreCase");
        KNOWN_TOKENS[51] = new SimpleTokenType(TokenType.binaryOperator, "equals");

        // other operators
        KNOWN_TOKENS[52] = new SimpleTokenType(TokenType.otherOperator, "?:");

        // chain operators
        KNOWN_TOKENS[53] = new SimpleTokenType(TokenType.chainOperator, "~>");
        KNOWN_TOKENS[54] = new SimpleTokenType(TokenType.chainOperator, "?~>");

        // unary operators
        KNOWN_TOKENS[55] = new SimpleTokenType(TokenType.unaryOperator, "++");
        KNOWN_TOKENS[56] = new SimpleTokenType(TokenType.unaryOperator, "--");

        // logical operators
        KNOWN_TOKENS[57] = new SimpleTokenType(TokenType.logicalOperator, "&&");
        KNOWN_TOKENS[58] = new SimpleTokenType(TokenType.logicalOperator, "||");
        // and, or and not as Python and SQL write them, only offered to a predicate (CAMEL-28474)
        KNOWN_TOKENS[59] = new SimpleTokenType(TokenType.logicalOperator, "and");
        KNOWN_TOKENS[60] = new SimpleTokenType(TokenType.logicalOperator, "or");

        // ternary operators
        KNOWN_TOKENS[61] = new SimpleTokenType(TokenType.ternaryOperator, "?");
        KNOWN_TOKENS[62] = new SimpleTokenType(TokenType.ternaryOperator, ":");

        //binary operator
        // it is added as the last item because unary -- has the priority
        // if unary not found it is highly possible - operator is run into.
        KNOWN_TOKENS[63] = new SimpleTokenType(TokenType.minusValue, "-");

        // the ! that negates a predicate, last so every operator that starts with one (!=, !contains, ...)
        // is matched first, and only offered to a predicate (CAMEL-24984)
        KNOWN_TOKENS[64] = new SimpleTokenType(TokenType.unaryOperator, "!");
        KNOWN_TOKENS[65] = new SimpleTokenType(TokenType.unaryOperator, "not");

        // the parentheses that group a part of a predicate, only offered to a predicate (CAMEL-28468)
        KNOWN_TOKENS[66] = new SimpleTokenType(TokenType.groupStart, "(");
        KNOWN_TOKENS[67] = new SimpleTokenType(TokenType.groupEnd, ")");
        // the brackets of a list after in and !in, as Groovy and Python write it: in ['DK', 'SE'] (CAMEL-28474)
        KNOWN_TOKENS[68] = new SimpleTokenType(TokenType.groupStart, "[");
        KNOWN_TOKENS[69] = new SimpleTokenType(TokenType.groupEnd, "]");
    }

    /**
     * Does the expression include a simple function.
     *
     * @param  expression the expression
     * @return            <code>true</code> if one or more simple functions are included in the expression
     */
    public static boolean hasFunctionStartToken(String expression) {
        if (expression != null) {
            return expression.contains(FUNCTION_START[0]) || expression.contains(FUNCTION_START[1]);
        }
        return false;
    }

    /**
     * Does the expression include any escape tokens.
     *
     * @param  expression the expression
     * @return            <code>true</code> if one or more escape tokens are included in the expression
     */
    public static boolean hasEscapeToken(String expression) {
        if (expression != null) {
            return expression.contains("\\n") || expression.contains("\\t") || expression.contains("\\r")
                    || expression.contains("\\}");
        }
        return false;
    }

    /**
     * Whether a {@code !} in front of a function negates it. Only a predicate parser turns this on: in an expression a
     * {@code !} is ordinary text, as in {@code Hello ${body}!}, and must never become an operator (CAMEL-24984).
     */
    public void setNotOperator(boolean notOperator) {
        this.notOperator = notOperator;
    }

    /**
     * Create the next token
     *
     * @param  expression  the input expression
     * @param  index       the current index
     * @param  allowEscape whether to allow escapes
     * @param  filter      defines the accepted token types to be returned (character is always used as fallback)
     * @return             the created token, will always return a token
     */
    public SimpleToken nextToken(String expression, int index, boolean allowEscape, TokenType... filter) {
        return doNextToken(expression, index, allowEscape, filter);
    }

    /**
     * Create the next token
     *
     * @param  expression  the input expression
     * @param  index       the current index
     * @param  allowEscape whether to allow escapes
     * @return             the created token will always return a token
     */
    public SimpleToken nextToken(String expression, int index, boolean allowEscape) {
        return doNextToken(expression, index, allowEscape);
    }

    private SimpleToken doNextToken(String expression, int index, boolean allowEscape, TokenType... filters) {
        boolean numericAllowed = acceptType(TokenType.numericValue, filters);
        if (numericAllowed) {
            // is it a numeric value
            StringBuilder sb = new StringBuilder(256);
            index = repositionIndex(expression, index, sb);
            if (!sb.isEmpty()) {
                return new SimpleToken(new SimpleTokenType(TokenType.numericValue, sb.toString()), index);
            }
        }

        boolean escapeAllowed = allowEscape && acceptType(TokenType.escape, filters);
        if (escapeAllowed) {
            char ch = expression.charAt(index);
            boolean escaped = '\\' == ch;
            if (escaped && index < expression.length() - 1) {
                return fromEscaped(expression, index, ch);
            }
        }

        // it could be any of the known tokens
        String text = expression.substring(index);
        for (int i = 0; i < NUMBER_OF_TOKENS; i++) {
            SimpleTokenType token = KNOWN_TOKENS[i];
            if (!notOperator && isPredicateOnly(token)) {
                // a predicate parser enables them; in an expression a ! or a parenthesis is text, as in "Hello World!"
                continue;
            }
            if (acceptType(token.getType(), filters)
                    && acceptToken(token, text, expression, index)) {
                onToken(token, index);
                return new SimpleToken(token, index);
            }
        }

        SimpleToken custom = customToken(expression, index, allowEscape, filters);
        if (custom != null) {
            onToken(custom.getType(), index);
            return custom;
        }

        // fallback and create a character token
        char ch = expression.charAt(index);
        return new SimpleToken(new SimpleTokenType(TokenType.character, String.valueOf(ch)), index);
    }

    protected SimpleToken customToken(String expression, int index, boolean allowEscape, TokenType... filters) {
        return null;
    }

    protected void onToken(SimpleTokenType token, int index) {
        // noop
    }

    private static int repositionIndex(String expression, int index, StringBuilder sb) {
        boolean digit = true;
        while (digit && index < expression.length()) {
            digit = Character.isDigit(expression.charAt(index));
            if (digit) {
                char ch = expression.charAt(index);
                sb.append(ch);
                index++;
                continue;
            }
            // is it a dot or comma as part of a floating point number
            boolean decimalSeparator = '.' == expression.charAt(index) || ',' == expression.charAt(index);
            if (decimalSeparator && !sb.isEmpty()) {
                char ch = expression.charAt(index);
                sb.append(ch);
                index++;
                // assume its still a digit
                digit = true;
                continue;
            }
        }
        return index;
    }

    private static SimpleToken fromEscaped(String expression, int index, char ch) {
        StringBuilder sb = new StringBuilder(256);

        // grab next character to escape
        char next = expression.charAt(++index);
        // special for new line, tabs and carriage return
        boolean special = false;
        if ('n' == next) {
            sb.append("\n");
            special = true;
        } else if ('t' == next) {
            sb.append("\t");
            special = true;
        } else if ('r' == next) {
            sb.append("\r");
            special = true;
        } else if ('}' == next) {
            sb.append("}");
            special = true;
        } else {
            // not special just a regular character
            sb.append(ch);
        }

        // force 2 as length if special
        return new SimpleToken(new SimpleTokenType(TokenType.character, sb.toString()), index, special ? 2 : 1);
    }

    protected static boolean acceptType(TokenType type, TokenType... filters) {
        if (filters == null || filters.length == 0) {
            return true;
        }
        for (TokenType filter : filters) {
            if (type == filter) {
                return true;
            }
        }
        return false;
    }

    protected static boolean acceptToken(SimpleTokenType token, String text, String expression, int index) {
        if (token.isUnary() && text.startsWith(token.getValue())) {
            return evalUnary(token, text, expression, index);
        }
        if (token.isBinary()) {
            return evalBinary(token, text, expression, index);
        }
        if (token.isOther()) {
            return evalOther(token, text, expression, index);
        }
        if (token.isTernary()) {
            return evalTernary(token, text, expression, index);
        }
        if (token.isChain()) {
            // like the other infix operators, so text such as A~>B is not a chain
            return evalSurroundedBySpace(token, text, expression, index);
        }
        if (token.isGroupStart() || token.isGroupEnd()) {
            return evalGroup(token, text, expression, index);
        }
        if (token.isLogical() && Character.isLetter(token.getValue().charAt(0))) {
            // and, or: a word, so like the infix operators it must be surrounded by spaces
            return evalSurroundedBySpace(token, text, expression, index);
        }

        return text.startsWith(token.getValue());
    }

    private static boolean evalBinary(SimpleTokenType token, String text, String expression, int index) {
        return evalSurroundedBySpace(token, text, expression, index);
    }

    private static boolean evalOther(SimpleTokenType token, String text, String expression, int index) {
        return evalSurroundedBySpace(token, text, expression, index);
    }

    private static boolean evalTernary(SimpleTokenType token, String text, String expression, int index) {
        return evalSurroundedBySpace(token, text, expression, index);
    }

    /**
     * Checks that the token appears surrounded by spaces: "exp1 op exp2". Used by all infix operators (binary, other,
     * ternary).
     */
    private static boolean evalSurroundedBySpace(SimpleTokenType token, String text, String expression, int index) {
        int len = token.getValue().length();
        if (index < 2 || len >= text.length() - 1) {
            return false;
        }
        String previousOne = expression.substring(index - 1, index);
        String afterOne = text.substring(len, len + 1);
        return " ".equals(previousOne) && " ".equals(afterOne) && text.substring(0, len).equals(token.getValue());
    }

    /**
     * A ( starts a group where a predicate may start: first, or after whitespace, a ( or a !. A ) ends a group where a
     * predicate may end: last, or before whitespace or a ). Whitespace is a space, a tab or a line break, as a
     * predicate in XML or YAML is often split over lines. So a parenthesis in text, such as ${body.substring(1)}, is
     * not one (CAMEL-28468). The [ and ] of a list follow the same rules, so ${body[country]} is not a list
     * (CAMEL-28474).
     */
    private static boolean evalGroup(SimpleTokenType token, String text, String expression, int index) {
        if (!text.startsWith(token.getValue())) {
            return false;
        }
        if (token.isGroupStart()) {
            if (index == 0) {
                return true;
            }
            char before = expression.charAt(index - 1);
            return Character.isWhitespace(before) || before == '(' || before == '!';
        }
        if (text.length() == 1) {
            return true;
        }
        char after = text.charAt(1);
        return Character.isWhitespace(after) || after == ')' || after == ']';
    }

    /**
     * The tokens only a predicate has: !, not, and, or and the parentheses of a group. In an expression they are text.
     */
    private static boolean isPredicateOnly(SimpleTokenType token) {
        return NOT_OPERATOR.equals(token.getValue()) || NOT_WORD.equals(token.getValue())
                || token.getType() == TokenType.groupStart || token.getType() == TokenType.groupEnd
                || token.isLogical() && Character.isLetter(token.getValue().charAt(0));
    }

    private static boolean evalUnary(SimpleTokenType token, String text, String expression, int index) {
        int endLen = 1;

        if (NOT_WORD.equals(token.getValue())) {
            // not is the word for !, and is written before a function or a group with a space after it (CAMEL-28474)
            if (!text.startsWith("not ${") && !text.startsWith("not (")) {
                return false;
            }
            if (index == 0) {
                return true;
            }
            // whitespace is a space, a tab or a line break (CAMEL-28468)
            char before = expression.charAt(index - 1);
            return Character.isWhitespace(before) || before == '(';
        }

        if (NOT_OPERATOR.equals(token.getValue())) {
            // ! is written before what it negates, so the rule is the mirror of ++ and --: the next must be a
            // function or a group, and the previous must be nothing, whitespace or an opening parenthesis, which keeps
            // a ! that belongs to text ("Hello!", "Warning!${body}") out of it
            if (!text.startsWith("!${") && !text.startsWith("!(")) {
                return false;
            }
            if (index == 0) {
                return true;
            }
            // whitespace is a space, a tab or a line break (CAMEL-28468)
            char before = expression.charAt(index - 1);
            return Character.isWhitespace(before) || before == '(';
        }

        // special check for unary as the previous must be a function end, and the next a whitespace
        // to ensure unary operators is only applied on functions as intended
        int len = token.getValue().length();

        String previous = "";
        if (index - endLen >= 0) {
            previous = expression.substring(index - endLen, index);
        }
        String after = text.substring(len);
        boolean whiteSpace = ObjectHelper.isEmpty(after) || after.startsWith(" ");
        boolean functionEnd = previous.equals("}");
        return functionEnd && whiteSpace;
    }

}
