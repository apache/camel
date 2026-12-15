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
package org.apache.camel.component.sql;

import org.apache.camel.spi.Metadata;

/**
 * SQL Constants.
 */
public final class SqlConstants {

    /**
     * The query to run instead of the query of the endpoint. This header is ignored unless the endpoint enables
     * allowQueryFromHeader=true (disabled by default). The placeholder is replaced with ? as in the query of the
     * endpoint (usePlaceholder), so a parameter can be written as # or ?.
     */
    @Metadata(label = "producer", description = "The query to run instead of the query of the endpoint. This header is" +
                                                " ignored unless the endpoint enables allowQueryFromHeader=true (disabled" +
                                                " by default). The placeholder is replaced with ? as in the query of the" +
                                                " endpoint (usePlaceholder), so a parameter can be written as # or ?.",
              javaType = "String")
    public static final String SQL_QUERY = "CamelSqlQuery";
    /**
     * The number of rows updated by a query that is not a select, as an Integer (Statement.getUpdateCount). With
     * batch=true, the sum of the update counts of the batch items; an item the JDBC driver returns no count for
     * (Statement.SUCCESS_NO_INFO) is not counted, so the value can be lower than the number of rows updated, or 0.
     */
    @Metadata(label = "producer", description = "The number of rows updated by a query that is not a select, as an" +
                                                " Integer (Statement.getUpdateCount). With batch=true, the sum of the update counts"
                                                +
                                                " of the batch items; an item the JDBC driver returns no count for" +
                                                " (Statement.SUCCESS_NO_INFO) is not counted, so the value can be lower" +
                                                " than the number of rows updated, or 0.",
              javaType = "Integer", important = true)
    public static final String SQL_UPDATE_COUNT = "CamelSqlUpdateCount";
    /**
     * The number of rows returned for {@code select} operations, returned as an {@code Integer} object. This header is
     * not provided when using outputType=StreamList.
     */
    @Metadata(label = "producer", description = "The number of rows returned for `select` operations, returned as an" +
                                                " `Integer` object. This header is not provided when using" +
                                                " outputType=StreamList.",
              javaType = "Integer", important = true)
    public static final String SQL_ROW_COUNT = "CamelSqlRowCount";

    /**
     * Whether to retrieve the keys that the database generates for an insert (Statement.RETURN_GENERATED_KEYS) into the
     * CamelSqlGeneratedKeyRows and CamelSqlGeneratedKeysRowCount headers.
     */
    @Metadata(label = "producer", description = "Whether to retrieve the keys that the database generates for an insert" +
                                                " (Statement.RETURN_GENERATED_KEYS) into the CamelSqlGeneratedKeyRows and" +
                                                " CamelSqlGeneratedKeysRowCount headers.",
              javaType = "Boolean",
              defaultValue = "false")
    public static final String SQL_RETRIEVE_GENERATED_KEYS = "CamelSqlRetrieveGeneratedKeys";

    /**
     * The columns of the generated keys to retrieve: a String[] of column names or an int[] of column indexes, passed
     * to Connection.prepareStatement. Only used with CamelSqlRetrieveGeneratedKeys=true; some databases, such as
     * Oracle, need it.
     *
     * @see <a href="http://docs.oracle.com/javase/6/docs/api/java/sql/Statement.html#execute(java.lang.String, int[])">
     *      java.sql.Statement.execute(java.lang.String, int[])</a>
     * @see <a
     *      href="http://docs.oracle.com/javase/6/docs/api/java/sql/Statement.html#execute(java.lang.String, java.lang.String[])">
     *      java.sql.Statement.execute(java.lang.String, java.lang.String[])</a>
     */
    @Metadata(label = "producer", description = "The columns of the generated keys to retrieve: a String[] of column" +
                                                " names or an int[] of column indexes, passed to" +
                                                " Connection.prepareStatement. Only used with" +
                                                " CamelSqlRetrieveGeneratedKeys=true; some databases, such as Oracle," +
                                                " need it.",
              javaType = "String[] or int[]")
    public static final String SQL_GENERATED_COLUMNS = "CamelSqlGeneratedColumns";

    /**
     * The number of rows of generated keys in the CamelSqlGeneratedKeyRows header.
     */
    @Metadata(label = "producer", description = "The number of rows of generated keys in the CamelSqlGeneratedKeyRows" +
                                                " header.",
              javaType = "Integer")
    public static final String SQL_GENERATED_KEYS_ROW_COUNT = "CamelSqlGeneratedKeysRowCount";

    /**
     * The generated keys: a List with a Map of the column names and their values for each generated row; an empty List
     * for a select.
     */
    @Metadata(label = "producer", description = "The generated keys: a List with a Map of the column names and their" +
                                                " values for each generated row; an empty List for a select.",
              javaType = "List<Map<String, Object>>")
    public static final String SQL_GENERATED_KEYS_DATA = "CamelSqlGeneratedKeyRows";

    /**
     * The parameter values with useMessageBodyForSql=true, used instead of the message body: a List, an array or an
     * Iterator for the positional parameters, or a Map for the named ones. With batch=true, a List or an Iterator with
     * such values for each item.
     */
    @Metadata(label = "producer", description = "The parameter values with useMessageBodyForSql=true, used instead of the" +
                                                " message body: a List, an array or an Iterator for the positional" +
                                                " parameters, or a Map for the named ones. With batch=true, a List or an" +
                                                " Iterator with such values for each item.",
              javaType = "Iterator")
    public static final String SQL_PARAMETERS = "CamelSqlParameters";

    /**
     * A DataSource to run the query on instead of the DataSource of the endpoint, for example to use another database.
     * The template.* options of the endpoint apply to it too.
     */
    @Metadata(label = "producer",
              description = "A DataSource to run the query on instead of the DataSource of the endpoint, for example to" +
                            " use another database. The template.* options of the endpoint apply to it too.",
              javaType = "javax.sql.DataSource")
    public static final String SQL_DATA_SOURCE = "CamelSqlDataSource";

    private SqlConstants() {
        // Utility class
    }
}
