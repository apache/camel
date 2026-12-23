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
package org.apache.camel.dsl.yaml.validator;

import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.networknt.schema.Error;
import com.networknt.schema.path.NodePath;
import com.networknt.schema.path.PathType;
import org.apache.camel.util.MimeTypeHelper;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import static org.apache.camel.dsl.yaml.validator.RouteGraph.endpointOf;
import static org.apache.camel.dsl.yaml.validator.RouteGraph.from;
import static org.apache.camel.dsl.yaml.validator.RouteGraph.normalize;
import static org.apache.camel.dsl.yaml.validator.RouteGraph.scheme;

/**
 * A field read on a body that is still text.
 * <p/>
 * Groovy {@code body.find { it.sku == ... }} or simple {@code ${body[sku]}} reads the fields of parsed data: a Map or a
 * List. When the step before left the payload as text - a {@code setBody} with {@code constant}, a {@code marshal}, the
 * file consumer, or a {@code direct:} route that ends with one of those - the read fails at runtime, Groovy with "No
 * such property: sku for class: java.lang.Byte". The walk follows the steps of each route in order, and into the
 * {@code direct:} and {@code seda:} routes it calls, and reports only where it is certain the body is text: anything it
 * does not know makes it say nothing (CAMEL-24844).
 * <p/>
 * The other way round, parsed data where a step needs text: after {@code unmarshal: json} the body is a Map or a List,
 * and a {@code to: file}, an http producer that sends it with POST, or the reply of a {@code platform-http} route fails
 * at runtime, because no type converter turns a Map into the stream they write: "No type converter available to convert
 * from type: java.util.LinkedHashMap to the required type: java.io.InputStream".
 * <p/>
 * What a component or a data format does with the body comes from the body types of the catalog (CAMEL-24961): the body
 * a consumer gives (the file as read), what a producer can write (text, bytes, a stream or a file), the body it leaves
 * (log keeps it, the http producer gives the response as bytes or a stream), what an unmarshal makes (a Map or a List),
 * and what a consumer can reply with. Where the walk does not know the body - after a consumer or a to: the catalog
 * does not say, or after a to: it cannot follow - what a running integration of the routes saw there fills the gap,
 * when all the bodies it saw were of one kind (CAMEL-25750): the stream cache of an HTTP request, the List a sql call
 * returns.
 * <p/>
 * A field is read in a simple or Groovy expression, and in the simple template of a log message, of the uri of a toD or
 * a wireTap, and of an endpoint option such as the fileName of file. What a step puts in a variable (variableReceive,
 * or a setVariable of the body) is followed the same way, and a field read on a variable that holds text or the file as
 * read is reported too. So is an unmarshal of data that is parsed already, which fails as a to: file of a Map does.
 */
final class TextBodyFlow {

    /** The Groovy methods that iterate a collection with a closure; on text they iterate the characters or bytes. */
    private static final Set<String> ITERATES = Set.of("find", "findAll", "each", "eachWithIndex", "collect",
            "collectEntries", "any", "every", "grep", "count", "sum", "findResult", "groupBy", "sort", "max", "min");

    /** The methods of a Map, which text does not have. */
    private static final Set<String> MAP_METHODS = Set.of("get", "getAt", "containsKey", "keySet", "values",
            "entrySet");

    /** What can be read from text without parsing it: a property of String, or a Groovy property of text. */
    private static final Set<String> TEXT_PROPERTIES = Set.of("bytes", "text", "class", "empty", "blank", "length",
            "size", "toString", "trim", "lines", "chars", "hashCode");

    /**
     * What can be read from a byte[] without parsing it: its length or size, whether it is empty, and what any object
     * has. Not the properties of text, such as lines, text or trim (CAMEL-27154).
     */
    private static final Set<String> BYTES_PROPERTIES = Set.of("class", "length", "size", "empty", "toString",
            "hashCode");

    /** What the file consumer's GenericFile has besides: ${body.fileName} reads the file, not its content. */
    private static final Set<String> FILE_PROPERTIES = Set.of("file", "fileName", "fileNameOnly", "fileLength",
            "lastModified", "charset", "extendedAttributes", "body", "parent", "absoluteFilePath", "relativeFilePath",
            "absolute", "endpointPath", "directory", "copyFromAbsoluteFilePath", "lastOffsetValue", "fileSeparator",
            "binding");

    /** The origin of the text a marshal writes from a body that is not known. */
    private static final String UNKNOWN_MARSHAL = "writes the body as text (the body before it is not known here)";

    /** What ${body.x} may read of a List without it being a field of an element: ${body.size}, ${body.empty}. */
    private static final Set<String> LIST_PROPERTIES = Set.of("size", "empty", "class", "length");

    /** body.x, body?.x, message.body.x, followed by what comes after the name. */
    private static final Pattern GROOVY_PROPERTY = Pattern.compile("(?<![\\w$])body\\s*\\??\\.\\s*([A-Za-z_]\\w*)\\s*([{(])?");

    /** body['x'] or body["x"]. */
    private static final Pattern GROOVY_KEY = Pattern.compile("(?<![\\w$])body\\s*\\[\\s*['\"]");

    /** ${body.x} or ${body?.x}, not a method call. */
    private static final Pattern SIMPLE_PROPERTY = Pattern.compile("\\$\\{body\\??\\.([A-Za-z_]\\w*)(?!\\w|\\s*\\()");

    /**
     * ${variable.x.y}, ${variables.x?.y} or ${variable.x[y]}: a field read on the variable x, not a method call, nor an
     * index.
     */
    private static final Pattern SIMPLE_VARIABLE = Pattern.compile(
            "\\$\\{variables?[.:]([A-Za-z_]\\w*)(\\??\\.([A-Za-z_]\\w*)(?!\\w|\\s*\\()|\\[\\s*['\"]?[A-Za-z_])");

    /** The name of the field a read such as ${body[x]} or ${body.x} reads. */
    private static final Pattern FIELD_READ = Pattern.compile("\\$\\{body(?:\\??\\.|\\[\\s*['\"]?)([A-Za-z_]\\w*)");

    /** ${body[x]} where x is a key, not an index. */
    private static final Pattern SIMPLE_KEY = Pattern.compile("\\$\\{body\\[\\s*['\"]?[A-Za-z_]");

    /** ${body}, ${body[lines]} or ${body.lines}: the body, or a field of it. */
    private static final Pattern THE_BODY = Pattern.compile("\\$\\{body(\\??\\.[A-Za-z_]\\w*|\\[[^\\]]+])*}");

    /** $.sku or $['sku']: a jsonpath that reads a field of the body, which is then an object. */
    private static final Pattern JSONPATH_FIELD = Pattern.compile("^\\$\\s*(\\.\\s*[A-Za-z_]|\\[\\s*['\"])");

    /** The Groovy collection methods whose result is data again: a List or a Map. */
    private static final Set<String> GIVES_DATA = Set.of("findAll", "collect", "collectEntries", "grep", "sort",
            "groupBy", "unique");

    /** The Groovy collection methods that pick an element, which is data when the closure reads its fields. */
    private static final Set<String> PICKS = Set.of("find", "max", "min");

    /** body.findAll {, the start of a collection method on the body. */
    private static final Pattern COLLECTION_CALL = Pattern.compile("body\\s*\\??\\.\\s*([A-Za-z_]\\w*)\\s*\\{");

    /** The parameter of a closure: x -> ... */
    private static final Pattern CLOSURE_PARAMETER = Pattern.compile("^\\s*([A-Za-z_]\\w*)\\s*->");

    /**
     * The consumers that bring no HTTP control headers, so an http producer after them picks POST for a body: after an
     * HTTP consumer, the CamelHttpMethod header of the request picks the method instead.
     */
    private static final Set<String> NO_HTTP_HEADERS = Set.of("file", "ftp", "ftps", "sftp", "timer", "scheduler",
            "cron", "quartz");

    /** The options of the http producer: any other parameter goes into the query string, which makes the call a GET. */
    private static final Set<String> HTTP_OPTIONS = Set.of("httpMethod", "throwExceptionOnFailure", "bridgeEndpoint",
            "okStatusCodeRange", "followRedirects", "copyHeaders", "skipRequestHeaders", "skipResponseHeaders",
            "disableStreamCache", "authMethod", "authUsername", "authPassword", "authBearerToken",
            "sslContextParameters", "userAgent", "logHttpActivity", "lazyStartProducer", "useSystemProperties");

    /** The HTTP methods that send the body. */
    private static final Set<String> SENDS_A_BODY = Set.of("POST", "PUT", "PATCH");

    /** The verbs of the REST DSL, whose routes answer the call with the body they end with. */
    private static final Set<String> REST_VERBS = Set.of("get", "post", "put", "patch", "delete", "head");

    /** The REST binding modes that write a Map or a List for the route. */
    private static final Set<String> BINDS = Set.of("auto", "json", "xml", "json_xml");

    /** The steps that send the body to an endpoint, and can need it as text. */
    private static final Set<String> SENDS_THE_BODY = Set.of("to", "toD", "wireTap", "enrich");

    /** The steps whose uri, and whose endpoint options, are simple templates read for each message. */
    private static final Set<String> TEMPLATE_URIS = Set.of("to", "toD", "wireTap");

    /** The steps that may set any variable, which the walk then forgets. */
    private static final Set<String> SETS_VARIABLES = Set.of("bean", "process", "script", "setVariables",
            "removeVariables", "convertVariableTo", "kamelet", "claimCheck");

    /** The components whose endpoint is a route, which may set variables of the message. */
    private static final Set<String> ROUTES = Set.of("direct", "seda", "direct-vm", "vm", "kamelet");

    /**
     * What a block that may set variables has in it: a step that does, or a call of a route. "ariable" is one substring
     * for setVariable, removeVariable, variableReceive, ${variable.x} and the like, whether the v is upper or lower
     * case.
     */
    private static final List<String> MAY_SET_VARIABLES = List.of("ariable", "\"bean\"", "\"process\"", "\"script\"",
            "direct", "seda", "kamelet");

    /** The options of an unmarshal or a marshal: the other key is the data format. */
    private static final Set<String> DATA_FORMAT_OPTIONS = Set.of("id", "description", "disabled", "note",
            "variableSend", "variableReceive", "allowNullBody");

    private TextBodyFlow() {
    }

    /** What is known about the body at a step: text or parsed data, and where it came from; or nothing (null). */
    sealed interface Body permits Text, Parsed {

        String origin();

        String format();
    }

    /**
     * Parsed data: the Map or the List an unmarshal makes of the text; list when it is known to be a List; the fields
     * of the JSON data it was parsed from, when the files of the project say them; and when it was parsed from what a
     * pollEnrich polled, the data that was the body before it.
     */
    record Parsed(String origin, String format, boolean list, ProjectFacts.JsonFields fields, Replaced replaced)
            implements
                Body {

        Parsed(String origin, String format) {
            this(origin, format, false, null, null);
        }

        Parsed(String origin, String format, boolean list) {
            this(origin, format, list, null, null);
        }

        Parsed(String origin, String format, boolean list, ProjectFacts.JsonFields fields) {
            this(origin, format, list, fields, null);
        }
    }

    /**
     * The data a pollEnrich (or a poll) replaced with what it polled, whose fields a read after it may mean (r25 enrich
     * step 2: ${body[orderId]} of the order, after a pollEnrich of the customer file), the step, and the variable to
     * keep what it polls in instead, so the data stays the body.
     */
    record Replaced(Parsed data, String step, String variable) {
    }

    /** How a setBody emptied the body: to null (${null}), or to empty text (constant ""). */
    enum Emptied {
        TO_NULL,
        TO_EMPTY_TEXT
    }

    /**
     * Text: the payload as it was read or written; marshalled when a marshal wrote it from parsed data; the resource it
     * was loaded from (file:orders.json) when a setBody with constant: resource: loaded it; emptied when a setBody set
     * it to null or to empty text, which has no field to read; when a pollEnrich polled it, the data that was the body
     * before it; and bytes when it is known to be a byte[], which has none of the properties of text (CAMEL-27154).
     */
    record Text(String origin, String format, boolean file, boolean marshalled, String resource, Emptied emptied,
            Replaced replaced, boolean bytes)
            implements
                Body {

        Text(String origin, String format, boolean file, boolean marshalled, String resource, Emptied emptied,
             Replaced replaced) {
            this(origin, format, file, marshalled, resource, emptied, replaced, false);
        }

        Text(String origin, String format) {
            this(origin, format, false, false, null, null, null);
        }

        Text(String origin, String format, boolean file) {
            this(origin, format, file, false, null, null, null);
        }

        Text(String origin, String format, boolean file, boolean marshalled) {
            this(origin, format, file, marshalled, null, null, null);
        }

        Text(String origin, String format, boolean file, boolean marshalled, String resource) {
            this(origin, format, file, marshalled, resource, null, null);
        }

        Text(String origin, String format, boolean file, boolean marshalled, String resource, Emptied emptied) {
            this(origin, format, file, marshalled, resource, emptied, null);
        }

        /** The names that can be read from this body without parsing it. */
        Set<String> readable() {
            if (bytes) {
                return BYTES_PROPERTIES;
            }
            if (!file) {
                return TEXT_PROPERTIES;
            }
            Set<String> answer = new HashSet<>(TEXT_PROPERTIES);
            answer.addAll(FILE_PROPERTIES);
            return answer;
        }
    }

    /**
     * What a walk knows besides the body: the route, the routes of the file, where reports go (null for a route a step
     * calls, which reports from its own walk), whether an http producer sends the body with POST, the verbs of the
     * OpenAPI operations a rest-openapi call can be judged by (empty when a REST binding may write the body), with the
     * fields their JSON requests need, the body types of the catalog, what is known about the variables of the message,
     * and the path parameters of the REST operations that reach the route, which are headers of its message.
     */
    private record Walk(String routeId, Map<String, JsonNode> byFrom, List<Error> errors, Set<String> seen, boolean post,
            Map<String, Map<String, String>> operations, Map<String, Map<String, List<String>>> requestFields,
            Map<String, ProjectFacts.Observed> observed, CatalogBodyTypes bodyTypes,
            Map<String, ProjectFacts.KameletDataTypes> kamelets, Map<String, Body> variables, Set<String> jsonArrays,
            Map<String, ProjectFacts.JsonFields> jsonFields, Map<String, List<Body>> sent, Set<String> pathParameters,
            Handled handled) {

        /**
         * The walk of a route a step calls: for its outcome alone, and the variables of the message it changes. The
         * called route runs on the same exchange, so it shares the variables, where a branch gets a copy.
         */
        Walk called() {
            return new Walk(
                    null, byFrom, null, seen, false, operations, requestFields, observed, bodyTypes, kamelets, variables,
                    jsonArrays, jsonFields, sent, pathParameters, handled);
        }

        /** The walk of the steps of a block: what a branch puts in a variable stays in the branch. */
        Walk branch() {
            return new Walk(
                    routeId, byFrom, errors, seen, post, operations, requestFields, observed, bodyTypes, kamelets,
                    new HashMap<>(variables), jsonArrays, jsonFields, sent, pathParameters, handled);
        }
    }

    /**
     * What the routes of the file hold where an error can happen, for the steps of an onException, which get the
     * message as it is there: the first parsed data a route has, and the variables the routes set.
     */
    private record Handled(List<Parsed> parsed, Map<String, Body> variables) {

        Handled() {
            this(new ArrayList<>(), new HashMap<>());
        }
    }

    /** A direct: or seda: route whose body at the start is not known, to walk again with what the file sends to it. */
    private record Unknown(String uri, String routeId, JsonNode steps, NodePath at, boolean post) {
    }

    static void check(JsonNode target, NodePath path, List<Error> errors, ProjectFacts facts, CatalogBodyTypes bodyTypes) {
        if (target == null || !target.isArray()) {
            return;
        }
        // a rest-openapi call and a REST route can only be judged when no REST binding can write the data
        boolean unbound = restUnbound(target, facts);
        Map<String, Map<String, String>> operations = unbound ? facts.operations() : Map.of();
        Map<String, Map<String, List<String>>> requestFields = unbound ? facts.requestFields() : Map.of();
        Set<String> restReplies = unbound ? restReplies(target, facts) : Set.of();
        Map<String, ProjectFacts.Observed> observed = facts != null ? facts.observed() : Map.of();
        Map<String, ProjectFacts.KameletDataTypes> kamelets = facts != null ? facts.kamelets() : Map.of();
        Set<String> jsonArrays = facts != null ? facts.jsonArrays() : Set.of();
        Map<String, ProjectFacts.JsonFields> jsonFields = facts != null ? facts.jsonFields() : Map.of();
        // the path parameters of the REST operations that reach each route, which say the header of its own message
        Map<String, Set<String>> pathParameters
                = RouteGraph.pathParameters(target, facts != null ? facts.pathParameters() : Map.of());
        // the bodies the routes send to each direct: or seda: endpoint, and the routes whose start is not known
        Map<String, List<Body>> sent = new HashMap<>();
        List<Unknown> unknown = new ArrayList<>();
        Map<String, JsonNode> byFrom = new HashMap<>();
        for (JsonNode entry : target) {
            JsonNode from = from(entry);
            String uri = from != null ? endpointOf(from) : null;
            if (uri != null) {
                byFrom.put(normalize(uri), entry);
            }
        }
        Handled handled = new Handled();
        for (int i = 0; i < target.size(); i++) {
            JsonNode entry = target.get(i);
            JsonNode from = from(entry);
            if (from == null) {
                continue;
            }
            NodePath at = path.append(i);
            JsonNode steps = from.get("steps");
            if (entry.has("route")) {
                at = at.append("route");
                if (steps == null) {
                    steps = entry.get("route").get("steps");
                    at = at.append("steps");
                } else {
                    at = at.append("from").append("steps");
                }
            } else {
                at = at.append("from").append("steps");
            }
            String id = entry.has("route") && entry.get("route").has("id") ? entry.get("route").get("id").asString("") : null;
            String uri = endpointOf(from);
            String consumer = scheme(uri);
            boolean post = NO_HTTP_HEADERS.contains(consumer) && !setsHttpHeaders(steps);
            // with variableReceive the message goes into the variable, and the route starts with no body
            boolean variable = bodyTypes.startsWithNoBody(from);
            Body start = uri == null || variable ? null
                    : "kamelet".equals(consumer)
                            ? kameletBody(kameletName(uri), kamelets, bodyTypes, "from: " + normalize(uri))
                    : consumerBody(uri, from, bodyTypes);
            if (start == null && uri != null && !variable) {
                // what the consumer gave in a running integration of the route
                start = observed(observed, ProjectFacts.consumerKey(uri), "from: " + normalize(uri) + " gave");
            }
            Map<String, Body> variables = new HashMap<>();
            String received = variable ? fixedName(from.get("variableReceive")) : null;
            if (received != null && !"kamelet".equals(consumer)) {
                // the message the consumer receives is in the variable
                put(variables, received, consumerBody(uri, from, bodyTypes, "from: " + normalize(uri) + " gives it"));
            }
            if (start == null && !variable && INTERNAL.contains(consumer)) {
                unknown.add(new Unknown(normalize(uri), id, steps, at, post));
            }
            Body end = walk(steps, start, at, new Walk(
                    id, byFrom, errors, new HashSet<>(), post, operations,
                    requestFields, observed, bodyTypes, kamelets, variables, jsonArrays, jsonFields, sent,
                    pathParameters.getOrDefault(normalize(uri), Set.of()), handled));
            // the body at the end of the route of a consumer that replies with text (platform-http), or of the route of
            // a REST call, is the reply
            boolean rest = uri != null && restReplies.contains(normalize(uri));
            CatalogBodyTypes.Answer reply = uri != null && !rest ? bodyTypes.consumerReply(uri, from) : null;
            if ((rest || reply != null && reply.onlyPayload()) && end instanceof Parsed parsed && steps != null
                    && steps.isArray() && !steps.isEmpty()
                    && steps.get(steps.size() - 1).propertyNames().iterator().hasNext()) {
                int last = steps.size() - 1;
                String caller = rest ? "REST call" : bodyTypes.http(uri) ? "HTTP request" : consumer + " request";
                errors.add(error(at.append(last).append(steps.get(last).propertyNames().iterator().next()), id,
                        new Need(
                                "the body at the end of the route is the reply to the " + caller, "as the last step",
                                rest),
                        parsed));
            }
        }
        // a direct: or seda: route that every call of the file sends the same JSON data to: what it reads of that data
        // is checked against its fields (r24 route-filter-and-multicast step 2: ${body[lineCount]} in the route the
        // multicast sends the order to). Only those reports: the route was walked already
        for (Unknown route : unknown) {
            List<Body> bodies = sent.get(route.uri());
            if (bodies == null || bodies.isEmpty() || !(bodies.get(0) instanceof Parsed first) || first.fields() == null
                    || first.list()
                    || bodies.stream().anyMatch(b -> !(b instanceof Parsed p) || !first.fields().equals(p.fields()))) {
                continue;
            }
            List<Error> found = new ArrayList<>();
            walk(route.steps(), new Parsed(
                    "every call of " + route.uri() + " in the file sends it", first.format(), false,
                    first.fields()), route.at(),
                    new Walk(
                            route.routeId(), byFrom, found, new HashSet<>(), route.post(), operations, requestFields,
                            observed, bodyTypes, kamelets, new HashMap<>(), jsonArrays, jsonFields, new HashMap<>(),
                            pathParameters.getOrDefault(route.uri(), Set.of()), null));
            for (Error e : found) {
                if (String.valueOf(e.getMessage()).contains(NO_FIELD)) {
                    errors.add(e);
                }
            }
        }
        onExceptions(target, path, handled, errors, byFrom, bodyTypes, observed, kamelets, jsonArrays, jsonFields);
        skippedLines(target, path, errors);
        for (int i = 0; i < target.size(); i++) {
            JsonNode entry = target.get(i);
            String id = entry.has("route") && entry.get("route").has("id") ? entry.get("route").get("id").asString("") : null;
            variablesOfSplitParts(entry, path.append(i), id, errors);
        }
    }

    /**
     * Where a route keeps a value of the message: the step that sets it, the words for it, and how simple reads it.
     */
    private record Kept(String step, String word, String reader, String readPattern) {

        Pattern reads(String name) {
            return Pattern.compile("\\$\\{" + readPattern + "[.:\\[]" + Pattern.quote(name) + "(?![\\w])");
        }
    }

    private static final List<Kept> KEPT = List.of(
            new Kept("setVariable", "the variable", "variable", "variables?"),
            new Kept("setProperty", "the exchange property", "exchangeProperty", "exchangePropert(?:y|ies)"),
            new Kept("setHeader", "the header", "header", "(?:in\\.)?headers?"));

    /** The exchange properties a split sets on each of its parts, and only there. */
    private static final List<String> SPLIT_PROPERTIES = List.of("CamelSplitIndex", "CamelSplitSize", "CamelSplitComplete");

    /**
     * How simple reads a property of the split: as an exchange property, or as a header, which falls back to the
     * exchange property of that name.
     */
    private static final Kept SPLIT_PROPERTY = new Kept(
            "setProperty", "the exchange property", "exchangeProperty",
            "(?:exchangePropert(?:y|ies)|(?:in\\.)?headers?)");

    /** What to do instead of reading a value of the parts after the split, or of counting in the parts. */
    private static final String ONCE_SPLIT = "To act once the whole input is split, do it in the split on the last part,"
                                             + " with a filter on ${exchangeProperty.CamelSplitComplete}, where"
                                             + " ${exchangeProperty.CamelSplitSize} is the number of parts; or give the"
                                             + " split an aggregationStrategy";

    /**
     * The values of the parts of a split, read where they are not there. Each part of a split runs on a copy of the
     * message, and without an aggregationStrategy the message after the split is the one before it:
     * <ul>
     * <li>a variable, exchange property or header that the steps of the split set has, after the split, the value it
     * had before the split. In the local-model benchmark (qwen4, Dec 2026) 7 of 26 failed runs of route-batch-file step
     * 3 counted the lines in a variable this way and logged "done: 0 lines" after the split; after the check of the
     * variable, the q4i night counted in an exchange property instead;</li>
     * <li>a value that a step of the split sets from its own value, a counter, starts again from the value before the
     * split on each part: "done: 1 lines" (q4i);</li>
     * <li>the properties of the split, such as CamelSplitSize, are on the parts only: after the split they are empty
     * ("done: lines", q4i), also when read as a header, which falls back to the exchange property.</li>
     * </ul>
     */
    static void variablesOfSplitParts(JsonNode node, NodePath at, String routeId, List<Error> errors) {
        if (node == null) {
            return;
        }
        String route = routeId != null ? "route " + routeId + ": " : "";
        if (node.isArray()) {
            for (int j = 0; j < node.size(); j++) {
                JsonNode step = node.get(j);
                JsonNode split = step != null && step.isObject() ? step.get("split") : null;
                if (split != null && split.isObject() && !split.has("aggregationStrategy")) {
                    for (Kept kept : KEPT) {
                        Set<String> counters = new TreeSet<>();
                        counters(split.get("steps"), at.append(j).append("split").append("steps"), kept, route,
                                counters, new HashSet<>(), errors);
                        Set<String> set = new TreeSet<>();
                        setValues(split, kept.step(), set);
                        for (String name : set) {
                            NodePath read = counters.contains(name) ? null : readAfter(node, j + 1, kept, name, at);
                            if (read != null) {
                                errors.add(error(read, route + "${" + kept.reader() + "." + name + "} is read after the"
                                                       + " split, but " + kept.word() + " " + name + " is set in the"
                                                       + " steps of the split, which run on a copy of the message for"
                                                       + " each part: after the split the message has " + name
                                                       + " as it was before the split. " + ONCE_SPLIT));
                            }
                        }
                    }
                    for (String property : SPLIT_PROPERTIES) {
                        NodePath read = readAfter(node, j + 1, SPLIT_PROPERTY, property, at);
                        if (read != null) {
                            errors.add(error(read, route + property + " is read after the split, but the split sets"
                                                   + " the exchange property " + property + " on its parts only, in its"
                                                   + " steps: after the split it is empty. " + ONCE_SPLIT));
                        }
                    }
                }
                variablesOfSplitParts(step, at.append(j), routeId, errors);
            }
            return;
        }
        if (node.isObject()) {
            for (var it = node.propertyNames().iterator(); it.hasNext();) {
                String key = it.next();
                variablesOfSplitParts(node.get(key), at.append(key), routeId, errors);
            }
        }
    }

    private static Error error(NodePath at, String message) {
        return Error.builder()
                .keyword("type")
                .instanceLocation(at)
                .messageKey("type")
                .format(new MessageFormat("{0}"))
                .arguments(message)
                .build();
    }

    /**
     * Reports the steps of a split that set a value from its own value, such as a setProperty lines with
     * ${exchangeProperty.lines}++, and adds their names. Not in a loop or a nested split, whose steps run more than
     * once on the same copy, and not after a step of the part that set the value from something else (the part counts
     * on its own).
     */
    private static void counters(
            JsonNode steps, NodePath at, Kept kept, String route, Set<String> names, Set<String> setInPart,
            List<Error> errors) {
        if (steps == null || !steps.isArray()) {
            return;
        }
        for (int i = 0; i < steps.size(); i++) {
            JsonNode step = steps.get(i);
            if (step == null || !step.isObject() || !step.propertyNames().iterator().hasNext()) {
                continue;
            }
            String name = step.propertyNames().iterator().next();
            JsonNode value = step.get(name);
            if (kept.step().equals(name) && value != null && value.isObject()) {
                String counter = fixedName(value.get("name"));
                List<String> texts = new ArrayList<>();
                simpleExpressions(value, texts);
                // from its own value and something more, such as ++ or a sum: not a copy of the value to itself
                boolean fromItself = counter != null && texts.stream().anyMatch(t -> kept.reads(counter).matcher(t).find()
                        && !Pattern.compile(kept.reads(counter).pattern() + "[^}]*}").matcher(t).replaceAll("").isBlank());
                if (counter != null && !fromItself) {
                    setInPart.add(counter);
                }
                if (fromItself && !counter.contains(":") && !names.contains(counter) && !setInPart.contains(counter)) {
                    names.add(counter);
                    errors.add(error(at.append(i).append(name), route + kept.word() + " " + counter + " is set from"
                                                                + " its own value in the steps of the split, but each"
                                                                + " part runs on a copy of the message made before the"
                                                                + " split: every part starts from the value " + counter
                                                                + " had before the split, so the count does not add"
                                                                + " up, also not after the split. The number of the"
                                                                + " part is ${exchangeProperty.CamelSplitIndex} (from"
                                                                + " 0). " + ONCE_SPLIT));
                }
            }
            if ("loop".equals(name) || "split".equals(name) || value == null || !value.isContainer()) {
                continue;
            }
            for (var it = value.propertyNames().iterator(); it.hasNext();) {
                String key = it.next();
                JsonNode child = value.get(key);
                if ("steps".equals(key)) {
                    counters(child, at.append(i).append(name).append(key), kept, route, names, setInPart, errors);
                } else if (child != null && child.isArray()) {
                    // the when blocks of a choice, the doCatch blocks of a doTry
                    for (int w = 0; w < child.size(); w++) {
                        JsonNode block = child.get(w);
                        if (block != null && block.isObject() && block.has("steps")) {
                            counters(block.get("steps"), at.append(i).append(name).append(key).append(w).append("steps"),
                                    kept, route, names, setInPart, errors);
                        }
                    }
                } else if (child != null && child.isObject() && child.has("steps")) {
                    // the otherwise of a choice, the doFinally of a doTry
                    counters(child.get("steps"), at.append(i).append(name).append(key).append("steps"), kept, route,
                            names, setInPart, errors);
                }
            }
        }
    }

    /**
     * The names of the values that a step (setVariable, setProperty or setHeader) sets in the node, at any depth; not
     * the global: or route: ones.
     */
    private static void setValues(JsonNode node, String setStep, Set<String> names) {
        if (node == null) {
            return;
        }
        if (node.isArray()) {
            node.forEach(n -> setValues(n, setStep, names));
            return;
        }
        if (!node.isObject()) {
            return;
        }
        for (var it = node.propertyNames().iterator(); it.hasNext();) {
            String key = it.next();
            JsonNode child = node.get(key);
            if (setStep.equals(key) && child.isObject()) {
                String name = fixedName(child.get("name"));
                if (name != null && !name.contains(":")) {
                    names.add(name);
                }
            }
            setValues(child, setStep, names);
        }
    }

    /**
     * The first step from index start of the steps that reads the value with simple, in its own expressions or in the
     * steps in it, before a step sets it again; null when none does.
     */
    private static NodePath readAfter(JsonNode steps, int start, Kept kept, String value, NodePath at) {
        Pattern read = kept.reads(value);
        for (int k = start; k < steps.size(); k++) {
            JsonNode step = steps.get(k);
            if (step == null || !step.isObject() || !step.propertyNames().iterator().hasNext()) {
                continue;
            }
            String name = step.propertyNames().iterator().next();
            if ("split".equals(name) && SPLIT_PROPERTIES.contains(value)) {
                // a later split sets its properties on its own parts
                return null;
            }
            List<String> texts = new ArrayList<>();
            allTexts(step, texts);
            if (texts.stream().anyMatch(t -> read.matcher(t).find())) {
                return at.append(k).append(name);
            }
            Set<String> again = new TreeSet<>();
            setValues(step, kept.step(), again);
            if (again.contains(value)) {
                return null;
            }
        }
        return null;
    }

    /** The simple expressions and templates of a node and of the steps in it. */
    private static void allTexts(JsonNode node, List<String> answer) {
        if (node == null || !node.isContainer()) {
            return;
        }
        if (node.isArray()) {
            node.forEach(child -> allTexts(child, answer));
            return;
        }
        for (var it = node.propertyNames().iterator(); it.hasNext();) {
            String key = it.next();
            JsonNode child = node.get(key);
            if ("simple".equals(key)) {
                String text = expressionText(child);
                if (text != null) {
                    answer.add(text);
                }
            } else {
                templates(key, child).forEach(t -> answer.add(t.text()));
                allTexts(child, answer);
            }
        }
    }

    /**
     * An unmarshal with csv and skipHeaderRecord in the steps of a split by lines. The option skips the first record of
     * each unmarshal, and each unmarshal there gets one line: every line is skipped, and the body is an empty List. In
     * the local-model benchmark (qwen4, Dec 2026) 4 runs of route-batch-file step 1 failed this way, with the first
     * element of the empty List out of bounds at runtime.
     */
    static void skippedLines(JsonNode node, NodePath at, List<Error> errors) {
        if (node == null) {
            return;
        }
        if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                skippedLines(node.get(i), at.append(i), errors);
            }
            return;
        }
        if (!node.isObject()) {
            return;
        }
        for (var it = node.propertyNames().iterator(); it.hasNext();) {
            String key = it.next();
            JsonNode child = node.get(key);
            if ("split".equals(key) && splitsLines(child)) {
                skipsEachLine(child.get("steps"), at.append(key).append("steps"), errors);
            }
            skippedLines(child, at.append(key), errors);
        }
    }

    /**
     * Reports an unmarshal with csv and skipHeaderRecord in the steps of a split by lines, also in a block of them (a
     * filter, a choice), but not in a split inside it, which splits something else.
     */
    private static void skipsEachLine(JsonNode node, NodePath at, List<Error> errors) {
        if (node == null) {
            return;
        }
        if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                skipsEachLine(node.get(i), at.append(i), errors);
            }
            return;
        }
        if (!node.isObject()) {
            return;
        }
        for (var it = node.propertyNames().iterator(); it.hasNext();) {
            String key = it.next();
            JsonNode child = node.get(key);
            if ("split".equals(key)) {
                continue;
            }
            JsonNode skip = "unmarshal".equals(key) ? child.path("csv").get("skipHeaderRecord") : null;
            if (skip != null && (skip.isBoolean() && skip.booleanValue() || "true".equalsIgnoreCase(skip.asString("")))) {
                errors.add(Error.builder()
                        .keyword("type")
                        .instanceLocation(at.append(key))
                        .messageKey("type")
                        .format(new MessageFormat("{0}"))
                        .arguments("unmarshal: csv with skipHeaderRecord: true skips the first record of each"
                                   + " unmarshal, and in this split each unmarshal gets one line: every line is skipped,"
                                   + " and the body is an empty List. Skip the header line once, with skipFirst: true on"
                                   + " the tokenize of the split, and leave out skipHeaderRecord")
                        .build());
            } else if (child.isArray() || child.isObject()) {
                skipsEachLine(child, at.append(key), errors);
            }
        }
    }

    /** Whether a split splits the text by lines: a tokenize with a line break as its token. */
    private static boolean splitsLines(JsonNode split) {
        if (split == null || !split.isObject()) {
            return false;
        }
        JsonNode tokenize = split.has("tokenize") ? split.get("tokenize") : split.path("expression").get("tokenize");
        if (tokenize == null) {
            return false;
        }
        String token = tokenize.isObject() ? tokenize.path("token").asString("") : tokenize.asString("");
        return "\n".equals(token) || "\r\n".equals(token) || "\\n".equals(token) || "\\r\\n".equals(token);
    }

    /**
     * The steps of each onException of the file, with the body they get when an error happens where a route holds
     * parsed data. In the local-model benchmark (qwen4, Dec 2026) a model was asked to write each line of a CSV file
     * that cannot be read to a rejects file, as it is in the file. In 6 of 10 runs its onException wrote the parsed row
     * (a Map) instead, as ${body} or a variable set after the unmarshal, and the file endpoint cannot write a Map. No
     * run was told: the steps of an onException were not walked. With useOriginalBody (or useOriginalMessage) the steps
     * get the body as it came into the route, so they are not judged by the data.
     */
    private static void onExceptions(
            JsonNode target, NodePath path, Handled handled, List<Error> errors, Map<String, JsonNode> byFrom,
            CatalogBodyTypes bodyTypes, Map<String, ProjectFacts.Observed> observed,
            Map<String, ProjectFacts.KameletDataTypes> kamelets, Set<String> jsonArrays,
            Map<String, ProjectFacts.JsonFields> jsonFields) {
        if (handled.parsed().isEmpty()) {
            return;
        }
        Parsed data = handled.parsed().get(0);
        for (int i = 0; i < target.size(); i++) {
            JsonNode onException = target.get(i).get("onException");
            if (onException == null || !onException.isObject() || original(onException)) {
                continue;
            }
            Parsed where = new Parsed(
                    "the steps of an onException get the message as it is where the error happened (" + data.origin()
                                      + ")",
                    data.format(), data.list(), data.fields());
            List<Error> found = new ArrayList<>();
            walk(onException.get("steps"), where, path.append(i).append("onException").append("steps"),
                    new Walk(
                            null, byFrom, found, new HashSet<>(), false, Map.of(), Map.of(), observed, bodyTypes,
                            kamelets, new HashMap<>(handled.variables()), jsonArrays, jsonFields, new HashMap<>(),
                            Set.of(), null));
            for (Error e : found) {
                errors.add(Error.builder()
                        .keyword("type")
                        .instanceLocation(e.getInstanceLocation())
                        .messageKey("type")
                        .format(new MessageFormat("{0}"))
                        .arguments(e.getMessage() + ORIGINAL_BODY)
                        .build());
            }
        }
    }

    /** How the steps of an onException get the body as it came into the route, which a report about them adds. */
    static final String ORIGINAL_BODY = ". Or, for the body as it came into the route, set useOriginalBody: true on the"
                                        + " onException: inside a split its steps then get the part the split made,"
                                        + " such as a line of the file as it was read";

    /** Whether an onException gives its steps the body as it came into the route. */
    private static boolean original(JsonNode onException) {
        for (String key : List.of("useOriginalBody", "useOriginalMessage")) {
            JsonNode v = onException.get(key);
            if (v != null && (v.isBoolean() && v.booleanValue() || "true".equalsIgnoreCase(v.asString("")))) {
                return true;
            }
        }
        return false;
    }

    /** The components a route of the file is reached through, with the body of its caller. */
    private static final Set<String> INTERNAL = Set.of("direct", "seda", "direct-vm");

    /** What a report of a field the JSON data does not have says. */
    private static final String NO_FIELD = ", but the data here has no field ";

    /**
     * Whether the steps set or read an HTTP control header (CamelHttpMethod, CamelHttpQuery...), which can make an http
     * producer call with GET and leave the body out. A match anywhere in the steps only turns the http check off for
     * the route: it errs on the quiet side.
     */
    private static boolean setsHttpHeaders(JsonNode steps) {
        return steps != null && steps.toString().toLowerCase(Locale.ROOT).contains("camelhttp");
    }

    /**
     * The body a consumer starts with, as the catalog says: the file as read (file, ftp), text or bytes (aws2-sqs,
     * paho-mqtt5), or data (a row of sql); null when it is not known, or neither text nor data.
     */
    private static Body consumerBody(String uri, JsonNode from, CatalogBodyTypes bodyTypes) {
        return consumerBody(uri, from, bodyTypes, "the " + scheme(uri) + " consumer gives it");
    }

    /**
     * The body a consumer gives, as the catalog says, with where it comes from in words: pollEnrich: file:in gives it.
     */
    private static Body consumerBody(String uri, JsonNode from, CatalogBodyTypes bodyTypes, String consumer) {
        CatalogBodyTypes.Answer out = bodyTypes.consumerOut(uri, from);
        if (out == null) {
            return null;
        }
        if (out.payload()) {
            // the file as read has the format of the files it reads, and the data of the files in its directory
            return out.file()
                    ? new Text(consumer, fileFormat(from), true, false, directoryKey(uri, from))
                    : new Text(
                            consumer + " as " + out.inWords(), out.dataFormat(), false, false, null, null, null,
                            onlyBytes(out));
        }
        return out.data() ? new Parsed(consumer + " as " + out.inWords(), out.dataFormat()) : null;
    }

    /** The format of the files a file consumer reads, by the extension it includes, in its parameters or its uri. */
    private static String fileFormat(JsonNode from) {
        JsonNode parameters = from.get("parameters");
        String uri = endpointOf(from);
        String format = null;
        for (String key : new String[] { "include", "antInclude", "fileName" }) {
            String value = parameters != null && parameters.isObject() && parameters.has(key)
                    ? parameters.get(key).asString("") : queryValue(uri, key);
            if (format == null && value != null) {
                // .*\.csv and *.csv end with the extension, as a file name does
                format = formatOf(value.replace("\\", ""));
            }
        }
        return format;
    }

    /** The value of an option in the query of an endpoint uri, or null. */
    private static String queryValue(String uri, String key) {
        int q = uri != null ? uri.indexOf('?') : -1;
        if (q < 0) {
            return null;
        }
        for (String pair : uri.substring(q + 1).split("&")) {
            if (pair.startsWith(key + "=")) {
                return pair.substring(key.length() + 1);
            }
        }
        return null;
    }

    /**
     * The body a producer or a data type transformer leaves as the catalog says it: text (the response of the http
     * producer) or data (the List of a mongodb findAll); null when it is not known, or neither text nor data.
     */
    private static Body producerBody(CatalogBodyTypes.Answer out, String origin) {
        if (out == null) {
            return null;
        }
        if (out.payload()) {
            return new Text(
                    origin + " as " + out.inWords(), out.dataFormat(), out.file(), false, null, null, null,
                    onlyBytes(out));
        }
        return out.data() ? new Parsed(origin + " as " + out.inWords(), out.dataFormat()) : null;
    }

    /**
     * Walks the steps in order with what is known about the body, reports the reads that need parsed data where it is
     * text and the steps that need text where it is parsed data, and answers what is known at the end. A report is only
     * made when errors is not null: the routes a step calls are walked for their outcome alone, and report from their
     * own walk.
     */
    private static Body walk(JsonNode steps, Body body, NodePath at, Walk w) {
        if (steps == null || !steps.isArray()) {
            return body;
        }
        for (int j = 0; j < steps.size(); j++) {
            JsonNode step = steps.get(j);
            if (!step.isObject() || !step.propertyNames().iterator().hasNext()) {
                body = null;
                w.variables().clear();
                continue;
            }
            String name = step.propertyNames().iterator().next();
            JsonNode value = step.get(name);
            NodePath here = at.append(j).append(name);
            if (w.errors() != null) {
                recordSend(name, value, body, w);
            }
            if (body instanceof Parsed parsed && w.handled() != null && w.handled().parsed().isEmpty()) {
                w.handled().parsed().add(parsed);
            }
            boolean splitWalked = false;
            if (w.errors() != null && parsesData(name, value, body, here, w)) {
                // the unmarshal fails at runtime, so what comes after it is not run: one report
                body = null;
                continue;
            }
            if (body != null && w.errors() != null) {
                if (w.bodyTypes().stepsHaveTheBody(name, value)) {
                    walkBlock(value, body, here, w.branch());
                } else if (body instanceof Text text) {
                    // after a pollEnrich, a read of a field of the data it replaced is the one to report
                    String read = text.replaced() != null
                            ? replacedRead(name, value, text, polled(text, w))
                            : null;
                    if (read == null) {
                        read = readIn(value, text.readable());
                    }
                    if (read == null) {
                        read = templateRead(name, value, text.readable());
                    }
                    if (read != null) {
                        w.errors().add(error(here, w.routeId(), read, text, polled(text, w), fieldsRead(name, value)));
                    } else if (text.emptied() == Emptied.TO_EMPTY_TEXT) {
                        String post = postOfEmptyText(name, value, w);
                        if (post != null) {
                            w.errors().add(emptyPostError(here, w.routeId(), post, text));
                        }
                    }
                } else if (body instanceof Parsed parsed && parsed.list() && "convertBodyTo".equals(name)
                        && toMap(value)) {
                    w.errors().add(Error.builder()
                            .keyword("type")
                            .instanceLocation(here)
                            .messageKey("type")
                            .format(new MessageFormat("{0}"))
                            .arguments((w.routeId() != null ? "route " + w.routeId() + ": " : "")
                                       + "convertBodyTo a Map, but the body here is a List, and there is no conversion"
                                       + " of a List to a Map - " + parsed.origin()
                                       + ": setBody with simple ${body[0]} makes its first element the body")
                            .build());
                    body = null;
                    continue;
                } else if (body instanceof Parsed parsed && parsed.list()
                        && (listRead(value) != null || templateRead(name, value, LIST_PROPERTIES) != null)) {
                    String read = listRead(value);
                    w.errors().add(listError(here, w,
                            read != null ? read : templateRead(name, value, LIST_PROPERTIES), parsed));
                    // the read fails at runtime, so what comes after it is not run with this body: one report
                    body = null;
                    continue;
                } else if (body instanceof Parsed parsed) {
                    String unknownField = parsed.list() || parsed.fields() == null
                            ? null : unknownField(name, value, parsed.fields());
                    if (unknownField != null) {
                        // a field that is not there is null, and the route goes on
                        w.errors().add(fieldError(here, w, unknownField, parsed, fieldsRead(name, value)));
                    }
                    Need need = needsText(name, value, w);
                    Parsed element = "split".equals(name) ? splitElement(value, parsed, w.bodyTypes()) : null;
                    if (need != null) {
                        w.errors().add(error(here, w.routeId(), need, parsed,
                                SENDS_THE_BODY.contains(name) ? marshalledInto(parsed, w) : null, name));
                        if (!"wireTap".equals(name)) {
                            // the step fails at runtime, so what comes after it is not run with this body: one report.
                            // A wire tap fails on its own thread, and the route goes on
                            body = null;
                            continue;
                        }
                    } else if (element != null) {
                        walk(value.get("steps"), element, here.append("steps"), w.branch());
                        splitWalked = true;
                    }
                }
            }
            if ("split".equals(name) && !splitWalked && w.errors() != null && value != null && value.isObject()) {
                // an element that is not known: what the steps of the split set themselves still is, such as the
                // empty text a GET is then sent with (r24 connect-http-client)
                walk(value.get("steps"), null, here.append("steps"), w.branch());
            }
            if (w.errors() != null) {
                readsOfVariables(name, value, here, w);
                Error javaText = javaText(name, value, body, here, w);
                if (javaText != null) {
                    w.errors().add(javaText);
                }
            }
            remember(name, value, body, w);
            if (w.handled() != null) {
                w.variables().forEach(w.handled().variables()::putIfAbsent);
            }
            body = after(name, value, body, w);
        }
        return body;
    }

    /**
     * A choice, filter or doTry: its predicates read the body at the step, and so do its steps until one changes it.
     */
    private static void walkBlock(JsonNode node, Body body, NodePath at, Walk w) {
        if (node == null) {
            return;
        }
        if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                walkBlock(node.get(i), body, at.append(i), w);
            }
            return;
        }
        if (!node.isObject()) {
            return;
        }
        for (var it = node.propertyNames().iterator(); it.hasNext();) {
            String key = it.next();
            JsonNode child = node.get(key);
            if ("steps".equals(key)) {
                walk(child, body, at.append(key), w);
            } else if (w.bodyTypes().isEip(key)) {
                // a when or an otherwise has the body of its choice, a doCatch the one of the step that failed
                if (w.bodyTypes().stepsHaveTheBody(key, child)) {
                    walkBlock(child, body, at.append(key), w);
                }
            } else if (child.isArray()) {
                walkBlock(child, body, at.append(key), w);
            } else if (body instanceof Text text) {
                String read = readEntry(key, child, text.readable());
                if (read != null) {
                    w.errors().add(error(at.append(key), w.routeId(), read, text, polled(text, w), fieldsRead(key, child)));
                }
            } else if (body instanceof Parsed parsed && parsed.list()) {
                String read = listEntry(key, child);
                if (read != null) {
                    w.errors().add(listError(at.append(key), w, read, parsed));
                }
            } else if (body instanceof Parsed parsed && parsed.fields() != null) {
                String read = unknownField(key, child, parsed.fields());
                if (read != null) {
                    w.errors().add(fieldError(at.append(key), w, read, parsed, fieldsRead(key, child)));
                }
            }
        }
    }

    /** What is known about the body after a step. */
    private static Body after(String name, JsonNode value, Body body, Walk w) {
        if (w.bodyTypes().keepsTheBody(name, value)) {
            // log, setHeader, and a to or an unmarshal whose result goes into a variable (variableReceive)
            return body;
        }
        switch (name) {
            case "setBody", "transform" -> {
                String whole = wholeRead(value);
                if ("${body}".equals(whole)) {
                    return body;
                }
                Matcher variable = whole != null ? WHOLE_VARIABLE.matcher(whole) : null;
                if (variable != null && variable.matches()) {
                    return w.variables().get(variable.group(1));
                }
                Text text = setBodyText(value);
                if (text != null || !(body instanceof Parsed parsed)) {
                    return text;
                }
                String call = keepsData(value);
                return call != null
                        ? new Parsed(parsed.origin() + ", and groovy " + call + " keeps it as data", parsed.format())
                        : null;
            }
            case "unmarshal" -> {
                Parsed parsed = unmarshalled(value, w.bodyTypes());
                ProjectFacts.JsonFields fields = parsed != null && "json".equals(parsed.format())
                        && body instanceof Text text && text.resource() != null
                                ? w.jsonFields().get(text.resource()) : null;
                if (parsed != null && "json".equals(parsed.format()) && body instanceof Text text
                        && text.resource() != null && w.jsonArrays().contains(text.resource())) {
                    String file = text.resource().substring(text.resource().indexOf(':') + 1);
                    return new Parsed(
                            "unmarshal: json turns the JSON array of " + file + " into a List", "json", true, fields);
                }
                Parsed answer = fields != null ? new Parsed(parsed.origin(), "json", fields.list(), fields) : parsed;
                // what a pollEnrich polled, parsed: the data it replaced is still what a field read may mean
                return answer != null && body instanceof Text text && text.replaced() != null && !value.has("variableSend")
                        ? new Parsed(answer.origin(), answer.format(), answer.list(), answer.fields(), text.replaced())
                        : answer;
            }
            case "marshal" -> {
                return marshalled(value, body);
            }
            case "convertBodyTo" -> {
                String type = value != null && value.isObject() && value.has("type") ? value.get("type").asString("")
                        : value != null && value.isString() ? value.asString() : "";
                String format = body != null ? body.format() : null;
                if ("byte[]".equals(type)) {
                    // a byte[] has none of the properties of text, such as lines or trim (CAMEL-27154)
                    return new Text("convertBodyTo byte[] makes it bytes", format, false, false, null, null, null, true);
                }
                return "String".equals(type) || "java.lang.String".equals(type)
                        ? new Text("convertBodyTo " + type + " makes it text", format)
                        : null;
            }
            case "transformDataType" -> {
                // what the data type transformer of toType makes, as the catalog says
                CatalogBodyTypes.Answer out = w.bodyTypes().transformerOut(value);
                if (out != null && out.unchanged()) {
                    // the CloudEvent transformers set headers only
                    return body;
                }
                return producerBody(out, "transformDataType: " + toTypeOf(value) + " makes it");
            }
            case "pollEnrich", "poll" -> {
                // with no variableReceive and no aggregation strategy the polled message is the body: a file as it was
                // read (r24 enrich step 2: ${body[name]} after a pollEnrich of the customer file, which the validator
                // took for unknown)
                String uri = sendUri(name, value);
                Body polled = uri != null && !mergesTheReply(value)
                        ? consumerBody(uri, endpointNode(uri), w.bodyTypes(), name + ": " + normalize(uri) + " gives it")
                        : null;
                // and the data it replaced, which a field read after it may mean (r25 enrich step 2: ${body[orderId]}
                // of the order, told to unmarshal the customer file, which lost the order)
                return polled instanceof Text t && body instanceof Parsed data
                        ? new Text(
                                t.origin(), t.format(), t.file(), t.marshalled(), t.resource(), t.emptied(),
                                new Replaced(data, name, variableFor(t.resource())), t.bytes())
                        : polled;
            }
            case "kamelet" -> {
                // what the Kamelet leaves, as the transformer of its out data type says
                String kamelet = kameletName(value);
                return kamelet != null ? kameletAfter(kamelet, body, w, "kamelet: " + kamelet) : null;
            }
            case "to", "toD" -> {
                String uri = endpointOf(value);
                if ("kamelet".equals(scheme(uri))) {
                    return kameletAfter(kameletName(uri), body, w, name + ": " + normalize(uri));
                }
                CatalogBodyTypes.Answer out = uri != null ? w.bodyTypes().producerOut(uri, value) : null;
                if (out != null && out.unchanged()) {
                    // log, a file write
                    return body;
                }
                Body returned = calledRoute(name, uri, body, w);
                if (returned == null) {
                    returned = producerBody(out, name + ": " + normalize(uri) + " returns it");
                }
                if (returned == null && uri != null) {
                    // what the producer returned in a running integration of the route
                    returned = observed(w.observed(), ProjectFacts.producerKey(uri),
                            name + ": " + normalize(uri) + " returned");
                }
                return returned;
            }
            default -> {
                return null;
            }
        }
    }

    /**
     * What a direct: or seda: route of the file returns to the to: that calls it, as its walk ends; null when the walk
     * does not know, or the endpoint is not a route of the file.
     */
    private static Body calledRoute(String name, String uri, Body body, Walk w) {
        JsonNode called = uri != null ? w.byFrom().get(normalize(uri)) : null;
        if (called == null || !"to".equals(name) || !w.seen().add(normalize(uri))) {
            return null;
        }
        JsonNode from = from(called);
        JsonNode steps = from.has("steps") ? from.get("steps")
                : called.has("route") ? called.get("route").get("steps") : null;
        Body end = walk(steps, body, new NodePath(PathType.JSON_POINTER), w.called());
        w.seen().remove(normalize(uri));
        if (end instanceof Text t) {
            // a byte[] stays bytes, which has none of the properties of text (CAMEL-27154)
            return new Text(
                    "to: " + normalize(uri) + " returns it as " + (t.bytes() ? "bytes" : "text") + " (" + t.origin() + ")",
                    t.format(), t.file(), false, null, null, null, t.bytes());
        } else if (end instanceof Parsed p) {
            return new Parsed("to: " + normalize(uri) + " returns it as data (" + p.origin() + ")", p.format());
        }
        return null;
    }

    /**
     * What a running integration of the routes saw at an endpoint (CAMEL-25750), when all the bodies were of one kind:
     * text for a payload, parsed data for data or a collection. Null when it was not seen, or seen with more than one
     * kind, so the walk says nothing there.
     */
    private static Body observed(Map<String, ProjectFacts.Observed> observed, String key, String what) {
        ProjectFacts.Observed seen = observed.get(key);
        if (seen == null || seen.kinds().size() != 1 || seen.types().isEmpty()) {
            return null;
        }
        String origin = "in the running app, " + what + " " + inWords(seen.types());
        return switch (seen.kinds().get(0)) {
            case "payload" -> new Text(
                    origin, null, seen.types().stream().anyMatch(TextBodyFlow::isFile), false, null,
                    null, null, seen.types().stream().allMatch("byte[]"::equals));
            case "data", "collection" -> new Parsed(origin, null);
            default -> null;
        };
    }

    /** Whether the catalog says the body is bytes, and nothing else but no body: a byte[] (CAMEL-27154). */
    private static boolean onlyBytes(CatalogBodyTypes.Answer out) {
        return out.carriers().contains("bytes") && out.carriers().stream().allMatch(c -> "bytes".equals(c) || "null".equals(c));
    }

    /** Whether a body type is the file as a file consumer reads it. */
    private static boolean isFile(String type) {
        String name = simpleName(type);
        return name.endsWith("GenericFile") || name.endsWith("RemoteFile");
    }

    /** Body types in words: a String, or a String or a byte[]. */
    private static String inWords(List<String> types) {
        StringJoiner sj = new StringJoiner(" or ");
        for (String type : types) {
            String name = simpleName(type);
            sj.add(("AEIOU".indexOf(Character.toUpperCase(name.charAt(0))) >= 0 ? "an " : "a ") + name);
        }
        return sj.toString();
    }

    private static String simpleName(String type) {
        return type.substring(type.lastIndexOf('.') + 1);
    }

    /**
     * The body after a setBody: text for a constant, and for a simple template that is more than one ${...}; not known
     * for any other language, which may return data.
     */
    private static Text setBodyText(JsonNode value) {
        JsonNode node = value != null && value.has("expression") ? value.get("expression") : value;
        if (node == null || !node.isObject() || !node.propertyNames().iterator().hasNext()) {
            return null;
        }
        String language = node.propertyNames().iterator().next();
        String expression = expressionText(node.get(language));
        if (expression == null) {
            return null;
        }
        // r24 connect-http-client: a setBody ${null} before the split of the lines, and a constant "" before a GET
        if (("constant".equals(language) && expression.isEmpty())
                || ("simple".equals(language) && expression.trim().isEmpty())) {
            return new Text(
                    "setBody with " + language + " \"\" sets empty text", null, false, false, null,
                    Emptied.TO_EMPTY_TEXT);
        }
        if ("simple".equals(language) && "${null}".equals(expression.trim())) {
            return new Text("setBody with ${null} empties it", null, false, false, null, Emptied.TO_NULL);
        }
        if ("constant".equals(language)) {
            String origin = expression.startsWith("resource:")
                    ? "setBody with constant: " + expression + " loads the file as text"
                    : "setBody with constant sets text";
            return new Text(
                    origin, formatOf(expression), false, false,
                    expression.startsWith("resource:") ? expression.substring("resource:".length()).trim() : null);
        }
        if ("simple".equals(language)) {
            String trimmed = expression.trim();
            boolean single = trimmed.startsWith("${") && trimmed.endsWith("}") && trimmed.indexOf("${", 2) < 0;
            return single ? null : new Text("setBody with a simple template sets text", formatOf(trimmed));
        }
        return null;
    }

    /**
     * The body after an unmarshal: parsed data for a data format that makes a Map or a List of the text, as the catalog
     * says with the options of the step (not with unmarshalType, which makes an object of a class, or lazyLoad, an
     * iterator).
     */
    private static Parsed unmarshalled(JsonNode value, CatalogBodyTypes bodyTypes) {
        String format = dataFormatOf(value);
        if (format == null) {
            return null;
        }
        CatalogBodyTypes.Answer out = bodyTypes.unmarshalOut(format, value.get(format));
        if (out == null || !out.data()) {
            return null;
        }
        // csv makes a List of the rows, also of one line, as the body types of the catalog say
        boolean list = out.carriers().equals(List.of("list"));
        return new Parsed(
                list
                        ? "unmarshal: " + format + " turns the text into a List of its rows, also of one line"
                        : "unmarshal: " + format + " turns the text into data",
                format, list);
    }

    /**
     * The text a marshal writes; marshalled when the body it writes is known to be parsed data. When the body before it
     * is not known, as at the start of a direct: route a wire tap sends to, the origin says so: the marshal may then be
     * the step the model wants, and the field is read too late, or a marshal written for an unmarshal.
     */
    private static Text marshalled(JsonNode value, Body body) {
        String format = dataFormatOf(value);
        if (body == null) {
            return new Text("marshal" + (format != null ? ": " + format : "") + " " + UNKNOWN_MARSHAL, format);
        }
        return new Text(
                "marshal" + (format != null ? ": " + format : "")
                        + " writes data as text (marshal turns data into text, unmarshal turns text into data)",
                format, false, body instanceof Parsed);
    }

    /** The data format of an unmarshal or a marshal: the key that is not one of its options, such as json. */
    private static String dataFormatOf(JsonNode value) {
        if (value == null || !value.isObject()) {
            return null;
        }
        for (var it = value.propertyNames().iterator(); it.hasNext();) {
            String key = it.next();
            if (!DATA_FORMAT_OPTIONS.contains(key)) {
                return key;
            }
        }
        return null;
    }

    /**
     * An unmarshal of data that is parsed already: the body after an unmarshal, or a variable that holds data
     * (variableSend). The data format reads text, and a Map is no text: "No type converter available to convert from
     * type: java.util.LinkedHashMap to the required type: java.io.InputStream". Reports it, and answers whether it did.
     */
    private static boolean parsesData(String name, JsonNode value, Body body, NodePath at, Walk w) {
        String format = "unmarshal".equals(name) ? dataFormatOf(value) : null;
        if (format == null) {
            return false;
        }
        String variable = fixedName(value.get("variableSend"));
        Body input = variable != null ? w.variables().get(variable) : value.has("variableSend") ? null : body;
        CatalogBodyTypes.Answer in = input instanceof Parsed ? w.bodyTypes().unmarshalIn(format, value.get(format)) : null;
        if (in == null || !in.onlyPayload()) {
            return false;
        }
        String held = variable != null ? "the variable " + variable + " holds" : "the body here is";
        String fix = variable != null
                ? "the variable is data already, so leave this unmarshal out, and read its fields as they are, such as"
                  + " ${variable." + variable + "[name]}"
                : "the body is data already, so leave this unmarshal out, and read its fields as they are; to parse text"
                  + " in a variable, unmarshal it with variableSend and variableReceive set to its name";
        w.errors().add(Error.builder()
                .keyword("type")
                .instanceLocation(at)
                .messageKey("type")
                .format(new MessageFormat("{0}"))
                .arguments((w.routeId() != null ? "route " + w.routeId() + ": " : "") + "unmarshal: " + format
                           + " parses text (" + in.inWords() + "), but " + held
                           + " parsed data (a Map or a List), not text - " + input.origin() + ": " + fix)
                .build());
        return true;
    }

    /**
     * Remembers what a step puts in a variable: the result of a step with variableReceive, which is what the step would
     * leave in the body, and the body or a constant a setVariable sets. A step that may set any variable (a bean, a
     * call of a route the walk does not follow, a block with such a step) makes the walk forget them all, so that it
     * only reports a variable it is certain of.
     */
    private static void remember(String name, JsonNode value, Body body, Walk w) {
        Map<String, Body> variables = w.variables();
        String uri = sendUri(name, value);
        boolean callsARoute = uri != null && ROUTES.contains(scheme(uri))
                && !("to".equals(name) && !value.has("variableReceive") && w.byFrom().containsKey(normalize(uri)));
        // nothing to forget when no variable is known, and the text of a block is then not looked at
        if (!variables.isEmpty() && (SETS_VARIABLES.contains(name) || callsARoute
                || RouteGraph.SENDS.contains(name) && uri == null || mayChangeVariables(value))) {
            variables.clear();
        }
        String receive = value != null && value.isObject() ? fixedName(value.get("variableReceive")) : null;
        if (receive != null) {
            put(variables, receive, received(name, value, uri, body, w));
        } else if (value != null && value.isObject() && value.has("variableReceive")) {
            // a variable named by an expression
            variables.clear();
        } else if ("setVariable".equals(name) || "removeVariable".equals(name)) {
            JsonNode n = value != null && value.isObject() ? value.get("name") : value;
            String variable = fixedName(n);
            if (variable == null) {
                variables.clear();
            } else if ("setVariable".equals(name)) {
                put(variables, variable, setVariableBody(value, body));
            } else {
                variables.remove(variable);
            }
        }
    }

    /** Whether the steps of a block may set a variable: a step that does, or a call of a route. */
    private static boolean mayChangeVariables(JsonNode value) {
        if (value == null || !value.isContainer()) {
            return false;
        }
        String text = value.toString();
        return text.contains("\"steps\"") && MAY_SET_VARIABLES.stream().anyMatch(text::contains);
    }

    /** What a step with variableReceive puts in the variable: what it would leave in the body without it. */
    private static Body received(String name, JsonNode value, String uri, Body body, Walk w) {
        return switch (name) {
            case "pollEnrich", "poll" -> uri != null
                    ? consumerBody(uri, endpointNode(uri), w.bodyTypes(), name + ": " + normalize(uri) + " gives it")
                    : null;
            case "to", "toD", "enrich" -> uri != null
                    ? producerBody(w.bodyTypes().producerOut(uri, "enrich".equals(name) ? endpointNode(uri) : value),
                            name + ": " + normalize(uri) + " returns it")
                    : null;
            case "unmarshal" -> {
                // with the fields of the JSON files it parses, such as the customer file a pollEnrich put in the
                // variable, for the report of a field the body does not have
                Parsed parsed = unmarshalled(value, w.bodyTypes());
                String send = fixedName(value.get("variableSend"));
                Body input = send != null ? w.variables().get(send) : value.has("variableSend") ? null : body;
                ProjectFacts.JsonFields fields = parsed != null && "json".equals(parsed.format())
                        && input instanceof Text text && text.resource() != null
                                ? w.jsonFields().get(text.resource()) : null;
                yield fields != null ? new Parsed(parsed.origin(), "json", fields.list(), fields) : parsed;
            }
            case "marshal" -> marshalled(value, body);
            default -> null;
        };
    }

    /**
     * The name of the variable to keep a polled file in instead of the body: customer for the files in customers/, as
     * the pollEnrich sample of the catalog names it; polled when the directory gives no name.
     */
    private static String variableFor(String resource) {
        String dir = resource != null && resource.startsWith("dir:") ? resource.substring("dir:".length()) : "";
        String name = dir.substring(dir.lastIndexOf('/') + 1);
        if (name.length() > 3 && name.endsWith("s") && !name.endsWith("ss") && !name.endsWith("us")) {
            name = name.substring(0, name.length() - 1);
        }
        return name.matches("[A-Za-z_]\\w*") ? name : "polled";
    }

    /** Whether a pollEnrich merges the polled message with the message, so the body after it is not known. */
    private static boolean mergesTheReply(JsonNode value) {
        if (value == null || !value.isObject()) {
            return false;
        }
        for (var it = value.propertyNames().iterator(); it.hasNext();) {
            if (it.next().startsWith("aggregationStrategy")) {
                return true;
            }
        }
        return false;
    }

    /** What a setVariable sets: the body for simple ${body}, text for a constant or a simple template. */
    private static Body setVariableBody(JsonNode value, Body body) {
        JsonNode node = value.has("expression") ? value.get("expression") : value;
        String language = null;
        for (var it = node.propertyNames().iterator(); it.hasNext() && language == null;) {
            String key = it.next();
            if (!"name".equals(key) && !"id".equals(key) && !"description".equals(key) && !"disabled".equals(key)
                    && !"note".equals(key)) {
                language = key;
            }
        }
        String expression = language != null ? expressionText(node.get(language)) : null;
        if (expression == null) {
            return null;
        }
        if ("simple".equals(language) && "${body}".equals(expression.trim())) {
            return body;
        }
        ObjectNode setBody = JsonNodeFactory.instance.objectNode();
        setBody.set(language, node.get(language));
        Text text = setBodyText(setBody);
        return text != null ? new Text(text.origin().replace("setBody", "setVariable"), text.format()) : null;
    }

    /** The steps that set the body, a variable or a header with an expression. */
    private static final Set<String> SETS_A_VALUE = Set.of("setBody", "transform", "setVariable", "setHeader",
            "setProperty");

    /**
     * A step that makes text of parsed data with a conversion to String: a resultType of String on ${body} or a whole
     * variable that holds the data, or convertBodyTo String. The text is Java's text of a Map or a List,
     * {orderId=ORD-1, status=paid}, which is neither the text the data was parsed from nor JSON. In the local-model
     * benchmark (qwen4, Dec 2026) 4 of 10 runs of route-batch-file step 2 wrote the rejected line of a CSV file this
     * way, and no check said a word: the step makes text, and text is what the file endpoint needs.
     */
    private static Error javaText(String name, JsonNode value, Body body, NodePath at, Walk w) {
        Body read = null;
        String what = null;
        if ("convertBodyTo".equals(name)) {
            String type = value != null && value.isObject() && value.has("type") ? value.get("type").asString("")
                    : value != null && value.isString() ? value.asString() : "";
            if ("String".equals(type) || "java.lang.String".equals(type)) {
                read = body;
                what = "convertBodyTo " + type;
            }
        } else if (SETS_A_VALUE.contains(name) && value != null && value.isObject()) {
            JsonNode node = value.has("expression") ? value.get("expression") : value;
            JsonNode simple = node != null && node.isObject() ? node.get("simple") : null;
            String type = simple != null && simple.isObject() && simple.has("resultType")
                    ? simple.get("resultType").asString("") : null;
            String expression = type != null ? expressionText(simple) : null;
            if (expression != null && ("String".equals(type) || "java.lang.String".equals(type))) {
                expression = expression.trim();
                Matcher variable = WHOLE_VARIABLE.matcher(expression);
                read = "${body}".equals(expression) ? body : variable.matches() ? w.variables().get(variable.group(1)) : null;
                what = name + " with simple " + expression + " and resultType " + type;
            }
        }
        if (!(read instanceof Parsed parsed)) {
            return null;
        }
        String format = parsed.format();
        return Error.builder()
                .keyword("type")
                .instanceLocation(at)
                .messageKey("type")
                .format(new MessageFormat("{0}"))
                .arguments((w.routeId() != null ? "route " + w.routeId() + ": " : "") + what
                           + " makes Java's text of parsed data (a Map or a List), such as {orderId=ORD-1, status=paid},"
                           + " not " + (format != null ? format + " text" : "the text it was parsed from") + " - "
                           + parsed.origin() + ": "
                           + (format != null
                                   ? "marshal: " + format + " writes the data as " + format + " text"
                                   : "a marshal with the data format of the payload writes the data as text"))
                .build();
    }

    /** Whether a convertBodyTo converts to a Map. */
    private static boolean toMap(JsonNode value) {
        String type = value != null && value.isObject() && value.has("type") ? value.get("type").asString("")
                : value != null && value.isString() ? value.asString() : "";
        return "Map".equals(type) || "java.util.Map".equals(type) || type.endsWith("HashMap");
    }

    /** A simple expression that is a whole variable, which a setBody of it makes the body: ${variable.line}. */
    private static final Pattern WHOLE_VARIABLE = Pattern.compile("\\$\\{variables?[.:]([A-Za-z_]\\w*)}");

    /**
     * The simple expression of a setBody that is the whole body or a whole variable, as it is (${body},
     * ${variable.line}); null for any other, and for one with a resultType, which converts it.
     */
    private static String wholeRead(JsonNode value) {
        JsonNode node = value != null && value.has("expression") ? value.get("expression") : value;
        JsonNode simple = node != null && node.isObject() ? node.get("simple") : null;
        if (simple == null || simple.isObject() && simple.has("resultType")) {
            return null;
        }
        String expression = expressionText(simple);
        return expression != null ? expression.trim() : null;
    }

    /** Puts what is known about a variable, or forgets it when nothing is. */
    private static void put(Map<String, Body> variables, String name, Body body) {
        if (body != null) {
            variables.put(name, body);
        } else {
            variables.remove(name);
        }
    }

    /** The name of a variable as the route sets it, or null for none, or a name only known when the route runs. */
    private static String fixedName(JsonNode node) {
        String name = node != null && node.isValueNode() ? node.asString() : null;
        return name == null || name.isBlank() || name.contains("${") || name.contains("{{") ? null : name;
    }

    /**
     * The endpoint a step sends to or polls from: the uri of a to, toD, wireTap or poll, or the expression of an enrich
     * or a pollEnrich (a constant, or a simple template, whose component is known); null for any other step.
     */
    private static String sendUri(String name, JsonNode value) {
        if (!RouteGraph.SENDS.contains(name) && !"poll".equals(name)) {
            return null;
        }
        if (!"enrich".equals(name) && !"pollEnrich".equals(name)) {
            return endpointOf(value);
        }
        JsonNode node = value != null && value.isObject() && value.has("expression") ? value.get("expression") : value;
        if (node == null || node.isString()) {
            return node != null ? node.asString("") : null;
        }
        for (String language : new String[] { "constant", "simple" }) {
            String uri = node.isObject() ? expressionText(node.get(language)) : null;
            if (uri != null && scheme(uri) != null && !scheme(uri).contains("$")) {
                return uri.trim();
            }
        }
        return null;
    }

    /** A node of an endpoint with only its uri, as an enrich names it in an expression. */
    private static JsonNode endpointNode(String uri) {
        return JsonNodeFactory.instance.objectNode().put("uri", uri);
    }

    /** A simple template of a step: where it is, in words, and its text. */
    private record Template(String where, String text) {
    }

    /**
     * The simple templates a step evaluates for each message besides its expressions: the message of a log, and the uri
     * and the endpoint options of a to, toD or wireTap, which toD and wireTap evaluate, and a component an option of
     * such as the fileName of file.
     */
    private static List<Template> templates(String name, JsonNode value) {
        List<Template> answer = new ArrayList<>();
        if (value == null) {
            return answer;
        }
        if ("log".equals(name)) {
            JsonNode message = value.isObject() ? value.get("message") : value;
            if (message != null && message.isValueNode()) {
                answer.add(new Template("the log message", message.asString("")));
            }
        } else if (TEMPLATE_URIS.contains(name)) {
            JsonNode uri = value.isObject() ? value.get("uri") : value;
            if (uri != null && uri.isValueNode()) {
                answer.add(new Template("the uri of " + name, uri.asString("")));
            }
            JsonNode parameters = value.isObject() ? value.get("parameters") : null;
            if (parameters != null && parameters.isObject()) {
                for (var it = parameters.propertyNames().iterator(); it.hasNext();) {
                    String option = it.next();
                    if (parameters.get(option).isValueNode()) {
                        answer.add(new Template("the " + option + " of " + name, parameters.get(option).asString("")));
                    }
                }
            }
        }
        return answer;
    }

    /** A simple read of a field of the body in the templates of a step: what reads it, or null. */
    private static String templateRead(String name, JsonNode value, Set<String> readable) {
        for (Template template : templates(name, value)) {
            String found = simpleRead(template.text(), readable);
            if (found != null) {
                return template.where() + " reads a field of the body (" + found + ")";
            }
        }
        return null;
    }

    /** The simple expressions of a node, not of its nested steps. */
    private static void simpleExpressions(JsonNode node, List<String> answer) {
        if (node == null || !node.isContainer()) {
            return;
        }
        if (node.isArray()) {
            node.forEach(child -> simpleExpressions(child, answer));
            return;
        }
        for (var it = node.propertyNames().iterator(); it.hasNext();) {
            String key = it.next();
            if ("simple".equals(key)) {
                String text = expressionText(node.get(key));
                if (text != null) {
                    answer.add(text);
                }
            } else if (!"steps".equals(key)) {
                simpleExpressions(node.get(key), answer);
            }
        }
    }

    /**
     * Reports a field read on a variable that holds text or the file as read, as ${variable.customer[name]} after a
     * pollEnrich of a file with variableReceive: customer reads the GenericFile, not the customer.
     */
    private static void readsOfVariables(String name, JsonNode value, NodePath at, Walk w) {
        if (w.variables().isEmpty()) {
            return;
        }
        List<String> texts = new ArrayList<>();
        simpleExpressions(value, texts);
        templates(name, value).forEach(t -> texts.add(t.text()));
        for (String text : texts) {
            Matcher m = SIMPLE_VARIABLE.matcher(text);
            while (m.find()) {
                String variable = m.group(1);
                if (!(w.variables().get(variable) instanceof Text held)
                        || m.group(3) != null && held.readable().contains(m.group(3))) {
                    continue;
                }
                int end = text.indexOf('}', m.start());
                String read = end > 0 ? text.substring(m.start(), end + 1) : m.group();
                w.errors().add(variableError(at, w.routeId(), variable, read, held));
                return;
            }
        }
    }

    private static Error variableError(NodePath at, String routeId, String variable, String read, Text text) {
        String format = text.format() != null ? text.format() : "json";
        String unmarshal = "unmarshal: {" + format + ": {}, variableSend: " + variable + ", variableReceive: " + variable
                           + "}";
        String fix = text.format() != null
                ? "unmarshal it in place before this step, with " + unmarshal + ", to read its fields"
                : "unmarshal it in place before this step, with the data format of the payload, such as " + unmarshal
                  + ", to read its fields";
        return Error.builder()
                .keyword("type")
                .instanceLocation(at)
                .messageKey("type")
                .format(new MessageFormat("{0}"))
                .arguments((routeId != null ? "route " + routeId + ": " : "") + "simple reads a field of the variable "
                           + variable + " (" + read + ")"
                           + (text.file()
                                   ? ", but the variable holds the file as it was read (a GenericFile), not parsed data - "
                                   : ", but the variable holds text, not parsed data - ")
                           + text.origin() + ": " + fix)
                .build();
    }

    /**
     * A Groovy setBody whose result is data again: one collection method on the body and nothing after it, such as
     * body.findAll { ... }, or body.find { it.sku == ... }, which picks an element whose fields it reads. The call, or
     * null.
     */
    static String keepsData(JsonNode value) {
        JsonNode node = value != null && value.has("expression") ? value.get("expression") : value;
        String script = node != null && node.isObject() ? expressionText(node.get("groovy")) : null;
        if (script == null) {
            return null;
        }
        String s = script.trim();
        Matcher m = COLLECTION_CALL.matcher(s);
        if (!m.lookingAt()) {
            return null;
        }
        String method = m.group(1);
        int depth = 1;
        int close = m.end();
        for (; close < s.length() && depth > 0; close++) {
            char c = s.charAt(close);
            depth += c == '{' ? 1 : c == '}' ? -1 : 0;
        }
        if (depth != 0 || close != s.length()) {
            // the closure does not end the script: something is done with its result
            return null;
        }
        String closure = s.substring(m.end(), close - 1);
        Matcher p = CLOSURE_PARAMETER.matcher(closure);
        String element = p.find() ? p.group(1) : "it";
        boolean readsFields = Pattern.compile("(?<![\\w$])" + element + "\\s*(\\??\\.\\s*[A-Za-z_]|\\[)")
                .matcher(closure).find();
        return GIVES_DATA.contains(method) || (PICKS.contains(method) && readsFields)
                ? "body." + method + " { ... }" : null;
    }

    /**
     * The elements a split makes of parsed data: data, when it splits the body or a field of it (with simple, or with
     * jsonpath, which reads parsed data as well), and its steps read fields of each element before they change it, as
     * ${body[sku]} or a jsonpath $.sku does. Otherwise null: a List may hold text as well.
     */
    private static Parsed splitElement(JsonNode value, Parsed parsed, CatalogBodyTypes bodyTypes) {
        JsonNode node = value != null && value.has("expression") ? value.get("expression") : value;
        String language = node != null && node.isObject() && node.propertyNames().iterator().hasNext()
                ? node.propertyNames().iterator().next() : null;
        String expression = language != null ? expressionText(node.get(language)) : null;
        JsonNode steps = value != null ? value.get("steps") : null;
        boolean ofTheBody = expression != null
                && (("simple".equals(language) && THE_BODY.matcher(expression.trim()).matches())
                        || ("jsonpath".equals(language) && expression.trim().startsWith("$")));
        if (!ofTheBody || steps == null || !steps.isArray()) {
            return null;
        }
        for (JsonNode step : steps) {
            if (!step.isObject() || !step.propertyNames().iterator().hasNext()) {
                return null;
            }
            String name = step.propertyNames().iterator().next();
            if (readIn(step.get(name), TEXT_PROPERTIES) != null || readsAFieldWithJsonPath(step.get(name))) {
                return new Parsed(
                        parsed.origin() + ", and split " + expression.trim() + " gives its elements as data",
                        parsed.format(), false, "simple".equals(language) ? elementFields(parsed, expression) : null);
            }
            if (!bodyTypes.keepsTheBody(name, step.get(name))) {
                return null;
            }
        }
        return null;
    }

    /** Whether a node, not its nested steps, has a jsonpath expression that reads a field of the body. */
    private static boolean readsAFieldWithJsonPath(JsonNode node) {
        if (node == null) {
            return false;
        }
        if (node.isArray()) {
            for (JsonNode child : node) {
                if (readsAFieldWithJsonPath(child)) {
                    return true;
                }
            }
            return false;
        }
        if (!node.isObject()) {
            return false;
        }
        for (var it = node.propertyNames().iterator(); it.hasNext();) {
            String key = it.next();
            if ("steps".equals(key)) {
                continue;
            }
            if ("jsonpath".equals(key)) {
                String path = expressionText(node.get(key));
                if (path != null && JSONPATH_FIELD.matcher(path.trim()).find()) {
                    return true;
                }
            } else if (readsAFieldWithJsonPath(node.get(key))) {
                return true;
            }
        }
        return false;
    }

    /**
     * What a step that needs the body as text does with it, and what to write; rest when a REST binding could write it;
     * and for the call of an OpenAPI operation, the fields its request needs (null for any other step).
     */
    private record Need(String what, String fix, boolean rest, List<String> request) {

        Need(String what, String fix) {
            this(what, fix, false, null);
        }

        Need(String what, String fix, boolean rest) {
            this(what, fix, rest, null);
        }
    }

    /**
     * An OpenAPI operation a rest-openapi call names: the specification, as {@link ProjectFacts} keys it, and the id.
     */
    private record Operation(String spec, String id) {
    }

    /**
     * The name of the Kamelet of a kamelet: endpoint (aws-s3-source of kamelet:aws-s3-source?bucketNameOrArn=x, or of
     * kamelet:my/route), or of a kamelet step ({@code kamelet: my-action} or with a name option).
     */
    private static String kameletName(String uri) {
        if (uri == null || !uri.startsWith("kamelet:")) {
            return null;
        }
        String name = uri.substring("kamelet:".length());
        for (char c : new char[] { '?', '/' }) {
            int i = name.indexOf(c);
            if (i >= 0) {
                name = name.substring(0, i);
            }
        }
        return name.isBlank() || name.contains("{{") ? null : name;
    }

    private static String kameletName(JsonNode value) {
        JsonNode name = value != null && value.isObject() ? value.get("name") : value;
        return name != null && name.isString() ? kameletName("kamelet:" + name.asString()) : null;
    }

    /** The body a Kamelet gives, as the transformer of its out data type says; null when it is not known. */
    private static Body kameletBody(
            String kamelet, Map<String, ProjectFacts.KameletDataTypes> kamelets, CatalogBodyTypes bodyTypes,
            String origin) {
        ProjectFacts.KameletDataTypes types = kamelet != null ? kamelets.get(kamelet) : null;
        if (types == null || types.out() == null) {
            return null;
        }
        return producerBody(bodyTypes.transformerOut(types.out()),
                origin + " gives it as its out data type " + types.out());
    }

    /** The body after a step that runs a Kamelet: its out data type may keep the body, as the CloudEvent ones do. */
    private static Body kameletAfter(String kamelet, Body body, Walk w, String origin) {
        ProjectFacts.KameletDataTypes types = kamelet != null ? w.kamelets().get(kamelet) : null;
        CatalogBodyTypes.Answer out = types != null && types.out() != null ? w.bodyTypes().transformerOut(types.out()) : null;
        if (out != null && out.unchanged()) {
            return body;
        }
        return kameletBody(kamelet, w.kamelets(), w.bodyTypes(), origin);
    }

    private static String toTypeOf(JsonNode value) {
        return value != null && value.isObject() && value.has("toType") ? value.get("toType").asString("") : "";
    }

    /**
     * A to: that needs the body as text: a producer that the catalog says can only send or write text, bytes, a stream
     * or a file (file, ftp), an http producer that sends it with POST, or a rest-openapi call to an operation whose
     * verb sends it (the producer calls with the verb of the specification). The http method decides whether the http
     * producer sends the body, and a REST binding may write it for rest-openapi: they keep their own rule.
     */
    private static Need needsText(String name, JsonNode value, Walk w) {
        String kamelet = "kamelet".equals(name) ? kameletName(value)
                : ("to".equals(name) || "toD".equals(name)) && "kamelet".equals(scheme(endpointOf(value)))
                        ? kameletName(endpointOf(value))
                : null;
        if (kamelet != null) {
            // what the transformer of the in data type of the Kamelet takes
            ProjectFacts.KameletDataTypes types = w.kamelets().get(kamelet);
            CatalogBodyTypes.Answer in = types != null && types.in() != null ? w.bodyTypes().transformerIn(types.in()) : null;
            return in != null && in.onlyPayloadOrValue()
                    ? new Need(
                            name + ": the Kamelet " + kamelet + " needs the body as " + in.inWords() + " (its in data type "
                               + types.in() + ")",
                            "before this step")
                    : null;
        }
        if ("transformDataType".equals(name)) {
            CatalogBodyTypes.Answer in = w.bodyTypes().transformerIn(value);
            return in != null && in.onlyPayloadOrValue()
                    ? new Need(
                            "transformDataType: " + toTypeOf(value) + " needs the body as " + in.inWords(),
                            "before this step")
                    : null;
        }
        if (!SENDS_THE_BODY.contains(name) || w.bodyTypes().needsNoBody(name, value)) {
            // with variableSend the variable is sent, not the body
            return null;
        }
        String uri = sendUri(name, value);
        String scheme = scheme(uri);
        if (scheme == null) {
            return null;
        }
        if ("rest-openapi".equals(scheme)) {
            Operation operation = operationOf(uri, value);
            String verb = operation != null
                    ? w.operations().getOrDefault(operation.spec(), Map.of()).get(operation.id())
                    : null;
            if (verb != null && SENDS_A_BODY.contains(verb.toUpperCase(Locale.ROOT))) {
                List<String> fields
                        = w.requestFields().getOrDefault(operation.spec(), Map.of()).getOrDefault(operation.id(), List.of());
                return new Need(
                        name + ": rest-openapi sends the body as the request of the operation " + operation.id() + " ("
                                + verb.toUpperCase(Locale.ROOT) + " in " + operation.spec() + ")",
                        "before this step", true, fields);
            }
            return null;
        }
        JsonNode endpoint = "enrich".equals(name) ? endpointNode(uri) : value;
        CatalogBodyTypes.Answer in = w.bodyTypes().producerIn(uri, endpoint);
        if (in == null || !in.onlyPayload()) {
            return null;
        }
        if ("http".equals(scheme) || "https".equals(scheme)) {
            return w.post() && sendsTheBody(uri, endpoint)
                    ? new Need(
                            name + ": " + scheme
                               + " sends the body as the request (a message with a body is sent as a POST)",
                            "before this step, or set httpMethod: GET when the call sends no body")
                    : null;
        }
        return new Need(
                name + ": " + scheme + " needs the body as " + in.inWords(),
                "before this step" + beforeTheMarshal(name, value));
    }

    /**
     * What to read before the marshal a step that needs text gets: the fields this step reads in its uri or options (a
     * file name), or else the fields the steps after it read (a log), which are text after the marshal. Into a
     * variable, not a header: a header is sent on with the message, and becomes part of what the endpoint gets.
     */
    private static String beforeTheMarshal(String name, JsonNode value) {
        for (Template template : templates(name, value)) {
            String found = simpleRead(template.text(), TEXT_PROPERTIES);
            if (found != null) {
                Matcher field = FIELD_READ.matcher(found);
                String variable = field.find() ? field.group(1) : "field";
                return " - and " + template.where() + " reads " + found + ", which is text after the marshal: read it"
                       + " before the marshal into a variable (setVariable with name " + variable + " and simple "
                       + found + ") and use ${variable." + variable + "} here";
            }
        }
        return " (read the fields you still need, such as for a file name or a log, before the marshal, for example into"
               + " a variable with setVariable)";
    }

    /**
     * The operation a rest-openapi call names: rest-openapi:spec#operationId, rest-openapi:operationId with the default
     * specification, or the specificationUri and operationId options. Null when no operation is named.
     */
    private static Operation operationOf(String uri, JsonNode value) {
        JsonNode parameters = value != null && value.isObject() ? value.get("parameters") : null;
        String path = uri.length() > "rest-openapi".length() ? uri.substring("rest-openapi".length() + 1) : "";
        if (path.startsWith("//")) {
            path = path.substring(2);
        }
        int q = path.indexOf('?');
        if (q >= 0) {
            path = path.substring(0, q);
        }
        String spec = parameters != null && parameters.has("specificationUri")
                ? parameters.get("specificationUri").asString("") : null;
        String id = parameters != null && parameters.has("operationId") ? parameters.get("operationId").asString("") : null;
        int hash = path.indexOf('#');
        if (hash >= 0) {
            spec = spec != null ? spec : path.substring(0, hash);
            id = id != null ? id : path.substring(hash + 1);
        } else if (id == null && !path.isEmpty()) {
            id = path;
        }
        return id == null || id.isBlank() ? null : new Operation(ProjectFacts.specName(spec), id);
    }

    /**
     * Whether a REST binding cannot write a Map for the routes of the file: the project's properties are known to set
     * none, and neither a restConfiguration nor a rest of the file sets one that writes data. Not known is not unbound.
     */
    private static boolean restUnbound(JsonNode target, ProjectFacts facts) {
        if (facts == null || facts.restBindingMode() == null
                || BINDS.contains(facts.restBindingMode().toLowerCase(Locale.ROOT))) {
            return false;
        }
        for (JsonNode entry : target) {
            JsonNode configuration = entry.isObject() ? entry.get("restConfiguration") : null;
            if (configuration != null && binds(configuration)) {
                return false;
            }
        }
        return true;
    }

    /** Whether a node of the REST DSL sets a binding mode that writes data. */
    private static boolean binds(JsonNode node) {
        JsonNode mode = node != null && node.isObject() ? node.get("bindingMode") : null;
        return mode != null && BINDS.contains(mode.asString("").toLowerCase(Locale.ROOT));
    }

    /**
     * The endpoints whose route answers a REST call with the body it ends with: the routes of the REST verbs, and the
     * {@code direct:<operationId>} routes of the operations of a specification the REST DSL binds to (contract first).
     * Only for a rest, verb or openApi that sets no binding mode that writes data.
     */
    private static Set<String> restReplies(JsonNode target, ProjectFacts facts) {
        Set<String> answer = new HashSet<>();
        for (JsonNode entry : target) {
            JsonNode rest = entry.isObject() ? entry.get("rest") : null;
            if (rest == null || !rest.isObject() || binds(rest)) {
                continue;
            }
            for (var it = rest.propertyNames().iterator(); it.hasNext();) {
                String key = it.next();
                JsonNode value = rest.get(key);
                if ("openApi".equals(key) && value.isObject() && value.has("specification") && !binds(value)) {
                    Map<String, String> operations
                            = facts.operations().get(ProjectFacts.specName(value.get("specification").asString("")));
                    if (operations != null) {
                        operations.keySet().forEach(id -> answer.add("direct:" + id));
                    }
                } else if (REST_VERBS.contains(key)) {
                    for (JsonNode operation : value.isArray() ? value : List.of(value)) {
                        String uri = binds(operation) ? null : endpointOf(operation.get("to"));
                        if (uri != null) {
                            answer.add(normalize(uri));
                        }
                    }
                }
            }
        }
        return answer;
    }

    /**
     * Whether an http producer sends the body: it picks POST for a body, unless the httpMethod option says otherwise,
     * or a query string (in the uri, or a parameter that is not an option of the producer) makes it a GET.
     */
    private static boolean sendsTheBody(String uri, JsonNode value) {
        if (uri.indexOf('?') >= 0) {
            return false;
        }
        JsonNode parameters = value != null && value.isObject() ? value.get("parameters") : null;
        if (parameters == null || !parameters.isObject()) {
            return true;
        }
        for (var it = parameters.propertyNames().iterator(); it.hasNext();) {
            if (!HTTP_OPTIONS.contains(it.next())) {
                return false;
            }
        }
        JsonNode method = parameters.get("httpMethod");
        return method == null || SENDS_A_BODY.contains(method.asString("").toUpperCase(Locale.ROOT));
    }

    /** The text of an expression, short form or with expression: inside. */
    private static String expressionText(JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.isValueNode()) {
            return node.asString("");
        }
        JsonNode expression = node.get("expression");
        return expression != null && expression.isValueNode() ? expression.asString() : null;
    }

    /**
     * A simple expression in this node, not in nested steps, that reads a field of a List as if it were one element
     * (${body.orderId}, ${body[orderId]}); what it reads, or null. Groovy is left alone: body.orderId of a List is the
     * List of the orderIds of its elements there.
     */
    private static String listRead(JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.isArray()) {
            for (JsonNode child : node) {
                String found = listRead(child);
                if (found != null) {
                    return found;
                }
            }
            return null;
        }
        if (!node.isObject()) {
            return null;
        }
        for (var it = node.propertyNames().iterator(); it.hasNext();) {
            String key = it.next();
            if ("steps".equals(key)) {
                continue;
            }
            String found = listEntry(key, node.get(key));
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** One entry of a node: a simple expression that reads a field of a List, or anything nested that does. */
    private static String listEntry(String key, JsonNode child) {
        if ("simple".equals(key)) {
            String found = simpleRead(expressionText(child), LIST_PROPERTIES);
            return found != null ? "simple reads a field of the body (" + found + ")" : null;
        }
        return "groovy".equals(key) ? null : listRead(child);
    }

    /**
     * A field read on a List, with the jsonpath step that picks one element, as YAML lines: given in words, it was
     * copied with a stray : (r24) and with the words "resultType java.util.Map" inside the text of the path (r25,
     * rest-code-first step 1). The value to match is the header of the path parameter of the REST operation that
     * reaches the route, when one has the name of the field (id for orderId): the field's name as a header was copied
     * too, with a setHeader added for it.
     */
    private static Error listError(NodePath at, Walk w, String read, Parsed parsed) {
        Matcher m = FIELD_READ.matcher(read);
        String field = m.find() ? m.group(1) : "id";
        String lower = field.toLowerCase(Locale.ROOT);
        List<String> named = w.pathParameters().stream()
                .filter(p -> lower.endsWith(p.toLowerCase(Locale.ROOT)) || p.toLowerCase(Locale.ROOT).endsWith(lower))
                .toList();
        if ("csv".equals(parsed.format())) {
            return Error.builder()
                    .keyword("type")
                    .instanceLocation(at)
                    .messageKey("type")
                    .format(new MessageFormat("{0}"))
                    .arguments((w.routeId() != null ? "route " + w.routeId() + ": " : "") + read
                               + ", but the body here is a List of rows, not one row, and a List has no field " + field
                               + " - " + parsed.origin() + ". ${body[0][" + field + "]} reads the first row; for a"
                               + " line that a split made, set the body to its row after the unmarshal (setBody with"
                               + " simple ${body[0]}), and read ${body[" + field + "]} after that")
                    .build();
        }
        String header = named.contains(field) || named.size() != 1 ? field : named.get(0);
        String value = named.contains(header)
                ? "is the path parameter " + header
                : "has a given value, such as the header " + header;
        return Error.builder()
                .keyword("type")
                .instanceLocation(at)
                .messageKey("type")
                .format(new MessageFormat("{0}"))
                .arguments((w.routeId() != null ? "route " + w.routeId() + ": " : "") + read
                           + ", but the body here is a List, not one element, and a List has no field " + field
                           + " - " + parsed.origin() + ". ${body[0]." + field + "} reads the first element, or split"
                           + " the List. To pick the element whose " + field + " " + value + ", set the body with"
                           + " jsonpath before this step; the body is then that element, or null when none or several"
                           + " match:\n- setBody:\n    expression:\n      jsonpath:\n        expression: \"$[?(@." + field
                           + " == '${header." + header + "}')]\"\n        resultType: java.util.Map")
                .build();
    }

    /** A Groovy or simple expression in this node, not in nested steps, that reads fields; what it reads, or null. */
    private static String readIn(JsonNode node, Set<String> readable) {
        if (node == null) {
            return null;
        }
        if (node.isArray()) {
            for (JsonNode child : node) {
                String found = readIn(child, readable);
                if (found != null) {
                    return found;
                }
            }
            return null;
        }
        if (!node.isObject()) {
            return null;
        }
        for (var it = node.propertyNames().iterator(); it.hasNext();) {
            String key = it.next();
            if ("steps".equals(key)) {
                continue;
            }
            String found = readEntry(key, node.get(key), readable);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** One entry of a node: a Groovy or simple expression that reads fields, or anything nested that does. */
    private static String readEntry(String key, JsonNode child, Set<String> readable) {
        if ("groovy".equals(key)) {
            String found = groovyRead(expressionText(child), readable);
            return found != null ? "groovy reads fields of the body (" + found + ")" : null;
        } else if ("simple".equals(key)) {
            String found = simpleRead(expressionText(child), readable);
            return found != null ? "simple reads a field of the body (" + found + ")" : null;
        }
        return readIn(child, readable);
    }

    static String groovyRead(String script, Set<String> readable) {
        if (script == null) {
            return null;
        }
        Matcher m = GROOVY_PROPERTY.matcher(script);
        while (m.find()) {
            String name = m.group(1);
            String next = m.group(2);
            if ("{".equals(next) && ITERATES.contains(name)
                    || "(".equals(next) && MAP_METHODS.contains(name)
                    || next == null && !readable.contains(name)) {
                return m.group().trim() + ("{".equals(next) ? " ... }" : "");
            }
        }
        m = GROOVY_KEY.matcher(script);
        if (m.find()) {
            int end = script.indexOf(']', m.start());
            return end > 0 ? script.substring(m.start(), end + 1) : m.group();
        }
        return null;
    }

    static String simpleRead(String template, Set<String> readable) {
        if (template == null) {
            return null;
        }
        Matcher m = SIMPLE_PROPERTY.matcher(template);
        while (m.find()) {
            if (!readable.contains(m.group(1))) {
                return m.group() + "}";
            }
        }
        m = SIMPLE_KEY.matcher(template);
        if (m.find()) {
            int end = template.indexOf('}', m.start());
            return end > 0 ? template.substring(m.start(), end + 1) : m.group();
        }
        return null;
    }

    /**
     * The data format a name points at: a data format such as json, a file name or resource (by its extension, the way
     * {@link MimeTypeHelper} maps it to a content type), or the first character of the text.
     */
    static String formatOf(String hint) {
        if (hint == null) {
            return null;
        }
        String t = hint.trim();
        String format = formatOfMimeType(t);
        if (format == null && t.indexOf('.') >= 0 && t.indexOf(' ') < 0) {
            format = formatOfMimeType(MimeTypeHelper.probeMimeType(t));
        }
        if (format == null) {
            if (t.startsWith("{") || t.startsWith("[")) {
                format = "json";
            } else if (t.startsWith("<")) {
                format = "jacksonXml";
            }
        }
        return format;
    }

    /** The data format of a content type, or of a data format name: json, csv, yaml or jacksonXml. */
    private static String formatOfMimeType(String type) {
        if (type == null) {
            return null;
        }
        String s = type.toLowerCase(Locale.ROOT);
        if (s.equals("json") || s.endsWith("/json") || s.endsWith("+json")) {
            return "json";
        } else if (s.equals("csv") || s.endsWith("/csv") || s.endsWith("/tab-separated-values")) {
            return "csv";
        } else if (s.equals("yaml") || s.endsWith("/yaml") || s.endsWith("/x-yaml")) {
            return "yaml";
        } else if (s.equals("jacksonxml") || s.endsWith("/xml") || s.endsWith("+xml")) {
            return "jacksonXml";
        } else if (s.equals("ical") || s.endsWith("/calendar")) {
            return "ical";
        }
        return null;
    }

    /**
     * A field read on text, with the fix: parse it; after a pollEnrich that replaced data, keep that data as the body
     * when the field is one of its own, or offer both when the fields do not tell.
     *
     * @param polled the fields of the JSON files a pollEnrich polled, or null
     * @param fields the fields the step reads on the body
     */
    private static Error error(
            NodePath at, String routeId, String read, Text text, ProjectFacts.JsonFields polled, List<String> fields) {
        Matcher m = FIELD_READ.matcher(read);
        Meant meant = text.replaced() != null && text.emptied() == null && m.find()
                ? meant(m.group(1), text.replaced(), polled) : Meant.POLLED;
        if (meant == Meant.POLLED) {
            return error(at, routeId, read, text);
        }
        String field = m.group(1);
        Replaced replaced = text.replaced();
        ProjectFacts.JsonFields had = replaced.data().fields();
        String variable = replaced.variable();
        String what = text.file() ? "the file" : "what it polls";
        String format = text.format() != null ? text.format() : "json";
        String keep = "add variableReceive: " + variable + " to the " + replaced.step() + ", so " + what
                      + " goes into the variable " + variable + ", then parse it in place with unmarshal: {" + format
                      + ": {}, variableSend: " + variable + ", variableReceive: " + variable + "} after the "
                      + replaced.step() + ", and read its fields as ${variable." + variable + "["
                      + polledField(fields, replaced, polled) + "]}";
        String fix = meant == Meant.REPLACED
                ? "the " + replaced.step() + " replaced the body, and " + field + " is a field of the body before it"
                  + (had != null ? " (" + had.where() + ")" : "") + ". To keep that body, " + keep
                : "to read " + what + ", add unmarshal: " + format + " before this step; if " + field
                  + " is a field of the body before the " + replaced.step() + ", keep that body instead: " + keep;
        return Error.builder()
                .keyword("type")
                .instanceLocation(at)
                .messageKey("type")
                .format(new MessageFormat("{0}"))
                .arguments((routeId != null ? "route " + routeId + ": " : "") + read
                           + unparsed(text)
                           + text.origin() + ": " + fix)
                .build();
    }

    /** The body in a report of a field read on it: the file as it was read, bytes or text, none of them parsed. */
    private static String unparsed(Text text) {
        if (text.file()) {
            return ", but the body here is the file as it was read (a GenericFile), not parsed data - ";
        }
        return text.bytes()
                ? ", but the body here is still bytes (a byte[]), not parsed data - "
                : ", but the body here is still text, not parsed data - ";
    }

    private static Error error(NodePath at, String routeId, String read, Text text) {
        if (text.emptied() != null) {
            return Error.builder()
                    .keyword("type")
                    .instanceLocation(at)
                    .messageKey("type")
                    .format(new MessageFormat("{0}"))
                    .arguments((routeId != null ? "route " + routeId + ": " : "") + read + ", but the body here is "
                               + (text.emptied() == Emptied.TO_NULL ? "null" : "empty text") + " - " + text.origin()
                               + ": empty the body later, right before the step that needs no body (such as an http"
                               + " GET, and inside the split when the call is made for each element), so the fields"
                               + " are read before that")
                    .build();
        }
        String format = text.format();
        String fix;
        if (text.marshalled()) {
            // the marshal is wanted, for a step after it that needs text: the field is read too late
            fix = "read the field before the marshal, for example into a variable with setVariable, or keep the data in"
                  + " the body and marshal into a variable (marshal with variableReceive, and send that variable with"
                  + " variableSend)";
        } else if (text.origin().endsWith(UNKNOWN_MARSHAL)) {
            // r23 enrich s3: told "unmarshal is the step", a model added an unmarshal of the Map the wire tap sent
            fix = "read the field before the marshal, for example into a variable with setVariable"
                  + (format != null
                          ? "; only when the body before the marshal was text that you meant to parse, unmarshal: "
                            + format + " is the step, not marshal"
                          : "");
        } else if (format == null) {
            fix = "unmarshal it first with the data format of the payload (json, jacksonXml, csv, ...) to read its fields";
        } else if (text.origin().startsWith("marshal")) {
            fix = "to read its fields, unmarshal: " + format + " is the step, not marshal";
        } else {
            fix = "add unmarshal: " + format + " before this step to read its fields";
        }
        return Error.builder()
                .keyword("type")
                .instanceLocation(at)
                .messageKey("type")
                .format(new MessageFormat("{0}"))
                .arguments((routeId != null ? "route " + routeId + ": " : "") + read
                           + unparsed(text)
                           + text.origin() + ": " + fix)
                .build();
    }

    /** The key of the JSON data in the directory a file consumer reads, or null for any other consumer. */
    private static String directoryKey(String uri, JsonNode from) {
        if (!"file".equals(scheme(uri))) {
            return null;
        }
        String path = uri.indexOf(':') > 0 ? normalize(uri).substring(uri.indexOf(':') + 1) : null;
        if ((path == null || path.isBlank()) && from != null && from.isObject() && from.get("parameters") != null
                && from.get("parameters").get("directoryName") != null) {
            path = from.get("parameters").get("directoryName").asString("");
        }
        return path != null && !path.isBlank() ? ProjectFacts.directoryKey(path) : null;
    }

    /** Remembers the body a step sends to a direct: or seda: endpoint, for the route of the file that consumes it. */
    private static void recordSend(String name, JsonNode value, Body body, Walk w) {
        if (!SENDS_THE_BODY.contains(name)) {
            return;
        }
        String uri = sendUri(name, value);
        if (uri != null && INTERNAL.contains(scheme(uri)) && !uri.contains("${")) {
            w.sent().computeIfAbsent(normalize(uri), k -> new ArrayList<>()).add(body);
        }
    }

    /** ${body.lines}, ${body[lines]} or ${body['lines']}: one field of the body, and nothing else. */
    private static final Pattern ONE_FIELD
            = Pattern.compile("\\$\\{body(?:\\??\\.([A-Za-z_]\\w*)|\\[\\s*['\"]?([A-Za-z_]\\w*)['\"]?\\s*])}");

    /** The names a field read may be that are not fields of the data: what a Map or a List has itself. */
    private static final Set<String> COLLECTION_PROPERTIES = Set.of("size", "empty", "class", "length", "isEmpty",
            "keySet", "values", "entrySet");

    /**
     * The first read of a field of the body that the JSON data does not have, in the simple expressions and templates
     * of a step (not of its nested steps), as written; null when the data has every field read.
     */
    private static String unknownField(String name, JsonNode value, ProjectFacts.JsonFields fields) {
        List<String> texts = new ArrayList<>();
        if ("simple".equals(name)) {
            texts.add(expressionText(value));
        } else {
            simpleExpressions(value, texts);
            templates(name, value).forEach(t -> texts.add(t.text()));
        }
        for (String text : texts) {
            Matcher m = text != null ? FIELD_READ.matcher(text) : null;
            while (m != null && m.find()) {
                String field = m.group(1);
                boolean call = m.end() < text.length() && text.charAt(m.end()) == '(';
                if (!call && !COLLECTION_PROPERTIES.contains(field) && !fields.fields().contains(field)) {
                    int end = text.indexOf('}', m.start());
                    return end > 0 ? text.substring(m.start(), end + 1) : m.group();
                }
            }
        }
        return null;
    }

    /**
     * The fields a step reads on the body in its simple expressions and templates (not of its nested steps), in order.
     */
    private static List<String> fieldsRead(String name, JsonNode value) {
        List<String> texts = new ArrayList<>();
        if ("simple".equals(name)) {
            texts.add(expressionText(value));
        } else {
            simpleExpressions(value, texts);
            templates(name, value).forEach(t -> texts.add(t.text()));
        }
        List<String> answer = new ArrayList<>();
        for (String text : texts) {
            Matcher m = text != null ? FIELD_READ.matcher(text) : null;
            while (m != null && m.find()) {
                boolean call = m.end() < text.length() && text.charAt(m.end()) == '(';
                if (!call && !COLLECTION_PROPERTIES.contains(m.group(1)) && !answer.contains(m.group(1))) {
                    answer.add(m.group(1));
                }
            }
        }
        return answer;
    }

    /** Whose field a read after a pollEnrich means: of the data it replaced, of what it polled, or either. */
    private enum Meant {
        REPLACED,
        POLLED,
        EITHER
    }

    /**
     * Whose field it is, as the fields of the replaced data and of the polled files say: a field only the replaced data
     * has is its own, and so is one the polled files do not have when the replaced data's are not known; one the
     * replaced data does not have, or only the polled files have, is theirs.
     */
    private static Meant meant(String field, Replaced replaced, ProjectFacts.JsonFields polled) {
        Boolean ofReplaced = replaced.data().fields() != null ? replaced.data().fields().fields().contains(field) : null;
        Boolean ofPolled = polled != null ? polled.fields().contains(field) : null;
        if (Boolean.FALSE.equals(ofReplaced) || Boolean.TRUE.equals(ofPolled) && !Boolean.TRUE.equals(ofReplaced)) {
            return Meant.POLLED;
        }
        if (Boolean.TRUE.equals(ofReplaced) && !Boolean.TRUE.equals(ofPolled)
                || ofReplaced == null && Boolean.FALSE.equals(ofPolled)) {
            return Meant.REPLACED;
        }
        return Meant.EITHER;
    }

    /** The fields of the JSON files a pollEnrich polled, when the text is what it polled and the files are known. */
    private static ProjectFacts.JsonFields polled(Text text, Walk w) {
        return text.replaced() != null && text.resource() != null ? w.jsonFields().get(text.resource()) : null;
    }

    /**
     * The first read of a step of a field of the data a pollEnrich replaced, as a report says it (the log message reads
     * a field of the body (${body[orderId]})); null when the step reads none. Not what the polled text has itself, such
     * as ${body.fileName} of a file.
     */
    private static String replacedRead(String name, JsonNode value, Text text, ProjectFacts.JsonFields polled) {
        List<Template> texts = new ArrayList<>();
        if ("simple".equals(name)) {
            texts.add(new Template("simple", expressionText(value)));
        } else {
            List<String> expressions = new ArrayList<>();
            simpleExpressions(value, expressions);
            expressions.forEach(e -> texts.add(new Template("simple", e)));
            texts.addAll(templates(name, value));
        }
        for (Template t : texts) {
            Matcher m = t.text() != null ? FIELD_READ.matcher(t.text()) : null;
            while (m != null && m.find()) {
                boolean call = m.end() < t.text().length() && t.text().charAt(m.end()) == '(';
                int end = t.text().indexOf('}', m.start());
                String read = end > 0 ? t.text().substring(m.start(), end + 1) : m.group();
                if (!call && !COLLECTION_PROPERTIES.contains(m.group(1)) && simpleRead(read, text.readable()) != null
                        && meant(m.group(1), text.replaced(), polled) == Meant.REPLACED) {
                    return t.where() + " reads a field of the body (" + read + ")";
                }
            }
        }
        return null;
    }

    /**
     * A field of the polled files to show in ${variable.customer[name]}: one the step reads that the replaced data does
     * not have, else the first of the polled files, else name.
     */
    private static String polledField(List<String> fields, Replaced replaced, ProjectFacts.JsonFields polled) {
        for (String field : fields) {
            if (meant(field, replaced, polled) == Meant.POLLED) {
                return field;
            }
        }
        return polled != null && !polled.fields().isEmpty() ? new TreeSet<>(polled.fields()).first() : "name";
    }

    /**
     * The fields of the elements a simple split of a field of the data gives: ${body[lines]} of an order gives its
     * lines; ${body} of a list its elements. Null when not known.
     */
    private static ProjectFacts.JsonFields elementFields(Parsed parsed, String expression) {
        ProjectFacts.JsonFields fields = parsed.fields();
        String e = expression.trim();
        if (fields == null || !THE_BODY.matcher(e).matches()) {
            return null;
        }
        if ("${body}".equals(e)) {
            return fields.list()
                    ? new ProjectFacts.JsonFields(
                            "one element of " + fields.where(), fields.fields(), fields.elementFields(), false, null)
                    : null;
        }
        Matcher m = ONE_FIELD.matcher(e);
        String field = !fields.list() && m.matches() ? m.group(1) != null ? m.group(1) : m.group(2) : null;
        Set<String> element = field != null ? fields.elementFields().get(field) : null;
        return element != null
                ? new ProjectFacts.JsonFields(
                        "one of the " + field + " of " + fields.where(), element, Map.of(), false, fields.fields())
                : null;
    }

    /**
     * A field the JSON data does not have, with what to read instead: the field before the split, the body a pollEnrich
     * replaced, a variable that has the field, or one of the fields the data has.
     *
     * @param fields the fields the step reads on the body
     */
    private static Error fieldError(NodePath at, Walk w, String read, Parsed parsed, List<String> fields) {
        ProjectFacts.JsonFields data = parsed.fields();
        Matcher m = FIELD_READ.matcher(read);
        String field = m.find() ? m.group(1) : read;
        Replaced replaced = parsed.replaced() != null && meant(field, parsed.replaced(), data) == Meant.REPLACED
                ? parsed.replaced() : null;
        String variable = data.outer().contains(field) || replaced != null ? null : variableWith(field, w);
        String advice;
        if (data.outer().contains(field)) {
            advice = field + " is a field of the data that was split, not of its element: read it before the split,"
                     + " into a variable (setVariable), and write ${variable." + field + "} in the split";
        } else if (replaced != null) {
            // r25 enrich step 2: the customer file parsed in the body, and ${body[orderId]} of the order read after it
            ProjectFacts.JsonFields had = replaced.data().fields();
            String v = replaced.variable();
            advice = "the " + replaced.step() + " replaced the body, and " + field + " is a field of the body before it"
                     + (had != null ? " (" + had.where() + ")" : "") + ". To keep that body, add variableReceive: " + v
                     + " to the " + replaced.step() + ", and write the unmarshal after it as unmarshal: {"
                     + parsed.format() + ": {}, variableSend: " + v + ", variableReceive: " + v
                     + "}, which parses the variable in place; then read its fields as ${variable." + v + "["
                     + polledField(fields, replaced, data) + "]}";
        } else if (variable != null) {
            // r25 enrich step 2: ${body[name]} of the customer, which a pollEnrich put in a variable
            String instead = "${variable." + variable + "[" + field + "]}";
            advice = w.variables().get(variable) instanceof Text text
                    ? field + " is a field of the file in the variable " + variable + " (" + text.origin() + "), not of"
                      + " the body: parse the variable in place with unmarshal: {json: {}, variableSend: " + variable
                      + ", variableReceive: " + variable + "} before this step, and read " + instead
                    : field + " is a field of the variable " + variable + ", not of the body: read " + instead;
        } else {
            String list = data.elementFields().keySet().stream().sorted().findFirst().orElse(null);
            advice = "read one of those"
                     + (list != null ? " (the number of " + list + " is ${body[" + list + "].size()})" : "");
        }
        return Error.builder()
                .keyword("type")
                .instanceLocation(at)
                .messageKey("type")
                .format(new MessageFormat("{0}"))
                .arguments((w.routeId() != null ? "route " + w.routeId() + ": " : "") + "simple reads " + read + NO_FIELD
                           + field + " (the fields of " + data.where() + ": "
                           + String.join(", ", new TreeSet<>(data.fields())) + "): " + advice)
                .build();
    }

    /**
     * The variable whose data has the field, as the JSON files say: one that holds parsed data with that field, or the
     * file as read from a directory of such files (a pollEnrich with variableReceive). Null when none, or more than
     * one.
     */
    private static String variableWith(String field, Walk w) {
        String answer = null;
        for (Map.Entry<String, Body> e : new TreeMap<>(w.variables()).entrySet()) {
            ProjectFacts.JsonFields fields = e.getValue() instanceof Parsed p && !p.list() ? p.fields()
                    : e.getValue() instanceof Text t && t.file() && t.resource() != null ? w.jsonFields().get(t.resource())
                    : null;
            if (fields != null && !fields.list() && fields.fields().contains(field)) {
                if (answer != null) {
                    return null;
                }
                answer = e.getKey();
            }
        }
        return answer;
    }

    /**
     * An http call that sends empty text as a POST: the http producer sends a POST for any body that is not null, and
     * empty text is a body (HttpMethodHelper). r24 connect-http-client: a setBody with constant "" before a GET of the
     * stock service gave 87 times 405 Method Not Allowed. Null when the step is no such call.
     */
    private static String postOfEmptyText(String name, JsonNode value, Walk w) {
        if (!w.post() || !SENDS_THE_BODY.contains(name) || w.bodyTypes().needsNoBody(name, value)) {
            return null;
        }
        String uri = sendUri(name, value);
        String scheme = scheme(uri);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            return null;
        }
        return sendsTheBody(uri, "enrich".equals(name) ? endpointNode(uri) : value)
                ? name + ": " + scheme + " sends the body as the request, and empty text is still a body, so the call"
                  + " is a POST"
                : null;
    }

    private static Error emptyPostError(NodePath at, String routeId, String post, Text text) {
        return Error.builder()
                .keyword("type")
                .instanceLocation(at)
                .messageKey("type")
                .format(new MessageFormat("{0}"))
                .arguments((routeId != null ? "route " + routeId + ": " : "") + post + " - " + text.origin()
                           + ": set the body to null for a call with no body (setBody with simple: ${null}), or set"
                           + " httpMethod: GET")
                .build();
    }

    /** The REST binding writes json and xml: offer it where it applies. */
    private static String restBinding(Need need, Parsed parsed) {
        if (!need.rest()) {
            return "";
        }
        return "json".equals(parsed.format()) ? ", or let the REST binding write it (bindingMode: json)"
                : "jacksonXml".equals(parsed.format())
                        ? ", or let the REST binding write it (bindingMode: xml, which needs"
                          + " camel-jaxb and a class with JAXB annotations, or xmlDataFormat:"
                          + " jacksonXml)"
                : "";
    }

    private static Error error(NodePath at, String routeId, Need need, Parsed parsed) {
        return error(at, routeId, need, parsed, null, null);
    }

    /**
     * As {@link #error(NodePath, String, Need, Parsed)}, with the variable a marshal of the data wrote its text into,
     * and the step, which can send that variable instead of the body.
     */
    private static Error error(NodePath at, String routeId, Need need, Parsed parsed, String variable, String step) {
        // a marshal with variableReceive: told to add marshal: json before the step, a local model sent the same
        // lines 11 times (r28 of the local-model benchmark, route-enrich-and-dedupe step 3)
        String fix = variable != null
                ? "the marshal wrote the text into the variable " + variable + " (variableReceive: " + variable
                  + "), and the body is still the data: send that variable with variableSend: " + variable
                  + " on this " + step + ", or leave out variableReceive so that the marshal writes the body"
                : fix(need, parsed);
        return Error.builder()
                .keyword("type")
                .instanceLocation(at)
                .messageKey("type")
                .format(new MessageFormat("{0}"))
                .arguments((routeId != null ? "route " + routeId + ": " : "") + need.what()
                           + ", but the body here is parsed data (a Map or a List), not text - " + parsed.origin()
                           + ": " + fix)
                .build();
    }

    /**
     * The one variable that holds the text a marshal wrote of data in the format of the body, which a marshal with
     * variableReceive leaves as it was; null when there is none, or several.
     */
    private static String marshalledInto(Parsed parsed, Walk w) {
        String answer = null;
        for (Map.Entry<String, Body> e : w.variables().entrySet()) {
            if (e.getValue() instanceof Text text && text.marshalled()
                    && (parsed.format() == null || parsed.format().equals(text.format()))) {
                if (answer != null) {
                    return null;
                }
                answer = e.getKey();
            }
        }
        return answer;
    }

    /**
     * What to write for parsed data where text is needed. The request of an operation is rarely the data as it is, such
     * as one line of an order that the request needs the id of the order for: told to marshal, a model sends the data
     * as it is. So the JSON text of the request comes first, with the fields the request needs.
     */
    private static String fix(Need need, Parsed parsed) {
        // data a running integration saw has no data format the walk knows of
        String marshal = parsed.format() != null
                ? "add marshal: " + parsed.format() + " " + need.fix()
                : "add marshal with the data format to write (such as marshal: json) " + need.fix();
        if (need.request() == null || !"json".equals(parsed.format())) {
            return marshal + restBinding(need, parsed);
        }
        List<String> fields = need.request();
        String example = fields.isEmpty()
                ? "{\"name\": \"${body[name]}\"}"
                : "{" + String.join(", ", fields.stream().map(f -> "\"" + f + "\": ...").toList()) + "}";
        return "set the body to the JSON text of the request " + need.fix()
               + (fields.isEmpty() ? "" : " (it needs " + String.join(", ", fields) + ")")
               + ", such as with setBody and simple: '" + example + "', or " + marshal
               + " when the data has the fields of the request" + restBinding(need, parsed);
    }
}
