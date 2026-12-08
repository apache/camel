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
package org.apache.camel.support.http;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Helper for the {@code httpMethodRestrict} option of the HTTP consumers.
 * <p/>
 * The option is a comma-separated list of HTTP method names, such as {@code GET,POST}. Each entry is trimmed, and a
 * request method is allowed when it equals one of the entries, ignoring case. The value {@link #ALL} (ignoring case)
 * allows every method, as does not setting the option. A blank value, or a list with only empty entries, is a
 * configuration error.
 */
public final class HttpMethodRestrictHelper {

    /**
     * The value that allows every HTTP method.
     */
    public static final String ALL = "all";

    private HttpMethodRestrictHelper() {
    }

    /**
     * Parses the given {@code httpMethodRestrict} value.
     *
     * @param  restrict                 the comma-separated list of HTTP methods, may be {@code null}
     * @return                          the method names, trimmed, in upper case and without duplicates, in the order
     *                                  given; or {@code null} when every method is allowed (the value is {@code null}
     *                                  or lists {@link #ALL})
     * @throws IllegalArgumentException if the value is blank or has only empty entries
     */
    public static List<String> parse(String restrict) {
        if (restrict == null) {
            return null;
        }
        List<String> answer = new ArrayList<>();
        for (String entry : restrict.split(",")) {
            String name = entry.trim();
            if (ALL.equalsIgnoreCase(name)) {
                return null;
            }
            if (!name.isEmpty()) {
                name = name.toUpperCase(Locale.ENGLISH);
                if (!answer.contains(name)) {
                    answer.add(name);
                }
            }
        }
        if (answer.isEmpty()) {
            throw new IllegalArgumentException(
                    "The httpMethodRestrict option has no HTTP method: '" + restrict
                                               + "'. Use " + ALL + " to allow every HTTP method, or leave the option unset.");
        }
        return Collections.unmodifiableList(answer);
    }

    /**
     * Checks that the given {@code httpMethodRestrict} value is valid.
     *
     * @param  restrict                 the comma-separated list of HTTP methods, may be {@code null}
     * @throws IllegalArgumentException if the value is blank or has only empty entries
     */
    public static void validate(String restrict) {
        parse(restrict);
    }

    /**
     * Whether the given {@code httpMethodRestrict} value allows every HTTP method: it is {@code null}, or one of its
     * entries is {@link #ALL}.
     *
     * @param  restrict the comma-separated list of HTTP methods, may be {@code null}
     * @return          {@code true} if every method is allowed
     */
    public static boolean isAllMethods(String restrict) {
        return restrict == null || isListed(restrict, ALL);
    }

    /**
     * Whether the request method is allowed by the given {@code httpMethodRestrict} value.
     *
     * @param  restrict the comma-separated list of HTTP methods, may be {@code null} to allow every method
     * @param  method   the HTTP method of the request
     * @return          {@code true} if the method is allowed
     */
    public static boolean isMethodAllowed(String restrict, String method) {
        if (restrict == null) {
            return true;
        }
        if (method == null) {
            return false;
        }
        return isListed(restrict, method) || isListed(restrict, ALL);
    }

    /**
     * Whether the given method is one of the entries of the {@code httpMethodRestrict} value. Unlike
     * {@link #isMethodAllowed(String, String)}, the value {@link #ALL} does not list a method.
     *
     * @param  restrict the comma-separated list of HTTP methods, may be {@code null}
     * @param  method   the HTTP method
     * @return          {@code true} if the method is one of the entries
     */
    public static boolean isListed(String restrict, String method) {
        if (restrict == null || method == null || method.isEmpty()) {
            return false;
        }
        int len = restrict.length();
        int start = 0;
        while (start <= len) {
            int end = restrict.indexOf(',', start);
            if (end == -1) {
                end = len;
            }
            int from = start;
            int to = end;
            while (from < to && restrict.charAt(from) <= ' ') {
                from++;
            }
            while (to > from && restrict.charAt(to - 1) <= ' ') {
                to--;
            }
            if (to - from == method.length() && restrict.regionMatches(true, from, method, 0, method.length())) {
                return true;
            }
            start = end + 1;
        }
        return false;
    }
}
