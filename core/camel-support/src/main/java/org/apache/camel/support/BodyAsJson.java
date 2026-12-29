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
package org.apache.camel.support;

import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * A body that is data (a Map, a collection or an array of objects) as JSON, together with the Java types that JSON does
 * not have, such as the decimals and the time of a row of a database. With them a tool can make the same body again
 * (CAMEL-29020).
 *
 * @param json  the body as JSON data: maps, lists, text, numbers and booleans. A date, a time and a UUID are text.
 * @param types the Java type of the values that are not what the JSON says, by the path of the value in the body, where
 *              a * stands for any item of a list: {@code /created=java.sql.Timestamp}. Empty when there are none.
 */
record BodyAsJson(Object json, JsonObject types) {

    // the values under a * do not have one type
    private static final String MIXED = "";

    /**
     * @return the body as JSON, or null for another body, for data that JSON cannot hold (such as an object) and for
     *         data longer than maxChars as JSON text, as JSON cut short is no JSON
     */
    static BodyAsJson of(Object body, int maxChars) {
        if (!(body instanceof Map || body instanceof Collection || body instanceof Object[])) {
            return null;
        }
        try {
            Map<String, String> types = new LinkedHashMap<>();
            String text = Jsoner.serialize(copy(body, "", types));
            if (maxChars > 0 && text.length() > maxChars) {
                return null;
            }
            JsonObject answer = new JsonObject();
            types.forEach((path, type) -> {
                if (!isJsonType(type)) {
                    answer.put(path, type);
                }
            });
            // as JSON types only, so the dump serializes whatever the body held
            return new BodyAsJson(Jsoner.deserialize(text), answer);
        } catch (Exception e) {
            // data that JSON cannot hold: the text of the body says it
            return null;
        }
    }

    /** The value with the dates in it as text, which JSON does not have. */
    private static Object copy(Object value, String path, Map<String, String> types) {
        if (value == null) {
            return null;
        }
        if (value instanceof Map<?, ?> map) {
            if (!path.isEmpty()) {
                // whether the keys are found in any case matters to a route that reads them
                type(map.getClass().getSimpleName().contains("CaseInsensitive")
                        ? ObjectHelper.classCanonicalName(map) : MIXED,
                        path, types);
            }
            Map<Object, Object> answer = new LinkedHashMap<>();
            map.forEach((k, v) -> answer.put(k,
                    copy(v, path + "/" + String.valueOf(k).replace("~", "~0").replace("/", "~1"), types)));
            return answer;
        }
        if (value instanceof Collection<?> collection) {
            JsonArray answer = new JsonArray();
            collection.forEach(v -> answer.add(copy(v, path + "/*", types)));
            return answer;
        }
        if (value instanceof Object[] array) {
            JsonArray answer = new JsonArray();
            for (Object v : array) {
                answer.add(copy(v, path + "/*", types));
            }
            return answer;
        }
        type(ObjectHelper.classCanonicalName(value), path, types);
        String date = dateAsText(value);
        return date != null ? date : value;
    }

    private static void type(String type, String path, Map<String, String> types) {
        types.merge(path, type != null ? type : MIXED, (a, b) -> a.equals(b) ? a : MIXED);
    }

    private static boolean isJsonType(String type) {
        return MIXED.equals(type) || "java.lang.String".equals(type) || "java.lang.Boolean".equals(type)
                || "java.lang.Integer".equals(type) || "java.lang.Double".equals(type);
    }

    private static String dateAsText(Object value) {
        String pkg = value.getClass().getPackageName();
        if (value instanceof UUID || "java.time".equals(pkg)) {
            return value.toString();
        }
        // those of java.sql have a text without a time zone, as the database has them
        return value instanceof Date date ? "java.sql".equals(pkg) ? date.toString() : date.toInstant().toString() : null;
    }
}
