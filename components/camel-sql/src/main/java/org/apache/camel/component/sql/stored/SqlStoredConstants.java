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
package org.apache.camel.component.sql.stored;

import org.apache.camel.spi.Metadata;

public final class SqlStoredConstants {
    /**
     * The stored-procedure template to execute. This header is ignored unless the endpoint enables
     * allowTemplateFromHeader=true (disabled by default); when enabled it overrides the endpoint-configured template.
     */
    @Metadata(label = "producer",
              description = "The stored-procedure template to execute. This header is ignored unless the endpoint enables"
                            + " allowTemplateFromHeader=true (disabled by default); when enabled it overrides the"
                            + " endpoint-configured template.",
              javaType = "String")
    public static final String SQL_STORED_TEMPLATE = "CamelSqlStoredTemplate";
    /**
     * The values of the IN and INOUT parameters with useMessageBodyForTemplate=true, used instead of the message body:
     * what a :#name parameter reads, typically a Map. With batch=true, a List or an Iterator with such values for each
     * item.
     */
    @Metadata(label = "producer",
              description = "The values of the IN and INOUT parameters with useMessageBodyForTemplate=true, used instead of"
                            + " the message body: what a :#name parameter reads, typically a Map. With batch=true, a List or"
                            + " an Iterator with such values for each item.",
              javaType = "Iterator")
    public static final String SQL_STORED_PARAMETERS = "CamelSqlStoredParameters";
    /**
     * The update count that the call returns (the #update-count-1 entry of the Spring JDBC result), when the stored
     * procedure returns one. With batch=true, the sum of the update counts of the batch items; an item the JDBC driver
     * returns no count for (Statement.SUCCESS_NO_INFO) is not counted, so the value can be lower than the number of
     * rows updated, or 0.
     */
    @Metadata(label = "producer",
              description = "The update count that the call returns (the #update-count-1 entry of the Spring JDBC result),"
                            + " when the stored procedure returns one. With batch=true, the sum of the update counts of the batch items; an item"
                            + " the JDBC driver returns no count for (Statement.SUCCESS_NO_INFO) is not counted, so the"
                            + " value can be lower than the number of rows updated, or 0.",
              javaType = "Integer", important = true)
    public static final String SQL_STORED_UPDATE_COUNT = "CamelSqlStoredUpdateCount";

    private SqlStoredConstants() {
        // Utility class
    }
}
