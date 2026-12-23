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
package org.apache.camel.component.lumberjack;

import java.io.IOException;
import java.security.GeneralSecurityException;

import javax.net.ssl.SSLContext;

import org.apache.camel.Category;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.lumberjack.io.LumberjackServer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.jsse.SSLContextParameters;

/**
 * Receive log events from Elastic Beats, such as Filebeat, and other clients of the Lumberjack protocol.
 */
@UriEndpoint(firstVersion = "2.18.0", scheme = "lumberjack", title = "Lumberjack", syntax = "lumberjack:host:port",
             consumerOnly = true, category = { Category.MONITORING })
@BodyTypes(consumerOut = @BodyType(value = { Carrier.MAP, Carrier.LIST, Carrier.TEXT, Carrier.VALUE, Carrier.NULL },
                                   description = "The log event: a Map of its fields, such as message, source and host, with"
                                                 + " the nested objects as Maps and the arrays as Lists. A JSON frame that is"
                                                 + " not an object gives a List, a String, a number, a boolean or null"))
public class LumberjackEndpoint extends DefaultEndpoint {
    static final int DEFAULT_MAX_FRAME_SIZE = 67108864;
    static final long DEFAULT_MAX_DECOMPRESSED_SIZE = 134217728L;

    @UriPath(description = "The host name or IP address of the network interface to listen on for the connections of"
                           + " the Lumberjack clients, such as 0.0.0.0 to listen on all the interfaces. Enclose an IPv6"
                           + " address literal in brackets, such as [::1] or [::].")
    @Metadata(required = true)
    private final String host;
    @UriPath(description = "The TCP port to listen on for the connections of the Lumberjack clients. 0 lets the"
                           + " operating system pick a free port.",
             defaultValue = "" + LumberjackComponent.DEFAULT_PORT)
    private final int port;
    @UriParam(description = "The SSL configuration to accept the connections of the Lumberjack clients over TLS: the"
                            + " key store with the server certificate and, to require client certificates, the trust store"
                            + " and the clientAuthentication of the server parameters. When not set, the global SSL"
                            + " configuration (if useGlobalSslContextParameters is enabled on the component) or the"
                            + " sslContextParameters of the component is used; when none is set, the connections are"
                            + " plain TCP without TLS.")
    private SSLContextParameters sslContextParameters;
    @UriParam(label = "advanced", defaultValue = "" + DEFAULT_MAX_FRAME_SIZE,
              description = "The maximum value of a length or a count that a Lumberjack client may declare in a frame:"
                            + " the size in bytes of a string or of a compressed payload, the number of entries of a data"
                            + " frame, or the number of messages of a window. The server checks the value before it buffers"
                            + " that many bytes. A frame that declares a negative value, or a value above this limit, is"
                            + " rejected and its connection is closed. This does not limit the total size of a window,"
                            + " which holds all its messages until it is complete. Use 0 or a negative value for no limit.")
    private int maxFrameSize = DEFAULT_MAX_FRAME_SIZE;
    @UriParam(label = "advanced", defaultValue = "" + DEFAULT_MAX_DECOMPRESSED_SIZE,
              description = "The maximum size in bytes of the inflated payload of a compressed frame. If decompressing a"
                            + " frame would produce more than this many bytes, the frame is rejected and its connection is"
                            + " closed. This bounds how much memory a single compressed frame can expand into. Use 0 or a"
                            + " negative value for no limit.")
    private long maxDecompressedSize = DEFAULT_MAX_DECOMPRESSED_SIZE;
    @UriParam(label = "consumer,advanced", defaultValue = "" + LumberjackServer.DEFAULT_WORKER_COUNT,
              description = "The number of threads of the worker EventLoopGroup, which does the I/O of the connections"
                            + " and decodes their frames. Must be at least 1.")
    private int workerCount = LumberjackServer.DEFAULT_WORKER_COUNT;
    @UriParam(label = "consumer,advanced", defaultValue = "" + LumberjackServer.DEFAULT_MAXIMUM_POOL_SIZE,
              description = "The number of threads of the EventExecutorGroup that the consumer uses to route the messages,"
                            + " which keeps the messages of a connection in order and keeps the Netty event loop free when"
                            + " the route blocks. Must be at least 1.")
    private int maximumPoolSize = LumberjackServer.DEFAULT_MAXIMUM_POOL_SIZE;
    @UriParam(label = "consumer,advanced", defaultValue = "" + LumberjackServer.DEFAULT_BACKLOG,
              description = "The maximum number of incoming connections that wait to be accepted by the TCP server"
                            + " (SO_BACKLOG). The operating system may limit it. Must be at least 1.")
    private int backlog = LumberjackServer.DEFAULT_BACKLOG;

    public LumberjackEndpoint(String endpointUri, LumberjackComponent component, String host, int port) {
        super(endpointUri, component);
        this.host = host;
        this.port = port;
    }

    @Override
    public LumberjackComponent getComponent() {
        return (LumberjackComponent) super.getComponent();
    }

    @Override
    public Producer createProducer() throws Exception {
        throw new UnsupportedOperationException("The Lumberjack component cannot be used as a producer");
    }

    @Override
    public LumberjackConsumer createConsumer(Processor processor) throws Exception {
        LumberjackConsumer consumer
                = new LumberjackConsumer(this, processor, host, port, provideSSLContext(), maxFrameSize, maxDecompressedSize);
        configureConsumer(consumer);
        return consumer;
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * The SSL configuration to accept the connections of the Lumberjack clients over TLS: the key store with the server
     * certificate and, to require client certificates, the trust store and the clientAuthentication of the server
     * parameters. When not set, the global SSL configuration (if useGlobalSslContextParameters is enabled on the
     * component) or the sslContextParameters of the component is used; when none is set, the connections are plain TCP
     * without TLS.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public int getMaxFrameSize() {
        return maxFrameSize;
    }

    /**
     * The maximum value of a length or a count that a Lumberjack client may declare in a frame: the size in bytes of a
     * string or of a compressed payload, the number of entries of a data frame, or the number of messages of a window.
     * The server checks the value before it buffers that many bytes. A frame that declares a negative value, or a value
     * above this limit, is rejected and its connection is closed. This does not limit the total size of a window, which
     * holds all its messages until it is complete. Use 0 or a negative value for no limit.
     */
    public void setMaxFrameSize(int maxFrameSize) {
        this.maxFrameSize = maxFrameSize;
    }

    public long getMaxDecompressedSize() {
        return maxDecompressedSize;
    }

    /**
     * The maximum size in bytes of the inflated payload of a compressed frame. If decompressing a frame would produce
     * more than this many bytes, the frame is rejected and its connection is closed. This bounds how much memory a
     * single compressed frame can expand into. Use 0 or a negative value for no limit.
     */
    public void setMaxDecompressedSize(long maxDecompressedSize) {
        this.maxDecompressedSize = maxDecompressedSize;
    }

    public int getWorkerCount() {
        return workerCount;
    }

    /**
     * The number of threads of the worker EventLoopGroup, which does the I/O of the connections and decodes their
     * frames. Must be at least 1.
     */
    public void setWorkerCount(int workerCount) {
        this.workerCount = workerCount;
    }

    public int getMaximumPoolSize() {
        return maximumPoolSize;
    }

    /**
     * The number of threads of the EventExecutorGroup that the consumer uses to route the messages, which keeps the
     * messages of a connection in order and keeps the Netty event loop free when the route blocks. Must be at least 1.
     */
    public void setMaximumPoolSize(int maximumPoolSize) {
        this.maximumPoolSize = maximumPoolSize;
    }

    public int getBacklog() {
        return backlog;
    }

    /**
     * The maximum number of incoming connections that wait to be accepted by the TCP server (SO_BACKLOG). The operating
     * system may limit it. Must be at least 1.
     */
    public void setBacklog(int backlog) {
        this.backlog = backlog;
    }

    private SSLContext provideSSLContext() throws GeneralSecurityException, IOException {
        if (sslContextParameters != null) {
            return sslContextParameters.createSSLContext(getCamelContext());
        } else if (getComponent().getSslContextParameters() != null) {
            return getComponent().getSslContextParameters().createSSLContext(getCamelContext());
        } else {
            return null;
        }
    }
}
