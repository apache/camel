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
package org.apache.camel.component.undertow;

import io.undertow.util.Headers;
import io.undertow.websockets.core.WebSocketChannel;
import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class UndertowConstants {

    /**
     * The key of the WebSocket connection (peer) that the message was received from, or that the producer sends the
     * message to.
     */
    @Metadata(description = "The key of the WebSocket connection (peer) that the message was received from, or that the"
                            + " producer sends the message to.",
              javaType = "String")
    public static final String CONNECTION_KEY = "websocket.connectionKey";
    /**
     * The keys of the WebSocket connections (peers) that the producer sends the message to.
     */
    @Metadata(label = "producer", description = "The keys of the WebSocket connections (peers) that the producer sends the"
                                                + " message to.",
              javaType = "List<String>")
    public static final String CONNECTION_KEY_LIST = "websocket.connectionKey.list";
    /**
     * Whether the WebSocket producer sends the message to all the peers connected to the endpoint path. Takes
     * precedence over the sendToAll option.
     */
    @Metadata(description = "Whether the WebSocket producer sends the message to all the peers connected to the endpoint"
                            + " path. Takes precedence over the sendToAll option.",
              javaType = "Boolean")
    public static final String SEND_TO_ALL = "websocket.sendToAll";
    /**
     * The type of the WebSocket event as a number: 1 when a peer connects, 0 when it disconnects.
     */
    @Metadata(label = "consumer",
              description = "The type of the WebSocket event as a number: 1 when a peer connects, 0 when it disconnects.",
              javaType = "Integer",
              important = true)
    public static final String EVENT_TYPE = "websocket.eventType";
    /**
     * The type of the WebSocket event: ONOPEN when a peer connects, ONCLOSE when it disconnects.
     */
    @Metadata(label = "consumer",
              description = "The type of the WebSocket event: ONOPEN when a peer connects, ONCLOSE when it disconnects.",
              javaType = "org.apache.camel.component.undertow.UndertowConstants.EventType")
    public static final String EVENT_TYPE_ENUM = "websocket.eventTypeEnum";
    /**
     * The WebSocketChannel through which the message was received
     */
    @Metadata(label = "consumer", description = "The WebSocketChannel through which the message was received",
              javaType = "io.undertow.websockets.core.WebSocketChannel")
    public static final String CHANNEL = "websocket.channel";
    /**
     * The WebSocketHttpExchange of the upgrade request, only set on the ONOPEN event.
     */
    @Metadata(label = "consumer",
              description = "The WebSocketHttpExchange of the upgrade request, only set on the ONOPEN event.",
              javaType = "io.undertow.websockets.spi.WebSocketHttpExchange")
    public static final String EXCHANGE = "websocket.exchange";

    /**
     * The HTTP status code: of the response that the producer received, or of the response that the consumer sends.
     */
    @Metadata(description = "The HTTP status code: of the response that the producer received, or of the response that"
                            + " the consumer sends.",
              javaType = "Integer", important = true)
    public static final String HTTP_RESPONSE_CODE = Exchange.HTTP_RESPONSE_CODE;
    /**
     * The Content-Type of the request or response body.
     */
    @Metadata(description = "The Content-Type of the request or response body.", javaType = "String", important = true)
    public static final String CONTENT_TYPE = Exchange.CONTENT_TYPE;
    /**
     * The charset that the Content-Type of the request declares, if any.
     */
    @Metadata(label = "consumer", description = "The charset that the Content-Type of the request declares, if any.",
              javaType = "String")
    public static final String HTTP_CHARACTER_ENCODING = Exchange.HTTP_CHARACTER_ENCODING;
    /**
     * Consumer: the path of the request after the path of the endpoint. Producer: a path that is appended to the path
     * of the endpoint URI.
     */
    @Metadata(description = "Consumer: the path of the request after the path of the endpoint. Producer: a path that is"
                            + " appended to the path of the endpoint URI.",
              javaType = "String")
    public static final String HTTP_PATH = Exchange.HTTP_PATH;
    /**
     * Consumer: the query string of the request. Producer: the query string to send, instead of the one of the endpoint
     * URI.
     */
    @Metadata(description = "Consumer: the query string of the request. Producer: the query string to send, instead of"
                            + " the one of the endpoint URI.",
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
     * The number of files that a multipart/form-data request uploads. Not set when it has none.
     */
    @Metadata(label = "consumer",
              description = "The number of files that a multipart/form-data request uploads. Not set when it has none.",
              javaType = "Integer")
    public static final String ATTACHMENTS_SIZE = Exchange.ATTACHMENTS_SIZE;
    /**
     * The URL of the request, with the scheme, host and port, without the query string.
     */
    @Metadata(label = "consumer", description = "The URL of the request, with the scheme, host and port, without the query"
                                                + " string.",
              javaType = "String")
    public static final String HTTP_URL = Exchange.HTTP_URL;
    /**
     * Set to Basic when the Authorization header of the request carries HTTP Basic credentials.
     */
    @Metadata(label = "consumer",
              description = "Set to Basic when the Authorization header of the request carries HTTP Basic credentials.",
              javaType = "String")
    public static final String AUTHENTICATION = Exchange.AUTHENTICATION;
    /**
     * The URI to call, set by the REST producer. It takes precedence over the endpoint URI, and the producer removes
     * the header when it uses it.
     */
    @Metadata(label = "producer",
              description = "The URI to call, set by the REST producer. It takes precedence over the endpoint URI, and the"
                            + " producer removes the header when it uses it.",
              javaType = "String")
    public static final String REST_HTTP_URI = Exchange.REST_HTTP_URI;
    /**
     * The query string, set by the REST producer. It takes precedence over CamelHttpQuery and the query of the endpoint
     * URI, and the producer removes the header when it uses it.
     */
    @Metadata(label = "producer",
              description = "The query string, set by the REST producer. It takes precedence over CamelHttpQuery and the"
                            + " query of the endpoint URI, and the producer removes the header when it uses it.",
              javaType = "String")
    public static final String REST_HTTP_QUERY = Exchange.REST_HTTP_QUERY;
    /**
     * Consumer: the URI of the request, without the query string. Producer: only its query string is used, to choose
     * GET when CamelHttpMethod is not set.
     */
    @Metadata(description = "Consumer: the URI of the request, without the query string. Producer: only its query string"
                            + " is used, to choose GET when CamelHttpMethod is not set.",
              javaType = "String")
    public static final String HTTP_URI = Exchange.HTTP_URI;
    /**
     * The HTTP method of the request. When it is not set, the producer sends a GET when there is a query string or no
     * body, and a POST otherwise.
     */
    @Metadata(label = "producer",
              description = "The HTTP method of the request. When it is not set, the producer sends a GET when there is a"
                            + " query string or no body, and a POST otherwise.",
              javaType = "String")
    public static final String HTTP_METHOD = Exchange.HTTP_METHOD;
    /**
     * The Host header that the producer sends when preserveHostHeader is enabled (the default).
     */
    @Metadata(label = "producer",
              description = "The Host header that the producer sends when preserveHostHeader is enabled (the default).",
              javaType = "String")
    public static final String HOST_STRING = Headers.HOST_STRING;

    /**
     * WebSocket peers related events the {@link UndertowConsumer} sends to the Camel route.
     */
    public enum EventType {
        /**
         * A new peer has connected.
         */
        ONOPEN(1),

        /**
         * A peer has disconnected.
         */
        ONCLOSE(0),

        /**
         * Unused in Undertow component. Kept for compatibility with Camel websocket component.
         */
        ONERROR(-1);

        private final int code;

        EventType(int code) {
            this.code = code;
        }

        /**
         * @return a numeric identifier of this {@link EventType}. Kept for compatibility with Camel websocket
         *         component.
         */
        public int getCode() {
            return code;
        }

        public static EventType ofCode(int code) {
            switch (code) {
                case 1:
                    return ONOPEN;
                case 0:
                    return ONCLOSE;
                case -1:
                    return ONERROR;
                default:
                    throw new IllegalArgumentException("Cannot find an " + EventType.class.getName() + " for code " + code);
            }
        }
    }

    public static final String WS_PROTOCOL = "ws";
    public static final String WSS_PROTOCOL = "wss";

    private UndertowConstants() {
    }

}
