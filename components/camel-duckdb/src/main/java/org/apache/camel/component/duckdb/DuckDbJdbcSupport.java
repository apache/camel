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

import java.util.Properties;

import org.apache.camel.util.ObjectHelper;
import org.duckdb.DuckDBDriver;

final class DuckDbJdbcSupport {

    private DuckDbJdbcSupport() {
    }

    static String resolveJdbcUrl(String jdbcUrl, String databasePath) {
        if (ObjectHelper.isNotEmpty(jdbcUrl)) {
            return jdbcUrl.trim();
        }
        if (ObjectHelper.isEmpty(databasePath) || ":memory:".equals(databasePath.trim())) {
            return "jdbc:duckdb:";
        }
        return "jdbc:duckdb:" + databasePath.trim();
    }

    static Properties connectionProperties(boolean readOnly) {
        Properties properties = new Properties();
        if (readOnly) {
            properties.setProperty(DuckDBDriver.DUCKDB_READONLY_PROPERTY, "true");
        }
        return properties;
    }

    static String escapeSqlLiteral(String value) {
        return value.replace("'", "''");
    }

    /**
     * Quotes a single SQL identifier such as a column name. A name that begins with a double quote is used as it is,
     * and must be one quoted identifier, with every inner double quote doubled.
     */
    static String quoteIdentifier(String identifier) {
        String trimmed = identifier.trim();
        if (trimmed.startsWith("\"")) {
            if (!isQuotedIdentifier(trimmed)) {
                throw new DuckDbException(
                        "Invalid identifier: " + identifier + ". A name that begins with a double quote must be one"
                                          + " quoted identifier, with every inner double quote doubled.");
            }
            return trimmed;
        }
        return '"' + trimmed.replace("\"", "\"\"") + '"';
    }

    /**
     * Quotes a possibly qualified SQL identifier such as {@code schema.table}, quoting each segment on its own so the
     * qualification is preserved. A segment in double quotes can contain dots, such as {@code "my.schema"."events"}.
     */
    static String quoteQualifiedIdentifier(String identifier) {
        String trimmed = identifier.trim();
        StringBuilder sb = new StringBuilder();
        int start = 0;
        while (true) {
            int end = segmentEnd(trimmed, start);
            String segment = trimmed.substring(start, end);
            if (segment.isBlank()) {
                throw new DuckDbException("Invalid identifier: " + identifier + ". A qualified name has an empty segment.");
            }
            if (!sb.isEmpty()) {
                sb.append('.');
            }
            sb.append(quoteIdentifier(segment));
            if (end == trimmed.length()) {
                return sb.toString();
            }
            start = end + 1;
        }
    }

    /**
     * Returns the index of the dot that ends the segment that begins at {@code start}, or the length of the text. A dot
     * inside a quoted segment does not end the segment.
     */
    private static int segmentEnd(String text, int start) {
        int i = start;
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        if (i < text.length() && text.charAt(i) == '"') {
            i++;
            while (i < text.length()) {
                if (text.charAt(i) == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        // a doubled quote is part of the name
                        i++;
                    } else {
                        // the closing quote
                        i++;
                        break;
                    }
                }
                i++;
            }
        }
        int dot = text.indexOf('.', i);
        return dot < 0 ? text.length() : dot;
    }

    /**
     * Whether the text is one quoted identifier: it starts and ends with a double quote, and every double quote in
     * between is doubled.
     */
    private static boolean isQuotedIdentifier(String text) {
        int last = text.length() - 1;
        if (last < 1 || text.charAt(0) != '"' || text.charAt(last) != '"') {
            return false;
        }
        int i = 1;
        while (i < last) {
            if (text.charAt(i) == '"') {
                if (i + 1 < last && text.charAt(i + 1) == '"') {
                    // a doubled quote is part of the name
                    i += 2;
                    continue;
                }
                return false;
            }
            i++;
        }
        return true;
    }
}
