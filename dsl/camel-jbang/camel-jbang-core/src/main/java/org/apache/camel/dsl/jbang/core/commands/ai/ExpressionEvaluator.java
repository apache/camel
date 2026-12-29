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

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.Predicate;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.LanguageValidationResult;
import org.apache.camel.dsl.jbang.assist.SimpleChecks;
import org.apache.camel.dsl.jbang.assist.YamlLines;
import org.apache.camel.dsl.jbang.core.common.ActionClient;
import org.apache.camel.dsl.jbang.core.common.HeaderText;
import org.apache.camel.dsl.jbang.core.common.ScratchContextHelper;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.console.LanguageOptions;
import org.apache.camel.main.download.DependencyDownloaderClassLoader;
import org.apache.camel.main.download.MavenDependencyDownloader;
import org.apache.camel.spi.Language;
import org.apache.camel.support.BodyFacts;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.tooling.model.LanguageModel;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * Evaluates an expression for an AI agent: inside the running integration when one is selected (the way
 * {@code camel cmd eval} does, so the expression sees the real context), otherwise locally in a scratch CamelContext
 * with the languages on the CLI's classpath, so a simple expression can be checked before it is written into a route
 * that is not running yet. The result is the value, or the parser or evaluation error, so the tool doubles as a
 * validator.
 */
public final class ExpressionEvaluator {

    private static final Pattern PREDICATE_OPERATOR = Pattern.compile(
            "\\s(==|=~|!=|!=~|!~|==~|>|>=|<|<=|~~|!~~|contains|!contains|containsIgnoreCase|!containsIgnoreCase|regex"
                                                                      + "|!regex|in|!in|is|!is|range|!range|startsWith|!startsWith|endsWith"
                                                                      + "|!endsWith|equals|!equals|equalsIgnoreCase|!equalsIgnoreCase|&&|\\|\\|)\\s");

    // and, or and not are also words of text, as in Hello ${body} and welcome: they make a predicate only when it
    // starts with a function, a group or a negation, and they join two of these
    private static final Pattern PREDICATE_START = Pattern.compile("^\\s*(\\$\\{|\\(|!|not\\s)");
    private static final Pattern PREDICATE_WORD = Pattern.compile("[})'\"]\\s+(and|or)\\s+(\\$\\{|\\(|!|not\\s)");
    private static final Pattern NOT_WORD = Pattern.compile("^\\s*not\\s+(\\$\\{|\\()");

    // a path that ends with a filter: $[?(@.sku == 'CAMEL-MUG')]
    private static final Pattern FILTER_ENDS_PATH = Pattern.compile("\\)]\\s*$");

    // the JDK's XPath asked for nodes, the default result of the xpath language, by a function that gives a value
    private static final Pattern XPATH_NOT_NODES = Pattern.compile("Can not convert #(STRING|BOOLEAN|NUMBER) to a NodeList");

    private ExpressionEvaluator() {
    }

    /**
     * An expression that failed in the integration, with the notes of the tool after its error: the evaluation on the
     * body parsed from its JSON text reads the error alone, and gives the notes again for its own answer, so they are
     * not in it twice (CAMEL-28806).
     */
    static final class FailedInIntegration extends ToolExecutionException {

        private final String error;

        FailedInIntegration(String message, boolean sameEachTime, String error) {
            super(message, sameEachTime);
            this.error = error;
        }
    }

    /**
     * What to evaluate, and the message to evaluate it against.
     *
     * @param language   the language, simple by default
     * @param expression the expression
     * @param body       the message body, or null for an empty one
     * @param headers    the message headers, or null for none
     * @param variables  the exchange variables, or null for none
     * @param predicate  whether to evaluate it as a predicate; null guesses it for simple (an operator) and is false
     *                   for the other languages
     * @param resultType the class of the result, such as java.lang.String, as the resultType of the language in a
     *                   route, or null for the language's own (nodes for xpath)
     * @param options    the options of the language as the expression has them in a route, such as the namespace of an
     *                   xpath, or null for none
     */
    public record Request(
            String language, String expression, String body, Map<String, Object> headers,
            Map<String, Object> variables, Boolean predicate, String resultType, Map<String, Object> options) {

        public Request(String language, String expression, String body) {
            this(language, expression, body, null, null, null, null);
        }

        public Request(String language, String expression, String body, Map<String, Object> headers,
                       Map<String, Object> variables, Boolean predicate, String resultType) {
            this(language, expression, body, headers, variables, predicate, resultType, null);
        }

        boolean hasOptions() {
            return options != null && !options.isEmpty();
        }

        boolean isPredicate() {
            return Boolean.TRUE.equals(predicate);
        }
    }

    /**
     * Headers or variables as the tool takes them: a JSON object, whose values keep their JSON type (so a list of rows
     * works for a groovy headers.rows[0].total), or key=value lines as camel_runtime_send takes headers, whose values
     * are text.
     *
     * @param  name                   the argument, headers or variables, for the error
     * @param  text                   the argument, or null
     * @return                        the values by name, or null when there are none
     * @throws ToolExecutionException when the text is neither
     */
    public static Map<String, Object> parseValues(String name, String text) {
        try {
            return HeaderText.parse(name, text);
        } catch (IllegalArgumentException e) {
            throw new ToolExecutionException(e.getMessage());
        }
    }

    /** Whether a simple expression is a predicate: it has a comparison or logical operator and no ternary or elvis. */
    public static boolean looksLikePredicate(String expression) {
        if (expression == null || expression.contains(" ? ") || expression.contains(" ?: ")) {
            return false;
        }
        return PREDICATE_OPERATOR.matcher(expression).find() || NOT_WORD.matcher(expression).find()
                || PREDICATE_START.matcher(expression).find() && PREDICATE_WORD.matcher(expression).find();
    }

    /**
     * @param  ctx        the context; its selected process evaluates the expression when it has one
     * @param  language   the language, simple by default
     * @param  expression the expression
     * @param  body       the message body, or null for an empty one
     * @return            language, expression, predicate, status (ok or error) and the result or error
     */
    public static JsonObject evaluate(ToolContext ctx, String language, String expression, String body) {
        return evaluate(ctx, new Request(language, expression, body));
    }

    /**
     * @param  ctx     the context; its selected process evaluates the expression when it has one
     * @param  request the expression, and the message to evaluate it against
     * @return         language, expression, predicate, status (ok or error) and the result or error
     */
    public static JsonObject evaluate(ToolContext ctx, Request request) {
        String lang = request.language() == null || request.language().isBlank() ? "simple" : request.language();
        String expression = request.expression();
        String body = request.body();
        boolean predicate = request.predicate() != null
                ? request.predicate() : "simple".equals(lang) && looksLikePredicate(expression);
        String resultType = request.resultType() == null || request.resultType().isBlank()
                ? null : request.resultType().strip();
        JsonObject result = new JsonObject();
        result.put("language", lang);
        result.put("expression", expression);
        if (predicate) {
            result.put("predicate", true);
        } else if (resultType != null) {
            result.put("resultType", resultType);
        }
        String noBody = noBodyNote(lang, expression, body);
        if (noBody != null) {
            result.put("note", noBody);
        }
        if (predicate && resultType != null) {
            addNote(result, "resultType is not used for a predicate, which gives true or false");
            resultType = null;
        }
        Request r = new Request(
                lang, expression, body, request.headers(), request.variables(), predicate, resultType,
                request.options());
        String older = ctx.hasProcess() && r.hasOptions() ? beforeOptions(ctx) : null;
        if (older != null) {
            // an integration before Camel 4.25 ignores the options: an answer that only said so had a model repeat the
            // same call until its budget ran out, so the options are tried here instead
            addNote(result, "the integration runs Camel " + older + ", which ignores options (taken from Camel 4.25"
                            + " on), so this was evaluated locally");
            result.put("evaluatedIn", "a local scratch context (the options need Camel 4.25)");
            evaluateLocally(ctx, r, result);
        } else if (ctx.hasProcess()) {
            result.put("evaluatedIn", "the running integration (pid " + ctx.pid() + ")");
            try {
                evaluateInProcess(ctx, r, result);
            } catch (ToolExecutionException e) {
                // the error of the integration alone: its notes are given again for the answer on the parsed body
                String error = e instanceof FailedInIntegration f ? f.error : e.getMessage();
                if (!evaluateOnParsedBody(ctx, r, result, error)) {
                    throw e;
                }
            }
        } else {
            result.put("evaluatedIn", "a local scratch context (no integration selected)");
            evaluateLocally(ctx, r, result);
        }
        // not again when the answer is already the one on the parsed body, as after a failure in the integration
        if ("error".equals(result.getString("status")) && !PARSED_BODY.equals(result.getString("evaluatedIn"))) {
            evaluateOnParsedBody(ctx, r, result, result.getString("error"));
        }
        String unheld = resultTypeNote(ctx, r, result, older == null && ctx.hasProcess());
        addNullAndElvisNotes(ctx, result, r, unheld);
        addFilterNote(result, lang, expression);
        addXPathHint(result, lang, expression);
        addHints(ctx, r, result);
        showResultAsJson(result);
        return result;
    }

    /**
     * The hints of the two general checks (CAMEL-28806): what the language cannot do ({@link LanguageLimits}), and
     * whether the body is text the language reads ({@link BodyKinds}). Added to an error, and to a result that gives
     * nothing (null, empty, or an empty list), or that is the text of a calculation simple did not do; an empty result
     * with no other note says what the body has.
     */
    static void addHints(ToolContext ctx, Request r, JsonObject result) {
        String error = "error".equals(result.getString("status")) ? result.getString("error") : null;
        Object value = result.get("result");
        boolean nothing = error == null && (value == null || NOTHING_FOUND.matcher(value.toString().strip()).matches()
                || value.toString().isBlank());
        // the text of a calculation, such as 3 * 12.5, gets what the language cannot do, and not what the body is
        boolean calculated = error == null && !nothing && value.toString().contains("*");
        List<String> hints = hints(ctx, r, error, nothing, calculated);
        if (error != null && hints.stream().anyMatch(h -> h.startsWith("the body is"))) {
            // the language's own answer that the text is to unmarshal as json, which the note says right
            result.put("error", BodyKinds.withoutUnmarshalAdvice(error, r.body()));
        }
        if (nothing && hints.isEmpty() && result.get("note") == null && readsBody(r)) {
            String facts = BodyKinds.facts(r.language(), r.expression(), r.body());
            if (facts != null) {
                hints.add("it gives nothing: " + facts);
            }
        }
        hints.forEach(h -> addNote(result, h));
    }

    /**
     * The hints of {@link LanguageLimits} and {@link BodyKinds} for an evaluation that failed with the error, or gave
     * nothing, or gave the text of a calculation (calculated: the limits only).
     */
    private static List<String> hints(
            ToolContext ctx, Request r, String error, boolean nothing, boolean calculated) {
        List<String> hints = new ArrayList<>();
        String array = BodyKinds.arrayNote(r.language(), r.expression(), r.body());
        if (array != null) {
            hints.add(array);
        }
        if (error == null && !nothing && !calculated) {
            return hints;
        }
        hints.addAll(LanguageLimits.hints(ctx.catalog(), r.language(), r.expression(), error));
        String reader = calculated ? null : BodyKinds.readerNote(r.language(), r.expression(), r.body());
        if (reader != null) {
            hints.add(reader);
        }
        return hints;
    }

    /** Whether the expression reads the body: a language that reads a document always does. */
    private static boolean readsBody(Request r) {
        BodyKinds.Reader reader = BodyKinds.reader(r.language());
        return reader != null && (reader != BodyKinds.Reader.DATA || r.expression() != null
                && r.expression().contains("body"));
    }

    static final String NULL_NOTE = "evaluated to null: a header, property or variable that is not set (an evaluation has"
                                    + " only the headers and variables passed to it), or a function name that took in"
                                    + " the rest of the text";

    static final String NO_BODY_NOTE = "no body was passed, so the body is empty text (\"\"), not null as in a route"
                                       + " whose message has none (after a timer, for example); pass body to evaluate"
                                       + " against a value";

    /** Where an expression was evaluated again, on the body parsed from its JSON text. */
    static final String PARSED_BODY = "a local scratch context, with the body parsed from its JSON text";

    /** The languages that read their document from the body, and what that document is. */
    private static final Map<String, String> BODY_DOCUMENT
            = Map.of("jsonpath", "JSON", "jq", "JSON", "xpath", "XML", "xquery", "XML");

    // a header, exchange property or variable that simple reads by name: ${header.foo}, ${headers:foo},
    // ${header[foo]}, ${headerAs(foo, Integer)}, ${exchangeProperty.foo}, ${variable.foo}. A name in brackets or in
    // quotes is the whole name, as for simple: ${header['kafka.KEY']} reads the header kafka.KEY, not kafka
    private static final Pattern READS_BY_NAME = Pattern.compile(
            "\\$\\{\\s*(?:in\\.)?(header|exchangeProperty|variable)s?(?:[.:\\[]|As\\()\\s*['\"]?"
                                                                 + "((?<=\\[)[^\\]'\"]+|(?<=['\"])[^'\"]+|[\\w-]+)");

    /** The headers the error handler sets from the first redelivery on. */
    private static final Set<String> REDELIVERY_HEADERS
            = Set.of("CamelRedeliveryCounter", "CamelRedeliveryMaxCounter", "CamelRedelivered");

    /**
     * What to say when no body is passed and the expression reads it (r24): the body is then empty text, so ${body} ==
     * null answered false, and jsonpath failed with "json string can not be null or empty", which does not name the
     * body.
     */
    static String noBodyNote(String lang, String expression, String body) {
        if (body != null || expression == null) {
            return null;
        }
        String document = BODY_DOCUMENT.get(lang);
        if (document != null) {
            return "no body was passed: " + lang + " reads the " + document + " of the message body, so this was"
                   + " evaluated on empty text; pass the " + document + " as body";
        }
        return expression.contains("${body") ? NO_BODY_NOTE : null;
    }

    /**
     * Why a simple expression evaluated to null when it reads a header, an exchange property or a variable the
     * evaluation does not have, else {@link #NULL_NOTE}. r24 to r26 fail-well-error-handling step 2:
     * ${header.CamelRedeliveryCounter} was null, and the model looked for it as an exchange property, or in 11 lookups
     * of the Exchange API, and wrote nothing.
     */
    static String nullNote(
            String lang, String expression, Map<String, Object> headers, Map<String, Object> variables) {
        Matcher m = "simple".equals(lang) && expression != null ? READS_BY_NAME.matcher(expression) : null;
        while (m != null && m.find()) {
            String name = m.group(2).strip();
            boolean redelivery = REDELIVERY_HEADERS.contains(name);
            if ("exchangeProperty".equals(m.group(1))) {
                return "evaluated to null: the exchange property " + name + " is not set: an evaluation has no exchange"
                       + " properties" + (redelivery ? "; " + name + " is a header: ${header." + name + "}" : "");
            }
            if ("variable".equals(m.group(1))) {
                // a scoped variable, such as ${variable.global:foo}, keeps the generic note
                if (!expression.startsWith(":", m.end()) && (variables == null || !variables.containsKey(name))) {
                    return "evaluated to null: the variable " + name + " is not set: an evaluation has only the"
                           + " variables passed in variables";
                }
                continue;
            }
            // the headers of a message do not tell case
            if (headers == null || headers.keySet().stream().noneMatch(name::equalsIgnoreCase)) {
                return "evaluated to null: the header " + name + " is not set: an evaluation has only the headers"
                       + " passed in headers"
                       + (redelivery
                               ? "; the error handler sets it on the message it redelivers, from the first redelivery"
                                 + " on (the redelivered step and onRedelivery see it), so it is not set on the first"
                                 + " attempt; an onException that handles or continues the exchange, and a dead"
                                 + " letter channel, do not see it, because the error handler removes it before they"
                                 + " run"
                               : "");
            }
        }
        return NULL_NOTE;
    }

    /**
     * What an expression can read that changes from one call to the next: the clock, a random value, an id, a property,
     * a bean, a file, or the context or system of the integration.
     */
    private static final Pattern CHANGES = Pattern.compile("(?i)random|date|time|now|uuid|\\bid\\b|exchangeId|messageId"
                                                           + "|propert|\\{\\{|bean|ref:|resource:|file|context|system|env"
                                                           + "|sys\\.|instant|clock|math|counter");

    /**
     * Whether an evaluation gives the same answer each time it is asked with the same arguments, so that asking again
     * cannot tell anything new ({@link RepeatedToolCalls}): not when the expression reads the clock, a random value, an
     * id, a property, a bean, a file or the context. r28 connect-stock-api step 2: body.getClass().getName() was
     * evaluated 10 times, 9 of them with the same arguments, up to the call limit of the step.
     */
    static boolean sameAnswer(Map<String, ?> args) {
        Object expression = args != null ? args.get("expression") : null;
        return expression != null && !expression.toString().isBlank()
                && !CHANGES.matcher(expression.toString()).find();
    }

    /**
     * Evaluates again with the body parsed, when the expression read the body and failed on a body that is JSON text: a
     * route has that body as data (a Map or a List) after unmarshal: json, and in a split over such data. The tool
     * takes the body as text, so its answer "unmarshal it first" was advice the tool could not follow: r28
     * connect-stock-api step 2, 21 evaluations of body.find { it.sku == 'ABC' } on a JSON text body and no write; and
     * http-client step 1, where the model then added an unmarshal to a route whose body was a Map already.
     *
     * @return true when the expression gave a value on the parsed body: the result is that value, with a note that says
     *         so and what the expression gives on the text; also true when it fails there too with another error, which
     *         is then the answer ({@link #failsOnTheParsedBodyToo})
     */
    private static boolean evaluateOnParsedBody(ToolContext ctx, Request r, JsonObject result, String error) {
        if (!BodyKinds.READS_DATA.contains(r.language()) || r.expression() == null
                || !r.expression().contains("body")) {
            return false;
        }
        Object data = jsonData(r.body());
        if (data == null) {
            return false;
        }
        JsonObject parsed = new JsonObject();
        evaluateLocally(ctx, r, data, parsed);
        if (!"ok".equals(parsed.getString("status"))) {
            return failsOnTheParsedBodyToo(result, parsed, data, error, r.body());
        }
        result.remove("error");
        result.remove("syntaxError");
        result.remove("syntaxErrorAt");
        result.put("status", "ok");
        result.put("result", parsed.get("result"));
        copyResultClass(parsed, result);
        result.put("evaluatedIn", PARSED_BODY);
        if (parsed.get("downloaded") != null) {
            result.put("downloaded", parsed.get("downloaded"));
        }
        // the error on the text says no more than that the body is text: it often repeats the whole body (CAMEL-28806)
        addNote(result, "the body is JSON text, so this is the result on that text parsed into a "
                        + (data instanceof Map ? "Map" : "List") + ", as a route has the body after unmarshal: json, or in"
                        + " a split over that data"
                        + (error == null || error.isBlank()
                                ? "" : "; on the text itself it fails (the body is text, not data)"));
        return true;
    }

    /**
     * The error on the parsed body, as the answer, when the expression fails there too with another error
     * (CAMEL-28609): that is the error a route gets after unmarshal: json. The error on the text says the body is text
     * to unmarshal first, which was tried, so a model added an unmarshal to a route that had one: for example
     * body.collect { it.skuu.toUpperCase() }, where the name is wrong. The same error on both, as a syntax error is,
     * stays the error on the text.
     *
     * @return true when the result is now the error on the parsed body
     */
    private static boolean failsOnTheParsedBodyToo(
            JsonObject result, JsonObject parsed, Object data, String error, String body) {
        String onData = firstLine(parsed.getString("error"));
        String onText = withoutUnmarshalAdvice(firstLine(error));
        // the syntax check does not depend on the body (for Groovy it runs the script on a null body), so a syntax
        // error fails alike on both, and only the errors tell them apart
        if (onData.isEmpty() || withoutUnmarshalAdvice(onData).equals(onText)) {
            return false;
        }
        result.put("status", "error");
        result.put("error", parsed.getString("error"));
        result.put("evaluatedIn", PARSED_BODY);
        if (parsed.get("downloaded") != null) {
            result.put("downloaded", parsed.get("downloaded"));
        }
        addNote(result, "the body is JSON text, so this is the error on that text parsed into a "
                        + (data instanceof Map ? "Map" : "List") + ", as a route has the body after unmarshal: json, or in"
                        + " a split over that data"
                        + (onText.isEmpty() ? "" : "; on the text itself it fails: " + withoutBody(onText, body)));
        return true;
    }

    /** The longest error on the text that a note quotes. */
    private static final int MAX_TEXT_ERROR = 160;

    /**
     * An error on the text, short: the body it repeats is named, not quoted (Key: lines not found in bean: {...} of
     * type: java.lang.String), and it is cut after {@link #MAX_TEXT_ERROR} characters.
     */
    static String withoutBody(String error, String body) {
        String text = body != null && !body.isBlank() ? error.replace(body.strip(), "the body") : error;
        return text.length() > MAX_TEXT_ERROR ? text.substring(0, MAX_TEXT_ERROR) + "..." : text;
    }

    private static String firstLine(String text) {
        return text != null ? text.lines().findFirst().orElse("").strip() : "";
    }

    /**
     * An error without the advice of the language to unmarshal the text first, which was tried, and without the hash
     * codes in the names of the objects of a Groovy script, which differ from one run to the next.
     */
    static String withoutUnmarshalAdvice(String error) {
        return HASH_CODE.matcher(BodyKinds.withoutUnmarshalAdvice(error)).replaceAll("");
    }

    // Script_ab834d66$_run_closure1@7976e536: the hash code of a closure, another on each run of the script
    private static final Pattern HASH_CODE = Pattern.compile("@\\p{XDigit}{4,}\\b");

    /**
     * The body as data when it is the text of a JSON object or array, else null: as unmarshal: json gives it to a
     * route, maps, lists, text, whole numbers as Integer or Long, and the others as Double.
     */
    static Object jsonData(String body) {
        String text = body != null ? body.strip() : "";
        if (!text.startsWith("{") && !text.startsWith("[")) {
            return null;
        }
        try {
            Object data = Jsoner.deserialize(text);
            return data instanceof Map || data instanceof Collection ? unmarshalled(data) : null;
        } catch (DeserializationException | RuntimeException e) {
            return null;
        }
    }

    private static Object unmarshalled(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> answer = new LinkedHashMap<>();
            map.forEach((k, v) -> answer.put(String.valueOf(k), unmarshalled(v)));
            return answer;
        }
        if (value instanceof Collection<?> list) {
            List<Object> answer = new ArrayList<>();
            list.forEach(v -> answer.add(unmarshalled(v)));
            return answer;
        }
        if (value instanceof BigDecimal n) {
            if (n.scale() > 0) {
                return n.doubleValue();
            }
            try {
                return n.intValueExact();
            } catch (ArithmeticException e) {
                return n.toBigInteger().bitLength() < 64 ? n.longValue() : n.toBigInteger();
            }
        }
        return value;
    }

    /**
     * That the resultType cannot hold what the expression gives: the type converter answers null when it has no
     * conversion to it, so an XPath //s:item with the resultType java.util.ArrayList, java.util.Collection or
     * org.w3c.dom.Node[] is null where org.w3c.dom.NodeList gives the elements. The null was answered with what the
     * body has, that each step of an XPath needs a prefix for its namespace, which was not true as every prefix was
     * bound, and a model asked the same XPath again and again (local-model benchmark, q4t, Dec 2026,
     * transform-order-mapping step 3). The expression is evaluated again without the resultType, where the first one
     * was, to tell.
     *
     * @param  inProcess whether the expression was evaluated in the integration
     * @return           the note when the expression gave null with a resultType and gives a value without it, else
     *                   null
     */
    private static String resultTypeNote(ToolContext ctx, Request r, JsonObject result, boolean inProcess) {
        if (r.resultType() == null || r.isPredicate() || !"ok".equals(result.getString("status"))
                || result.get("result") != null) {
            return null;
        }
        Request without = new Request(
                r.language(), r.expression(), r.body(), r.headers(), r.variables(), r.predicate(), null, r.options());
        JsonObject again = new JsonObject();
        try {
            if (inProcess) {
                evaluateInProcess(ctx, without, again);
            } else {
                evaluateLocally(ctx, without, again);
            }
        } catch (RuntimeException e) {
            return null;
        }
        if (!"ok".equals(again.getString("status")) || again.get("result") == null) {
            return null;
        }
        if ("xpath".equals(r.language())) {
            return "evaluated to null: the expression finds nodes, which the resultType " + r.resultType()
                   + " cannot hold; org.w3c.dom.NodeList or java.util.List gives the nodes, java.lang.String the text of the first,"
                   + " and no resultType the nodes as XML";
        }
        String type = again.getString("resultClass");
        String works = type == null || String.class.getName().equals(type) ? "java.lang.String" : type + ", java.lang.String";
        return "evaluated to null: the resultType " + r.resultType() + " cannot hold what the expression gives"
               + (type != null ? ", a " + type : "") + "; " + works + " or no resultType gives a value";
    }

    /**
     * Says that a value is null, and why it may be. An answer that leaves out null fields (the MCP server does) has no
     * result then, which a model read as a form that works: it wrote ${header.offset ?:0} into its SQL, which reads a
     * header named 'offset ?:0' (CAMEL-26401). An elvis operator inside ${...} that the Camel of the evaluation does
     * not read as one is the note, also when the value is not null or the evaluation failed. So is a number added
     * inside ${...}: for ${exchangeProperty.CamelLoopIndex + 1001} the note said the property is not set, and the model
     * wrote the expression into its route, where the property is set and the function was still empty (it fails since
     * 4.25, CAMEL-28680; local-model benchmark, qwen4, Dec 2026, contracts-soap-client step 1). A path that finds
     * nothing in the body says what the body has there instead ({@link #pathNote(Request, JsonObject)}).
     */
    static void addNullAndElvisNotes(ToolContext ctx, JsonObject result, Request r) {
        addNullAndElvisNotes(ctx, result, r, null);
    }

    /**
     * As {@link #addNullAndElvisNotes(ToolContext, JsonObject, Request)}, with the note that the resultType cannot hold
     * what the expression gives ({@link #resultTypeNote(ToolContext, Request, JsonObject, boolean)}), which says more
     * than what else can be null.
     */
    static void addNullAndElvisNotes(ToolContext ctx, JsonObject result, Request r, String unheld) {
        String path = pathNote(r, result);
        boolean isNull = "ok".equals(result.getString("status")) && result.get("result") == null;
        if (isNull) {
            result.put("result", null);
            result.put("nullResult", true);
        }
        String elvis = elvisNote(ctx, r.language(), r.expression());
        String sum = "simple".equals(r.language()) && r.expression() != null ? SimpleChecks.sumAsText(r.expression()) : null;
        String note = sum != null ? sum
                : elvis != null ? elvis
                : path != null ? path
                : isNull && unheld != null ? unheld
                : isNull ? nullNote(r.language(), r.expression(), r.headers(), r.variables()) : null;
        String facts = NULL_NOTE.equals(note) && readsBody(r) ? BodyKinds.facts(r.language(), r.expression(), r.body()) : null;
        if (facts != null) {
            // an expression of the body: what the body has says more than what else can be null (CAMEL-28806)
            note = "evaluated to null: " + facts;
        }
        if (note != null) {
            result.put("note", result.containsKey("note") ? result.getString("note") + "; " + note : note);
        }
    }

    /** The prefixes an xpath binds with its namespace option, as a map or as a list of key and value, else null. */
    private static Map<String, String> namespaces(Request r) {
        Object value = r.hasOptions() ? r.options().get("namespace") : null;
        if (value == null && r.hasOptions()) {
            value = r.options().get("namespaces");
        }
        Map<String, String> answer = new LinkedHashMap<>();
        if (value instanceof Map<?, ?> map) {
            map.forEach((k, v) -> answer.put(String.valueOf(k), String.valueOf(v)));
        } else if (value instanceof Collection<?> list) {
            for (Object element : list) {
                if (element instanceof Map<?, ?> entry && entry.get("key") != null) {
                    answer.put(String.valueOf(entry.get("key")), String.valueOf(entry.get("value")));
                }
            }
        }
        return answer.isEmpty() ? null : answer;
    }

    /** The languages whose path of the body {@link DocumentPaths} follows. */
    private static final Set<String> READS_PATHS = Set.of("jsonpath", "jq", "simple", "groovy");

    /** What a path gives that finds nothing: an empty list, or a null for each element (Groovy's body.items.price). */
    private static final Pattern NOTHING_FOUND = Pattern.compile("\\[((null, )*null)?]");

    /**
     * Where a path finds nothing in a body that is JSON, in terms of that body (CAMEL-28598): the fields of the object
     * where the path stopped, where else a field of that name is, and the form that reads a field of each element of an
     * array. The library answers null, an empty list, or an error in its own terms ("No results for path:
     * $['customer']", or for simple on the body parsed into a Map that it is text to unmarshal first), and the model
     * guessed again, a call each time. For jsonpath, jq, and the simple and Groovy paths of the body.
     *
     * @return the note when the evaluation failed or gave null or an empty list, and the path finds nothing in the
     *         body, else null
     */
    static String pathNote(Request r, JsonObject result) {
        if (r.isPredicate()) {
            return null;
        }
        if ("xpath".equals(r.language())) {
            // an XPath that finds nothing gives empty text, or no nodes, and no error (CAMEL-28604)
            Object text = result.get("result");
            boolean nothing = "error".equals(result.getString("status"))
                    || "ok".equals(result.getString("status")) && (text == null || text.toString().isBlank());
            String note = nothing
                    ? XmlPaths.missing(r.expression(), r.body(), result.getString("error"), namespaces(r)) : null;
            // concat gives the rest of its text when a relative path in it is empty (CAMEL-28886)
            return note == null && "ok".equals(result.getString("status"))
                    ? XmlPaths.relativeInConcat(r.expression(), r.body(), namespaces(r)) : note;
        }
        if (!READS_PATHS.contains(r.language()) || calculationNote(r.language(), r.expression()) != null) {
            // a path that calculates gets the note that JSONPath cannot, not where its names are
            return null;
        }
        Object value = result.get("result");
        boolean nothing = "error".equals(result.getString("status"))
                || "ok".equals(result.getString("status"))
                        && (value == null || NOTHING_FOUND.matcher(value.toString()).matches());
        String note = nothing ? DocumentPaths.missing(r.language(), r.expression(), jsonData(r.body())) : null;
        if (note != null && "error".equals(result.getString("status"))
                && ("simple".equals(r.language()) || "groovy".equals(r.language()))
                && !PARSED_BODY.equals(result.getString("evaluatedIn"))) {
            // the error is the one on the text, which says to unmarshal it: that was tried, and does not help
            return "on the body parsed from its JSON text, as after unmarshal: json, it fails too: " + note;
        }
        return note;
    }

    /**
     * What to say about an elvis operator inside ${...} that the Camel of the evaluation does not read as one, or null.
     */
    private static String elvisNote(ToolContext ctx, String lang, String expression) {
        return "simple".equals(lang) && expression != null && expression.contains("?:")
                ? SimpleChecks.elvisInsideFunction(expression, camelVersion(ctx)) : null;
    }

    /**
     * The Camel version that evaluates: the selected integration's, else the one the tools are for (null for the CLI's
     * own, which evaluates locally).
     */
    private static String camelVersion(ToolContext ctx) {
        if (!ctx.hasProcess()) {
            return ctx.camelVersion();
        }
        try {
            JsonObject status = ctx.readFullStatus();
            JsonObject context = status != null ? status.getMap("context") : null;
            return context != null ? context.getString("version") : null;
        } catch (Exception e) {
            // the status cannot be read: the version is not known
            return null;
        }
    }

    /** Adds a note to the result of an evaluation, after the note it has already. */
    private static void addNote(JsonObject result, String note) {
        result.put("note", result.containsKey("note") ? result.getString("note") + "; " + note : note);
    }

    /** That a jsonpath cannot calculate, when it tries to, else null: the limit of {@link LanguageLimits}. */
    static String calculationNote(String lang, String expression) {
        return "jsonpath".equals(lang) && expression != null
                ? LanguageLimits.calculation(null, lang, expression, null) : null;
    }

    /** Adds the note about a jsonpath filter to the result of an evaluation, after the note it has already. */
    static void addFilterNote(JsonObject result, String lang, String expression) {
        String filter = filterNote(lang, expression, result.getString("status"));
        if (filter != null) {
            addNote(result, filter);
        }
    }

    /** Adds what to pass to an XPath function that gives a value instead of nodes, to an error of an evaluation. */
    static void addXPathHint(JsonObject result, String lang, String expression) {
        String hint = xpathHint(lang, expression, result.getString("error"));
        if (hint != null) {
            result.put("hint", hint);
        }
    }

    /**
     * The xpath language evaluates to nodes unless told otherwise, so a function that gives a value (string(),
     * local-name(), boolean(), count()) fails with "Can not convert #STRING to a NodeList": a model of the eval tried
     * the tool three times with such an XPath, then gave up on it. The hint says what to pass, here and in the route.
     */
    static String xpathHint(String lang, String expression, String error) {
        if (!"xpath".equals(lang) || error == null) {
            return null;
        }
        Matcher m = XPATH_NOT_NODES.matcher(error);
        if (!m.find()) {
            return null;
        }
        String route = "xpath: {expression: " + YamlLines.quoted(expression) + ", resultType: ";
        return switch (m.group(1)) {
            case "STRING" -> "this XPath returns a string, not nodes: pass resultType java.lang.String (in a route: "
                             + route + "java.lang.String})";
            case "BOOLEAN" -> "this XPath returns a boolean, not nodes: pass predicate=true (in a route: use it as the"
                              + " predicate of a filter or a when, or as " + route + "java.lang.Boolean})";
            default -> "this XPath returns a number, not nodes: pass resultType java.lang.Integer, or"
                       + " java.lang.Double for a fraction (in a route: " + route + "java.lang.Integer})";
        };
    }

    /**
     * A jsonpath filter gives a list, also for one match: models picked the element with an index after the filter,
     * which gives an empty list, or a made-up syntax. In a route, resultType java.util.Map gives the one element when
     * the path ends with the filter, and the type of the value gives the one value of a path that goes on after it.
     */
    static String filterNote(String lang, String expression, String status) {
        if ("simple".equals(lang)) {
            // a JsonPath or SpEL filter in or after a function, which Simple does not have: the jsonpath step that does
            // it, also when the parser only says that a space is missing (r27 rest-code-first step 1); a projection that
            // calculates gets the note that simple cannot calculate instead (CAMEL-28806)
            return expression != null && LanguageLimits.calculation(null, lang, expression, null) != null
                    ? null : SimpleChecks.filterInFunction(expression);
        }
        if (!"jsonpath".equals(lang) || expression == null || !expression.contains("[?(") || !"ok".equals(status)
                || calculationNote(lang, expression) != null) {
            // a path that calculates gets the note that JSONPath cannot, not how its filter gives one element
            return null;
        }
        String problem = JsonPathChecks.filterProblem(expression, false);
        if (problem != null) {
            return problem;
        }
        if (FILTER_ENDS_PATH.matcher(expression).find()) {
            return "a filter gives a list, also for one match; in a route, resultType: java.util.Map gives the one"
                   + " element it matches (null when none or several do)";
        }
        return "a filter gives a list, also for one match; in a route, a resultType that is not a list, such as"
               + " java.lang.String or java.lang.Integer, gives the one value when one element matches";
    }

    /** The Camel version of the selected integration when it is before 4.25, which has no options of a language. */
    private static String beforeOptions(ToolContext ctx) {
        String version = ActionClient.versionOf(ctx.pid());
        return version != null && !ActionClient.isAtLeast(version, 4, 25) ? version : null;
    }

    private static void evaluateInProcess(ToolContext ctx, Request r, JsonObject result) {
        // an integration before Camel 4.24 reads the value of a header or variable as text, and has no resultType
        String version = ActionClient.versionOf(ctx.pid());
        boolean before424 = version != null && !ActionClient.isAtLeast(version, 4, 24);
        String ignored = before424 && r.resultType() != null
                ? "the integration runs Camel " + version + ", which ignores resultType (taken from Camel 4.24 on)"
                : null;
        if (ignored != null) {
            addNote(result, ignored);
        }
        String raw;
        try {
            raw = ctx.executeAction("eval", root -> {
                root.put("language", r.language());
                root.put("predicate", String.valueOf(r.isPredicate()));
                // as they are: the action file is JSON, and the integration does not unescape them
                root.put("template", r.expression());
                if (r.body() != null) {
                    root.put("body", r.body());
                }
                if (r.headers() != null) {
                    root.put("headers", keyValues(r.headers(), !before424));
                }
                if (r.variables() != null) {
                    root.put("variables", keyValues(r.variables(), !before424));
                }
                if (r.resultType() != null) {
                    root.put("resultType", r.resultType());
                }
                if (r.hasOptions()) {
                    root.put("options", new JsonObject(r.options()));
                }
            });
        } catch (ToolExecutionException e) {
            // the integration answers an expression that fails as a failed action, a tool error (CAMEL-25398): what
            // to pass for an XPath function, that resultType was not used, and the rewrite of an elvis operator inside
            // ${...} that an integration before Camel 4.24 refuses, and that no body was passed, go with its message
            String hint = xpathHint(r.language(), r.expression(), e.getMessage());
            String elvis = elvisNote(ctx, r.language(), r.expression());
            String filter = filterNote(r.language(), r.expression(), "error");
            String noBody = noBodyNote(r.language(), r.expression(), r.body());
            JsonObject failed = new JsonObject();
            failed.put("status", "error");
            failed.put("error", e.getMessage());
            String path = pathNote(r, failed);
            List<String> hints = hints(ctx, r, e.getMessage(), false, false);
            String message = hints.stream().anyMatch(h -> h.startsWith("the body is"))
                    ? BodyKinds.withoutUnmarshalAdvice(e.getMessage(), r.body()) : e.getMessage();
            // the integration answered that the expression fails on the message: the same call fails the same way
            // again, so it counts against the repeat budget of the tool, unlike an integration that did not answer
            // (local-model benchmark, q4s, Dec 2026: the same failing ${body[amount]} was answered in full 17 times)
            boolean answered = e instanceof ToolContext.ActionFailedException;
            if (hint == null && ignored == null && elvis == null && filter == null && noBody == null && path == null
                    && hints.isEmpty()) {
                throw answered ? new ToolExecutionException(e.getMessage(), true) : e;
            }
            StringBuilder sb = new StringBuilder(message);
            for (String note : new String[] { hint, ignored, elvis, filter, noBody, path }) {
                if (note != null) {
                    sb.append("; ").append(note);
                }
            }
            hints.forEach(h -> sb.append("; ").append(h));
            throw new FailedInIntegration(sb.toString(), answered, e.getMessage());
        }
        JsonObject out = null;
        try {
            out = (JsonObject) Jsoner.deserialize(raw);
        } catch (Exception e) {
            // not JSON: a timeout message
        }
        if (out == null) {
            result.put("status", "error");
            result.put("error", raw);
            return;
        }
        if ("success".equals(out.getString("status"))) {
            result.put("status", "ok");
            result.put("result", out.get("result"));
            // an integration on a Camel before 4.25 answers without them
            copyResultClass(out, result);
            return;
        }
        result.put("status", "error");
        JsonObject cause = out.getMap("exception");
        String message = cause != null ? cause.getString("message") : null;
        result.put("error", message != null ? Jsoner.unescape(message) : "evaluation failed");
    }

    /**
     * Headers or variables as the eval action of the CLI connector reads them: a key and a value for each. A JSON list
     * or object goes as JSON text to an integration before Camel 4.24, which reads every value as text.
     */
    private static JsonArray keyValues(Map<String, Object> values, boolean typed) {
        JsonArray list = new JsonArray();
        values.forEach((k, v) -> {
            JsonObject jo = new JsonObject();
            jo.put("key", k);
            jo.put("value", typed || !(v instanceof Map || v instanceof Collection) ? v : Jsoner.serialize(v));
            list.add(jo);
        });
        return list;
    }

    private static void evaluateLocally(ToolContext ctx, Request r, JsonObject result) {
        evaluateLocally(ctx, r, r.body(), result);
    }

    /** As {@link #evaluateLocally(ToolContext, Request, JsonObject)}, with the body to evaluate on. */
    private static void evaluateLocally(ToolContext ctx, Request r, Object body, JsonObject result) {
        String lang = r.language();
        ClassLoader tccl = Thread.currentThread().getContextClassLoader();
        try {
            String gav = languageArtifact(ctx, lang);
            // the languages of this process (simple, constant, header, ...) need no class loader of their own
            ClassLoader known = gav != null ? DOWNLOADED.get(gav) : null;
            if (evaluateWith(known, r, body, result)) {
                if (known != null) {
                    // downloaded by an earlier call: say so again, so the answers of two calls read the same
                    result.put("downloaded", gav);
                }
                syntaxCheck(ctx, known, lang, r.expression(), r.isPredicate(), result);
                return;
            }
            // the language is not on this process's classpath: download its component as camel run does, so a
            // jsonpath, jq or xpath expression can be tried before it is written (CAMEL-24907)
            StringBuilder failure = new StringBuilder();
            ClassLoader downloaded = download(gav, failure);
            if (downloaded == null || !evaluateWith(downloaded, r, body, result)) {
                result.put("status", "error");
                result.put("error", "The language '" + lang + "' is not on the classpath of this process"
                                    + (gav != null ? " and " + gav + " could not be downloaded" : "")
                                    + (failure.isEmpty() ? "" : " (" + failure + ")")
                                    + "; select a running integration that has it (camel_run, then its name) and the"
                                    + " expression is evaluated there");
                return;
            }
            result.put("downloaded", gav);
            syntaxCheck(ctx, downloaded, lang, r.expression(), r.isPredicate(), result);
        } finally {
            Thread.currentThread().setContextClassLoader(tccl);
        }
    }

    /**
     * Evaluates with the given class loader (null for this process's own), and answers whether the language was found;
     * the result of the evaluation, or its error, is put in {@code result}.
     */
    private static boolean evaluateWith(ClassLoader loader, Request r, Object body, JsonObject result) {
        // without the CLI connector, which would make this process, such as the MCP server, a running integration
        try (DefaultCamelContext context = ScratchContextHelper.withoutCliConnector(new DefaultCamelContext(false))) {
            if (loader != null) {
                // before the start: the language resolver reads the class loader as the context comes up
                context.setApplicationContextClassLoader(loader);
                Thread.currentThread().setContextClassLoader(loader);
            }
            context.start();
            Language language;
            try {
                language = context.resolveLanguage(r.language());
            } catch (Exception e) {
                return false;
            }
            Exchange exchange = new DefaultExchange(context);
            exchange.getMessage().setBody(body != null ? body : "");
            if (r.headers() != null) {
                r.headers().forEach(exchange.getMessage()::setHeader);
            }
            if (r.variables() != null) {
                r.variables().forEach(exchange::setVariable);
            }
            // the options of the language as a route sets them, on the model of the expression (CAMEL-28604)
            Map<String, Object> options = r.hasOptions() ? new LinkedHashMap<>(r.options()) : null;
            if (options != null && r.resultType() != null && !r.isPredicate()) {
                options.putIfAbsent("resultType", r.resultType());
            }
            if (r.isPredicate()) {
                Predicate p = options != null
                        ? LanguageOptions.createPredicate(context, r.language(), r.expression(), options)
                        : language.createPredicate(r.expression());
                p.init(context);
                result.put("status", "ok");
                result.put("result", String.valueOf(p.matches(exchange)));
            } else {
                // the resultType of a route goes to the language as its first property, as the reifiers pass it
                Expression e = options != null
                        ? LanguageOptions.createExpression(context, r.language(), r.expression(), options)
                        : r.resultType() != null
                                ? language.createExpression(r.expression(),
                                        new Object[] { resultType(context, r.resultType()) })
                        : language.createExpression(r.expression());
                e.init(context);
                Object value = e.evaluate(exchange, Object.class);
                result.put("status", "ok");
                result.put("result", text(exchange, value, e));
                putResultClass(result, value);
            }
        } catch (Exception e) {
            result.put("status", "error");
            result.put("error", rootCause(e));
        }
        return true;
    }

    /** The class of a resultType as a route resolves it, so java.lang.String works, and String as well. */
    private static Class<?> resultType(CamelContext context, String name) {
        Class<?> type = context.getClassResolver().resolveClass(name);
        if (type == null) {
            throw new IllegalArgumentException(
                    "resultType " + name + " is not a class on the classpath; use a class name such as"
                                               + " java.lang.String, java.lang.Integer or java.util.Map");
        }
        return type;
    }

    /**
     * The value as text, the way the integration answers it: converted by the context, so an XPath node list shows its
     * XML instead of the name of its class. An object the type converter has no text for, other than its toString(), is
     * asked of the expression as text instead: a DataSonnet Document gives its content that way, where its toString()
     * shows the wrapper.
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
     * The Java class of the value, and the shape of a value that is data: as text a List of one Map and the Map read
     * almost alike, and a model wrote the one where the next step needed the other (CAMEL-28597). Nothing for null.
     */
    private static void putResultClass(JsonObject result, Object value) {
        if (value == null) {
            return;
        }
        result.put("resultClass", value.getClass().getName());
        String shape = BodyFacts.shape(value);
        if (shape != null) {
            result.put("resultShape", shape);
            try {
                result.put("resultJson", Jsoner.serialize(value));
            } catch (RuntimeException e) {
                // a value JSON does not have: the result is its text
            }
        }
    }

    /** The class and shape of the result from another answer: the integration's, or the one on the parsed body. */
    private static void copyResultClass(JsonObject from, JsonObject result) {
        if (from.get("resultClass") != null) {
            result.put("resultClass", from.get("resultClass"));
        }
        if (from.get("resultShape") != null) {
            result.put("resultShape", from.get("resultShape"));
        }
        // the integration gives it from Camel 4.25 on (CAMEL-28607)
        if (from.get("resultJson") != null) {
            result.put("resultJson", from.get("resultJson"));
        }
    }

    /**
     * A result that is data is shown as JSON, as camel_eval_dataformat shows its output: the text of a Map or a List is
     * its toString, which reads almost like JSON but is not ({sku=MUG}), so a model took it for text, and the next step
     * of a mapping cannot take it as data (CAMEL-28607). Done last, as the notes read the result as text.
     */
    static void showResultAsJson(JsonObject result) {
        Object json = result.remove("resultJson");
        if (json != null && "ok".equals(result.getString("status"))) {
            result.put("result", DataFormatEvaluator.json(json.toString()));
            addNote(result, "the result is shown as JSON");
        }
    }

    /**
     * The catalog's own check of the text, which names where the syntax breaks (its index), so an error says more than
     * the evaluation's exception; only added when it finds something the evaluation did not.
     */
    private static void syntaxCheck(
            ToolContext ctx, ClassLoader loader, String lang, String expression, boolean predicate, JsonObject result) {
        if ("ok".equals(result.getString("status"))) {
            return;
        }
        try {
            LanguageValidationResult check = predicate
                    ? ctx.catalog().validateLanguagePredicate(loader, lang, expression)
                    : ctx.catalog().validateLanguageExpression(loader, lang, expression);
            if (!check.isSuccess()) {
                String error = check.getShortError() != null ? check.getShortError() : check.getError();
                if (error != null) {
                    result.put("syntaxError", error);
                    if (check.getIndex() >= 0) {
                        result.put("syntaxErrorAt", check.getIndex());
                    }
                }
            }
        } catch (Exception e) {
            // the catalog cannot check this language here; the evaluation's own error stands
        }
    }

    private static String rootCause(Throwable e) {
        Throwable cause = e;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause.getMessage() != null ? cause.getMessage() : cause.toString();
    }

    /** The groupId:artifactId:version of a language, from the catalog, or null when the catalog does not know it. */
    private static String languageArtifact(ToolContext ctx, String lang) {
        try {
            LanguageModel model = ctx.catalog().languageModel(lang);
            if (model != null && model.getArtifactId() != null) {
                return model.getGroupId() + ":" + model.getArtifactId() + ":" + model.getVersion();
            }
        } catch (Exception e) {
            // the catalog does not know it
        }
        return null;
    }

    /**
     * Downloads the component of a language (or of a data format) and keeps its class loader, so the next call does not
     * download again. Returns null when there is nothing to download (an unknown name) or the download fails, appending
     * the reason to {@code failure}.
     */
    static ClassLoader download(String gav, StringBuilder failure) {
        if (gav == null) {
            return null;
        }
        String[] parts = gav.split(":");
        // computeIfAbsent so two evaluations of the same language do not download it twice and leak a class loader;
        // a failed download stores nothing, so the next call tries again
        return DOWNLOADED.computeIfAbsent(gav, k -> {
            try {
                DependencyDownloaderClassLoader cl
                        = new DependencyDownloaderClassLoader(ExpressionEvaluator.class.getClassLoader());
                try (MavenDependencyDownloader downloader = new MavenDependencyDownloader()) {
                    downloader.setClassLoader(cl);
                    downloader.start();
                    downloader.downloadDependency(parts[0], parts[1], parts[2]);
                }
                return cl;
            } catch (Exception e) {
                // say why, so the answer names the cause (offline, wrong repository, unknown artifact)
                failure.append(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
                return null;
            }
        });
    }

    /** The class loader of an artifact downloaded by an earlier call, or null. */
    static ClassLoader downloaded(String gav) {
        return gav != null ? DOWNLOADED.get(gav) : null;
    }

    /** The class loaders of the languages downloaded so far, so the next call does not download again. */
    private static final Map<String, ClassLoader> DOWNLOADED = new ConcurrentHashMap<>();

    /** The languages whose download failed, for a check that tries once. */
    private static final Set<String> NOT_DOWNLOADED = ConcurrentHashMap.newKeySet();

    /**
     * The class loader that has the language, for a check of an expression of a route: this process's own when it has
     * the language, else the one its component is downloaded into, once, as for an evaluation (a download that failed
     * is not tried again). Null when the catalog does not know the language or it cannot be had.
     */
    static ClassLoader languageLoader(CamelCatalog catalog, String lang) {
        LanguageModel model;
        try {
            model = catalog.languageModel(lang);
        } catch (Exception e) {
            return null;
        }
        if (model == null || model.getJavaType() == null || model.getArtifactId() == null) {
            return null;
        }
        ClassLoader own = ExpressionEvaluator.class.getClassLoader();
        try {
            Class.forName(model.getJavaType(), false, own);
            return own;
        } catch (ClassNotFoundException | LinkageError e) {
            // not on the classpath of this process: its component
        }
        String gav = model.getGroupId() + ":" + model.getArtifactId() + ":" + model.getVersion();
        if (NOT_DOWNLOADED.contains(gav)) {
            return null;
        }
        ClassLoader downloaded = download(gav, new StringBuilder());
        if (downloaded == null) {
            NOT_DOWNLOADED.add(gav);
        }
        return downloaded;
    }
}
