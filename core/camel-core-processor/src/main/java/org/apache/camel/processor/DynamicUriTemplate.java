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
package org.apache.camel.processor;

import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.CamelContext;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.spi.EndpointUriFactory;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.util.URISupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The uri template of a dynamic endpoint (toD, enrich, pollEnrich and wireTap with a dynamic uri), for an endpoint that
 * evaluates some of its options as an expression for each message (see
 * {@link EndpointUriFactory#expressionPropertyNames()}).
 * <p>
 * Such an option keeps the text that is written in the uri template, so the endpoint evaluates the template once, as
 * with a static uri, and a value taken from the message is used as it is. Such an option that the uri template does not
 * have (it is only in the computed uri) is rejected.
 * <p>
 * An option that only the producer evaluates (see {@link EndpointUriFactory#producerExpressionPropertyNames()}) is not
 * such an option for poll and pollEnrich, which use a consumer: it gets the computed value.
 */
final class DynamicUriTemplate {

    private static final Logger LOG = LoggerFactory.getLogger(DynamicUriTemplate.class);

    private final String uri;
    private final String scheme;
    private final String path;
    private final PathSyntax pathSyntax;
    private final Map<String, Object> parameters;
    private final Set<String> expressionNames;

    private DynamicUriTemplate(String uri, String scheme, String path, PathSyntax pathSyntax, Map<String, Object> parameters,
                               Set<String> expressionNames) {
        this.uri = uri;
        this.scheme = scheme;
        this.path = path;
        this.pathSyntax = pathSyntax;
        this.parameters = parameters;
        this.expressionNames = expressionNames;
    }

    /**
     * Creates the uri template of the given dynamic uri.
     *
     * @param  context  the camel context
     * @param  uri      the dynamic uri as written in the route
     * @param  producer whether the uri is for a producer (and not a consumer, such as with pollEnrich); the path
     *                  options that are evaluated for each message are producer options, so the path is only kept for a
     *                  producer, and so are the options that only the producer evaluates
     * @return          the template, or <tt>null</tt> if the endpoint has no option that its producer (or consumer)
     *                  evaluates as an expression, or the scheme of the uri is not known before it is computed, or it
     *                  has no uri factory, such as the name of a second component that Camel has not created yet
     */
    static DynamicUriTemplate create(CamelContext context, String uri, boolean producer) {
        if (uri == null || uri.startsWith("language:")) {
            return null;
        }
        try {
            String text = EndpointHelper.resolveEndpointUriPropertyPlaceholders(context, uri.trim());
            String scheme = ExchangeHelper.resolveScheme(text);
            if (scheme == null || scheme.isEmpty() || !isPlainScheme(scheme)) {
                return null;
            }
            EndpointUriFactory factory = ProcessorHelper.findByComponentName(context, scheme,
                    context.getCamelContextExtension()::getEndpointUriFactory);
            if (factory == null) {
                return null;
            }
            Set<String> expressionNames = factory.expressionPropertyNames();
            if (!producer && !factory.producerExpressionPropertyNames().isEmpty()) {
                // a consumer does not evaluate these options, so it must be given the computed value
                expressionNames = new HashSet<>(expressionNames);
                expressionNames.removeAll(factory.producerExpressionPropertyNames());
            }
            if (expressionNames.isEmpty()) {
                return null;
            }
            int pos = indexOfQuery(text);
            String path = null;
            PathSyntax pathSyntax = null;
            if (producer && factory.expressionPathSyntax() != null) {
                path = text.substring(scheme.length() + 1, pos != -1 ? pos : text.length());
                pathSyntax = PathSyntax.parse(factory.expressionPathSyntax());
            }
            Map<String, Object> parameters = pos != -1
                    ? URISupport.parseQuery(text.substring(pos + 1), true, true)
                    : Map.of();
            return new DynamicUriTemplate(text, scheme, path, pathSyntax, parameters, expressionNames);
        } catch (Exception e) {
            LOG.debug("Cannot parse the dynamic uri: {} as an uri template due to: {}. This exception is ignored.",
                    URISupport.sanitizeUri(uri), e.getMessage(), e);
            return null;
        }
    }

    /**
     * The uri as written in the route, with its property placeholders resolved.
     */
    String getResolvedUri() {
        return uri;
    }

    /**
     * Puts the text of the uri template back into the options that the endpoint evaluates as an expression.
     *
     * @param  computed                       the uri computed from the message
     * @return                                the uri to use
     * @throws ResolveEndpointFailedException if the computed uri has such an option that the template does not have
     */
    String apply(String computed) throws URISyntaxException {
        if (computed.equals(uri) || !computed.startsWith(scheme + ":")) {
            // the same as the template, or another endpoint than the template
            return computed;
        }
        boolean changed = false;
        int pos = computed.indexOf('?');
        String computedPath = computed.substring(scheme.length() + 1, pos != -1 ? pos : computed.length());
        if (path != null && !path.equals(computedPath)) {
            computedPath = restorePath(computedPath);
            changed = true;
        }
        Map<String, Object> computedParameters = pos != -1
                ? URISupport.parseQuery(computed.substring(pos + 1), true, true)
                : Map.of();
        for (Map.Entry<String, Object> entry : computedParameters.entrySet()) {
            String key = entry.getKey();
            if (isExpression(key)) {
                Object value = parameters.get(key);
                if (value == null) {
                    throw new ResolveEndpointFailedException(
                            computed, "The option " + key + " is evaluated by the " + scheme
                                      + " endpoint for each message, and must be in the uri as written in the route");
                }
                if (!value.equals(entry.getValue())) {
                    entry.setValue(value);
                    changed = true;
                }
            }
        }
        if (!changed) {
            return computed;
        }
        StringBuilder sb = new StringBuilder(computed.length());
        sb.append(scheme).append(':').append(computedPath);
        char separator = '?';
        for (Map.Entry<String, Object> entry : computedParameters.entrySet()) {
            // the values are raw (as in the uri), so they are appended as they are
            List<?> values = entry.getValue() instanceof List<?> list ? list : List.of(entry.getValue());
            for (Object value : values) {
                sb.append(separator).append(entry.getKey()).append('=').append(value);
                separator = '&';
            }
        }
        return sb.toString();
    }

    /**
     * The path to use: the path properties that the endpoint evaluates as an expression keep the text of the uri
     * template, and the other path properties (such as the meter type of micrometer) are taken from the computed uri.
     * If the paths cannot be split by the syntax of the endpoint, the path of the uri template is used as a whole.
     */
    private String restorePath(String computedPath) {
        if (pathSyntax == null) {
            return path;
        }
        List<String> template = pathSyntax.split(path);
        List<String> computed = pathSyntax.split(computedPath);
        if (template == null || computed == null) {
            return path;
        }
        List<String> segments = new ArrayList<>(computed.size());
        for (int i = 0; i < computed.size(); i++) {
            segments.add(expressionNames.contains(pathSyntax.names.get(i)) ? template.get(i) : computed.get(i));
        }
        return pathSyntax.join(segments);
    }

    private boolean isExpression(String key) {
        if (expressionNames.contains(key)) {
            return true;
        }
        for (String name : expressionNames) {
            // a multi-valued option, by its prefix
            if (name.endsWith(".") && key.startsWith(name)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isPlainScheme(String scheme) {
        for (int i = 0; i < scheme.length(); i++) {
            char ch = scheme.charAt(i);
            if (!Character.isLetterOrDigit(ch) && ch != '-' && ch != '+' && ch != '.' && ch != '_') {
                return false;
            }
        }
        return true;
    }

    /**
     * The index of the ? sign that starts the query of the uri template, which is not inside an expression such as
     * <tt>${header.name?.trim()}</tt>.
     */
    private static int indexOfQuery(String uri) {
        int depth = 0;
        for (int i = 0; i < uri.length(); i++) {
            char ch = uri.charAt(i);
            if (ch == '{') {
                depth++;
            } else if (ch == '}' && depth > 0) {
                depth--;
            } else if (ch == '?' && depth == 0) {
                return i;
            }
        }
        return -1;
    }

    /**
     * The syntax of the path of an endpoint uri, such as <tt>:metricsType:metricsName</tt> or
     * <tt>://bucketNameOrArn</tt>: the names of the path properties, and the delimiters before and between them. The
     * last path property takes the rest of the path.
     */
    static final class PathSyntax {

        private final String prefix;
        private final List<String> names;
        private final List<String> delimiters;

        private PathSyntax(String prefix, List<String> names, List<String> delimiters) {
            this.prefix = prefix;
            this.names = names;
            this.delimiters = delimiters;
        }

        static PathSyntax parse(String syntax) {
            // the path of a uri starts after the colon of the scheme
            String text = syntax.startsWith(":") ? syntax.substring(1) : syntax;
            List<String> names = new ArrayList<>();
            List<String> delimiters = new ArrayList<>();
            StringBuilder prefix = new StringBuilder();
            StringBuilder name = new StringBuilder();
            StringBuilder delimiter = new StringBuilder();
            for (int i = 0; i < text.length(); i++) {
                char ch = text.charAt(i);
                if (Character.isLetterOrDigit(ch) || ch == '_') {
                    if (!delimiter.isEmpty()) {
                        delimiters.add(delimiter.toString());
                        delimiter.setLength(0);
                    }
                    name.append(ch);
                } else if (names.isEmpty() && name.isEmpty()) {
                    prefix.append(ch);
                } else {
                    if (!name.isEmpty()) {
                        names.add(name.toString());
                        name.setLength(0);
                    }
                    delimiter.append(ch);
                }
            }
            if (!name.isEmpty()) {
                names.add(name.toString());
            }
            return names.isEmpty() || delimiters.size() != names.size() - 1
                    ? null : new PathSyntax(prefix.toString(), names, delimiters);
        }

        /**
         * Splits a path into the values of its path properties, or returns <tt>null</tt> if the path does not match the
         * syntax. A delimiter inside an expression, such as the colon of <tt>${date:now}</tt>, does not split.
         */
        List<String> split(String path) {
            if (!path.startsWith(prefix)) {
                return null;
            }
            List<String> answer = new ArrayList<>(names.size());
            int pos = prefix.length();
            for (String delimiter : delimiters) {
                int end = indexOf(path, delimiter, pos);
                if (end == -1) {
                    return null;
                }
                answer.add(path.substring(pos, end));
                pos = end + delimiter.length();
            }
            answer.add(path.substring(pos));
            return answer;
        }

        String join(List<String> segments) {
            StringBuilder sb = new StringBuilder(prefix);
            for (int i = 0; i < segments.size(); i++) {
                if (i > 0) {
                    sb.append(delimiters.get(i - 1));
                }
                sb.append(segments.get(i));
            }
            return sb.toString();
        }

        private static int indexOf(String text, String delimiter, int from) {
            int depth = 0;
            for (int i = from; i < text.length(); i++) {
                char ch = text.charAt(i);
                if (ch == '{') {
                    depth++;
                } else if (ch == '}' && depth > 0) {
                    depth--;
                } else if (depth == 0 && text.startsWith(delimiter, i)) {
                    return i;
                }
            }
            return -1;
        }
    }
}
