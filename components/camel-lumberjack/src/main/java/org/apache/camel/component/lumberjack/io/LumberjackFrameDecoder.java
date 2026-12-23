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

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.Inflater;
import java.util.zip.InflaterOutputStream;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufOutputStream;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.ByteToMessageDecoder;
import io.netty.handler.codec.CorruptedFrameException;
import io.netty.handler.codec.TooLongFrameException;
import org.apache.camel.RuntimeCamelException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import static org.apache.camel.component.lumberjack.io.LumberjackConstants.FRAME_COMPRESS_HEADER_LENGTH;
import static org.apache.camel.component.lumberjack.io.LumberjackConstants.FRAME_DATA_HEADER_LENGTH;
import static org.apache.camel.component.lumberjack.io.LumberjackConstants.FRAME_HEADER_LENGTH;
import static org.apache.camel.component.lumberjack.io.LumberjackConstants.FRAME_JSON_HEADER_LENGTH;
import static org.apache.camel.component.lumberjack.io.LumberjackConstants.FRAME_WINDOW_HEADER_LENGTH;
import static org.apache.camel.component.lumberjack.io.LumberjackConstants.INT_LENGTH;
import static org.apache.camel.component.lumberjack.io.LumberjackConstants.TYPE_COMPRESS;
import static org.apache.camel.component.lumberjack.io.LumberjackConstants.TYPE_DATA;
import static org.apache.camel.component.lumberjack.io.LumberjackConstants.TYPE_JSON;
import static org.apache.camel.component.lumberjack.io.LumberjackConstants.TYPE_WINDOW;
import static org.apache.camel.component.lumberjack.io.LumberjackConstants.VERSION_V1;
import static org.apache.camel.component.lumberjack.io.LumberjackConstants.VERSION_V2;

/**
 * Decode lumberjack protocol frames. Support protocol V1 and V2 and frame types D, J, W and C.<br/>
 * <p>
 * For more info, see:
 * <ul>
 * <li><a href="https://github.com/elastic/beats">https://github.com/elastic/beats</a></li>
 * <li><a href=
 * "https://github.com/logstash-plugins/logstash-input-beats/blob/master/PROTOCOL.md">https://github.com/logstash-plugins/logstash-input-beats/blob/master/PROTOCOL.md</a></li>
 * <li><a href=
 * "https://github.com/elastic/logstash-forwarder/blob/master/PROTOCOL.md">https://github.com/elastic/logstash-forwarder/blob/master/PROTOCOL.md</a></li>
 * <li><a href="https://github.com/elastic/libbeat/issues/279">https://github.com/elastic/libbeat/issues/279</a></li>
 * </ul>
 */
final class LumberjackFrameDecoder extends ByteToMessageDecoder {
    private static final Logger LOG = LoggerFactory.getLogger(LumberjackFrameDecoder.class);

    private final ObjectMapper jackson = JsonMapper.builderWithJackson2Defaults().build();

    /** Upper bound (in bytes) on any client-declared frame or string length; {@code <= 0} disables the check. */
    private final int maxFrameSize;
    /** Upper bound (in bytes) on the inflated output of a compressed (C) frame; {@code <= 0} disables the check. */
    private final long maxDecompressedSize;

    private LumberjackWindow window;
    /** Whether the frames of an inflated compressed (C) payload are being decoded, to reject a nested C frame. */
    private boolean decodingCompressedPayload;

    LumberjackFrameDecoder(int maxFrameSize, long maxDecompressedSize) {
        this.maxFrameSize = maxFrameSize;
        this.maxDecompressedSize = maxDecompressedSize;
    }

    @Override
    protected void decode(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) throws Exception {
        // mark the reader index to be able to start decoding from the same position if there is not enough data to finish the frame decoding
        in.markReaderIndex();

        boolean frameDecoded = false;

        try {
            if (!in.isReadable(FRAME_HEADER_LENGTH)) {
                return;
            }

            byte frameVersion = in.readByte();

            // make sure we get the right version
            verifyVersion(frameVersion);

            int frameType = in.readUnsignedByte();
            LOG.debug("Received a lumberjack frame of type {}", (char) frameType);

            switch (frameType) {
                case TYPE_JSON:
                    frameDecoded = handleJsonFrame(in, out);
                    break;
                case TYPE_DATA:
                    frameDecoded = handleDataFrame(in, out);
                    break;
                case TYPE_WINDOW:
                    frameDecoded = handleWindowFrame(in, frameVersion, out);
                    break;
                case TYPE_COMPRESS:
                    frameDecoded = handleCompressedFrame(ctx, in, out);
                    break;
                default:
                    throw new RuntimeCamelException("Unsupported frame type=" + frameType);
            }
        } catch (Exception e) {
            // the connection is closed after this error: drop the buffered bytes, so they are not decoded again (and
            // the error reported again) when the decoder decodes what is left as the channel becomes inactive
            in.skipBytes(in.readableBytes());
            frameDecoded = true;
            throw e;
        } finally {
            if (!frameDecoded) {
                LOG.debug("Not enough data to decode a complete frame, retry when more data is available. Reader index was {}",
                        in.readerIndex());
                in.resetReaderIndex();
            }
        }
    }

    private boolean handleJsonFrame(ByteBuf in, List<Object> out) throws IOException {
        if (!in.isReadable(FRAME_JSON_HEADER_LENGTH)) {
            return false;
        }

        int sequenceNumber = in.readInt();

        // read message string and then decode it as JSON
        String jsonStr = readLengthPrefixedString(in);
        if (jsonStr == null) {
            return false;
        }

        Object jsonMessage = jackson.readValue(jsonStr, Object.class);

        checkWindowStarted(TYPE_JSON);
        window.addMessage(new LumberjackMessage(sequenceNumber, jsonMessage));
        sendWindowIfComplete(out);
        return true;
    }

    private boolean handleDataFrame(ByteBuf in, List<Object> out) {
        if (!in.isReadable(FRAME_DATA_HEADER_LENGTH)) {
            return false;
        }

        int sequenceNumber = in.readInt();
        int entriesCount = in.readInt();
        checkDeclaredLength(entriesCount);

        Map<String, String> dataMessage = new LinkedHashMap<>();

        while (entriesCount-- > 0) {
            String key = readLengthPrefixedString(in);
            if (key == null) {
                return false;
            }

            String value = readLengthPrefixedString(in);
            if (value == null) {
                return false;
            }

            dataMessage.put(key, value);
        }

        checkWindowStarted(TYPE_DATA);
        window.addMessage(new LumberjackMessage(sequenceNumber, dataMessage));
        sendWindowIfComplete(out);
        return true;
    }

    private boolean handleWindowFrame(ByteBuf in, byte frameVersion, List<Object> out) {
        if (!in.isReadable(FRAME_WINDOW_HEADER_LENGTH)) {
            return false;
        }

        // receive a new window in the pipeline while another one is still processing (should not happen)
        // inspired from logstash-input-beats : https://github.com/logstash-plugins/logstash-input-beats
        if (window != null) {
            LOG.warn("New window size received but the current window was not complete, sending the current window");
            out.add(window);
            // init window for this pipeline
            window = null;
        }

        int windowSize = in.readInt();
        checkDeclaredLength(windowSize);
        window = new LumberjackWindow(frameVersion, windowSize);
        return true;
    }

    private boolean handleCompressedFrame(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) throws Exception {
        if (decodingCompressedPayload) {
            // Beats never nests a compressed frame in another one, and each nesting level would hold its own buffer
            throw new CorruptedFrameException("Nested compressed frame in Lumberjack payload");
        }
        if (!in.isReadable(FRAME_COMPRESS_HEADER_LENGTH)) {
            return false;
        }

        int compressedPayloadLength = in.readInt();
        if (compressedPayloadLength <= 0) {
            throw new CorruptedFrameException(
                    "Non-positive compressed payload length in Lumberjack frame: " + compressedPayloadLength);
        }
        checkDeclaredLength(compressedPayloadLength);
        if (!in.isReadable(compressedPayloadLength)) {
            return false;
        }

        // decompress payload
        // inspired from logstash-input-beats : https://github.com/logstash-plugins/logstash-input-beats
        Inflater inflater = new Inflater();
        ByteBuf decompressed = ctx.alloc().buffer(compressedPayloadLength);
        try {
            try (
                 ByteBufOutputStream buffOutput = new ByteBufOutputStream(decompressed);
                 InflaterOutputStream inflaterStream
                         = new InflaterOutputStream(new LimitedOutputStream(buffOutput, maxDecompressedSize), inflater)) {
                in.readBytes(inflaterStream, compressedPayloadLength);
            } finally {
                inflater.end();
            }

            decodingCompressedPayload = true;
            while (decompressed.isReadable()) {
                int readerIndex = decompressed.readerIndex();
                decode(ctx, decompressed, out);
                if (decompressed.readerIndex() == readerIndex) {
                    // the payload ends with an incomplete frame, and no more data can complete it
                    throw new CorruptedFrameException("Truncated frame in compressed Lumberjack payload");
                }
            }
        } finally {
            decodingCompressedPayload = false;
            decompressed.release();
        }
        return true;
    }

    /**
     * Read a string that is prefixed by its length encoded by a 4 bytes integer.
     *
     * @param  in the buffer to consume
     * @return    the read string or {@code null} if not enough data available to read the whole string
     */
    private String readLengthPrefixedString(ByteBuf in) {
        if (!in.isReadable(INT_LENGTH)) {
            return null;
        }
        int length = in.readInt();
        checkDeclaredLength(length);
        if (!in.isReadable(length)) {
            return null;
        }

        String str = in.toString(in.readerIndex(), length, StandardCharsets.UTF_8);
        in.skipBytes(length);
        return str;
    }

    /**
     * Validate a client-declared length (a string length, entries count, window size or compressed payload length)
     * before the decoder buffers or allocates that many bytes. A negative value is always rejected; when a positive
     * {@link #maxFrameSize} is configured, a value above it is rejected as well. Rejection throws so the channel is
     * closed.
     *
     * @param length the declared length read from the client
     */
    private void checkDeclaredLength(int length) {
        if (length < 0) {
            throw new CorruptedFrameException("Negative declared length in Lumberjack frame: " + length);
        }
        if (maxFrameSize > 0 && length > maxFrameSize) {
            throw new TooLongFrameException(
                    "Declared length " + length + " in Lumberjack frame exceeds the configured maxFrameSize of "
                                            + maxFrameSize);
        }
    }

    /**
     * A data (D) or JSON (J) frame belongs to the window that a window (W) frame starts: reject a message frame that
     * comes before any window frame, as the protocol error it is.
     *
     * @param frameType the type of the message frame
     */
    private void checkWindowStarted(int frameType) {
        if (window == null) {
            throw new CorruptedFrameException(
                    "Lumberjack frame of type " + (char) frameType + " received before a window (W) frame");
        }
    }

    /**
     * reads version
     *
     * @param version
     */
    private void verifyVersion(byte version) {
        if (this.window == null || this.window.getVersion() == -1) {
            if (version != VERSION_V1 && version != VERSION_V2) {
                throw new RuntimeCamelException("Unsupported frame version=" + version);
            }
            LOG.debug("Lumberjack protocol version is {}", (char) version);
        } else if (window.getVersion() != version) {
            throw new IllegalStateException(
                    "Protocol version changed during session from " + window.getVersion() + " to " + version);
        }
    }

    public void sendWindowIfComplete(List<Object> out) {
        if (window.isComplete()) {
            out.add(window);
            // init window to handle other windows
            window = null;
        }
    }

    /**
     * An {@link OutputStream} that forwards to a delegate while counting the bytes written, and fails once the total
     * would exceed a configured limit. It is used to bound the inflated output of a compressed (C) frame so that a
     * small compressed payload cannot expand into an arbitrarily large buffer. A limit of {@code <= 0} disables the
     * check.
     */
    private static final class LimitedOutputStream extends FilterOutputStream {
        private final long limit;
        private long written;

        LimitedOutputStream(OutputStream out, long limit) {
            super(out);
            this.limit = limit;
        }

        @Override
        public void write(int b) throws IOException {
            checkLimit(1);
            out.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            checkLimit(len);
            out.write(b, off, len);
        }

        private void checkLimit(long additional) {
            if (limit > 0) {
                written += additional;
                if (written > limit) {
                    throw new TooLongFrameException(
                            "Inflated Lumberjack frame exceeds the configured maxDecompressedSize of " + limit + " bytes");
                }
            }
        }
    }
}
