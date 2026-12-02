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
package org.apache.camel.component.duckdb;

import java.sql.Array;
import java.sql.Blob;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Struct;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.duckdb.DuckDBStruct;

final class DuckDbResultSetMapper {

    private DuckDbResultSetMapper() {
    }

    static List<Map<String, Object>> toListMap(ResultSet resultSet) throws Exception {
        List<Map<String, Object>> rows = new ArrayList<>();
        ResultSetMetaData meta = resultSet.getMetaData();
        int columnCount = meta.getColumnCount();
        while (resultSet.next()) {
            Map<String, Object> row = new LinkedHashMap<>();
            for (int i = 1; i <= columnCount; i++) {
                row.put(meta.getColumnLabel(i), resultSet.getObject(i));
            }
            rows.add(row);
        }
        return rows;
    }

    static String toJson(List<Map<String, Object>> rows) {
        JsonArray array = new JsonArray();
        for (Map<String, Object> row : rows) {
            JsonObject object = new JsonObject();
            row.forEach((key, value) -> object.put(key, toJsonValue(value)));
            array.add(object);
        }
        return array.toJson();
    }

    /**
     * Converts a JDBC value to a type that Jsoner can serialize: temporal values and UUID become text, binary values
     * become Base64 text, SQL arrays become lists and structs become maps.
     */
    private static Object toJsonValue(Object value) {
        if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean) {
            return value;
        }
        try {
            if (value instanceof Timestamp ts) {
                return DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(ts.toLocalDateTime());
            }
            if (value instanceof Date date) {
                return date.toLocalDate().toString();
            }
            if (value instanceof Time time) {
                return DateTimeFormatter.ISO_LOCAL_TIME.format(time.toLocalTime());
            }
            if (value instanceof LocalTime localTime) {
                return DateTimeFormatter.ISO_LOCAL_TIME.format(localTime);
            }
            if (value instanceof OffsetDateTime offsetDateTime) {
                return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(offsetDateTime);
            }
            if (value instanceof OffsetTime offsetTime) {
                return DateTimeFormatter.ISO_OFFSET_TIME.format(offsetTime);
            }
            if (value instanceof Blob blob) {
                return Base64.getEncoder().encodeToString(blob.getBytes(1, (int) blob.length()));
            }
            if (value instanceof byte[] bytes) {
                return Base64.getEncoder().encodeToString(bytes);
            }
            if (value instanceof Array array) {
                return toJsonValue(array.getArray());
            }
            if (value instanceof Struct struct) {
                return toJsonValue(struct instanceof DuckDBStruct duckStruct
                        ? duckStruct.getMap() : Arrays.asList(struct.getAttributes()));
            }
        } catch (SQLException e) {
            throw new DuckDbException("Cannot convert a result value to JSON: " + e.getMessage(), e);
        }
        if (value instanceof Map<?, ?> map) {
            JsonObject object = new JsonObject();
            map.forEach((k, v) -> object.put(String.valueOf(k), toJsonValue(v)));
            return object;
        }
        if (value instanceof Collection<?> collection) {
            JsonArray array = new JsonArray();
            collection.forEach(v -> array.add(toJsonValue(v)));
            return array;
        }
        if (value instanceof Object[] objects) {
            return toJsonValue(Arrays.asList(objects));
        }
        return value.toString();
    }
}
