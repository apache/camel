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
package org.apache.camel.dsl.jbang.verify;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The options of an endpoint or EIP as the route gives them: by name, as text, in the order they were given. An option
 * that is not given has the default of Camel, which the model knows.
 */
record Options(Map<String, String> values) {

    static final Options NONE = new Options(Map.of());

    Options {
        values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    Options with(String name, String value) {
        Map<String, String> copy = new LinkedHashMap<>(values);
        copy.put(name, value);
        return new Options(copy);
    }

    boolean isSet(String name) {
        return values.containsKey(name);
    }

    String get(String name, String defaultValue) {
        return values.getOrDefault(name, defaultValue);
    }

    boolean bool(String name, boolean defaultValue) {
        String value = values.get(name);
        return value == null ? defaultValue : Boolean.parseBoolean(value);
    }

    /**
     * The options as the query of an endpoint URI, such as {@code ?noop=true}, or empty.
     */
    String query() {
        if (values.isEmpty()) {
            return "";
        }
        return values.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue())
                .collect(Collectors.joining("&", "?", ""));
    }
}
