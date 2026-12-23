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
package org.apache.camel.component.thrift;

import java.net.URI;

import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.jsse.SSLContextParameters;

@UriParams
public class ThriftConfiguration {

    @UriPath(description = "For a consumer, the local host name or IP address that the Thrift server binds to, such as"
                           + " localhost, or 0.0.0.0 for all the network interfaces. For a producer, the host name or IP"
                           + " address of the remote Thrift server.")
    @Metadata(required = true)
    private String host;

    @UriPath(description = "For a consumer, the port that the Thrift server listens on (0 lets the operating system pick a"
                           + " free port). For a producer, the port of the remote Thrift server.")
    @Metadata(required = true)
    private int port;

    @UriPath(description = "The fully qualified name of the Java class that the Thrift compiler generated for the service of"
                           + " the IDL (the Java namespace of the IDL, a dot and the name of the service), for example"
                           + " org.example.Calculator. It must be on the classpath, as its Client, AsyncClient, Iface and"
                           + " AsyncIface classes are used.")
    @Metadata(required = true)
    private String service;

    @UriParam(label = "producer",
              description = "The name of the service method to call, as defined in the IDL. The producer looks the method up"
                            + " by this name and by the types of the arguments in the message body.")
    private String method;

    @UriParam(defaultValue = "BINARY",
              description = "The Thrift protocol (TProtocol) that the calls are serialized with: BINARY"
                            + " (TBinaryProtocol), JSON (TJSONProtocol), SJSON (TSimpleJSONProtocol) or COMPACT"
                            + " (TCompactProtocol). The producer and the consumer must use the same protocol. With"
                            + " negotiationType SSL or compressionType ZLIB the producer and the consumer always use BINARY."
                            + " SJSON can only write, so use it only for oneway methods: a producer call of a method with a"
                            + " reply fails before it is sent, and the consumer cannot read calls with SJSON and uses"
                            + " BINARY then.")
    private ThriftExchangeProtocol exchangeProtocol = ThriftExchangeProtocol.BINARY;

    @UriParam(label = "security", defaultValue = "PLAINTEXT",
              description = "How the connection is secured. PLAINTEXT sends the calls unencrypted and without"
                            + " authentication. SSL uses TLS, configured by sslParameters, and requires synchronous=true;"
                            + " the protocol is then always BINARY and compressionType is ignored. SASL is not supported,"
                            + " and an endpoint that uses it fails to start.")
    private ThriftNegotiationType negotiationType = ThriftNegotiationType.PLAINTEXT;

    @UriParam(label = "security",
              description = "The SSL/TLS configuration used with negotiationType SSL. The consumer requires key managers"
                            + " with its certificate, and asks the clients for a certificate only as set by the"
                            + " clientAuthentication of the server parameters. The producer verifies the server"
                            + " certificate with the trust managers (the JVM default trust store when none are set) and"
                            + " checks that it matches the host name, and sends a client certificate when key managers"
                            + " are set.")
    private SSLContextParameters sslParameters;

    @UriParam(defaultValue = "NONE",
              description = "Whether to compress the data with zlib (TZlibTransport). ZLIB only applies with"
                            + " synchronous=true and negotiationType PLAINTEXT, and the protocol is then always BINARY; it"
                            + " is ignored otherwise. The client and the server must use the same setting.")
    private ThriftCompressionType compressionType = ThriftCompressionType.NONE;

    @UriParam(label = "common",
              description = "Socket timeout (SO_TIMEOUT) in milliseconds, 0 for no timeout. On a consumer it is the read"
                            + " timeout of the client connections when the server uses blocking sockets, which is with"
                            + " synchronous=true and negotiationType SSL or compressionType ZLIB; the default non-blocking"
                            + " server ignores it. With SSL the consumer also applies it to the server socket, so an idle"
                            + " server logs a warning each time it waits that long for a new connection. On a producer it"
                            + " is only used when negotiationType is SSL.")
    private int clientTimeout;

    @UriParam(label = "consumer", defaultValue = "" + ThriftConstants.THRIFT_CONSUMER_POOL_SIZE,
              description = "The core number of threads of the thread pool of the Thrift server. With the default"
                            + " non-blocking server a thread runs one call at a time. With the blocking server"
                            + " (synchronous=true with negotiationType SSL or compressionType ZLIB) a thread serves one"
                            + " client connection for as long as it stays open, so this limits the clients served at the"
                            + " same time.")
    private int poolSize = ThriftConstants.THRIFT_CONSUMER_POOL_SIZE;

    @UriParam(label = "consumer", defaultValue = "" + ThriftConstants.THRIFT_CONSUMER_MAX_POOL_SIZE,
              description = "The maximum number of threads of the thread pool of the Thrift server. The pool adds"
                            + " threads beyond poolSize only when its task queue (of the default thread pool profile of"
                            + " Camel) is full.")
    private int maxPoolSize = ThriftConstants.THRIFT_CONSUMER_MAX_POOL_SIZE;

    @UriParam(label = "consumer", defaultValue = "true",
              description = "If enabled and an Exchange failed processing on the consumer side, the Thrift client"
                            + " receives a generic error that does not contain the exception's message. An exception that"
                            + " the Thrift method declares in the IDL is still sent as it is.")
    private boolean muteException = true;

    public String getService() {
        return service;
    }

    /**
     * The fully qualified name of the Java class that the Thrift compiler generated for the service of the IDL (the
     * Java namespace of the IDL, a dot and the name of the service), for example org.example.Calculator. It must be on
     * the classpath, as its Client, AsyncClient, Iface and AsyncIface classes are used.
     */
    public void setService(String service) {
        this.service = service;
    }

    public String getMethod() {
        return method;
    }

    /**
     * The name of the service method to call, as defined in the IDL. The producer looks the method up by this name and
     * by the types of the arguments in the message body.
     */
    public void setMethod(String method) {
        this.method = method;
    }

    public ThriftExchangeProtocol getExchangeProtocol() {
        return exchangeProtocol;
    }

    /**
     * The Thrift protocol (TProtocol) that the calls are serialized with: BINARY (TBinaryProtocol), JSON
     * (TJSONProtocol), SJSON (TSimpleJSONProtocol) or COMPACT (TCompactProtocol). The producer and the consumer must
     * use the same protocol. With negotiationType SSL or compressionType ZLIB the producer and the consumer always use
     * BINARY. SJSON can only write, so use it only for oneway methods: a producer call of a method with a reply fails
     * before it is sent, and the consumer cannot read calls with SJSON and uses BINARY then.
     */
    public void setExchangeProtocol(ThriftExchangeProtocol exchangeProtocol) {
        this.exchangeProtocol = exchangeProtocol;
    }

    public ThriftNegotiationType getNegotiationType() {
        return negotiationType;
    }

    /**
     * How the connection is secured. PLAINTEXT sends the calls unencrypted and without authentication. SSL uses TLS,
     * configured by sslParameters, and requires synchronous=true; the protocol is then always BINARY and
     * compressionType is ignored. SASL is not supported, and an endpoint that uses it fails to start.
     */
    public void setNegotiationType(ThriftNegotiationType negotiationType) {
        this.negotiationType = negotiationType;
    }

    public SSLContextParameters getSslParameters() {
        return sslParameters;
    }

    /**
     * The SSL/TLS configuration used with negotiationType SSL. The consumer requires key managers with its certificate,
     * and asks the clients for a certificate only as set by the clientAuthentication of the server parameters. The
     * producer verifies the server certificate with the trust managers (the JVM default trust store when none are set)
     * and checks that it matches the host name, and sends a client certificate when key managers are set.
     */
    public void setSslParameters(SSLContextParameters sslParameters) {
        this.sslParameters = sslParameters;
    }

    public ThriftCompressionType getCompressionType() {
        return compressionType;
    }

    /**
     * Whether to compress the data with zlib (TZlibTransport). ZLIB only applies with synchronous=true and
     * negotiationType PLAINTEXT, and the protocol is then always BINARY; it is ignored otherwise. The client and the
     * server must use the same setting.
     */
    public void setCompressionType(ThriftCompressionType compressionType) {
        this.compressionType = compressionType;
    }

    public String getHost() {
        return host;
    }

    /**
     * For a consumer, the local host name or IP address that the Thrift server binds to, such as localhost, or 0.0.0.0
     * for all the network interfaces. For a producer, the host name or IP address of the remote Thrift server.
     */
    public void setHost(String host) {
        this.host = host;
    }

    public int getPort() {
        return port;
    }

    /**
     * For a consumer, the port that the Thrift server listens on (0 lets the operating system pick a free port). For a
     * producer, the port of the remote Thrift server.
     */
    public void setPort(int port) {
        this.port = port;
    }

    public int getClientTimeout() {
        return clientTimeout;
    }

    /**
     * Socket timeout (SO_TIMEOUT) in milliseconds, 0 for no timeout. On a consumer it is the read timeout of the client
     * connections when the server uses blocking sockets, which is with synchronous=true and negotiationType SSL or
     * compressionType ZLIB; the default non-blocking server ignores it. With SSL the consumer also applies it to the
     * server socket, so an idle server logs a warning each time it waits that long for a new connection. On a producer
     * it is only used when negotiationType is SSL.
     */
    public void setClientTimeout(int clientTimeout) {
        this.clientTimeout = clientTimeout;
    }

    public int getPoolSize() {
        return poolSize;
    }

    /**
     * The core number of threads of the thread pool of the Thrift server. With the default non-blocking server a thread
     * runs one call at a time. With the blocking server (synchronous=true with negotiationType SSL or compressionType
     * ZLIB) a thread serves one client connection for as long as it stays open, so this limits the clients served at
     * the same time.
     */
    public void setPoolSize(int poolSize) {
        this.poolSize = poolSize;
    }

    public int getMaxPoolSize() {
        return maxPoolSize;
    }

    /**
     * The maximum number of threads of the thread pool of the Thrift server. The pool adds threads beyond poolSize only
     * when its task queue (of the default thread pool profile of Camel) is full.
     */
    public void setMaxPoolSize(int maxPoolSize) {
        this.maxPoolSize = maxPoolSize;
    }

    public boolean isMuteException() {
        return muteException;
    }

    /**
     * If enabled and an Exchange failed processing on the consumer side, the Thrift client receives a generic error
     * that does not contain the exception's message. An exception that the Thrift method declares in the IDL is still
     * sent as it is.
     */
    public void setMuteException(boolean muteException) {
        this.muteException = muteException;
    }

    public void parseURI(URI uri) {
        setHost(uri.getHost());

        if (uri.getPort() != -1) {
            setPort(uri.getPort());
        }

        setService(uri.getPath().substring(1));
    }
}
