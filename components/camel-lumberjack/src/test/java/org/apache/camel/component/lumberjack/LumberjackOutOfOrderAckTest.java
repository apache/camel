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

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import io.netty.bootstrap.Bootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.MultiThreadIoEventLoopGroup;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.nio.NioIoHandler;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.codec.FixedLengthFrameDecoder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.parallel.Isolated;

import static org.assertj.core.api.Assertions.assertThat;

@DisabledOnOs(value = { OS.LINUX },
              architectures = { "s390x" },
              disabledReason = "This test does not run reliably on multiple platforms (see CAMEL-21438)")
@Isolated
class LumberjackOutOfOrderAckTest extends CamelTestSupport {

    private static final String ROUTE_ID = "lumberjack-" + LumberjackOutOfOrderAckTest.class.getSimpleName();
    private static final String MOCK_OUTPUT = "mock:output-" + LumberjackOutOfOrderAckTest.class.getSimpleName();

    private final CountDownLatch firstMessageProcessing = new CountDownLatch(1);
    private final CountDownLatch holdFirstMessage = new CountDownLatch(1);
    private final AtomicBoolean first = new AtomicBoolean(true);

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("lumberjack:0.0.0.0:0").routeId(ROUTE_ID)
                        .threads(5)
                        .process(exchange -> {
                            if (first.compareAndSet(true, false)) {
                                firstMessageProcessing.countDown();
                                // longer than all the waits of the test together
                                if (!holdFirstMessage.await(90, TimeUnit.SECONDS)) {
                                    throw new AssertionError("Timed out waiting for holdFirstMessage to be released");
                                }
                            }
                        })
                        .to(MOCK_OUTPUT);
            }
        };
    }

    private int getActualPort() {
        return ((LumberjackConsumer) context.getRoute(ROUTE_ID).getConsumer()).getLocalPort();
    }

    @Test
    void shouldAcknowledgeWindowsInOrderAfterAllTheirMessages() throws Exception {
        MockEndpoint mock = getMockEndpoint(MOCK_OUTPUT);
        mock.expectedMessageCount(24);

        MultiThreadIoEventLoopGroup eventLoopGroup = new MultiThreadIoEventLoopGroup(1, NioIoHandler.newFactory());
        try {
            List<Integer> responses = new CopyOnWriteArrayList<>();
            ChannelInitializer<Channel> initializer = new ChannelInitializer<>() {
                @Override
                protected void initChannel(Channel ch) {
                    // an acknowledgment has 6 bytes, and one read can contain several of them or only a part
                    ch.pipeline().addLast(new FixedLengthFrameDecoder(6));
                    ch.pipeline().addLast(new SimpleChannelInboundHandler<ByteBuf>() {
                        @Override
                        protected void channelRead0(ChannelHandlerContext ctx, ByteBuf msg) {
                            assertThat(msg.readUnsignedByte()).isEqualTo((short) '2');
                            assertThat(msg.readUnsignedByte()).isEqualTo((short) 'A');
                            responses.add(msg.readInt());
                        }
                    });
                }
            };

            Channel channel = new Bootstrap()
                    .group(eventLoopGroup)
                    .channel(NioSocketChannel.class)
                    .handler(initializer)
                    .connect("127.0.0.1", getActualPort()).sync().channel();

            try {
                // Send a window of 15 messages, and wait until its first message has arrived and is blocked
                channel.writeAndFlush(LumberjackUtil.readSample("io/window15.bin"));
                boolean firstStarted = firstMessageProcessing.await(20, TimeUnit.SECONDS);
                assertThat(firstStarted).as("First message should start processing").isTrue();

                // Send a window of 10 messages, before the first one is acknowledged
                channel.writeAndFlush(LumberjackUtil.readSample("io/window10.bin"));

                // Wait until the other 24 messages complete: the rest of the first window, and all of the second one
                MockEndpoint.assertIsSatisfied(20, TimeUnit.SECONDS, mock);

                // The first message is still in flight. LumberjackAckOrderTest verifies this without depending on timing
                assertThat(responses).as("No ACK should be sent before all messages of the first window complete").isEmpty();

                // Unblock the first message: now both windows are acknowledged, the first one first
                holdFirstMessage.countDown();
                Awaitility.await().atMost(20, TimeUnit.SECONDS)
                        .untilAsserted(() -> assertThat(responses).containsExactly(15, 10));
            } finally {
                holdFirstMessage.countDown();
                channel.close().sync();
            }
        } finally {
            eventLoopGroup.shutdownGracefully().syncUninterruptibly();
        }
    }
}
