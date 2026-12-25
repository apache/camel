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

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import org.apache.camel.spi.ExceptionHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * This handler connects the Netty pipeline to the Camel endpoint.
 */
final class LumberjackMessageHandler extends SimpleChannelInboundHandler<LumberjackWindow> {
    private static final Logger LOG = LoggerFactory.getLogger(LumberjackMessageHandler.class);

    private final LumberjackMessageProcessor messageProcessor;
    private final Supplier<ExceptionHandler> exceptionHandler;

    private volatile boolean process = true;

    LumberjackMessageHandler(LumberjackMessageProcessor messageProcessor, Supplier<ExceptionHandler> exceptionHandler) {
        this.messageProcessor = messageProcessor;
        this.exceptionHandler = exceptionHandler;
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        if (cause instanceof IOException) {
            LOG.debug("IO exception (client connection closed ?)", cause);
        } else {
            ExceptionHandler handler = exceptionHandler != null ? exceptionHandler.get() : null;
            if (handler != null) {
                handler.handleException("Closing the Lumberjack connection after an error while reading", cause);
            } else {
                LOG.warn("Caught an exception while reading, closing channel.", cause);
            }
        }
        ctx.close();
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, LumberjackWindow window) throws Exception {
        // A window that is complete is acknowledged with its size, as before. A window that the decoder emits before it
        // is complete (the client sent a new window frame) has fewer messages than declared: count down from the number
        // of messages received, and acknowledge the sequence number of the last message received.
        int received = window.getMessageCount();
        if (received == 0) {
            // nothing to process, acknowledge the empty window right away so the client does not wait for it
            ctx.writeAndFlush(new LumberjackAck(window.getVersion(), 0));
            return;
        }
        int ackSequence = window.isComplete() ? window.getSize() : window.getLastSequenceNumber();
        AtomicInteger remaining = new AtomicInteger(received);
        for (LumberjackMessage msg : window) {
            if (process) {
                messageProcessor.onMessageReceived(msg.getPayload(), success -> {
                    if (success) {
                        if (remaining.decrementAndGet() == 0) {
                            ctx.writeAndFlush(new LumberjackAck(window.getVersion(), ackSequence));
                        }
                    } else {
                        ctx.close();
                        // Mark that we shouldn't process the next messages that are already decoded and are waiting in netty queues
                        process = false;
                    }
                });
            }
        }
    }

}
