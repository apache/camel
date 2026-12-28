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
package org.apache.camel.telemetry.decorators;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.StreamCache;
import org.apache.camel.spi.InterceptSendToEndpoint;
import org.apache.camel.spi.PropertyConfigurerGetter;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.ExceptionHelper;
import org.apache.camel.support.http.HttpUtil;
import org.apache.camel.telemetry.Span;
import org.apache.camel.telemetry.StableConventionsSpan;
import org.apache.camel.telemetry.TagConstants;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.UnsafeUriCharactersEncoder;

/**
 * Sets the tags of an HTTP span as the stable
 * <a href="https://opentelemetry.io/docs/specs/semconv/http/http-spans/">OpenTelemetry semantic conventions for HTTP
 * spans</a> define them.
 */
final class StableHttpTags {

    private static final String SERVER = "SERVER";
    private static final String OTHER_METHOD = "_OTHER";
    // the methods the conventions list; another method would give the tag any number of values
    private static final Set<String> METHODS
            = Set.of("CONNECT", "DELETE", "GET", "HEAD", "OPTIONS", "PATCH", "POST", "PUT", "QUERY", "TRACE");

    // the user name and password in front of the host
    private static final Pattern USER_INFO = Pattern.compile("^(https?://)[^/?#]*@");

    // the scheme, host and port of a URL without a user name
    private static final Pattern HOST = Pattern.compile("^https?://(?:\\[[^\\]/?#@]*]|[^/?#@:]*)(?::\\d+)?(?=[/?#]|$)");
    private static final String ANY_HOST = "http://host";

    // the signatures and keys of signed URLs that the conventions list
    private static final Pattern SIGNED_URL_SECRETS = Pattern.compile(
            "([?&](?:X-Amz-Signature|X-Amz-Credential|X-Amz-Security-Token|AWSAccessKeyId|Signature|sig|X-Goog-Signature)=)[^&]*",
            Pattern.CASE_INSENSITIVE);

    // the names of the components whose producer is known here
    private static final String HTTP = "http";
    private static final String NETTY_HTTP = "netty-http";
    private static final String REST = "rest";
    private static final String UNDERTOW = "undertow";
    private static final String VERTX_HTTP = "vertx-http";

    // the messages of the consumers that use the servlet API: servlet and jetty, and platform-http on Spring Boot
    private static final Set<String> SERVLET_MESSAGES = Set.of("org.apache.camel.http.common.HttpMessage",
            "org.apache.camel.component.platform.http.springboot.PlatformHttpMessage");

    // the component does not wait for a response, or does not send one
    private static final Object NO_RESPONSE = new Object();

    private StableHttpTags() {
    }

    /**
     * The tags of the request.
     */
    static void start(StableConventionsSpan span, Exchange exchange, Endpoint endpoint, AbstractHttpSpanDecorator decorator) {
        Message in = exchange.getIn();
        while (endpoint instanceof InterceptSendToEndpoint intercepted) {
            endpoint = intercepted.getOriginalEndpoint();
        }
        // from the component, as the endpoint URI (and with it the decorator) of undertow is that of the http component
        String component = endpoint.getComponent() != null ? endpoint.getComponent().getDefaultName() : null;
        boolean response = !NETTY_HTTP.equals(component) || !Boolean.FALSE.equals(getOption(endpoint, "sync"));
        if (SERVER.equals(span.getKind())) {
            // not from the query of the request, which can have any parameters
            String method = in.getHeader(Exchange.HTTP_METHOD, String.class);
            setMethod(span, method != null ? method : decorator.getHttpMethod(exchange, endpoint));
            setServerUrl(span, in);
            span.setState(response ? SERVLET_MESSAGES.contains(in.getClass().getName()) : NO_RESPONSE);
            return;
        }

        String address = AbstractHttpSpanDecorator.getHttpAddress(endpoint);
        String url = address != null ? getClientUrl(in, endpoint, component, address) : null;
        String method = getClientMethod(in, endpoint, component, address, url);
        setMethod(span, method != null ? method : decorator.getHttpMethod(exchange, endpoint));
        if (url != null) {
            span.setTag(TagConstants.URL_FULL, sanitize(url));
        }
        // to know at the end whether the header is that of an earlier call
        span.setState(response ? exchange.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE) : NO_RESPONSE);
    }

    /**
     * The tags of the response.
     */
    static void end(StableConventionsSpan span, Exchange exchange) {
        if (span.getState() == NO_RESPONSE) {
            return;
        }
        Integer code
                = SERVER.equals(span.getKind()) ? getServerStatusCode(span, exchange) : getClientStatusCode(span, exchange);
        if (code != null) {
            span.setTag(TagConstants.HTTP_RESPONSE_STATUS_CODE, code.longValue());
        }
    }

    private static void setMethod(Span span, String method) {
        if (method == null) {
            return;
        }
        String known = method.toUpperCase(Locale.ENGLISH);
        if (!METHODS.contains(known)) {
            known = OTHER_METHOD;
        }
        span.setTag(TagConstants.HTTP_REQUEST_METHOD, known);
        if (!known.equals(method)) {
            span.setTag(TagConstants.HTTP_REQUEST_METHOD_ORIGINAL, method);
        }
    }

    /**
     * The status code that the HTTP consumers send by default, also when the route has not set one.
     */
    private static Integer getServerStatusCode(StableConventionsSpan span, Exchange exchange) {
        if (exchange.getException() != null && Boolean.TRUE.equals(span.getState())) {
            // these consumers do not use the header when the route has failed
            return exchange.getException() instanceof TimeoutException ? 504 : 500;
        }
        return HttpUtil.determineResponseCode(exchange, exchange.getMessage().getBody());
    }

    private static Integer getClientStatusCode(StableConventionsSpan span, Exchange exchange) {
        Object header = exchange.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE);
        if (exchange.getException() != null && header == span.getState()) {
            // still the same object, so the call has not set the header, and it can be that of an earlier call
            return ExceptionHelper.getHttpResponseCode(exchange.getException());
        }
        return exchange.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE, Integer.class);
    }

    /**
     * The method that the producer of the component uses.
     *
     * @return the method, or <tt>null</tt> when the producer is not known
     */
    private static String getClientMethod(Message in, Endpoint endpoint, String component, String address, String url) {
        if (component == null) {
            return null;
        }
        boolean query;
        switch (component) {
            case REST:
                // rest://delete:orders
                String method = StringHelper.between(endpoint.getEndpointUri(), "://", ":");
                return method != null ? method.toUpperCase(Locale.ENGLISH) : null;
            case NETTY_HTTP:
                query = false;
                break;
            case VERTX_HTTP:
                query = URISupport.extractQuery(url) != null;
                break;
            case HTTP, UNDERTOW:
                query = hasQuery(in, endpoint, address);
                break;
            default:
                return null;
        }
        Object method = getOption(endpoint, "httpMethod");
        if (method == null && !isOptionEnabled(endpoint, "skipControlHeaders")) {
            method = in.getHeader(Exchange.HTTP_METHOD, String.class);
        }
        if (method != null) {
            // vertx-http sends it as it is
            return VERTX_HTTP.equals(component) ? method.toString() : method.toString().toUpperCase(Locale.ENGLISH);
        }
        Object body = in.getBody();
        // only camel-http looks into the body
        boolean payload = body instanceof StreamCache cache && HTTP.equals(component) ? cache.length() > 0 : body != null;
        return payload && !query ? AbstractHttpSpanDecorator.POST_METHOD : AbstractHttpSpanDecorator.GET_METHOD;
    }

    private static boolean hasQuery(Message in, Endpoint endpoint, String address) {
        String query = null;
        if (!isOptionEnabled(endpoint, "skipControlHeaders")) {
            String uri = in.getHeader(Exchange.HTTP_URI, String.class);
            query = uri != null ? URISupport.extractQuery(uri) : in.getHeader(Exchange.HTTP_QUERY, String.class);
        }
        return query != null || URISupport.extractQuery(address) != null;
    }

    /**
     * The URL that is called: the address of the endpoint or of the <tt>CamelHttpUri</tt> header, with the path and
     * query of the headers. Not all producers use the same headers. The <tt>CamelHttpUrl</tt> header is not used: it is
     * the URL of the request that the route has received.
     */
    private static String getClientUrl(Message in, Endpoint endpoint, String component, String address) {
        if (isOptionEnabled(endpoint, "skipControlHeaders")) {
            return UnsafeUriCharactersEncoder.encodeHttpURI(address);
        }
        boolean undertow = UNDERTOW.equals(component);
        boolean vertx = VERTX_HTTP.equals(component);
        String url = in.getHeader(Exchange.REST_HTTP_URI, String.class);
        if (url == null && !undertow && !NETTY_HTTP.equals(component) && !isOptionEnabled(endpoint, "bridgeEndpoint")) {
            url = in.getHeader(Exchange.HTTP_URI, String.class);
        }
        if (!AbstractHttpSpanDecorator.isHttpAddress(url)) {
            url = address;
        }
        String query = in.getHeader(Exchange.REST_HTTP_QUERY, String.class);
        if (query == null && !undertow && !vertx) {
            query = in.getHeader(Exchange.HTTP_RAW_QUERY, String.class);
        }
        if (query == null) {
            query = in.getHeader(Exchange.HTTP_QUERY, String.class);
        }
        String path = in.getHeader(Exchange.HTTP_PATH, String.class);
        if (query == null && !vertx) {
            query = URISupport.extractQuery(address);
        }
        if (query == null) {
            query = URISupport.extractQuery(url);
        }
        if (query == null && path != null) {
            query = URISupport.extractQuery(path);
        }
        if (query == null) {
            query = URISupport.extractQuery(address);
        }
        url = URISupport.stripQuery(url);
        if (path != null && !path.isEmpty() && !((undertow || vertx) && "/".equals(path))) {
            path = URISupport.stripQuery(path);
            url = (url.endsWith("/") ? url : url + "/") + (path.startsWith("/") ? path.substring(1) : path);
        }
        return UnsafeUriCharactersEncoder.encodeHttpURI(withQuery(url, query));
    }

    /**
     * The scheme, path and query of the request that was received. They are not set when the message has no request
     * URL.
     */
    private static void setServerUrl(Span span, Message in) {
        String url = in.getHeader(Exchange.HTTP_URL, String.class);
        if (url == null) {
            // the path without the scheme and the host
            url = in.getHeader(Exchange.HTTP_URI, String.class);
        }
        if (url == null) {
            return;
        }
        String query = in.getHeader(Exchange.HTTP_RAW_QUERY, String.class);
        if (query == null) {
            query = URISupport.extractQuery(url);
        }
        if (query == null) {
            query = in.getHeader(Exchange.HTTP_QUERY, String.class);
        }
        // sanitized as a whole, as the parts alone are not recognized
        url = sanitize(withQuery(URISupport.stripQuery(url), query));
        query = URISupport.extractQuery(url);
        String path = URISupport.stripQuery(url);
        if (AbstractHttpSpanDecorator.isHttpAddress(path)) {
            int host = path.indexOf("://") + 3;
            int slash = path.indexOf('/', host);
            span.setTag(TagConstants.URL_SCHEME, path.substring(0, host - 3));
            path = slash == -1 ? "/" : path.substring(slash);
        }
        span.setTag(TagConstants.URL_PATH, path);
        if (query != null && !query.isEmpty()) {
            span.setTag(TagConstants.URL_QUERY, query);
        }
    }

    private static boolean isOptionEnabled(Endpoint endpoint, String name) {
        return Boolean.TRUE.equals(getOption(endpoint, name));
    }

    /**
     * The value of an option of the endpoint, from the endpoint URI or set in another way (such as on the component).
     *
     * @return the value, or <tt>null</tt> when it is not set or when the endpoint does not have the option
     */
    private static Object getOption(Endpoint endpoint, String name) {
        return endpoint instanceof DefaultEndpoint defaultEndpoint && defaultEndpoint.getComponent() != null
                && defaultEndpoint.getComponent().getEndpointPropertyConfigurer() instanceof PropertyConfigurerGetter getter
                        ? getter.getOptionValue(endpoint, name, true) : null;
    }

    private static String withQuery(String url, String query) {
        return query == null || query.isEmpty() ? url : url + "?" + query;
    }

    private static String sanitize(String url) {
        Matcher host = HOST.matcher(url);
        if (host.find()) {
            // without the port, as the text between it and an at-sign in the path would be taken for a password
            String answer = maskSecrets(ANY_HOST + url.substring(host.end()));
            return host.group() + answer.substring(ANY_HOST.length());
        }
        // before the query, as the password can look like a query parameter, and after it for a password with a slash
        return maskUserInfo(maskSecrets(maskUserInfo(url)));
    }

    private static String maskUserInfo(String url) {
        return USER_INFO.matcher(url).replaceFirst("$1xxxxxx:xxxxxx@");
    }

    private static String maskSecrets(String url) {
        return SIGNED_URL_SECRETS.matcher(URISupport.sanitizeUri(url)).replaceAll("$1xxxxxx");
    }

}
