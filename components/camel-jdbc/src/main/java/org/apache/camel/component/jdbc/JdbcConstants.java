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
package org.apache.camel.component.jdbc;

import org.apache.camel.spi.Metadata;

/**
 * JDBC Constants
 */
public final class JdbcConstants {

    @Metadata(label = "producer",
              description = "The update count (Statement.getUpdateCount()) of a statement that returns no\n" +
                            "`ResultSet`, such as an `INSERT`, `UPDATE`, `DELETE` or DDL statement; the body is\n" +
                            "then unchanged.",
              javaType = "int")
    public static final String JDBC_UPDATE_COUNT = "CamelJdbcUpdateCount";
    @Metadata(label = "producer",
              description = "The number of rows in the `List` body of a select with `outputType=SelectList`\n" +
                            "(at most `readSize` when it is set).",
              javaType = "int")
    public static final String JDBC_ROW_COUNT = "CamelJdbcRowCount";
    @Metadata(label = "producer", description = "The column names of the `ResultSet` of a select, in column order, as a\n" +
                                                "`java.util.Set`.",
              javaType = "Set<String>")
    public static final String JDBC_COLUMN_NAMES = "CamelJdbcColumnNames";
    @Metadata(label = "producer",
              description = "The values of the query parameters when `useHeadersAsParameters` has been enabled: a\n" +
                            "`java.util.Map` with the values of the named parameters, or a `java.util.List` with the\n" +
                            "values of the positional placeholders, in order (a single value for one placeholder).",
              javaType = "Object")
    public static final String JDBC_PARAMETERS = "CamelJdbcParameters";

    /**
     * Boolean input header. Set its value to true to retrieve generated keys, default is false
     */
    @Metadata(label = "producer",
              description = "Set to true to retrieve the keys that the database generates for the statement,\n" +
                            "such as an `INSERT` (`Statement.getGeneratedKeys()`), into the\n" +
                            "`CamelGeneratedKeysRows` and `CamelGeneratedKeysRowCount` headers.",
              javaType = "Boolean",
              defaultValue = "false")
    public static final String JDBC_RETRIEVE_GENERATED_KEYS = "CamelRetrieveGeneratedKeys";

    /**
     * <tt>String[]</tt> or <tt>int[]</tt> input header - optional Set it to specify the expected generated columns,
     * see:
     *
     * @see <a href="http://docs.oracle.com/javase/6/docs/api/java/sql/Statement.html#execute(java.lang.String, int[])">
     *      java.sql.Statement.execute(java.lang.String, int[])</a>
     * @see <a
     *      href="http://docs.oracle.com/javase/6/docs/api/java/sql/Statement.html#execute(java.lang.String, java.lang.String[])">
     *      java.sql.Statement.execute(java.lang.String, java.lang.String[])</a>
     */
    @Metadata(label = "producer", description = "The columns whose generated values to return when\n" +
                                                "`CamelRetrieveGeneratedKeys` is true: a `String[]` of column names or an `int[]` of\n"
                                                +
                                                "column indexes. When not set, the driver chooses the columns\n" +
                                                "(`Statement.RETURN_GENERATED_KEYS`); any other type fails the exchange.",
              javaType = "String[] or int[]")
    public static final String JDBC_GENERATED_COLUMNS = "CamelGeneratedColumns";

    /**
     * int output header giving the number of rows of generated keys
     */
    @Metadata(label = "producer", description = "The number of rows of generated keys in the `CamelGeneratedKeysRows` header.",
              javaType = "int")
    public static final String JDBC_GENERATED_KEYS_ROW_COUNT = "CamelGeneratedKeysRowCount";

    /**
     * <tt>List<Map<String, Object>></tt> output header containing the generated keys retrieved
     */
    @Metadata(label = "producer",
              description = "The generated keys of the statement: a `List` with a `Map` of the key column\n" +
                            "names and values per row.",
              javaType = "List<Map<String, Object>>")
    public static final String JDBC_GENERATED_KEYS_DATA = "CamelGeneratedKeysRows";

    private JdbcConstants() {
        // Utility class
    }
}
