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
package org.apache.camel.dsl.jbang.core.commands.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.tooling.model.LanguageModel;

/**
 * What a language cannot do, as one table: each limit names its languages, when an evaluation hits it (the expression,
 * and the error when it failed), and the hint, which says what to write instead (CAMEL-28806). camel_eval_expression
 * adds the hints of the limits an evaluation hits to its answer: to its error, and to a result that is empty, null or
 * text where a value was meant.
 * <p>
 * The limits are those the models of the local-model benchmark ran into (q4q to q4s, Dec 2026, about 1,400
 * evaluations): about 270 evaluations tried to sum qty * price over lines in simple or jsonpath, which cannot
 * calculate; ${...} was written in groovy and jsonpath, whose syntax has none; and options the language does not have
 * were tried one after the other, such as unmarshal: json and parseBody: true for groovy. Where the path of an
 * expression finds nothing, {@link DocumentPaths} and {@link XmlPaths} say what the body has there instead (the
 * prefixes of an XPath among them); where the body is not what the language reads, {@link BodyKinds}.
 */
final class LanguageLimits {

    /**
     * A limit of one or more languages.
     *
     * @param name      the name of the limit, for the tests
     * @param languages the languages that have it, none for all
     * @param alone     whether its hint is the only one when the evaluation hits it: the expression is of another
     *                  language, so what this language cannot do does not matter
     * @param hint      the hint for an expression (and the error when it failed, else null), or null when the
     *                  evaluation did not hit the limit
     */
    record Limit(String name, Set<String> languages, boolean alone, Hint hint) {
    }

    @FunctionalInterface
    interface Hint {
        String of(CamelCatalog catalog, String language, String expression, String error);
    }

    // one value times another: qty * price, ${body[qty]} * ${body[price]}, @.qty * @.price, it.qty*it.price; not the
    // wildcard of a path ([*], .*), which has no name before it
    private static final Pattern MULTIPLY
            = Pattern.compile("([\\w.\\[\\]'\"@#]*[\\w'\"])[}\\])]*\\s*\\*\\s*[$#@{(]*([\\w.\\[\\]'\"@]*\\w)");

    // what simple has not: a lambda, a stream, a projection or a sum of a list
    private static final Pattern SIMPLE_CALCULATES = Pattern.compile("->|\\.stream\\(|\\.sum\\(|\\.!\\[|\\.\\{");

    // a calculation of numbers inside a function, ${round(3 * 12.5, 2)}: not a negative number after a comma, nor the
    // exponent of a number (1.4E-8), nor a date or a path
    private static final Pattern LITERAL_ARITHMETIC
            = Pattern.compile("(?<![\\w.])\\d+(?:\\.\\d+)?\\s*[-+*/]\\s*-?\\d+(?:\\.\\d+)?(?![\\w.])");

    private static final Pattern LAST_NAME = Pattern.compile("([A-Za-z_]\\w*)['\"\\]]*$");

    // a step of a path from the body: .lines, [lines], ['lines'], [0]
    private static final Pattern STEP
            = Pattern.compile("\\.([A-Za-z_]\\w*)(?!\\w|\\s*\\()|\\[\\s*['\"]?([A-Za-z_]\\w*)['\"]?\\s*]"
                              + "|\\[(\\d+)]");

    private static final Pattern PATH_START = Pattern.compile("\\bbody(?=[.\\[])|\\$(?=[.\\[])");

    // the groovy script parsed ${...} as a call of a method named $ with a closure
    private static final String GROOVY_DOLLAR = "No signature of method: $ for class";

    private static final Pattern OPTION_BINDING = Pattern.compile("Error binding property \\(([\\w.-]+)=");

    private static final Pattern SIMPLE_JSONPATH_TWO_ARGUMENTS
            = Pattern.compile("jsonpath\\(\\s*\\$\\s*,\\s*['\"]?([^'\")]*)['\"]?");

    private static final Pattern SIMPLE_JSONPATH_METHOD = Pattern.compile("jsonpath\\(([^)]*)\\)\\.(\\w+)\\(");

    private static final Pattern SIMPLE_NESTED_LANGUAGE = Pattern.compile("\\$\\{\\s*(groovy|xquery|mvel|js)\\s*[:(]");

    private static final Pattern XQUERY_RESULT_TYPE = Pattern.compile("ResultType: ([\\w.$]+) not supported");

    /** The table. */
    static final List<Limit> LIMITS = List.of(
            new Limit(
                    "simpleSyntax", Set.of("groovy", "jsonpath", "jq", "xpath", "xquery", "mvel", "ognl", "spel"), true,
                    LanguageLimits::simpleSyntax),
            new Limit("nestedLanguage", Set.of("simple"), true, LanguageLimits::nestedLanguage),
            new Limit("calculation", Set.of("simple", "jsonpath"), false, LanguageLimits::calculation),
            new Limit("simpleJsonPath", Set.of("simple"), false, LanguageLimits::simpleJsonPath),
            new Limit("unknownOption", Set.of(), false, LanguageLimits::unknownOption),
            new Limit("xqueryResultType", Set.of("xquery"), false, LanguageLimits::xqueryResultType));

    private LanguageLimits() {
    }

    /**
     * The hints of the limits the evaluation hits.
     *
     * @param error the error of the evaluation, or null when it gave a value
     */
    static List<String> hints(CamelCatalog catalog, String language, String expression, String error) {
        List<String> answer = new ArrayList<>();
        if (language == null || expression == null) {
            return answer;
        }
        for (Limit limit : LIMITS) {
            if (limit.languages().isEmpty() || limit.languages().contains(language)) {
                String hint = limit.hint().of(catalog, language, expression, error);
                if (hint != null && limit.alone()) {
                    return new ArrayList<>(List.of(hint));
                }
                if (hint != null) {
                    answer.add(hint);
                }
            }
        }
        return answer;
    }

    /**
     * Simple and JSONPath select values and cannot calculate over a list: the hint is the groovy expression, built from
     * the names of the expression where it can, as body.lines.sum { it.qty * it.price }.
     */
    static String calculation(CamelCatalog catalog, String language, String expression, String error) {
        Matcher m = MULTIPLY.matcher(expression);
        boolean multiplies = m.find();
        boolean calculates = "jsonpath".equals(language)
                ? JsonPathChecks.calculation(expression) != null
                : multiplies && !isNumber(m.group(1)) || SIMPLE_CALCULATES.matcher(expression).find();
        if (!calculates) {
            return "simple".equals(language) ? literalArithmetic(expression) : null;
        }
        String groovy = groovyForm(expression, multiplies ? m : null);
        return ("jsonpath".equals(language)
                ? "JSONPath selects values and cannot calculate"
                : "simple cannot calculate over a list (no lambdas, streams or sums of fields)")
               + ": groovy can, on the body as a route has it after unmarshal: json, such as " + groovy
               + " (evaluate it with language groovy; in a route, a groovy expression computes it)";
    }

    /**
     * Arithmetic of numbers inside a simple function, such as ${round(3 * 12.5, 2)}: simple has no arithmetic
     * operators, and the math functions fail as the argument is not a number. In the local-model benchmark (q4t, Dec
     * 2026, transform-order-mapping step 1) a model tried round() with * and + 20 times. There is no list to sum here,
     * so the hint is the calculation in groovy as it is (CAMEL-28826).
     */
    private static String literalArithmetic(String expression) {
        Matcher m = LITERAL_ARITHMETIC.matcher(expression);
        while (m.find()) {
            if (insideFunction(expression, m.start())) {
                return "simple has no arithmetic operators (+ - * /), so " + m.group() + " is not calculated: groovy"
                       + " can, such as " + m.group() + " (evaluate it with language groovy; in a route, a groovy"
                       + " expression computes it)";
            }
        }
        return null;
    }

    /** Whether the index of the text is inside a function, ${...}: the text between functions is plain text. */
    private static boolean insideFunction(String expression, int index) {
        int depth = 0;
        for (int i = 0; i < index; i++) {
            char c = expression.charAt(i);
            if (c == '$' && i + 1 < index && expression.charAt(i + 1) == '{') {
                depth++;
                i++;
            } else if (c == '}' && depth > 0) {
                depth--;
            }
        }
        return depth > 0;
    }

    /** The groovy expression that sums a product over the list the expression reads, as near to its names as can be. */
    static String groovyForm(String expression, Matcher multiply) {
        String left = multiply != null ? lastName(multiply.group(1)) : null;
        String right = multiply != null ? lastName(multiply.group(2)) : null;
        String product = left != null && right != null && !left.equals(right)
                ? "it." + left + " * it." + right : "it.qty * it.price";
        return "body" + listPath(expression, left, right) + ".sum { " + product + " }";
    }

    private static String lastName(String token) {
        Matcher m = LAST_NAME.matcher(token);
        return m.find() && !"body".equals(m.group(1)) ? m.group(1) : null;
    }

    /** The path of the list from the body ($ for JSONPath), up to where the expression goes into its elements. */
    private static String listPath(String expression, String left, String right) {
        Matcher start = PATH_START.matcher(expression);
        if (!start.find()) {
            return ".items";
        }
        List<String> steps = new ArrayList<>();
        Matcher step = STEP.matcher(expression);
        int at = start.end();
        while (step.find(at) && step.start() == at) {
            String name = step.group(1) != null ? step.group(1) : step.group(2);
            if (name != null && (name.equals(left) || name.equals(right))) {
                break;
            }
            steps.add(name != null ? "." + name : "[" + step.group(3) + "]");
            at = step.end();
        }
        // an index that picks one element of the list: the sum goes over all of them
        if (steps.size() > 1 && steps.get(steps.size() - 1).startsWith("[")) {
            steps.remove(steps.size() - 1);
        }
        return steps.isEmpty() ? ".items" : String.join("", steps);
    }

    private static boolean isNumber(String token) {
        return token.chars().allMatch(c -> Character.isDigit(c) || c == '.');
    }

    /** ${...} is the syntax of simple, which groovy, jsonpath and the others do not have. */
    static String simpleSyntax(CamelCatalog catalog, String language, String expression, String error) {
        String text = expression.strip();
        boolean whole = text.startsWith("${") && text.endsWith("}");
        boolean groovyCall = "groovy".equals(language) && error != null && error.contains(GROOVY_DOLLAR);
        if (!whole && !groovyCall) {
            return null;
        }
        if ("groovy".equals(language)) {
            String inner = whole ? text.substring(2, text.length() - 1).strip() : null;
            if (inner != null && inner.startsWith("groovy:")) {
                inner = inner.substring("groovy:".length()).strip();
            }
            boolean script = inner != null && !inner.contains("${");
            return "${...} is the syntax of simple, not of groovy: a groovy expression is the script alone"
                   + (script ? ", " + inner : ", such as body.lines.sum { it.qty * it.price }");
        }
        return "${...} is the syntax of simple, not of " + language + ": this is a simple expression, so evaluate it"
               + " with language simple";
    }

    /** Simple has no groovy function: ${groovy:...} is text it does not read as a script. */
    static String nestedLanguage(CamelCatalog catalog, String language, String expression, String error) {
        Matcher m = SIMPLE_NESTED_LANGUAGE.matcher(expression);
        // the error of a newer simple says so already
        if (!m.find() || error != null && error.contains("is a language")) {
            return null;
        }
        return m.group(1) + " is a language of its own, not a function of simple: evaluate the script alone with"
               + " language " + m.group(1) + ", and in a route write it as a " + m.group(1) + " expression";
    }

    /** The jsonpath function of simple takes the path alone, and a method after it is read as part of the path. */
    static String simpleJsonPath(CamelCatalog catalog, String language, String expression, String error) {
        Matcher two = SIMPLE_JSONPATH_TWO_ARGUMENTS.matcher(expression);
        if (two.find()) {
            String path = two.group(1).strip();
            path = path.startsWith("$") ? path : "$." + path;
            return "${jsonpath(...)} takes the path alone, and reads the body: ${jsonpath(" + path + ")}";
        }
        Matcher method = SIMPLE_JSONPATH_METHOD.matcher(expression);
        if (method.find() && error != null) {
            return "a method after ${jsonpath(...)} is read as part of the path: JSONPath has functions of its own"
                   + " (${jsonpath(" + method.group(1).strip() + ".length())} counts), and groovy does the rest";
        }
        return null;
    }

    /** An option the language does not have: the options it has, from the catalog. */
    static String unknownOption(CamelCatalog catalog, String language, String expression, String error) {
        Matcher m = error != null ? OPTION_BINDING.matcher(error) : null;
        if (m == null || !m.find()) {
            return null;
        }
        List<String> names = new ArrayList<>();
        try {
            LanguageModel model = catalog != null ? catalog.languageModel(language) : null;
            if (model != null) {
                model.getOptions().forEach(o -> names.add(o.getName()));
            }
        } catch (Exception e) {
            // the catalog does not know the language: the hint without its options
        }
        // id is the id of the node in a route, and expression the text itself
        names.remove("id");
        names.remove("expression");
        if (names.contains(m.group(1))) {
            // the language has the option, but not the value given: the error says why (CAMEL-28823)
            return null;
        }
        return language + " has no option " + m.group(1)
               + (names.isEmpty() ? "" : "; its options are " + String.join(", ", names))
               + (BodyKinds.reader(language) == BodyKinds.Reader.DATA
                       ? "; no option parses the body: this tool evaluates on JSON text parsed as after unmarshal:"
                         + " json, and a route unmarshals it in a step before"
                       : "");
    }

    /**
     * The result types xquery takes, and that its default result, a DOM Document, cannot hold text, a number or more
     * than one element: string(...) fails with HIERARCHY_REQUEST_ERR unless resultType is java.lang.String.
     */
    static String xqueryResultType(CamelCatalog catalog, String language, String expression, String error) {
        if (error != null && error.contains("HIERARCHY_REQUEST_ERR")) {
            return "the result of xquery is a DOM Document by default, which cannot hold text, a number or more than one"
                   + " element: pass resultType java.lang.String (in a route too)";
        }
        Matcher m = error != null ? XQUERY_RESULT_TYPE.matcher(error) : null;
        if (m == null || !m.find()) {
            return null;
        }
        return "xquery takes resultType java.lang.String, java.util.Collection (a List of the items) or"
               + " org.w3c.dom.Node; leave it out for the result as XML";
    }
}
