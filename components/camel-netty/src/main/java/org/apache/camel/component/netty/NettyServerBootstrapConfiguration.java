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

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.group.ChannelGroup;
import io.netty.handler.ssl.SslHandler;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.jsse.SSLContextParameters;

@UriParams
public class NettyServerBootstrapConfiguration implements Cloneable {

    public static final String DEFAULT_ENABLED_PROTOCOLS = "TLSv1.2,TLSv1.3";

    @UriPath(enums = "tcp,udp", description = "The transport protocol: tcp or udp.")
    @Metadata(required = true)
    protected String protocol;
    @UriPath
    @Metadata(required = true,
              description = "The host name or IP address. For the consumer it is the local address to bind to, such as localhost,"
                            + " or 0.0.0.0 for all network interfaces; a UDP consumer joins the multicast group when it is a"
                            + " multicast address. For the producer, and for a consumer in clientMode, it is the remote host to"
                            + " connect to.")
    protected String host;
    @UriPath
    @Metadata(required = true,
              description = "The port number: the local port the consumer listens on, or the remote port that the producer (and a"
                            + " consumer in clientMode) connects to.")
    protected int port;
    @UriParam(label = "consumer,advanced",
              description = "Whether to set the SO_BROADCAST socket option on UDP channels, which allows sending datagrams to a"
                            + " broadcast address. Multicast does not need it: a UDP consumer whose host is a multicast address"
                            + " joins that group.")
    protected boolean broadcast;
    @UriParam(label = "advanced", defaultValue = "65536",
              description = "The size in bytes of the socket send buffer (SO_SNDBUF). Only used for UDP.")
    protected int sendBufferSize = 65536;
    @UriParam(label = "advanced", defaultValue = "65536",
              description = "The size in bytes of the socket receive buffer (SO_RCVBUF). Only used for UDP.")
    protected int receiveBufferSize = 65536;
    @UriParam(label = "advanced",
              description = "The size in bytes of the buffer that a UDP consumer allocates for each read (a Netty"
                            + " FixedRecvByteBufAllocator), which is the largest datagram it receives in full. When not set,"
                            + " Netty's default of 2048 bytes applies. Only used by the UDP consumer.")
    protected int receiveBufferSizePredictor;
    @UriParam(label = "consumer,advanced", defaultValue = "1",
              description = "The number of threads of the boss EventLoopGroup, which accepts the connections of a TCP server. Not"
                            + " used when bossGroup is set.")
    protected int bossCount = 1;
    @UriParam(label = "advanced",
              description = "The number of threads of the worker EventLoopGroup, which does the I/O of the channels. When 0 (not"
                            + " set), Netty's default applies: twice the number of CPU cores, or the value of the"
                            + " io.netty.eventLoopThreads system property. Not used when workerGroup is set.")
    protected int workerCount;
    @UriParam(defaultValue = "true",
              description = "Whether to set the SO_KEEPALIVE socket option on TCP connections (the connections of the producer,"
                            + " and the ones a TCP server accepts), so the operating system sends keep-alive probes on an idle"
                            + " connection and notices a peer that is gone. netty-http also uses it as the default of the"
                            + " Connection header (keep-alive or close).")
    protected boolean keepAlive = true;
    @UriParam(defaultValue = "true",
              description = "Whether to set the TCP_NODELAY socket option on TCP connections, which turns off Nagle's algorithm"
                            + " so small writes are sent at once instead of being combined.")
    protected boolean tcpNoDelay = true;
    @UriParam(defaultValue = "true",
              description = "Whether to set the SO_REUSEADDR socket option, which allows binding to a local address and port that"
                            + " a previous socket still holds (such as a connection in TIME_WAIT), for example when a server"
                            + " restarts.")
    protected boolean reuseAddress = true;
    @UriParam(label = "producer", defaultValue = "10000",
              description = "The time in milliseconds to wait for a TCP connection to the remote server to be established (the"
                            + " Netty CONNECT_TIMEOUT_MILLIS option), used by the producer and by a consumer in clientMode. 0 means"
                            + " no timeout.")
    protected int connectTimeout = 10000;
    @UriParam(label = "consumer,advanced",
              description = "The maximum number of incoming connections that wait to be accepted by the TCP server (SO_BACKLOG)."
                            + " The operating system may limit it. When 0 (not set), Netty uses the SOMAXCONN value of the"
                            + " operating system.")
    protected int backlog;
    @UriParam(label = "consumer,advanced",
              description = "A custom ServerInitializerFactory that builds the channel pipeline (handlers, encoders and decoders)"
                            + " of the consumer, instead of the default one. Not used by netty-http.")
    protected ServerInitializerFactory serverInitializerFactory;
    @UriParam(label = "consumer,advanced",
              description = "A custom NettyServerBootstrapFactory that the consumer starts instead of creating its own server"
                            + " bootstrap. The consumer does not initialize it, and serverInitializerFactory is then not used. Not"
                            + " used by netty-http.")
    protected NettyServerBootstrapFactory nettyServerBootstrapFactory;
    @UriParam(label = "advanced", prefix = "option.", multiValue = true,
              description = "Additional Netty channel options, each set with the option. prefix and the name of a Netty"
                            + " ChannelOption constant, for example option.SO_LINGER=5. Only channel options with a boolean or"
                            + " integer value (such as SO_LINGER, SO_TIMEOUT, IP_TOS, IP_MULTICAST_TTL or WRITE_SPIN_COUNT) are"
                            + " recognized; other names are ignored. The producer sets them on the channels it opens (it skips the"
                            + " child. options). The consumer passes the values to Netty as text, which Netty rejects for"
                            + " these options, so the consumer fails to start.")
    protected Map<String, Object> options;
    // SSL options is also part of the server bootstrap as the server listener on port X is either plain or SSL
    @UriParam(label = "security", description = "Whether to use SSL/TLS on the connections of this endpoint.")
    protected boolean ssl;
    @UriParam(label = "security",
              description = "When enabled and in SSL mode, then the Netty consumer will enrich the Camel Message with headers having"
                            + " information about the client certificate such as subject name, issuer name, serial number, and the valid date range.")
    protected boolean sslClientCertHeaders;
    @UriParam(label = "security",
              description = "A custom Netty SslHandler to use when ssl is true, instead of the one that Camel creates.")
    protected SslHandler sslHandler;
    @UriParam(label = "security", description = "The SSLContextParameters that configure SSL/TLS when ssl is true.")
    protected SSLContextParameters sslContextParameters;
    @UriParam(label = "consumer,security",
              description = "Configures whether the server needs client authentication when using SSL.")
    protected boolean needClientAuth;
    @UriParam(label = "security",
              description = "The keystore with the key and certificate of this endpoint, used when ssl is true and"
                            + " sslContextParameters is not set. Is loaded by default from classpath, but you can prefix with"
                            + " classpath:, file:, or http: to load the resource from different systems.")
    @Metadata(supportFileReference = true)
    protected String keyStoreResource;
    @UriParam(label = "security",
              description = "The truststore with the certificates that this endpoint trusts, used when ssl is true and"
                            + " sslContextParameters is not set. Is loaded by default from classpath, but you can prefix with"
                            + " classpath:, file:, or http: to load the resource from different systems.")
    @Metadata(supportFileReference = true)
    protected String trustStoreResource;
    @UriParam(label = "security",
              description = "The type of the keystore and the truststore, such as JKS or PKCS12. Defaults to JKS if not set.")
    protected String keyStoreFormat;
    @UriParam(label = "security",
              description = "The algorithm of the KeyManagerFactory and the TrustManagerFactory, such as SunX509 or PKIX."
                            + " Defaults to SunX509 if not set.")
    protected String securityProvider;
    @UriParam(defaultValue = DEFAULT_ENABLED_PROTOCOLS, label = "security",
              description = "The SSL/TLS protocols to enable, as a comma-separated list. Not used when sslContextParameters is"
                            + " set.")
    protected String enabledProtocols = DEFAULT_ENABLED_PROTOCOLS;
    @UriParam(label = "security", security = "secret",
              description = "Password to use for the keyStore and trustStore. The same password must be configured for both resources.")
    protected String passphrase;
    @UriParam(label = "advanced",
              description = "Whether to use a Netty native transport (epoll on Linux, kqueue on macOS and BSD) instead of NIO."
                            + " The netty-transport-native-epoll or netty-transport-native-kqueue JAR for the operating system must"
                            + " be on the classpath; the endpoint fails to start when neither transport is available.")
    protected boolean nativeTransport;
    @UriParam(label = "consumer,advanced",
              description = "An explicit EventLoopGroup to use as the boss group of a TCP server, which accepts the connections,"
                            + " for example to share it among several consumers. When not set, each consumer creates its own with"
                            + " bossCount threads.")
    protected EventLoopGroup bossGroup;
    @UriParam(label = "advanced",
              description = "An explicit EventLoopGroup to use as the worker group, which does the I/O of the channels, for"
                            + " example to share it among several consumers and producers. When not set, each consumer and producer"
                            + " creates its own with workerCount threads.")
    protected EventLoopGroup workerGroup;
    @UriParam(label = "advanced",
              description = "An explicit Netty ChannelGroup in which a TCP server (consumer) or the producer keeps its open"
                            + " channels, and closes them when it stops. When not set, each creates its own.")
    protected ChannelGroup channelGroup;
    @UriParam(label = "common,advanced",
              description = "The name of the network interface (such as eth0) for UDP multicast: a UDP consumer whose host is a"
                            + " multicast address joins the group on it (lo when not set), and the producer sends multicast"
                            + " datagrams through it (IP_MULTICAST_IF).")
    protected String networkInterface;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether a consumer in clientMode connects again when the connection is closed or cannot be made. If"
                            + " the first connection fails, the consumer then starts without a connection and keeps trying; when"
                            + " false, the consumer fails to start.")
    private boolean reconnect = true;
    @UriParam(label = "consumer", defaultValue = "10000",
              description = "The time in milliseconds that a consumer in clientMode waits before each attempt to connect again.")
    private int reconnectInterval = 10000;
    @UriParam(label = "advanced",
              description = "The path of a Unix domain socket that the TCP server (consumer) or the producer uses instead of a"
                            + " TCP socket. Host and port are still required, but are not used. Requires nativeTransport=true, and"
                            + " is not used with clientMode or UDP.")
    private String unixDomainSocketPath;
    @UriParam(label = "advanced", defaultValue = "100",
              description = "The maximum time in milliseconds that a stopping TCP consumer waits for its channels to close and"
                            + " for each of its thread pools to shut down. It continues after that time without waiting further.")
    private int shutdownTimeout = 100;

    public String getAddress() {
        if (unixDomainSocketPath != null) {
            return unixDomainSocketPath;
        }
        return host + ":" + port;
    }

    public boolean isTcp() {
        return protocol.equalsIgnoreCase("tcp");
    }

    public void addAdditionalOptions(Map<String, Object> extractedOptions) {
        // additional netty options, we don't want to store an empty map, so set it as null if empty
        if (extractedOptions.isEmpty()) {
            options = null;
        } else {
            if (options == null) {
                options = new HashMap<>();
            }
            extractedOptions.forEach((key, value) -> {
                Object val = getOptionValue(key, (String) value);
                if (val != null) {
                    options.put(key, val);
                }
            });
        }
    }

    public Object getOptionValue(String option, String value) {
        if (option.contains(ChannelOption.CONNECT_TIMEOUT_MILLIS.name())) {
            return Integer.valueOf(value);
        } else if (option.contains(ChannelOption.MAX_MESSAGES_PER_WRITE.name())) {
            return Integer.valueOf(value);
        } else if (option.contains(ChannelOption.WRITE_SPIN_COUNT.name())) {
            return Integer.valueOf(value);
        } else if (option.contains(ChannelOption.ALLOW_HALF_CLOSURE.name())) {
            return Boolean.valueOf(value);
        } else if (option.contains(ChannelOption.AUTO_READ.name())) {
            return Boolean.valueOf(value);
        } else if (option.contains(ChannelOption.AUTO_CLOSE.name())) {
            return Boolean.valueOf(value);
        } else if (option.contains(ChannelOption.SO_BROADCAST.name())) {
            return Boolean.valueOf(value);
        } else if (option.contains(ChannelOption.SO_KEEPALIVE.name())) {
            return Boolean.valueOf(value);
        } else if (option.contains(ChannelOption.SO_SNDBUF.name())) {
            return Integer.valueOf(value);
        } else if (option.contains(ChannelOption.SO_RCVBUF.name())) {
            return Integer.valueOf(value);
        } else if (option.contains(ChannelOption.SO_REUSEADDR.name())) {
            return Boolean.valueOf(value);
        } else if (option.contains(ChannelOption.SO_LINGER.name())) {
            return Integer.valueOf(value);
        } else if (option.contains(ChannelOption.SO_BACKLOG.name())) {
            return Integer.valueOf(value);
        } else if (option.contains(ChannelOption.SO_TIMEOUT.name())) {
            return Integer.valueOf(value);
        } else if (option.contains(ChannelOption.IP_TOS.name())) {
            return Integer.valueOf(value);
        } else if (option.contains(ChannelOption.IP_MULTICAST_TTL.name())) {
            return Integer.valueOf(value);
        } else if (option.contains(ChannelOption.IP_MULTICAST_LOOP_DISABLED.name())) {
            return Boolean.valueOf(value);
        } else if (option.contains(ChannelOption.TCP_NODELAY.name())) {
            return Boolean.valueOf(value);
        } else if (option.contains(ChannelOption.TCP_FASTOPEN_CONNECT.name())) {
            return Boolean.valueOf(value);
        } else if (option.contains(ChannelOption.TCP_FASTOPEN.name())) {
            return Integer.valueOf(value);
        } else if (option.contains(ChannelOption.SINGLE_EVENTEXECUTOR_PER_GROUP.name())) {
            return Boolean.valueOf(value);
        }
        return null;
    }

    public String getProtocol() {
        return protocol;
    }

    /**
     * The transport protocol: tcp or udp.
     */
    public void setProtocol(String protocol) {
        this.protocol = protocol;
    }

    public String getHost() {
        return host;
    }

    /**
     * The host name or IP address. For the consumer it is the local address to bind to, such as localhost, or 0.0.0.0
     * for all network interfaces; a UDP consumer joins the multicast group when it is a multicast address. For the
     * producer, and for a consumer in clientMode, it is the remote host to connect to.
     */
    public void setHost(String host) {
        this.host = host;
    }

    public int getPort() {
        return port;
    }

    /**
     * The port number: the local port the consumer listens on, or the remote port that the producer (and a consumer in
     * clientMode) connects to.
     */
    public void setPort(int port) {
        this.port = port;
    }

    public boolean isBroadcast() {
        return broadcast;
    }

    /**
     * Whether to set the SO_BROADCAST socket option on UDP channels, which allows sending datagrams to a broadcast
     * address. Multicast does not need it: a UDP consumer whose host is a multicast address joins that group.
     */
    public void setBroadcast(boolean broadcast) {
        this.broadcast = broadcast;
    }

    public int getSendBufferSize() {
        return sendBufferSize;
    }

    /**
     * The size in bytes of the socket send buffer (SO_SNDBUF). Only used for UDP.
     */
    public void setSendBufferSize(int sendBufferSize) {
        this.sendBufferSize = sendBufferSize;
    }

    public int getReceiveBufferSize() {
        return receiveBufferSize;
    }

    /**
     * The size in bytes of the socket receive buffer (SO_RCVBUF). Only used for UDP.
     */
    public void setReceiveBufferSize(int receiveBufferSize) {
        this.receiveBufferSize = receiveBufferSize;
    }

    public int getReceiveBufferSizePredictor() {
        return receiveBufferSizePredictor;
    }

    /**
     * The size in bytes of the buffer that a UDP consumer allocates for each read (a Netty FixedRecvByteBufAllocator),
     * which is the largest datagram it receives in full. When not set, Netty's default of 2048 bytes applies. Only used
     * by the UDP consumer.
     */
    public void setReceiveBufferSizePredictor(int receiveBufferSizePredictor) {
        this.receiveBufferSizePredictor = receiveBufferSizePredictor;
    }

    public int getWorkerCount() {
        return workerCount;
    }

    /**
     * The number of threads of the worker EventLoopGroup, which does the I/O of the channels. When 0 (not set), Netty's
     * default applies: twice the number of CPU cores, or the value of the io.netty.eventLoopThreads system property.
     * Not used when workerGroup is set.
     */
    public void setWorkerCount(int workerCount) {
        this.workerCount = workerCount;
    }

    public int getBossCount() {
        return bossCount;
    }

    /**
     * The number of threads of the boss EventLoopGroup, which accepts the connections of a TCP server. Not used when
     * bossGroup is set.
     */
    public void setBossCount(int bossCount) {
        this.bossCount = bossCount;
    }

    public boolean isKeepAlive() {
        return keepAlive;
    }

    /**
     * Whether to set the SO_KEEPALIVE socket option on TCP connections (the connections of the producer, and the ones a
     * TCP server accepts), so the operating system sends keep-alive probes on an idle connection and notices a peer
     * that is gone. netty-http also uses it as the default of the Connection header (keep-alive or close).
     */
    public void setKeepAlive(boolean keepAlive) {
        this.keepAlive = keepAlive;
    }

    public boolean isTcpNoDelay() {
        return tcpNoDelay;
    }

    /**
     * Whether to set the TCP_NODELAY socket option on TCP connections, which turns off Nagle's algorithm so small
     * writes are sent at once instead of being combined.
     */
    public void setTcpNoDelay(boolean tcpNoDelay) {
        this.tcpNoDelay = tcpNoDelay;
    }

    public boolean isReuseAddress() {
        return reuseAddress;
    }

    /**
     * Whether to set the SO_REUSEADDR socket option, which allows binding to a local address and port that a previous
     * socket still holds (such as a connection in TIME_WAIT), for example when a server restarts.
     */
    public void setReuseAddress(boolean reuseAddress) {
        this.reuseAddress = reuseAddress;
    }

    public int getConnectTimeout() {
        return connectTimeout;
    }

    /**
     * The time in milliseconds to wait for a TCP connection to the remote server to be established (the Netty
     * CONNECT_TIMEOUT_MILLIS option), used by the producer and by a consumer in clientMode. 0 means no timeout.
     */
    public void setConnectTimeout(int connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public int getBacklog() {
        return backlog;
    }

    /**
     * The maximum number of incoming connections that wait to be accepted by the TCP server (SO_BACKLOG). The operating
     * system may limit it. When 0 (not set), Netty uses the SOMAXCONN value of the operating system.
     */
    public void setBacklog(int backlog) {
        this.backlog = backlog;
    }

    public boolean isSsl() {
        return ssl;
    }

    /**
     * Whether to use SSL/TLS on the connections of this endpoint.
     */
    public void setSsl(boolean ssl) {
        this.ssl = ssl;
    }

    public boolean isSslClientCertHeaders() {
        return sslClientCertHeaders;
    }

    /**
     * When enabled and in SSL mode, then the Netty consumer will enrich the Camel Message with headers having
     * information about the client certificate such as subject name, issuer name, serial number, and the valid date
     * range.
     */
    public void setSslClientCertHeaders(boolean sslClientCertHeaders) {
        this.sslClientCertHeaders = sslClientCertHeaders;
    }

    public SslHandler getSslHandler() {
        return sslHandler;
    }

    /**
     * A custom Netty SslHandler to use when ssl is true, instead of the one that Camel creates.
     */
    public void setSslHandler(SslHandler sslHandler) {
        this.sslHandler = sslHandler;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * The SSLContextParameters that configure SSL/TLS when ssl is true.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public boolean isNeedClientAuth() {
        return needClientAuth;
    }

    /**
     * Configures whether the server needs client authentication when using SSL.
     */
    public void setNeedClientAuth(boolean needClientAuth) {
        this.needClientAuth = needClientAuth;
    }

    public String getKeyStoreResource() {
        return keyStoreResource;
    }

    /**
     * The keystore with the key and certificate of this endpoint, used when ssl is true and sslContextParameters is not
     * set. Is loaded by default from classpath, but you can prefix with classpath:, file:, or http: to load the
     * resource from different systems.
     */
    public void setKeyStoreResource(String keyStoreResource) {
        this.keyStoreResource = keyStoreResource;
    }

    public String getTrustStoreResource() {
        return trustStoreResource;
    }

    /**
     * The truststore with the certificates that this endpoint trusts, used when ssl is true and sslContextParameters is
     * not set. Is loaded by default from classpath, but you can prefix with classpath:, file:, or http: to load the
     * resource from different systems.
     */
    public void setTrustStoreResource(String trustStoreResource) {
        this.trustStoreResource = trustStoreResource;
    }

    public String getKeyStoreFormat() {
        return keyStoreFormat;
    }

    /**
     * The type of the keystore and the truststore, such as JKS or PKCS12. Defaults to JKS if not set.
     */
    public void setKeyStoreFormat(String keyStoreFormat) {
        this.keyStoreFormat = keyStoreFormat;
    }

    public String getSecurityProvider() {
        return securityProvider;
    }

    /**
     * The algorithm of the KeyManagerFactory and the TrustManagerFactory, such as SunX509 or PKIX. Defaults to SunX509
     * if not set.
     */
    public void setSecurityProvider(String securityProvider) {
        this.securityProvider = securityProvider;
    }

    public String getPassphrase() {
        return passphrase;
    }

    /**
     * Password to use for the keyStore and trustStore. The same password must be configured for both resources.
     */
    public void setPassphrase(String passphrase) {
        this.passphrase = passphrase;
    }

    public ServerInitializerFactory getServerInitializerFactory() {
        return serverInitializerFactory;
    }

    /**
     * A custom ServerInitializerFactory that builds the channel pipeline (handlers, encoders and decoders) of the
     * consumer, instead of the default one. Not used by netty-http.
     */
    public void setServerInitializerFactory(ServerInitializerFactory serverInitializerFactory) {
        this.serverInitializerFactory = serverInitializerFactory;
    }

    public NettyServerBootstrapFactory getNettyServerBootstrapFactory() {
        return nettyServerBootstrapFactory;
    }

    /**
     * A custom NettyServerBootstrapFactory that the consumer starts instead of creating its own server bootstrap. The
     * consumer does not initialize it, and serverInitializerFactory is then not used. Not used by netty-http.
     */
    public void setNettyServerBootstrapFactory(NettyServerBootstrapFactory nettyServerBootstrapFactory) {
        this.nettyServerBootstrapFactory = nettyServerBootstrapFactory;
    }

    public Map<String, Object> getOptions() {
        return options;
    }

    /**
     * Additional Netty channel options, each set with the option. prefix and the name of a Netty ChannelOption
     * constant, for example option.SO_LINGER=5. Only channel options with a boolean or integer value (such as
     * SO_LINGER, SO_TIMEOUT, IP_TOS, IP_MULTICAST_TTL or WRITE_SPIN_COUNT) are recognized; other names are ignored. The
     * producer sets them on the channels it opens (it skips the child. options). The consumer passes the values to
     * Netty as text, which Netty rejects for these options, so the consumer fails to start.
     */
    public void setOptions(Map<String, Object> options) {
        this.options = options;
    }

    public boolean isNativeTransport() {
        return nativeTransport;
    }

    /**
     * Whether to use a Netty native transport (epoll on Linux, kqueue on macOS and BSD) instead of NIO. The
     * netty-transport-native-epoll or netty-transport-native-kqueue JAR for the operating system must be on the
     * classpath; the endpoint fails to start when neither transport is available.
     */
    public void setNativeTransport(boolean nativeTransport) {
        this.nativeTransport = nativeTransport;
    }

    public EventLoopGroup getBossGroup() {
        return bossGroup;
    }

    /**
     * An explicit EventLoopGroup to use as the boss group of a TCP server, which accepts the connections, for example
     * to share it among several consumers. When not set, each consumer creates its own with bossCount threads.
     */
    public void setBossGroup(EventLoopGroup bossGroup) {
        this.bossGroup = bossGroup;
    }

    public EventLoopGroup getWorkerGroup() {
        return workerGroup;
    }

    /**
     * An explicit EventLoopGroup to use as the worker group, which does the I/O of the channels, for example to share
     * it among several consumers and producers. When not set, each consumer and producer creates its own with
     * workerCount threads.
     */
    public void setWorkerGroup(EventLoopGroup workerGroup) {
        this.workerGroup = workerGroup;
    }

    public ChannelGroup getChannelGroup() {
        return channelGroup;
    }

    /**
     * An explicit Netty ChannelGroup in which a TCP server (consumer) or the producer keeps its open channels, and
     * closes them when it stops. When not set, each creates its own.
     */
    public void setChannelGroup(ChannelGroup channelGroup) {
        this.channelGroup = channelGroup;
    }

    public String getNetworkInterface() {
        return networkInterface;
    }

    /**
     * The name of the network interface (such as eth0) for UDP multicast: a UDP consumer whose host is a multicast
     * address joins the group on it (lo when not set), and the producer sends multicast datagrams through it
     * (IP_MULTICAST_IF).
     */
    public void setNetworkInterface(String networkInterface) {
        this.networkInterface = networkInterface;
    }

    public String getEnabledProtocols() {
        return enabledProtocols;
    }

    /**
     * The SSL/TLS protocols to enable, as a comma-separated list. Not used when sslContextParameters is set.
     */
    public void setEnabledProtocols(String enabledProtocols) {
        this.enabledProtocols = enabledProtocols;
    }

    public boolean isReconnect() {
        return reconnect;
    }

    /**
     * Whether a consumer in clientMode connects again when the connection is closed or cannot be made. If the first
     * connection fails, the consumer then starts without a connection and keeps trying; when false, the consumer fails
     * to start.
     */
    public void setReconnect(boolean reconnect) {
        this.reconnect = reconnect;
    }

    public int getReconnectInterval() {
        return reconnectInterval;
    }

    /**
     * The time in milliseconds that a consumer in clientMode waits before each attempt to connect again.
     */
    public void setReconnectInterval(int reconnectInterval) {
        this.reconnectInterval = reconnectInterval;
    }

    public String getUnixDomainSocketPath() {
        return unixDomainSocketPath;
    }

    /**
     * The path of a Unix domain socket that the TCP server (consumer) or the producer uses instead of a TCP socket.
     * Host and port are still required, but are not used. Requires nativeTransport=true, and is not used with
     * clientMode or UDP.
     */
    public void setUnixDomainSocketPath(String unixDomainSocketPath) {
        this.unixDomainSocketPath = unixDomainSocketPath;
    }

    public int getShutdownTimeout() {
        return shutdownTimeout;
    }

    /**
     * The maximum time in milliseconds that a stopping TCP consumer waits for its channels to close and for each of its
     * thread pools to shut down. It continues after that time without waiting further.
     */
    public void setShutdownTimeout(int shutdownTimeout) {
        this.shutdownTimeout = shutdownTimeout;
    }

    /**
     * Checks if the other {@link NettyServerBootstrapConfiguration} is compatible with this, as a Netty listener bound
     * on port X shares the same common {@link NettyServerBootstrapConfiguration}, which must be identical.
     */
    public boolean compatible(NettyServerBootstrapConfiguration other) {
        boolean isCompatible = true;

        if (!protocol.equals(other.protocol)) {
            isCompatible = false;
        } else if (!host.equals(other.host)) {
            isCompatible = false;
        } else if (port != other.port) {
            isCompatible = false;
        } else if (broadcast != other.broadcast) {
            isCompatible = false;
        } else if (sendBufferSize != other.sendBufferSize) {
            return false;
        } else if (receiveBufferSize != other.receiveBufferSize) {
            isCompatible = false;
        } else if (receiveBufferSizePredictor != other.receiveBufferSizePredictor) {
            isCompatible = false;
        } else if (workerCount != other.workerCount) {
            isCompatible = false;
        } else if (bossCount != other.bossCount) {
            isCompatible = false;
        } else if (keepAlive != other.keepAlive) {
            isCompatible = false;
        } else if (tcpNoDelay != other.tcpNoDelay) {
            isCompatible = false;
        } else if (reuseAddress != other.reuseAddress) {
            isCompatible = false;
        } else if (connectTimeout != other.connectTimeout) {
            isCompatible = false;
        } else if (backlog != other.backlog) {
            isCompatible = false;
        } else if (serverInitializerFactory != other.serverInitializerFactory) {
            isCompatible = false;
        } else if (nettyServerBootstrapFactory != other.nettyServerBootstrapFactory) {
            isCompatible = false;
        } else if (options == null && other.options != null) {
            // validate all the options is identical
            isCompatible = false;
        } else if (options != null && other.options == null) {
            isCompatible = false;
        } else if (options != null && other.options != null && options.size() != other.options.size()) {
            isCompatible = false;
        } else if (options != null && other.options != null && !options.keySet().containsAll(other.options.keySet())) {
            isCompatible = false;
        } else if (options != null && other.options != null && !options.values().containsAll(other.options.values())) {
            isCompatible = false;
        } else if (ssl != other.ssl) {
            isCompatible = false;
        } else if (sslHandler != other.sslHandler) {
            isCompatible = false;
        } else if (sslContextParameters != other.sslContextParameters) {
            isCompatible = false;
        } else if (needClientAuth != other.needClientAuth) {
            isCompatible = false;
        } else if (!Objects.equals(enabledProtocols, other.enabledProtocols)) {
            isCompatible = false;
        } else if (!Objects.equals(keyStoreResource, other.keyStoreResource)) {
            // an option set on only one of the two sides is also a difference
            isCompatible = false;
        } else if (!Objects.equals(trustStoreResource, other.trustStoreResource)) {
            isCompatible = false;
        } else if (!Objects.equals(keyStoreFormat, other.keyStoreFormat)) {
            isCompatible = false;
        } else if (!Objects.equals(securityProvider, other.securityProvider)) {
            isCompatible = false;
        } else if (!Objects.equals(passphrase, other.passphrase)) {
            isCompatible = false;
        } else if (bossGroup != other.bossGroup) {
            isCompatible = false;
        } else if (workerGroup != other.workerGroup) {
            isCompatible = false;
        } else if (!Objects.equals(networkInterface, other.networkInterface)) {
            isCompatible = false;
        } else if (reconnect != other.reconnect) {
            isCompatible = false;
        } else if (reconnectInterval != other.reconnectInterval) {
            isCompatible = false;
        } else if (!Objects.equals(unixDomainSocketPath, other.unixDomainSocketPath)) {
            isCompatible = false;
        }

        return isCompatible;
    }

    public String toStringBootstrapConfiguration() {
        return "NettyServerBootstrapConfiguration{"
               + "protocol='" + protocol + '\''
               + ", host='" + host + '\''
               + ", port=" + port
               + ", broadcast=" + broadcast
               + ", sendBufferSize=" + sendBufferSize
               + ", receiveBufferSize=" + receiveBufferSize
               + ", receiveBufferSizePredictor=" + receiveBufferSizePredictor
               + ", workerCount=" + workerCount
               + ", bossCount=" + bossCount
               + ", keepAlive=" + keepAlive
               + ", tcpNoDelay=" + tcpNoDelay
               + ", reuseAddress=" + reuseAddress
               + ", connectTimeout=" + connectTimeout
               + ", backlog=" + backlog
               + ", serverInitializerFactory=" + serverInitializerFactory
               + ", nettyServerBootstrapFactory=" + nettyServerBootstrapFactory
               + ", options=" + options
               + ", ssl=" + ssl
               + ", sslHandler=" + sslHandler
               + ", sslContextParameters='" + sslContextParameters + '\''
               + ", needClientAuth=" + needClientAuth
               + ", enabledProtocols='" + enabledProtocols + '\''
               + ", keyStoreResource='" + keyStoreResource + '\''
               + ", trustStoreResource='" + trustStoreResource + '\''
               + ", keyStoreFormat='" + keyStoreFormat + '\''
               + ", securityProvider='" + securityProvider + '\''
               + ", passphrase='" + (passphrase != null ? "xxxxxx" : null) + '\''
               + ", bossGroup=" + bossGroup
               + ", workerGroup=" + workerGroup
               + ", networkInterface='" + networkInterface + '\''
               + ", reconnect='" + reconnect + '\''
               + ", reconnectInterval='" + reconnectInterval + '\''
               + ", unixDomainSocketPath='" + unixDomainSocketPath + '\''
               + '}';
    }
}
