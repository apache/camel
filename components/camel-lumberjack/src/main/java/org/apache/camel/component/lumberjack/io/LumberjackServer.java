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
package org.apache.camel.component.lumberjack.io;

import java.net.InetSocketAddress;
import java.util.concurrent.ThreadFactory;
import java.util.function.Supplier;

import javax.net.ssl.SSLContext;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.MultiThreadIoEventLoopGroup;
import io.netty.channel.nio.NioIoHandler;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.util.concurrent.DefaultEventExecutorGroup;
import io.netty.util.concurrent.EventExecutorGroup;
import org.apache.camel.spi.ExceptionHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * This class defines the Lumberjack server that will receive Lumberjack messages
 */
public final class LumberjackServer {
    private static final Logger LOG = LoggerFactory.getLogger(LumberjackServer.class);
    /**
     * The default number of Netty I/O worker threads.
     */
    public static final int DEFAULT_WORKER_COUNT = 16;
    /**
     * The default number of threads that route the messages.
     */
    public static final int DEFAULT_MAXIMUM_POOL_SIZE = 16;
    /**
     * The default maximum number of incoming connections that wait to be accepted (SO_BACKLOG).
     */
    public static final int DEFAULT_BACKLOG = 100;

    private final String host;
    private final int port;
    private final SSLContext sslContext;
    private final ThreadFactory threadFactory;
    private final LumberjackMessageProcessor messageProcessor;
    private final int maxFrameSize;
    private final long maxDecompressedSize;
    private final Supplier<ExceptionHandler> exceptionHandler;
    private int workerCount = DEFAULT_WORKER_COUNT;
    private int maximumPoolSize = DEFAULT_MAXIMUM_POOL_SIZE;
    private int backlog = DEFAULT_BACKLOG;

    private EventExecutorGroup executorService;
    private EventLoopGroup bossGroup;
    private EventLoopGroup workerGroup;
    private Channel channel;

    public LumberjackServer(String host, int port, SSLContext sslContext, ThreadFactory threadFactory,
                            LumberjackMessageProcessor messageProcessor, int maxFrameSize, long maxDecompressedSize) {
        this(host, port, sslContext, threadFactory, messageProcessor, maxFrameSize, maxDecompressedSize, null);
    }

    /**
     * Creates the server.
     *
     * @param exceptionHandler gives the handler of the errors that close a connection, such as a malformed frame (the
     *                         exception handler of the consumer); when {@code null} or when it gives {@code null}, the
     *                         error is logged at WARN level
     */
    public LumberjackServer(String host, int port, SSLContext sslContext, ThreadFactory threadFactory,
                            LumberjackMessageProcessor messageProcessor, int maxFrameSize, long maxDecompressedSize,
                            Supplier<ExceptionHandler> exceptionHandler) {
        this.host = host;
        this.port = port;
        this.sslContext = sslContext;
        this.threadFactory = threadFactory;
        this.messageProcessor = messageProcessor;
        this.maxFrameSize = maxFrameSize;
        this.maxDecompressedSize = maxDecompressedSize;
        this.exceptionHandler = exceptionHandler;
    }

    /**
     * Starts the server.
     *
     * @throws InterruptedException when interrupting while connecting the socket
     */
    public void start() throws InterruptedException {
        LOG.info("Starting the LUMBERJACK server (host={}, port={}).", host, port);

        // Create the group that will listen for incoming connections
        bossGroup = new MultiThreadIoEventLoopGroup(1, NioIoHandler.newFactory());
        // Create the group that will process the connections
        workerGroup = new MultiThreadIoEventLoopGroup(workerCount, NioIoHandler.newFactory());
        // Create the executor service that will process the payloads without blocking netty threads
        executorService = new DefaultEventExecutorGroup(maximumPoolSize, threadFactory);

        // Create the channel initializer
        ChannelHandler initializer
                = new LumberjackChannelInitializer(
                        sslContext, executorService, messageProcessor, maxFrameSize, maxDecompressedSize, exceptionHandler);

        // Bootstrap the netty server
        ServerBootstrap serverBootstrap = new ServerBootstrap()
                .group(bossGroup, workerGroup)
                .channel(NioServerSocketChannel.class)
                .option(ChannelOption.SO_BACKLOG, backlog)
                .childHandler(initializer);

        // Connect the socket
        channel = serverBootstrap.bind(host, port).sync().channel();

        LOG.info("LUMBERJACK server is started (host={}, port={}).", host, port);
    }

    public int getWorkerCount() {
        return workerCount;
    }

    /**
     * Sets the number of Netty I/O worker threads, which read and decode the frames of the connections. Must be at
     * least 1. Takes effect at the next start.
     */
    public void setWorkerCount(int workerCount) {
        if (workerCount < 1) {
            throw new IllegalArgumentException("The workerCount must be at least 1, but is " + workerCount);
        }
        this.workerCount = workerCount;
    }

    public int getMaximumPoolSize() {
        return maximumPoolSize;
    }

    /**
     * Sets the number of threads that route the messages to the Camel route, so the Netty I/O threads do not block
     * while a message is routed. Must be at least 1. Takes effect at the next start.
     */
    public void setMaximumPoolSize(int maximumPoolSize) {
        if (maximumPoolSize < 1) {
            throw new IllegalArgumentException("The maximumPoolSize must be at least 1, but is " + maximumPoolSize);
        }
        this.maximumPoolSize = maximumPoolSize;
    }

    public int getBacklog() {
        return backlog;
    }

    /**
     * Sets the maximum number of incoming connections that wait to be accepted (SO_BACKLOG). Must be at least 1. Takes
     * effect at the next start.
     */
    public void setBacklog(int backlog) {
        if (backlog < 1) {
            throw new IllegalArgumentException("The backlog must be at least 1, but is " + backlog);
        }
        this.backlog = backlog;
    }

    EventLoopGroup getWorkerGroup() {
        return workerGroup;
    }

    EventExecutorGroup getExecutorService() {
        return executorService;
    }

    Channel getChannel() {
        return channel;
    }

    public int getLocalPort() {
        return channel != null ? ((InetSocketAddress) channel.localAddress()).getPort() : -1;
    }

    /**
     * Stops the server.
     *
     * @throws InterruptedException when interrupting while stopping the socket
     */
    public void stop() throws InterruptedException {
        LOG.info("Stopping the LUMBERJACK server (host={}, port={}).", host, port);

        try {
            // Wait for the channel to be indeed closed before shutting the groups & service
            channel.close().sync();
        } finally {
            // Await graceful shutdown of all thread groups so the port is fully released
            // before the next test (or consumer restart) binds a new server
            bossGroup.shutdownGracefully().syncUninterruptibly();
            workerGroup.shutdownGracefully().syncUninterruptibly();
            executorService.shutdownGracefully().syncUninterruptibly();
        }

        LOG.info("LUMBERJACK server is stopped (host={}, port={}).", host, port);
    }
}
