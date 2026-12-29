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
package org.apache.camel.cli.connector;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import org.apache.camel.util.CaseInsensitiveMap;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * The Java types of a recorded message, to make the same body and headers of its JSON and text again (CAMEL-29020): a
 * route that starts from a stub then gets the row of the database, or the headers of the queue, as the real component
 * gave them.
 * <p>
 * The types are by path: {@code body} is the body, {@code body/created} a value in it (with * for any item of a list),
 * and {@code header/CamelFileLength} a header. A type is the name of a Java class, or {@link #MAP} and the like for
 * data that was recorded as JSON. Only the types listed here are made, and no class is loaded by its name: a value of
 * any other type stays text.
 */
public final class RecordedTypes {

    public static final String MAP = "Map";
    /** A Map that finds its keys in any case, as a row of a database is. */
    public static final String CASE_INSENSITIVE_MAP = "CaseInsensitiveMap";
    public static final String LIST = "List";
    public static final String SET = "Set";
    public static final String ARRAY = "Object[]";
    /** No value. */
    public static final String NULL = "null";
    public static final String TEXT = "java.lang.String";
    public static final String BYTES = "byte[]";

    public static final String BODY = "body";
    public static final String HEADER = "header/";

    private static final Set<String> DATA = Set.of(MAP, CASE_INSENSITIVE_MAP, LIST, SET, ARRAY);
    // as Date.toString() writes it: the text of a Date header
    private static final DateTimeFormatter DATE_TEXT = DateTimeFormatter.ofPattern("EEE MMM dd HH:mm:ss zzz yyyy", Locale.US);

    private static final Map<String, Function<String, Object>> VALUES = Map.ofEntries(
            Map.entry(TEXT, s -> s),
            Map.entry("java.lang.Boolean", Boolean::valueOf),
            Map.entry("java.lang.Byte", Byte::valueOf),
            Map.entry("java.lang.Short", Short::valueOf),
            Map.entry("java.lang.Integer", Integer::valueOf),
            Map.entry("java.lang.Long", Long::valueOf),
            Map.entry("java.lang.Float", Float::valueOf),
            Map.entry("java.lang.Double", Double::valueOf),
            Map.entry("java.math.BigDecimal", BigDecimal::new),
            Map.entry("java.math.BigInteger", BigInteger::new),
            Map.entry("java.util.UUID", UUID::fromString),
            Map.entry("java.util.Date", RecordedTypes::date),
            Map.entry("java.sql.Timestamp", Timestamp::valueOf),
            Map.entry("java.sql.Date", java.sql.Date::valueOf),
            Map.entry("java.sql.Time", Time::valueOf),
            Map.entry("java.time.Instant", Instant::parse),
            Map.entry("java.time.LocalDate", LocalDate::parse),
            Map.entry("java.time.LocalDateTime", LocalDateTime::parse),
            Map.entry("java.time.LocalTime", LocalTime::parse),
            Map.entry("java.time.OffsetDateTime", OffsetDateTime::parse),
            Map.entry("java.time.ZonedDateTime", ZonedDateTime::parse),
            Map.entry("java.time.Duration", Duration::parse),
            Map.entry(BYTES, s -> s.getBytes(StandardCharsets.UTF_8)));

    private final Map<String, String> types = new LinkedHashMap<>();

    public RecordedTypes(Map<String, ?> types) {
        types.forEach((path, type) -> this.types.put(path, String.valueOf(type)));
    }

    /** Whether a value of that type is made again: otherwise the route gets its text. */
    public static boolean isKnown(String type) {
        return NULL.equals(type) || DATA.contains(type) || VALUES.containsKey(type);
    }

    /** Whether a value of that type is recorded as JSON, and not as text. */
    public static boolean isData(String type) {
        return DATA.contains(type);
    }

    /**
     * The body as it was.
     *
     * @param  text        the body, or the file with it ({@code file:001.json})
     * @throws IOException when the file cannot be read
     */
    Object body(String text) throws IOException {
        String type = types.get(BODY);
        if (NULL.equals(type)) {
            return null;
        }
        byte[] bytes = text != null && text.startsWith("file:")
                ? Files.readAllBytes(Path.of(text.substring(5)))
                : text != null ? text.getBytes(StandardCharsets.UTF_8) : new byte[0];
        if (type == null || !isKnown(type)) {
            return bytes;
        }
        String value = new String(bytes, StandardCharsets.UTF_8);
        if (isData(type)) {
            try {
                return data(Jsoner.deserialize(value), BODY, type);
            } catch (Exception e) {
                throw new IllegalArgumentException("The recorded body is a " + type + ", but its file is not JSON: " + text, e);
            }
        }
        return value(value, type);
    }

    /** The body as it was, when it is in the JSON itself, and not in a file. */
    Object content(Object json) {
        String type = types.get(BODY);
        if (json == null || NULL.equals(type)) {
            return null;
        }
        if (json instanceof JsonObject || json instanceof JsonArray) {
            return data(json, BODY, type);
        }
        return type == null || !isKnown(type) || isData(type)
                ? json.toString().getBytes(StandardCharsets.UTF_8) : value(json.toString(), type);
    }

    /** The header as it was. */
    Object header(String name, Object json) {
        return value(json, HEADER + name);
    }

    /** The headers as they were. */
    Map<String, Object> headers(Collection<JsonObject> headers) {
        Map<String, Object> answer = new LinkedHashMap<>();
        if (headers != null) {
            for (JsonObject header : headers) {
                String name = header.getString("key");
                answer.put(name, header(name, header.get("value")));
            }
        }
        return answer;
    }

    private Object value(Object json, String path) {
        String type = types.get(path);
        if (json == null || NULL.equals(type)) {
            return null;
        }
        if (json instanceof JsonObject || json instanceof JsonArray) {
            return data(json, path, type);
        }
        if (type != null && VALUES.containsKey(type)) {
            return value(json.toString(), type);
        }
        return json instanceof BigDecimal number ? number(number) : json;
    }

    /** The value of a text; the text itself when it is not one of that type, such as one that --mask replaced. */
    private static Object value(String text, String type) {
        try {
            return VALUES.get(type).apply(text);
        } catch (IllegalArgumentException | DateTimeParseException e) {
            return text;
        }
    }

    private Object data(Object json, String path, String type) {
        if (json instanceof JsonObject object) {
            Map<String, Object> answer = type != null && type.contains("CaseInsensitive")
                    ? new CaseInsensitiveMap() : new LinkedHashMap<>();
            // a / or ~ in a key is escaped in a JSON pointer
            object.forEach((key, value) -> answer.put(key,
                    value(value, path + "/" + key.replace("~", "~0").replace("/", "~1"))));
            return answer;
        }
        if (json instanceof JsonArray array) {
            if (BYTES.equals(type)) {
                byte[] answer = new byte[array.size()];
                for (int i = 0; i < answer.length; i++) {
                    answer[i] = ((Number) array.get(i)).byteValue();
                }
                return answer;
            }
            List<Object> answer = new ArrayList<>();
            array.forEach(value -> answer.add(value(value, path + "/*")));
            return SET.equals(type) ? new LinkedHashSet<>(answer) : ARRAY.equals(type) ? answer.toArray() : answer;
        }
        throw new IllegalArgumentException("Not a JSON object or array");
    }

    /** A number without a type, as most JSON libraries read it. */
    private static Object number(BigDecimal number) {
        if (number.scale() > 0) {
            return number.doubleValue();
        }
        BigInteger integer = number.toBigInteger();
        if (integer.bitLength() < 32) {
            return integer.intValue();
        }
        return integer.bitLength() < 64 ? (Object) integer.longValue() : integer;
    }

    private static Date date(String text) {
        try {
            return Date.from(Instant.parse(text));
        } catch (DateTimeParseException e) {
            return Date.from(Instant.from(DATE_TEXT.parse(text)));
        }
    }
}
