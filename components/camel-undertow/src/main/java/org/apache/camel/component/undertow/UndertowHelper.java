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
package org.apache.camel.component.undertow;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.util.Map;

import io.undertow.util.HttpString;
import io.undertow.util.Methods;
import org.apache.camel.Exchange;
import org.apache.camel.TypeConverter;
import org.apache.camel.support.BodyFacts;
import org.apache.camel.util.CollectionHelper;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.UnsafeUriCharactersEncoder;

/**
 * Helper class for useful methods used all over the component
 */
public final class UndertowHelper {

    private UndertowHelper() {
    }

    /**
     * Creates the URL to invoke.
     *
     * @param  exchange the exchange
     * @param  endpoint the endpoint
     * @return          the URL to invoke
     */
    public static String createURL(Exchange exchange, UndertowEndpoint endpoint) {
        // rest producer may provide an override url to be used which we should discard if using (hence the remove)
        String uri = (String) exchange.getIn().removeHeader(UndertowConstants.REST_HTTP_URI);
        if (uri == null) {
            uri = endpoint.getHttpURI().toASCIIString();
        }

        // NOTE: property placeholders are resolved at build time on the endpoint uri written in the route,
        // never on the message-supplied override headers (see CAMEL-24282 / CAMEL-24418)

        // append HTTP_PATH to HTTP_URI if it is provided in the header
        String path = exchange.getIn().getHeader(UndertowConstants.HTTP_PATH, String.class);
        // NOW the HTTP_PATH is just related path, we don't need to trim it
        if (path != null) {
            if (path.startsWith("/")) {
                path = path.substring(1);
            }
            if (!path.isEmpty()) {
                // insert the path before the query of the uri, if it has one (as camel-http does)
                int idx = uri.indexOf('?');
                String base = idx == -1 ? uri : uri.substring(0, idx);
                String query = idx == -1 ? "" : uri.substring(idx);
                // make sure that there is exactly one "/" between HTTP_URI and
                // HTTP_PATH
                if (!base.endsWith("/")) {
                    base = base + "/";
                }
                uri = base + path + query;
            }
        }

        // ensure uri is encoded to be valid
        uri = UnsafeUriCharactersEncoder.encodeHttpURI(uri);

        return uri;
    }

    /**
     * Creates the URI to invoke.
     *
     * @param  exchange the exchange
     * @param  url      the url to invoke
     * @param  endpoint the endpoint
     * @return          the URI to invoke
     */
    public static URI createURI(Exchange exchange, String url, UndertowEndpoint endpoint) throws URISyntaxException {
        URI uri = new URI(url);
        // rest producer may provide an override query string to be used which we should discard if using (hence the remove)
        String queryString = (String) exchange.getIn().removeHeader(UndertowConstants.REST_HTTP_QUERY);
        // is a query string provided in the endpoint URI or in a header (header overrules endpoint)
        if (queryString == null) {
            queryString = exchange.getIn().getHeader(UndertowConstants.HTTP_QUERY, String.class);
        }
        if (queryString == null) {
            queryString = endpoint.getHttpURI().getRawQuery();
        }
        // We should user the query string from the HTTP_URI header
        if (queryString == null) {
            queryString = uri.getRawQuery();
        }
        if (queryString != null) {
            // need to encode query string
            queryString = UnsafeUriCharactersEncoder.encodeHttpURI(queryString);
            uri = URISupport.createURIWithQuery(uri, queryString);
        }
        return uri;
    }

    /**
     * Returns the path and query to write on the HTTP request line, keeping every percent-encoded character as it is
     * (for example {@code %2F} in the path or {@code %26} in a query value). The producer transmits the request target
     * raw, as the other Camel HTTP producers do ({@code camel-http}, {@code camel-netty-http}, {@code camel-vertx-http}
     * all send the raw path and query), so a reserved character that was encoded to keep it as a value is not written
     * as a path or query separator. An empty path becomes {@code /}.
     *
     * @param  uri the URI to invoke
     * @return     the raw path and query, such as {@code /path?a=b%26c}
     */
    public static String rawPathAndQueryOf(URI uri) {
        final String path = uri.getRawPath();

        String pathAndQuery = path;
        if (ObjectHelper.isEmpty(path)) {
            pathAndQuery = "/";
        }

        final String query = uri.getRawQuery();
        if (ObjectHelper.isNotEmpty(query)) {
            pathAndQuery += "?" + query;
        }

        return pathAndQuery;
    }

    public static void appendHeader(Map<String, Object> headers, String key, Object value) {
        CollectionHelper.appendEntry(headers, key, value);
    }

    /**
     * Creates the HttpMethod to use to call the remote server, often either its GET or POST.
     */
    public static HttpString createMethod(Exchange exchange, UndertowEndpoint endpoint, boolean hasPayload)
            throws URISyntaxException {
        // is a query string provided in the endpoint URI or in a header (header
        // overrules endpoint)
        String queryString = exchange.getIn().getHeader(UndertowConstants.HTTP_QUERY, String.class);
        // We need also check the HTTP_URI header query part
        String uriString = exchange.getIn().getHeader(UndertowConstants.HTTP_URI, String.class);
        // NOTE: property placeholders are resolved at build time on the endpoint uri written in the route,
        // never on this header value, which carries message content (see CAMEL-24282 / CAMEL-24418)
        if (uriString != null) {
            URI uri = new URI(uriString);
            queryString = uri.getQuery();
        }
        if (queryString == null) {
            queryString = endpoint.getHttpURI().getRawQuery();
        }

        // compute what method to use either GET or POST
        HttpString answer;
        String m = exchange.getIn().getHeader(UndertowConstants.HTTP_METHOD, String.class);
        if (m != null) {
            // always use what end-user provides in a header
            // must be in upper case
            m = m.toUpperCase();
            answer = new HttpString(m);
        } else if (queryString != null) {
            // if a query string is provided then use GET
            answer = Methods.GET;
        } else {
            // fallback to POST if we have payload, otherwise GET
            answer = hasPayload ? Methods.POST : Methods.GET;
        }

        return answer;
    }

    /**
     * Rejects a value that cannot be written to the HTTP request line or a header line as it is. The Undertow client
     * writes each character of the request path, query and header values as a single byte without any validation, so a
     * CR or LF would break the request into further lines or headers, and a character above {@code 0xFF} is narrowed to
     * a single, different byte (for example {@code U+010A} would be written as {@code LF}). A control character, a
     * {@code DEL} or a character above {@code 0xFF} is therefore refused; {@code SP} and {@code HTAB}, which do not
     * change the framing, are allowed.
     *
     * @param  what                     a short description of the value, used in the error message
     * @param  value                    the value to check, may be {@code null}
     * @throws IllegalArgumentException if the value holds a character that cannot be written as it is
     */
    public static void checkWriteable(String what, String value) {
        if (value == null) {
            return;
        }
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch > 0xFF || ch == 0x7F || (ch < 0x20 && ch != '\t')) {
                throw new IllegalArgumentException(
                        "Illegal character 0x" + Integer.toHexString(ch) + " in " + what);
            }
        }
    }

    public static URI makeHttpURI(String httpURI) {
        return makeHttpURI(
                URI.create(UnsafeUriCharactersEncoder.encodeHttpURI(httpURI)));
    }

    public static URI makeHttpURI(URI httpURI) {
        if (ObjectHelper.isEmpty(httpURI.getPath())) {
            try {
                return new URI(
                        httpURI.getScheme(),
                        httpURI.getUserInfo(),
                        httpURI.getHost(),
                        httpURI.getPort(),
                        "/",
                        httpURI.getQuery(),
                        httpURI.getFragment());
            } catch (URISyntaxException e) {
                throw new IllegalArgumentException(e);
            }
        } else {
            return httpURI;
        }
    }

    /**
     * Encodes a String body to send over HTTP in the charset that the Content-Type of the message declares, so that the
     * bytes match the header.
     *
     * @param  body        the String body
     * @param  contentType the Content-Type of the request or response being sent, may be <tt>null</tt>
     * @return             the encoded body, or <tt>null</tt> when the Content-Type declares no charset or one that is
     *                     not supported, in which case the body is converted as before (UTF-8 by default)
     */
    public static ByteBuffer toByteBuffer(String body, String contentType) {
        String name = getCharsetFromContentType(contentType);
        if (name == null) {
            return null;
        }
        try {
            return ByteBuffer.wrap(body.getBytes(Charset.forName(name)));
        } catch (IllegalArgumentException e) {
            // unknown or unsupported charset in the Content-Type
            return null;
        }
    }

    /**
     * Converts a body to the bytes to send over HTTP. Text and a single value (a number, a boolean, a character or an
     * enum) are written as text, in the charset that the Content-Type declares (UTF-8 otherwise): the type converter
     * would write a number in its binary form. Other bodies are converted by the type converter.
     *
     * @param  tc          the type converter
     * @param  body        the body, not <tt>null</tt>
     * @param  contentType the Content-Type of the request or response being sent, may be <tt>null</tt>
     * @return             the bytes, or <tt>null</tt> when the body cannot be converted, such as a Map, a List or an
     *                     object, which must be marshalled first
     */
    public static ByteBuffer toByteBuffer(TypeConverter tc, Object body, String contentType) {
        Object value = body;
        if (body instanceof CharSequence || body instanceof Number || body instanceof Boolean
                || body instanceof Character || body instanceof Enum<?>) {
            value = body.toString();
        }
        ByteBuffer answer = null;
        if (value instanceof String text) {
            answer = toByteBuffer(text, contentType);
        }
        if (answer == null) {
            answer = tc.tryConvertTo(ByteBuffer.class, value);
        }
        return answer;
    }

    /**
     * Why the body cannot be sent as the body of an HTTP request or response: what the body is, the step that set it,
     * and the marshal that writes it, in the data format that the Content-Type names (as camel-http and
     * camel-platform-http say it).
     *
     * @param  exchange    the exchange
     * @param  what        "request" or "response"
     * @param  contentType the Content-Type of the request or response being sent, may be <tt>null</tt>
     * @return             the message
     */
    public static String notAnHttpBody(Exchange exchange, String what, String contentType) {
        String message = BodyFacts.describe(exchange) + ", which is not an HTTP " + what + " body";
        String hint = BodyFacts.hint(exchange, BodyFacts.Need.BYTES, contentType);
        return hint != null ? message + ": " + hint : message;
    }

    /**
     * Gets the charset parameter of a Content-Type. The parameter name is case-insensitive (RFC 9110), as in the other
     * HTTP components. Unlike {@link IOHelper#getCharsetNameFromContentType(String)}, there is no default: a
     * Content-Type without a charset gives <tt>null</tt>.
     *
     * @param  contentType the Content-Type, may be <tt>null</tt>
     * @return             the charset name, or <tt>null</tt> when the Content-Type declares no charset
     */
    public static String getCharsetFromContentType(String contentType) {
        if (contentType == null) {
            return null;
        }
        for (String parameter : contentType.split(";")) {
            parameter = parameter.trim();
            if (parameter.regionMatches(true, 0, "charset=", 0, 8)) {
                String name = IOHelper.normalizeCharset(parameter.substring(8));
                return ObjectHelper.isEmpty(name) ? null : name;
            }
        }
        return null;
    }

}
