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

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.CorruptedFrameException;
import org.junit.jupiter.api.Test;

import static org.apache.camel.component.lumberjack.io.LumberjackConstants.TYPE_ACKNOWLEDGE;
import static org.apache.camel.component.lumberjack.io.LumberjackConstants.TYPE_DATA;
import static org.apache.camel.component.lumberjack.io.LumberjackConstants.TYPE_JSON;
import static org.apache.camel.component.lumberjack.io.LumberjackConstants.TYPE_WINDOW;
import static org.apache.camel.component.lumberjack.io.LumberjackConstants.VERSION_V2;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the handling of windows that are not complete, and of message frames that come before any window frame.
 */
public class LumberjackWindowProtocolTest {

    @Test
    public void jsonFrameBeforeWindowFrameIsRejected() {
        EmbeddedChannel channel = new EmbeddedChannel(new LumberjackFrameDecoder(0, 0));

        CorruptedFrameException e
                = assertThrows(CorruptedFrameException.class, () -> feed(channel, jsonFrame(Unpooled.buffer(), 1)));
        assertTrue(e.getMessage().contains("type J received before a window (W) frame"), e.getMessage());
    }

    @Test
    public void dataFrameBeforeWindowFrameIsRejected() {
        EmbeddedChannel channel = new EmbeddedChannel(new LumberjackFrameDecoder(0, 0));

        ByteBuf frame = Unpooled.buffer();
        frame.writeByte(VERSION_V2);
        frame.writeByte(TYPE_DATA);
        frame.writeInt(1);
        frame.writeInt(0);

        CorruptedFrameException e = assertThrows(CorruptedFrameException.class, () -> feed(channel, frame));
        assertTrue(e.getMessage().contains("type D received before a window (W) frame"), e.getMessage());
    }

    @Test
    public void incompleteWindowIsEmittedWhenNewWindowStarts() {
        EmbeddedChannel channel = new EmbeddedChannel(new LumberjackFrameDecoder(0, 0));

        ByteBuf frames = windowFrame(Unpooled.buffer(), 3);
        jsonFrame(frames, 1);
        jsonFrame(frames, 2);
        windowFrame(frames, 1);
        channel.writeInbound(frames);
        channel.checkException();

        LumberjackWindow window = channel.readInbound();
        assertNotNull(window, "the incomplete window should be emitted");
        assertEquals(3, window.getSize());
        assertEquals(2, window.getMessageCount());
        assertEquals(2, window.getLastSequenceNumber());
        assertNull(channel.readInbound());

        channel.finishAndReleaseAll();
    }

    @Test
    public void incompleteWindowIsAcknowledgedWithLastSequenceNumber() {
        List<Object> messages = new ArrayList<>();
        EmbeddedChannel channel = new EmbeddedChannel(new LumberjackChannelInitializer(null, null, (payload, callback) -> {
            messages.add(payload);
            callback.onComplete(true);
        }, 0, 0, null));

        // a window of 3 with only 2 messages, then a complete window of 1
        ByteBuf frames = windowFrame(Unpooled.buffer(), 3);
        jsonFrame(frames, 5);
        jsonFrame(frames, 6);
        windowFrame(frames, 1);
        jsonFrame(frames, 1);
        channel.writeInbound(frames);
        channel.runPendingTasks();
        channel.checkException();

        assertEquals(3, messages.size());
        assertEquals(2, channel.outboundMessages().size());
        checkAck((ByteBuf) channel.outboundMessages().poll(), 6);
        checkAck((ByteBuf) channel.outboundMessages().poll(), 1);

        channel.finishAndReleaseAll();
    }

    @Test
    public void emptyWindowIsAcknowledgedWithZero() {
        List<Object> messages = new ArrayList<>();
        EmbeddedChannel channel = new EmbeddedChannel(new LumberjackChannelInitializer(null, null, (payload, callback) -> {
            messages.add(payload);
            callback.onComplete(true);
        }, 0, 0, null));

        // a window with no message, then a new window frame
        ByteBuf frames = windowFrame(Unpooled.buffer(), 2);
        windowFrame(frames, 1);
        channel.writeInbound(frames);
        channel.runPendingTasks();
        channel.checkException();

        assertEquals(0, messages.size());
        assertEquals(1, channel.outboundMessages().size());
        checkAck((ByteBuf) channel.outboundMessages().poll(), 0);

        channel.finishAndReleaseAll();
    }

    private static void feed(EmbeddedChannel channel, ByteBuf frame) {
        channel.writeInbound(frame);
        channel.checkException();
        channel.finishAndReleaseAll();
    }

    private static ByteBuf windowFrame(ByteBuf buf, int windowSize) {
        buf.writeByte(VERSION_V2);
        buf.writeByte(TYPE_WINDOW);
        buf.writeInt(windowSize);
        return buf;
    }

    private static ByteBuf jsonFrame(ByteBuf buf, int sequence) {
        byte[] json = ("{\"sequence\":" + sequence + "}").getBytes(StandardCharsets.UTF_8);
        buf.writeByte(VERSION_V2);
        buf.writeByte(TYPE_JSON);
        buf.writeInt(sequence);
        buf.writeInt(json.length);
        buf.writeBytes(json);
        return buf;
    }

    private static void checkAck(ByteBuf buf, int sequence) {
        assertEquals((short) VERSION_V2, buf.readUnsignedByte(), "version");
        assertEquals((short) TYPE_ACKNOWLEDGE, buf.readUnsignedByte(), "frame");
        assertEquals(sequence, buf.readInt(), "sequence");
        assertEquals(0, buf.readableBytes(), "remaining");
        buf.release();
    }
}
