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
package org.apache.camel.component.graphql;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

/**
 * The headers of the graphql component.
 */
public final class GraphqlConstants {

    /**
     * The HTTP status code of the response of the GraphQL server, such as 200. It is also set when the exchange fails
     * with an HttpOperationFailedException for a status code that is not 2xx.
     */
    @Metadata(label = "producer",
              description = "The HTTP status code of the response of the GraphQL server, such as 200. It is also set when"
                            + " the exchange fails with an HttpOperationFailedException for a status code that is not 2xx.",
              javaType = "int")
    public static final String HTTP_RESPONSE_CODE = Exchange.HTTP_RESPONSE_CODE;
    /**
     * The reason phrase of the HTTP response of the GraphQL server, such as OK.
     */
    @Metadata(label = "producer", description = "The reason phrase of the HTTP response of the GraphQL server, such as OK.",
              javaType = "String")
    public static final String HTTP_RESPONSE_TEXT = Exchange.HTTP_RESPONSE_TEXT;
    /**
     * The Content-Type of the HTTP response of the GraphQL server, such as application/json, set after a call that got
     * a response. The request is always sent as application/json, whatever this header of the message is.
     */
    @Metadata(label = "producer",
              description = "The Content-Type of the HTTP response of the GraphQL server, such as application/json, set"
                            + " after a call that got a response. The request is always sent as application/json, whatever"
                            + " this header of the message is.",
              javaType = "String")
    public static final String CONTENT_TYPE = Exchange.CONTENT_TYPE;
    /**
     * The HTTP Authorization header of the request, such as Bearer followed by a token. When the message has this
     * header, it is sent as it is and the accessToken option does not add one.
     */
    @Metadata(label = "producer",
              description = "The HTTP Authorization header of the request, such as Bearer followed by a token. When the"
                            + " message has this header, it is sent as it is and the accessToken option does not add one.",
              javaType = "String")
    public static final String AUTHORIZATION = "Authorization";

    private GraphqlConstants() {
    }
}
