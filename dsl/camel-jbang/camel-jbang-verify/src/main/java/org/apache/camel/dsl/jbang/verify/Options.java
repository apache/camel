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

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.apache.camel.util.TimeUtils;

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

    /**
     * Whether the option is given with a value other than false, as for an option that turns a mode on.
     */
    boolean on(String name) {
        return isSet(name) && !"false".equalsIgnoreCase(values.get(name));
    }

    String get(String name, String defaultValue) {
        return values.getOrDefault(name, defaultValue);
    }

    boolean bool(String name, boolean defaultValue) {
        String value = values.get(name);
        return value == null ? defaultValue : Boolean.parseBoolean(value);
    }

    /**
     * The rules for the options among {@code flags} whose value is not true or false, such as a property placeholder,
     * which {@link #bool} would read as false.
     */
    List<String> unreadFlags(List<String> flags) {
        List<String> rules = new ArrayList<>();
        for (String name : flags) {
            String value = values.get(name);
            if (value != null && !"true".equalsIgnoreCase(value.trim()) && !"false".equalsIgnoreCase(value.trim())) {
                rules.add(name + "=" + value + ": not true or false, such as a property placeholder the model does not"
                          + " resolve");
            }
        }
        return rules;
    }

    /**
     * The option as a number, or null when its value is not one, such as a property placeholder.
     */
    Integer number(String name, int defaultValue) {
        String value = values.get(name);
        if (value == null) {
            return defaultValue;
        }
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * The option as a duration in milliseconds, read as Camel reads it ({@code 5000}, {@code 5s}, {@code 1m30s}), or
     * null when its value is not one, such as a property placeholder.
     */
    Long duration(String name, long defaultValue) {
        String value = values.get(name);
        if (value == null) {
            return defaultValue;
        }
        try {
            return TimeUtils.toMilliSeconds(value.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * A limitation rule for each of the options, numbers or durations, whose value the model cannot read.
     */
    List<String> unread(List<String> numbers, List<String> durations) {
        List<String> rules = new ArrayList<>();
        for (String name : numbers) {
            if (number(name, 0) == null) {
                rules.add(name + "=" + values.get(name) + ": not a number the model can read, such as a property"
                          + " placeholder it does not resolve");
            }
        }
        for (String name : durations) {
            if (duration(name, 0) == null) {
                rules.add(name + "=" + values.get(name) + ": not a duration the model can read, such as a property"
                          + " placeholder it does not resolve");
            }
        }
        return rules;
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
