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
package org.apache.camel.component.vertx.http;

import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URISyntaxException;

import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Message;
import org.apache.camel.support.DeserializationFilterHelper;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.UnsafeUriCharactersEncoder;

public final class VertxHttpHelper {

    private VertxHttpHelper() {
        // Utility class
    }

    /**
     * Resolves a HTTP URI and path string from the given exchange message headers
     */
    public static URI resolveHttpURI(Exchange exchange, VertxHttpEndpoint endpoint) throws URISyntaxException {
        Message message = exchange.getMessage();
        String uri = (String) message.removeHeader(VertxHttpConstants.REST_HTTP_URI);

        if (ObjectHelper.isEmpty(uri) && !endpoint.getConfiguration().isBridgeEndpoint()) {
            uri = message.getHeader(VertxHttpConstants.HTTP_URI, String.class);
        }

        if (uri == null) {
            uri = endpoint.getConfiguration().getHttpUri().toASCIIString();
        }

        // NOTE: property placeholders are resolved at build time on the endpoint uri written in the route,
        // never on the message-supplied override headers (see CAMEL-24282 / CAMEL-24418)

        // Append HTTP_PATH header value if is present
        String path = message.getHeader(VertxHttpConstants.HTTP_PATH, String.class);
        if (ObjectHelper.isNotEmpty(path)) {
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

        // Get query string from headers (rest producer may provide an override)
        String queryString = (String) message.removeHeader(VertxHttpConstants.REST_HTTP_QUERY);
        if (queryString == null) {
            queryString = message.getHeader(VertxHttpConstants.HTTP_QUERY, String.class);
        }

        // Parse URI to check for existing query string
        URI tempUri = new URI(uri);
        if (queryString == null) {
            queryString = tempUri.getRawQuery();
        }
        if (queryString == null && endpoint.getConfiguration().getHttpUri() != null) {
            queryString = endpoint.getConfiguration().getHttpUri().getRawQuery();
        }

        // Build the complete URI string with encoded query (similar to camel-http approach)
        // Encode the full URI once to avoid double-encoding
        if (queryString != null) {
            // Build URI string without query first
            String baseUri = tempUri.toString();
            int queryIndex = baseUri.indexOf('?');
            if (queryIndex != -1) {
                baseUri = baseUri.substring(0, queryIndex);
            }
            // Encode query string using RFC1738 encoding (includes [, ], #, etc.)
            // This is stricter than encodeHttpURI() which only encodes a subset
            queryString = UnsafeUriCharactersEncoder.encode(queryString);
            uri = baseUri + "?" + queryString;
        } else {
            uri = UnsafeUriCharactersEncoder.encode(uri);
        }

        return new URI(uri);
    }

    /**
     * Whether the request URI has the same scheme, host and port as the endpoint URI. The credentials of the endpoint
     * are only sent to that authority. Scheme and host are compared case-insensitively, and a URI without a port uses
     * the default port of its scheme (80 for http, 443 for https). A request URI without scheme or host does not match.
     */
    public static boolean isEndpointAuthority(URI requestUri, URI endpointUri) {
        if (requestUri == null || endpointUri == null) {
            return false;
        }
        if (requestUri.getScheme() == null || requestUri.getHost() == null
                || endpointUri.getScheme() == null || endpointUri.getHost() == null) {
            return false;
        }
        return requestUri.getScheme().equalsIgnoreCase(endpointUri.getScheme())
                && requestUri.getHost().equalsIgnoreCase(endpointUri.getHost())
                && effectivePort(requestUri) == effectivePort(endpointUri);
    }

    private static int effectivePort(URI uri) {
        if (uri.getPort() >= 0) {
            return uri.getPort();
        }
        if ("http".equalsIgnoreCase(uri.getScheme())) {
            return 80;
        }
        if ("https".equalsIgnoreCase(uri.getScheme())) {
            return 443;
        }
        return -1;
    }

    /**
     * Writes the given target object to an {@link ObjectOutputStream}
     */
    public static void writeObjectToStream(OutputStream stream, Object target) throws IOException {
        ObjectOutputStream oos = new ObjectOutputStream(stream);
        try {
            oos.writeObject(target);
            oos.flush();
        } finally {
            IOHelper.close(oos);
        }
    }

    /**
     * Deserializes an object from the given {@link InputStream}
     */
    public static Object deserializeJavaObjectFromStream(InputStream is) throws ClassNotFoundException, IOException {
        return deserializeJavaObjectFromStream(is, null);
    }

    /**
     * Deserializes an object from the given {@link InputStream} applying an {@link ObjectInputFilter} resolved from the
     * supplied pattern, the JVM-wide {@code jdk.serialFilter} or the Camel default
     * ({@value DeserializationFilterHelper#DEFAULT_DESERIALIZATION_FILTER}) in that order.
     */
    public static Object deserializeJavaObjectFromStream(InputStream is, String deserializationFilter)
            throws ClassNotFoundException, IOException {
        if (is == null) {
            return null;
        }

        Object answer;
        ObjectInputStream ois = new ObjectInputStream(is);
        ois.setObjectInputFilter(DeserializationFilterHelper.resolveDeserializationFilter(deserializationFilter));
        try {
            answer = ois.readObject();
        } finally {
            IOHelper.close(ois);
        }

        return answer;
    }

    /**
     * Retrieves the charset from the exchange Content-Type header, or falls back to the CamelCharsetName exchange
     * property when not available
     */
    public static String getCharsetFromExchange(Exchange exchange) {
        String charset = null;
        if (exchange != null) {
            String contentType = exchange.getMessage().getHeader(VertxHttpConstants.CONTENT_TYPE, String.class);
            charset = IOHelper.getCharsetNameFromContentType(contentType);
            if (ObjectHelper.isEmpty(charset)) {
                charset = exchange.getProperty(ExchangePropertyKey.CHARSET_NAME, String.class);
            }
        }
        return charset;
    }
}
