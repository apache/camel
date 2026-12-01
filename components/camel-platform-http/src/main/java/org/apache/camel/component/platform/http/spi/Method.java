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
import java.util.Locale;
import java.util.Set;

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
    PATCH;

    private static final Set<Method> ALL = Collections.unmodifiableSet(EnumSet.allOf(Method.class));

    public static Set<Method> getAll() {
        return ALL;
    }

    /**
     * Parse the given comma separated {@code methodList} to a {@link Set} of {@link Method}s. If {@code methodList} is
     * empty, blank, or {@code null} returns {@link #ALL}. Empty entries in the list are ignored.
     *
     * @param  methodList a comma separated list of HTTP method names.
     * @return            a {@link Set} of {@link Method}s
     */
    public static Set<Method> parseList(String methodList) {
        if (methodList == null) {
            return ALL;
        }
        Set<Method> result = EnumSet.noneOf(Method.class);
        for (String method : methodList.split(",")) {
            String name = method.trim();
            if (!name.isEmpty()) {
                result.add(Method.valueOf(name.toUpperCase(Locale.ROOT)));
            }
        }
        if (result.isEmpty() || ALL.equals(result)) {
            return ALL;
        } else if (result.size() == 1) {
            return Collections.singleton(result.iterator().next());
        } else {
            return Collections.unmodifiableSet(result);
        }
    }
}
