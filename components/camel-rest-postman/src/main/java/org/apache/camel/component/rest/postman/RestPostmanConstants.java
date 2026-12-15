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
package org.apache.camel.component.rest.postman;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

/**
 * Headers set by the {@code rest-postman} component.
 */
public final class RestPostmanConstants {

    /**
     * The id of the Postman request being invoked or serviced: its slugified name, qualified with its folders when the
     * name is not unique in the collection.
     */
    @Metadata(description = "The id of the Postman request being invoked or serviced: its slugified name, qualified"
                            + " with its folders when the name is not unique in the collection.",
              javaType = "String")
    public static final String REQUEST_ID = "CamelRestPostmanRequestId";

    /**
     * The name of the Postman request, as written in the collection.
     */
    @Metadata(description = "The name of the Postman request, as written in the collection.", javaType = "String")
    public static final String REQUEST_NAME = "CamelRestPostmanRequestName";

    /**
     * The folder path of the Postman request invoked by the producer, with the folder names separated by a slash. Not
     * set for a request at the top level of the collection.
     */
    @Metadata(description = "The folder path of the Postman request invoked by the producer, with the folder names"
                            + " separated by a slash. Not set for a request at the top level of the collection.",
              javaType = "String")
    public static final String FOLDER_PATH = "CamelRestPostmanFolderPath";

    /**
     * The number of requests executed when running a folder or a whole collection.
     */
    @Metadata(description = "The number of requests executed when running a folder or a whole collection.",
              javaType = "Integer")
    public static final String REQUEST_COUNT = "CamelRestPostmanRequestCount";

    /**
     * The number of requests that failed when running a folder or a whole collection. It is above 0 only with
     * runFailFast disabled, as otherwise the first failure fails the exchange.
     */
    @Metadata(description = "The number of requests that failed when running a folder or a whole collection. It is"
                            + " above 0 only with runFailFast disabled, as otherwise the first failure fails the"
                            + " exchange.",
              javaType = "Integer")
    public static final String FAILED_COUNT = "CamelRestPostmanFailedCount";

    /**
     * The HTTP method of the request, as the HTTP consumer sets it. The consumer matches it, together with
     * CamelHttpPath, against the requests of the collection.
     */
    @Metadata(label = "consumer",
              description = "The HTTP method of the request, as the HTTP consumer sets it. The consumer matches it, together"
                            + " with CamelHttpPath, against the requests of the collection.",
              javaType = "String")
    public static final String HTTP_METHOD = Exchange.HTTP_METHOD;

    /**
     * The path of the request, as the HTTP consumer sets it. The consumer removes the base path and matches the rest
     * against the requests of the collection, or against apiContextPath to serve the collection document.
     */
    @Metadata(label = "consumer",
              description = "The path of the request, as the HTTP consumer sets it. The consumer removes the base path and"
                            + " matches the rest against the requests of the collection, or against apiContextPath to serve"
                            + " the collection document.",
              javaType = "String")
    public static final String HTTP_PATH = Exchange.HTTP_PATH;

    /**
     * The HTTP status code of the response that the consumer gives itself: 404 when no request of the collection has
     * the path, 405 when only the method differs, the status of a failed clientRequestValidation, or the code of the
     * saved example response of a mocked request.
     */
    @Metadata(label = "consumer",
              description = "The HTTP status code of the response that the consumer gives itself: 404 when no request of"
                            + " the collection has the path, 405 when only the method differs, the status of a failed"
                            + " clientRequestValidation, or the code of the saved example response of a mocked request.",
              javaType = "Integer")
    public static final String HTTP_RESPONSE_CODE = Exchange.HTTP_RESPONSE_CODE;

    /**
     * The HTTP Allow header of a 405 response: the methods, separated by a comma and a space, of the requests of the
     * collection that have the path.
     */
    @Metadata(label = "consumer",
              description = "The HTTP Allow header of a 405 response: the methods, separated by a comma and a space, of the"
                            + " requests of the collection that have the path.",
              javaType = "String")
    public static final String ALLOW = "Allow";

    /**
     * The HTTP Accept header of the request. With missingRequest=mock, the consumer prefers a saved example response
     * whose content type it lists.
     */
    @Metadata(label = "consumer",
              description = "The HTTP Accept header of the request. With missingRequest=mock, the consumer prefers a saved"
                            + " example response whose content type it lists.",
              javaType = "String")
    public static final String ACCEPT = "Accept";

    /**
     * The content type. With missingRequest=mock, the consumer reads it from the request to choose between a .json and
     * a .xml mock file, and sets it to application/json or application/xml for the file it returns. It is
     * application/json for the collection document served at apiContextPath.
     */
    @Metadata(label = "consumer",
              description = "The content type. With missingRequest=mock, the consumer reads it from the request to choose"
                            + " between a .json and a .xml mock file, and sets it to application/json or application/xml"
                            + " for the file it returns. It is application/json for the collection document served at"
                            + " apiContextPath.",
              javaType = "String")
    public static final String CONTENT_TYPE = Exchange.CONTENT_TYPE;

    private RestPostmanConstants() {
    }
}
