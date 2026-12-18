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

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.CorruptedFrameException;
import io.netty.handler.codec.TooLongFrameException;
import org.junit.jupiter.api.Test;

import static org.apache.camel.component.lumberjack.io.LumberjackConstants.TYPE_JSON;
import static org.apache.camel.component.lumberjack.io.LumberjackConstants.VERSION_V2;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies the configurable frame-size and decompressed-size limits of {@link LumberjackFrameDecoder}: a declared
 * length above the limit (or below zero), and a compressed frame that inflates beyond the limit, are rejected by
 * throwing (which closes the connection), while a frame within the limits still decodes.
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
