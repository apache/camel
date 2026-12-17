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
package org.apache.camel.dsl.jbang.assist;

import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.catalog.EndpointValidationResult;
import org.apache.camel.catalog.LanguageValidationResult;
import org.apache.camel.catalog.RuntimeProvider;
import org.apache.camel.tooling.model.EipModel;
import org.apache.camel.util.Pair;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.URISupport;

import static org.apache.camel.dsl.jbang.assist.YamlLines.countLeadingSpaces;
import static org.apache.camel.dsl.jbang.assist.YamlLines.extractEipFromLine;
import static org.apache.camel.dsl.jbang.assist.YamlLines.findParentEip;
import static org.apache.camel.dsl.jbang.assist.YamlLines.stripComment;
import static org.apache.camel.dsl.jbang.assist.YamlLines.unquote;

/**
 * The endpoint URI checks of {@link SourceValidator}: every uri against the catalog, invented options with the option
 * meant, a regular expression that does not compile, a producer-only component as consumer, several endpoints in one
 * to:.
 */
public final class EndpointChecks {

    private EndpointChecks() {
    }

    static final Set<String> CONSUMER_EIPS
            = Set.of("from", "pollEnrich", "poll-enrich", "poll", "interceptFrom", "intercept-from");

    static final Set<String> PRODUCER_EIPS
            = Set.of("to", "toD", "to-d", "wireTap", "wire-tap", "enrich",
                    "interceptSendToEndpoint", "intercept-send-to-endpoint");

    /**
     * Why a value cannot be put in RAW, for a value that has both )& and }&, or )& and a { at the start.
     */
    private static final String NO_RAW_FORM = "No RAW form can keep this value whole: RAW(...) ends at a ) followed by"
                                              + " &, and RAW{...} ends at a } followed by & (and RAW{{ is the start of a"
                                              + " property placeholder).";

    public static List<String> validateYamlEndpoints(String content, CamelCatalog catalog) {
        List<String> errors = new ArrayList<>();
        forEachYamlEndpoint(content, catalog, errors,
                (fullUri, rawLine, lineIdx, optionLineMap, eipName, consumerOnly, producerOnly, dynamicUri) -> checkUri(
                        errors, catalog, fullUri, rawLine, lineIdx, optionLineMap, eipName, consumerOnly, producerOnly,
                        false, dynamicUri));
        return errors;
    }

    /** An endpoint of a YAML route, with the options of its parameters: block added to its uri. */
    @FunctionalInterface
    interface YamlEndpointVisitor {

        /**
         * @param fullUri       the uri with all its options
         * @param rawLine       the source line of the uri
         * @param lineIdx       the index of the line of the uri
         * @param optionLineMap the index of the line of each option under parameters:
         * @param eipName       the EIP of the uri: from, to, toD...
         * @param dynamicUri    whether the EIP evaluates the uri as Simple for each message (a toD, or a wireTap
         *                      without dynamicUri: false)
         */
        void visit(
                String fullUri, String rawLine, int lineIdx, Map<String, Integer> optionLineMap, String eipName,
                boolean consumerOnly, boolean producerOnly, boolean dynamicUri);
    }

    /**
     * Walks the endpoints of a YAML route. The mistakes of the way an endpoint is written (several endpoints in one
     * to:, a producer-only component in a from:, options in the uri and under parameters:) go to the errors; an
     * endpoint with the first two is not visited.
     */
    static void forEachYamlEndpoint(
            String content, CamelCatalog catalog, List<String> errors, YamlEndpointVisitor visitor) {
        String[] lines = content.split("\n", -1);

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.isBlank()) {
                continue;
            }
            String trimmed = line.trim();
            if (trimmed.startsWith("#")) {
                continue;
            }

            // the uri as YAML reads it: a uri in quotes is unquoted, in single quotes too (CAMEL-28477); a placeholder
            // ({{my.uri}}) is not a uri
            String uri = YamlLines.endpointUri(line);
            if (uri == null) {
                continue;
            }
            // the endpoints of a list are in its first word: a uri in quotes is read whole, and the statement of a sql
            // endpoint can have a,b: in it (select a,b::int from t)
            String word = firstWord(uri);
            Matcher several = SEVERAL_ENDPOINTS_PATTERN.matcher(word);
            if (several.find()) {
                // to: direct:a,direct:b : one endpoint per to:, several go through multicast or recipientList; a
                // password in the uri is not repeated
                word = URISupport.sanitizeUri(word);
                errors.add(linePrefix(i) + "a to: takes one endpoint; \"" + word + "\" names several: send to each with"
                           + " multicast: {to: [...]} (all of them) or recipientList: {expression: {constant: {expression: \""
                           + word + "\"}}}"
                           + " (a list evaluated at runtime), or write one - to: step per endpoint");
                continue;
            }
            // scheme-only URI (e.g., "uri: timer") needs a colon for catalog parsing
            if (!uri.contains(":")) {
                uri = uri + ":";
            }

            String eipName = extractEipFromLine(trimmed);
            {
                // from: mock:result, from: log:x : a producer-only component cannot be consumed from
                String scheme0 = uri.substring(0, uri.indexOf(':'));
                boolean isFrom = "from".equals(eipName)
                        || "uri".equals(eipName) && "from".equals(findParentEip(lines, i, countLeadingSpaces(line)));
                if (isFrom) {
                    try {
                        var cm = catalog.componentModel(scheme0);
                        if (cm != null && cm.isProducerOnly()) {
                            errors.add(linePrefix(i) + scheme0 + " is a producer-only component: it cannot be a from:"
                                       + " (the runtime says 'You cannot consume from this endpoint'); to pass messages"
                                       + " between routes send with to: direct:name and consume with from: direct:name"
                                       + " (or seda: for a queue)");
                            continue;
                        }
                    } catch (Exception e) {
                        // ignore
                    }
                }
            }
            int lineIndent = countLeadingSpaces(line);

            // for "uri:" lines, walk backwards to find the parent EIP (from, to, etc.)
            if ("uri".equals(eipName)) {
                for (int j = i - 1; j >= 0; j--) {
                    String prev = lines[j];
                    if (prev.isBlank()) {
                        continue;
                    }
                    int prevIndent = countLeadingSpaces(prev);
                    if (prevIndent < lineIndent) {
                        eipName = extractEipFromLine(prev.trim());
                        break;
                    }
                }
            }

            boolean consumerOnly = eipName != null && CONSUMER_EIPS.contains(eipName);
            boolean producerOnly = eipName != null && PRODUCER_EIPS.contains(eipName);

            // the parameters: block is a key of the same mapping as uri:, after it or before it, and other keys of the
            // step (id:, variableReceive:) may stand in between (CAMEL-25761)
            StringBuilder uriBuilder = new StringBuilder(uri);
            boolean hasParams = queryStart(uri) >= 0;
            // the YAML DSL refuses a uri with a query next to parameters:, and it sees a query at a ? in a Simple
            // function too (YamlSupport.hasQuery skips only {{...}})
            boolean yamlDslQuery = yamlDslQueryStart(uri) >= 0;
            Map<String, Integer> optionLineMap = new LinkedHashMap<>();
            int paramsBefore = keyBefore(lines, i, lineIndent, "parameters:");
            for (int j = paramsBefore >= 0 ? paramsBefore : i + 1; j < lines.length; j++) {
                String next = lines[j];
                if (next.isBlank()) {
                    continue;
                }
                int nextIndent = countLeadingSpaces(next);
                if (nextIndent < lineIndent) {
                    break;
                }
                String nextTrimmed = next.trim();
                if (nextIndent == lineIndent && nextTrimmed.startsWith("parameters:")) {
                    if (yamlDslQuery) {
                        // to: {uri: "file:inbox?fileExist=Override", parameters: {fileName: x}}: the YAML DSL refuses
                        // options in both places at startup ("Uri should not contains query parameters"), the schema
                        // does not see it (CAMEL-24842); say it here, with what to write
                        // a password in the uri is not repeated
                        String safe = URISupport.sanitizeUri(uri);
                        int at = yamlDslQueryStart(safe);
                        String function = simpleFunctionAt(safe, at);
                        if (function != null) {
                            // toD: {uri: "file:out/${header.name ?: 'anon'}", parameters: {...}}: the ? of the
                            // function is the query the YAML DSL sees
                            errors.add(linePrefix(i) + "the ? in " + function + " makes the YAML DSL read a query in"
                                       + " the uri, and the step also has parameters: (the runtime refuses the mix"
                                       + " with 'Uri should not contains query parameters'): write the options in the"
                                       + " uri, after the function (" + safe + "?name=value), not under parameters:");
                        } else {
                            String query = safe.substring(at + 1);
                            String first = query.contains("&") ? query.substring(0, query.indexOf('&')) : query;
                            String asYaml = first.contains("=")
                                    ? first.substring(0, first.indexOf('=')) + ": "
                                      + first.substring(first.indexOf('=') + 1)
                                    : first;
                            errors.add(linePrefix(i) + "the uri has query options (" + query + ") and the step also"
                                       + " has parameters: put every option under parameters: (" + asYaml + ") or all"
                                       + " of them in the uri, not both (the runtime refuses the mix with 'Uri should"
                                       + " not contains query parameters')");
                        }
                    }
                    int paramBlockIndent = nextIndent;
                    int blockScalarIndent = -1;
                    String mapKey = null;
                    int mapIndent = -1;
                    for (int k = j + 1; k < lines.length; k++) {
                        String paramLine = lines[k];
                        if (paramLine.isBlank() || paramLine.trim().startsWith("#")) {
                            // a commented-out option is not one: "# idempotentRepository: ..." was reported as the
                            // unknown option '# idempotentRepository' (CAMEL-26960)
                            continue;
                        }
                        int paramIndent = countLeadingSpaces(paramLine);
                        if (paramIndent <= paramBlockIndent) {
                            break;
                        }
                        if (blockScalarIndent >= 0 && paramIndent > blockScalarIndent) {
                            // the lines of a block scalar (argSchema: | followed by JSON) are its value, not options
                            continue;
                        }
                        blockScalarIndent = -1;
                        if (mapKey != null && paramIndent <= mapIndent) {
                            mapKey = null;
                        }
                        String paramTrimmed = paramLine.trim();
                        int colonPos = paramTrimmed.indexOf(':');
                        if (colonPos > 0) {
                            String key = unquote(paramTrimmed.substring(0, colonPos).trim());
                            String val = unquote(stripComment(paramTrimmed.substring(colonPos + 1).trim()));
                            val = wholeValue(errors, catalog, uri.substring(0, uri.indexOf(':')), mapKey, key, val, k);
                            if (val == null) {
                                // the value is cut, which is reported, and the rest of it is not another option
                                continue;
                            }
                            if (mapKey != null) {
                                // headers: with foo: bar under it is the entry foo of the headers map option
                                key = mapKey + "." + key;
                            } else if (val.isEmpty() && k + 1 < lines.length
                                    && countLeadingSpaces(lines[k + 1]) > paramIndent) {
                                mapKey = key;
                                mapIndent = paramIndent;
                                continue;
                            }
                            if (YamlLines.isBlockScalarIndicator(val)) {
                                // the option is checked by name; its value is the block that follows
                                blockScalarIndent = paramIndent;
                                val = "";
                            }
                            char sep = hasParams ? '&' : '?';
                            uriBuilder.append(sep).append(key).append('=').append(val);
                            hasParams = true;
                            optionLineMap.put(key, k);
                        }
                    }
                    break;
                }
            }

            visitor.visit(uriBuilder.toString(), line, i, optionLineMap, eipName, consumerOnly, producerOnly,
                    isDynamicUri(eipName) && !staticWireTap(lines, i, lineIndent, eipName));
        }
    }

    /**
     * The value of an option under parameters: as the runtime reads it. Since CAMEL-26594 the YAML DSL keeps a value
     * with an & whole: it puts the value in RAW(...), or in RAW{...} when the value has )&, as it does for a secret
     * option. So filterFile: "${file:name} contains 'R&D'" is accepted, and the value is returned in that RAW form, so
     * that the checks of the uri see the real options and values. A path option goes in the path, where an & is a
     * character like any other.
     * <p/>
     * The YAML DSL adds some values to the uri as they are, and there an & still starts a new option, so the value is
     * cut (CAMEL-26591): a value of a map option, a value that starts with # (a reference), and a value that no RAW
     * form can keep whole. That is reported with what to write.
     *
     * @param  mapKey the map option that the value is an entry of, or null for an option
     * @return        the value as the checks of the uri see it, or null to leave the option out of the uri: a value
     *                that is cut and that no RAW form can keep whole (the cut is reported)
     */
    static String wholeValue(
            List<String> errors, CamelCatalog catalog, String scheme, String mapKey, String key, String value, int lineIdx) {
        if (value.indexOf('&') < 0 || value.startsWith("RAW(") || value.startsWith("RAW{")) {
            return value;
        }
        // a value that is cut is reported, and returned in RAW (or left out of the uri when no RAW form can keep it
        // whole), so that the other checks do not take the rest of it as another option
        String raw = rawForm(value);
        String cut = key + "=" + value.substring(0, value.indexOf('&'));
        if (mapKey != null) {
            errors.add(cutValue(lineIdx, scheme, key + " of " + mapKey,
                    "The YAML DSL adds the values of a map option to the uri as they are.", cut,
                    raw != null ? writeInRaw(key, raw, "") : NO_RAW_FORM));
            return raw;
        }
        boolean secret = false;
        boolean path = false;
        try {
            var model = catalog.componentModel(scheme);
            if (model != null) {
                for (var o : model.getEndpointOptions()) {
                    if (o.getName().equals(key)) {
                        secret = o.isSecret();
                        path = "path".equals(o.getKind());
                    }
                }
            }
        } catch (Exception e) {
            // a component the catalog cannot read: the value is checked as the value of an option
        }
        if (path) {
            return raw != null ? raw : value;
        }
        if (value.startsWith("#")) {
            String why = "The YAML DSL keeps a value with an & whole, but it adds a value that starts with # (a reference)"
                         + " to the uri as it is.";
            errors.add(cutValue(lineIdx, scheme, key, why, cut,
                    raw != null ? writeInRaw(key, raw, ", and the reference still works") : NO_RAW_FORM));
            return raw;
        }
        if (secret) {
            // the YAML DSL puts a secret option in RAW(...), also when the value has )&
            if (!value.contains(")&")) {
                return "RAW(" + value + ")";
            }
            errors.add(cutValue(lineIdx, scheme, key,
                    "The YAML DSL puts a secret option in RAW(...), and RAW(...) ends at a ) followed by &.",
                    key + "=" + value.substring(0, value.indexOf(")&")), useProperty(key, null)));
            return raw;
        }
        if (raw == null) {
            errors.add(cutValue(lineIdx, scheme, key, NO_RAW_FORM + " So the YAML DSL adds the value to the uri as it is.",
                    cut, useProperty(key, value)));
        }
        return raw;
    }

    private static String cutValue(int lineIdx, String scheme, String option, String why, String cut, String fix) {
        return linePrefix(lineIdx) + scheme + ": " + option + " has an & in its value. " + why + " An & starts a new"
               + " option, so Camel reads " + cut + " and takes the rest as another option. " + fix;
    }

    /**
     * The value in RAW(...), or in RAW{...} when the value has )& which would end RAW(...) too soon, as the YAML DSL
     * puts it (YamlSupport), or null when no RAW form can keep the value whole: it has both )& and }&, or it has )& and
     * starts with { (RAW{{ is the start of a property placeholder).
     */
    static String rawForm(String value) {
        // RAW(...) ends at a ) followed by &, RAW{...} at a } followed by &
        if (!value.contains(")&")) {
            return "RAW(" + value + ")";
        } else if (!value.contains("}&") && !value.startsWith("{")) {
            return "RAW{" + value + "}";
        }
        return null;
    }

    private static String writeInRaw(String key, String raw, String note) {
        return "Write the value in RAW(...), which Camel keeps as it is" + note + ": " + key + ": " + YamlLines.quoted(raw);
    }

    /**
     * The fix for a value that no RAW form can keep whole: a property, which Camel reads as it is (the value of a
     * secret option is not repeated).
     */
    private static String useProperty(String key, String value) {
        return "Put the value in a property and refer to it with #property: " + key + ": \"#property:" + key + "\", "
               + (value != null
                       ? "with " + key + "=" + value + " in application.properties"
                       : "and set " + key + " in application.properties");
    }

    /**
     * The line of the key (such as parameters:) of the same mapping as the line at idx that comes before it: the same
     * indent, up to the line that starts the mapping, or -1.
     */
    static int keyBefore(String[] lines, int idx, int indent, String key) {
        for (int j = idx - 1; j >= 0; j--) {
            if (lines[j].isBlank()) {
                continue;
            }
            int ind = countLeadingSpaces(lines[j]);
            if (ind < indent) {
                return -1;
            }
            if (ind == indent && lines[j].trim().startsWith(key)) {
                return j;
            }
        }
        return -1;
    }

    /**
     * The checks of one endpoint uri, whatever the DSL it is written in: the options against the catalog, then the
     * mistakes the catalog does not see.
     *
     * @param fullUri       the uri with all its options
     * @param rawLine       the source line of the uri (the sql check reads a statement with spaces from it)
     * @param lineIdx       the index of the line of the uri
     * @param optionLineMap the index of the line of each option written on a line of its own
     * @param eipName       the EIP of the uri: from, to, toD...
     * @param uriForm       whether the options are written in the uri (Java and XML) rather than under parameters
     *                      (YAML), for the fix the messages suggest
     */
    public static void checkUri(
            List<String> errors, CamelCatalog catalog, String fullUri, String rawLine, int lineIdx,
            Map<String, Integer> optionLineMap, String eipName, boolean consumerOnly, boolean producerOnly,
            boolean uriForm) {
        checkUri(errors, catalog, fullUri, rawLine, lineIdx, optionLineMap, eipName, consumerOnly, producerOnly, uriForm,
                isDynamicUri(eipName));
    }

    /**
     * The checks of one endpoint uri, knowing whether its EIP evaluates it as Simple for each message.
     *
     * @param dynamicUri whether the EIP evaluates the uri as Simple for each message: ${...} is right there
     */
    static void checkUri(
            List<String> errors, CamelCatalog catalog, String fullUri, String rawLine, int lineIdx,
            Map<String, Integer> optionLineMap, String eipName, boolean consumerOnly, boolean producerOnly,
            boolean uriForm, boolean dynamicUri) {
        try {
            EndpointValidationResult result
                    = catalog.validateEndpointProperties(catalogUri(fullUri), false, consumerOnly, producerOnly);
            String scheme = fullUri.contains(":") ? fullUri.substring(0, fullUri.indexOf(':')) : fullUri;
            if (result.getUnknownComponent() != null) {
                // a warning to the catalog, an error when the runtime is what lacks the component
                String missing = missingInRuntime(catalog, scheme);
                if (missing != null) {
                    errors.add(linePrefix(lineIdx) + missing);
                }
            }
            if (!result.isSuccess()) {
                collectEndpointErrors(errors, result, scheme, catalog, lineIdx, optionLineMap, eipName, fullUri, uriForm,
                        dynamicUri);
            }
            checkRegexOptions(errors, fullUri, lineIdx, optionLineMap, uriForm, dynamicUri);
            checkFileLanguageOptions(errors, catalog, fullUri, rawLine, lineIdx, optionLineMap);
            checkDynamicDirectory(errors, fullUri, lineIdx, eipName);
            checkSimplePlaceholders(errors, fullUri, lineIdx, optionLineMap, dynamicUri, uriForm);
            checkRequiredPathOptions(errors, fullUri, catalog, lineIdx, eipName, uriForm);
            checkSqlNamedParameters(errors, fullUri, rawLine, lineIdx, optionLineMap);
        } catch (Exception e) {
            // ignore validation errors
        }
    }

    private static volatile CamelCatalog defaultCatalog;

    /**
     * The message for a component the catalog of a runtime (Camel Quarkus, Camel Spring Boot) does not have while Camel
     * has it: the runtime has no extension or starter for it. Null for the default catalog, whose unknown components
     * are not reported: a project can register a component of its own (CAMEL-24711).
     */
    static String missingInRuntime(CamelCatalog catalog, String scheme) {
        RuntimeProvider provider = catalog.getRuntimeProvider();
        String name = provider != null ? provider.getProviderName() : null;
        if (name == null || "default".equals(name)) {
            return null;
        }
        CamelCatalog plain = defaultCatalog;
        if (plain == null) {
            synchronized (EndpointChecks.class) {
                plain = defaultCatalog;
                if (plain == null) {
                    plain = new DefaultCamelCatalog();
                    defaultCatalog = plain;
                }
            }
        }
        if (plain.componentModel(scheme) == null) {
            return null;
        }
        return switch (name) {
            case "quarkus" -> scheme + ": Camel Quarkus has no extension for this component (no camel-quarkus-" + scheme
                              + "); pick a component that has one, camel_catalog_find lists them";
            case "springboot" -> scheme + ": Camel Spring Boot has no starter for this component (no camel-" + scheme
                                 + "-starter)";
            default -> scheme + ": the " + name + " runtime has no support for this component";
        };
    }

    /** Options models write that the component does not have, and what the component does instead. */
    public static final Map<String, String> INVENTED_OPTIONS = Map.ofEntries(
            // CAMEL-24888: the path parameters of an OpenAPI operation are headers of the same name
            Map.entry("rest-openapi:path",
                    "a path parameter of the operation, {sku} in /stock/{sku}, comes from a header of the same name: add"
                                           + " setHeader: {name: sku, ...} before the call, the operation's path is in the contract"),
            Map.entry("rest-openapi:pathParameters",
                    "a path parameter of the operation comes from a header of the same name: add setHeader: {name: sku,"
                                                     + " ...} before the call"),
            Map.entry("rest-openapi:queryParameters",
                    "a query parameter of the operation comes from a header of the same name: add setHeader: {name: page,"
                                                      + " ...} before the call"),
            Map.entry("file:mkdir", "directories are created by default (autoCreate=true); remove the option"),
            Map.entry("file:createDirectory", "directories are created by default (autoCreate=true); remove the option"),
            Map.entry("file:overwrite", "an existing file is overridden by default (fileExist=Override); remove the option"),
            Map.entry("file:append", "write fileExist=Append"),
            Map.entry("file:name", "write fileName=<name>"),
            Map.entry("file:filename", "write fileName=<name>"),
            Map.entry("file:body",
                    "the file content is the message body: set it with a setBody step before the to: file: step"),
            Map.entry("file:content",
                    "the file content is the message body: set it with a setBody step before the to: file: step"),
            Map.entry("timer:interval", "write period=<millis>"),
            Map.entry("timer:delayMs", "write delay=<millis>"),
            Map.entry("timer:repeat", "write repeatCount=<n>"),
            Map.entry("timer:body", "a timer message has no body: set it with a setBody step"
                                    + " (setBody: {expression: {constant: {expression: \"...\"}}})"),
            Map.entry("timer:message", "a timer message has no body: set it with a setBody step"
                                       + " (setBody: {expression: {constant: {expression: \"...\"}}})"),
            Map.entry("timer:cron", "a cron expression is the cron or quartz component: cron:tick?schedule=0/5+*+*+*+*+?"),
            Map.entry("timer:schedule", "a cron expression is the cron or quartz component: cron:tick?schedule=0/5+*+*+*+*+?"),
            Map.entry("log:message", "the message is the body; a text is set with a setBody step or the log EIP"),
            Map.entry("log:name", "the logger name is the path: log:com.example"),
            // CAMEL-26960: jdbc:mysql://localhost/orders?user=...&password=..., a JDBC url written as the endpoint
            Map.entry("jdbc:user", "jdbc: takes the name of a DataSource bean, jdbc:myDataSource; the JDBC url, user and"
                                   + " password are set on that DataSource"),
            Map.entry("jdbc:password", "jdbc: takes the name of a DataSource bean, jdbc:myDataSource; the JDBC url, user"
                                       + " and password are set on that DataSource"));

    /** direct:a,direct:b or log:a,mock:b: a comma followed by another scheme inside one uri. */
    public static final Pattern SEVERAL_ENDPOINTS_PATTERN
            = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*:[^?]*,[a-zA-Z][a-zA-Z0-9+.-]*:");

    public static final Set<String> FILE_SCHEMES = Set.of("file", "ftp", "ftps", "sftp", "file-watch", "smb");

    /** The text up to its first whitespace. */
    static String firstWord(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.isWhitespace(text.charAt(i))) {
                return text.substring(0, i);
            }
        }
        return text;
    }

    /**
     * The index of the ? that starts the query of a uri once it is resolved, or -1 when it has none: the ? of an
     * optional property placeholder ({{?dir}}) is part of the placeholder, and a ? in a Simple function (${header.dir
     * ?: 'in'}) is part of the function, as a toD evaluates it before it reads the query. The YAML DSL itself, when the
     * step also has parameters:, sees a query at the ? of a Simple function as well: see yamlDslQueryStart.
     */
    static int queryStart(String uri) {
        int i = 0;
        while (i < uri.length()) {
            int end = -1;
            if (uri.startsWith("{{", i)) {
                end = uri.indexOf("}}", i + 2);
                end = end < 0 ? -1 : end + 2;
            } else if (uri.startsWith("${", i) || uri.startsWith("$simple{", i)) {
                end = closingBrace(uri, uri.indexOf('{', i));
            }
            if (end > i) {
                i = end;
            } else if (uri.charAt(i) == '?') {
                return i;
            } else {
                i++;
            }
        }
        return -1;
    }

    /**
     * The index of the ? that the YAML DSL takes for the start of a query, when it adds the options of parameters: to a
     * uri (YamlSupport.hasQuery), or -1: it skips a property placeholder ({{?dir}}) only, so the ? of a Simple function
     * counts.
     */
    static int yamlDslQueryStart(String uri) {
        int i = 0;
        while (i < uri.length()) {
            if (uri.startsWith("{{", i)) {
                int end = uri.indexOf("}}", i + 2);
                if (end < 0) {
                    return uri.indexOf('?', i);
                }
                i = end + 2;
            } else if (uri.charAt(i) == '?') {
                return i;
            } else {
                i++;
            }
        }
        return -1;
    }

    /** The Simple function, ${...} or $simple{...}, that the index is in, or null. */
    private static String simpleFunctionAt(String uri, int index) {
        for (int i = uri.indexOf('$'); i >= 0 && i < index; i = uri.indexOf('$', i + 1)) {
            if (uri.startsWith("${", i) || uri.startsWith("$simple{", i)) {
                int end = closingBrace(uri, uri.indexOf('{', i));
                if (end > index) {
                    return uri.substring(i, end);
                }
            }
        }
        return null;
    }

    /** The index after the } that closes the { at the given index, or -1 when it does not close. */
    private static int closingBrace(String text, int open) {
        int depth = 0;
        for (int i = open; i < text.length(); i++) {
            if (text.charAt(i) == '{') {
                depth++;
            } else if (text.charAt(i) == '}' && --depth == 0) {
                return i + 1;
            }
        }
        return -1;
    }

    /**
     * The uri as the catalog is to read it: a ? before the query (of {{?dir}}, or in a Simple function) is left out of
     * the path, as the catalog would take it for the start of the query (and it decodes %3F back to a ?); the catalog
     * checks the options, which a ? in the path is not part of.
     */
    static String catalogUri(String uri) {
        int q = queryStart(uri);
        String path = q >= 0 ? uri.substring(0, q) : uri;
        return path.indexOf('?') < 0 ? uri : path.replace('?', '_') + (q >= 0 ? uri.substring(q) : "");
    }

    /** A Simple function, ${...} or $simple{...}, closed. */
    private static final Pattern SIMPLE_FUNCTION = Pattern.compile("\\$(?:simple)?\\{[^{}]+}");

    /** Whether the EIP evaluates its uri as Simple for each message, as a toD does: one of DYNAMIC_URI_EIPS. */
    private static boolean isDynamicUri(String eipName) {
        return eipName != null && DYNAMIC_URI_EIPS.contains(eipName);
    }

    /**
     * Whether the uri at idx is the one of a wireTap that sets dynamicUri: false, next to uri:, so that its uri is sent
     * to as written.
     */
    private static boolean staticWireTap(String[] lines, int idx, int indent, String eipName) {
        if (!"wireTap".equals(eipName) && !"wire-tap".equals(eipName)) {
            return false;
        }
        for (String key : List.of("dynamicUri:", "dynamic-uri:")) {
            int at = keyBefore(lines, idx, indent, key);
            if (at < 0) {
                at = keyAfter(lines, idx, indent, key);
            }
            if (at >= 0) {
                String value = lines[at].trim().substring(key.length());
                return "false".equals(unquote(stripComment(value.trim())));
            }
        }
        return false;
    }

    /**
     * The line of the key of the same mapping as the line at idx that comes after it: the same indent, up to the end of
     * the mapping, or -1.
     */
    private static int keyAfter(String[] lines, int idx, int indent, String key) {
        for (int j = idx + 1; j < lines.length; j++) {
            if (lines[j].isBlank() || lines[j].trim().startsWith("#")) {
                continue;
            }
            int ind = countLeadingSpaces(lines[j]);
            if (ind < indent) {
                return -1;
            }
            if (ind == indent && lines[j].trim().startsWith(key)) {
                return j;
            }
        }
        return -1;
    }

    /** The options of the file components that are an expression of the file language when they have ${...}. */
    static final Set<String> FILE_LANGUAGE_OPTIONS = Set.of(
            "fileName", "move", "moveFailed", "preMove", "moveExisting", "tempFileName", "idempotentKey");

    /** The options of the file components that are a predicate of the file language. */
    static final Set<String> FILE_LANGUAGE_PREDICATES = Set.of("filterDirectory", "filterFile");

    /**
     * fileName: "${file:noext}.txt" on a to: sftp: the file components read these options as the file language (Simple
     * with the file: functions) when the value has ${...}, and a mistake in it fails only when the route starts. r26 of
     * the local-model benchmark (connect-sftp-transfer step 3): 2 runs wrote such a fileName, which the write accepted,
     * and the route then failed to reload. Checked here as the simple: values of a route are. A value the runtime
     * accepts is never refused: the options are read as Camel reads them, with RAW(...), and a value that is right
     * either as written or URL-decoded passes.
     */
    static void checkFileLanguageOptions(
            List<String> errors, CamelCatalog catalog, String fullUri, String rawLine, int uriLineIdx,
            Map<String, Integer> optionLineMap) {
        int colon = fullUri.indexOf(':');
        int q = queryStart(fullUri);
        if (colon < 0 || q < 0 || !FILE_SCHEMES.contains(fullUri.substring(0, colon))) {
            return;
        }
        // a YAML uri without quotes is read up to its first space: a uri with a space is read from the line itself
        String uri = fullUri;
        String text = rawLine != null ? rawLine.strip() : "";
        text = text.startsWith("- ") ? text.substring(2) : text;
        int key = text.indexOf(':');
        if (key > 0) {
            String value = YamlLines.unquote(YamlLines.stripComment(text.substring(key + 1).strip()));
            uri = value.length() > fullUri.length() && value.startsWith(fullUri) ? value : fullUri;
        }
        // RAW(${file:name} contains 'R&D') is one value, with the & in it
        Map<String, Object> options;
        try {
            options = URISupport.parseQuery(uri.substring(q + 1), true, true);
            URISupport.resolveRawParameterValues(options);
        } catch (URISyntaxException | RuntimeException e) {
            return;
        }
        for (Map.Entry<String, Object> option : options.entrySet()) {
            String name = option.getKey();
            boolean predicate = FILE_LANGUAGE_PREDICATES.contains(name);
            // a backslash is a path separator to the file language, not an escape as in simple; a property key in
            // Simple's syntax (${dir.name}) is reported by checkSimplePlaceholders; a placeholder as an operand of && or
            // || is a predicate when the endpoint is created (${file:size} > 1000 || {{extra.filter}})
            if (!predicate && !FILE_LANGUAGE_OPTIONS.contains(name) || !(option.getValue() instanceof String value)
                    || !value.contains("${") || value.contains("\\") || YamlLines.isPropertyKeyInSimpleSyntax(value)
                    || SimpleChecks.hasPlaceholderAsLogicalOperand(value)) {
                continue;
            }
            String error = simpleError(catalog, predicate, value);
            if (error != null && (value.contains("+") || value.contains("%"))
                    && simpleError(catalog, predicate, urlDecoded(value)) == null) {
                // Camel decodes the value of an option (a + is a space), also under parameters:
                error = null;
            }
            if (error != null && !SimpleChecks.isMissingDependency(error) && !SimpleChecks.isOfTheApplication(error)) {
                errors.add(linePrefix(optionLineMap.getOrDefault(name, uriLineIdx)) + fullUri.substring(0, colon) + ": "
                           + name + "=" + value + " has a Simple syntax error: " + error);
            }
        }
    }

    /** The error of a Simple expression or predicate, or null when it has none. */
    private static String simpleError(CamelCatalog catalog, boolean predicate, String text) {
        LanguageValidationResult result = predicate
                ? catalog.validateLanguagePredicate(null, "simple", text)
                : catalog.validateLanguageExpression(null, "simple", text);
        return result.isSuccess() ? null : result.getShortError() != null ? result.getShortError() : result.getError();
    }

    /** The value of a uri option as Camel reads it: a + is a space, %20 too; as written when it is not encoded. */
    private static String urlDecoded(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return value;
        }
    }

    /**
     * A doubled backslash before a character that a single backslash would escape in a regex (\\. \\d \\( ...): the
     * user meant the escape. A doubled backslash before any other character (\\myfile) is left alone: \myfile is not a
     * regex escape, so a literal backslash is the only thing it can mean.
     */
    static final Pattern DOUBLED_BACKSLASH_ESCAPE = Pattern.compile("\\\\\\\\[.dswDSWbB()\\[\\]{}+*?|^$]");

    /**
     * include and exclude on the file components are regular expressions: include=*.txt fails at startup with a
     * PatternSyntaxException wrapped in a binding error. Says to write .*\\.txt or use antInclude.
     *
     * @param uriForm    whether the options are written in the uri of a Java or XML route rather than in a YAML route
     * @param dynamicUri whether the EIP evaluates the uri as Simple for each message, as a toD does
     */
    static void checkRegexOptions(
            List<String> errors, String fullUri, int uriLineIdx, Map<String, Integer> optionLineMap, boolean uriForm,
            boolean dynamicUri) {
        int colon = fullUri.indexOf(':');
        int q = queryStart(fullUri);
        if (colon < 0 || q < 0 || !FILE_SCHEMES.contains(fullUri.substring(0, colon))) {
            return;
        }
        for (Map.Entry<String, String> option : rawOptions(fullUri.substring(q + 1))) {
            String name = option.getKey();
            String written = option.getValue();
            String value = withoutRaw(written);
            if (!name.equals("include") && !name.equals("exclude") || value.contains("{{") || value.contains("$simple{")
                    || dynamicUri && value.contains("${")) {
                // a value with a property placeholder, such as RAW({{?include}}) in a Kamelet, is only known at
                // runtime, and {{ is no regex (CAMEL-27365); so is RAW($simple{...}), which Camel evaluates when it
                // creates the endpoint, and ${...} in the uri of a toD
                continue;
            }
            // the fix is written where the option is: under parameters: of a YAML route as a YAML value, or in the
            // uri, where quotes around a value are part of it, and in RAW(...) when it was (CAMEL-28477); ModelChecks
            // also gives the line of an option of a Java uri, so a Java or XML option is one of the uri
            boolean parameters = !uriForm && optionLineMap.containsKey(name);
            String prefix = linePrefix(optionLineMap.getOrDefault(name, uriLineIdx)) + fullUri.substring(0, colon) + ": ";
            String unquoted = withoutQuoteCharacters(value);
            if (!unquoted.equals(value)) {
                // \".*\\.json\" written as a plain YAML value: a backslash before a quote is not YAML escaping, so the
                // quotes and backslashes are part of the regex and no file matches (CAMEL-25374)
                String fixed = unquoted.replace("\\\\", "\\");
                errors.add(prefix + name + " has quote characters in its value (" + value + "): "
                           + (parameters
                                   ? "in YAML a backslash before a quote is text, not escaping, and the quotes become part"
                                     + " of the regex. Write the line as " + name + ": '" + fixed
                                     + "' (single quotes, one backslash before the dot)"
                                   : "in a uri the quotes are part of the value, so they become part of the regex. Write "
                                     + name + "=" + inRaw(written, fixed) + ", without quotes" + oneBackslash(uriForm)));
                continue;
            }
            if (DOUBLED_BACKSLASH_ESCAPE.matcher(value).find()) {
                // '.*\\.json$' in single quotes: YAML keeps both backslashes, and in a regex \\ is one literal
                // backslash, so the pattern matches a file name with a backslash in it: no file matches and the route
                // runs in silence (CAMEL-24854)
                String fixed = inRaw(written, value.replace("\\\\", "\\"));
                errors.add(prefix + name + "=" + value + " matches a literal backslash in the file name (in a regex \\\\ is"
                           + " one backslash and \\. is a dot): write "
                           + (parameters ? name + ": " + YamlLines.quoted(fixed) : name + "=" + fixed + oneBackslash(uriForm)));
                continue;
            }
            try {
                Pattern.compile(value);
            } catch (java.util.regex.PatternSyntaxException e) {
                String ant = name.equals("include") ? "antInclude" : "antExclude";
                String regex = inRaw(written, toRegex(value));
                errors.add(prefix + name + "=" + value + " is not a regular expression (" + e.getDescription() + "): " + name
                           + " is a regex, write "
                           + (parameters
                                   ? name + ": " + YamlLines.quoted(regex) + ", or use the wildcard option " + ant + ": "
                                     + YamlLines.quoted(inRaw(written, value))
                                   : name + "=" + regex + (regex.indexOf('\\') >= 0 ? oneBackslash(uriForm) : "")
                                     + ", or use the wildcard option " + ant + "=" + inRaw(written, value)));
            }
        }
    }

    /**
     * The options of a query as name and value, as written and in their order: a value in RAW(...) or RAW{...} is kept
     * whole, with the & in it, as Camel reads it.
     */
    private static List<Map.Entry<String, String>> rawOptions(String query) {
        List<Map.Entry<String, String>> answer = new ArrayList<>();
        List<Pair<Integer>> raw = URISupport.scanRaw(query);
        int start = 0;
        for (int i = 0; i <= query.length(); i++) {
            if (i == query.length() || query.charAt(i) == '&' && !URISupport.isRaw(i, raw)) {
                String pair = query.substring(start, i);
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    answer.add(Map.entry(pair.substring(0, eq), pair.substring(eq + 1)));
                }
                start = i + 1;
            }
        }
        return answer;
    }

    /** The fixed value in the RAW(...) or RAW{...} the value was written in; the fixed value when it was in none. */
    private static String inRaw(String written, String fixed) {
        return withoutRaw(written).equals(written)
                ? fixed : written.substring(0, 4) + fixed + written.substring(written.length() - 1);
    }

    /** How a regex with one backslash is written in the uri of the route. */
    private static String oneBackslash(boolean uriForm) {
        return uriForm
                ? " (one backslash in the uri, which a Java string writes as \\\\)"
                : " (one backslash in a uri in single quotes or without quotes, two in a uri in double quotes)";
    }

    /**
     * The value inside RAW(...) or RAW{...}, which is not part of the value; the value itself when it is not in RAW.
     */
    static String withoutRaw(String value) {
        if (value.length() > 5 && (value.startsWith("RAW(") && value.endsWith(")")
                || value.startsWith("RAW{") && value.endsWith("}"))) {
            return value.substring(4, value.length() - 1);
        }
        return value;
    }

    /**
     * The value without the quote characters (" or ', with or without a backslash before them) at its ends, which a
     * regex of a file name never has there; the value itself when it has none.
     */
    public static String withoutQuoteCharacters(String value) {
        // a backslash-quote first, so \" is taken as one piece
        String[] quotes = { "\\\"", "\\'", "\"", "'" };
        String v = value;
        boolean changed = true;
        while (changed && !v.isEmpty()) {
            changed = false;
            for (String q : quotes) {
                if (v.startsWith(q)) {
                    v = v.substring(q.length());
                    changed = true;
                    break;
                }
            }
            for (String q : quotes) {
                if (v.endsWith(q)) {
                    v = v.substring(0, v.length() - q.length());
                    changed = true;
                    break;
                }
            }
        }
        return v;
    }

    /**
     * file:archived/${header.monthDir} on a to: fails at startup: the directory of a file endpoint cannot be dynamic
     * (the runtime says "Dynamic expressions with ${ } placeholders is not allowed. Use the fileName option"). Says to
     * keep the directory fixed and put the dynamic part in fileName, or to use toD: (which evaluates the uri first).
     * toD, wireTap, enrich and pollEnrich evaluate the expression before the endpoint is created and are left alone.
     */
    static void checkDynamicDirectory(List<String> errors, String fullUri, int uriLineIdx, String eipName) {
        int colon = fullUri.indexOf(':');
        if (colon < 0 || !FILE_SCHEMES.contains(fullUri.substring(0, colon))) {
            return;
        }
        if (eipName == null || !eipName.equals("to") && !eipName.equals("from")) {
            // an unresolved parent may be a toD: or wireTap:, which evaluate the uri first: leave it alone
            return;
        }
        int q = fullUri.indexOf('?');
        String dir = q >= 0 ? fullUri.substring(colon + 1, q) : fullUri.substring(colon + 1);
        if (dir.startsWith("//")) {
            dir = dir.substring(2);
        }
        if (!dir.contains("${")) {
            return;
        }
        String scheme = fullUri.substring(0, colon);
        String fixed = dir.substring(0, dir.indexOf("${"));
        if (fixed.endsWith("/")) {
            fixed = fixed.substring(0, fixed.length() - 1);
        }
        errors.add(linePrefix(uriLineIdx) + scheme + ": the directory " + dir + " cannot be dynamic (the runtime"
                   + " says 'Dynamic expressions with ${ } placeholders is not allowed. Use the fileName option'):"
                   + " keep the directory fixed and put the dynamic part in fileName (" + scheme + ":" + fixed
                   + "?fileName=${...}), or use toD: with the whole uri, which evaluates it per message");
    }

    /**
     * A :name in a sql query that is not a camel-sql named parameter: camel-sql has :#name (a header, or a key of a Map
     * body) and :#${simple}; a bare :name (the Spring or JPA form) goes to the JDBC driver as written and fails at
     * runtime with a syntax error, after the consumer retried it (CAMEL-24869). ::type casts, :?name stored procedure
     * parameters and times such as 10:30 are left alone.
     */
    private static final Pattern BARE_NAMED_PARAMETER = Pattern.compile("(?<![\\w:#?$'\"]):([A-Za-z_][\\w.\\[\\]]*)");

    /** :#excluded.country, :#EXCLUDED.country: the row being inserted written as a named parameter. */
    private static final Pattern EXCLUDED_PARAMETER = Pattern.compile("(?i):#(excluded)\\.(\\w+)");

    /**
     * :#{body.customer}, the expression form of other frameworks: camel-sql reads :#name and :#${simple}, so the JDBC
     * driver gets it as written. Three runs of a step in the local-model benchmark wrote it, the answer said only "bad
     * SQL grammar []", and they fixed it after 69 to 92 failed messages.
     */
    private static final Pattern BRACE_PARAMETER = Pattern.compile(":#\\{([^}]*)}");
    private static final Pattern BODY_FIELD = Pattern.compile("^body\\.(\\w+)$");

    static void checkSqlNamedParameters(
            List<String> errors, String fullUri, String rawLine, int uriLineIdx, Map<String, Integer> optionLineMap) {
        int colon = fullUri.indexOf(':');
        int q = fullUri.indexOf('?');
        String scheme = colon < 0 ? (q < 0 ? fullUri : fullUri.substring(0, q)) : fullUri.substring(0, colon);
        if (q >= 0 && colon > q) {
            scheme = fullUri.substring(0, q);
        }
        if (!"sql".equals(scheme)) {
            return;
        }
        // the query is the path (sql:SELECT ...) or the query option (uri: sql with parameters: query: ...)
        String query = null;
        int line = uriLineIdx;
        if (colon >= 0 && (q < 0 || colon < q)) {
            // a YAML uri in quotes is read whole and unquoted (CAMEL-28477); one without quotes is read up to its first
            // space, so take the statement from the line itself
            int at = rawLine.indexOf("sql:");
            boolean quoted = at > 0 && YamlLines.isQuoted(rawLine.substring(at - 1));
            String path = fullUri.substring(colon + 1);
            if (at >= 0 && !quoted) {
                path = rawLine.substring(at + 4).trim();
                if (path.endsWith("\"") || path.endsWith("'")) {
                    path = path.substring(0, path.length() - 1);
                }
            }
            Matcher options = Pattern.compile("\\?\\w+=").matcher(path);
            query = options.find() ? path.substring(0, options.start()) : path;
        }
        if ((query == null || query.isBlank()) && q >= 0) {
            for (String option : fullUri.substring(q + 1).split("&")) {
                if (option.startsWith("query=")) {
                    query = option.substring("query=".length());
                    line = optionLineMap.getOrDefault("query", uriLineIdx);
                }
            }
        }
        if (query == null || query.isBlank()) {
            return;
        }
        // ON CONFLICT (id) DO UPDATE SET country = :#excluded.country: EXCLUDED is PostgreSQL's row being inserted, as
        // a named parameter it is a key looked up in the body and the headers, which is not there (CAMEL-25557)
        Matcher excluded = EXCLUDED_PARAMETER.matcher(query);
        List<String> columns = new ArrayList<>();
        String written = null;
        while (excluded.find()) {
            written = written == null ? excluded.group(1) : written;
            if (!columns.contains(excluded.group(2))) {
                columns.add(excluded.group(2));
            }
        }
        if (!columns.isEmpty()) {
            String first = columns.get(0);
            List<String> others = new ArrayList<>();
            for (String c : columns.subList(1, columns.size())) {
                others.add(":#" + written + "." + c);
            }
            errors.add(linePrefix(line) + "sql: :#" + written + "." + first + " is a named parameter, a key " + written
                       + "." + first + " looked up in the body and the headers, which is not there: EXCLUDED is the row"
                       + " being inserted in ON CONFLICT ... DO UPDATE, write EXCLUDED." + first + " without :#"
                       + (others.isEmpty() ? "" : " (also " + String.join(", ", others) + ")"));
        }
        Matcher brace = BRACE_PARAMETER.matcher(query);
        List<String> braced = new ArrayList<>();
        while (brace.find()) {
            if (!braced.contains(brace.group())) {
                braced.add(brace.group());
            }
        }
        if (!braced.isEmpty()) {
            Matcher inner = BRACE_PARAMETER.matcher(braced.get(0));
            String expression = inner.matches() ? inner.group(1).strip() : "";
            Matcher field = BODY_FIELD.matcher(expression);
            String fix = field.matches()
                    ? ":#${body[" + field.group(1) + "]} (a Simple expression) or :#" + field.group(1)
                      + " for a header or a key of a Map body"
                    : ":#${" + expression + "} (a Simple expression) or :#name for a header or a key of a Map body";
            errors.add(linePrefix(line) + "sql: " + braced.get(0) + " is not a camel-sql named parameter (the JDBC driver"
                       + " gets it as written and fails with a syntax error): write " + fix
                       + (braced.size() > 1 ? " (also " + String.join(", ", braced.subList(1, braced.size())) + ")" : ""));
        }
        Matcher m = BARE_NAMED_PARAMETER.matcher(query);
        List<String> bare = new ArrayList<>();
        while (m.find()) {
            String name = m.group(1);
            if (!bare.contains(name)) {
                bare.add(name);
            }
        }
        if (bare.isEmpty()) {
            return;
        }
        String first = bare.get(0);
        // :customer -> :#customer (a header or a Map body key); :body[customer] -> :#${body[customer]} (a Simple expression)
        String fix = first.matches("\\w+")
                ? ":#" + first + " for a header or a key of a Map body, or :#${body[" + first + "]} with a Simple expression"
                : ":#${" + first + "} (a Simple expression) or :#name for a header or a key of a Map body";
        errors.add(linePrefix(line) + "sql: :" + first + " is not a camel-sql named parameter (the JDBC driver gets it as"
                   + " written and fails with a syntax error): write " + fix
                   + (bare.size() > 1 ? " (also :" + String.join(", :", bare.subList(1, bare.size())) + ")" : ""));
    }

    /**
     * The EIPs whose uri is a Simple expression evaluated per message: ${...} is right there. A wireTap with
     * dynamicUri: false sends to its uri as written.
     */
    private static final Set<String> DYNAMIC_URI_EIPS = Set.of("toD", "to-d", "poll", "wireTap", "wire-tap", "enrich",
            "pollEnrich",
            "poll-enrich", "recipientList", "recipient-list", "routingSlip", "routing-slip", "dynamicRouter", "dynamic-router");

    /**
     * period=${welcome.period} or period=${properties:welcome.period} on a to: or from:: a Simple expression, which an
     * endpoint option is not; the property placeholder is {{welcome.period}}. The runtime fails to bind the option at
     * startup or on the reload, and camel validate said nothing (CAMEL-24857). toD and the other dynamic EIPs evaluate
     * the uri as Simple first and are left alone.
     */
    static void checkSimplePlaceholders(
            List<String> errors, String fullUri, int uriLineIdx, Map<String, Integer> optionLineMap, boolean dynamicUri,
            boolean uriForm) {
        if (dynamicUri) {
            return;
        }
        int q = queryStart(fullUri);
        if (q < 0) {
            return;
        }
        String scheme = fullUri.substring(0, Math.max(0, fullUri.indexOf(':')));
        for (Map.Entry<String, String> option : rawOptions(fullUri.substring(q + 1))) {
            String name = option.getKey();
            String value = option.getValue();
            if (!YamlLines.isPropertyKeyInSimpleSyntax(value)) {
                continue;
            }
            String key = YamlLines.propertyKeyOf(value);
            errors.add(linePrefix(optionLineMap.getOrDefault(name, uriLineIdx)) + scheme + ": " + name + "=" + value
                       + " is a Simple expression, which an endpoint option is not evaluated as: a property placeholder"
                       + " is written {{key}}, so "
                       + (uriForm ? name + "={{" + key + "}}" : name + ": \"{{" + key + "}}\""));
        }
    }

    /**
     * uri: cron with only a schedule under parameters: the required path option name is neither in the uri nor among
     * the parameters; camel run fails with "Option name is required when creating endpoint uri with syntax cron:name"
     * (CAMEL-24858). Says both places it can go.
     */
    static void checkRequiredPathOptions(
            List<String> errors, String fullUri, CamelCatalog catalog, int uriLineIdx, String eipName,
            boolean uriForm) {
        int colon = fullUri.indexOf(':');
        if (colon < 0 || fullUri.contains("{{") || !"from".equals(eipName) && !"to".equals(eipName)) {
            return; // only an endpoint that is created: an intercept pattern such as jms* names no destination
        }
        String scheme = fullUri.substring(0, colon);
        int q = fullUri.indexOf('?');
        String path = q >= 0 ? fullUri.substring(colon + 1, q) : fullUri.substring(colon + 1);
        if (path.startsWith("//") || !path.isEmpty()) {
            // a path is given: which path option it fills is the component's business; an explicit empty authority
            // (infinispan:// with a custom listener) is a choice, a bare scheme with the options under parameters is
            // the slip this catches
            return;
        }
        Set<String> given = new HashSet<>();
        if (q >= 0) {
            for (String pair : fullUri.substring(q + 1).split("&")) {
                given.add(pair.contains("=") ? pair.substring(0, pair.indexOf('=')) : pair);
            }
        }
        try {
            var model = catalog.componentModel(scheme);
            if (model == null) {
                return;
            }
            for (var option : model.getEndpointOptions()) {
                if (option.isRequired() && "path".equals(option.getKind()) && !given.contains(option.getName())) {
                    errors.add(linePrefix(uriLineIdx) + scheme + ": the required option '" + option.getName()
                               + "' is missing (the runtime says 'Option " + option.getName() + " is required'): write"
                               + (uriForm
                                       ? " it as the path of the uri, " + scheme + ":<" + option.getName() + ">"
                                       : " it in the uri, uri: " + scheme + ":<" + option.getName()
                                         + ">, or under parameters as " + option.getName() + ": <value>"));
                }
            }
        } catch (Exception e) {
            // ignore: a component the catalog does not know is reported elsewhere
        }
    }

    /** A wildcard such as *.txt as the regex .*\\.txt. */
    static String toRegex(String wildcard) {
        StringBuilder sb = new StringBuilder();
        for (char ch : wildcard.toCharArray()) {
            if (ch == '*') {
                sb.append(".*");
            } else if (ch == '?') {
                sb.append('.');
            } else if (".\\+()[]{}^$|".indexOf(ch) >= 0) {
                sb.append('\\').append(ch);
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    /**
     * Whether an option the catalog does not know is an entry of a map option, written name[key]:
     * additional-properties[transactional.id] on kafka is the key transactional.id of additionalProperties, which the
     * runtime binds as such.
     */
    static boolean isMapKey(CamelCatalog catalog, String scheme, String name) {
        int bracket = name.indexOf('[');
        if (bracket <= 0 || !name.endsWith("]")) {
            return false;
        }
        String base = name.substring(0, bracket);
        String camel = StringHelper.dashToCamelCase(base);
        try {
            var model = catalog.componentModel(scheme);
            if (model == null) {
                return false;
            }
            for (var option : model.getEndpointOptions()) {
                String prefix = option.getPrefix();
                if ((option.getName().equals(camel) && option.getJavaType() != null
                        && option.getJavaType().startsWith("java.util.Map"))
                        || (option.isMultiValue() && prefix != null
                                && (prefix.equals(base + ".") || prefix.equals(camel + ".")))) {
                    return true;
                }
            }
        } catch (Exception e) {
            // a component the catalog cannot read: say nothing rather than the wrong thing
            return true;
        }
        return false;
    }

    /**
     * What an endpoint takes, for an option written with the component's name: its syntax and required options, as "no
     * option is named after the component: write cron:name?schedule=...". Null when the catalog does not know it.
     */
    static String namedAfterComponent(CamelCatalog catalog, String scheme) {
        try {
            var model = catalog.componentModel(scheme);
            if (model == null || model.getSyntax() == null) {
                return null;
            }
            List<String> required = new ArrayList<>();
            for (var option : model.getEndpointOptions()) {
                if (option.isRequired() && "parameter".equals(option.getKind())) {
                    required.add(option.getName() + "=...");
                }
            }
            return "no option is named after the component: write " + model.getSyntax()
                   + (required.isEmpty() ? "" : "?" + String.join("&", required));
        } catch (Exception e) {
            return null;
        }
    }

    static void collectEndpointErrors(
            List<String> errors, EndpointValidationResult result, String scheme, CamelCatalog catalog,
            int uriLineIdx, Map<String, Integer> optionLineMap, String eipName, String fullUri, boolean uriForm,
            boolean dynamicUri) {
        if (result.getUnknown() != null && !"kamelet".equals(scheme)) {
            // the options of a kamelet: endpoint are the parameters of its template, which the catalog does not know
            for (String name : result.getUnknown()) {
                if (isMapKey(catalog, scheme, name)) {
                    continue;
                }
                if (dynamicUri && SIMPLE_FUNCTION.matcher(name).find()) {
                    // toD: file:out?${header.option}=Override: the name is known only when the message is sent
                    continue;
                }
                StringBuilder sb = new StringBuilder(scheme).append(": Unknown option '").append(name).append("'");
                String known = INVENTED_OPTIONS.get(scheme + ":" + name);
                // cron:cron?cron=0/10 * * * * ?: an option named after the component, for which the closest name
                // (cronService) is a fix that makes it worse; say what the endpoint takes instead (an entry of
                // INVENTED_OPTIONS for it says more, and is the one hint)
                String named = known == null && name.equals(scheme) ? namedAfterComponent(catalog, scheme) : null;
                // variableReceive under parameters: of a to: is a key of the to:, which the closest options of the
                // endpoint do not say
                String ofTheEip = known == null && named == null
                        ? optionOfTheEip(catalog, eipName, name, scheme, fullUri, uriForm, optionLineMap.containsKey(name))
                        : null;
                if (named != null) {
                    sb.append(" (").append(named).append(")");
                } else if (ofTheEip != null) {
                    sb.append(" (").append(ofTheEip).append(")");
                } else if (result.getUnknownSuggestions() != null) {
                    String[] suggestions = result.getUnknownSuggestions().get(name);
                    if (suggestions != null && suggestions.length > 0) {
                        sb.append(". Did you mean: ").append(Arrays.asList(suggestions));
                    }
                }
                if (known != null) {
                    sb.append(" (").append(known).append(")");
                }
                errors.add(linePrefix(optionLineMap.getOrDefault(name, uriLineIdx)) + sb);
            }
        }
        addInvalid(errors, result.getInvalidBoolean(), "boolean", scheme, uriLineIdx, optionLineMap);
        addInvalid(errors, result.getInvalidInteger(), "integer", scheme, uriLineIdx, optionLineMap);
        addInvalid(errors, result.getInvalidNumber(), "number", scheme, uriLineIdx, optionLineMap);
        if (result.getInvalidEnum() != null) {
            for (Map.Entry<String, String> entry : result.getInvalidEnum().entrySet()) {
                StringBuilder sb = new StringBuilder(scheme)
                        .append(": Invalid enum value '").append(entry.getValue())
                        .append("' for option '").append(entry.getKey()).append("'");
                if (result.getInvalidEnumChoices() != null) {
                    String[] choices = result.getInvalidEnumChoices().get(entry.getKey());
                    if (choices != null) {
                        sb.append(". Possible values: ").append(Arrays.asList(choices));
                    }
                }
                errors.add(linePrefix(optionLineMap.getOrDefault(entry.getKey(), uriLineIdx)) + sb);
            }
        }
        if (result.getNotConsumerOnly() != null) {
            for (String name : result.getNotConsumerOnly()) {
                errors.add(linePrefix(optionLineMap.getOrDefault(name, uriLineIdx))
                           + scheme + ": Option '" + name + "' is not applicable in consumer only mode (from: consumes;"
                           + " a producer option belongs on a to:)");
            }
        }
        if (result.getNotProducerOnly() != null) {
            for (String name : result.getNotProducerOnly()) {
                if ("exchangePattern".equals(name)) {
                    // a consumer option to the catalog, but a to reads it from the uri too (SendProcessor resolves the
                    // pattern from the url): to jms:queue:x?exchangePattern=InOut is a request-reply
                    continue;
                }
                errors.add(linePrefix(optionLineMap.getOrDefault(name, uriLineIdx))
                           + scheme + ": Option '" + name + "' is not applicable in producer only mode (to: sends to the"
                           + " endpoint, for " + scheme + ": it writes the body; to read from an endpoint in the middle of a"
                           + " route use the poll EIP, or pollEnrich, see camel_catalog_sample poll"
                           + ("file".equals(scheme)
                                   ? "; to read a data file the route needs, such as a lookup table: setVariable with"
                                     + " constant: resource:file:<path>"
                                   : "")
                           + ")");
            }
        }
    }

    /**
     * The words for an option of the EIP of the endpoint written as an option of the endpoint: variableReceive under
     * parameters: of a to: is a key of the to:, next to uri:. r27 connect-service-jms-request-reply step 2: told to
     * keep the message with variableReceive, a model put it (and pattern before it) under parameters:, and was told
     * only "jms: Unknown option 'variableReceive'". The options of the EIP are the ones the catalog has for it, uri
     * aside. Null when the EIP has no option of that name.
     */
    public static String optionOfTheEip(
            CamelCatalog catalog, String eipName, String name, String scheme, String fullUri, boolean uriForm,
            boolean underParameters) {
        if (eipName == null || "uri".equals(name)) {
            return null;
        }
        String eip = StringHelper.dashToCamelCase(eipName);
        EipModel model;
        try {
            model = catalog.eipModel(eip);
        } catch (Exception e) {
            return null;
        }
        if (model == null || model.getOptions().stream()
                .noneMatch(o -> name.equals(o.getName()) && "attribute".equals(o.getKind()))) {
            return null;
        }
        if (uriForm) {
            return name + " is an option of the " + eip + ", not of the " + scheme + " endpoint: set it on the " + eip
                   + ", not in the uri";
        }
        int q = queryStart(fullUri);
        String uri = q >= 0 ? fullUri.substring(0, q) : fullUri;
        if (uri.endsWith(":")) {
            uri = uri.substring(0, uri.length() - 1);
        }
        Matcher value = Pattern.compile("[?&]" + Pattern.quote(name) + "=([^&]*)").matcher(fullUri);
        String written = value.find() && !value.group(1).isEmpty() ? value.group(1) : "...";
        return name + " is a key of the " + eip + ":, next to uri:, not an option of the " + scheme + " endpoint: "
               + eip + ": {uri: " + (underParameters ? uri + ", parameters: {...}" : YamlLines.quoted(uri)) + ", " + name
               + ": " + written + "}";
    }

    static void addInvalid(
            List<String> errors, Map<String, String> invalid, String type, String scheme, int uriLineIdx,
            Map<String, Integer> optionLineMap) {
        if (invalid != null) {
            for (Map.Entry<String, String> entry : invalid.entrySet()) {
                errors.add(linePrefix(optionLineMap.getOrDefault(entry.getKey(), uriLineIdx))
                           + scheme + ": Invalid " + type + " value '" + entry.getValue() + "' for option '"
                           + entry.getKey() + "'");
            }
        }
    }

    public static String linePrefix(int lineIdx) {
        return "Line " + (lineIdx + 1) + ": ";
    }

}
