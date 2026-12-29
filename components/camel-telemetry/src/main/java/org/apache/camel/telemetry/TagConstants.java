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
package org.apache.camel.telemetry;

public class TagConstants {

    public static final String ERROR = "error";
    // the type of error (OpenTelemetry semantic convention): HTTP status code or fully qualified exception class name
    public static final String ERROR_TYPE = "error.type";
    public static final String COMPONENT = "component";
    public static final String EXCHANGE_ID = "exchangeId";
    public static final String ROUTE_ID = "camel.route.id";

    public static final String OP = "op";

    // General attributes
    public static final String SERVER_ADDRESS = "server.address";
    public static final String SERVER_PORT = "server.port";
    public static final String SERVER_PROTOCOL = "server.protocol";
    public static final String SERVER_REGION = "server.region";

    // User attributes
    public static final String USER_NAME = "user.name";
    public static final String USER_ID = "user.id";

    // HTTP attributes
    public static final String HTTP_STATUS = "http.status_code";
    public static final String HTTP_METHOD = "http.method";
    public static final String HTTP_URL = "http.url";
    // HTTP attributes of the stable OpenTelemetry semantic conventions
    public static final String HTTP_REQUEST_METHOD = "http.request.method";
    public static final String HTTP_REQUEST_METHOD_ORIGINAL = "http.request.method_original";
    public static final String HTTP_RESPONSE_STATUS_CODE = "http.response.status_code";
    public static final String URL_FULL = "url.full";
    // URL attributes: taken from the endpoint, or from the request for the server spans of the stable HTTP conventions
    public static final String URL_SCHEME = "url.scheme";
    public static final String URL_PATH = "url.path";
    public static final String URL_QUERY = "url.query";

    // Messaging attributes
    public static final String MESSAGE_BUS_DESTINATION = "messaging.destination.name";
    public static final String MESSAGE_ID = "messaging.message.id";

    // File attributes
    public static final String FILE_NAME = "file.name";

    // Database attributes
    public static final String DB_SYSTEM = "db.system";
    public static final String DB_NAME = "db.name";
    public static final String DB_STATEMENT = "db.statement";
    // Database attributes of the stable OpenTelemetry semantic conventions
    public static final String DB_SYSTEM_NAME = "db.system.name";
    public static final String DB_NAMESPACE = "db.namespace";
    public static final String DB_COLLECTION_NAME = "db.collection.name";

    // Exception attributes
    public static final String EXCEPTION_ESCAPED = "exception.escaped";
    public static final String EXCEPTION_TYPE = "exception.type";
    public static final String EXCEPTION_MESSAGE = "exception.message";
}
