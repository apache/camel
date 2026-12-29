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
package org.apache.camel.tracing.decorators;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.tracing.SpanAdapter;
import org.apache.camel.tracing.TagConstants;

@Deprecated(since = "4.19.0")
public class MongoDBSpanDecorator extends AbstractSpanDecorator {

    // the endpoint options that describe the operation, in the order they have in the statement
    private static final List<String> STATEMENT_OPTIONS
            = List.of("operation", "database", "collection", "collectionIndex", "consumerType");

    @Override
    public String getComponent() {
        return "mongodb";
    }

    @Override
    public String getComponentClassName() {
        return "org.apache.camel.component.mongodb.MongoDbComponent";
    }

    @Override
    public String getOperationName(Exchange exchange, Endpoint endpoint) {
        Map<String, String> queryParameters = toQueryParameters(endpoint.getEndpointUri());
        String answer = queryParameters.get("operation");
        if (answer == null) {
            answer = super.getOperationName(exchange, endpoint);
        }
        return clipMaxLength(answer);
    }

    @Override
    public void pre(SpanAdapter span, Exchange exchange, Endpoint endpoint) {
        super.pre(span, exchange, endpoint);

        span.setTag(TagConstants.DB_SYSTEM, getComponent());
        Map<String, String> queryParameters = toQueryParameters(endpoint.getEndpointUri());
        String database = queryParameters.get("database");
        if (database != null) {
            span.setTag(TagConstants.DB_NAME, database);
        }
        Map<String, String> statement = new LinkedHashMap<>();
        for (String option : STATEMENT_OPTIONS) {
            String value = queryParameters.get(option);
            if (value != null) {
                statement.put(option, value);
            }
        }
        if (!statement.isEmpty()) {
            span.setTag(TagConstants.DB_STATEMENT, statement.toString());
        }
    }

}
