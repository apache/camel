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
package org.apache.camel.component.rest.openapi;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

/**
 * The message headers of the REST OpenApi component.
 */
public final class RestOpenApiConstants {

    /**
     * The path of the HTTP request, as the HTTP consumer sets it. The consumer matches it, without the base path,
     * against the paths of the OpenAPI specification to pick the operation, and answers it with the specification when
     * it is the apiContextPath.
     */
    @Metadata(label = "consumer",
              description = "The path of the HTTP request, as the HTTP consumer sets it. The consumer matches it, without"
                            + " the base path, against the paths of the OpenAPI specification to pick the operation, and"
                            + " answers it with the specification when it is the apiContextPath.",
              javaType = "String")
    public static final String HTTP_PATH = Exchange.HTTP_PATH;

    /**
     * The HTTP method of the request, as the HTTP consumer sets it, such as GET or POST. The consumer matches it
     * against the operations of the OpenAPI specification.
     */
    @Metadata(label = "consumer",
              description = "The HTTP method of the request, as the HTTP consumer sets it, such as GET or POST. The"
                            + " consumer matches it against the operations of the OpenAPI specification.",
              javaType = "String")
    public static final String HTTP_METHOD = Exchange.HTTP_METHOD;

    /**
     * The media type of the body. The consumer checks the one of the request against the requestBody content types of
     * the operation (HTTP 415 when it does not match, with request validation), and sets it on a mock answer and on the
     * specification that it serves. The producer checks it against the requestBody content types when
     * requestValidationEnabled is true.
     */
    @Metadata(description = "The media type of the body. The consumer checks the one of the request against the"
                            + " requestBody content types of the operation (HTTP 415 when it does not match, with request"
                            + " validation), and sets it on a mock answer and on the specification that it serves. The"
                            + " producer checks it against the requestBody content types when requestValidationEnabled"
                            + " is true.",
              javaType = "String")
    public static final String CONTENT_TYPE = Exchange.CONTENT_TYPE;

    /**
     * The HTTP Accept header of the request, the media types that the client takes in the response. The consumer checks
     * it against the response content types of the operation (HTTP 406 when none matches, with request validation), and
     * picks the example of a mock answer by it.
     */
    @Metadata(label = "consumer",
              description = "The HTTP Accept header of the request, the media types that the client takes in the"
                            + " response. The consumer checks it against the response content types of the operation"
                            + " (HTTP 406 when none matches, with request validation), and picks the example of a mock"
                            + " answer by it.",
              javaType = "String")
    public static final String ACCEPT = "Accept";

    /**
     * The HTTP status code of the answer that the consumer gives itself: 404 or 405 for a request that matches no
     * operation, 406 or 415 for a request whose Accept or Content-Type does not match, and, for an operation without a
     * route (missingOperation mock or ignore), the status of a failed request or response validation, or 200 or 204 for
     * a mock answer.
     */
    @Metadata(label = "consumer",
              description = "The HTTP status code of the answer that the consumer gives itself: 404 or 405 for a request"
                            + " that matches no operation, 406 or 415 for a request whose Accept or Content-Type does not"
                            + " match, and, for an operation without a route (missingOperation mock or ignore), the status"
                            + " of a failed request or response validation, or 200 or 204 for a mock answer.",
              javaType = "int")
    public static final String HTTP_RESPONSE_CODE = Exchange.HTTP_RESPONSE_CODE;

    /**
     * The HTTP Allow header of a 405 answer: the comma-separated HTTP methods that the OpenAPI specification has for
     * the path of the request. Set by the default unmatched request handler.
     */
    @Metadata(label = "consumer",
              description = "The HTTP Allow header of a 405 answer: the comma-separated HTTP methods that the OpenAPI"
                            + " specification has for the path of the request. Set by the default unmatched request"
                            + " handler.",
              javaType = "String")
    public static final String ALLOW = "Allow";

    private RestOpenApiConstants() {
    }
}
