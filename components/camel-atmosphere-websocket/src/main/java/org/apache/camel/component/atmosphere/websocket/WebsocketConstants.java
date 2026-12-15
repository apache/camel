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
package org.apache.camel.component.atmosphere.websocket;

import org.apache.camel.spi.Metadata;

/**
 *
 */
public final class WebsocketConstants {

    /**
     * The key of the WebSocket connection. The consumer sets it on every exchange; the producer sends the message to
     * this connection when sendToAll is false and the CamelAtmosphereWebsocketConnectionKeyList header is not set.
     */
    @Metadata(description = "The key of the WebSocket connection. The consumer sets it on every exchange; the producer sends"
                            + " the message to this connection when sendToAll is false and the"
                            + " CamelAtmosphereWebsocketConnectionKeyList header is not set.",
              javaType = "java.lang.String")
    public static final String CONNECTION_KEY = "CamelAtmosphereWebsocketConnectionKey";
    /**
     * The keys of the WebSocket connections that the producer sends the message to, when sendToAll is false. On the
     * exchange that reports an undelivered message (the CamelAtmosphereWebsocketErrorType header), the consumer sets it
     * to the keys that match no open connection.
     */
    @Metadata(description = "The keys of the WebSocket connections that the producer sends the message to, when sendToAll is"
                            + " false. On the exchange that reports an undelivered message (the CamelAtmosphereWebsocketErrorType"
                            + " header), the consumer sets it to the keys that match no open connection.",
              javaType = "java.util.List")
    public static final String CONNECTION_KEY_LIST = "CamelAtmosphereWebsocketConnectionKeyList";
    public static final String SEND_TO_ALL = "CamelAtmosphereWebsocketSendToAll";
    /**
     * The type of the connection event: 1 for open (ONOPEN_EVENT_TYPE), 0 for close (ONCLOSE_EVENT_TYPE) or -1 for
     * error (ONERROR_EVENT_TYPE). The consumer routes these events only when the events init parameter of the
     * CamelWebSocketServlet is true.
     */
    @Metadata(label = "consumer",
              description = "The type of the connection event: 1 for open (ONOPEN_EVENT_TYPE), 0 for close (ONCLOSE_EVENT_TYPE) or -1"
                            + " for error (ONERROR_EVENT_TYPE). The consumer routes these events only when the events init parameter"
                            + " of the CamelWebSocketServlet is true.",
              javaType = "int", important = true)
    public static final String EVENT_TYPE = "CamelAtmosphereWebsocketEventType";
    /**
     * Set to 1 (MESSAGE_NOT_SENT_ERROR_TYPE) on the exchange that the consumer routes when the producer has no open
     * connection for some of the connection keys: the body is the message and the
     * CamelAtmosphereWebsocketConnectionKeyList header has those keys. A write that fails on an open connection is only
     * logged.
     */
    @Metadata(label = "consumer",
              description = "Set to 1 (MESSAGE_NOT_SENT_ERROR_TYPE) on the exchange that the consumer routes when the producer"
                            + " has no open connection for some of the connection keys: the body is the message and the"
                            + " CamelAtmosphereWebsocketConnectionKeyList header has those keys. A write that fails on an open"
                            + " connection is only logged.",
              javaType = "int")
    public static final String ERROR_TYPE = "CamelAtmosphereWebsocketErrorType";

    public static final int ONOPEN_EVENT_TYPE = 1;
    public static final int ONCLOSE_EVENT_TYPE = 0;
    public static final int ONERROR_EVENT_TYPE = -1;

    public static final int MESSAGE_NOT_SENT_ERROR_TYPE = 1;

    private WebsocketConstants() {
        //helper class
    }
}
