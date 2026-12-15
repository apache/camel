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

import org.apache.camel.spi.Metadata;

public final class DuckDbConstants {

    /**
     * The operation to perform for this message (execute, query, insert, copy or ping, in any case), instead of the
     * operation option.
     */
    @Metadata(description = "The operation to perform for this message (execute, query, insert, copy or ping, in any"
                            + " case), instead of the operation option.",
              javaType = "String")
    public static final String OPERATION = "CamelDuckDbOperation";
    /**
     * Overrides the database of the endpoint for one message: a short-lived connection to the DuckDB file at this path
     * is opened, and DuckDB creates the file when it does not exist. This header is ignored unless the endpoint enables
     * allowDatabasePathFromHeader=true (disabled by default).
     */
    @Metadata(description = "Overrides the database of the endpoint for one message: a short-lived connection to the"
                            + " DuckDB file at this path is opened, and DuckDB creates the file when it does not exist."
                            + " This header is ignored unless the endpoint enables allowDatabasePathFromHeader=true"
                            + " (disabled by default).",
              javaType = "String")
    public static final String DATABASE_PATH = "CamelDuckDbDatabasePath";
    /**
     * Overrides the target table configured on the endpoint.
     */
    @Metadata(description = "Overrides the target table configured on the endpoint.", javaType = "String")
    public static final String TABLE = "CamelDuckDbTable";
    /**
     * Overrides the SQL for query or execute operations. Takes precedence over the query option and the message body.
     */
    @Metadata(description = "Overrides the SQL for query or execute operations. Takes precedence over the query option"
                            + " and the message body.",
              javaType = "String")
    public static final String QUERY = "CamelDuckDbQuery";
    /**
     * The number of rows written or affected by the execute, insert or copy operation. DuckDB reports -1 for a
     * statement without a row count, such as CREATE TABLE.
     */
    @Metadata(description = "The number of rows written or affected by the execute, insert or copy operation. DuckDB"
                            + " reports -1 for a statement without a row count, such as CREATE TABLE.",
              javaType = "long")
    public static final String ROWS_WRITTEN = "CamelDuckDbRowsWritten";
    /**
     * The number of rows returned by a query.
     */
    @Metadata(description = "The number of rows returned by a query.", javaType = "long")
    public static final String ROWS_READ = "CamelDuckDbRowsRead";
    /**
     * The result of the ping operation: true when SELECT 1 returns 1.
     */
    @Metadata(description = "The result of the ping operation: true when SELECT 1 returns 1.", javaType = "boolean")
    public static final String PING_OK = "CamelDuckDbPingOk";

    private DuckDbConstants() {
    }
}
