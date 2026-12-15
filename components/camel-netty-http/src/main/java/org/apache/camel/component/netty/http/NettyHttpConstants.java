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
package org.apache.camel.component.netty.http;

import io.netty.handler.codec.http.HttpHeaderNames;
import org.apache.camel.Exchange;
import org.apache.camel.component.netty.NettyConstants;
import org.apache.camel.spi.Metadata;

/**
 * Netty HTTP constants.
 */
public final class NettyHttpConstants {

    public static final String CONTENT_TYPE_JAVA_SERIALIZED_OBJECT = "application/x-java-serialized-object";
    public static final String CONTENT_TYPE_WWW_FORM_URLENCODED = "application/x-www-form-urlencoded";
    /**
     * Set by the consumer to the value {@code Basic} when Camel checked the HTTP Basic login of the request (the
     * endpoint has a {@code securityConfiguration} with the Basic constraint and the resource is restricted). It is not
     * set when Camel did not check the login, also when the request has an {@code Authorization} header.
     */
    @Metadata(description = """
            Set by the consumer to the value `Basic` when Camel checked the HTTP Basic login of the
            request (the endpoint has a `securityConfiguration` with the Basic constraint and the
            resource is restricted). It is not set when Camel did not check the login, also when
            the request has an `Authorization` header.""",
              javaType = "String")
    public static final String HTTP_AUTHENTICATION = "CamelHttpAuthentication";

    /**
     * To set the content-type of the HTTP body. For example: `text/plain; charset="UTF-8"`.
     */
    @Metadata(description = """
            To set the content-type of the HTTP body. For example:
            `text/plain; charset="UTF-8"`.""",
              javaType = "String", important = true)
    public static final String CONTENT_TYPE = Exchange.CONTENT_TYPE;
    /**
     * The Connection header of the reply of the consumer: keep-alive, or close to close the channel after the reply is
     * sent. If not set, the keepAlive option decides, unless the request asked to close.
     */
    @Metadata(description = """
            The Connection header of the reply of the consumer: keep-alive, or close to close the channel
            after the reply is sent. If not set, the keepAlive option decides, unless the request asked to close.""",
              javaType = "String")
    public static final String CONNECTION = HttpHeaderNames.CONNECTION.toString();
    /**
     * Whether to close the Netty channel when the exchange is complete.
     */
    @Metadata(description = "Whether to close the Netty channel when the exchange is complete.", javaType = "Boolean")
    public static final String NETTY_CLOSE_CHANNEL_WHEN_COMPLETE = NettyConstants.NETTY_CLOSE_CHANNEL_WHEN_COMPLETE;
    /**
     * The HTTP status code. On the consumer, the status code of the reply: by default 200, 204 when the reply has no
     * body, and 500 when the exchange failed. On the producer, the status code of the response.
     */
    @Metadata(description = """
            The HTTP status code. On the consumer, the status code of the reply: by default
            200, 204 when the reply has no body, and 500 when the exchange failed. On the
            producer, the status code of the response.""",
              javaType = "Integer", important = true)
    public static final String HTTP_RESPONSE_CODE = Exchange.HTTP_RESPONSE_CODE;
    /**
     * The reason phrase of the HTTP response, such as OK.
     */
    @Metadata(label = "producer", description = "The reason phrase of the HTTP response, such as OK.", javaType = "String")
    public static final String HTTP_RESPONSE_TEXT = Exchange.HTTP_RESPONSE_TEXT;
    /**
     * The HTTP version of the request that the producer sends, such as HTTP/1.0.
     */
    @Metadata(description = "The HTTP version of the request that the producer sends, such as HTTP/1.0.", javaType = "String",
              defaultValue = "HTTP/1.1")
    public static final String HTTP_PROTOCOL_VERSION = Exchange.HTTP_PROTOCOL_VERSION;
    /**
     * The HTTP method, such as GET or POST: the method of the received request on the consumer, and the method of the
     * request to send on the producer. If not set, the producer sends POST when the message has a body, and GET
     * otherwise.
     */
    @Metadata(description = """
            The HTTP method, such as GET or POST: the method of the received request on the consumer,
            and the method of the request to send on the producer. If not set, the producer sends
            POST when the message has a body, and GET otherwise.""",
              javaType = "String")
    public static final String HTTP_METHOD = Exchange.HTTP_METHOD;
    /**
     * Any query parameters, such as {@code foo=bar&beer=yes}
     */
    @Metadata(description = "Any query parameters, such as `foo=bar&beer=yes`", javaType = "String")
    public static final String HTTP_QUERY = Exchange.HTTP_QUERY;
    /**
     * The path of the request relative to the path of the endpoint (consumer). On the producer, a path to append to the
     * path of the endpoint, so the same endpoint can call several paths of the same HTTP server.
     */
    @Metadata(description = """
            The path of the request relative to the path of the endpoint (consumer). On
            the producer, a path to append to the path of the endpoint, so the same
            endpoint can call several paths of the same HTTP server.""",
              javaType = "String")
    public static final String HTTP_PATH = Exchange.HTTP_PATH;
    /**
     * Any query parameters, such as {@code foo=bar&beer=yes}. Stored in the raw form, as they arrived to the consumer
     * (i.e. before URL decoding).
     */
    @Metadata(description = """
            Any query parameters, such as `foo=bar&beer=yes`. Stored in the raw
            form, as they arrived to the consumer (i.e. before URL decoding).""",
              javaType = "String")
    public static final String HTTP_RAW_QUERY = Exchange.HTTP_RAW_QUERY;
    /**
     * The URL including protocol, host and port, etc: {@code \http://0.0.0.0:8080/myapp}.
     */
    @Metadata(description = """
            The URL including protocol, host and port, etc:\s
            `\\http://0.0.0.0:8080/myapp`.""",
              javaType = "String")
    public static final String HTTP_URL = Exchange.HTTP_URL;
    /**
     * The charset from the content-type header.
     */
    @Metadata(description = "The charset from the content-type header.", javaType = "String")
    public static final String HTTP_CHARACTER_ENCODING = Exchange.HTTP_CHARACTER_ENCODING;
    /**
     * The URI without protocol, host and port, etc: {@code /myapp}.
     */
    @Metadata(description = """
            The URI without protocol, host and port, etc:
            `/myapp`.""",
              javaType = "String")
    public static final String HTTP_URI = Exchange.HTTP_URI;
    /**
     * The scheme of the request URI (http or https). For relative request lines (e.g. /foo?x=1, as sent by standard
     * HTTP/1.1 clients to a server) the scheme is derived from the consumer's ssl configuration. For absolute-URI
     * request lines (e.g. proxy-style: http://example.com/foo) the scheme comes from the URI itself.
     */
    @Metadata(label = "consumer", description = """
            The scheme of the request URI (http or https). For relative request lines (e.g. /foo?x=1,
            as sent by standard HTTP/1.1 clients to a server) the scheme is derived from the consumer's
            ssl configuration. For absolute-URI request lines (e.g. proxy-style: http://example.com/foo)
            the scheme comes from the URI itself.""",
              javaType = "String")
    public static final String HTTP_SCHEME = Exchange.HTTP_SCHEME;
    /**
     * The host of the request. For relative request lines (e.g. /foo?x=1) the host is taken from the HTTP Host header
     * first; if that is absent, it falls back to the consumer's configured host. For absolute-URI request lines (e.g.
     * proxy-style: http://example.com/foo) the host comes from the URI itself.
     */
    @Metadata(label = "consumer", description = """
            The host of the request. For relative request lines (e.g. /foo?x=1) the host is taken from
            the HTTP Host header first; if that is absent, it falls back to the consumer's configured host.
            For absolute-URI request lines (e.g. proxy-style: http://example.com/foo) the host comes from
            the URI itself.""",
              javaType = "String")
    public static final String HTTP_HOST = Exchange.HTTP_HOST;
    /**
     * The port of the request. For relative request lines (e.g. /foo?x=1) the port is taken from the consumer's
     * configured port. For absolute-URI request lines with an explicit port (e.g. http://example.com:9090/foo) the port
     * comes from the URI. For absolute-URI request lines without a port the conventional default is used: 443 for
     * https, 80 for http.
     */
    @Metadata(label = "consumer", description = """
            The port of the request. For relative request lines (e.g. /foo?x=1) the port is taken from
            the consumer's configured port. For absolute-URI request lines with an explicit port (e.g.
            http://example.com:9090/foo) the port comes from the URI. For absolute-URI request lines
            without a port the conventional default is used: 443 for https, 80 for http.""",
              javaType = "Integer")
    public static final String HTTP_PORT = Exchange.HTTP_PORT;
    /**
     * The URI to call, set by the REST producer. It takes precedence over the endpoint URI, and the producer removes
     * the header when it uses it.
     */
    @Metadata(label = "producer", description = """
            The URI to call, set by the REST producer. It takes precedence over the endpoint URI, and the producer
            removes the header when it uses it.""",
              javaType = "String")
    public static final String REST_HTTP_URI = Exchange.REST_HTTP_URI;
    /**
     * The query string, set by the REST producer. It takes precedence over CamelHttpRawQuery, CamelHttpQuery and the
     * query of the endpoint URI, and the producer removes the header when it uses it.
     */
    @Metadata(label = "producer", description = """
            The query string, set by the REST producer. It takes precedence over CamelHttpRawQuery, CamelHttpQuery and
            the query of the endpoint URI, and the producer removes the header when it uses it.""",
              javaType = "String")
    public static final String REST_HTTP_QUERY = Exchange.REST_HTTP_QUERY;

    private NettyHttpConstants() {
    }
}
