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

import java.net.URI;
import java.net.URISyntaxException;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.servlet.ServletEndpoint;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;

/**
 * Receive messages from WebSocket clients that connect to a CamelWebSocketServlet with the Atmosphere framework, and
 * send messages to them.
 */
@UriEndpoint(firstVersion = "2.14.0", scheme = "atmosphere-websocket", extendsScheme = "servlet",
             title = "Atmosphere Websocket", syntax = "atmosphere-websocket:servicePath", category = {
                     Category.HTTP, Category.NETWORKING },
             headersClass = WebsocketConstants.class)
@Metadata(excludeProperties = "httpUri,contextPath,cookieHandler,connectionClose,authMethod,authUsername,authPassword,authDomain,authHost,authBearerToken,"
                              + "copyHeaders,httpMethod,ignoreResponseBody,preserveHostHeader,throwExceptionOnFailure,okStatusCodeRange,"
                              + "proxyAuthScheme,proxyAuthMethod,proxyAuthUsername,proxyAuthPassword,proxyAuthHost,proxyAuthPort,proxyAuthDomain,"
                              + "proxyAuthNtHost,proxyAuthScheme,proxyHost,proxyPort,nonProxyHosts,"
                              + "oauth2ClientId,oauth2ClientSecret,oauth2TokenEndpoint,oauth2Scope,oauth2CacheTokens,oauth2CachedTokensDefaultExpirySeconds,"
                              + "oauth2CachedTokensExpirationMarginSeconds,oauth2ResourceIndicator,oauth2BodyAuthentication,oauthProfile,"
                              + "disableStreamCache,transferException,httpBinding,async,chunked,logException,muteException,responseBufferSize,"
                              + "eagerCheckContentAvailable,mapHttpMessageBody,mapHttpMessageHeaders,mapHttpMessageFormUrlEncodedBody,"
                              + "optionsEnabled,bridgeEndpoint",
          annotations = {
                  "protocol=http",
          })
@BodyTypes(consumerOut = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.NULL },
                                   byOption = @BodyType.When(option = "useStreaming", value = "true",
                                                             carriers = { Carrier.STREAM, Carrier.NULL }),
                                   description = "A String for a text message, a byte array for a binary one; null for the"
                                                 + " open, close and error events (the servlet init parameter events=true)."
                                                 + " A message the producer could not deliver comes back with the"
                                                 + " CamelAtmosphereWebsocketErrorType header. The consumer does not reply"),
           producerIn = @BodyType(value = { Carrier.NULL, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM },
                                  description = "Text or a Reader as a text message, bytes or an InputStream as a binary"
                                                + " one; other bodies as their toString. No body sends nothing. Sent to all"
                                                + " peers with sendToAll, otherwise to the connection key headers"),
           producerOut = @BodyType(value = Carrier.UNCHANGED, description = "The body is kept"))
public class WebsocketEndpoint extends ServletEndpoint {

    private WebSocketStore store;
    private WebsocketConsumer websocketConsumer;

    @UriPath(description = "The path of the WebSocket endpoint, relative to the URL mapping of the CamelWebSocketServlet in"
                           + " the servlet container. A producer sends to the clients connected to the consumer with the same"
                           + " path.")
    @Metadata(required = true)
    private String servicePath;
    @UriParam(description = "Whether the producer sends the message to all the clients connected to this path. When"
                            + " false, it sends the message to the connections in the CamelAtmosphereWebsocketConnectionKeyList"
                            + " header, or else to the connection in the CamelAtmosphereWebsocketConnectionKey header.")
    private boolean sendToAll;
    @UriParam(description = "Whether the consumer receives messages as a stream: a text message as a java.io.Reader "
                            + "and a binary message as a java.io.InputStream, instead of a String or a byte array. "
                            + "The producer does not use this option.")
    private boolean useStreaming;

    public WebsocketEndpoint(String endPointURI, WebsocketComponent component, URI httpUri) throws URISyntaxException {
        super(endPointURI, component, httpUri);

        this.servicePath = StringHelper.before(endPointURI, "?", endPointURI);
        this.store = component.getWebSocketStore(servicePath);
    }

    @Override
    public String getServiceProtocol() {
        return "ws";
    }

    @Override
    public Producer createProducer() throws Exception {
        return new WebsocketProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        websocketConsumer = new WebsocketConsumer(this, processor);
        return websocketConsumer;
    }

    public boolean isSendToAll() {
        return sendToAll;
    }

    /**
     * Whether the producer sends the message to all the clients connected to this path. When false, it sends the
     * message to the connections in the CamelAtmosphereWebsocketConnectionKeyList header, or else to the connection in
     * the CamelAtmosphereWebsocketConnectionKey header.
     */
    public void setSendToAll(boolean sendToAll) {
        this.sendToAll = sendToAll;
    }

    public boolean isUseStreaming() {
        return useStreaming;
    }

    @Override
    public void setOauthProfile(String oauthProfile) {
        if (ObjectHelper.isNotEmpty(oauthProfile)) {
            throw new IllegalArgumentException("The atmosphere-websocket component does not support oauthProfile");
        }
        super.setOauthProfile(oauthProfile);
    }

    /**
     * Whether the consumer receives messages as a stream: a text message as a java.io.Reader and a binary message as a
     * java.io.InputStream, instead of a String or a byte array. The producer does not use this option.
     */
    public void setUseStreaming(boolean useStreaming) {
        this.useStreaming = useStreaming;
    }

    WebSocketStore getWebSocketStore() {
        return store;
    }

    public WebsocketConsumer getWebsocketConsumer() {
        return websocketConsumer;
    }
}
