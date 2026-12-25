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
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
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

    // The windows of this connection that are not acknowledged yet, in the order they were received
    private final Queue<PendingWindow> pendingWindows = new ArrayDeque<>();
    private final Lock lock = new ReentrantLock();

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
        // A window with no messages is acknowledged with 0, so the client does not wait for it.
        int received = window.getMessageCount();
        int ackSequence = window.isComplete() ? window.getSize() : window.getLastSequenceNumber();
        PendingWindow pending
                = new PendingWindow(new LumberjackAck(window.getVersion(), ackSequence), new AtomicInteger(received));
        lock.lock();
        try {
            pendingWindows.add(pending);
        } finally {
            lock.unlock();
        }
        if (received == 0) {
            acknowledgeCompletedWindows(ctx);
            return;
        }
        for (LumberjackMessage msg : window) {
            if (process) {
                messageProcessor.onMessageReceived(msg.getPayload(), success -> {
                    if (success) {
                        if (pending.remaining().decrementAndGet() == 0) {
                            acknowledgeCompletedWindows(ctx);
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

    /**
     * Acknowledges the windows that are done, up to the first one that is not. The client can send a window before the
     * previous one is acknowledged, and matches the acknowledgments to its windows by their order only. So a window
     * that is done before an earlier one has to wait for it.
     */
    private void acknowledgeCompletedWindows(ChannelHandlerContext ctx) {
        // The messages can complete on different threads: write while holding the lock, to keep the order. This handler
        // and the route never run on the I/O thread of the channel, so Netty queues the writes in the order of the calls.
        lock.lock();
        try {
            while (!pendingWindows.isEmpty() && pendingWindows.peek().remaining().get() == 0) {
                ctx.writeAndFlush(pendingWindows.poll().ack());
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * A window that is not acknowledged yet.
     *
     * @param ack       the acknowledgment to send
     * @param remaining the number of messages that are not processed successfully yet
     */
    private record PendingWindow(LumberjackAck ack, AtomicInteger remaining) {
    }

}
