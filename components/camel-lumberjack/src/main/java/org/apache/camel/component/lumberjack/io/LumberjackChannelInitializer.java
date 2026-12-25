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

import java.util.function.Supplier;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelPipeline;
import io.netty.handler.ssl.SslHandler;
import io.netty.util.concurrent.EventExecutorGroup;
import org.apache.camel.spi.ExceptionHandler;

final class LumberjackChannelInitializer extends ChannelInitializer<Channel> {
    private final SSLContext sslContext;
    private final EventExecutorGroup messageExecutorService;
    private final LumberjackMessageProcessor messageProcessor;
    private final int maxFrameSize;
    private final long maxDecompressedSize;
    private final Supplier<ExceptionHandler> exceptionHandler;

    LumberjackChannelInitializer(SSLContext sslContext, EventExecutorGroup messageExecutorService,
                                 LumberjackMessageProcessor messageProcessor, int maxFrameSize, long maxDecompressedSize,
                                 Supplier<ExceptionHandler> exceptionHandler) {
        this.sslContext = sslContext;
        this.messageExecutorService = messageExecutorService;
        this.messageProcessor = messageProcessor;
        this.maxFrameSize = maxFrameSize;
        this.maxDecompressedSize = maxDecompressedSize;
        this.exceptionHandler = exceptionHandler;
    }

    @Override
    protected void initChannel(Channel ch) throws Exception {
        ChannelPipeline pipeline = ch.pipeline();

        // Add SSL support if configured
        if (sslContext != null) {
            SSLEngine sslEngine = sslContext.createSSLEngine();
            sslEngine.setUseClientMode(false);
            pipeline.addLast(new SslHandler(sslEngine));
        }

        // add ack encoder
        pipeline.addLast(new LumberjackAckEncoder());

        // Add the lumberjack frame decoder and bridge to Camel
        addToPipeline(pipeline, new LumberjackFrameDecoder(maxFrameSize, maxDecompressedSize),
                new LumberjackMessageHandler(messageProcessor, exceptionHandler));
    }

    // addLast(EventExecutorGroup, ...) is deprecated in Netty 4.2 (Netty points to addLast(String, ChannelHandler)), but
    // it is still the only way to run this handler on a dedicated executor and keep the I/O thread free
    @SuppressWarnings("deprecation")
    private void addToPipeline(ChannelPipeline pipeline, ChannelHandler... handlers) {
        pipeline.addLast(messageExecutorService, handlers);
    }
}
