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
package org.apache.camel.component.netty;

import org.apache.camel.spi.Metadata;

/**
 * Netty constants
 */
public final class NettyConstants {
    /**
     * Whether to close the channel when the processing of the message is complete (true), or keep it open (false),
     * overriding the disconnect option for this message.
     */
    @Metadata(description = "Whether to close the channel when the processing of the message is complete (true), or keep it open"
                            + " (false), overriding the disconnect option for this message.",
              javaType = "Boolean")
    public static final String NETTY_CLOSE_CHANNEL_WHEN_COMPLETE = "CamelNettyCloseChannelWhenComplete";
    /**
     * The Netty ChannelHandlerContext of the channel that received the message.
     */
    @Metadata(description = "The Netty ChannelHandlerContext of the channel that received the message.",
              javaType = "io.netty.channel.ChannelHandlerContext")
    public static final String NETTY_CHANNEL_HANDLER_CONTEXT = "CamelNettyChannelHandlerContext";
    public static final String NETTY_MESSAGE_EVENT = "CamelNettyMessageEvent";
    /**
     * The address of the remote peer of the channel. For UDP, the address of the sender of the datagram.
     */
    @Metadata(description = "The address of the remote peer of the channel. For UDP, the address of the sender of the datagram.",
              javaType = "java.net.SocketAddress", important = true)
    public static final String NETTY_REMOTE_ADDRESS = "CamelNettyRemoteAddress";
    /**
     * The local address of the channel that received the message.
     */
    @Metadata(description = "The local address of the channel that received the message.", javaType = "java.net.SocketAddress")
    public static final String NETTY_LOCAL_ADDRESS = "CamelNettyLocalAddress";
    /**
     * The SSLSession of the connection, when ssl is true.
     */
    @Metadata(description = "The SSLSession of the connection, when ssl is true.", javaType = "javax.net.ssl.SSLSession")
    public static final String NETTY_SSL_SESSION = "CamelNettySSLSession";
    /**
     * The subject name of the client certificate, when sslClientCertHeaders is true.
     */
    @Metadata(description = "The subject name of the client certificate, when sslClientCertHeaders is true.",
              javaType = "String")
    public static final String NETTY_SSL_CLIENT_CERT_SUBJECT_NAME = "CamelNettySSLClientCertSubjectName";
    /**
     * The issuer name of the client certificate, when sslClientCertHeaders is true.
     */
    @Metadata(description = "The issuer name of the client certificate, when sslClientCertHeaders is true.",
              javaType = "String")
    public static final String NETTY_SSL_CLIENT_CERT_ISSUER_NAME = "CamelNettySSLClientCertIssuerName";
    /**
     * The serial number of the client certificate, when sslClientCertHeaders is true.
     */
    @Metadata(description = "The serial number of the client certificate, when sslClientCertHeaders is true.",
              javaType = "String")
    public static final String NETTY_SSL_CLIENT_CERT_SERIAL_NO = "CamelNettySSLClientCertSerialNumber";
    /**
     * The start of the validity period of the client certificate, when sslClientCertHeaders is true.
     */
    @Metadata(description = "The start of the validity period of the client certificate, when sslClientCertHeaders is true.",
              javaType = "java.util.Date")
    public static final String NETTY_SSL_CLIENT_CERT_NOT_BEFORE = "CamelNettySSLClientCertNotBefore";
    /**
     * The end of the validity period of the client certificate, when sslClientCertHeaders is true.
     */
    @Metadata(description = "The end of the validity period of the client certificate, when sslClientCertHeaders is true.",
              javaType = "java.util.Date")
    public static final String NETTY_SSL_CLIENT_CERT_NOT_AFTER = "CamelNettySSLClientCertNotAfter";
    /**
     * The request timeout in milliseconds for this message, overriding the requestTimeout option of the producer.
     */
    @Metadata(description = "The request timeout in milliseconds for this message, overriding the requestTimeout option of the"
                            + " producer.",
              javaType = "Long")
    public static final String NETTY_REQUEST_TIMEOUT = "CamelNettyRequestTimeout";
    /**
     * The Netty Channel that is used again for the exchange when reuseChannel is true. It is set as an exchange
     * property, not as a header.
     */
    @Metadata(description = "The Netty Channel that is used again for the exchange when reuseChannel is true. It is set as an"
                            + " exchange property, not as a header.",
              javaType = "io.netty.channel.Channel")
    public static final String NETTY_CHANNEL = "CamelNettyChannel";
    // used internally for HTTP 100 continue
    public static final String NETTY_CLIENT_CONTINUE = "CamelClientContinue";

    private NettyConstants() {
        // Utility class
    }

}
