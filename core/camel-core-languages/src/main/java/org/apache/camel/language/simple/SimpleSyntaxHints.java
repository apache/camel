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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Hints that turn a Simple parser error into a message that says what to write (CAMEL-24703). Every consumer of the
 * parser (routes at startup, the catalog validator, camel validate, the TUI and the MCP tools) shows the message, so a
 * hint here reaches humans and AI agents alike.
 */
public final class SimpleSyntaxHints {

    public static final String OPERATORS = "==, !=, <, <=, >, >=, =~, !=~, ==~, equals, !equals, equalsIgnoreCase, "
                                           + "!equalsIgnoreCase, contains, !contains, containsIgnoreCase, "
                                           + "!containsIgnoreCase, regex, !regex, in, !in, is, !is, range, !range, "
                                           + "startsWith, !startsWith, endsWith, !endsWith, && (and) and || (or)";

    /** The value forms an operator accepts on its right hand side. */
    public static final String VALUE_FORMS = "a quoted literal 'x', a number, true, false, null, or a function ${...}";

    /** Function names a model is likely to write, for the did-you-mean suggestion. */
    static final List<String> FUNCTIONS = List.of("body", "bodyAs", "mandatoryBodyAs", "bodyOneLine", "prettyBody",
            "originalBody", "header", "headerAs", "headers", "exchangeProperty", "exchangePropertyAs",
            "variable", "variableAs", "variables", "exception", "exchange", "camelContext",
            "camelId", "routeId", "routeGroup", "stepId", "id", "messageTimestamp", "threadName", "threadId",
            "hostname", "date", "date-with-timezone", "random", "skip", "collate", "join", "sum", "average", "min",
            "max", "abs", "ceil", "floor", "round", "replace", "substring", "substringBefore", "substringAfter",
            "substringBetween", "contains", "pad", "concat", "val", "length", "size", "empty", "newEmpty", "iif",
            "hash", "convertTo", "throwException", "assert", "load", "uuid", "env", "sys", "sysenv", "ref", "bean",
            "properties", "propertiesExist", "type", "messageAs", "messageHistory", "logExchange", "pretty",
            "compact", "stripXmlDeclaration", "stripXmlComments", "stripXmlNamespaces", "canonicalXml", "isValidXml",
            "isValidJson", "toJson", "toPrettyJson", "jq", "jsonpath", "xpath", "simpleJsonpath", "semantic", "function",
            "list", "map",
            "range", "split", "sort", "distinct", "reverse", "shuffle", "forEach", "filter", "listAdd", "listRemove",
            "mapAdd", "mapRemove", "setHeader", "setVariable", "uppercase", "lowercase", "trim", "capitalize",
            "normalizeWhitespace", "quote", "unquote", "safeQuote", "escape", "unescape", "isEmpty", "isAlpha",
            "isAlphaNumeric",
            "isNumeric", "not", "kindOfType", "file", "null");

    /** Functions that are called with parentheses, so a suggestion without arguments adds them. */
    private static final Set<String> CALLED_WITH_PARENTHESES = Set.of("uppercase", "lowercase", "trim", "size", "average");

    /**
     * Functions that delegate to another language, all of them written {@code ${name(exp)}}. Unlike {@code bean:} or
     * {@code date:} they take no colon form, which is the mistake CAMEL-24845 is about.
     */
    static final Set<String> QUERY_FUNCTIONS = Set.of("jq", "jsonpath", "xpath", "simpleJsonpath", "semantic");

    /** Names from older Camel versions or other languages that a model still writes. */
    static final Map<String, String> ALIASES = Map.ofEntries(
            Map.entry("property", "exchangeProperty"),
            Map.entry("in.body", "body"),
            Map.entry("out.body", "body"),
            Map.entry("in.header", "header"),
            Map.entry("out.header", "header"),
            Map.entry("in.headers", "headers"),
            Map.entry("var", "variable"),
            Map.entry("prop", "exchangeProperty"),
            Map.entry("json", "jsonpath"),
            Map.entry("upper", "uppercase"),
            Map.entry("toUpperCase", "uppercase"),
            Map.entry("lower", "lowercase"),
            Map.entry("toLowerCase", "lowercase"),
            Map.entry("padding", "pad"),
            Map.entry("now", "date:now:yyyy-MM-dd'T'HH:mm:ss"),
            Map.entry("timestamp", "messageTimestamp"),
            Map.entry("avg", "average"),
            Map.entry("count", "size"));

    /** The functions of the file language, as written after file:: name.noext is ${file:name.noext}. */
    static final List<String> FILE_FUNCTIONS = List.of("name", "name.noext", "name.noext.single", "name.ext",
            "name.ext.single", "ext", "onlyname", "onlyname.noext", "onlyname.noext.single", "parent", "path", "absolute",
            "absolute.path", "length", "size", "modified");

    /** The file functions a hint lists, after "the" or "The". */
    private static final String FILE_FUNCTIONS_TEXT = "file: functions describe the file being consumed: ${file:name},"
                                                      + " ${file:name.noext}, ${file:onlyname}, ${file:onlyname.noext},"
                                                      + " ${file:ext}, ${file:parent}, ${file:size} and ${file:modified}";

    /**
     * The operators that make a function a predicate, as in ${body == 'x'}. The words and, or are not among them: they
     * are operators only once a predicate is parsed, so ${header.foo and bar} stays a header named foo and bar
     * (CAMEL-28474).
     */
    private static final String[] OPERATOR_WORDS = {
            "==", "!=", ">=", "<=", ">", "<", "=~", "!=~", "!~", "==~", "~~", "!~~", "contains",
            "!contains", "containsIgnoreCase", "!containsIgnoreCase", "regex", "!regex", "in", "!in", "is", "!is",
            "range", "!range", "startsWith", "!startsWith", "endsWith", "!endsWith", "equals", "!equals",
            "equalsIgnoreCase", "!equalsIgnoreCase", "&&", "||" };

    /** The words between the values of a predicate, with and and or. */
    private static final Set<String> PREDICATE_WORDS
            = Stream.concat(Stream.of(OPERATOR_WORDS), Stream.of("and", "or")).collect(Collectors.toUnmodifiableSet());

    private static final String NO_ARITHMETIC = "simple has no arithmetic operators (+ - * / %): ";

    private static final String NUMBER = "(?:\\d+(?:\\.\\d+)?|\\.\\d+)";

    /** A number as Java or Groovy writes it: 1, 1.5, .5, 1e3 or 1L. */
    private static final String ANY_NUMBER = NUMBER + "(?:[eE]\\d+)?[LlDdFf]?";

    /**
     * Arithmetic after a space: an operator before a number, a quote, a parenthesis, the body or another function. The
     * word in the group is only a function when its name is known: ${header.a - foo.bar} is a name.
     */
    private static final Pattern SPACED_ARITHMETIC = Pattern.compile(
            "\\s++(?:\\*\\*|[-+*/%]=?)\\s*+(?:[-+]?" + ANY_NUMBER + "(?=[+*\\s]|$)|\\$\\{|[('\"]|body(?=\\s|$)|(\\w+)[.(\\[])");

    /**
     * Arithmetic without a space before it: + or * before a number or a function, any operator before a space and a
     * number, or ++ and -- at the end. Any other minus, slash or percent sign is part of the name, as in
     * ${header.item-1}. The word in the group is only a function when its name is known.
     */
    private static final Pattern GLUED_ARITHMETIC = Pattern.compile(
            "[+*](?:" + ANY_NUMBER + "(?=[-+*/%\\s]|$)|\\$\\{|body$|(\\w+)[.(\\[])|[-+*/%]=?\\s++" + ANY_NUMBER
                                                                    + "(?=\\s|$)|(?:\\+\\+|--)$");

    /**
     * A number added or subtracted, with no further arithmetic after it: + 1, -1, + -2.5, or + 1) > 5 where the
     * parenthesis closes a group.
     */
    private static final Pattern ADD_NUMBER = Pattern.compile(
            "\\s*([-+])\\s*([-+]?)(" + NUMBER + ")\\)*(?:\\s+[^-+*/%\\s].*)?", Pattern.DOTALL);

    /** ++ or --, with or without a space before it. */
    private static final Pattern INCREMENT = Pattern.compile("\\s*(\\+\\+|--)(?:\\s.*)?", Pattern.DOTALL);

    /** A header, variable or exchange property read by its name, after a dot or a colon. */
    private static final Pattern NAMED_VALUE
            = Pattern.compile("(?:in\\.)?(headers?|variables?|exchangeProperty)[.:]([^\\[\\](){}?'\"]+)");

    private SimpleSyntaxHints() {
    }

    /** The whole word (up to whitespace on both sides) around the index in the expression. */
    public static String wordAt(String expression, int index) {
        if (expression == null || expression.isEmpty()) {
            return "";
        }
        int start = Math.min(Math.max(index, 0), expression.length());
        int end = start;
        while (start > 0 && !Character.isWhitespace(expression.charAt(start - 1))) {
            start--;
        }
        while (end < expression.length() && !Character.isWhitespace(expression.charAt(end))) {
            end++;
        }
        return expression.substring(start, end);
    }

    /**
     * The same negation with its function in braces, or null when the text is not a negated name: {@code !x} is
     * {@code !${x}}. The parser otherwise reports it as a missing predicate next to the operator (CAMEL-24984).
     */
    private static String negatedFunction(String word) {
        if (word.length() < 2 || word.charAt(0) != '!' || word.startsWith("!${")) {
            return null;
        }
        String rest = word.substring(1);
        // !=, !contains and the other negated operators are words of their own, not a negated function
        if (rest.charAt(0) == '=' || rest.charAt(0) == '$') {
            return null;
        }
        for (String op : new String[] {
                "contains", "containsIgnoreCase", "endsWith", "equals", "equalsIgnoreCase", "in", "is", "range", "regex",
                "startsWith", "~", "~~" }) {
            if (rest.equals(op)) {
                return null;
            }
        }
        return "!${" + rest + "}";
    }

    /** The message for a token the grammar does not know at the given index. */
    public static String unexpectedToken(String expression, int index) {
        String word = wordAt(expression, index);
        if (word.isEmpty()) {
            return "Unexpected token at location " + index;
        }
        String lower = word.toLowerCase(Locale.ROOT);
        switch (lower) {
            case "=":
            case "===":
            case "=<":
            case "=>":
                return "Unknown operator " + word + ": did you mean ==? Operators are " + OPERATORS;
            case "<>":
            case "=!=":
            case "!==":
            case "~=":
                return "Unknown operator " + word + ": did you mean !=? Operators are " + OPERATORS;
            case "and":
            case "&":
                return "Unknown operator " + word + ": use && or and (in lower case) for and, and || or or for or";
            case "or":
            case "|":
                return "Unknown operator " + word + ": use || or or (in lower case) for or, and && or and for and";
            case "not":
            case "!":
                String negatedOperator = negatedOperator(nextWord(expression, index));
                if (negatedOperator != null) {
                    return "Unknown operator " + word + " " + nextWord(expression, index) + ": " + negatedOperator;
                }
                return "Unknown operator " + word + ": ! (or not) negates a function or a group in parentheses and is "
                       + "written in front of it, e.g. !${body.isEmpty()} or not (${header.a} == 'x'); a comparison "
                       + "negates its operator instead, e.g. != or !contains";
            default:
        }
        String arithmetic = arithmeticToken(expression, index, word);
        if (arithmetic != null) {
            return "Unexpected token " + word + ": " + arithmetic;
        }
        String foreign = foreignOperator(word);
        if (foreign != null) {
            return "Unknown operator " + word + ": " + foreign;
        }
        String name = functionName(word);
        if (isKnownFunction(name)) {
            String rewrite = expression.replace(word, "${" + word + "}");
            return "Unexpected token " + word + ": text outside ${...} is a literal, functions are written as ${body}, "
                   + "${header.name}; did you mean " + rewrite + "?";
        }
        // ${body.lines}.size() > 0: the method after the closing brace of the function
        int start = Math.min(Math.max(index, 0), expression.length());
        while (start > 0 && !Character.isWhitespace(expression.charAt(start - 1))) {
            start--;
        }
        int close = word.startsWith("${") ? closingBrace(word) : -1;
        String after = close > 0 ? afterFunction(expression, start + close + 1) : null;
        if (after != null) {
            return "Unexpected token " + word + ": " + after;
        }
        return "Unexpected token " + word + ": text outside ${...} must be " + VALUE_FORMS + ", or an operator ("
               + OPERATORS + ")";
    }

    /**
     * As {@link #arithmeticInside(String)}, for the text of a function as it is written, which may be a predicate, or
     * have a ternary or elvis operator: each side of an operator, and each value of a ternary, is checked on its own.
     * The value after ?: is not checked, nor is a value of a ternary in quotes, or one in a function that has a nested
     * function, as it may be plain text.
     */
    public static String arithmeticWritten(String text) {
        if (hasPrefix(text)) {
            return null;
        }
        boolean[] top = topLevel(text);
        int from = 0;
        int word = 0;
        boolean ternary = false;
        for (int i = 0; i < text.length(); i++) {
            if (!top[i] || !Character.isWhitespace(text.charAt(i))) {
                continue;
            }
            String operator = text.substring(word, i);
            boolean question = "?".equals(operator);
            boolean last = "?:".equals(operator) || question && text.contains("${");
            if (last || question || ternary && ":".equals(operator) || PREDICATE_WORDS.contains(operator)) {
                String hint = arithmeticPart(text.substring(from, word).strip(), ternary);
                if (hint != null || last) {
                    return hint;
                }
                ternary |= question;
                from = i + 1;
            }
            word = i + 1;
        }
        return arithmeticPart(text.substring(from).strip(), ternary);
    }

    /** One side of an operator, or a value of a ternary, which is text when it is in quotes. */
    private static String arithmeticPart(String text, boolean value) {
        return value && text.matches("(?s)(['\"]).*\\1") ? null : arithmeticSide(text);
    }

    /** One side of an operator: a function, which may be negated, or a group in parentheses. */
    private static String arithmeticSide(String text) {
        String side = text.startsWith("!") ? text.substring(1).strip() : text;
        String group = groupInside(side);
        return group != null ? arithmeticWritten(group.strip()) : arithmeticInside(side);
    }

    /**
     * What to write for arithmetic inside the braces, as in ${header.x + 1}, or null when there is none. Simple would
     * read a header of that name, or drop the text after the closing parenthesis as in ${sum(1,2) + 1}, and give a
     * wrong value without an error (CAMEL-28680). It is also null for the text after a prefix, as in ${date:now - 1h},
     * and for a function with an unknown name, which {@link #unknownFunction(String)} tells.
     */
    public static String arithmeticInside(String function) {
        int at = hasPrefix(function) ? -1 : arithmeticIndex(function);
        if (at <= 0) {
            return null;
        }
        String head = function.substring(0, at).strip();
        boolean braces = functionStart(head, head.length()) == 0;
        boolean known = braces || isKnownFunction(functionName(head.startsWith("in.") ? head.substring(3) : head));
        if (!known && head.matches("[\\w\\s]+")) {
            // ${exchangeCounter % 3}
            return null;
        }
        String hint = known
                ? calculation(braces ? head : "${" + head + "}", function.substring(at), false) : anyArithmetic(null);
        Matcher named = NAMED_VALUE.matcher(function);
        if (named.matches()) {
            hint += ". A name with an operator in it is written in brackets: ${" + named.group(1) + "[" + named.group(2)
                    + "]}";
        }
        return hint;
    }

    /**
     * Whether the text after the colon of the function is its own syntax, as in ${date:now - 1h:yyyy}, ${bean:foo} and
     * ${properties:key:a + 1}. In ${header:x} it is a name, as after a dot.
     */
    private static boolean hasPrefix(String function) {
        String name = functionName(function);
        return function.startsWith(":", name.length()) && !name.matches("!?(?:in\\.)?(?:headers?|variables?|exchangeProperty)");
    }

    /** The index where the first arithmetic at the top level starts, or -1. */
    private static int arithmeticIndex(String text) {
        boolean[] top = topLevel(text);
        // the last character before the index that is not a space
        char before = ' ';
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean space = Character.isWhitespace(c);
            boolean operator = "+-*/%".indexOf(c) >= 0;
            if (top[i] && operator && (before == ')' || before == ']')) {
                // a name cannot go on after a closing parenthesis or bracket: ${sum(1,2)-1}
                return i;
            }
            if (top[i] && (operator || space && i > 0 && !Character.isWhitespace(text.charAt(i - 1)))) {
                Matcher matcher = (space ? SPACED_ARITHMETIC : GLUED_ARITHMETIC).matcher(text).region(i, text.length());
                if (matcher.lookingAt() && (matcher.group(1) == null || isKnownFunction(matcher.group(1)))) {
                    return i;
                }
            }
            if (!space) {
                before = c;
            }
        }
        return -1;
    }

    /** Which characters are outside quotes, brackets, parentheses and nested functions. */
    private static boolean[] topLevel(String text) {
        boolean[] answer = new boolean[text.length()];
        boolean single = false;
        boolean dubble = false;
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\'' && !dubble) {
                single = !single;
            } else if (c == '"' && !single) {
                dubble = !dubble;
            } else if (!single && !dubble && (c == '(' || c == '[' || c == '{')) {
                depth++;
            } else if (!single && !dubble && (c == ')' || c == ']' || c == '}')) {
                depth--;
            } else {
                answer[i] = !single && !dubble && depth == 0;
            }
        }
        return answer;
    }

    /**
     * What to write for the calculation after the function: the sum when it adds or subtracts one number.
     *
     * @param function    the function, in its braces
     * @param calculation the text from the operator on
     * @param increment   whether ++ and -- can be written there too, which is not so for an argument or a ternary value
     */
    private static String calculation(String function, String calculation, boolean increment) {
        Matcher unary = INCREMENT.matcher(calculation);
        if (unary.matches()) {
            return unary.group(1) + " is written right after the closing brace of the function: " + function
                   + unary.group(1);
        }
        Matcher add = ADD_NUMBER.matcher(calculation);
        if (!add.matches()) {
            return anyArithmetic(function);
        }
        // - -1 adds one
        boolean minus = "-".equals(add.group(1)) != "-".equals(add.group(2));
        String number = add.group(3);
        return NO_ARITHMETIC + "write ${sum(" + function + "," + (minus ? "-" : "") + number + ")}"
               + (increment && "1".equals(number) ? " or " + function + (minus ? "--" : "++") : "");
    }

    /**
     * What to write instead of arithmetic that has no rewrite, with the function, in its braces, as the example.
     * Without a function that can be used the example is a header.
     */
    private static String anyArithmetic(String function) {
        String f = function != null ? function : "${header.x}";
        return NO_ARITHMETIC + "${sum(" + f + ",1)} adds, ${sum(" + f + ",-1)} subtracts, " + f + "++ and " + f
               + "-- add and subtract one; compute any other value in a groovy expression (groovy: \"...\") or in a bean,"
               + " and use the result here";
    }

    /** What to write for a word of a predicate that is arithmetic, as in ${header.x} + 1 > 10, or null. */
    private static String arithmeticToken(String expression, int index, String word) {
        int start = Math.min(Math.max(index, 0), expression.length());
        while (start > 0 && !Character.isWhitespace(expression.charAt(start - 1))) {
            start--;
        }
        // ${header.x}+1, also as the first in a group: the function and the operator are one word
        int function = start;
        while (function < expression.length() && expression.charAt(function) == '(') {
            function++;
        }
        if (word.startsWith("${", function - start)) {
            int close = closingBrace(word.substring(function - start));
            return close > 0 ? arithmeticAfter(expression, function + close + 1) : null;
        }
        boolean operator = word.matches("\\*\\*|[-+*/%]=?");
        if (!operator && !word.matches("\\+\\+|--|[-+*/%](?:" + NUMBER + "\\)*|\\$\\{.*)")) {
            return null;
        }
        String before = expression.substring(0, start).stripTrailing();
        int open = functionStart(before, before.length());
        if (open < 0) {
            // 5 + 1 is arithmetic too, but -1 on its own is a number
            return operator && !before.isEmpty() ? anyArithmetic(null) : null;
        }
        return calculation(before.substring(open), expression.substring(start), true);
    }

    /**
     * What to write for arithmetic right after the closing brace of a function, as in 10 &lt; ${header.x}+1, or null.
     *
     * @param expression the expression
     * @param index      the index of the first character after the closing brace of the function
     */
    public static String arithmeticAfter(String expression, int index) {
        int open = functionStart(expression, index);
        if (open < 0) {
            return null;
        }
        String rest = expression.substring(index);
        return rest.matches("(?s)[-+*/%](?:[\\d.$\\s].*)?") ? calculation(expression.substring(open, index), rest, true) : null;
    }

    /** The index of the ${ that the closing brace before the given index closes, or -1. */
    private static int functionStart(String expression, int index) {
        if (expression == null || index < 3 || index > expression.length() || expression.charAt(index - 1) != '}') {
            return -1;
        }
        int depth = 0;
        for (int i = index - 1; i > 0; i--) {
            char c = expression.charAt(i);
            if (c == '}') {
                depth++;
            } else if (c == '{' && expression.charAt(i - 1) == '$' && --depth == 0) {
                return i - 1;
            }
        }
        return -1;
    }

    /** The functions whose value can be read further with a field, a method or an index, as ${body.lines.size()}. */
    private static final Pattern READ_FURTHER = Pattern.compile(
            "(?:in\\.)?(?:body|headers?|exchangeProperty|variables?|exception)(?:[.\\[?].*)?"
                                                                + "|(?:mandatoryB|b)odyAs\\(.*|messageAs\\(.*");

    /** A path that reads further: .lines, ?.lines, .size(), [0] or ['sku'], one after the other. */
    private static final Pattern PATH = Pattern.compile(
            "(?:\\??\\.[A-Za-z_]\\w*(?:\\([^()]*\\))?|\\[[^\\]]*])+");

    /**
     * A method, a field or an index written right after the closing brace of a function, as in ${body.lines}.size():
     * the parser reads it as text, not as part of the function (r27 of the local-model benchmark, 18 calls of the
     * expression tool with it in one step). The hint writes it inside the braces: ${body.lines.size()}. Null when the
     * text at the index does not follow a function whose value can be read further, or is a filter, which Simple does
     * not have.
     *
     * @param  expression the expression
     * @param  index      the index of the first character after the closing brace of the function
     * @return            the hint, or null
     */
    public static String afterFunction(String expression, int index) {
        int open = functionStart(expression, index);
        if (open < 0) {
            return null;
        }
        String rest = expression.substring(index);
        Matcher path = PATH.matcher(rest);
        if (!path.lookingAt() || rest.matches("(?s)\\??\\.[?^$!]\\[.*|\\[\\?\\(.*")) {
            return null;
        }
        String inner = expression.substring(open + 2, index - 1);
        if (!READ_FURTHER.matcher(inner).matches()) {
            return null;
        }
        String written = path.group();
        String what = written.endsWith(")") ? "method" : written.endsWith("]") ? "index" : "field";
        return "the " + what + " " + written + " is outside the function, as text after its closing brace: write it inside"
               + " the braces, ${" + inner + written + "}";
    }

    /** The index of the brace that closes the ${ the text starts with, or -1. */
    private static int closingBrace(String text) {
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.startsWith("${", i)) {
                depth++;
                i++;
            } else if (text.charAt(i) == '}' && --depth == 0) {
                return i;
            }
        }
        return -1;
    }

    /**
     * The value forms an operator accepts, such as {@code a quoted literal 'x' or a function ${...}} for =~
     * (CAMEL-28474).
     */
    public static String valueForms(boolean literal, boolean number, boolean bool, boolean nul, boolean function) {
        List<String> forms = new ArrayList<>();
        if (literal) {
            forms.add("a quoted literal 'x'");
        }
        if (number) {
            forms.add("a number");
        }
        if (bool) {
            forms.add("true, false");
        }
        if (nul) {
            forms.add("null");
        }
        if (function) {
            forms.add("a function ${...}");
        }
        if (forms.size() <= 2) {
            return String.join(" or ", forms);
        }
        return String.join(", ", forms.subList(0, forms.size() - 1)) + ", or " + forms.get(forms.size() - 1);
    }

    /** The message when an operator has no usable value next to it. */
    public static String unsupportedOperand(String kind, Object operator, String expression, int index) {
        return unsupportedOperand(kind, operator, expression, index, VALUE_FORMS);
    }

    /** The message when an operator has no usable value next to it, with the value forms the operator accepts. */
    public static String unsupportedOperand(String kind, Object operator, String expression, int index, String forms) {
        String word = wordAt(expression, index);
        String negated = negatedFunction(word);
        if (negated != null) {
            return "! negates a function, which is written as ${ }: " + word + " is written as " + negated;
        }
        String foreign = foreignValue(String.valueOf(operator), word);
        if (foreign != null) {
            return kind + " operator " + operator + " does not accept " + word + " on the right hand side: " + foreign;
        }
        if ("Logical".equals(kind)) {
            return kind + " operator " + operator + " needs a predicate on the right hand side, e.g. ${header.foo} == 'bar'"
                   + (word.isEmpty() ? "" : "; was: " + word);
        }
        if (word.isEmpty() || word.equals(String.valueOf(operator))) {
            return kind + " operator " + operator + " needs a value on the right hand side: " + forms;
        }
        return kind + " operator " + operator + " does not accept " + word + " on the right hand side: write it as "
               + forms + (isKnownFunction(functionName(word)) ? ", e.g. ${" + word + "}" : ", e.g. '" + word + "'");
    }

    /** The word after the word at the given index, or an empty text. */
    static String nextWord(String expression, int index) {
        if (expression == null) {
            return "";
        }
        int i = Math.min(Math.max(index, 0), expression.length());
        while (i < expression.length() && !Character.isWhitespace(expression.charAt(i))) {
            i++;
        }
        while (i < expression.length() && Character.isWhitespace(expression.charAt(i))) {
            i++;
        }
        return wordAt(expression, i);
    }

    /**
     * What to write for not followed by an operator, as Python and SQL write not in: not startsWith is !startsWith
     * (CAMEL-28481). Null when the word is no operator.
     */
    private static String negatedOperator(String word) {
        if (word.isEmpty()) {
            return null;
        }
        String foreign = FOREIGN_NEGATED.get(word.toLowerCase(Locale.ROOT));
        if (foreign != null) {
            return foreign;
        }
        String operator = operatorIgnoringCase(word);
        if (operator != null && Character.isLetter(operator.charAt(0))) {
            return "a comparison is negated with ! in front of its operator: write !" + operator;
        }
        return null;
    }

    /** The operator word of Simple that the word is, ignoring case and underscores: startswith is startsWith. */
    private static String operatorIgnoringCase(String word) {
        String normalized = word.replace("_", "").toLowerCase(Locale.ROOT);
        for (String op : OPERATOR_WORDS) {
            if (op.toLowerCase(Locale.ROOT).equals(normalized)) {
                return op;
            }
        }
        return null;
    }

    /** The operators of Groovy, Perl, Python, SQL and Java a model writes, and what Simple writes (CAMEL-28481). */
    private static final Map<String, String> FOREIGN_OPERATORS = Map.ofEntries(
            Map.entry("matches", "Simple writes matches as regex (the whole value matches) or =~ (a part of the value"
                                 + " matches): write ${...} regex 'DK|SE'"),
            Map.entry("!matches", "Simple writes it as !regex (the whole value) or !~ (a part of the value): write"
                                  + " ${...} !regex 'DK|SE'"),
            Map.entry("like", "Simple has no like with % and _: write regex 'DK.*', startsWith 'DK', endsWith 'DK' or"
                              + " contains 'DK'"),
            Map.entry("!like", "Simple has no like with % and _: write !regex 'DK.*', !startsWith 'DK', !endsWith 'DK'"
                               + " or !contains 'DK'"),
            Map.entry("ilike", "Simple has no like with % and _: write =~ '(?i)^DK' or containsIgnoreCase 'dk'"),
            Map.entry("eq", "write == (eq is Perl's)"),
            Map.entry("ne", "write != (ne is Perl's)"),
            Map.entry("lt", "write < (lt is Perl's)"),
            Map.entry("le", "write <= (le is Perl's)"),
            Map.entry("gt", "write > (gt is Perl's)"),
            Map.entry("ge", "write >= (ge is Perl's)"),
            Map.entry("between", "write range: ${header.n} range '1..5' is between 1 and 5, both included"),
            Map.entry("isnull", "write is null: ${header.a} is null"),
            Map.entry("isnotnull", "write !is null: ${header.a} !is null"),
            Map.entry("isempty", "write ${header.a.isEmpty()}, or ${header.a} == ''"));

    /** The operators that not may come before in other languages, and what Simple writes (CAMEL-28481). */
    private static final Map<String, String> FOREIGN_NEGATED = Map.ofEntries(
            Map.entry("matches", "Simple writes not matches as !regex (the whole value) or !~ (a part of the value):"
                                 + " write ${...} !regex 'DK|SE'"),
            Map.entry("like", "Simple has no like with % and _: write !regex 'DK.*', !startsWith 'DK', !endsWith 'DK'"
                              + " or !contains 'DK'"),
            Map.entry("between", "write !range: ${header.n} !range '1..5'"));

    /**
     * What to write for an operator of another language, or for a Simple operator in the wrong case. Null when the word
     * is neither.
     */
    private static String foreignOperator(String word) {
        String lower = word.toLowerCase(Locale.ROOT);
        String foreign = FOREIGN_OPERATORS.get(lower.replace("_", ""));
        if (foreign != null) {
            return foreign;
        }
        String operator = operatorIgnoringCase(word);
        if (operator != null && !operator.equals(word)) {
            return "operators are case sensitive: write " + operator;
        }
        return null;
    }

    /** The values of other languages a model writes, and what Simple writes (CAMEL-28481). */
    private static String foreignValue(String operator, String word) {
        switch (word) {
            case "None":
            case "nil":
            case "undefined":
            case "NULL":
            case "Null":
                return "write null";
            case "True":
            case "TRUE":
                return "write true";
            case "False":
            case "FALSE":
                return "write false";
            case "not":
                if ("is".equals(operator)) {
                    return "write !is null, as Python writes is not None and SQL is not null";
                }
                return null;
            default:
        }
        if (word.length() > 2 && word.startsWith("/") && word.endsWith("/")) {
            return "a regular expression is quoted: write '" + word.substring(1, word.length() - 1) + "'";
        }
        if (word.startsWith("{") && ("in".equals(operator) || "!in".equals(operator) || "not in".equals(operator))) {
            return "a list is written in ( ) or [ ]: write ('DK', 'SE') or ['DK', 'SE']";
        }
        return null;
    }

    /** The comparison operators, with the spaces they must be surrounded by. */
    private static final String[] SPACED_OPERATORS = {
            " >= ", " <= ", " > ", " < ", " == ", " != ", " =~ ", " !=~ ", " !~ ", " ==~ ",
            " contains ", " !contains ", " containsIgnoreCase ", " !containsIgnoreCase ", " ~~ ", " !~~ ", " regex ",
            " !regex ", " in ", " !in ", " not in ", " is ", " !is ", " range ", " !range ",
            " startsWith ", " !startsWith ", " endsWith ", " !endsWith ", " equals ", " !equals ",
            " equalsIgnoreCase ", " !equalsIgnoreCase " };

    /**
     * Wraps the function references of a predicate written inside {@code ${ }} so that it can be parsed as one:
     * {@code body != null && body.size() > 0} becomes {@code ${body} != null && ${body.size()} > 0}.
     * <p>
     * Each comparison is wrapped, not only the first, so that a compound condition reads the way it looks (CAMEL-24920,
     * CAMEL-24921). An operator counts only when whitespace surrounds it outside quotes, brackets and parentheses,
     * which is what keeps {@code ${header.Content-Length}} and {@code ${date:now:yyyy-MM-dd}} a plain function, and an
     * operator in an index or an argument, as in {@code ${iif(header.a > 0, 'x', 'y')}}, where it is.
     * <p>
     * A part in parentheses that is a whole operand of {@code &&} or {@code ||}, as in
     * {@code (header.a == 'x' || header.b == 'x') && header.c == 'x'}, is a group, and its predicate is wrapped the
     * same way (CAMEL-28468).
     */
    public static String wrapFunctions(String text) {
        StringBuilder answer = new StringBuilder();
        int from = 0;
        for (int at = logicalOperator(text, 0); at >= 0; at = logicalOperator(text, from)) {
            // the operator matched with its trailing space, so the next space is at most two characters away
            int end = text.indexOf(' ', at + 1);
            answer.append(wrapComparison(text.substring(from, at).trim()));
            answer.append(' ').append(text, at, end).append(' ');
            from = end + 1;
        }
        answer.append(wrapComparison(text.substring(from).trim()));
        return answer.toString();
    }

    /**
     * The index of the next logical operator ({@code &&}, {@code ||}, {@code and} or {@code or}) outside quotes, or -1.
     * It is only called for a function that holds a predicate, as the words alone do not make one.
     */
    private static int logicalOperator(String text, int from) {
        boolean single = false;
        boolean dubble = false;
        int depth = 0;
        for (int i = from; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\'' && !dubble) {
                single = !single;
            } else if (c == '"' && !single) {
                dubble = !dubble;
            } else if (!single && !dubble && (c == '(' || c == '[')) {
                depth++;
            } else if (!single && !dubble && (c == ')' || c == ']')) {
                depth--;
            } else if (!single && !dubble && depth == 0 && c == ' ') {
                // and, or are the words for && and || (CAMEL-28474)
                for (String op : new String[] { "&& ", "|| ", "and ", "or " }) {
                    if (text.startsWith(op, i + 1)) {
                        return i + 1;
                    }
                }
            }
        }
        return -1;
    }

    /**
     * Whether the predicate written inside {@code ${ }} is a group in parentheses, or a negated one, as in
     * {@code ${(header.a == 'x' || header.b == 'x')}} or {@code ${!(header.a == 'x' || header.b == 'x')}}, which is a
     * predicate even though no operator is outside the parentheses (CAMEL-28468).
     */
    public static boolean isGroup(String text) {
        String trimmed = text.trim();
        if (trimmed.startsWith("!")) {
            trimmed = trimmed.substring(1);
        }
        String inside = groupInside(trimmed);
        return inside != null && operatorsOutside(inside) != null;
    }

    /**
     * The text inside the parentheses when the whole text is one group, as in {@code (a == 'x' || b == 'x')}, else
     * null. A parenthesis inside quotes is text, and one that closes before the end, as in {@code (a) == b}, means the
     * text is not one group.
     */
    private static String groupInside(String text) {
        if (text.length() < 2 || text.charAt(0) != '(') {
            return null;
        }
        boolean single = false;
        boolean dubble = false;
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\'' && !dubble) {
                single = !single;
            } else if (c == '"' && !single) {
                dubble = !dubble;
            } else if (!single && !dubble && c == '(') {
                depth++;
            } else if (!single && !dubble && c == ')') {
                depth--;
                if (depth == 0) {
                    return i == text.length() - 1 ? text.substring(1, i) : null;
                }
            }
        }
        return null;
    }

    /** Wraps the left hand side of one comparison with {@code ${ }} when it is a function reference. */
    private static String wrapComparison(String text) {
        // a group in parentheses, or a negated one, holds a predicate of its own, which is wrapped the same way, so
        // ${(header.a == 'x' || header.b == 'x') && header.c == 'x'} is grouped as it is outside ${ } (CAMEL-28468)
        String negation = text.startsWith("!") ? "!" : "";
        String inside = groupInside(text.substring(negation.length()));
        if (inside != null && !inside.isBlank()) {
            return negation + "(" + wrapFunctions(inside.trim()) + ")";
        }
        // the first operator outside quotes, so ${body == 'a > b'} is compared with ==
        String first = null;
        int firstAt = -1;
        for (String op : SPACED_OPERATORS) {
            int at = indexOutsideQuotes(text, op);
            if (at > 0 && (firstAt < 0 || at < firstAt)) {
                firstAt = at;
                first = op;
            }
        }
        if (first != null) {
            return wrapComparison(text, first, firstAt);
        }
        for (String op : SPACED_OPERATORS) {
            if (text.endsWith(op.stripTrailing())) {
                // the operator ends the text: wrap what is there, so the parser says what is missing after it
                int at = text.length() - op.stripTrailing().length();
                if (at > 0) {
                    return wrapComparison(text, op, at);
                }
            }
        }
        if (text.length() > 1 && text.charAt(0) == '!' && !text.startsWith("!${")) {
            // a negated function on its own, such as !body.isEmpty(): the predicate parser reads a ! in front of
            // a ${ }, so give it that form (CAMEL-24984)
            return "!${" + text.substring(1).trim() + "}";
        }
        return text;
    }

    private static String wrapComparison(String text, String op, int at) {
        String left = text.substring(0, at).trim();
        String right = at + op.length() <= text.length() ? text.substring(at + op.length()).trim() : "";
        if (!left.startsWith("${") && !left.startsWith("'") && !left.startsWith("\"")
                && !isNumeric(left) && !"true".equalsIgnoreCase(left)
                && !"false".equalsIgnoreCase(left) && !"null".equalsIgnoreCase(left)) {
            left = "${" + left + "}";
        }
        return left + op + right;
    }

    /**
     * The index of the text outside single and double quotes, brackets and parentheses, or -1: an operator inside them
     * belongs to an index or an argument, as in {@code body.?[qty < 1].size() > 0}, which was split at the {@code <}
     * and reported as {@code ${body.?[qty} < 1].size() > 0}, text that was never written.
     */
    private static int indexOutsideQuotes(String text, String find) {
        boolean single = false;
        boolean dubble = false;
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\'' && !dubble) {
                single = !single;
            } else if (c == '"' && !single) {
                dubble = !dubble;
            } else if (!single && !dubble && (c == '(' || c == '[')) {
                depth++;
            } else if (!single && !dubble && (c == ')' || c == ']')) {
                depth--;
            } else if (!single && !dubble && depth == 0 && text.startsWith(find, i)) {
                return i;
            }
        }
        return -1;
    }

    /** The elvis operator, with the spaces it must be surrounded by. */
    private static final String SPACED_ELVIS = " ?: ";

    /**
     * The elvis operator written inside {@code ${ }}, as the same expression with the operator after the function:
     * {@code header.a ?: 'x'} is {@code ${header.a} ?: 'x'}, and {@code header.a ?: ${header.b} ?: 'x'} is
     * {@code ${header.a} ?: ${header.b} ?: 'x'}; null when the text has no elvis operator (CAMEL-26401).
     * <p>
     * Like the other operators it counts only with a space on both sides, outside quotes, brackets, parentheses and
     * nested functions, so {@code ${header.a ?:10}} is a header named {@code a ?:10}, as {@code ?:10} after the braces
     * is text, and {@code ${body.replace('a ?: b', '')}} is a function. The default value of a property is text too:
     * {@code ${properties:msg:which ?: none}}.
     */
    public static String elvisOutside(String function) {
        int at = elvisIndex(function);
        if (at <= 0 || at + SPACED_ELVIS.length() >= function.length()) {
            return null;
        }
        String head = function.substring(0, at);
        if (head.isBlank() || head.startsWith("properties:") && head.indexOf(':', 11) > 0) {
            return null;
        }
        return "${" + head + "}" + function.substring(at);
    }

    /** The index of the first spaced elvis operator outside quotes, brackets, parentheses and nested functions. */
    private static int elvisIndex(String text) {
        boolean single = false;
        boolean dubble = false;
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\'' && !dubble) {
                single = !single;
            } else if (c == '"' && !single) {
                dubble = !dubble;
            } else if (!single && !dubble && (c == '(' || c == '[' || c == '{')) {
                // a { opens a nested ${ } function
                depth++;
            } else if (!single && !dubble && (c == ')' || c == ']' || c == '}')) {
                depth--;
            } else if (!single && !dubble && depth == 0 && text.startsWith(SPACED_ELVIS, i)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isNumeric(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        try {
            Double.parseDouble(text);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * When an operator is written inside the function (${body == 'x'}), the rewrite with the operator outside, else
     * null.
     */
    public static String operatorsOutside(String function) {
        int best = -1;
        String bestOp = null;
        for (String op : OPERATOR_WORDS) {
            // an operator inside quotes belongs to a literal, such as the argument of ${uppercase('a') == 'A'}: the
            // first one outside quotes, brackets and parentheses is the operator, so a function with a quoted argument
            // can be compared
            int i = indexOutsideQuotes(function, " " + op + " ");
            if (i > 0 && (best < 0 || i < best)) {
                best = i;
                bestOp = op;
            }
        }
        if (bestOp == null) {
            return null;
        }
        // an operator inside an argument list that may hold a predicate (iif, filter, forEach), or inside a key such as
        // ${header[order in progress]}, is not at the top level, so indexOutsideQuotes has skipped it
        String head = function.substring(0, best);
        if (head.startsWith("properties:") && head.indexOf(':', 11) > 0) {
            // the operator word is in the default value: ${properties:msg:value is not set}
            return null;
        }
        return "${" + head + "}" + function.substring(best);
    }

    /** A hint for an unknown function, or null. */
    public static String unknownFunction(String function) {
        if (function == null) {
            return null;
        }
        String trimmed = function.trim();
        if (!trimmed.equals(function)) {
            return "remove the spaces: ${" + trimmed + "}";
        }
        String rewrite = operatorsOutside(function);
        if (rewrite != null) {
            return "operators go outside the function: " + rewrite;
        }
        String bare = function.contains("(") ? function.substring(0, function.indexOf('(')) : function;
        bare = bare.contains(".") ? bare.substring(0, bare.indexOf('.')) : bare;
        if (bare.equals("simple")) {
            // ${simple} in a log message or a simple: expression: the text is already simple
            return "simple is the language, not a function: the text is already a simple expression, write the values"
                   + " with ${body}, ${header.name}, ${date:now:HH:mm:ss} and leave the rest as plain text";
        }
        if (bare.matches("groovy|xquery|mvel|ognl|spel|js|python|java|constant|tokenize|method")) {
            return bare + " is a language, not a simple function: another language cannot be nested inside ${...}; write"
                   + " the expression with its own key, for example " + bare + ": \"...\"";
        }
        // ${jsonpath:$.status}: written the way bean: and date: are, but these functions take parentheses (CAMEL-24845)
        int colon = function.indexOf(':');
        if (colon > 0 && QUERY_FUNCTIONS.contains(function.substring(0, colon))) {
            return parentheses(function.substring(0, colon), function.substring(colon + 1));
        }
        if (QUERY_FUNCTIONS.contains(bare)) {
            // ${jsonpath}: a simple function of its own since QueryLanguageFunctionFactory, not a nested language
            return parentheses(bare, "exp");
        }
        if (function.matches(".*\\S\\s+[-+*/%]\\s+\\S.*")) {
            // ${exchangeCounter % 3}: there is no arithmetic in simple
            return anyArithmetic(null);
        }
        String name = functionName(function);
        String rest = function.substring(name.length());
        String alias = ALIASES.get(name);
        if (alias == null && name.contains(".")) {
            alias = ALIASES.get(name.substring(0, name.indexOf('.')));
            if (alias != null) {
                alias = alias + name.substring(name.indexOf('.'));
            }
        }
        if (alias != null) {
            if (rest.isEmpty() && CALLED_WITH_PARENTHESES.contains(alias)) {
                rest = "()";
            }
            if (rest.startsWith(":") && QUERY_FUNCTIONS.contains(alias)) {
                // ${json:$.status}: the alias resolves to jsonpath, so the argument moves into parentheses too
                return parentheses(alias, rest.substring(1));
            }
            return "did you mean ${" + alias + rest + "}?";
        }
        for (String f : FUNCTIONS) {
            if (f.equalsIgnoreCase(name) && !f.equals(name)) {
                return "function names are case sensitive: ${" + f + rest + "}";
            }
        }
        String closest = closest(name);
        if (closest != null && !closest.equals(name)) {
            // a suggestion that repeats the rejected text teaches nothing, and the reader writes it again (CAMEL-24845)
            return "did you mean ${" + closest + rest + "}?";
        }
        return "the functions are documented on the simple language page (functions)";
    }

    /**
     * The hint for a file: function the file language does not have: the function meant, such as ${file:name.noext} for
     * ${file:noext} or ${file:name:noext}, and the usual ones. A path, such as ${file:data/stock.json}, is a file to
     * read, which the file: functions do not do.
     *
     * @param remainder the text after file:, such as noext
     */
    public static String unknownFileFunction(String remainder) {
        String text = remainder != null ? remainder.strip() : "";
        // name:noext, name_noext, Name.NoExt: the separators and the case of a function name written another way
        String normalized = text.toLowerCase(Locale.ROOT).replaceAll("[:_\\- ]+", ".").replaceAll("\\.{2,}", ".")
                .replaceAll("^\\.|\\.$", "");
        if ("noext".equals(normalized)) {
            // the name without the extension: ${file:name.noext} has the folders below the starting directory too
            return "did you mean ${file:name.noext}, the file name without its extension? ${file:onlyname.noext} also"
                   + " leaves out its folders. The " + FILE_FUNCTIONS_TEXT;
        }
        String meant = closestFileFunction(normalized);
        if (meant != null) {
            return "did you mean ${file:" + meant + "}? The " + FILE_FUNCTIONS_TEXT;
        }
        if (text.contains("/") || text.contains("\\") || text.matches(".+\\.[A-Za-z0-9]{1,5}")) {
            return "the " + FILE_FUNCTIONS_TEXT + "; they do not read a file. To read a file into the body use the poll"
                   + " EIP with a file: endpoint";
        }
        return "the " + FILE_FUNCTIONS_TEXT;
    }

    /** The file function a name written another way means: nameNoExt, absolutepath, a letter or two off; or null. */
    private static String closestFileFunction(String normalized) {
        if (normalized.isEmpty()) {
            return null;
        }
        if (FILE_FUNCTIONS.contains(normalized)) {
            return normalized;
        }
        String compact = normalized.replace(".", "");
        for (String f : FILE_FUNCTIONS) {
            if (f.replace(".", "").equals(compact)) {
                return f;
            }
        }
        String best = null;
        int bestDistance = Integer.MAX_VALUE;
        int threshold = Math.max(2, normalized.length() / 3);
        for (String f : FILE_FUNCTIONS) {
            int d = distance(normalized, f);
            if (d <= threshold && d < bestDistance) {
                best = f;
                bestDistance = d;
            }
        }
        return best;
    }

    /** The did-you-mean for a function whose argument was written after a colon instead of in parentheses. */
    private static String parentheses(String name, String argument) {
        if ("semantic".equals(name)) {
            argument = "'" + ("exp".equals(argument) ? "evaluationName" : argument) + "'";
        }
        return "the argument goes in parentheses: did you mean ${" + name + "(" + argument + ")}?";
    }

    static String functionName(String function) {
        int end = 0;
        while (end < function.length()) {
            char ch = function.charAt(end);
            if (ch == '(' || ch == ':' || ch == '[' || ch == '?' || Character.isWhitespace(ch)) {
                break;
            }
            if (ch == '.' && !function.startsWith("in.", 0) && !function.startsWith("out.", 0)
                    && !function.startsWith("date-with", 0)) {
                // header.foo and exchangeProperty.foo: the name is the part before the dot; in.body keeps its dot
                break;
            }
            end++;
        }
        return function.substring(0, end);
    }

    static boolean isKnownFunction(String name) {
        return !name.isEmpty() && (FUNCTIONS.contains(name) || ALIASES.containsKey(name));
    }

    static String closest(String name) {
        if (name.length() < 3) {
            return null;
        }
        // bodyxxx, headerz: a known function name followed by something that is not OGNL
        String prefix = null;
        for (String f : FUNCTIONS) {
            if (f.length() >= 3 && name.startsWith(f) && (prefix == null || f.length() > prefix.length())) {
                prefix = f;
            }
        }
        if (prefix != null) {
            return prefix;
        }
        String best = null;
        int bestDistance = Integer.MAX_VALUE;
        int threshold = Math.max(2, name.length() / 3);
        String lower = name.toLowerCase(Locale.ROOT);
        for (String f : FUNCTIONS) {
            int d = distance(lower, f.toLowerCase(Locale.ROOT));
            if (d <= threshold && (d < bestDistance || d == bestDistance && f.length() < best.length())) {
                best = f;
                bestDistance = d;
            }
        }
        return best;
    }

    static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }
}
