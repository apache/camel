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
package org.apache.camel.component.platform.http.vertx;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufAllocator;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.buffer.UnpooledByteBufAllocator;
import io.netty.handler.codec.http.DefaultHttpContent;
import io.netty.handler.codec.http.DefaultHttpRequest;
import io.netty.handler.codec.http.DefaultLastHttpContent;
import io.netty.handler.codec.http.HttpContent;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.LastHttpContent;
import io.netty.handler.codec.http.multipart.Attribute;
import io.netty.handler.codec.http.multipart.DefaultHttpDataFactory;
import io.netty.handler.codec.http.multipart.FileUpload;
import io.netty.handler.codec.http.multipart.HttpPostMultipartRequestDecoder;
import io.netty.handler.codec.http.multipart.HttpPostRequestDecoder.EndOfDataDecoderException;
import io.netty.handler.codec.http.multipart.MemoryAttribute;
import io.netty.handler.codec.http.multipart.MemoryFileUpload;
import io.vertx.core.Context;
import io.vertx.core.Future;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpServerOptions;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpVersion;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.handler.HttpException;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Message;
import org.apache.camel.component.platform.http.PlatformHttpConstants;
import org.apache.camel.http.base.HttpHelper;
import org.apache.camel.support.DefaultMessage;
import org.apache.camel.support.SynchronizationAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The body of a multipart/form-data request to a consumer with useStreaming: an iterator of the file parts of the
 * request, in the order of the request, read while the request is being received. Each part is a {@link Message} whose
 * body is an {@link InputStream} that reads the part as it arrives, with the headers of the message that holds this
 * iterator, and the name of the form field ({@link PlatformHttpConstants#PART_NAME}), the file name that the client
 * sent ({@link PlatformHttpConstants#PART_FILE_NAME}) and the content type of the part ({@link Exchange#CONTENT_TYPE}).
 * The form fields that are not files are not parts: their data is dropped.
 * <p>
 * The parts are decoded here, with the multipart decoder of Netty, in the data handler of the request, rather than by
 * Vert.x ({@link HttpServerRequest#setExpectMultipart(boolean)}): so each chunk of the request is counted against the
 * limit before it is decoded, and every failure of the decoder is answered, whereas Vert.x does not report some of them
 * (such as over HTTP/2, or for the chunks it had queued while the request was paused). The decoder has the limits of a
 * Vert.x server by default: at most {@link HttpServerOptions#DEFAULT_MAX_FORM_FIELDS} form fields, the files included,
 * at most {@link HttpServerOptions#DEFAULT_MAX_FORM_BUFFERED_SIZE} bytes of the request that it cannot decode yet, and
 * header values of at most {@link HttpServerOptions#DEFAULT_MAX_FORM_ATTRIBUTE_SIZE} bytes.
 * <p>
 * Nothing is written to disk, and a bounded part of the request is held in memory: the request is paused when the bytes
 * received and not read yet, of all the parts, reach {@link #HIGH_WATER_MARK}, or {@link #MAX_QUEUED_PARTS} parts have
 * not been taken by the route yet, and it is resumed when they are read down to {@link #LOW_WATER_MARK} (and half as
 * many parts). The parts are read one at a time, in order, such as with {@code split(body()).streaming()}:
 * {@link #next()} fails while the part it returned before has not been read to its end or closed, which rejects a split
 * in parallel, in groups or not streaming. A part that is closed before its end is skipped (the rest of it is read and
 * dropped), and a part is closed when the exchange it was given to (such as a split exchange) is complete.
 * {@link #hasNext()} answers true while the current part is open, and looks ahead only once it has been read or closed,
 * so the last split exchange does not know that it is the last one.
 * <p>
 * The handlers of the request, and the decoder, run on the Vert.x context of the request. The iterator and the part
 * streams wait for the request, so they are used on another thread (the worker thread of the route), and they fail on
 * an event loop thread, which they would block.
 */
final class StreamingMultipartBody implements Iterator<Message>, Closeable {

    /**
     * When the parts have this many bytes received and not read yet, the request is paused.
     */
    static final int HIGH_WATER_MARK = 128 * 1024;
    /**
     * A paused request is resumed when the bytes received and not read yet, of all the parts, are down to this many.
     */
    static final int LOW_WATER_MARK = 32 * 1024;
    /**
     * When this many parts have been received and not taken by the route yet, the request is paused, which bounds them
     * when they have little or no data.
     */
    static final int MAX_QUEUED_PARTS = 32;

    /**
     * The key of the routing context under which Quarkus puts the maximum size of a request that has no Content-Length
     * (a request with a larger Content-Length is rejected by Quarkus before it reaches Camel). It is not enforced by
     * Quarkus when the body handler does not read the body, so it is enforced here.
     */
    static final String QUARKUS_MAX_REQUEST_SIZE_KEY = "io.quarkus.max-request-size";

    private static final Logger LOG = LoggerFactory.getLogger(StreamingMultipartBody.class);
    private static final String KEY = StreamingMultipartBody.class.getName();
    private static final long NO_LIMIT = -1;
    private static final long HTTP2_NO_ERROR = 0;
    // the methods that Vert.x decodes a multipart body of
    private static final Set<String> MULTIPART_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");
    // the delimiters that end the parts are in ASCII (RFC 2046), whatever the charset of the parts, and the boundary
    // comes from a header, whose bytes Vert.x maps one to one to characters
    private static final Charset DELIMITER_CHARSET = StandardCharsets.ISO_8859_1;
    // heap buffers for the decoder, which the garbage collector frees even when the decoder is not destroyed
    private static final ByteBufAllocator HEAP = new UnpooledByteBufAllocator(false, true);

    private final RoutingContext routingContext;
    private final HttpServerRequest request;
    private final Context context;
    private final Exchange exchange;
    private final long maxBodySize;
    private final String fileNameExtWhitelist;
    // the charset of the parts that declare none (that of the request, UTF-8 by default), once the request is checked
    private String requestCharset;

    private final ReentrantLock lock = new ReentrantLock();
    private final Condition changed = lock.newCondition();
    // guarded by lock
    private final Deque<Part> received = new ArrayDeque<>();
    private Part current;
    private boolean requestEnded;
    private boolean closed;
    private IOException failure;
    // the bytes received and not read yet, of all the parts
    private long queuedBytes;
    // whether the request is paused as the route does not read fast enough
    private boolean paused;
    private long maxQueuedBytes;
    private int maxQueuedParts;
    private int pauses;

    // only used on the context of the request
    private volatile long bodySize;
    private boolean closeAfterResponse;
    // the multipart decoder, until the request has ended, failed, or is not read any more
    private HttpPostMultipartRequestDecoder decoder;
    // whether the last byte received is a CR that has not been given to the decoder yet
    private boolean crHeld;
    // the parts that the decoder gave something to (a new part, data or the end) for the chunk of the request being
    // decoded, which they are given to the route once the decoder has decoded the whole chunk
    private final List<Part> staged = new ArrayList<>();
    // the write of the response, when it is known, after which an HTTP/2 stream is reset
    private Future<?> responseWritten;

    private StreamingMultipartBody(RoutingContext routingContext, Exchange exchange, long maxBodySize,
                                   String fileNameExtWhitelist) {
        this.routingContext = routingContext;
        this.request = routingContext.request();
        // called on the context of the request
        this.context = routingContext.vertx().getOrCreateContext();
        this.exchange = exchange;
        this.maxBodySize = maxBodySize;
        this.fileNameExtWhitelist = fileNameExtWhitelist;
    }

    /**
     * Starts reading the parts of the multipart/form-data request of the routing context, and sets this iterator as the
     * body of the message. Called on the context of the request, before the route is called.
     *
     * @param maxBodySize          the maximum size of the request in bytes, or -1 for no limit
     * @param fileNameExtWhitelist the file name extensions of the uploads that are given to the route, or null for all
     */
    static Future<Void> start(
            RoutingContext routingContext, Message message, long maxBodySize, String fileNameExtWhitelist) {
        HttpServerRequest request = routingContext.request();
        if (routingContext.response().closed()) {
            // the client went away before this consumer was called, such as while the request was authenticated, and
            // the failure of the request was reported before the handlers below were set: the route is not called
            return Future.failedFuture(
                    new IOException("The client closed the connection before the multipart request was read"));
        }
        if (routingContext.body().available() || request.isEnded()) {
            // such as a body handler installed on every route of the server (Quarkus does so when an extension needs
            // it): the parts can no longer be read as they arrive, and this request would have no parts at all
            return Future.failedFuture(new IllegalStateException(
                    "The multipart/form-data request has been read by a body handler that runs before the platform-http"
                                                                 + " consumer, so its parts cannot be streamed (useStreaming=true)."
                                                                 + " Remove that body handler from the route of the endpoint, or turn"
                                                                 + " off useStreaming to receive the uploads as attachments"));
        }

        long limit = effectiveLimit(maxBodySize, routingContext.get(QUARKUS_MAX_REQUEST_SIZE_KEY));
        StreamingMultipartBody body = new StreamingMultipartBody(
                routingContext, message.getExchange(), limit, fileNameExtWhitelist);
        routingContext.put(KEY, body);
        body.closeConnectionOnEarlyResponse();

        // the body handler is not used, so its limit is checked here
        long contentLength = contentLength(request);
        if (limit != NO_LIMIT && contentLength > limit) {
            body.close();
            return Future.failedFuture(new HttpException(413));
        }
        try {
            body.decoder = decoder(request, body);
        } catch (RuntimeException e) {
            // such as a method that has no body, no boundary, or an unknown charset
            body.close();
            return Future.failedFuture(new HttpException(400, e));
        }
        request.handler(body::onRequestData);
        request.endHandler(v -> body.onRequestEnd());
        request.exceptionHandler(body::onFailure);
        if (request.version() != HttpVersion.HTTP_1_0
                && "100-continue".equalsIgnoreCase(request.getHeader(HttpHeaders.EXPECT))) {
            // as the body handler does, which is not used
            routingContext.response().writeContinue();
        }

        // stream caching would read each part completely before the route sees it; the split exchanges inherit this
        message.getExchange().getExchangeExtension().setStreamCacheDisabled(true);
        message.setBody(body);
        // a handler before this consumer may have paused the request, and handed it over without resuming it
        body.resumeRequest();
        return Future.succeededFuture();
    }

    /**
     * The multipart decoder of the request.
     *
     * @throws IllegalArgumentException when the request cannot be decoded as multipart/form-data
     */
    private static HttpPostMultipartRequestDecoder decoder(HttpServerRequest request, StreamingMultipartBody body) {
        if (!MULTIPART_METHODS.contains(request.method().name())) {
            throw new IllegalArgumentException("A multipart request cannot have the method " + request.method());
        }
        Map<String, String> parameters = parameters(request.getHeader(HttpHeaders.CONTENT_TYPE));
        String boundary = parameters.get("boundary");
        if (boundary == null || boundary.isEmpty()) {
            throw new IllegalArgumentException("The multipart request has no boundary");
        }
        Charset charset = StandardCharsets.UTF_8;
        String charsetName = parameters.get("charset");
        if (charsetName != null) {
            // throws when the charset is unknown
            charset = Charset.forName(charsetName);
            // the decoder reads the headers of the parts, and the delimiter lines, in this charset
            String delimiter = "\r\n--" + boundary;
            if (!Arrays.equals(delimiter.getBytes(charset), delimiter.getBytes(DELIMITER_CHARSET))) {
                throw new IllegalArgumentException(
                        "The multipart request has a charset that is not compatible with ASCII: " + charsetName);
            }
        }
        body.requestCharset = charset.name();
        // the decoder reads only the boundary from this request, which is given in the form that it parses (it takes
        // the boundary only as the first or second parameter)
        HttpRequest decoded = new DefaultHttpRequest(
                io.netty.handler.codec.http.HttpVersion.HTTP_1_1, HttpMethod.POST, "/");
        decoded.headers().set(HttpHeaderNames.CONTENT_TYPE, "multipart/form-data; boundary=" + quoteIfNeeded(boundary));
        HttpPostMultipartRequestDecoder decoder = new HttpPostMultipartRequestDecoder(
                body.new PartFactory(), decoded, charset, HttpServerOptions.DEFAULT_MAX_FORM_FIELDS,
                HttpServerOptions.DEFAULT_MAX_FORM_BUFFERED_SIZE);
        // what it has decoded is dropped after each chunk, rather than once its buffer has 10 MB (such as of the headers
        // of many parts), so it holds little more than a chunk of the request
        decoder.setDiscardThreshold(0);
        return decoder;
    }

    /**
     * Whether the parts of the request of the routing context are streamed.
     */
    static boolean isStarted(RoutingContext routingContext) {
        return routingContext.get(KEY) != null;
    }

    /**
     * Called on the context of the request when the route is done (or has failed): the parts are not read any more, and
     * a route that has not set a response body answers with no body, rather than with this iterator.
     */
    static void routeCompleted(RoutingContext routingContext, Exchange exchange) {
        StreamingMultipartBody body = routingContext.get(KEY);
        if (body != null) {
            body.close();
            Message message = exchange.getMessage();
            if (message.getBody() == body) {
                message.setBody(null);
            }
        }
    }

    /**
     * Notes the write of the response of the routing context, when it is known, so the stream of an HTTP/2 request that
     * has not been received completely is reset only once the response has been written: a reset discards the data that
     * waits for the flow control window of the client. Called on the context of the request, at the latest in the same
     * turn as the end of the response.
     */
    static void responseWriting(RoutingContext routingContext, Future<?> written) {
        StreamingMultipartBody body = routingContext.get(KEY);
        if (body != null) {
            body.responseWritten = written;
        }
    }

    /**
     * The parameters of a Content-Type, by their name in lower case, with quoted values unquoted.
     */
    static Map<String, String> parameters(String contentType) {
        Map<String, String> parameters = new HashMap<>();
        if (contentType == null) {
            return parameters;
        }
        int index = contentType.indexOf(';');
        while (index >= 0 && index < contentType.length()) {
            int equals = contentType.indexOf('=', index + 1);
            int semicolon = contentType.indexOf(';', index + 1);
            if (equals < 0 || (semicolon >= 0 && semicolon < equals)) {
                // a parameter without a value
                index = semicolon;
                continue;
            }
            String name = contentType.substring(index + 1, equals).trim().toLowerCase(Locale.ROOT);
            int start = equals + 1;
            while (start < contentType.length() && Character.isWhitespace(contentType.charAt(start))) {
                start++;
            }
            StringBuilder value = new StringBuilder();
            int end;
            boolean quoted = start < contentType.length() && contentType.charAt(start) == '"';
            if (quoted) {
                end = start + 1;
                while (end < contentType.length() && contentType.charAt(end) != '"') {
                    char c = contentType.charAt(end);
                    if (c == '\\' && end + 1 < contentType.length()) {
                        c = contentType.charAt(++end);
                    }
                    value.append(c);
                    end++;
                }
                end = contentType.indexOf(';', end);
            } else {
                end = contentType.indexOf(';', start);
                value.append(contentType, start, end < 0 ? contentType.length() : end);
            }
            // a quoted value is kept as is, such as a boundary that starts with a space (RFC 2046)
            parameters.putIfAbsent(name, quoted ? value.toString() : value.toString().trim());
            index = end;
        }
        return parameters;
    }

    private static String quoteIfNeeded(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c <= ' ' || "()<>@,;:\\\"/[]?=".indexOf(c) >= 0) {
                return '"' + value + '"';
            }
        }
        return value;
    }

    private static long effectiveLimit(long maxBodySize, Object quarkusMaxRequestSize) {
        long limit = maxBodySize < 0 ? NO_LIMIT : maxBodySize;
        if (quarkusMaxRequestSize instanceof Number number && number.longValue() >= 0) {
            limit = limit == NO_LIMIT ? number.longValue() : Math.min(limit, number.longValue());
        }
        return limit;
    }

    private static long contentLength(HttpServerRequest request) {
        String value = request.getHeader(HttpHeaders.CONTENT_LENGTH);
        if (value == null) {
            return -1;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * The policy for a response that is sent before the request has been received completely: when the route ended, or
     * failed, without reading all the parts, or the request failed (too large, malformed, or a request timeout). The
     * connection is closed after the response, so the rest of the request is neither read (drained) nor left unread on
     * a connection that is kept alive. With HTTP/1.x the response has Connection: close and the connection is closed
     * once the response has been written (closing writes out what is pending first); with HTTP/2 the stream is reset
     * with NO_ERROR after the response has been written (RFC 9113, section 8.1), which leaves the other streams of the
     * connection alone. Vert.x does neither by itself: it keeps reading the request, and Quarkus even resumes it to
     * read it to its end.
     */
    private void closeConnectionOnEarlyResponse() {
        routingContext.addHeadersEndHandler(v -> {
            if (!request.isEnded()) {
                closeAfterResponse = true;
                if (isHttp1()) {
                    routingContext.response().putHeader(HttpHeaders.CONNECTION, HttpHeaders.CLOSE);
                }
            }
        });
        // not an end handler: those are called only once, and a malformed request calls them before its response
        routingContext.addBodyEndHandler(end -> {
            if (closeAfterResponse) {
                // a route that is still reading, such as after a request timeout, stops
                fail(new IOException("The response was sent before the multipart request was received completely"));
                // after the end of the response, which runs this handler
                context.runOnContext(v -> {
                    stopDecoding();
                    // paused again, as the end of the response may resume it (Quarkus does so to read it to its end)
                    stopReceiving();
                    if (isHttp1()) {
                        // writes out the response first
                        request.connection().close();
                    } else if (responseWritten != null) {
                        responseWritten.onComplete(written -> resetStream());
                    } else {
                        // such as an error response of the router, which is small
                        resetStream();
                    }
                });
            }
        });
    }

    private void resetStream() {
        if (!request.isEnded()) {
            routingContext.response().reset(HTTP2_NO_ERROR);
        }
    }

    private boolean isHttp1() {
        HttpVersion version = request.version();
        return version == HttpVersion.HTTP_1_0 || version == HttpVersion.HTTP_1_1;
    }

    // event handlers, on the context of the request
    //
    // The decoder gives the parts of a chunk of the request to the factory below while it decodes the chunk. What it
    // gives is staged, and given to the route once the decoder has decoded the whole chunk: a part that the route reads
    // to its end is then never part of a request that the decoder rejects.

    private void onRequestData(Buffer data) {
        if (decoder == null) {
            // the request has failed, or is not read any more: it is paused again, such as after the end of the response
            // resumed it
            stopReceiving();
            return;
        }
        if (data.length() == 0) {
            // such as an empty HTTP/2 DATA frame, which does not tell the byte after a CR held back
            return;
        }
        bodySize += data.length();
        if (maxBodySize != NO_LIMIT && bodySize > maxBodySize) {
            // before the chunk is decoded
            stopDecoding();
            if (!isClosed() && fail(new IOException(
                    "The multipart request is larger than the maximum body size of " + maxBodySize + " bytes"))) {
                stopReceiving();
                respond(413, null);
            }
            return;
        }
        // a CR that ends the data received is given to the decoder only once the next byte is known: Netty gives such a
        // CR to the part as data, even when it is the start of the CRLF of the delimiter that ends the part, whose LF is
        // in the next chunk (Netty holds it back only for a part with a Content-Length header)
        int length = data.length();
        boolean endsWithCr = length > 0 && data.getByte(length - 1) == '\r';
        int end = endsWithCr ? length - 1 : length;
        ByteBuf chunk = HEAP.heapBuffer(end + 1);
        if (crHeld) {
            chunk.writeByte('\r');
        }
        int index = chunk.writerIndex();
        data.getBytes(0, end, chunk.array(), chunk.arrayOffset() + index);
        chunk.writerIndex(index + end);
        crHeld = endsWithCr;
        if (decode(new DefaultHttpContent(chunk))) {
            commitStaged();
        }
    }

    private void onRequestEnd() {
        if (decoder != null) {
            ByteBuf rest = crHeld ? HEAP.heapBuffer(1).writeByte('\r') : Unpooled.EMPTY_BUFFER;
            crHeld = false;
            // a second last chunk moves the decoder past a closing boundary that was in the last chunk
            if (decode(new DefaultLastHttpContent(rest)) && decode(LastHttpContent.EMPTY_LAST_CONTENT)) {
                commitStaged();
                if (!decodedToTheEnd() && !isClosed()
                        && fail(new IOException("The multipart request ended before its closing boundary"))) {
                    // such as in the middle of a part, or with a boundary that is not the one of its Content-Type
                    respond(400, null);
                }
            }
            stopDecoding();
        }
        lock.lock();
        try {
            requestEnded = true;
            changed.signalAll();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Whether the decoder has decoded the request up to its closing boundary: past it, the decoder fails once all the
     * parts have been taken.
     */
    private boolean decodedToTheEnd() {
        try {
            while (decoder.next() != null) {
                // the parts have been given to the route already
            }
            return false;
        } catch (EndOfDataDecoderException e) {
            return true;
        }
    }

    private void onFailure(Throwable cause) {
        // such as the connection closed, or the stream reset by the client
        discardStaged();
        stopDecoding();
        fail(new IOException("The multipart request was not received completely: " + cause.getMessage(), cause));
    }

    /**
     * Gives a chunk of the request to the decoder. Any failure of the decoder fails the request with 400: the decoder
     * runs only here, so a reader cannot be left waiting for a request whose decoding failed.
     *
     * @return whether the decoder has decoded the chunk
     */
    private boolean decode(HttpContent content) {
        try {
            decoder.offer(content);
            return true;
        } catch (Exception e) {
            // a malformed body, or more form fields (including files) or longer part headers than accepted
            discardStaged();
            stopDecoding();
            if (!isClosed()
                    && fail(new IOException("The multipart request is malformed: " + e.getMessage(), e))) {
                stopReceiving();
                respond(400, e);
            }
            return false;
        } catch (Error e) {
            // not answered here, but the route does not wait for the request any more
            discardStaged();
            stopDecoding();
            fail(new IOException("The multipart request could not be decoded: " + e, e));
            stopReceiving();
            throw e;
        } finally {
            content.release();
        }
    }

    private void stopDecoding() {
        crHeld = false;
        if (decoder != null) {
            HttpPostMultipartRequestDecoder stopped = decoder;
            decoder = null;
            try {
                stopped.destroy();
            } catch (RuntimeException e) {
                LOG.debug("Error while releasing the multipart decoder", e);
            }
        }
    }

    private void onUpload(Part part) {
        if (!HttpHelper.isFileNameExtWhitelisted(fileNameExtWhitelist, part.fileName)) {
            // dropped, so the next part can be reached
            part.skipped = true;
            LOG.debug("Skipping an upload as its file name is not accepted according to fileNameExtWhitelist: {}",
                    fileNameExtWhitelist);
        } else {
            part.announce = true;
            stage(part);
        }
    }

    private void stage(Part part) {
        if (!part.staged) {
            part.staged = true;
            staged.add(part);
        }
    }

    /**
     * Gives the route what the decoder gave for the chunk of the request that it has decoded.
     */
    private void commitStaged() {
        if (staged.isEmpty()) {
            return;
        }
        boolean stop = false;
        boolean pause = false;
        lock.lock();
        try {
            if (closed || failure != null) {
                // not read any more
                stop = true;
            } else {
                for (Part part : staged) {
                    if (part.announce) {
                        part.announce = false;
                        received.add(part);
                    }
                    for (byte[] data : part.stagedChunks) {
                        part.add(data);
                    }
                    if (part.stagedEnd) {
                        part.ended = true;
                    }
                }
                maxQueuedBytes = Math.max(maxQueuedBytes, queuedBytes);
                maxQueuedParts = Math.max(maxQueuedParts, received.size());
                if ((queuedBytes >= HIGH_WATER_MARK || received.size() >= MAX_QUEUED_PARTS) && !paused) {
                    paused = true;
                    pause = true;
                    pauses++;
                }
                changed.signalAll();
            }
        } finally {
            lock.unlock();
        }
        discardStaged();
        if (stop) {
            stopReceiving();
        } else if (pause) {
            request.pause();
        }
    }

    private void discardStaged() {
        for (Part part : staged) {
            part.staged = false;
            part.stagedChunks.clear();
            part.stagedEnd = false;
        }
        staged.clear();
    }

    private void respond(int statusCode, Throwable cause) {
        if (!routingContext.response().headWritten() && !routingContext.failed()) {
            if (cause != null) {
                routingContext.fail(statusCode, cause);
            } else {
                routingContext.fail(statusCode);
            }
        }
    }

    private void stopReceiving() {
        if (!request.isEnded()) {
            request.pause();
        }
    }

    // shared state

    private boolean fail(IOException cause) {
        lock.lock();
        try {
            if (failure != null) {
                return false;
            }
            failure = cause;
            changed.signalAll();
            return true;
        } finally {
            lock.unlock();
        }
    }

    private boolean isClosed() {
        lock.lock();
        try {
            return closed;
        } finally {
            lock.unlock();
        }
    }

    private void awaitChange() throws InterruptedIOException {
        try {
            changed.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Interrupted while waiting for the multipart request");
        }
    }

    /**
     * Whether to resume the request, paused as the route did not read fast enough: when the bytes not read yet are down
     * to the low water mark, such as when the route reads, or closes a part before its end, as the rest of it is then
     * dropped. Called with the lock held, after the bytes not read yet went down.
     */
    private boolean takeResume() {
        if (paused && queuedBytes <= LOW_WATER_MARK && received.size() <= MAX_QUEUED_PARTS / 2 && !closed
                && failure == null) {
            paused = false;
            return true;
        }
        return false;
    }

    private void resumeRequest() {
        context.runOnContext(v -> {
            lock.lock();
            try {
                // paused again, or not read any more, since
                if (paused || closed || failure != null) {
                    return;
                }
            } finally {
                lock.unlock();
            }
            request.resume();
        });
    }

    private static void checkNotOnEventLoop(String action) {
        if (Context.isOnEventLoopThread()) {
            throw new IllegalStateException(
                    "Cannot " + action + " a streamed multipart request on the Vert.x event loop thread "
                                            + Thread.currentThread().getName()
                                            + ", as it waits for the request that the event loop receives. Read the"
                                            + " parts on the thread of the route, or move the processing off the event"
                                            + " loop, such as with threads(), when an asynchronous step continues the"
                                            + " route on an event loop");
        }
    }

    // the iterator, on the thread of the route

    @Override
    public boolean hasNext() {
        checkNotOnEventLoop("iterate");
        lock.lock();
        try {
            if (closed) {
                return false;
            }
            if (current != null && !current.isDone()) {
                // do not look ahead into the request while the current part is open
                return true;
            }
            while (true) {
                if (failure != null) {
                    throw new UncheckedIOException(failure.getMessage(), failure);
                }
                if (closed) {
                    return false;
                }
                if (!received.isEmpty()) {
                    return true;
                }
                if (requestEnded) {
                    return false;
                }
                awaitChange();
            }
        } catch (InterruptedIOException e) {
            throw new UncheckedIOException(e);
        } finally {
            lock.unlock();
        }
    }

    /**
     * The next part, or null when the request has ended without more parts (which Split accepts after hasNext() was
     * answered while the current part was open).
     */
    @Override
    public Message next() {
        checkNotOnEventLoop("iterate");
        Part part;
        boolean resume = false;
        lock.lock();
        try {
            if (closed) {
                throw new IllegalStateException("The parts of the streamed multipart request are not read any more");
            }
            if (current != null && !current.isDone()) {
                throw new IllegalStateException(
                        "The previous part of the streamed multipart request has not been read to its end or closed."
                                                + " The parts are read one at a time while the request is received: use"
                                                + " split(body()).streaming(), without parallelProcessing or group");
            }
            while (true) {
                if (failure != null) {
                    throw new UncheckedIOException(failure.getMessage(), failure);
                }
                if (closed) {
                    throw new IllegalStateException("The parts of the streamed multipart request are not read any more");
                }
                if (!received.isEmpty()) {
                    part = received.poll();
                    current = part;
                    resume = takeResume();
                    break;
                }
                if (requestEnded) {
                    return null;
                }
                awaitChange();
            }
        } catch (InterruptedIOException e) {
            throw new UncheckedIOException(e);
        } finally {
            lock.unlock();
        }
        if (resume) {
            resumeRequest();
        }
        return part.toMessage();
    }

    /**
     * Stops reading the request, such as when the route is done, or a split of the parts has stopped: the parts that
     * have been received and not read are dropped, and the request is paused (the rest of it is not read).
     */
    @Override
    public void close() {
        lock.lock();
        try {
            if (closed) {
                return;
            }
            closed = true;
            if (current != null) {
                current.release();
            }
            for (Part part : received) {
                part.release();
            }
            received.clear();
            changed.signalAll();
        } finally {
            lock.unlock();
        }
        context.runOnContext(v -> {
            stopDecoding();
            stopReceiving();
        });
    }

    /**
     * The most bytes that the parts have held received and not read (for testing).
     */
    long maxQueuedBytes() {
        lock.lock();
        try {
            return maxQueuedBytes;
        } finally {
            lock.unlock();
        }
    }

    /**
     * The most parts that have been received and not taken by the route (for testing).
     */
    int maxQueuedParts() {
        lock.lock();
        try {
            return maxQueuedParts;
        } finally {
            lock.unlock();
        }
    }

    /**
     * The bytes of the request body that have been received (for testing).
     */
    long bytesReceived() {
        return bodySize;
    }

    /**
     * How many times the request has been paused as the route did not read fast enough (for testing).
     */
    int pauses() {
        lock.lock();
        try {
            return pauses;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public String toString() {
        return "StreamingMultipartBody[" + request.path() + "]";
    }

    /**
     * A file part of the request.
     */
    private final class Part {
        private final String name;
        private final String fileName;
        private final String contentType;
        // the charset of the part, when it declares one that is not the charset of the request
        private final String charset;
        private final PartInputStream stream = new PartInputStream();
        // guarded by lock
        private final Deque<byte[]> chunks = new ArrayDeque<>();
        private int position;
        private long queued;
        private boolean ended;
        private boolean eof;
        private boolean closed;
        // only used on the context of the request
        private final List<byte[]> stagedChunks = new ArrayList<>();
        private boolean stagedEnd;
        private boolean staged;
        private boolean announce;
        private boolean skipped;

        Part(String name, String fileName, String contentType, Charset charset) {
            this.name = name;
            this.fileName = fileName;
            this.contentType = contentType;
            // the decoder gives the charset of the request to a part that declares none
            this.charset = !charset.name().equalsIgnoreCase(requestCharset) ? charset.name() : null;
        }

        Message toMessage() {
            PartMessage message = new PartMessage(this);
            // the headers of the request, as for any split exchange, but those that describe the whole request body
            message.getHeaders().putAll(exchange.getMessage().getHeaders());
            message.removeHeader(Exchange.CONTENT_LENGTH);
            message.removeHeader(Exchange.TRANSFER_ENCODING);
            message.setHeader(PlatformHttpConstants.PART_NAME, name);
            message.setHeader(PlatformHttpConstants.PART_FILE_NAME, fileName);
            message.setHeader(Exchange.CONTENT_TYPE, charset != null ? contentType + "; charset=" + charset : contentType);
            message.setBody(stream);
            return message;
        }

        // on the context of the request

        void onData(byte[] data) {
            if (!skipped) {
                stagedChunks.add(data);
                stage(this);
            }
            // else not accepted: dropped, so the next part can be reached
        }

        void onEnd() {
            if (!skipped) {
                stagedEnd = true;
                stage(this);
            }
        }

        // shared, guarded by lock

        void add(byte[] data) {
            // an empty buffer would be read as no data although the part has not ended
            if (!closed && data.length > 0) {
                chunks.add(data);
                queued += data.length;
                queuedBytes += data.length;
            }
            // else closed before its end: dropped, so the next part can be reached
        }

        boolean isDone() {
            return eof || closed;
        }

        void release() {
            queuedBytes -= queued;
            chunks.clear();
            queued = 0;
            position = 0;
        }

        // the stream, on the thread of the route

        int read(byte[] b, int off, int len) throws IOException {
            Objects.checkFromIndexSize(off, len, b.length);
            checkNotOnEventLoop("read a part of");
            int count;
            boolean resume = false;
            lock.lock();
            try {
                while (true) {
                    if (closed) {
                        throw new IOException("Stream closed");
                    }
                    if (len == 0) {
                        return 0;
                    }
                    if (!chunks.isEmpty()) {
                        count = copy(b, off, len);
                        resume = takeResume();
                        break;
                    }
                    if (ended) {
                        eof = true;
                        return -1;
                    }
                    if (failure != null) {
                        throw new IOException(failure.getMessage(), failure);
                    }
                    if (StreamingMultipartBody.this.closed) {
                        throw new IOException("The parts of the streamed multipart request are not read any more");
                    }
                    awaitChange();
                }
            } finally {
                lock.unlock();
            }
            if (resume) {
                resumeRequest();
            }
            return count;
        }

        private int copy(byte[] b, int off, int len) {
            int count = 0;
            while (count < len && !chunks.isEmpty()) {
                byte[] chunk = chunks.peek();
                int n = Math.min(len - count, chunk.length - position);
                System.arraycopy(chunk, position, b, off + count, n);
                position += n;
                count += n;
                if (position == chunk.length) {
                    chunks.poll();
                    position = 0;
                }
            }
            queued -= count;
            queuedBytes -= count;
            return count;
        }

        int available() {
            lock.lock();
            try {
                return closed ? 0 : (int) Math.min(queued, Integer.MAX_VALUE);
            } finally {
                lock.unlock();
            }
        }

        void close() {
            boolean resume;
            lock.lock();
            try {
                if (closed) {
                    return;
                }
                closed = true;
                release();
                // the rest of the part is read and dropped, so the next part can be reached
                resume = takeResume();
                changed.signalAll();
            } finally {
                lock.unlock();
            }
            if (resume) {
                resumeRequest();
            }
        }

        private final class PartInputStream extends InputStream {

            @Override
            public int read() throws IOException {
                byte[] one = new byte[1];
                int n = Part.this.read(one, 0, 1);
                return n == -1 ? -1 : one[0] & 0xff;
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                return Part.this.read(b, off, len);
            }

            @Override
            public int available() {
                return Part.this.available();
            }

            @Override
            public void close() {
                Part.this.close();
            }

            @Override
            public String toString() {
                return "StreamingMultipartBody.Part[" + name + "]";
            }
        }
    }

    /**
     * Creates what the decoder decodes the parts into: the data of a file part is given to the part as it arrives, and
     * that of a form field that is not a file is dropped.
     */
    private final class PartFactory extends DefaultHttpDataFactory {
        // the form fields created, the files included: the decoder counts them only once they end, so a file beyond
        // the limit would be given to the route before
        private int fields;

        PartFactory() {
            super(false);
            // limits the values in the headers of the parts, such as the file name, as Vert.x does
            setMaxLimit(HttpServerOptions.DEFAULT_MAX_FORM_ATTRIBUTE_SIZE);
        }

        @Override
        public Attribute createAttribute(HttpRequest request, String name) {
            countField();
            return new Field(name, 0);
        }

        @Override
        public Attribute createAttribute(HttpRequest request, String name, long definedSize) {
            countField();
            return new Field(name, definedSize);
        }

        @Override
        public FileUpload createFileUpload(
                HttpRequest request, String name, String filename, String contentType, String contentTransferEncoding,
                Charset charset, long size) {
            countField();
            Part part = new Part(name, filename, contentType, charset);
            onUpload(part);
            return new Upload(part, size);
        }

        private void countField() {
            // the decoder fails with this exception
            if (++fields > HttpServerOptions.DEFAULT_MAX_FORM_FIELDS) {
                throw new IllegalArgumentException(
                        "The multipart request has more than " + HttpServerOptions.DEFAULT_MAX_FORM_FIELDS + " form fields");
            }
        }
    }

    /**
     * The data of a file part, which goes to the part as it arrives. The name, file name and content type given to the
     * superclass are placeholders: the part keeps those that the decoder gives, unchanged, as Vert.x does (the
     * superclass would change or reject some of them).
     */
    private static final class Upload extends MemoryFileUpload {
        private final Part part;

        Upload(Part part, long definedSize) {
            // the decoder looks for the delimiter that ends the part in this charset
            super("file", "", "application/octet-stream", null, DELIMITER_CHARSET, definedSize);
            this.part = part;
        }

        @Override
        public void addContent(ByteBuf buffer, boolean last) {
            try {
                size += buffer.readableBytes();
                // a copy that the decoder made for this part, from an unpooled heap allocator: its array can be kept
                part.onData(ByteBufUtil.getBytes(buffer, buffer.readerIndex(), buffer.readableBytes(), false));
            } finally {
                buffer.release();
            }
            if (last) {
                setCompleted();
                part.onEnd();
            }
        }
    }

    /**
     * A form field that is not a file, whose data is dropped.
     */
    private static final class Field extends MemoryAttribute {

        Field(String name, long definedSize) {
            super(name, definedSize);
        }

        @Override
        public Charset getCharset() {
            // the decoder looks for the delimiter that ends the field in this charset, rather than in that of the field
            return DELIMITER_CHARSET;
        }

        @Override
        public void addContent(ByteBuf buffer, boolean last) {
            size += buffer.readableBytes();
            buffer.release();
            if (last) {
                setCompleted();
            }
        }
    }

    /**
     * The message of a part, which closes the part when the exchange that it is given to (such as a split exchange) is
     * complete, so a part that the route did not read to its end is skipped.
     */
    private final class PartMessage extends DefaultMessage {
        private final Part part;
        private boolean closeOnCompletion;

        PartMessage(Part part) {
            super(exchange.getContext());
            this.part = part;
        }

        @Override
        public void setExchange(Exchange exchange) {
            super.setExchange(exchange);
            if (exchange != null && !closeOnCompletion) {
                closeOnCompletion = true;
                if (part.charset != null) {
                    // the charset that a String conversion of the part uses
                    exchange.setProperty(ExchangePropertyKey.CHARSET_NAME, part.charset);
                }
                exchange.getExchangeExtension().addOnCompletion(new SynchronizationAdapter() {
                    @Override
                    public void onDone(Exchange exchange) {
                        part.close();
                    }
                });
            }
        }
    }
}
