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
package org.apache.camel.component.cometd;

import java.io.File;
import java.io.InputStream;
import java.io.Reader;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.StreamCache;
import org.apache.camel.WrappedFile;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.DefaultHeaderFilterStrategy;
import org.apache.camel.support.DefaultMessage;
import org.cometd.bayeux.server.ServerChannel;
import org.cometd.bayeux.server.ServerMessage;
import org.cometd.bayeux.server.ServerSession;
import org.cometd.server.BayeuxServerImpl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.cometd.bayeux.Message.DATA_FIELD;

/**
 * A Strategy used to convert between a Camel {@link Exchange} and to and from a Cometd messages
 */
public class CometdBinding {

    public static final String HEADERS_FIELD = "CamelHeaders";
    /**
     * The id of the CometD session of the client that published the message, set by the consumer.
     */
    @Metadata(description = "The id of the CometD session of the client that published the message, set by the consumer.",
              javaType = "String")
    public static final String COMETD_CLIENT_ID_HEADER_NAME = "CometdClientId";
    /**
     * The subscription field of the received Bayeux message, set by the consumer when the message has this field.
     */
    @Metadata(description = "The subscription field of the received Bayeux message, set by the consumer when the message has"
                            + " this field.",
              javaType = "String")
    public static final String COMETD_SUBSCRIPTION_HEADER_NAME = "subscription";
    public static final String COMETD_SESSION_ATTR_HEADER_NAME = "CometdSessionAttr";

    private static final Logger LOG = LoggerFactory.getLogger(CometdBinding.class);

    private final BayeuxServerImpl bayeux;
    private final HeaderFilterStrategy headerFilterStrategy;
    private boolean enableSessionHeader;

    public CometdBinding(BayeuxServerImpl bayeux) {
        this(bayeux, false);
    }

    public CometdBinding(BayeuxServerImpl bayeux, boolean enableSessionHeader) {
        this(bayeux, enableSessionHeader, new DefaultHeaderFilterStrategy());
    }

    public CometdBinding(BayeuxServerImpl bayeux, boolean enableSessionHeader, HeaderFilterStrategy headerFilterStrategy) {
        this.bayeux = bayeux;
        this.enableSessionHeader = enableSessionHeader;
        this.headerFilterStrategy = headerFilterStrategy;
    }

    public ServerMessage.Mutable createCometdMessage(ServerChannel channel, ServerSession serverSession, Message camelMessage)
            throws InvalidPayloadException {
        ServerMessage.Mutable mutable = bayeux.newMessage();
        mutable.setChannel(channel.getId());

        if (serverSession != null) {
            mutable.setClientId(serverSession.getId());
        }
        addHeadersToMessage(mutable, camelMessage);
        Object body = camelMessage.getBody();
        if (body == null) {
            // publish a JSON null: setData(null) leaves out the data field, and the clients take a message without
            // data for the reply of a publish, so their subscribers never receive it
            mutable.put(DATA_FIELD, null);
        } else {
            if (isStreamOrFile(body)) {
                // the JSON of the message has the toString of a stream or a file, so publish its content as text
                body = camelMessage.getMandatoryBody(String.class);
            }
            mutable.setData(body);
        }
        return mutable;
    }

    private static boolean isStreamOrFile(Object body) {
        return body instanceof StreamCache || body instanceof InputStream || body instanceof Reader
                || body instanceof File || body instanceof Path || body instanceof WrappedFile;
    }

    public Message createCamelMessage(
            CamelContext camelContext, ServerSession remote, ServerMessage cometdMessage, Object data) {
        if (cometdMessage != null) {
            data = cometdMessage.getData();
        }

        Message message = new DefaultMessage(camelContext);
        message.setBody(data);
        Map<String, Object> headers = getHeadersFromMessage(cometdMessage);
        if (headers != null) {
            for (Entry<String, Object> entry : headers.entrySet()) {
                String name = entry.getKey();
                Object value = entry.getValue();
                if (headerFilterStrategy == null
                        || !headerFilterStrategy.applyFilterToExternalHeaders(name, value, null)) {
                    message.setHeader(name, value);
                }
            }
        }
        message.setHeader(COMETD_CLIENT_ID_HEADER_NAME, remote.getId());

        if (cometdMessage != null && cometdMessage.get(COMETD_SUBSCRIPTION_HEADER_NAME) != null) {
            message.setHeader(COMETD_SUBSCRIPTION_HEADER_NAME, cometdMessage.get(COMETD_SUBSCRIPTION_HEADER_NAME));
        }

        if (enableSessionHeader) {
            addSessionAttributesToMessageHeaders(remote, message);
        }

        return message;
    }

    private void addSessionAttributesToMessageHeaders(ServerSession remote, Message message) {
        Set<String> attributeNames = remote.getAttributeNames();
        for (String attributeName : attributeNames) {
            Object attribute = remote.getAttribute(attributeName);

            if (attribute instanceof Integer || attribute instanceof String || attribute instanceof Long
                    || attribute instanceof Double || attribute instanceof Boolean) {
                message.setHeader(attributeName, attribute);
            } else {
                // Do we need to support other type of session objects ?
                LOG.info(
                        "Session attribute {} has a value of {} which cannot be included as at header because it is not an int, string, or long.",
                        attributeName, attribute);
            }

        }
    }

    public void addHeadersToMessage(ServerMessage.Mutable cometdMessage, Message camelMessage) {
        if (camelMessage.hasHeaders()) {
            Map<String, Object> filtered = new HashMap<>();
            for (Entry<String, Object> entry : camelMessage.getHeaders().entrySet()) {
                if (entry != null && entry.getKey() != null) {
                    if (headerFilterStrategy == null
                            || !headerFilterStrategy.applyFilterToCamelHeaders(entry.getKey(), entry.getValue(), null)) {
                        filtered.put(entry.getKey(), entry.getValue());
                    }
                }
            }
            if (!filtered.isEmpty()) {
                Map<String, Object> ext = cometdMessage.getExt(true);
                ext.put(HEADERS_FIELD, filtered);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> getHeadersFromMessage(ServerMessage message) {
        Map<String, Object> ext = message.getExt();
        if (ext != null && ext.containsKey(HEADERS_FIELD)) {
            return (Map<String, Object>) ext.get(HEADERS_FIELD);
        } else {
            return null;
        }
    }

}
