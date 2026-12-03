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
package org.apache.camel.http.base;

import java.io.ByteArrayOutputStream;
import java.net.ProtocolException;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;

import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.support.http.HttpUtil;
import org.apache.camel.util.CollectionHelper;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;

public final class HttpHelper {

    private HttpHelper() {
        // Helper class
    }

    public static boolean isSecureConnection(String uri) {
        return uri.startsWith("https");
    }

    public static int[] parserHttpVersion(String s) throws ProtocolException {
        int major;
        int minor;
        if (s == null) {
            throw new IllegalArgumentException("String may not be null");
        }
        if (!s.startsWith("HTTP/")) {
            throw new ProtocolException("Invalid HTTP version string: " + s);
        }
        int i1 = "HTTP/".length();
        int i2 = s.indexOf('.', i1);
        if (i2 == -1) {
            throw new ProtocolException("Invalid HTTP version number: " + s);
        }
        try {
            major = Integer.parseInt(s.substring(i1, i2));
        } catch (NumberFormatException e) {
            throw new ProtocolException("Invalid HTTP major version number: " + s);
        }
        i1 = i2 + 1;
        i2 = s.length();
        try {
            minor = Integer.parseInt(s.substring(i1, i2));
        } catch (NumberFormatException e) {
            throw new ProtocolException("Invalid HTTP minor version number: " + s);
        }
        return new int[] { major, minor };
    }

    public static void setCharsetFromContentType(String contentType, Exchange exchange) {
        if (contentType != null) {
            String charset = IOHelper.getCharsetNameFromContentType(contentType);
            if (charset != null) {
                exchange.setProperty(ExchangePropertyKey.CHARSET_NAME, charset);
            }
        }
    }

    /**
     * Appends the key/value to the headers.
     * <p/>
     * This implementation supports keys with multiple values. In such situations the value will be a
     * {@link java.util.List} that contains the multiple values.
     *
     * @param headers headers
     * @param key     the key
     * @param value   the value
     */
    public static void appendHeader(Map<String, Object> headers, String key, Object value) {
        CollectionHelper.appendEntry(headers, key, value);
    }

    /**
     * Extracts the parameter value.
     * <p/>
     * This implementation supports HTTP multi value parameters which is based on the syntax of
     * <tt>[value1, value2, value3]</tt> by returning a {@link List} containing the values.
     * <p/>
     * If the value is not a HTTP multi value the value is returned as is.
     *
     * @param  value the parameter value
     * @return       the extracted parameter value, see more details in javadoc.
     */
    public static Object extractHttpParameterValue(String value) {
        if (ObjectHelper.isEmpty(value)) {
            return value;
        }

        // trim value before checking for multiple parameters
        String trimmed = value.trim();

        if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            // remove the [ ] markers
            trimmed = trimmed.substring(1, trimmed.length() - 1);
            List<String> list = new ArrayList<>();
            String[] values = trimmed.split(",");
            for (String s : values) {
                list.add(s.trim());
            }
            return list;
        }

        return value;
    }

    /**
     * Checks whether the given http status code is within the ok range
     *
     * @param  statusCode        the status code
     * @param  okStatusCodeRange the ok range (inclusive)
     * @return                   <tt>true</tt> if ok, <tt>false</tt> otherwise
     */
    public static boolean isStatusCodeOk(int statusCode, String okStatusCodeRange) {
        return HttpUtil.isStatusCodeOk(statusCode, okStatusCodeRange);
    }

    /**
     * Removes the leading portion of a request path that was matched by a consumer's registered path, so that what
     * remains is the path relative to that consumer - the same way {@code camel-servlet}, {@code camel-jetty},
     * {@code camel-netty-http} and {@code camel-undertow} already behave by default.
     * <p/>
     * This is a pure, defensive function: it never throws for malformed input, and whenever the match is anything less
     * than a full, boundary-respecting match of every consumer path segment, it returns {@code requestPath} unchanged
     * rather than risk producing a partial or incorrect result. In particular a {@code consumerPath} of {@code null},
     * blank, {@code "/"} or {@code ""} (once normalized) is treated as "no prefix to strip" and always returns
     * {@code requestPath} unchanged - this is what makes the platform-http {@code proxy} pseudo-path (whose consumer
     * path is {@code "/"}) provably unaffected by callers of this method.
     * <p/>
     * The consumer path may contain REST-DSL style {@code {name}} placeholder segments, which match any single
     * non-empty request segment.
     *
     * @param  requestPath  the incoming request path, e.g. {@code /reverse-proxy/get}
     * @param  consumerPath the path the consumer is registered under, e.g. {@code /reverse-proxy} or
     *                      {@code /reverse-proxy*}
     * @return              the remaining path after stripping the matched consumer path, always starting with a
     *                      {@code /}, or {@code requestPath} unchanged if the consumer path does not match (or there is
     *                      nothing to strip)
     */
    public static String stripUriPrefix(String requestPath, String consumerPath) {
        if (requestPath == null) {
            return null;
        }
        if (consumerPath == null || consumerPath.isBlank()) {
            return requestPath;
        }

        String normalized = consumerPath.trim();
        if (!normalized.startsWith("/")) {
            normalized = "/" + normalized;
        }
        if (normalized.endsWith("*")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        while (normalized.length() > 1 && normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (normalized.isEmpty() || "/".equals(normalized)) {
            return requestPath;
        }

        // split using single char / is optimized in the jdk
        final String[] consumerSegments = normalized.split("/");
        final String[] requestSegments = requestPath.split("/", -1);

        if (requestSegments.length < consumerSegments.length) {
            return requestPath;
        }

        for (int i = 0; i < consumerSegments.length; i++) {
            String consumerSegment = consumerSegments[i];
            if (consumerSegment.isEmpty()) {
                // leading empty segment produced by the split on the initial '/'
                continue;
            }
            String requestSegment = i < requestSegments.length ? requestSegments[i] : null;
            boolean placeholder = consumerSegment.startsWith("{") && consumerSegment.endsWith("}");
            if (placeholder) {
                if (requestSegment == null || requestSegment.isEmpty()) {
                    return requestPath;
                }
            } else if (requestSegment == null || !consumerSegment.equals(requestSegment)) {
                return requestPath;
            }
        }

        int matchedSegments = consumerSegments.length;
        if (matchedSegments == requestSegments.length) {
            // exact match, nothing remains
            return "/";
        }

        // boundary check: the next request segment marks a '/' boundary, so this is always safe - anything else
        // (e.g. /reverse-proxyfoo when the consumer path is /reverse-proxy) was already rejected above because the
        // last matched request segment would not have equaled the consumer's last segment
        StringBuilder remainder = new StringBuilder();
        for (int i = matchedSegments; i < requestSegments.length; i++) {
            remainder.append('/').append(requestSegments[i]);
        }
        String result = remainder.toString();
        return result.isEmpty() ? "/" : result;
    }

    /**
     * In the endpoint the user may have defined rest {} placeholders. This helper method map those placeholders with
     * data from the incoming request context path
     *
     * @param headersMap   a Map instance containing the headers
     * @param path         the URL path
     * @param consumerPath the consumer path
     */
    public static void evalPlaceholders(Map<String, Object> headersMap, String path, String consumerPath) {
        evalPlaceholders(headersMap::put, path, consumerPath);
    }

    /**
     * In the endpoint the user may have defined rest {} placeholders. This helper method map those placeholders with
     * data from the incoming request context path
     *
     * @param keyPairConsumer a consumer for the placeholder key pair
     * @param path            the URL path
     * @param consumerPath    the consumer path
     */
    public static void evalPlaceholders(BiConsumer<String, Object> keyPairConsumer, String path, String consumerPath) {
        // split using single char / is optimized in the jdk
        final String[] paths = path.split("/");
        final String[] consumerPaths = consumerPath.split("/");

        for (int i = 0; i < consumerPaths.length; i++) {
            if (paths.length < i) {
                break;
            }
            final String p1 = consumerPaths[i];
            if (p1.startsWith("{") && p1.endsWith("}")) {
                final String key = p1.substring(1, p1.length() - 1);
                final String value = paths[i];
                if (value != null) {
                    keyPairConsumer.accept(key, value);
                }
            }
        }
    }

    /**
     * Decodes the value of a path parameter as a path segment (RFC 3986): percent-encoded octets are decoded as UTF-8,
     * and a {@code +} is kept, as it is a space only in form-encoded query strings. A value with a malformed escape is
     * kept as it is.
     * <p/>
     * For consumers whose {@link Exchange#HTTP_PATH} is not decoded: decode each value after the path has been split
     * (see {@link #evalPlaceholders(BiConsumer, String, String)}), so an encoded {@code /} stays in its parameter.
     *
     * @param  value the value of the path parameter as it is in the request path
     * @return       the decoded value
     */
    public static String decodePathParameter(String value) {
        if (value.indexOf('%') == -1) {
            return value;
        }
        try {
            return URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return value;
        }
    }

    /**
     * Whether an uploaded file is accepted according to a {@code fileNameExtWhitelist}.
     * <p/>
     * The file name extension is compared, case-insensitively, against each comma-separated entry of the whitelist
     * exactly and not as a substring: a whitelist of {@code txt} must not accept an upload named {@code evil.x} just
     * because {@code "txt".contains("x")}. A file is accepted when no whitelist is configured or when the whitelist is
     * {@code *}; when a concrete whitelist is configured, a file name with no extension is not accepted. A {@code null}
     * file name means that no file name was submitted, as for a plain multipart form field: that is not a file upload,
     * so there is no extension to check and it is accepted. The configured whitelist value is not modified.
     *
     * @param  whitelist the configured {@code fileNameExtWhitelist} (may be {@code null})
     * @param  fileName  the file name submitted by the client (may be {@code null} when the part carries none)
     * @return           true if the file is accepted
     */
    public static boolean isFileNameExtWhitelisted(String whitelist, String fileName) {
        if (whitelist == null) {
            return true;
        }
        String lcWhitelist = whitelist.toLowerCase(Locale.US);
        if (lcWhitelist.equals("*")) {
            return true;
        }
        if (fileName == null) {
            // no file name was submitted, so this is not a file upload (the servlet and jetty bindings also pass
            // the plain form fields of a multipart request through here) and there is no extension to check
            return true;
        }
        String ext = FileUtil.onlyExt(fileName);
        if (ext == null) {
            return false;
        }
        ext = ext.toLowerCase(Locale.US);
        for (String allowed : lcWhitelist.split(",")) {
            if (allowed.trim().equals(ext)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Sanitize log: it removes any new line and carriage return in order to avoid third party integrations with logging
     * system to suffer potential log injection.
     *
     * @param  input the log trace
     * @return       a sanitized log trace
     */
    public static String sanitizeLog(String input) {
        if (input == null) {
            return null;
        }
        return input.replaceAll("[\n\r]", "_");
    }

    /**
     * Decodes a name or a value of an {@code application/x-www-form-urlencoded} body, as the URL-encoded form parser of
     * the WHATWG URL standard does: a {@code +} is a space, and a {@code %} followed by two hex digits is a byte of the
     * text in the given charset. Unlike {@link URLDecoder}, which fails, a {@code %} that is not followed by two hex
     * digits is kept as it is, as in a text such as {@code 50% off} sent as form data.
     *
     * @param  value   the encoded name or value
     * @param  charset the charset of the encoded bytes
     * @return         the decoded text
     */
    public static String decodeFormComponent(String value, Charset charset) {
        if (value.indexOf('%') < 0 && value.indexOf('+') < 0) {
            return value;
        }
        StringBuilder answer = new StringBuilder(value.length());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int i = 0;
        while (i < value.length()) {
            char ch = value.charAt(i);
            if (ch == '%' && i + 2 < value.length() && isHexDigit(value.charAt(i + 1))
                    && isHexDigit(value.charAt(i + 2))) {
                // collect consecutive escapes, as a character can take several bytes
                bytes.write(Character.digit(value.charAt(i + 1), 16) << 4 | Character.digit(value.charAt(i + 2), 16));
                i += 3;
                continue;
            }
            if (bytes.size() > 0) {
                answer.append(bytes.toString(charset));
                bytes.reset();
            }
            answer.append(ch == '+' ? ' ' : ch);
            i++;
        }
        if (bytes.size() > 0) {
            answer.append(bytes.toString(charset));
        }
        return answer.toString();
    }

    private static boolean isHexDigit(char ch) {
        return Character.digit(ch, 16) >= 0 && ch < 128;
    }

    /**
     * Whether the name can be sent as an HTTP header name: a non-empty token of RFC 9110, made of letters, digits and
     * {@code !#$%&'*+-.^_`|~}. A message header can have any name, for example one taken from a form field, but an HTTP
     * server or client refuses, or must not send, a header whose name is not a token.
     *
     * @param  name the header name
     * @return      true if the name is a valid HTTP header name
     */
    public static boolean isValidHeaderName(String name) {
        if (name == null || name.isEmpty()) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char ch = name.charAt(i);
            boolean token = (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9')
                    || "!#$%&'*+-.^_`|~".indexOf(ch) >= 0;
            if (!token) {
                return false;
            }
        }
        return true;
    }

}
