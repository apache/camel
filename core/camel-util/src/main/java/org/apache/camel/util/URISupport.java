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
package org.apache.camel.util;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.apache.camel.util.CamelURIParser.URI_ALREADY_NORMALIZED;

/**
 * URI utilities.
 *
 * IMPORTANT: This class is only intended for Camel internal, Camel components, and other Camel features. If you need a
 * general purpose URI/URL utility class then do not use this class. This class is implemented in a certain way to work
 * and support how Camel internally parses endpoint URIs.
 */
public final class URISupport {

    public static final String RAW_TOKEN_PREFIX = "RAW";
    public static final char[] RAW_TOKEN_START = { '(', '{' };
    public static final char[] RAW_TOKEN_END = { ')', '}' };

    // Match the key of a query parameter as first capture group (the value starts after the = sign)
    private static final Pattern QUERY_PARAMETER_KEY = Pattern.compile("[?&]([^?&=]*)=");

    // Match any of the sensitive keywords (such as passphrase, password or secret key) in a query parameter key
    private static final Pattern SENSITIVE_KEYWORDS
            = Pattern.compile(SensitiveUtils.getSensitivePattern(), Pattern.CASE_INSENSITIVE);

    // use xxxxxx as replacement as that works well with JMX also
    private static final String MASK = "xxxxxx";

    private static final Charset CHARSET = StandardCharsets.UTF_8;

    private static final String EMPTY_QUERY_STRING = "";

    // custom keywords (lower case and without dashes) added by addSanitizeKeywords
    private static volatile Set<String> extraKeywords = Set.of();

    private URISupport() {
        // Helper class
    }

    /**
     * Adds custom keywords for sanitizing sensitive information (such as passwords) from URIs. Notice that when a key
     * has been added it cannot be removed.
     *
     * @param keywords keywords separated by comma
     */
    public static synchronized void addSanitizeKeywords(String keywords) {
        if (keywords == null) {
            return;
        }
        Set<String> answer = new LinkedHashSet<>(extraKeywords);
        for (String key : keywords.split(",")) {
            // keys are matched without dashes, the same way as the parameter names
            key = key.toLowerCase(Locale.ROOT).trim().replace("-", "");
            // skip empty and existing keys
            if (!key.isEmpty() && !SensitiveUtils.containsSensitive(key)) {
                answer.add(key);
            }
        }
        extraKeywords = Set.copyOf(answer);
    }

    /**
     * Removes the keywords added by {@link #addSanitizeKeywords(String)}. Only for testing.
     */
    static synchronized void resetSanitizeKeywords() {
        extraKeywords = Set.of();
    }

    /**
     * Removes detected sensitive information (such as passwords) from the URI and returns the result.
     *
     * @param  uri The uri to sanitize.
     * @return     Returns null if the uri is null, otherwise the URI with the passphrase, password or secretKey
     *             sanitized.
     * @see        SensitiveUtils#maskUserInfoCredentials(String, String) for how the userinfo password is found
     */
    public static String sanitizeUri(String uri) {
        String sanitized = uri;
        if (uri != null) {
            sanitized = sanitizeQueryParameters(sanitized, false);
            sanitized = SensitiveUtils.maskHttpUser(sanitized, MASK);
            sanitized = SensitiveUtils.maskUserInfo(sanitized, MASK, false);
            // the names that are only sensitive as a whole come last, as masking such a value first can hide the start of
            // a password or of a RAW value, whose end would then stay readable
            sanitized = sanitizeQueryParameters(sanitized, true);
        }
        return sanitized;
    }

    /**
     * Returns a copy of the parameters where the values of sensitive parameters (such as passwords) are masked, using
     * the same rules as {@link #sanitizeUri(String)}.
     *
     * @param  parameters the parameters
     * @return            null if the parameters are null, otherwise a copy of the parameters with the sensitive values
     *                    masked
     */
    public static Map<String, Object> sanitizeParameters(Map<String, Object> parameters) {
        if (parameters == null) {
            return null;
        }
        Map<String, Object> answer = new LinkedHashMap<>(parameters.size());
        for (Map.Entry<String, Object> entry : parameters.entrySet()) {
            Object value = entry.getValue();
            boolean bool = value instanceof Boolean || "true".equals(value) || "false".equals(value);
            boolean mask = value != null
                    && (isSensitiveKey(entry.getKey(), false, bool) || isSensitiveKey(entry.getKey(), true, bool));
            answer.put(entry.getKey(), mask ? MASK : value);
        }
        return answer;
    }

    // wholeName: mask the names that are only sensitive as a whole name, otherwise the ones with a sensitive keyword
    private static String sanitizeQueryParameters(String uri, boolean wholeName) {
        StringBuilder sb = null;
        int copied = 0;
        int pos = 0;
        Matcher matcher = QUERY_PARAMETER_KEY.matcher(uri);
        while (matcher.find(pos)) {
            // the value starts after the = sign
            pos = matcher.end();
            if (isSensitiveKey(matcher.group(1), wholeName, isBooleanValue(uri, pos))) {
                int end = valueEnd(uri, pos);
                if (sb == null) {
                    sb = new StringBuilder(uri.length());
                }
                sb.append(uri, copied, pos).append(MASK);
                copied = end;
                pos = end;
            }
            // otherwise continue searching from the start of the value, as it can contain another uri
        }
        if (sb == null) {
            return uri;
        }
        return sb.append(uri, copied, uri.length()).toString();
    }

    private static boolean isSensitiveKey(String key, boolean wholeName, boolean booleanValue) {
        String name = normalizeKey(key);
        if (wholeName ? SensitiveUtils.isSensitiveUriKey(name, booleanValue) : isSensitiveKeyword(name)) {
            return true;
        }
        if (name.indexOf('%') != -1) {
            name = normalizeKey(decodeKey(key));
            return wholeName ? SensitiveUtils.isSensitiveUriKey(name, booleanValue) : isSensitiveKeyword(name);
        }
        return false;
    }

    private static String normalizeKey(String key) {
        // the uri can be in XML, where the separator is &amp;
        String answer = key.startsWith("amp;") ? key.substring(4) : key;
        // ignore dashes the same way as SensitiveUtils.containsSensitive, as options can be configured in dash case,
        // and the whitespace before the name in a text block
        return answer.toLowerCase(Locale.ROOT).replace("-", "").trim();
    }

    private static boolean isSensitiveKeyword(String name) {
        if (SENSITIVE_KEYWORDS.matcher(name).find()) {
            return true;
        }
        for (String keyword : extraKeywords) {
            if (name.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    // whether the value that starts at the given index is true or false
    private static boolean isBooleanValue(String uri, int start) {
        int end = uri.startsWith("true", start) ? start + 4 : uri.startsWith("false", start) ? start + 5 : -1;
        if (end == -1) {
            return false;
        }
        if (end < uri.length() && uri.charAt(end) == '&') {
            return true;
        }
        // the uri can be in brackets in a longer text, such as the label of a step
        while (end < uri.length() && uri.charAt(end) == ']') {
            end++;
        }
        return end == uri.length() || Character.isWhitespace(uri.charAt(end));
    }

    private static String decodeKey(String key) {
        String answer = key;
        // the name is decoded twice when an endpoint is created, by URI and by URIScanner
        for (int i = 0; i < 2 && answer.indexOf('%') != -1; i++) {
            try {
                answer = URLDecoder.decode(answer, CHARSET);
            } catch (IllegalArgumentException e) {
                // not percent-encoded, so use the key as it is
                break;
            }
        }
        return answer;
    }

    private static int valueEnd(String uri, int start) {
        int end = uri.indexOf('&', start);
        if (end == -1) {
            end = uri.length();
        }
        for (int i = 0; i < RAW_TOKEN_START.length; i++) {
            String token = RAW_TOKEN_PREFIX + RAW_TOKEN_START[i];
            if (uri.startsWith(token, start)) {
                return rawValueEnd(uri, start + token.length(), RAW_TOKEN_END[i]);
            }
            int open = skipEncoded(uri, start, token);
            if (open != -1) {
                // never less than a value that is not RAW, as an encoded token can also be a part of the value
                return Math.max(end, encodedRawValueEnd(uri, open, String.valueOf(RAW_TOKEN_END[i])));
            }
        }
        return end;
    }

    // the index after the token, where each of its characters can be percent-encoded, or -1 if it is not there
    private static int skipEncoded(String uri, int start, String token) {
        int pos = start;
        for (int i = 0; i < token.length(); i++) {
            char ch = token.charAt(i);
            if (pos < uri.length() && uri.charAt(pos) == ch) {
                pos++;
            } else if (pos + 2 < uri.length() && uri.charAt(pos) == '%'
                    && Character.digit(uri.charAt(pos + 1), 16) == ch >> 4
                    && Character.digit(uri.charAt(pos + 2), 16) == (ch & 0xF)) {
                pos += 3;
            } else {
                return -1;
            }
        }
        return pos;
    }

    private static int encodedRawValueEnd(String uri, int from, String tokenEnd) {
        int last = -1;
        for (int i = from; i < uri.length(); i++) {
            int end = skipEncoded(uri, i, tokenEnd);
            if (end != -1) {
                if (end == uri.length() || uri.charAt(end) == '&') {
                    return end;
                }
                last = end;
            }
        }
        if (last == -1) {
            return uri.length();
        }
        // text after the last bracket is still a part of the value, unless the uri is part of a longer text (from[uri])
        while (last < uri.length() && uri.charAt(last) != '&' && uri.charAt(last) != ']'
                && !Character.isWhitespace(uri.charAt(last))) {
            last++;
        }
        return last;
    }

    private static int rawValueEnd(String uri, int from, char tokenEnd) {
        // a RAW value ends at the closing bracket that is followed by & or the end, the same way as URIScanner parses it
        int last = -1;
        for (int i = from; i < uri.length(); i++) {
            if (uri.charAt(i) == tokenEnd) {
                if (i + 1 == uri.length() || uri.charAt(i + 1) == '&') {
                    return i + 1;
                }
                last = i;
            }
        }
        // no such bracket, which happens when the uri is part of a longer text, so mask up to the last closing bracket
        return last != -1 ? last + 1 : uri.length();
    }

    public static String textBlockToSingleLine(String uri) {
        // Java 17 text blocks have new lines with optional white space
        if (uri != null) {
            if (uri.indexOf('\n') == -1 && uri.indexOf('\r') == -1) {
                // a single line gives the same result as below, and this is called for every getEndpoint(String)
                return uri.trim();
            }
            // we want text blocks to be as-is before query parameters
            // as this allows some Camel components to provide code or SQL
            // to be provided in the context-path.
            // query parameters are key=value pairs in Camel endpoints and therefore
            // the lines should be trimmed (after we detect the first ? sign).
            final AtomicBoolean query = new AtomicBoolean();
            StringJoiner sj = new StringJoiner("");
            // use lines() to support splitting in any OS platform (also Windows)
            uri.lines().forEach(l -> {
                l = l.trim();
                if (!query.get()) {
                    l = l + " ";
                    if (l.indexOf('?') != -1) {
                        query.set(true);
                        l = l.trim();
                    }
                }
                sj.add(l);
            });
            uri = sj.toString();
            uri = uri.trim();
        }
        return uri;
    }

    /**
     * Removes detected sensitive information (such as passwords) from the <em>path part</em> of an URI (that is, the
     * part without the query parameters or component prefix) and returns the result.
     *
     * @param  path the URI path to sanitize
     * @return      null if the path is null, otherwise the sanitized path
     */
    public static String sanitizePath(String path) {
        String sanitized = path;
        if (path != null) {
            sanitized = SensitiveUtils.maskPathUserInfo(sanitized, MASK);
        }
        return sanitized;
    }

    /**
     * Extracts the scheme specific path from the URI that is used as the remainder option when creating endpoints.
     *
     * @param  u      the URI
     * @param  useRaw whether to force using raw values
     * @return        the remainder path
     */
    public static String extractRemainderPath(URI u, boolean useRaw) {
        String path = useRaw ? u.getRawSchemeSpecificPart() : u.getSchemeSpecificPart();

        // lets trim off any query arguments
        if (path.startsWith("//")) {
            path = path.substring(2);
        }

        return StringHelper.before(path, "?", path);
    }

    /**
     * Extracts the query part of the given uri
     *
     * @param  uri the uri
     * @return     the query parameters or <code>null</code> if the uri has no query
     */
    public static String extractQuery(String uri) {
        if (uri == null) {
            return null;
        }

        return StringHelper.after(uri, "?");
    }

    /**
     * The index of the first ? sign in the uri that is not inside a property placeholder, such as the ? of an optional
     * placeholder {{?name}}.
     *
     * @param  uri the uri, which may still have property placeholders
     * @return     the index, or -1 if there is no such ? sign
     */
    public static int indexOfQuestionMark(String uri) {
        if (uri == null) {
            return -1;
        }
        int depth = 0;
        for (int i = 0; i < uri.length(); i++) {
            char ch = uri.charAt(i);
            if (ch == '{' && uri.startsWith("{{", i)) {
                depth++;
                i++;
            } else if (ch == '}' && depth > 0 && uri.startsWith("}}", i)) {
                depth--;
                i++;
            } else if (ch == '?' && depth == 0) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Strips the query parameters from the uri
     *
     * @param  uri the uri
     * @return     the uri without the query parameter
     */
    public static String stripQuery(String uri) {
        return StringHelper.before(uri, "?", uri);
    }

    /**
     * Parses the query part of the uri (eg the parameters).
     * <p>
     * The URI parameters will by default be URI encoded. However you can define a parameter values with the syntax:
     * <code>key=RAW(value)</code> which tells Camel to not encode the value, and use the value as is (eg key=value) and
     * the value has <b>not</b> been encoded.
     *
     * @param  uri                the uri
     * @return                    the parameters, or an empty map if no parameters (eg never null)
     * @throws URISyntaxException is thrown if uri has invalid syntax.
     * @see                       #RAW_TOKEN_PREFIX
     * @see                       #RAW_TOKEN_START
     * @see                       #RAW_TOKEN_END
     */
    public static Map<String, Object> parseQuery(String uri) throws URISyntaxException {
        return parseQuery(uri, false);
    }

    /**
     * Parses the query part of the uri (eg the parameters).
     * <p>
     * The URI parameters will by default be URI encoded. However you can define a parameter values with the syntax:
     * <code>key=RAW(value)</code> which tells Camel to not encode the value, and use the value as is (eg key=value) and
     * the value has <b>not</b> been encoded.
     *
     * @param  uri                the uri
     * @param  useRaw             whether to force using raw values
     * @return                    the parameters, or an empty map if no parameters (eg never null)
     * @throws URISyntaxException is thrown if uri has invalid syntax.
     * @see                       #RAW_TOKEN_PREFIX
     * @see                       #RAW_TOKEN_START
     * @see                       #RAW_TOKEN_END
     */
    public static Map<String, Object> parseQuery(String uri, boolean useRaw) throws URISyntaxException {
        return parseQuery(uri, useRaw, false);
    }

    /**
     * Parses the query part of the uri (eg the parameters).
     * <p>
     * The URI parameters will by default be URI encoded. However you can define a parameter values with the syntax:
     * <code>key=RAW(value)</code> which tells Camel to not encode the value, and use the value as is (eg key=value) and
     * the value has <b>not</b> been encoded.
     *
     * @param  uri                the uri
     * @param  useRaw             whether to force using raw values
     * @param  lenient            whether to parse lenient and ignore trailing {@code &} markers that have no key or
     *                            value, which can happen when using HTTP components
     * @return                    the parameters, or an empty map if no parameters (eg never null)
     * @throws URISyntaxException is thrown if uri has invalid syntax.
     * @see                       #RAW_TOKEN_PREFIX
     * @see                       #RAW_TOKEN_START
     * @see                       #RAW_TOKEN_END
     */
    public static Map<String, Object> parseQuery(String uri, boolean useRaw, boolean lenient) throws URISyntaxException {
        if (uri == null || uri.isEmpty()) {
            // return an empty map
            return Collections.emptyMap();
        }

        // must check for trailing & as the uri.split("&") will ignore those
        if (!lenient && uri.endsWith("&")) {
            throw new URISyntaxException(
                    uri, "Invalid uri syntax: Trailing & marker found. " + "Check the uri and remove the trailing & marker.");
        }

        URIScanner scanner = new URIScanner();
        return scanner.parseQuery(uri, useRaw);
    }

    /**
     * Scans RAW tokens in the string and returns the list of pair indexes which tell where a RAW token starts and ends
     * in the string.
     * <p>
     * This is a companion method with {@link #isRaw(int, List)} and the returned value is supposed to be used as the
     * parameter of that method.
     *
     * @param  str the string to scan RAW tokens
     * @return     the list of pair indexes which represent the start and end positions of a RAW token
     * @see        #isRaw(int, List)
     * @see        #RAW_TOKEN_PREFIX
     * @see        #RAW_TOKEN_START
     * @see        #RAW_TOKEN_END
     */
    public static List<Pair<Integer>> scanRaw(String str) {
        return URIScanner.scanRaw(str);
    }

    /**
     * Tests if the index is within any pair of the start and end indexes which represent the start and end positions of
     * a RAW token.
     * <p>
     * This is a companion method with {@link #scanRaw(String)} and is supposed to consume the returned value of that
     * method as the second parameter <code>pairs</code>.
     *
     * @param  index the index to be tested
     * @param  pairs the list of pair indexes which represent the start and end positions of a RAW token
     * @return       <code>true</code> if the index is within any pair of the indexes, <code>false</code> otherwise
     * @see          #scanRaw(String)
     * @see          #RAW_TOKEN_PREFIX
     * @see          #RAW_TOKEN_START
     * @see          #RAW_TOKEN_END
     */
    public static boolean isRaw(int index, List<Pair<Integer>> pairs) {
        if (pairs == null || pairs.isEmpty()) {
            return false;
        }

        for (Pair<Integer> pair : pairs) {
            if (index < pair.getLeft()) {
                return false;
            }
            if (index <= pair.getRight()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Parses the query parameters of the uri (eg the query part).
     *
     * @param  uri                the uri
     * @return                    the parameters, or an empty map if no parameters (eg never null)
     * @throws URISyntaxException is thrown if uri has invalid syntax.
     */
    public static Map<String, Object> parseParameters(URI uri) throws URISyntaxException {
        String query = prepareQuery(uri);
        if (query == null) {
            // empty an empty map
            return new LinkedHashMap<>(0);
        }
        return parseQuery(query);
    }

    public static String prepareQuery(URI uri) {
        String query = uri.getQuery();
        if (query == null) {
            String schemeSpecificPart = uri.getSchemeSpecificPart();
            query = StringHelper.after(schemeSpecificPart, "?");
        } else if (query.indexOf('?') == 0) {
            // skip leading query
            query = query.substring(1);
        }
        return query;
    }

    /**
     * Traverses the given parameters, and resolve any parameter values which uses the RAW token syntax:
     * <code>key=RAW(value)</code>. This method will then remove the RAW tokens, and replace the content of the value,
     * with just the value.
     *
     * @param parameters the uri parameters
     * @see              #parseQuery(String)
     * @see              #RAW_TOKEN_PREFIX
     * @see              #RAW_TOKEN_START
     * @see              #RAW_TOKEN_END
     */
    public static void resolveRawParameterValues(Map<String, Object> parameters) {
        resolveRawParameterValues(parameters, null);
    }

    /**
     * Traverses the given parameters, and resolve any parameter values which uses the RAW token syntax:
     * <code>key=RAW(value)</code>. This method will then remove the RAW tokens, and replace the content of the value,
     * with just the value.
     *
     * @param parameters the uri parameters
     * @param onReplace  optional function executed when replace the raw value
     * @see              #parseQuery(String)
     * @see              #RAW_TOKEN_PREFIX
     * @see              #RAW_TOKEN_START
     * @see              #RAW_TOKEN_END
     */
    public static void resolveRawParameterValues(Map<String, Object> parameters, Function<String, String> onReplace) {
        for (Map.Entry<String, Object> entry : parameters.entrySet()) {
            if (entry.getValue() == null) {
                continue;
            }
            // if the value is a list then we need to iterate
            Object value = entry.getValue();
            if (value instanceof List list) {
                for (int i = 0; i < list.size(); i++) {
                    Object obj = list.get(i);
                    if (obj == null) {
                        continue;
                    }
                    String str = obj.toString();
                    String raw = URIScanner.resolveRaw(str);
                    if (raw != null) {
                        // update the string in the list
                        // do not encode RAW parameters unless it has %
                        // need to reverse: replace % with %25 to avoid losing "%" when decoding
                        String s = raw.replace("%25", "%");
                        if (onReplace != null) {
                            s = onReplace.apply(s);
                        }
                        list.set(i, s);
                    }
                }
            } else {
                String str = entry.getValue().toString();
                String raw = URIScanner.resolveRaw(str);
                if (raw != null) {
                    // do not encode RAW parameters unless it has %
                    // need to reverse: replace % with %25 to avoid losing "%" when decoding
                    String s = raw.replace("%25", "%");
                    if (onReplace != null) {
                        s = onReplace.apply(s);
                    }
                    entry.setValue(s);
                }
            }
        }
    }

    /**
     * Creates a URI with the given query
     *
     * @param  uri                the uri
     * @param  query              the query to append to the uri
     * @return                    uri with the query appended
     * @throws URISyntaxException is thrown if uri has invalid syntax.
     */
    public static URI createURIWithQuery(URI uri, String query) throws URISyntaxException {
        ObjectHelper.notNull(uri, "uri");

        // assemble string as new uri and replace parameters with the query
        // instead
        String s = uri.toString();
        String before = StringHelper.before(s, "?");
        if (before == null) {
            before = StringHelper.before(s, "#");
        }
        if (before != null) {
            s = before;
        }
        if (query != null && !query.isEmpty()) {
            s = s + "?" + query;
        }
        if (!s.contains("#") && uri.getFragment() != null) {
            s = s + "#" + uri.getFragment();
        }

        return new URI(s);
    }

    /**
     * Strips the prefix from the value.
     * <p>
     * Returns the value as-is if not starting with the prefix.
     *
     * @param  value  the value
     * @param  prefix the prefix to remove from value
     * @return        the value without the prefix
     */
    public static String stripPrefix(String value, String prefix) {
        if (value == null || prefix == null) {
            return value;
        }

        if (value.startsWith(prefix)) {
            return value.substring(prefix.length());
        }

        return value;
    }

    /**
     * Strips the suffix from the value.
     * <p>
     * Returns the value as-is if not ending with the prefix.
     *
     * @param  value  the value
     * @param  suffix the suffix to remove from value
     * @return        the value without the suffix
     */
    public static String stripSuffix(final String value, final String suffix) {
        if (value == null || suffix == null) {
            return value;
        }

        if (value.endsWith(suffix)) {
            return value.substring(0, value.length() - suffix.length());
        }

        return value;
    }

    /**
     * Assembles a query from the given map.
     *
     * @param  options the map with the options (eg key/value pairs)
     * @return         a query string with {@code key1=value&key2=value2&...}, or an empty string if there are no
     *                 options
     */
    public static String createQueryString(Map<String, Object> options) {
        final Set<String> keySet = options.keySet();
        return createQueryString(keySet.toArray(new String[0]), options, true);
    }

    /**
     * Assembles a query from the given map.
     *
     * @param  options the map with the options (eg key/value pairs)
     * @param  encode  whether to URL encode the query string
     * @return         a query string with {@code key1=value&key2=value2&...}, or an empty string if there are no
     *                 options
     */
    public static String createQueryString(Map<String, Object> options, boolean encode) {
        return createQueryString(options.keySet(), options, encode);
    }

    private static String createQueryString(String[] sortedKeys, Map<String, Object> options, boolean encode) {
        if (options.isEmpty()) {
            return EMPTY_QUERY_STRING;
        }

        StringBuilder rc = new StringBuilder(128);
        boolean first = true;
        for (String key : sortedKeys) {
            Object value = options.get(key);
            if (value instanceof List<?> l && l.isEmpty()) {
                // an empty list has no values
                continue;
            }
            if (first) {
                first = false;
            } else {
                rc.append("&");
            }

            // the value may be a list since the same key has multiple
            // values
            if (value instanceof List) {
                List<String> list = (List<String>) value;
                for (Iterator<String> it = list.iterator(); it.hasNext();) {
                    String s = it.next();
                    appendQueryStringParameter(key, s, rc, encode);
                    // append & separator if there is more in the list
                    // to append
                    if (it.hasNext()) {
                        rc.append("&");
                    }
                }
            } else {
                // use the value as a String
                String s = value != null ? value.toString() : null;
                appendQueryStringParameter(key, s, rc, encode);
            }
        }
        return rc.toString();
    }

    /**
     * Assembles a query from the given map.
     *
     * @param  options   the map with the options (eg key/value pairs)
     * @param  ampersand to use {@code &} for Java code, and {@code &amp;} for XML
     * @param  encode    whether to URL encode the query string values
     * @return           a query string with {@code key1=value&key2=value2&...}, or an empty string if there are no
     *                   options
     */
    @Deprecated(since = "4.1.0")
    public static String createQueryString(Map<String, String> options, String ampersand, boolean encode) {
        if (!options.isEmpty()) {
            StringBuilder rc = new StringBuilder();
            boolean first = true;
            for (String key : options.keySet()) {
                if (first) {
                    first = false;
                } else {
                    rc.append(ampersand);
                }

                Object value = options.get(key);

                // use the value as a String
                String s = value != null ? value.toString() : null;
                appendQueryStringParameter(key, s, rc, encode);
            }
            return rc.toString();
        } else {
            return "";
        }
    }

    @Deprecated(since = "4.0.0")
    public static String createQueryString(Collection<String> sortedKeys, Map<String, Object> options, boolean encode) {
        return createQueryString(sortedKeys.toArray(new String[0]), options, encode);
    }

    private static void appendQueryStringParameter(String key, String value, StringBuilder rc, boolean encode) {
        if (encode) {
            String encoded = URLEncoder.encode(key, CHARSET);
            rc.append(encoded);
        } else {
            rc.append(key);
        }
        if (value == null) {
            return;
        }
        // only append if value is not null
        rc.append("=");
        String raw = URIScanner.resolveRaw(value);
        if (raw != null) {
            // do not encode RAW parameters unless it has %
            // need to replace % with %25 to avoid losing "%" when decoding
            final String s = URIScanner.replacePercent(value);
            rc.append(s);
        } else {
            if (encode) {
                String encoded = URLEncoder.encode(value, CHARSET);
                rc.append(encoded);
            } else {
                rc.append(value);
            }
        }
    }

    /**
     * Creates a URI from the original URI and the remaining parameters
     * <p>
     * Used by various Camel components
     */
    public static URI createRemainingURI(URI originalURI, Map<String, Object> params) throws URISyntaxException {
        String s = createQueryString(params);
        if (s.isEmpty()) {
            s = null;
        }
        return createURIWithQuery(originalURI, s);
    }

    /**
     * Appends the given parameters to the given URI.
     * <p>
     * It keeps the original parameters and if a new parameter is already defined in {@code originalURI}, it will be
     * replaced by its value in {@code newParameters}.
     *
     * @param  originalURI        the original URI
     * @param  newParameters      the parameters to add
     * @return                    the URI with all the parameters
     * @throws URISyntaxException is thrown if the uri syntax is invalid
     */
    public static String appendParametersToURI(String originalURI, Map<String, Object> newParameters)
            throws URISyntaxException {
        URI uri = new URI(normalizeUri(originalURI));
        Map<String, Object> parameters = parseParameters(uri);
        parameters.putAll(newParameters);
        return createRemainingURI(uri, parameters).toString();
    }

    /**
     * Normalizes the uri by reordering the parameters so they are sorted and thus we can use the uris for endpoint
     * matching.
     * <p>
     * The URI parameters will by default be URI encoded. However you can define a parameter values with the syntax:
     * <code>key=RAW(value)</code> which tells Camel to not encode the value, and use the value as is (eg key=value) and
     * the value has <b>not</b> been encoded.
     *
     * @param  uri                the uri
     * @return                    the normalized uri
     * @throws URISyntaxException in thrown if the uri syntax is invalid
     *
     * @see                       #RAW_TOKEN_PREFIX
     * @see                       #RAW_TOKEN_START
     * @see                       #RAW_TOKEN_END
     */
    public static String normalizeUri(String uri) throws URISyntaxException {
        // try to parse using the simpler and faster Camel URI parser
        String[] parts = CamelURIParser.fastParseUri(uri);
        if (parts != null) {
            // we optimized specially if an empty array is returned
            if (parts == URI_ALREADY_NORMALIZED) {
                return uri;
            }
            // use the faster and more simple normalizer
            String answer = doFastNormalizeUri(parts);
            if (answer != null) {
                return answer;
            }
        }
        // use the legacy normalizer as the uri is complex and may have unsafe URL characters
        return doComplexNormalizeUri(uri);
    }

    /**
     * Normalizes the URI so unsafe characters are encoded
     *
     * @param  uri                the input uri
     * @return                    as URI instance
     * @throws URISyntaxException is thrown if syntax error in the input uri
     */
    public static URI normalizeUriAsURI(String uri) throws URISyntaxException {
        // java 17 text blocks to single line uri
        uri = URISupport.textBlockToSingleLine(uri);
        return new URI(UnsafeUriCharactersEncoder.encode(uri, true));
    }

    /**
     * The complex (and Camel 2.x) compatible URI normalizer when the URI is more complex such as having percent encoded
     * values, or other unsafe URL characters, or have authority user/password, etc.
     */
    private static String doComplexNormalizeUri(String uri) throws URISyntaxException {
        // java 17 text blocks to single line uri
        uri = URISupport.textBlockToSingleLine(uri);

        URI u = new URI(UnsafeUriCharactersEncoder.encode(uri, true));
        String scheme = u.getScheme();
        String path = u.getSchemeSpecificPart();

        // not possible to normalize
        if (scheme == null || path == null) {
            return uri;
        }

        // find start and end position in path as we only check the context-path and not the query parameters
        int start = path.startsWith("//") ? 2 : 0;
        int end = path.indexOf('?');
        if (start == 0 && end == 0 || start == 2 && end == 2) {
            // special when there is no context path
            path = "";
        } else {
            if (start != 0 && end == -1) {
                path = path.substring(start);
            } else if (end != -1) {
                path = path.substring(start, end);
            }
            if (scheme.startsWith("http")) {
                path = UnsafeUriCharactersEncoder.encodeHttpURI(path);
            } else {
                path = UnsafeUriCharactersEncoder.encode(path);
            }
        }

        // okay if we have user info in the path and they use @ in username or password,
        // then we need to encode them (but leave the last @ sign before the hostname)
        // this is needed as Camel end users may not encode their user info properly,
        // but expect this to work out of the box with Camel, and hence we need to
        // fix it for them
        int idxPath = path.indexOf('/');
        if (StringHelper.countChar(path, '@', idxPath) > 1) {
            String userInfoPath = idxPath > 0 ? path.substring(0, idxPath) : path;
            int max = userInfoPath.lastIndexOf('@');
            String before = userInfoPath.substring(0, max);
            // after must be from original path
            String after = path.substring(max);

            // replace the @ with %40
            before = before.replace("@", "%40");
            path = before + after;
        }

        // in case there are parameters we should reorder them
        String query = prepareQuery(u);
        if (query == null) {
            // no parameters then just return
            return buildUri(scheme, path, null);
        } else {
            Map<String, Object> parameters = URISupport.parseQuery(query, false, false);
            if (parameters.size() == 1) {
                // only 1 parameter need to create new query string
                query = URISupport.createQueryString(parameters);
            } else {
                // reorder parameters a..z
                final Set<String> keySet = parameters.keySet();
                final String[] parametersArray = keySet.toArray(new String[0]);
                Arrays.sort(parametersArray);

                // build uri object with sorted parameters
                query = URISupport.createQueryString(parametersArray, parameters, true);
            }
            return buildUri(scheme, path, query);
        }
    }

    /**
     * The fast parser for normalizing Camel endpoint URIs when the URI is not complex and can be parsed in a much more
     * efficient way.
     *
     * @return the normalized uri, or <code>null</code> if the uri must be normalized by the complex normalizer
     */
    private static String doFastNormalizeUri(String[] parts) throws URISyntaxException {
        String scheme = parts[0];
        String path = parts[1];
        String query = parts[2];

        // in case there are parameters we should reorder them
        if (query == null) {
            // no parameters then just return
            return buildUri(scheme, path, null);
        } else {
            return buildReorderingParameters(scheme, path, query);
        }
    }

    private static String buildReorderingParameters(String scheme, String path, String query) throws URISyntaxException {
        Map<String, Object> parameters = URISupport.parseQuery(query, false, false);

        final String[] keys = parameters.keySet().toArray(new String[0]);
        if (keys.length > 1) {
            // reorder parameters a..z
            Arrays.sort(keys);
        }
        // always rebuild the query, even if the keys were already in order, so the output does not
        // depend on the incidental original parameter order. Escape only the characters that are
        // genuinely unsafe in a URI (as UnsafeUriCharactersEncoder does elsewhere in Camel) rather than
        // the much more aggressive application/x-www-form-urlencoded encoding used by
        // createQueryString()/URLEncoder, which would needlessly percent-encode characters that are
        // legal unescaped in a URI query, such as ':' (eg host:port) or '/' (eg produces=application/json)
        query = buildSafeQueryString(keys, parameters);
        if (query.indexOf('%') != -1) {
            // a key or value needed a percent escape (such as = or # in a value), and a uri with % is normalized by
            // the complex normalizer, which form-encodes the whole query and also encodes the path (such as # and all
            // but the last @ of the user info); let the complex normalizer normalize this uri as well, so normalizing a
            // normalized uri gives the same uri (the fast parser only takes uris without %, so all % come from here)
            return null;
        }
        return buildUri(scheme, path, query);
    }

    private static String buildSafeQueryString(String[] sortedKeys, Map<String, Object> parameters) {
        if (parameters.isEmpty()) {
            return EMPTY_QUERY_STRING;
        }

        StringBuilder sb = new StringBuilder(128);
        boolean first = true;
        for (String key : sortedKeys) {
            Object value = parameters.get(key);
            if (value instanceof List<?> l && l.isEmpty()) {
                // an empty list has no values
                continue;
            }
            if (first) {
                first = false;
            } else {
                sb.append('&');
            }

            if (value instanceof List) {
                List<String> list = (List<String>) value;
                for (Iterator<String> it = list.iterator(); it.hasNext();) {
                    appendSafeQueryStringParameter(key, it.next(), sb);
                    if (it.hasNext()) {
                        sb.append('&');
                    }
                }
            } else {
                String s = value != null ? value.toString() : null;
                appendSafeQueryStringParameter(key, s, sb);
            }
        }
        return sb.toString();
    }

    private static void appendSafeQueryStringParameter(String key, String value, StringBuilder sb) {
        sb.append(safeEncodeQueryPart(key));
        if (value == null) {
            return;
        }
        sb.append('=');
        String raw = URIScanner.resolveRaw(value);
        if (raw != null) {
            // do not encode RAW parameters unless it has %
            // need to replace % with %25 to avoid losing "%" when decoding
            sb.append(URIScanner.replacePercent(value));
        } else {
            sb.append(safeEncodeQueryPart(value));
        }
    }

    private static String safeEncodeQueryPart(String text) {
        // '&' and '=' are structurally significant in Camel's key=value&key=value query syntax
        // and must stay escaped inside a key or value even though they are otherwise legal, unescaped
        // characters in a URI query per RFC 3986 - UnsafeUriCharactersEncoder does not escape them
        // as it is also used outside of this query-value context
        String encoded = UnsafeUriCharactersEncoder.encode(text).replace("&", "%26").replace("=", "%3D");
        // a space as +, as the complex normalizer (createQueryString) writes it; the fast parser only takes uris
        // without %, so %20 here is always a space
        return encoded.replace("%20", "+");
    }

    private static String buildUri(String scheme, String path, String query) {
        // must include :// to do a correct URI all components can work with
        int len = scheme.length() + 3 + path.length();
        if (query != null) {
            len += 1 + query.length();
            StringBuilder sb = new StringBuilder(len);
            sb.append(scheme).append("://").append(path).append('?').append(query);
            return sb.toString();
        } else {
            StringBuilder sb = new StringBuilder(len);
            sb.append(scheme).append("://").append(path);
            return sb.toString();
        }
    }

    public static Map<String, Object> extractProperties(Map<String, Object> properties, String optionPrefix) {
        Map<String, Object> rc = new LinkedHashMap<>(properties.size());

        for (Iterator<Map.Entry<String, Object>> it = properties.entrySet().iterator(); it.hasNext();) {
            Map.Entry<String, Object> entry = it.next();
            String name = entry.getKey();
            if (name.startsWith(optionPrefix)) {
                Object value = properties.get(name);
                name = name.substring(optionPrefix.length());
                rc.put(name, value);
                it.remove();
            }
        }

        return rc;
    }

    private static String makeUri(String uriWithoutQuery, String query) {
        int len = uriWithoutQuery.length();
        if (query != null) {
            len += 1 + query.length();
            StringBuilder sb = new StringBuilder(len);
            sb.append(uriWithoutQuery).append('?').append(query);
            return sb.toString();
        } else {
            StringBuilder sb = new StringBuilder(len);
            sb.append(uriWithoutQuery);
            return sb.toString();
        }
    }

    public static String getDecodeQuery(final String uri) {
        try {
            URI u = new URI(uri);
            String query = URISupport.prepareQuery(u);
            String uriWithoutQuery = URISupport.stripQuery(uri);
            if (query == null) {
                return uriWithoutQuery;
            } else {
                Map<String, Object> parameters = URISupport.parseQuery(query, false, false);
                if (parameters.size() == 1) {
                    // only 1 parameter need to create new query string
                    query = URISupport.createQueryString(parameters);
                } else {
                    // reorder parameters a..z
                    final Set<String> keySet = parameters.keySet();
                    final String[] parametersArray = keySet.toArray(new String[0]);
                    Arrays.sort(parametersArray);

                    // build uri object with sorted parameters
                    query = URISupport.createQueryString(parametersArray, parameters, true);
                }
                return makeUri(uriWithoutQuery, query);
            }
        } catch (URISyntaxException ex) {
            return null;
        }
    }

    public static String pathAndQueryOf(final URI uri) {
        final String path = uri.getPath();

        String pathAndQuery = path;
        if (ObjectHelper.isEmpty(path)) {
            pathAndQuery = "/";
        }

        final String query = uri.getQuery();
        if (ObjectHelper.isNotEmpty(query)) {
            pathAndQuery += "?" + query;
        }

        return pathAndQuery;
    }

    public static String joinPaths(final String... paths) {
        if (paths == null || paths.length == 0) {
            return "";
        }

        final StringBuilder joined = new StringBuilder(paths.length * 64);

        boolean addedLast = false;
        for (int i = paths.length - 1; i >= 0; i--) {
            String path = paths[i];
            if (ObjectHelper.isNotEmpty(path)) {
                if (addedLast) {
                    path = stripSuffix(path, "/");
                }

                addedLast = true;

                if (path.charAt(0) == '/') {
                    joined.insert(0, path);
                } else {
                    if (i > 0) {
                        joined.insert(0, '/').insert(1, path);
                    } else {
                        joined.insert(0, path);
                    }
                }
            }
        }

        return joined.toString();
    }

    public static String buildMultiValueQuery(String key, Iterable<Object> values) {
        StringBuilder sb = new StringBuilder(256);
        for (Object v : values) {
            if (!sb.isEmpty()) {
                sb.append("&");
            }
            sb.append(key);
            sb.append("=");
            sb.append(v);
        }
        return sb.toString();
    }

    /**
     * Remove white-space noise from uri, xxxUri attributes, eg new lines, and tabs etc, which allows end users to
     * format their Camel routes in more human-readable format, but at runtime those attributes must be trimmed. The
     * parser removes most of the noise, but keeps spaces in the attribute values
     */
    public static String removeNoiseFromUri(String uri) {
        String before = StringHelper.before(uri, "?");
        String after = StringHelper.after(uri, "?");

        if (before != null && after != null) {
            String changed = after.replaceAll("&\\s+", "&").trim();
            if (!after.equals(changed)) {
                return before.trim() + "?" + changed;
            }
        }
        return uri;
    }

}
