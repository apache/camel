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
package org.apache.camel.component.servlet;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

/**
 * The message headers of the servlet component.
 */
public final class ServletConstants {

    /**
     * The HTTP method of the request, such as GET or POST.
     */
    @Metadata(label = "consumer", description = "The HTTP method of the request, such as GET or POST.", javaType = "String")
    public static final String HTTP_METHOD = Exchange.HTTP_METHOD;
    /**
     * The path of the endpoint that received the request (the contextPath of the endpoint URI), for example /hello for
     * servlet:hello.
     */
    @Metadata(label = "consumer",
              description = "The path of the endpoint that received the request (the contextPath of the endpoint URI), for"
                            + " example /hello for servlet:hello.",
              javaType = "String")
    public static final String SERVLET_CONTEXT_PATH = "CamelServletContextPath";
    /**
     * The path of the request after the web application context path, the servlet path and the path of the endpoint
     * (CamelServletContextPath), as received (not URL-decoded).
     */
    @Metadata(label = "consumer",
              description = "The path of the request after the web application context path, the servlet path and the path"
                            + " of the endpoint (CamelServletContextPath), as received (not URL-decoded).",
              javaType = "String")
    public static final String HTTP_PATH = Exchange.HTTP_PATH;
    /**
     * The query string of the request (not URL-decoded), or null when it has none.
     */
    @Metadata(label = "consumer", description = "The query string of the request (not URL-decoded), or null when it has none.",
              javaType = "String")
    public static final String HTTP_QUERY = Exchange.HTTP_QUERY;
    /**
     * The URI of the request without the query string (HttpServletRequest.getRequestURI()), from the web application
     * context path on.
     */
    @Metadata(label = "consumer",
              description = "The URI of the request without the query string (HttpServletRequest.getRequestURI()), from the"
                            + " web application context path on.",
              javaType = "String")
    public static final String HTTP_URI = Exchange.HTTP_URI;
    /**
     * The URL of the request without the query string, with the scheme, host and port
     * (HttpServletRequest.getRequestURL()).
     */
    @Metadata(label = "consumer",
              description = "The URL of the request without the query string, with the scheme, host and port"
                            + " (HttpServletRequest.getRequestURL()).",
              javaType = "String")
    public static final String HTTP_URL = Exchange.HTTP_URL;
    /**
     * The charset that the request declares (HttpServletRequest.getCharacterEncoding()). Set only when the request has
     * one.
     */
    @Metadata(label = "consumer",
              description = "The charset that the request declares (HttpServletRequest.getCharacterEncoding()). Set only when"
                            + " the request has one.",
              javaType = "String")
    public static final String HTTP_CHARACTER_ENCODING = Exchange.HTTP_CHARACTER_ENCODING;
    /**
     * The Content-Type of the request. In the reply, the Content-Type of the response.
     */
    @Metadata(label = "consumer",
              description = "The Content-Type of the request. In the reply, the Content-Type of the response.",
              javaType = "String")
    public static final String CONTENT_TYPE = Exchange.CONTENT_TYPE;
    /**
     * The HTTP status code of the response. When it is not set, the response is 200, 204 when the reply has no body, or
     * 500 when the exchange failed.
     */
    @Metadata(label = "consumer",
              description = "The HTTP status code of the response. When it is not set, the response is 200, 204 when the"
                            + " reply has no body, or 500 when the exchange failed.",
              javaType = "Integer")
    public static final String HTTP_RESPONSE_CODE = Exchange.HTTP_RESPONSE_CODE;
    /**
     * Whether the response is written in chunked mode (Transfer-Encoding: chunked), overriding the chunked option.
     */
    @Metadata(label = "consumer",
              description = "Whether the response is written in chunked mode (Transfer-Encoding: chunked), overriding the"
                            + " chunked option.",
              javaType = "Boolean")
    public static final String HTTP_CHUNKED = Exchange.HTTP_CHUNKED;
    /**
     * The Content-Encoding of the request, which is copied to the reply. When the Content-Encoding of the reply
     * contains gzip, the response body is written compressed with GZIP, unless bridgeEndpoint is enabled.
     */
    @Metadata(label = "consumer",
              description = "The Content-Encoding of the request, which is copied to the reply. When the Content-Encoding"
                            + " of the reply contains gzip, the response body is written compressed with GZIP, unless"
                            + " bridgeEndpoint is enabled.",
              javaType = "String")
    public static final String CONTENT_ENCODING = Exchange.CONTENT_ENCODING;
    /**
     * The number of attachments that a multipart/form-data request is bound to. Set only when
     * attachmentMultipartBinding is enabled.
     */
    @Metadata(label = "consumer",
              description = "The number of attachments that a multipart/form-data request is bound to. Set only when"
                            + " attachmentMultipartBinding is enabled.",
              javaType = "Integer")
    public static final String ATTACHMENTS_SIZE = Exchange.ATTACHMENTS_SIZE;

    private ServletConstants() {
    }
}
