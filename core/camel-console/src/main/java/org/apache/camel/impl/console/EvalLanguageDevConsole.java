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
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.json.JsonRecordSupport;

@DevConsole(name = "eval-language", displayName = "Evaluate Language",
            description = "Evaluates an expression or predicate of a Camel language (simple by default) against a message with the given body, headers and variables, and returns the result",
            readOnly = false)
public class EvalLanguageDevConsole extends AbstractDevConsole {

    public record Response(
            @Metadata(description = "The evaluation status, success or failed (only present when a template was given)") String status,
            @Metadata(description = "The result as text (only present on success)") String result,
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
            try {
                boolean predicate = optionBoolean(options, PREDICATE, false);
                template = resolvePlaceholders(template);
                if (predicate) {
                    Predicate pre = createPredicate(language, template, options);
                    out = pre.matches(dummy) ? "true" : "false";
                } else {
                    Expression exp = createExpression(language, template, options);
                    out = exp.evaluate(dummy, String.class);
                }
            } catch (Exception e) {
                out = "Error: " + e.getMessage();
            }
            sb.append(String.format("%nEvaluating (%s): %s", language, template));
            sb.append("\n");
            sb.append(out);
        }
        return sb.toString();
    }

    /**
     * The expression, with the resultType option of the language when one is given, as a route passes it: an XPath
     * function such as string() or count() then gives its value, where the default result of xpath is nodes.
     */
    private Expression createExpression(String language, String template, Map<String, Object> options)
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
        return languageOptions != null
                ? LanguageOptions.createPredicate(getCamelContext(), language, template, languageOptions)
                : getCamelContext().resolveLanguage(language).createPredicate(template);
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
     * Resolves property placeholders in the template first, as the route loaders do before a language parses the text,
     * so that {{myPeriod}} or ${body} > {{myThreshold}} evaluate as they would in a route (CAMEL-24698).
     */
    private String resolvePlaceholders(String template) {
        if (template != null && template.contains("{{")) {
            return getCamelContext().resolvePropertyPlaceholders(template);
        }
        return template;
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        String language = optionString(options, LANGUAGE);
        if (language == null) {
            language = "simple";
        }

        String status = null;
        String result = null;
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
            try {
                boolean predicate = optionBoolean(options, PREDICATE, false);
                template = resolvePlaceholders(template);
                if (predicate) {
                    Predicate pre = createPredicate(language, template, options);
                    out = pre.matches(dummy) ? "true" : "false";
                } else {
                    Expression exp = createExpression(language, template, options);
                    out = exp.evaluate(dummy, String.class);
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
            }
        }

        Response response = new Response(status, result, exception);
        return JsonRecordSupport.toJsonObject(response);
    }
}
