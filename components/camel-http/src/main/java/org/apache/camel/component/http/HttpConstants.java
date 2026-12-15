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
package org.apache.camel.component.http;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.HttpHeaders;

public final class HttpConstants {

    public static final String CONTENT_TYPE_JAVA_SERIALIZED_OBJECT = "application/x-java-serialized-object";
    public static final ContentType JAVA_SERIALIZED_OBJECT = ContentType.create(CONTENT_TYPE_JAVA_SERIALIZED_OBJECT);
    public static final String CONTENT_TYPE_WWW_FORM_URLENCODED = "application/x-www-form-urlencoded";

    /**
     * The Content-Encoding of the request body: with gzip, the producer compresses a text, byte array or stream body
     * (not with bridgeEndpoint). On the response message, the Content-Encoding of the HTTP response, which is removed
     * when HttpClient has decompressed the body.
     */
    @Metadata(description = """
            The Content-Encoding of the request body: with gzip, the producer compresses a text, byte array or stream body
            (not with bridgeEndpoint). On the response message, the Content-Encoding of the HTTP response, which is removed
            when HttpClient has decompressed the body.""",
              javaType = "String")
    public static final String CONTENT_ENCODING = Exchange.CONTENT_ENCODING;
    /**
     * The HTTP status code of the response, such as 200. It is also set when the request fails with
     * HttpOperationFailedException.
     */
    @Metadata(description = """
            The HTTP status code of the response, such as 200. It is also set when the request fails with
            HttpOperationFailedException.""",
              javaType = "int", important = true)
    public static final String HTTP_RESPONSE_CODE = Exchange.HTTP_RESPONSE_CODE;
    /**
     * The reason phrase of the HTTP response, such as OK.
     */
    @Metadata(description = "The reason phrase of the HTTP response, such as OK.", javaType = "String", important = true)
    public static final String HTTP_RESPONSE_TEXT = Exchange.HTTP_RESPONSE_TEXT;
    /**
     * The query string of the request, such as a=1&amp;b=2 (without the ?), instead of the query of the endpoint URI.
     * CamelHttpRawQuery takes precedence over it. A query string makes the method GET, unless the httpMethod option or
     * the CamelHttpMethod header sets it.
     */
    @Metadata(label = "producer", description = """
            The query string of the request, such as a=1&b=2 (without the ?), instead of the query of the endpoint URI.
            CamelHttpRawQuery takes precedence over it. A query string makes the method GET, unless the httpMethod option
            or the CamelHttpMethod header sets it.""",
              javaType = "String")
    public static final String HTTP_QUERY = Exchange.HTTP_QUERY;
    /**
     * The HTTP protocol version of the request, such as HTTP/1.0 (HTTP/1.1 by default).
     */
    @Metadata(label = "producer",
              description = "The HTTP protocol version of the request, such as HTTP/1.0 (HTTP/1.1 by default).",
              javaType = "String")
    public static final String HTTP_PROTOCOL_VERSION = Exchange.HTTP_PROTOCOL_VERSION;
    /**
     * The Host header of the incoming request. The producer sends it as the Host header of the request only when
     * preserveHostHeader is enabled.
     */
    @Metadata(label = "producer", description = """
            The Host header of the incoming request. The producer sends it as the Host header of the request only when
            preserveHostHeader is enabled.""",
              javaType = "String")
    public static final String HTTP_HEADER_HOST = HttpHeaders.HOST;
    /**
     * The URI to call, set by the REST producer. It takes precedence over CamelHttpUri and the endpoint URI (also with
     * bridgeEndpoint), and the producer removes the header when it uses it.
     */
    @Metadata(label = "producer", description = """
            The URI to call, set by the REST producer. It takes precedence over CamelHttpUri and the endpoint URI (also with
            bridgeEndpoint), and the producer removes the header when it uses it.""",
              javaType = "String")
    public static final String REST_HTTP_URI = Exchange.REST_HTTP_URI;
    /**
     * The URI of the HTTP server to call, instead of the endpoint URI. It is only the address of the server: endpoint
     * options in it, such as security options, are not applied. When the endpoint URI has a query, that query is used
     * instead of the query of this URI. Ignored with bridgeEndpoint.
     */
    @Metadata(label = "producer", description = """
            The URI of the HTTP server to call, instead of the endpoint URI. It is only the address of the server: endpoint
            options in it, such as security options, are not applied. When the endpoint URI has a query, that query is used
            instead of the query of this URI. Ignored with bridgeEndpoint.""",
              javaType = "String")
    public static final String HTTP_URI = Exchange.HTTP_URI;
    /**
     * A path to append to the path of the endpoint URI (or of CamelHttpUri), before the query. A leading slash is
     * ignored, so the path is always relative to the path of the endpoint URI.
     */
    @Metadata(label = "producer", description = """
            A path to append to the path of the endpoint URI (or of CamelHttpUri), before the query. A leading slash is
            ignored, so the path is always relative to the path of the endpoint URI.""",
              javaType = "String")
    public static final String HTTP_PATH = Exchange.HTTP_PATH;
    /**
     * The query string, set by the REST producer. It takes precedence over CamelHttpRawQuery, CamelHttpQuery and the
     * query of the endpoint URI, and the producer removes the header when it uses it.
     */
    @Metadata(label = "producer", description = """
            The query string, set by the REST producer. It takes precedence over CamelHttpRawQuery, CamelHttpQuery and the
            query of the endpoint URI, and the producer removes the header when it uses it.""",
              javaType = "String")
    public static final String REST_HTTP_QUERY = Exchange.REST_HTTP_QUERY;
    /**
     * The query string of the request, as for CamelHttpQuery, which this header takes precedence over. Unlike
     * CamelHttpQuery, it does not make the method GET.
     */
    @Metadata(label = "producer", description = """
            The query string of the request, as for CamelHttpQuery, which this header takes precedence over. Unlike
            CamelHttpQuery, it does not make the method GET.""",
              javaType = "String")
    public static final String HTTP_RAW_QUERY = "CamelHttpRawQuery";
    /**
     * The HTTP method of the request, such as GET or POST, when the httpMethod option is not set. Without both, the
     * method is GET when there is a query string (CamelHttpQuery, or the query of CamelHttpUri or of the endpoint URI)
     * or the message has no body, and POST otherwise.
     */
    @Metadata(label = "producer", description = """
            The HTTP method of the request, such as GET or POST, when the httpMethod option is not set. Without both, the
            method is GET when there is a query string (CamelHttpQuery, or the query of CamelHttpUri or of the endpoint URI)
            or the message has no body, and POST otherwise.""",
              javaType = "org.apache.camel.component.http.HttpMethods")
    public static final String HTTP_METHOD = Exchange.HTTP_METHOD;
    /**
     * The character encoding of a request received by an HTTP consumer, such as camel-servlet. The camel-http producer
     * does not use it.
     */
    @Metadata(description = """
            The character encoding of a request received by an HTTP consumer, such as camel-servlet. The camel-http producer
            does not use it.""",
              javaType = "String")
    public static final String HTTP_CHARACTER_ENCODING = Exchange.HTTP_CHARACTER_ENCODING;
    /**
     * The Content-Type of the request body, such as application/json; charset=UTF-8. On the response message, the
     * Content-Type of the HTTP response.
     */
    @Metadata(description = """
            The Content-Type of the request body, such as application/json; charset=UTF-8. On the response message, the
            Content-Type of the HTTP response.""",
              javaType = "String", important = true)
    public static final String CONTENT_TYPE = Exchange.CONTENT_TYPE;

    private HttpConstants() {
    }
}
