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
package org.apache.camel.component.vertx.http;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class VertxHttpConstants {

    public static final String CONTENT_TYPE_JAVA_SERIALIZED_OBJECT = "application/x-java-serialized-object";
    public static final String CONTENT_TYPE_FORM_URLENCODED = "application/x-www-form-urlencoded";

    /**
     * The HTTP method to use, when the httpMethod option is not set.
     */
    @Metadata(description = "The HTTP method to use, when the httpMethod option is not set.",
              javaType = "io.vertx.core.http.HttpMethod")
    public static final String HTTP_METHOD = Exchange.HTTP_METHOD;
    /**
     * The HTTP response code from the external server.
     */
    @Metadata(description = "The HTTP response code from the external server.", javaType = "Integer")
    public static final String HTTP_RESPONSE_CODE = Exchange.HTTP_RESPONSE_CODE;
    /**
     * The HTTP response text from the external server.
     */
    @Metadata(description = "The HTTP response text from the external server.", javaType = "String")
    public static final String HTTP_RESPONSE_TEXT = Exchange.HTTP_RESPONSE_TEXT;
    /**
     * The content type of the request body, and of the response body on the response message, such as {@code
     * text/html}.
     */
    @Metadata(description = "The content type of the request body, and of the response body on the response"
                            + " message, such as `text/html`.",
              javaType = "String")
    public static final String CONTENT_TYPE = Exchange.CONTENT_TYPE;
    /**
     * The query string of the request. It overrides the query parameters set on the endpoint URI.
     */
    @Metadata(description = "The query string of the request. It overrides the query parameters set on the"
                            + " endpoint URI.",
              javaType = "String")
    public static final String HTTP_QUERY = Exchange.HTTP_QUERY;
    /**
     * The URI of the HTTP server to call. It overrides the URI set on the endpoint. It is not a Camel endpoint URI:
     * endpoint options, such as security, cannot be set in it.
     */
    @Metadata(description = "The URI of the HTTP server to call. It overrides the URI set on the endpoint. It is"
                            + " not a Camel endpoint URI: endpoint options, such as security, cannot be set in it.",
              javaType = "String")
    public static final String HTTP_URI = Exchange.HTTP_URI;
    /**
     * A path appended to the URI of the request (the endpoint URI or the CamelHttpUri header), before its query.
     */
    @Metadata(description = "A path appended to the URI of the request (the endpoint URI or the CamelHttpUri"
                            + " header), before its query.",
              javaType = "String")
    public static final String HTTP_PATH = Exchange.HTTP_PATH;
    /**
     * The content encoding of the request or response body, such as {@code gzip}.
     */
    @Metadata(description = "The content encoding of the request or response body, such as `gzip`.",
              javaType = "String")
    public static final String CONTENT_ENCODING = Exchange.CONTENT_ENCODING;
    /**
     * The URI to call, set by the REST producer. It takes precedence over CamelHttpUri and the endpoint URI (also with
     * bridgeEndpoint), and the producer removes the header when it uses it.
     */
    @Metadata(description = "The URI to call, set by the REST producer. It takes precedence over CamelHttpUri and the"
                            + " endpoint URI (also with bridgeEndpoint), and the producer removes the header when it uses"
                            + " it.",
              javaType = "String")
    public static final String REST_HTTP_URI = Exchange.REST_HTTP_URI;
    /**
     * The query string, set by the REST producer. It takes precedence over CamelHttpQuery and the query of the URI, and
     * the producer removes the header when it uses it.
     */
    @Metadata(description = "The query string, set by the REST producer. It takes precedence over CamelHttpQuery and the"
                            + " query of the URI, and the producer removes the header when it uses it.",
              javaType = "String")
    public static final String REST_HTTP_QUERY = Exchange.REST_HTTP_QUERY;
    /**
     * The file name of the part of a multipart upload (multipartUpload) of a remote file, such as a file of the ftp
     * component, whose content is in memory. If not set, the producer uses multipartUploadName. For a local file, the
     * name of the file is used.
     */
    @Metadata(description = "The file name of the part of a multipart upload (multipartUpload) of a remote file, such as"
                            + " a file of the ftp component, whose content is in memory. If not set, the producer uses"
                            + " multipartUploadName. For a local file, the name of the file is used.",
              javaType = "String")
    public static final String FILE_NAME_ONLY = Exchange.FILE_NAME_ONLY;

    private VertxHttpConstants() {
    }
}
