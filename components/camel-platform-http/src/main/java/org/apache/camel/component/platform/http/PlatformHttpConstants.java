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
package org.apache.camel.component.platform.http;

import org.apache.camel.Exchange;
import org.apache.camel.http.base.OAuthHttpSecuritySupport;
import org.apache.camel.spi.Metadata;

public final class PlatformHttpConstants {

    public static final String PLATFORM_HTTP_COMPONENT_NAME = "platform-http";
    public static final String PLATFORM_HTTP_ENGINE_NAME = "platform-http-engine";
    public static final String PLATFORM_HTTP_ENGINE_FACTORY = "platform-http-engine";
    /**
     * Exchange property containing the OAuth token validation result for successfully authenticated HTTP consumer
     * requests. This intentionally does not use {@link Exchange#AUTHENTICATION}, so OAuth bearer-token validation does
     * not overwrite or conflict with other Camel authentication mechanisms.
     */
    public static final String OAUTH_TOKEN_VALIDATION_RESULT = OAuthHttpSecuritySupport.OAUTH_TOKEN_VALIDATION_RESULT;

    /**
     * The HTTP method of the request, such as GET or POST.
     */
    @Metadata(label = "consumer", description = "The HTTP method of the request, such as GET or POST.",
              javaType = "String")
    public static final String HTTP_METHOD = Exchange.HTTP_METHOD;
    /**
     * The path of the request, such as /orders/42. With stripUriPrefix, the part of the path after the path of the
     * endpoint.
     */
    @Metadata(label = "consumer",
              description = "The path of the request, such as /orders/42. With stripUriPrefix, the part of the path"
                            + " after the path of the endpoint.",
              javaType = "String")
    public static final String HTTP_PATH = Exchange.HTTP_PATH;
    /**
     * The URI of the request, without the scheme, host and port.
     */
    @Metadata(label = "consumer", description = "The URI of the request, without the scheme, host and port.",
              javaType = "String")
    public static final String HTTP_URI = Exchange.HTTP_URI;
    /**
     * The URL of the request, with the scheme, host and port.
     */
    @Metadata(label = "consumer", description = "The URL of the request, with the scheme, host and port.",
              javaType = "String")
    public static final String HTTP_URL = Exchange.HTTP_URL;
    /**
     * The query string of the request, such as foo=bar&amp;beer=yes.
     */
    @Metadata(label = "consumer", description = "The query string of the request, such as foo=bar&beer=yes.",
              javaType = "String")
    public static final String HTTP_QUERY = Exchange.HTTP_QUERY;
    /**
     * The query string of the request in the raw form it arrived in, before URL decoding.
     */
    @Metadata(label = "consumer",
              description = "The query string of the request in the raw form it arrived in, before URL decoding.",
              javaType = "String")
    public static final String HTTP_RAW_QUERY = Exchange.HTTP_RAW_QUERY;
    /**
     * The charset that the Content-Type of the request declares, if any.
     */
    @Metadata(label = "consumer", description = "The charset that the Content-Type of the request declares, if any.",
              javaType = "String")
    public static final String HTTP_CHARACTER_ENCODING = Exchange.HTTP_CHARACTER_ENCODING;
    /**
     * The Content-Type of the request body, and of the response body that the consumer sends.
     */
    @Metadata(description = "The Content-Type of the request body, and of the response body that the consumer sends.",
              javaType = "String")
    public static final String CONTENT_TYPE = Exchange.CONTENT_TYPE;
    /**
     * The HTTP status code of the response that the consumer sends. When it is not set, the status is 200, or 204 when
     * the response has no body, or 500 when the exchange failed.
     */
    @Metadata(label = "consumer",
              description = "The HTTP status code of the response that the consumer sends. When it is not set, the"
                            + " status is 200, or 204 when the response has no body, or 500 when the exchange failed.",
              javaType = "Integer")
    public static final String HTTP_RESPONSE_CODE = Exchange.HTTP_RESPONSE_CODE;
    /**
     * Set to Basic when the Authorization header of the request carries HTTP Basic credentials.
     */
    @Metadata(label = "consumer",
              description = "Set to Basic when the Authorization header of the request carries HTTP Basic credentials.",
              javaType = "String")
    public static final String AUTHENTICATION = Exchange.AUTHENTICATION;
    /**
     * With the platform-http:proxy forward proxy of the Vert.x engine, the value of the Host header of the request: the
     * server that the request is for.
     */
    @Metadata(label = "consumer",
              description = "With the platform-http:proxy forward proxy of the Vert.x engine, the value of the Host header"
                            + " of the request: the server that the request is for.",
              javaType = "String")
    public static final String HTTP_HOST = Exchange.HTTP_HOST;
    /**
     * The number of uploaded files of a multipart/form-data request that are bound as attachments. The files that
     * fileNameExtWhitelist rejects are not counted.
     */
    @Metadata(label = "consumer",
              description = "The number of uploaded files of a multipart/form-data request that are bound as attachments. The"
                            + " files that fileNameExtWhitelist rejects are not counted.",
              javaType = "Integer")
    public static final String ATTACHMENTS_SIZE = Exchange.ATTACHMENTS_SIZE;
    /**
     * The name of the uploaded file, without a path, when the request uploads one file. The body is then the file.
     */
    @Metadata(label = "consumer",
              description = "The name of the uploaded file, without a path, when the request uploads one file. The body"
                            + " is then the file.",
              javaType = "String")
    public static final String FILE_NAME = Exchange.FILE_NAME;
    /**
     * The content type of the uploaded file, when the request uploads one file: from the extension of its name, or else
     * the content type of the upload.
     */
    @Metadata(label = "consumer",
              description = "The content type of the uploaded file, when the request uploads one file: from the extension"
                            + " of its name, or else the content type of the upload.",
              javaType = "String")
    public static final String FILE_CONTENT_TYPE = Exchange.FILE_CONTENT_TYPE;
    /**
     * The size in bytes of the uploaded file, when the request uploads one file.
     */
    @Metadata(label = "consumer", description = "The size in bytes of the uploaded file, when the request uploads one file.",
              javaType = "Long")
    public static final String FILE_LENGTH = Exchange.FILE_LENGTH;
    /**
     * With the Vert.x engine, the path of the local copy of the uploaded file, when the request uploads one file.
     */
    @Metadata(label = "consumer",
              description = "With the Vert.x engine, the path of the local copy of the uploaded file, when the request"
                            + " uploads one file.",
              javaType = "String")
    public static final String FILE_PATH = Exchange.FILE_PATH;

    private PlatformHttpConstants() {
    }
}
