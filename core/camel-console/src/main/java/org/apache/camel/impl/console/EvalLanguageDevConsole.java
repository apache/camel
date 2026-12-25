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
package org.apache.camel.impl.console;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.Predicate;
import org.apache.camel.spi.Language;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.BodyFacts;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.json.JsonRecordSupport;
import org.apache.camel.util.json.Jsoner;

@DevConsole(name = "eval-language", displayName = "Evaluate Language",
            description = "Evaluates an expression or predicate of a Camel language (simple by default) against a message with the given body, headers and variables, and returns the result",
            readOnly = false)
public class EvalLanguageDevConsole extends AbstractDevConsole {

    public record Response(
            @Metadata(description = "The evaluation status, success or failed (only present when a template was given)") String status,
            @Metadata(description = "The result as text (only present on success)") String result,
            @Metadata(description = "The Java class of the result, such as java.util.ArrayList (only present on success, for an expression whose result is not null)") String resultClass,
            @Metadata(description = "The shape of a result that is data: the keys of a Map, the size of a List and what its elements are (only present for a Map, a collection or an array)") String resultShape,
            @Metadata(description = "The result as JSON, which reads better than its text for a Map or a List (only present for a Map, a collection or an array that JSON can hold)") String resultJson,
            @Metadata(description = "The exception, as an opaque JSON object (only present on failure)") Map<String, Object> exception) {
    }

    /**
     * The name of the language, such as simple, jsonpath or xpath
     */
    @Metadata(label = "query", description = "The name of the language, such as simple, jsonpath or xpath",
              javaType = "java.lang.String", defaultValue = "simple")
    public static final String LANGUAGE = "language";

    /**
     * The expression or predicate to evaluate, in the given language. Property placeholders ({{key}}) are resolved
     * first. Nothing is evaluated when it is not set
     */
    @Metadata(label = "query",
              description = "The expression or predicate to evaluate, in the given language. Property placeholders ({{key}}) are resolved first. Nothing is evaluated when it is not set",
              javaType = "java.lang.String")
    public static final String TEMPLATE = "template";

    /**
     * Whether to evaluate the template as a predicate, with a true or false result, instead of as an expression
     */
    @Metadata(label = "query",
              description = "Whether to evaluate the template as a predicate, with a true or false result, instead of as an expression",
              javaType = "java.lang.Boolean", defaultValue = "false")
    public static final String PREDICATE = "predicate";

    /**
     * The message body to evaluate against
     */
    @Metadata(label = "query", description = "The message body to evaluate against", javaType = "java.lang.String")
    public static final String BODY = "body";

    /**
     * The message headers to evaluate against, as a map of header names to values (a value that is not a map is
     * ignored)
     */
    @Metadata(label = "query",
              description = "The message headers to evaluate against, as a map of header names to values (a value that is not a map is ignored)",
              javaType = "java.lang.String")
    public static final String HEADERS = "headers";

    /**
     * The exchange variables to evaluate against, as a map of variable names to values (a value that is not a map is
     * ignored)
     */
    @Metadata(label = "query",
              description = "The exchange variables to evaluate against, as a map of variable names to values (a value that is not a map is ignored)",
              javaType = "java.lang.String")
    public static final String VARIABLES = "variables";

    /**
     * Optional type of the result, as a class name such as java.lang.String, passed to the language as its resultType
     * option, as in a route (not used for a predicate)
     */
    @Metadata(label = "query",
              description = "Optional type of the result, as a class name such as java.lang.String, passed to the language"
                            + " as its resultType option, as in a route (not used for a predicate)",
              javaType = "java.lang.String")
    public static final String RESULT_TYPE = "resultType";

    /**
     * Options of the language, as a map of option names to values, as the expression has them in a route, such as
     * namespace for xpath (a map of prefixes to URIs) or suppressExceptions for jsonpath (a value that is not a map is
     * ignored)
     */
    @Metadata(label = "query",
              description = "Options of the language, as a map of option names to values, as the expression has them in a"
                            + " route, such as namespace for xpath (a map of prefixes to URIs) or suppressExceptions for"
                            + " jsonpath (a value that is not a map is ignored)",
              javaType = "java.lang.String")
    public static final String OPTIONS = "options";

    public EvalLanguageDevConsole() {
        super("camel", "eval-language", "Evaluate Language",
              "Evaluates an expression or predicate of a Camel language (simple by default) against a message with the given body, headers and variables, and returns the result");
    }

    @Override
    protected String doCallText(Map<String, Object> options) {
        StringBuilder sb = new StringBuilder();

        String language = optionString(options, LANGUAGE);
        if (language == null) {
            language = "simple";
        }
        String template = optionString(options, TEMPLATE);
        if (template != null) {
            Exchange dummy = new DefaultExchange(getCamelContext());
            dummy.getMessage().setBody(options.get(BODY));
            var headers = options.get(HEADERS);
            if (headers instanceof Map map) {
                dummy.getMessage().setHeaders(map);
            }
            var variables = options.get(VARIABLES);
            if (variables instanceof Map map2) {
                map2.forEach((k, v) -> dummy.setVariable(k.toString(), v));
            }

            String out;
            String type = null;
            try {
                boolean predicate = optionBoolean(options, PREDICATE, false);
                template = resolvePlaceholders(template);
                if (predicate) {
                    Predicate pre = createPredicate(language, template, options);
                    out = pre.matches(dummy) ? "true" : "false";
                } else {
                    Expression exp = createExpression(language, template, options);
                    Object value = exp.evaluate(dummy, Object.class);
                    out = text(dummy, value, exp);
                    type = value != null ? value.getClass().getName() : null;
                    String shape = BodyFacts.shape(value);
                    if (shape != null) {
                        type = type + ": " + shape;
                    }
                }
            } catch (Exception e) {
                out = "Error: " + e.getMessage();
            }
            sb.append(String.format("%nEvaluating (%s): %s", language, template));
            sb.append("\n");
            sb.append(out);
            if (type != null) {
                sb.append(String.format("%n(%s)", type));
            }
        }
        return sb.toString();
    }

    /**
     * The expression, with the resultType option of the language when one is given, as a route passes it: an XPath
     * function such as string() or count() then gives its value, where the default result of xpath is nodes.
     */
    private Expression createExpression(String language, String template, Map<String, Object> options)
            throws Exception {
        Expression answer = newExpression(language, template, options);
        // as a route does: xquery compiles its query in init, and without it fails with "config is null"
        // (CAMEL-28806)
        answer.init(getCamelContext());
        return answer;
    }

    private Expression newExpression(String language, String template, Map<String, Object> options)
            throws Exception {
        Map<String, Object> languageOptions = languageOptions(options);
        if (languageOptions != null) {
            String resultType = optionString(options, RESULT_TYPE);
            if (resultType != null && !resultType.isBlank()) {
                languageOptions.putIfAbsent(RESULT_TYPE, resultType.strip());
            }
            return LanguageOptions.createExpression(getCamelContext(), language, template, languageOptions);
        }
        Language lan = getCamelContext().resolveLanguage(language);
        String resultType = optionString(options, RESULT_TYPE);
        if (resultType == null || resultType.isBlank()) {
            return lan.createExpression(template);
        }
        Class<?> type = getCamelContext().getClassResolver().resolveClass(resultType.strip());
        if (type == null) {
            throw new IllegalArgumentException("resultType " + resultType + " is not a class on the classpath");
        }
        return lan.createExpression(template, new Object[] { type });
    }

    private Predicate createPredicate(String language, String template, Map<String, Object> options) throws Exception {
        Map<String, Object> languageOptions = languageOptions(options);
        Predicate answer = languageOptions != null
                ? LanguageOptions.createPredicate(getCamelContext(), language, template, languageOptions)
                : getCamelContext().resolveLanguage(language).createPredicate(template);
        answer.init(getCamelContext());
        return answer;
    }

    /** The options of the language as a route sets them (CAMEL-28604), or null when there are none. */
    private static Map<String, Object> languageOptions(Map<String, Object> options) {
        if (options.get(OPTIONS) instanceof Map<?, ?> map && !map.isEmpty()) {
            Map<String, Object> answer = new LinkedHashMap<>();
            map.forEach((k, v) -> answer.put(String.valueOf(k), v));
            return answer;
        }
        return null;
    }

    /**
     * The value as text, as the type converter gives it, so an XPath node list shows its XML; the value itself is kept,
     * so the answer can say what class it is, which the text does not tell (CAMEL-28597). An object the type converter
     * has no text for, other than its toString(), is asked of the expression as text instead, as before: a DataSonnet
     * Document gives its content that way, and its toString() would show the wrapper.
     */
    private static String text(Exchange exchange, Object value, Expression expression) {
        if (value == null) {
            return null;
        }
        // the nodes of an XPath as a List show their XML, not [item: null] (CAMEL-28827)
        String elements = BodyFacts.elementsText(exchange, value);
        if (elements != null) {
            return elements;
        }
        String text = exchange.getContext().getTypeConverter().tryConvertTo(String.class, exchange, value);
        if (text == null || BodyFacts.shape(value) == null && BodyFacts.isOnlyToString(value, text)) {
            try {
                String asText = expression.evaluate(exchange, String.class);
                if (asText != null) {
                    return asText;
                }
            } catch (Exception e) {
                // the value was given: its toString() is the text then
            }
            return text != null ? text : value.toString();
        }
        return text;
    }

    /**
     * Resolves property placeholders in the template first, as the route loaders do before a language parses the text,
     * so that {{myPeriod}} or ${body} > {{myThreshold}} evaluate as they would in a route (CAMEL-24698).
     */
    private String resolvePlaceholders(String template) {
        if (template != null && template.contains("{{")) {
            return getCamelContext().resolvePropertyPlaceholders(template);
        }
        return template;
    }

    /**
     * The data as JSON, as the transform action gives a body that is data (CAMEL-24908): the text of a Map or a List is
     * its toString, which reads almost like JSON but is not ({sku=MUG}). Null for a value JSON does not have.
     */
    static String json(Object value) {
        try {
            return Jsoner.serialize(value);
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        String language = optionString(options, LANGUAGE);
        if (language == null) {
            language = "simple";
        }

        String status = null;
        String result = null;
        String resultClass = null;
        String resultShape = null;
        String resultJson = null;
        Map<String, Object> exception = null;

        String template = optionString(options, TEMPLATE);
        if (template != null) {
            Exchange dummy = new DefaultExchange(getCamelContext());
            dummy.getMessage().setBody(options.get(BODY));
            var headers = options.get(HEADERS);
            if (headers instanceof Map map) {
                dummy.getMessage().setHeaders(map);
            }
            var variables = options.get(VARIABLES);
            if (variables instanceof Map map2) {
                map2.forEach((k, v) -> dummy.setVariable(k.toString(), v));
            }

            Exception cause = null;
            String out = null;
            Object value = null;
            try {
                boolean predicate = optionBoolean(options, PREDICATE, false);
                template = resolvePlaceholders(template);
                if (predicate) {
                    Predicate pre = createPredicate(language, template, options);
                    out = pre.matches(dummy) ? "true" : "false";
                } else {
                    Expression exp = createExpression(language, template, options);
                    value = exp.evaluate(dummy, Object.class);
                    out = text(dummy, value, exp);
                }
            } catch (Exception e) {
                cause = e;
            }

            if (cause != null) {
                status = "failed";
                exception = MessageHelper.dumpExceptionAsJSonObject(cause).getMap("exception");
            } else {
                status = "success";
                result = out;
                resultClass = value != null ? value.getClass().getName() : null;
                resultShape = BodyFacts.shape(value);
                if (resultShape != null) {
                    resultJson = json(value);
                }
            }
        }

        Response response = new Response(status, result, resultClass, resultShape, resultJson, exception);
        return JsonRecordSupport.toJsonObject(response);
    }
}
