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
package org.apache.camel.maven;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/**
 * Descriptions of API methods and their parameters, for the methods whose source has no Javadoc (many SDKs are
 * generated without it) or a Javadoc that is wrong or unclear. They are read from a properties file of the component,
 * and win over the Javadoc of the source.
 * <p>
 * Keys, where {@code api} is the API name as in the catalog ({@code DEFAULT} for a component with a single unnamed
 * API):
 * <ul>
 * <li>{@code api.method}: the description of a method</li>
 * <li>{@code api.method.parameter}: the description of a parameter of one method</li>
 * <li>{@code api.*.parameter}: the description of a parameter of all the methods of the API</li>
 * <li>{@code *.parameter}: the description of a parameter of all the methods of all the APIs</li>
 * </ul>
 * The most specific key wins.
 */
final class ApiDescriptions {

    static final ApiDescriptions EMPTY = new ApiDescriptions(Map.of());

    private final Map<String, String> descriptions;

    private ApiDescriptions(Map<String, String> descriptions) {
        this.descriptions = descriptions;
    }

    static ApiDescriptions load(File file) throws IOException {
        if (file == null || !file.isFile()) {
            return EMPTY;
        }
        Properties props = new Properties();
        try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            props.load(reader);
        }
        Map<String, String> map = new TreeMap<>();
        for (String key : props.stringPropertyNames()) {
            String value = props.getProperty(key).trim();
            if (!value.isEmpty()) {
                map.put(key.trim(), value);
            }
        }
        return new ApiDescriptions(map);
    }

    boolean isEmpty() {
        return descriptions.isEmpty();
    }

    /**
     * The content, for the hash that tells whether the sources must be generated again.
     */
    @Override
    public String toString() {
        return descriptions.toString();
    }

    String methodDescription(String api, String method) {
        return escape(descriptions.get(api + "." + method));
    }

    String parameterDescription(String api, String method, String parameter) {
        String answer = descriptions.get(api + "." + method + "." + parameter);
        if (answer == null) {
            answer = descriptions.get(api + ".*." + parameter);
        }
        if (answer == null) {
            answer = descriptions.get("*." + parameter);
        }
        return escape(answer);
    }

    /**
     * The descriptions end up in Java string literals of the generated sources.
     */
    private static String escape(String text) {
        if (text == null) {
            return null;
        }
        return text.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
