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
package org.apache.camel.component.sql;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.Processor;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.spi.annotations.SendDynamic;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.support.LanguageSupport;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.support.component.SendDynamicAwareSupport;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.UnsafeUriCharactersEncoder;

/**
 * The query of a sql endpoint in a dynamic uri (toD, enrich and wireTap with a dynamic uri).
 * <p>
 * The expression parameters of the query (<tt>:#${...}</tt>, <tt>:#$simple{...}</tt> and <tt>:#in:${...}</tt>) keep the
 * text that is written in the route, and the producer binds their values for each message, as with a static uri. The
 * rest of the uri is computed from the message as before. An expression parameter that is not in the uri as written in
 * the route, and only comes up in the computed uri, is rejected. Named parameters (<tt>:#name</tt>) in the computed uri
 * are allowed.
 */
@SendDynamic("sql")
public class SqlSendDynamicAware extends SendDynamicAwareSupport {

    // an expression parameter as written in the route, with the same syntax as the producer parses
    private static final Pattern TEMPLATE_PARAMETER = Pattern.compile(":#(?:in:)?\\$(?:simple)?\\{[^}]+}");
    // the start of an expression parameter in a query where the placeholder is replaced with ?
    private static final Pattern EXPRESSION_PARAMETER = Pattern.compile(":\\?(?:in:)?\\$(?:simple)?\\{");
    private static final String DEFAULT_PLACEHOLDER = "#";

    // the text that stands for an expression parameter while the rest of the uri is computed
    private final String marker = "CamelSqlParameter" + UUID.randomUUID().toString().replace("-", "");
    private final Pattern markerPattern = Pattern.compile(Pattern.quote(marker) + "(\\d{1,9})_");
    private String prefix;
    private volatile Template template;

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        prefix = getScheme() + ":";
    }

    @Override
    public boolean isLenientProperties() {
        return false;
    }

    @Override
    public DynamicAwareEntry prepare(Exchange exchange, String uri, String originalUri) throws Exception {
        return new DynamicAwareEntry(uri, originalUri, Map.of(), null);
    }

    @Override
    public String resolveStaticUri(Exchange exchange, DynamicAwareEntry entry) throws Exception {
        Template t = template(entry.getOriginalUri());
        if (!t.resource()) {
            checkQueryResource(entry.getUri());
        }
        if (t.expression() == null) {
            // the uri as written in the route has no expression parameters, so the computed uri is used as is
            checkExpressionParameters(entry.getUri());
            return null;
        }
        // compute the uri without the expression parameters, and put them back as written in the route
        String computed = t.expression().evaluate(exchange, String.class);
        if (computed == null) {
            checkExpressionParameters(entry.getUri());
            return null;
        }
        computed = computed.trim();
        checkExpressionParameters(computed);
        Matcher matcher = markerPattern.matcher(computed);
        StringBuilder sb = new StringBuilder(computed.length());
        while (matcher.find()) {
            int index = Integer.parseInt(matcher.group(1));
            String parameter = index < t.parameters().size() ? t.parameters().get(index) : matcher.group();
            matcher.appendReplacement(sb, Matcher.quoteReplacement(parameter));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    @Override
    public Processor createPreProcessor(Exchange exchange, DynamicAwareEntry entry) throws Exception {
        return null;
    }

    @Override
    public Processor createPostProcessor(Exchange exchange, DynamicAwareEntry entry) throws Exception {
        return null;
    }

    private Template template(String originalUri) {
        Template answer = template;
        if (answer == null || !answer.uri().equals(originalUri)) {
            answer = createTemplate(originalUri);
            template = answer;
        }
        return answer;
    }

    private Template createTemplate(String originalUri) {
        String text = EndpointHelper.resolveEndpointUriPropertyPlaceholders(getCamelContext(), originalUri);
        List<String> parameters = new ArrayList<>();
        Matcher matcher = TEMPLATE_PARAMETER.matcher(text);
        StringBuilder sb = new StringBuilder(text.length());
        while (matcher.find()) {
            matcher.appendReplacement(sb, Matcher.quoteReplacement(marker + parameters.size() + "_"));
            parameters.add(matcher.group());
        }
        matcher.appendTail(sb);
        Expression expression = null;
        if (!parameters.isEmpty()) {
            String masked = sb.toString();
            String language = LanguageSupport.hasSimpleFunction(masked) ? "simple" : "constant";
            expression = getCamelContext().resolveLanguage(language).createExpression(masked);
            expression.init(getCamelContext());
        }
        return new Template(originalUri, parameters, expression, ResourceHelper.hasScheme(queryOf(text)));
    }

    /**
     * Rejects a computed uri whose query loads the SQL from a resource (file:, classpath:, http:, ref:, bean: ...) when
     * the query as written in the route does not, in the text as it is and as the endpoint decodes it.
     */
    private void checkQueryResource(String uri) {
        if (uri != null && (ResourceHelper.hasScheme(queryOf(uri)) || ResourceHelper.hasScheme(queryOf(decode(uri))))) {
            throw new ResolveEndpointFailedException(
                    uri, "The query is loaded from a resource that is not in the uri as written in the route."
                         + " The resource of the query of a dynamic sql uri must be written in the route");
        }
    }

    /**
     * The query of a sql uri: the text after the scheme, up to the options.
     */
    private String queryOf(String uri) {
        String text = uri;
        if (text.startsWith(prefix)) {
            text = text.substring(prefix.length());
        }
        if (text.startsWith("//")) {
            text = text.substring(2);
        }
        int pos = text.indexOf('?');
        if (pos >= 0) {
            text = text.substring(0, pos);
        }
        return text.stripLeading();
    }

    /**
     * Rejects a computed uri with an expression parameter in it, in the text as it is and as the endpoint decodes it.
     */
    private static void checkExpressionParameters(String uri) {
        if (uri != null && (hasExpressionParameter(uri) || hasExpressionParameter(decode(uri)))) {
            throw new ResolveEndpointFailedException(
                    uri, "The query has an expression parameter that is not in the uri as written in the route."
                         + " The expression parameters of a dynamic sql uri must be written in the route");
        }
    }

    private static boolean hasExpressionParameter(String text) {
        if (EXPRESSION_PARAMETER.matcher(text.replace(DEFAULT_PLACEHOLDER, "?")).find()) {
            return true;
        }
        // the endpoint replaces its placeholder with ? in the query (a regular expression, as String.replaceAll)
        String placeholder = placeholder(text);
        if (placeholder != null && !DEFAULT_PLACEHOLDER.equals(placeholder)) {
            try {
                return EXPRESSION_PARAMETER.matcher(text.replaceAll(placeholder, "?")).find();
            } catch (PatternSyntaxException e) {
                // the endpoint cannot be created with this placeholder either
                return false;
            }
        }
        return false;
    }

    private static String placeholder(String text) {
        try {
            Object value = URISupport.parseQuery(URISupport.extractQuery(text)).get("placeholder");
            return value != null ? value.toString() : null;
        } catch (URISyntaxException e) {
            return null;
        }
    }

    private static String decode(String uri) {
        try {
            String ssp = new URI(UnsafeUriCharactersEncoder.encode(uri)).getSchemeSpecificPart();
            return ssp != null ? ssp : uri;
        } catch (URISyntaxException e) {
            return uri;
        }
    }

    private record Template(String uri, List<String> parameters, Expression expression, boolean resource) {
    }
}
