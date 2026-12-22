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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.zip.Deflater;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.CorruptedFrameException;
import io.netty.handler.codec.TooLongFrameException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.apache.camel.component.lumberjack.io.LumberjackConstants.TYPE_COMPRESS;
import static org.apache.camel.component.lumberjack.io.LumberjackConstants.TYPE_DATA;
import static org.apache.camel.component.lumberjack.io.LumberjackConstants.TYPE_JSON;
import static org.apache.camel.component.lumberjack.io.LumberjackConstants.TYPE_WINDOW;
import static org.apache.camel.component.lumberjack.io.LumberjackConstants.VERSION_V2;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies the configurable frame-size and decompressed-size limits of {@link LumberjackFrameDecoder}: a declared
 * length above the limit (or below zero), and a compressed frame that inflates beyond the limit, are rejected by
 * throwing (which closes the connection), while a frame within the limits still decodes. Also verifies that malformed
 * compressed payloads (a nested compressed frame, or a payload that ends with an incomplete frame) are rejected.
 */
public class LumberjackFrameLimitsTest {

    // window10.bin is a window frame (size 10) followed by a compressed frame; its compressed payload is 1183 bytes
    // on the wire and inflates to 9967 bytes.
    private static final String SAMPLE = "window10.bin";
    private static final int SAMPLE_INFLATED_SIZE = 9967;

    @Test
    public void compressedFrameWithinLimitsIsDecoded() throws Exception {
        EmbeddedChannel channel = new EmbeddedChannel(new LumberjackFrameDecoder(1_000_000, 1_000_000));

        channel.writeInbound(readResource(SAMPLE));
        channel.checkException();

        LumberjackWindow window = channel.readInbound();
        assertNotNull(window, "the window within the limits should be decoded");
        assertEquals(10, window.getSize());

        channel.finishAndReleaseAll();
    }

    @Test
    public void compressedFrameExceedingMaxDecompressedSizeIsRejected() {
        long limit = SAMPLE_INFLATED_SIZE / 2;
        EmbeddedChannel channel = new EmbeddedChannel(new LumberjackFrameDecoder(0, limit));

        assertThrows(TooLongFrameException.class, () -> feed(channel, readResource(SAMPLE)));
    }

    @Test
    public void frameLengthExceedingMaxFrameSizeIsRejected() {
        EmbeddedChannel channel = new EmbeddedChannel(new LumberjackFrameDecoder(1024, 0));

        assertThrows(TooLongFrameException.class, () -> feed(channel, jsonFrameHeader(1, 1_000_000)));
    }

    @Test
    public void negativeFrameLengthIsRejected() {
        EmbeddedChannel channel = new EmbeddedChannel(new LumberjackFrameDecoder(0, 0));

        assertThrows(CorruptedFrameException.class, () -> feed(channel, jsonFrameHeader(1, -1)));
    }

    @Test
    public void compressedPayloadLengthExceedingMaxFrameSizeIsRejected() {
        EmbeddedChannel channel = new EmbeddedChannel(new LumberjackFrameDecoder(1024, 0));

        ByteBuf frame = Unpooled.buffer();
        frame.writeByte(VERSION_V2);
        frame.writeByte(TYPE_COMPRESS);
        frame.writeInt(1_000_000);

        assertThrows(TooLongFrameException.class, () -> feed(channel, frame));
    }

    @Test
    public void nonPositiveCompressedPayloadLengthIsRejected() {
        EmbeddedChannel channel = new EmbeddedChannel(new LumberjackFrameDecoder(0, 0));

        ByteBuf frame = Unpooled.buffer();
        frame.writeByte(VERSION_V2);
        frame.writeByte(TYPE_COMPRESS);
        frame.writeInt(0);

        assertThrows(CorruptedFrameException.class, () -> feed(channel, frame));
    }

    @Test
    public void windowSizeExceedingMaxFrameSizeIsRejected() {
        EmbeddedChannel channel = new EmbeddedChannel(new LumberjackFrameDecoder(1024, 0));

        assertThrows(TooLongFrameException.class, () -> feed(channel, windowFrame(1_000_000)));
    }

    @Test
    public void entriesCountExceedingMaxFrameSizeIsRejected() {
        EmbeddedChannel channel = new EmbeddedChannel(new LumberjackFrameDecoder(1024, 0));

        ByteBuf frames = windowFrame(1);
        frames.writeByte(VERSION_V2);
        frames.writeByte(TYPE_DATA);
        frames.writeInt(1);
        frames.writeInt(1_000_000);

        assertThrows(TooLongFrameException.class, () -> feed(channel, frames));
    }

    @Test
    public void compressedWindowOfOwnFramesIsDecoded() {
        EmbeddedChannel channel = new EmbeddedChannel(new LumberjackFrameDecoder(1024, 1024));

        channel.writeInbound(compressedFrame(windowWithOneJsonMessage()));
        channel.checkException();

        LumberjackWindow window = channel.readInbound();
        assertNotNull(window, "the compressed window should be decoded");
        assertEquals(1, window.getSize());

        channel.finishAndReleaseAll();
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    public void compressedPayloadEndingWithIncompleteFrameIsRejected() {
        EmbeddedChannel channel = new EmbeddedChannel(new LumberjackFrameDecoder(1024, 1024));

        // one trailing byte is the start of a frame that the payload can never complete
        ByteBuf payload = windowWithOneJsonMessage();
        payload.writeByte(VERSION_V2);

        assertThrows(CorruptedFrameException.class, () -> feed(channel, compressedFrame(payload)));
    }

    @Test
    public void compressedFrameNestedInCompressedPayloadIsRejected() {
        EmbeddedChannel channel = new EmbeddedChannel(new LumberjackFrameDecoder(1024, 1024));

        ByteBuf nested = compressedFrame(compressedFrame(windowWithOneJsonMessage()));

        assertThrows(CorruptedFrameException.class, () -> feed(channel, nested));
    }

    /**
     * Feeds a frame to the channel and drains the pipeline. A decoder that rejects a frame does so by throwing; an
     * {@link EmbeddedChannel} with a decoder-only pipeline surfaces that either while the bytes are written or when the
     * input is closed, so both points are covered here.
     */
    private static void feed(EmbeddedChannel channel, ByteBuf frame) {
        channel.writeInbound(frame);
        channel.checkException();
        channel.finishAndReleaseAll();
    }

    /**
     * Builds the header bytes of a JSON (J) frame up to and including the declared string length, without any string
     * payload. This is enough to exercise the length validation, which happens before the payload bytes are buffered.
     */
    private static ByteBuf jsonFrameHeader(int sequence, int declaredStringLength) {
        ByteBuf buf = Unpooled.buffer();
        buf.writeByte(VERSION_V2);
        buf.writeByte(TYPE_JSON);
        buf.writeInt(sequence);
        buf.writeInt(declaredStringLength);
        return buf;
    }

    private static ByteBuf windowFrame(int windowSize) {
        ByteBuf buf = Unpooled.buffer();
        buf.writeByte(VERSION_V2);
        buf.writeByte(TYPE_WINDOW);
        buf.writeInt(windowSize);
        return buf;
    }

    /**
     * Builds a window (W) frame of size 1 followed by its one JSON (J) frame.
     */
    private static ByteBuf windowWithOneJsonMessage() {
        byte[] json = "{\"message\":\"hello\"}".getBytes(StandardCharsets.UTF_8);
        ByteBuf buf = windowFrame(1);
        buf.writeByte(VERSION_V2);
        buf.writeByte(TYPE_JSON);
        buf.writeInt(1);
        buf.writeInt(json.length);
        buf.writeBytes(json);
        return buf;
    }

    /**
     * Builds a compressed (C) frame whose payload is the deflated content of the given buffer.
     */
    private static ByteBuf compressedFrame(ByteBuf payload) {
        byte[] input = new byte[payload.readableBytes()];
        payload.readBytes(input);
        payload.release();

        Deflater deflater = new Deflater();
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try {
            deflater.setInput(input);
            deflater.finish();
            byte[] chunk = new byte[1024];
            while (!deflater.finished()) {
                int count = deflater.deflate(chunk);
                compressed.write(chunk, 0, count);
            }
        } finally {
            deflater.end();
        }

        ByteBuf buf = Unpooled.buffer();
        buf.writeByte(VERSION_V2);
        buf.writeByte(TYPE_COMPRESS);
        buf.writeInt(compressed.size());
        buf.writeBytes(compressed.toByteArray());
        return buf;
    }

    private static ByteBuf readResource(String name) throws IOException {
        try (InputStream stream = LumberjackFrameLimitsTest.class.getResourceAsStream(name)) {
            assertNotNull(stream, "test resource not found: " + name);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            int b;
            while ((b = stream.read()) != -1) {
                output.write(b);
            }
            return Unpooled.wrappedBuffer(output.toByteArray());
        }
    }
}
