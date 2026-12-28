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
package org.apache.camel.component.platform.http.spi;

import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.apache.camel.support.http.HttpMethodRestrictHelper;

/**
 * An HTTP method.
 */
public enum Method {
    GET,
    HEAD,
    POST,
    PUT,
    DELETE,
    TRACE,
    OPTIONS,
    CONNECT,
    PATCH,
    /**
     * A safe and idempotent request with a body (RFC 10008).
     */
    QUERY;

    private static final Set<Method> ALL = Collections.unmodifiableSet(EnumSet.complementOf(EnumSet.of(QUERY)));

    /**
     * The methods of a consumer without a restriction, which {@link #parseList(String)} returns for {@code all}.
     * {@link #QUERY}, which was added later, is not one of them: an engine that serves each of these methods keeps
     * serving the same methods, and a list of these methods is still no restriction. An engine that does not check the
     * method when there is no restriction, such as camel-platform-http-vertx, serves a QUERY too.
     */
    public static Set<Method> getAll() {
        return ALL;
    }

    /**
     * Parse the given comma separated {@code methodList} to a {@link Set} of {@link Method}s. Each entry is trimmed and
     * compared ignoring case, and empty entries are ignored. If {@code methodList} is {@code null} or lists {@code all}
     * or each of the methods of {@link #getAll()}, returns {@link #getAll()}.
     *
     * @param  methodList               a comma separated list of HTTP method names.
     * @return                          a {@link Set} of {@link Method}s
     * @throws IllegalArgumentException if {@code methodList} is blank, has only empty entries, or has a name that is
     *                                  not a {@link Method}
     */
    public static Set<Method> parseList(String methodList) {
        List<String> names = HttpMethodRestrictHelper.parse(methodList);
        if (names == null) {
            return ALL;
        }
        Set<Method> result = EnumSet.noneOf(Method.class);
        for (String name : names) {
            result.add(Method.valueOf(name));
        }
        if (result.containsAll(ALL)) {
            return ALL;
        } else if (result.size() == 1) {
            return Collections.singleton(result.iterator().next());
        } else {
            return Collections.unmodifiableSet(result);
        }
    }
}
