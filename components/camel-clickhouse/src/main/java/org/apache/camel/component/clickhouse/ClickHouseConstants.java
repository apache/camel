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
package org.apache.camel.component.clickhouse;

import org.apache.camel.spi.Metadata;

public final class ClickHouseConstants {

    /**
     * Overrides the operation configured on the endpoint: insert, query or ping (in any case).
     */
    @Metadata(description = "Overrides the operation configured on the endpoint: insert, query or ping (in any case).",
              javaType = "String")
    public static final String OPERATION = "CamelClickHouseOperation";
    /**
     * Overrides the target database configured on the endpoint. This header is ignored unless the endpoint enables
     * allowDatabaseAndTableFromHeaders=true (disabled by default).
     */
    @Metadata(description = "Overrides the target database configured on the endpoint. This header is ignored unless the"
                            + " endpoint enables allowDatabaseAndTableFromHeaders=true (disabled by default).",
              javaType = "String")
    public static final String DATABASE = "CamelClickHouseDatabase";
    /**
     * Overrides the target table configured on the endpoint. This header is ignored unless the endpoint enables
     * allowDatabaseAndTableFromHeaders=true (disabled by default).
     */
    @Metadata(description = "Overrides the target table configured on the endpoint. This header is ignored unless the"
                            + " endpoint enables allowDatabaseAndTableFromHeaders=true (disabled by default).",
              javaType = "String")
    public static final String TABLE = "CamelClickHouseTable";
    /**
     * Overrides the data format configured on the endpoint. The value is the name of a constant of the ClickHouseFormat
     * enum of the client, such as JSONEachRow, and is case-sensitive.
     */
    @Metadata(description = "Overrides the data format configured on the endpoint. The value is the name of a constant of"
                            + " the ClickHouseFormat enum of the client, such as JSONEachRow, and is case-sensitive.",
              javaType = "String")
    public static final String FORMAT = "CamelClickHouseFormat";
    /**
     * The number of rows that an insert wrote, as reported by the server. When batchSize splits a List body, the sum of
     * all the batches.
     */
    @Metadata(description = "The number of rows that an insert wrote, as reported by the server. When batchSize splits"
                            + " a List body, the sum of all the batches.",
              javaType = "long")
    public static final String WRITTEN_ROWS = "CamelClickHouseWrittenRows";
    /**
     * The number of rows the server read (scanned) to run a query operation. This is not the number of rows in the
     * result: with a WHERE or a LIMIT it is usually more.
     */
    @Metadata(description = "The number of rows the server read (scanned) to run a query operation. This is not the"
                            + " number of rows in the result: with a WHERE or a LIMIT it is usually more.",
              javaType = "long")
    public static final String READ_ROWS = "CamelClickHouseReadRows";
    /**
     * The result of a ping, also set as the message body: true when the server answered a SELECT 1 query, false when
     * the query failed for any reason (the ping does not throw an exception).
     */
    @Metadata(description = "The result of a ping, also set as the message body: true when the server answered a"
                            + " SELECT 1 query, false when the query failed for any reason (the ping does not throw an"
                            + " exception).",
              javaType = "boolean")
    public static final String PING_OK = "CamelClickHousePingOk";

    private ClickHouseConstants() {
    }
}
