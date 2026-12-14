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

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import io.vertx.core.Context;
import io.vertx.core.Future;
import io.vertx.core.MultiMap;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpVersion;
import io.vertx.core.http.RequestOptions;
import io.vertx.core.http.StreamResetException;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.handler.BodyHandler;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.LoggingLevel;
import org.apache.camel.Message;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.platform.http.PlatformHttpConstants;
import org.apache.camel.spi.ExceptionHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.THROWABLE;
import static org.awaitility.Awaitility.await;

/**
 * A multipart/form-data request to a consumer with useStreaming: the route reads the file parts while the client sends
 * them (CAMEL-28322).
 */
class VertxPlatformHttpStreamingMultipartTest {

    private static final String BOUNDARY = "camel-streaming-multipart-boundary";
    private static final long TIMEOUT = 20;
    private static final int CHUNK = 64 * 1024;
    // a part holds at most the high water mark, plus what the multipart decoder delivers at once
    private static final long MAX_QUEUED = StreamingMultipartBody.HIGH_WATER_MARK + CHUNK;

    private Vertx clientVertx;
    private Context eventLoop;
    private CamelContext context;

    @BeforeEach
    void setUp() {
        clientVertx = Vertx.vertx();
        // a context of its own, so its tasks run on an event loop thread
        eventLoop = clientVertx.getOrCreateContext();
    }

    @AfterEach
    void tearDown() throws Exception {
        try {
            if (context != null) {
                context.stop();
            }
        } finally {
            result(clientVertx.close());
        }
    }

    @Test
    void partsAreReceivedInOrderWithTheirBytesAndHeaders() throws Exception {
        List<Map<String, Object>> parts = new CopyOnWriteArrayList<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .split(body()).streaming()
                        .process(exchange -> {
                            Message part = exchange.getMessage();
                            Map<String, Object> received = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
                            received.putAll(part.getHeaders());
                            received.put("content", part.getBody(InputStream.class).readAllBytes());
                            received.put("bodyType", part.getBody().getClass().getName());
                            parts.add(received);
                        })
                        .end()
                        .setBody(constant("done"));
            }
        });

        byte[] binary = pattern(0, 300_000);
        Buffer body = Buffer.buffer()
                .appendBuffer(field("note", "before"))
                .appendBuffer(fileHead("files", "a.txt", "text/plain")).appendString("Hello\r\n")
                .appendBuffer(fileHead("files", "empty.bin", "application/octet-stream")).appendString("\r\n")
                .appendBuffer(field("other", "between"))
                .appendBuffer(fileHead("data", "../../etc/passwd", "application/x-test")).appendBytes(binary)
                .appendString("\r\n")
                .appendBuffer(end());

        HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload?q=1");
        Reply response = send(request, body);

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("done");
        assertThat(parts).hasSize(3);
        assertThat(parts).extracting(p -> p.get(PlatformHttpConstants.PART_NAME)).containsExactly("files", "files", "data");
        assertThat(parts).extracting(p -> p.get(PlatformHttpConstants.PART_FILE_NAME))
                .containsExactly("a.txt", "empty.bin", "../../etc/passwd");
        assertThat(parts).extracting(p -> p.get(Exchange.CONTENT_TYPE))
                .containsExactly("text/plain", "application/octet-stream", "application/x-test");
        assertThat((byte[]) parts.get(0).get("content")).isEqualTo("Hello".getBytes(StandardCharsets.UTF_8));
        assertThat((byte[]) parts.get(1).get("content")).isEmpty();
        assertThat((byte[]) parts.get(2).get("content")).isEqualTo(binary);
        for (Map<String, Object> part : parts) {
            // the parts are streamed, not staged
            assertThat(part.get("bodyType")).asString().contains("StreamingMultipartBody");
            // the client file name is untrusted, so it is not the file name that producers use
            assertThat(part).doesNotContainKeys(Exchange.FILE_NAME, Exchange.CONTENT_LENGTH);
            // the headers of the request, as with any split
            assertThat(part).containsEntry(Exchange.HTTP_PATH, "/upload").containsEntry("q", "1");
            // the form fields that are not files are only decoded at the end of the request
            assertThat(part).doesNotContainKeys("note", "other");
        }
    }

    @Test
    void routeReadsTheStartOfAPartBeforeTheClientSendsTheRest() throws Exception {
        CountDownLatch startRead = new CountDownLatch(1);
        AtomicLong verified = new AtomicLong();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .split(body()).streaming()
                        .process(exchange -> {
                            InputStream in = exchange.getMessage().getBody(InputStream.class);
                            byte[] start = in.readNBytes(1024);
                            assertThat(start).isEqualTo(pattern(0, 1024));
                            startRead.countDown();
                            verified.set(1024 + verifyPattern(in, 1024));
                        })
                        .end()
                        .setBody(constant("done"));
            }
        });

        HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
        CompletableFuture<Reply> response = reply(request);
        request.write(fileHead("file", "big.bin", "application/octet-stream").appendBytes(pattern(0, CHUNK)));

        // the client sends the rest only once the route has read the start: a staged request would never get here
        assertThat(startRead.await(TIMEOUT, TimeUnit.SECONDS))
                .as("the route reads the start of the part before the client sends the rest").isTrue();
        request.end(Buffer.buffer(pattern(CHUNK, CHUNK)).appendString("\r\n").appendBuffer(end()));

        Reply result = response.get(TIMEOUT, TimeUnit.SECONDS);
        assertThat(result.status()).isEqualTo(200);
        assertThat(result.body()).isEqualTo("done");
        assertThat(verified.get()).isEqualTo(2L * CHUNK);
    }

    @Test
    void slowReaderKeepsTheReceivedBytesBounded() throws Exception {
        long total = 64L * 1024 * 1024;
        AtomicReference<StreamingMultipartBody> parts = new AtomicReference<>();
        CountDownLatch releaseReader = new CountDownLatch(1);
        AtomicLong verified = new AtomicLong();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .process(exchange -> parts.set(exchange.getMessage().getBody(StreamingMultipartBody.class)))
                        .split(body()).streaming()
                        .process(exchange -> {
                            assertThat(releaseReader.await(TIMEOUT, TimeUnit.SECONDS)).isTrue();
                            verified.set(verifyPattern(exchange.getMessage().getBody(InputStream.class), 0));
                        })
                        .end()
                        .setBody(constant("done"));
            }
        });

        HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
        CompletableFuture<Reply> response = reply(request);
        request.write(fileHead("file", "big.bin", "application/octet-stream"));
        AtomicLong written = new AtomicLong();
        AtomicBoolean blocked = new AtomicBoolean();
        CompletableFuture<Void> allWritten = writePattern(request, total, written, blocked);

        // the part is paused, and the client can no longer write, while the route does not read
        await().atMost(TIMEOUT, TimeUnit.SECONDS).until(() -> parts.get() != null && parts.get().pauses() > 0);
        await().atMost(TIMEOUT, TimeUnit.SECONDS).untilTrue(blocked);
        assertThat(allWritten).isNotDone();
        assertThat(written.get()).isLessThan(total);
        assertThat(parts.get().maxQueuedBytes()).isLessThanOrEqualTo(MAX_QUEUED);

        releaseReader.countDown();
        allWritten.get(TIMEOUT * 3, TimeUnit.SECONDS);
        request.end(Buffer.buffer("\r\n").appendBuffer(end()));

        Reply result = response.get(TIMEOUT, TimeUnit.SECONDS);
        assertThat(result.status()).isEqualTo(200);
        assertThat(verified.get()).isEqualTo(total);
        assertThat(parts.get().maxQueuedBytes()).isLessThanOrEqualTo(MAX_QUEUED);
    }

    @Test
    void manySmallFilesKeepTheReceivedBytesBounded() throws Exception {
        // Vert.x accepts 256 form fields by default, and each file is below the high water mark
        int files = 250;
        int size = 100 * 1024;
        AtomicReference<StreamingMultipartBody> parts = new AtomicReference<>();
        CountDownLatch releaseReader = new CountDownLatch(1);
        List<Long> sizes = new CopyOnWriteArrayList<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .process(exchange -> parts.set(exchange.getMessage().getBody(StreamingMultipartBody.class)))
                        .split(body()).streaming()
                        .process(exchange -> {
                            if (sizes.isEmpty()) {
                                assertThat(releaseReader.await(TIMEOUT, TimeUnit.SECONDS)).isTrue();
                            }
                            sizes.add(verifyPattern(exchange.getMessage().getBody(InputStream.class), 0));
                        })
                        .end()
                        .setBody(constant("done"));
            }
        });

        HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
        CompletableFuture<Reply> response = reply(request);
        Iterator<Buffer> buffers = IntStream.range(0, files)
                .mapToObj(i -> fileHead("file" + i, "file" + i + ".bin", "application/octet-stream")
                        .appendBytes(pattern(0, size)).appendString("\r\n"))
                .iterator();
        CompletableFuture<Void> allWritten = writeAll(request, buffers);

        // the files that follow the one that the route does not read are not all held in memory
        await().atMost(TIMEOUT, TimeUnit.SECONDS).until(() -> parts.get() != null && parts.get().pauses() > 0);
        assertThat(parts.get().maxQueuedBytes()).isLessThanOrEqualTo(MAX_QUEUED);

        releaseReader.countDown();
        allWritten.get(TIMEOUT * 3, TimeUnit.SECONDS);
        request.end(end());

        Reply result = response.get(TIMEOUT, TimeUnit.SECONDS);
        assertThat(result.status()).isEqualTo(200);
        assertThat(sizes).hasSize(files).containsOnly((long) size);
        assertThat(parts.get().maxQueuedBytes()).isLessThanOrEqualTo(MAX_QUEUED);
    }

    @Test
    void partClosedEarlyIsSkippedAndTheNextPartIsRead() throws Exception {
        List<String> seen = new CopyOnWriteArrayList<>();
        Map<String, String> contents = new ConcurrentHashMap<>();
        AtomicReference<Throwable> readAfterClose = new AtomicReference<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .split(body()).streaming()
                        .process(exchange -> {
                            String name = exchange.getMessage().getHeader(PlatformHttpConstants.PART_NAME, String.class);
                            seen.add(name);
                            InputStream in = exchange.getMessage().getBody(InputStream.class);
                            if ("first".equals(name)) {
                                assertThat(in.readNBytes(10)).isEqualTo(pattern(0, 10));
                                in.close();
                                try {
                                    in.read();
                                } catch (IOException e) {
                                    readAfterClose.set(e);
                                }
                            } else if (!"third".equals(name)) {
                                // the third part is not read at all: it is closed when its exchange is complete
                                contents.put(name, new String(in.readAllBytes(), StandardCharsets.UTF_8));
                            }
                        })
                        .end();
            }
        });

        Buffer body = Buffer.buffer()
                .appendBuffer(fileHead("first", "first.bin", "application/octet-stream"))
                .appendBytes(pattern(0, 1024 * 1024)).appendString("\r\n")
                .appendBuffer(fileHead("second", "second.txt", "text/plain")).appendString("second\r\n")
                .appendBuffer(fileHead("third", "third.bin", "application/octet-stream"))
                .appendBytes(pattern(0, 512 * 1024)).appendString("\r\n")
                .appendBuffer(fileHead("fourth", "fourth.txt", "text/plain")).appendString("fourth\r\n")
                .appendBuffer(end());
        Reply response = send(open(client(HttpVersion.HTTP_1_1), port, "/upload"), body);

        // no response body is set, and the parts are not written back
        assertThat(response.status()).isEqualTo(204);
        assertThat(seen).containsExactly("first", "second", "third", "fourth");
        assertThat(contents).containsOnly(Map.entry("second", "second"), Map.entry("fourth", "fourth"));
        assertThat(readAfterClose.get()).isInstanceOf(IOException.class);
    }

    @Test
    void splitThatIsNotStreamingFailsWithTheStreamingHint() throws Exception {
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true&muteException=false")
                        .split(body())
                            .log("${header.CamelPlatformHttpPartName}")
                        .end();
            }
        });

        Reply response = send(open(client(HttpVersion.HTTP_1_1), port, "/upload"), twoParts());

        assertThat(response.status()).isEqualTo(500);
        assertThat(response.body())
                .contains("has not been read to its end or closed")
                .contains("split(body()).streaming(), without parallelProcessing or group");
    }

    @Test
    void parallelSplitFailsWithTheStreamingHint() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true&muteException=false")
                        .split(body()).streaming().parallelProcessing()
                            // the first part stays open while the split asks for the next one
                            .process(exchange -> release.await(TIMEOUT, TimeUnit.SECONDS))
                        .end();
            }
        });

        try {
            Reply response = send(open(client(HttpVersion.HTTP_1_1), port, "/upload"), twoParts());

            assertThat(response.status()).isEqualTo(500);
            assertThat(response.body())
                    .contains("split(body()).streaming(), without parallelProcessing or group");
        } finally {
            release.countDown();
        }
    }

    @Test
    void requestLargerThanTheMaxBodySizeGets413AndFailsTheReader() throws Exception {
        assertLimit(configuration -> configuration.setMaxBodySize(256L * 1024), null, 256 * 1024);
    }

    @Test
    void quarkusMaxRequestSizeIsTheLimitOfARequestWithoutContentLength() throws Exception {
        assertLimit(null, StreamingMultipartBody.QUARKUS_MAX_REQUEST_SIZE_KEY, 64 * 1024);
    }

    private void assertLimit(
            VertxPlatformHttpEngineTest.ServerConfigurationCustomizer customizer, String contextKey, int limit)
            throws Exception {
        AtomicLong read = new AtomicLong();
        CompletableFuture<Throwable> readFailure = new CompletableFuture<>();
        int port = start(customizer, new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .split(body()).streaming()
                        .process(exchange -> {
                            try {
                                verifyPattern(exchange.getMessage().getBody(InputStream.class), 0, read);
                                readFailure.complete(null);
                            } catch (IOException e) {
                                readFailure.complete(e);
                                throw e;
                            }
                        })
                        .end();
            }
        });
        if (contextKey != null) {
            // what Quarkus puts in the routing context of a request without a Content-Length
            VertxPlatformHttpRouter.lookup(context, VertxPlatformHttpRouter.PLATFORM_HTTP_ROUTER_NAME_ZERO)
                    .route().order(-1).handler(ctx -> {
                        ctx.put(contextKey, (long) limit);
                        ctx.next();
                    });
        }

        HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
        CountDownLatch closed = new CountDownLatch(1);
        request.connection().closeHandler(v -> closed.countDown());
        CompletableFuture<Reply> response = reply(request);
        // just below the limit, without a Content-Length, and read by the route; the multipart decoder holds back what
        // could be the start of the boundary
        int below = limit - 4096;
        request.write(fileHead("file", "big.bin", "application/octet-stream").appendBytes(pattern(0, below)));
        await().atMost(TIMEOUT, TimeUnit.SECONDS).until(() -> read.get() >= below - 1024);
        // then beyond the limit, and the client holds the rest of the request
        request.write(Buffer.buffer(pattern(below, 8192)));

        Reply result = response.get(TIMEOUT, TimeUnit.SECONDS);
        assertThat(result.status()).isEqualTo(413);
        assertThat(result.headers().get(HttpHeaders.CONNECTION)).isEqualToIgnoringCase("close");
        assertThat(closed.await(TIMEOUT, TimeUnit.SECONDS)).as("the connection is closed").isTrue();
        assertThat(readFailure.get(TIMEOUT, TimeUnit.SECONDS)).isInstanceOf(IOException.class)
                .hasMessageContaining("maximum body size of " + limit + " bytes");
    }

    @Test
    void contentLengthLargerThanTheMaxBodySizeGets413BeforeTheRoute() throws Exception {
        AtomicInteger routeCalls = new AtomicInteger();
        int port = start(configuration -> configuration.setMaxBodySize(1024L), new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .process(exchange -> routeCalls.incrementAndGet());
            }
        });

        HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
        request.setChunked(false);
        request.putHeader(HttpHeaders.CONTENT_LENGTH, "1025");
        CompletableFuture<Reply> response = reply(request);
        result(request.writeHead());

        assertThat(response.get(TIMEOUT, TimeUnit.SECONDS).status()).isEqualTo(413);
        assertThat(routeCalls).hasValue(0);
    }

    @Test
    void clientDisconnectingMidPartFailsTheReader() throws Exception {
        CountDownLatch startRead = new CountDownLatch(1);
        CompletableFuture<Throwable> readFailure = new CompletableFuture<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .split(body()).streaming()
                        .process(exchange -> {
                            InputStream in = exchange.getMessage().getBody(InputStream.class);
                            try {
                                in.readNBytes(1024);
                                startRead.countDown();
                                in.readAllBytes();
                                readFailure.complete(null);
                            } catch (IOException e) {
                                readFailure.complete(e);
                                throw e;
                            }
                        })
                        .end();
            }
        });

        HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
        request.write(fileHead("file", "big.bin", "application/octet-stream").appendBytes(pattern(0, CHUNK)));
        assertThat(startRead.await(TIMEOUT, TimeUnit.SECONDS)).isTrue();
        request.connection().close();

        assertThat(readFailure.get(TIMEOUT, TimeUnit.SECONDS)).isInstanceOf(IOException.class)
                .hasMessageContaining("not received completely");
    }

    @Test
    void routeFailingBeforeTheRequestIsReceivedRespondsAndClosesTheConnection() throws Exception {
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                // without stopOnException, the split would go on with the next part, which the client holds
                from("platform-http:/upload?useStreaming=true")
                        .split(body()).streaming().stopOnException()
                        .process(exchange -> {
                            exchange.getMessage().getBody(InputStream.class).readNBytes(1024);
                            throw new IllegalStateException("Forced failure");
                        })
                        .end();
            }
        });

        HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
        CountDownLatch closed = new CountDownLatch(1);
        request.connection().closeHandler(v -> closed.countDown());
        CompletableFuture<Reply> response = reply(request);
        // the client holds the rest of the request
        request.write(fileHead("file", "big.bin", "application/octet-stream").appendBytes(pattern(0, CHUNK)));

        Reply result = response.get(TIMEOUT, TimeUnit.SECONDS);
        assertThat(result.status()).isEqualTo(500);
        assertThat(result.headers().get(HttpHeaders.CONNECTION)).isEqualToIgnoringCase("close");
        assertThat(closed.await(TIMEOUT, TimeUnit.SECONDS)).as("the connection is closed").isTrue();
    }

    @Test
    void requestWithMoreFormFieldsThanTheServerAcceptsGets400() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        CompletableFuture<Throwable> iterationFailure = new CompletableFuture<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .process(exchange -> {
                            Iterator<?> parts = exchange.getMessage().getBody(Iterator.class);
                            try {
                                while (parts.hasNext()) {
                                    Message part = (Message) parts.next();
                                    part.getBody(InputStream.class).readAllBytes();
                                    received.add(part.getHeader(PlatformHttpConstants.PART_NAME, String.class));
                                }
                                iterationFailure.complete(null);
                            } catch (UncheckedIOException e) {
                                iterationFailure.complete(e);
                                throw e;
                            }
                        });
            }
        });

        HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
        CompletableFuture<Reply> response = reply(request);
        // the first file, which the route reads before the client sends the rest
        request.write(fileHead("file", "a.txt", "text/plain").appendString("a\r\n").appendBuffer(field("field", "value")));
        await().atMost(TIMEOUT, TimeUnit.SECONDS).until(() -> received.contains("file"));
        // Vert.x accepts 256 form fields by default, the files included
        Buffer rest = Buffer.buffer();
        for (int i = 0; i < 300; i++) {
            rest.appendBuffer(field("field" + i, "value"));
        }
        rest.appendBuffer(fileHead("last", "b.txt", "text/plain")).appendString("b\r\n").appendBuffer(end());
        request.end(rest);

        assertThat(response.get(TIMEOUT, TimeUnit.SECONDS).status()).isEqualTo(400);
        assertThat(iterationFailure.get(TIMEOUT, TimeUnit.SECONDS)).isInstanceOf(UncheckedIOException.class)
                .hasMessageContaining("malformed");
        assertThat(received).containsExactly("file");
    }

    @Test
    void requestTimeoutStopsAReaderThatWaitsForAStalledClient() throws Exception {
        CompletableFuture<Throwable> readFailure = new CompletableFuture<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true&requestTimeout=500")
                        .process(exchange -> {
                            // whether the route starts before or after the timeout, it is stopped while it reads
                            Iterator<?> parts = exchange.getMessage().getBody(Iterator.class);
                            try {
                                while (parts.hasNext()) {
                                    ((Message) parts.next()).getBody(InputStream.class).readAllBytes();
                                }
                                readFailure.complete(null);
                            } catch (IOException | UncheckedIOException e) {
                                readFailure.complete(e);
                                throw e;
                            }
                        });
            }
        });

        HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
        CountDownLatch closed = new CountDownLatch(1);
        request.connection().closeHandler(v -> closed.countDown());
        CompletableFuture<Reply> response = reply(request);
        // the client stalls in the middle of the part
        request.write(fileHead("file", "big.bin", "application/octet-stream").appendBytes(pattern(0, CHUNK)));

        assertThat(response.get(TIMEOUT, TimeUnit.SECONDS).status()).isEqualTo(503);
        assertThat(readFailure.get(TIMEOUT, TimeUnit.SECONDS)).isNotNull()
                .hasMessageContaining("response was sent before the multipart request was received completely");
        assertThat(closed.await(TIMEOUT, TimeUnit.SECONDS)).as("the connection is closed").isTrue();
    }

    @Test
    void partsAreReceivedOverHttp2() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .split(body()).streaming()
                        .process(exchange -> received.add(exchange.getMessage().getHeader(PlatformHttpConstants.PART_NAME)
                                                          + "=" + verifyPattern(
                                                                  exchange.getMessage().getBody(InputStream.class), 0)))
                        .end()
                        .setBody(constant("done"));
            }
        });

        Buffer body = Buffer.buffer()
                .appendBuffer(fileHead("first", "first.bin", "application/octet-stream"))
                .appendBytes(pattern(0, 1024 * 1024)).appendString("\r\n")
                .appendBuffer(fileHead("second", "second.bin", "application/octet-stream"))
                .appendBytes(pattern(0, 1000)).appendString("\r\n")
                .appendBuffer(end());
        HttpClientRequest request = open(client(HttpVersion.HTTP_2), port, "/upload");
        assertThat(request.version()).isEqualTo(HttpVersion.HTTP_2);
        Reply response = send(request, body);

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("done");
        assertThat(received).containsExactly("first=" + 1024 * 1024, "second=1000");
    }

    @Test
    void routeEndingBeforeTheRequestIsReceivedRespondsAndClosesTheConnection() throws Exception {
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                // the parts are not read
                from("platform-http:/upload?useStreaming=true")
                        .setBody(constant("ignored"));
            }
        });

        HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
        CountDownLatch closed = new CountDownLatch(1);
        request.connection().closeHandler(v -> closed.countDown());
        CompletableFuture<Reply> response = reply(request);
        request.write(fileHead("file", "big.bin", "application/octet-stream").appendBytes(pattern(0, CHUNK)));

        Reply result = response.get(TIMEOUT, TimeUnit.SECONDS);
        assertThat(result.status()).isEqualTo(200);
        assertThat(result.body()).isEqualTo("ignored");
        assertThat(result.headers().get(HttpHeaders.CONNECTION)).isEqualToIgnoringCase("close");
        assertThat(closed.await(TIMEOUT, TimeUnit.SECONDS)).as("the connection is closed").isTrue();
    }

    @Test
    void routeFailingBeforeTheRequestIsReceivedResetsTheHttp2Stream() throws Exception {
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                // without stopOnException, the split would go on with the next part, which the client holds
                from("platform-http:/upload?useStreaming=true")
                        .split(body()).streaming().stopOnException()
                        .process(exchange -> {
                            exchange.getMessage().getBody(InputStream.class).readNBytes(1024);
                            throw new IllegalStateException("Forced failure");
                        })
                        .end();
                from("platform-http:/hello")
                        .setBody(constant("hello"));
            }
        });

        HttpClient client = client(HttpVersion.HTTP_2);
        HttpClientRequest request = open(client, port, "/upload");
        assertThat(request.version()).isEqualTo(HttpVersion.HTTP_2);
        CountDownLatch closed = new CountDownLatch(1);
        request.connection().closeHandler(v -> closed.countDown());
        CompletableFuture<Throwable> reset = new CompletableFuture<>();
        request.exceptionHandler(reset::complete);
        CompletableFuture<Reply> response = reply(request);
        request.write(fileHead("file", "big.bin", "application/octet-stream").appendBytes(pattern(0, CHUNK)));

        assertThat(response.get(TIMEOUT, TimeUnit.SECONDS).status()).isEqualTo(500);
        // the stream of the request is reset without an error, the connection is kept
        assertThat(reset.get(TIMEOUT, TimeUnit.SECONDS)).isInstanceOfSatisfying(StreamResetException.class,
                e -> assertThat(e.getCode()).isZero());
        HttpClientRequest next = result(client.request(new RequestOptions()
                .setMethod(HttpMethod.GET).setHost("localhost").setPort(port).setURI("/hello")));
        assertThat(result(next.send().compose(Reply::of)).body()).isEqualTo("hello");
        assertThat(next.connection().localAddress()).isEqualTo(request.connection().localAddress());
        assertThat(closed.getCount()).isOne();
    }

    @Test
    void readingOnAnEventLoopThreadFailsFast() throws Exception {
        AtomicReference<Throwable> iterateOnEventLoop = new AtomicReference<>();
        AtomicReference<Throwable> readOnEventLoop = new AtomicReference<>();
        AtomicReference<String> content = new AtomicReference<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .process(exchange -> {
                            StreamingMultipartBody parts = exchange.getMessage().getBody(StreamingMultipartBody.class);
                            iterateOnEventLoop.set(onEventLoop(parts::hasNext));
                            Message part = parts.next();
                            InputStream in = part.getBody(InputStream.class);
                            readOnEventLoop.set(onEventLoop(in::read));
                            // on the thread of the route
                            content.set(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                            in.close();
                            assertThat(parts.hasNext()).isFalse();
                            exchange.getMessage().setBody("done");
                        });
            }
        });

        Buffer body = fileHead("file", "a.txt", "text/plain").appendString("Hello\r\n").appendBuffer(end());
        Reply response = send(open(client(HttpVersion.HTTP_1_1), port, "/upload"), body);

        assertThat(response.status()).isEqualTo(200);
        assertThat(content.get()).isEqualTo("Hello");
        assertThat(iterateOnEventLoop.get()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Vert.x event loop thread");
        assertThat(readOnEventLoop.get()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Vert.x event loop thread");
    }

    @Test
    void uploadWithAFileNameExtensionThatIsNotAcceptedIsSkipped() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true&fileNameExtWhitelist=txt")
                        .split(body()).streaming()
                            .process(exchange -> received.add(
                                    exchange.getMessage().getHeader(PlatformHttpConstants.PART_FILE_NAME) + "="
                                                              + new String(
                                                                      exchange.getMessage().getBody(InputStream.class)
                                                                              .readAllBytes(),
                                                                      StandardCharsets.UTF_8)))
                        .end();
            }
        });

        Buffer body = Buffer.buffer()
                .appendBuffer(fileHead("files", "a.txt", "text/plain")).appendString("a\r\n")
                .appendBuffer(fileHead("files", "b.bin", "application/octet-stream"))
                .appendBytes(pattern(0, 512 * 1024)).appendString("\r\n")
                .appendBuffer(fileHead("files", "c.txt", "text/plain")).appendString("c\r\n")
                .appendBuffer(end());
        Reply response = send(open(client(HttpVersion.HTTP_1_1), port, "/upload"), body);

        assertThat(response.status()).isEqualTo(204);
        assertThat(received).containsExactly("a.txt=a", "c.txt=c");
    }

    @Test
    void requestReadByABodyHandlerBeforeTheConsumerFailsClearly() throws Exception {
        AtomicInteger routeCalls = new AtomicInteger();
        List<Throwable> failures = new CopyOnWriteArrayList<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                getContext().getRegistry().bind("recordingExceptionHandler", (ExceptionHandler) new RecordingHandler(failures));
                from("platform-http:/upload?useStreaming=true&exceptionHandler=#recordingExceptionHandler")
                        .process(exchange -> routeCalls.incrementAndGet());
            }
        });
        // such as Quarkus installs on every route when an extension needs it
        VertxPlatformHttpRouter.lookup(context, VertxPlatformHttpRouter.PLATFORM_HTTP_ROUTER_NAME_ZERO)
                .route().order(-1).handler(BodyHandler.create(false));

        Buffer body = fileHead("file", "a.txt", "text/plain").appendString("Hello\r\n").appendBuffer(end());
        Reply response = send(open(client(HttpVersion.HTTP_1_1), port, "/upload"), body);

        assertThat(response.status()).isEqualTo(500);
        assertThat(routeCalls).hasValue(0);
        assertThat(failures).singleElement().asInstanceOf(THROWABLE)
                .hasMessageContaining("has been read by a body handler that runs before the platform-http consumer");
    }

    @Test
    @ResourceLock("VertxStubOAuthTokenValidationFactory")
    void requestIsAuthenticatedBeforeAnyPartIsRead() throws Exception {
        AtomicInteger routeCalls = new AtomicInteger();
        List<String> received = new CopyOnWriteArrayList<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/secure?useStreaming=true&oauthProfile=myprofile")
                        .process(exchange -> routeCalls.incrementAndGet())
                        .split(body()).streaming()
                            .process(exchange -> received.add(new String(
                                    exchange.getMessage().getBody(InputStream.class).readAllBytes(), StandardCharsets.UTF_8)))
                        .end();
            }
        });
        Buffer body = fileHead("file", "a.txt", "text/plain").appendString("Hello\r\n").appendBuffer(end());

        // the client sends only the head of the request, and is answered before it sends any of the body
        HttpClientRequest denied = open(client(HttpVersion.HTTP_1_1), port, "/secure");
        denied.putHeader(HttpHeaders.AUTHORIZATION, "Bearer invalid-token");
        CompletableFuture<Reply> deniedResponse = reply(denied);
        result(denied.writeHead());
        assertThat(deniedResponse.get(TIMEOUT, TimeUnit.SECONDS).status()).isEqualTo(401);
        assertThat(routeCalls).hasValue(0);
        assertThat(received).isEmpty();
        denied.connection().close();

        HttpClientRequest allowed = open(client(HttpVersion.HTTP_1_1), port, "/secure");
        allowed.putHeader(HttpHeaders.AUTHORIZATION, "Bearer valid-token");
        assertThat(send(allowed, body).status()).isEqualTo(204);
        assertThat(routeCalls).hasValue(1);
        assertThat(received).containsExactly("Hello");
    }

    @Test
    @ResourceLock("VertxStubOAuthTokenValidationFactory")
    void clientDisconnectingWhileTheRequestIsAuthenticatedDoesNotCallTheRoute() throws Exception {
        AtomicInteger routeCalls = new AtomicInteger();
        AtomicReference<RoutingContext> serverRequest = new AtomicReference<>();
        VertxStubOAuthTokenValidationFactory.validating = new CountDownLatch(1);
        VertxStubOAuthTokenValidationFactory.release = new CountDownLatch(1);
        try {
            int port = start(new RouteBuilder() {
                @Override
                public void configure() {
                    // the failure of the request is set on its exchange, which tells when the request is done
                    from("platform-http:/secure?useStreaming=true&oauthProfile=myprofile&handleWriteResponseError=true")
                            .process(exchange -> routeCalls.incrementAndGet());
                }
            });
            VertxPlatformHttpRouter.lookup(context, VertxPlatformHttpRouter.PLATFORM_HTTP_ROUTER_NAME_ZERO)
                    .route().order(-1).handler(ctx -> {
                        serverRequest.set(ctx);
                        ctx.next();
                    });

            HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/secure");
            request.putHeader(HttpHeaders.AUTHORIZATION, "Bearer held-token");
            result(request.writeHead());
            assertThat(VertxStubOAuthTokenValidationFactory.validating.await(TIMEOUT, TimeUnit.SECONDS)).isTrue();
            // the client goes away while the token is validated, and the server sees it before the validation ends
            request.connection().close();
            await().atMost(TIMEOUT, TimeUnit.SECONDS).until(() -> serverRequest.get().response().closed());
            VertxStubOAuthTokenValidationFactory.release.countDown();

            // the exchange is done without calling the route, which would wait for parts that never come
            AtomicReference<Exception> failure = new AtomicReference<>();
            await().atMost(TIMEOUT, TimeUnit.SECONDS).until(() -> {
                Exchange exchange = serverRequest.get().get(VertxPlatformHttpConsumer.PRE_AUTHENTICATED_EXCHANGE);
                failure.set(exchange != null ? exchange.getException() : null);
                return failure.get() != null;
            });
            assertThat(routeCalls).hasValue(0);
            assertThat(failure.get()).isInstanceOf(IOException.class)
                    .hasMessageContaining("closed the connection before the multipart request was read");
        } finally {
            VertxStubOAuthTokenValidationFactory.release.countDown();
        }
    }

    @Test
    void requestEndingInTheMiddleOfAPartGets400AndFailsTheReader() throws Exception {
        AtomicLong read = new AtomicLong();
        CompletableFuture<Throwable> readFailure = new CompletableFuture<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .split(body()).streaming()
                        .process(exchange -> {
                            try {
                                verifyPattern(exchange.getMessage().getBody(InputStream.class), 0, read);
                                readFailure.complete(null);
                            } catch (IOException e) {
                                readFailure.complete(e);
                                throw e;
                            }
                        })
                        .end();
            }
        });

        HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
        CompletableFuture<Reply> response = reply(request);
        request.write(fileHead("file", "a.bin", "application/octet-stream").appendBytes(pattern(0, 1000)));
        // the route reads the part, and waits for the rest of it (Netty holds back the end of the data, which could be
        // the start of a delimiter)
        await().atMost(TIMEOUT, TimeUnit.SECONDS).until(() -> read.get() > 0);
        // no delimiter after the data of the part, and no closing boundary
        request.end();

        assertThat(response.get(TIMEOUT, TimeUnit.SECONDS).status()).isEqualTo(400);
        assertThat(readFailure.get(TIMEOUT, TimeUnit.SECONDS)).isInstanceOf(IOException.class)
                .hasMessageContaining("ended before its closing boundary");
    }

    @Test
    void carriageReturnAtTheEndOfAChunkIsDataOnlyWhenNoDelimiterFollows() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        AtomicReference<StreamingMultipartBody> parts = new AtomicReference<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .process(exchange -> parts.set(exchange.getMessage().getBody(StreamingMultipartBody.class)))
                        .split(body()).streaming()
                        .process(exchange -> {
                            // one byte at a time, which reads an empty chunk as a zero byte
                            InputStream in = exchange.getMessage().getBody(InputStream.class);
                            StringBuilder content = new StringBuilder();
                            int b;
                            while ((b = in.read()) != -1) {
                                content.append((char) b);
                            }
                            received.add(content.toString());
                        })
                        .end();
            }
        });

        List<List<String>> requests = List.of(
                // the CR of the delimiter at the end of a chunk, and its LF in the next one
                List.of("aaa\r", "\n--" + BOUNDARY + "--\r\n"),
                // a CR that ends the file, then the delimiter
                List.of("aaa\r", "\r\n--" + BOUNDARY + "--\r\n"),
                // a CR and an LF in the file
                List.of("aaa\r", "\nbbb\r\n--" + BOUNDARY + "--\r\n"),
                // a CR at the end of two chunks in a row
                List.of("aaa\r", "\r", "\n--" + BOUNDARY + "--\r\n"),
                // a chunk that ends with a CR, of which Netty gives only the first CR, as data alone
                List.of("\r\r\nab\r", "\n--" + BOUNDARY + "--\r\n"),
                // the same, after a chunk that ends with a CR
                List.of("aaa\r", "\r\r\nab\r", "\n--" + BOUNDARY + "--\r\n"));
        for (List<String> chunks : requests) {
            parts.set(null);
            HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
            CompletableFuture<Reply> response = reply(request);
            Buffer first = fileHead("file", "a.txt", "text/plain").appendBuffer(Buffer.buffer(chunks.get(0), "ISO-8859-1"));
            request.write(first);
            long sent = first.length();
            for (int i = 1; i < chunks.size(); i++) {
                // the server has received what was sent so far, so the next write is another chunk of the request
                long expected = sent;
                await().atMost(TIMEOUT, TimeUnit.SECONDS)
                        .until(() -> parts.get() != null && parts.get().bytesReceived() == expected);
                Buffer chunk = Buffer.buffer(chunks.get(i), "ISO-8859-1");
                sent += chunk.length();
                if (i < chunks.size() - 1) {
                    request.write(chunk);
                } else {
                    request.end(chunk);
                }
            }
            assertThat(response.get(TIMEOUT, TimeUnit.SECONDS).status()).isEqualTo(204);
        }

        assertThat(received).containsExactly("aaa", "aaa\r", "aaa\r\nbbb", "aaa\r", "\r\r\nab", "aaa\r\r\r\nab");
    }

    @Test
    void dataInTheChunkThatExceedsTheLimitIsNotGivenToTheRoute() throws Exception {
        AtomicLong read = new AtomicLong();
        CompletableFuture<Throwable> readFailure = new CompletableFuture<>();
        int port = start(configuration -> configuration.setMaxBodySize(4096L), new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .split(body()).streaming()
                        .process(exchange -> {
                            try {
                                verifyPattern(exchange.getMessage().getBody(InputStream.class), 0, read);
                                readFailure.complete(null);
                            } catch (IOException e) {
                                readFailure.complete(e);
                                throw e;
                            }
                        })
                        .end();
            }
        });

        HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
        CompletableFuture<Reply> response = reply(request);
        // exactly as many bytes as the limit, so any byte that follows goes beyond it
        Buffer head = fileHead("file", "a.bin", "application/octet-stream");
        int accepted = 4096 - head.length();
        request.write(head.appendBytes(pattern(0, accepted)));
        // the route reads the part (Netty holds back the end of the data, which could be the start of a delimiter)
        await().atMost(TIMEOUT, TimeUnit.SECONDS).until(() -> read.get() > 0);
        // the end of the file and the closing boundary, beyond the limit
        request.end(Buffer.buffer(pattern(accepted, 800)).appendString("\r\n").appendBuffer(end()));

        assertThat(response.get(TIMEOUT, TimeUnit.SECONDS).status()).isEqualTo(413);
        // the reader does not see the file as complete
        assertThat(readFailure.get(TIMEOUT, TimeUnit.SECONDS)).isInstanceOf(IOException.class)
                .hasMessageContaining("maximum body size of 4096 bytes");
        assertThat(read.get()).isLessThanOrEqualTo(accepted);
    }

    @Test
    void requestLargerThanTheLimitGets413AlsoWhenTheDecoderFailsOnTheSameChunk() throws Exception {
        AtomicReference<StreamingMultipartBody> parts = new AtomicReference<>();
        int port = start(configuration -> configuration.setMaxBodySize(8190L), new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .process(exchange -> parts.set(exchange.getMessage().getBody(StreamingMultipartBody.class)))
                        .split(body()).streaming()
                            .process(exchange -> exchange.getMessage().getBody(InputStream.class).readAllBytes())
                        .end();
            }
        });

        // a form field that is not a file, close to the limit of the body
        HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
        CompletableFuture<Reply> response = reply(request);
        Buffer head = Buffer.buffer("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"field\"\r\n\r\n");
        Buffer first = head.appendString("a".repeat(8000 - head.length()));
        request.write(first);
        await().atMost(TIMEOUT, TimeUnit.SECONDS)
                .until(() -> parts.get() != null && parts.get().bytesReceived() == first.length());
        // goes beyond the limit, with a part that the decoder fails on
        request.end(Buffer.buffer("\r\n").appendBuffer(fileHead("other", "b.txt", "text/plain; charset=not valid"))
                .appendString("x".repeat(256)).appendString("\r\n").appendBuffer(end()));

        assertThat(response.get(TIMEOUT, TimeUnit.SECONDS).status()).isEqualTo(413);
    }

    @Test
    void manyEmptyFilesKeepTheReceivedPartsBounded() throws Exception {
        CountDownLatch firstPart = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<StreamingMultipartBody> parts = new AtomicReference<>();
        AtomicInteger received = new AtomicInteger();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .process(exchange -> parts.set(exchange.getMessage().getBody(StreamingMultipartBody.class)))
                        .split(body()).streaming()
                        .process(exchange -> {
                            firstPart.countDown();
                            assertThat(release.await(TIMEOUT, TimeUnit.SECONDS)).isTrue();
                            exchange.getMessage().getBody(InputStream.class).readAllBytes();
                            received.incrementAndGet();
                        })
                        .end();
            }
        });

        Buffer body = Buffer.buffer();
        for (int i = 0; i < 200; i++) {
            body.appendBuffer(fileHead("file" + i, "f" + i + ".txt", "text/plain")).appendString("\r\n");
        }
        body.appendBuffer(end());
        HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
        CompletableFuture<Reply> response = reply(request);
        request.end(body);

        // the request is paused between its chunks (of at most 8 KiB), so the parts of one more chunk can be received
        int partLength = fileHead("file100", "f100.txt", "text/plain").length() + 2;
        int maxQueuedParts = StreamingMultipartBody.MAX_QUEUED_PARTS + 8192 / partLength + 1;

        // the route holds the first part, so the empty parts that follow pause the request, although they have no data
        assertThat(firstPart.await(TIMEOUT, TimeUnit.SECONDS)).isTrue();
        await().atMost(TIMEOUT, TimeUnit.SECONDS).until(() -> parts.get().pauses() > 0);
        assertThat(parts.get().maxQueuedParts()).isLessThanOrEqualTo(maxQueuedParts);
        release.countDown();

        assertThat(response.get(TIMEOUT, TimeUnit.SECONDS).status()).isEqualTo(204);
        assertThat(received).hasValue(200);
        assertThat(parts.get().maxQueuedParts()).isLessThanOrEqualTo(maxQueuedParts);
    }

    @Test
    void partWithACharsetThatIsNotCompatibleWithAsciiEndsAtItsDelimiter() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .split(body()).streaming()
                            .process(exchange -> received.add(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE) + " "
                                                              + exchange.getMessage().getBody(String.class)))
                        .end();
            }
        });

        // the delimiter is in ASCII, whatever the charset of the part, so it is not looked for in UTF-16
        Buffer body = fileHead("file", "a.txt", "text/plain; charset=UTF-16LE")
                .appendBuffer(Buffer.buffer("ab", "UTF-16LE")).appendString("\r\n")
                .appendBuffer(fileHead("other", "b.txt", "text/plain")).appendString("x".repeat(8192)).appendString("\r\n")
                .appendBuffer(end());
        Reply response = send(open(client(HttpVersion.HTTP_1_1), port, "/upload"), body);

        assertThat(response.status()).isEqualTo(204);
        assertThat(received).containsExactly("text/plain; charset=UTF-16LE ab", "text/plain " + "x".repeat(8192));
    }

    @Test
    void partsOfAChunkThatTheDecoderFailsOnAreNotGivenToTheRoute() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        CountDownLatch routeDone = new CountDownLatch(1);
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .onCompletion().process(exchange -> routeDone.countDown()).end()
                        .split(body()).streaming()
                            .process(exchange -> received.add(new String(
                                    exchange.getMessage().getBody(InputStream.class).readAllBytes(), StandardCharsets.UTF_8)))
                        .end();
            }
        });

        // the decoder fails on the charset of the second part, after the whole first file, in the same DATA frame
        Reply response = send(http2(port), malformedCharsetBody());

        assertThat(response.status()).isEqualTo(400);
        assertThat(routeDone.await(TIMEOUT, TimeUnit.SECONDS)).isTrue();
        assertThat(received).isEmpty();
    }

    @Test
    void partsOfAFrameThatTheDecoderFailsOnAreNotGivenToTheRouteWhenMoreFramesFollow() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        CountDownLatch routeDone = new CountDownLatch(1);
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .onCompletion().process(exchange -> routeDone.countDown()).end()
                        .split(body()).streaming()
                            .process(exchange -> received.add(new String(
                                    exchange.getMessage().getBody(InputStream.class).readAllBytes(), StandardCharsets.UTF_8)))
                        .end();
            }
        });

        // the first DATA frame has a whole file, then a part header that the decoder fails on; the second the rest
        HttpClientRequest request = http2(port);
        CompletableFuture<Reply> response = reply(request);
        request.write(fileHead("file", "a.txt", "text/plain").appendString("Hello\r\n--" + BOUNDARY
                                                                           + "\r\nContent-Type: multipart/mixed\r\n"));
        request.end(Buffer.buffer("Content-Disposition: form-data; name=\"other\"\r\n\r\nx\r\n").appendBuffer(end()));

        assertThat(response.get(TIMEOUT, TimeUnit.SECONDS).status()).isEqualTo(400);
        assertThat(routeDone.await(TIMEOUT, TimeUnit.SECONDS)).isTrue();
        assertThat(received).isEmpty();
    }

    @Test
    @ResourceLock("VertxStubOAuthTokenValidationFactory")
    void decoderFailureOnARequestReceivedWhileItIsAuthenticatedFailsTheReader() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        CountDownLatch routeDone = new CountDownLatch(1);
        VertxStubOAuthTokenValidationFactory.validating = new CountDownLatch(1);
        VertxStubOAuthTokenValidationFactory.release = new CountDownLatch(1);
        try {
            int port = start(new RouteBuilder() {
                @Override
                public void configure() {
                    from("platform-http:/secure?useStreaming=true&oauthProfile=myprofile")
                            .onCompletion().process(exchange -> routeDone.countDown()).end()
                            .split(body()).streaming()
                                .process(exchange -> received.add(new String(
                                        exchange.getMessage().getBody(InputStream.class).readAllBytes(),
                                        StandardCharsets.UTF_8)))
                            .end();
                }
            });

            // the request is paused while its token is validated, so the whole body waits to be decoded
            HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/secure");
            request.putHeader(HttpHeaders.AUTHORIZATION, "Bearer held-token");
            CompletableFuture<Reply> response = reply(request);
            result(request.end(malformedCharsetBody()));
            assertThat(VertxStubOAuthTokenValidationFactory.validating.await(TIMEOUT, TimeUnit.SECONDS)).isTrue();
            VertxStubOAuthTokenValidationFactory.release.countDown();

            assertThat(response.get(TIMEOUT, TimeUnit.SECONDS).status()).isEqualTo(400);
            assertThat(routeDone.await(TIMEOUT, TimeUnit.SECONDS)).isTrue();
            assertThat(received).isEmpty();
        } finally {
            VertxStubOAuthTokenValidationFactory.release.countDown();
        }
    }

    @Test
    void formFieldWithACharsetThatIsNotCompatibleWithAsciiDoesNotHideTheFilesAfterIt() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        CountDownLatch routeDone = new CountDownLatch(1);
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .onCompletion().process(exchange -> routeDone.countDown()).end()
                        .split(body()).streaming()
                            .process(exchange -> received.add(new String(
                                    exchange.getMessage().getBody(InputStream.class).readAllBytes(), StandardCharsets.UTF_8)))
                        .end();
            }
        });

        // the delimiter is in ASCII, whatever the charset of the field, so it is not looked for in UTF-16
        Buffer body = Buffer.buffer("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"field\"\r\n"
                                    + "Content-Type: text/plain; charset=UTF-16LE\r\n\r\n")
                .appendBuffer(Buffer.buffer("ab", "UTF-16LE")).appendString("\r\n")
                .appendBuffer(twoParts());
        Reply response = send(open(client(HttpVersion.HTTP_1_1), port, "/upload"), body);

        assertThat(response.status()).isEqualTo(204);
        assertThat(routeDone.await(TIMEOUT, TimeUnit.SECONDS)).isTrue();
        assertThat(received).containsExactly("first", "second");
    }

    @Test
    void requestLargerThanTheLimitGets413AlsoWhenAFileHasACharsetThatIsNotCompatibleWithAscii() throws Exception {
        int port = start(configuration -> configuration.setMaxBodySize(200L), new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .split(body()).streaming()
                            .process(exchange -> exchange.getMessage().getBody(InputStream.class).readAllBytes())
                        .end();
            }
        });

        Buffer body = fileHead("file", "a.txt", "text/plain; charset=UTF-16LE")
                .appendBuffer(Buffer.buffer("ab", "UTF-16LE")).appendString("\r\n")
                .appendBuffer(twoParts());
        Reply response = send(open(client(HttpVersion.HTTP_1_1), port, "/upload"), body);

        assertThat(response.status()).isEqualTo(413);
    }

    @Test
    void requestLargerThanTheLimitGets413AlsoWhenTheDecoderFailsOnItOverHttp2() throws Exception {
        int port = start(configuration -> configuration.setMaxBodySize(200L), new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .split(body()).streaming()
                            .process(exchange -> exchange.getMessage().getBody(InputStream.class).readAllBytes())
                        .end();
            }
        });

        Buffer body = malformedCharsetBody();
        assertThat(body.length()).isGreaterThan(200);
        Reply response = send(http2(port), body);

        assertThat(response.status()).isEqualTo(413);
    }

    @Test
    void quotedBoundaryKeepsItsLeadingSpace() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .split(body()).streaming()
                            .process(exchange -> received.add(new String(
                                    exchange.getMessage().getBody(InputStream.class).readAllBytes(), StandardCharsets.UTF_8)))
                        .end();
            }
        });

        // a boundary can start with a space (RFC 2046), which must then be quoted
        String boundary = " spaced-boundary";
        HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
        request.putHeader(HttpHeaders.CONTENT_TYPE, "multipart/form-data; boundary=\"" + boundary + "\"");
        Buffer body = Buffer.buffer("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.txt\""
                                    + "\r\nContent-Type: text/plain\r\n\r\nfirst\r\n--" + boundary + "--\r\n");
        Reply response = send(request, body);

        assertThat(response.status()).isEqualTo(204);
        assertThat(received).containsExactly("first");
    }

    @Test
    void emptyHttp2DataFrameAfterACarriageReturnDoesNotMakeItData() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        AtomicReference<StreamingMultipartBody> parts = new AtomicReference<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .process(exchange -> parts.set(exchange.getMessage().getBody(StreamingMultipartBody.class)))
                        .split(body()).streaming()
                            .process(exchange -> received.add(new String(
                                    exchange.getMessage().getBody(InputStream.class).readAllBytes(), StandardCharsets.UTF_8)))
                        .end();
            }
        });

        HttpClientRequest request = http2(port);
        CompletableFuture<Reply> response = reply(request);
        Buffer first = fileHead("file", "a.txt", "text/plain").appendString("aaa\r");
        request.write(first);
        await().atMost(TIMEOUT, TimeUnit.SECONDS)
                .until(() -> parts.get() != null && parts.get().bytesReceived() == first.length());
        // an empty DATA frame between the CR and the LF of the delimiter
        result(request.writeCustomFrame(0, 0, Buffer.buffer()));
        request.end("\n--" + BOUNDARY + "--\r\n");

        assertThat(response.get(TIMEOUT, TimeUnit.SECONDS).status()).isEqualTo(204);
        assertThat(received).containsExactly("aaa");
    }

    @Test
    void requestPausedByAnEarlierHandlerIsRead() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .split(body()).streaming()
                            .process(exchange -> received.add(new String(
                                    exchange.getMessage().getBody(InputStream.class).readAllBytes(), StandardCharsets.UTF_8)))
                        .end();
            }
        });
        // a handler that hands the request over paused
        VertxPlatformHttpRouter.lookup(context, VertxPlatformHttpRouter.PLATFORM_HTTP_ROUTER_NAME_ZERO)
                .route().order(-1).handler(ctx -> {
                    ctx.request().pause();
                    ctx.next();
                });

        Reply response = send(open(client(HttpVersion.HTTP_1_1), port, "/upload"), twoParts());

        assertThat(response.status()).isEqualTo(204);
        assertThat(received).containsExactly("first", "second");
    }

    @Test
    void requestThatDoesNotEndWithItsClosingBoundaryGets400() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .split(body()).streaming()
                            .process(exchange -> received.add(new String(
                                    exchange.getMessage().getBody(InputStream.class).readAllBytes(), StandardCharsets.UTF_8)))
                        .end();
            }
        });

        // a whole file, then the start of the headers of the next part
        Buffer truncated = fileHead("file", "a.txt", "text/plain").appendString("Hello\r\n--" + BOUNDARY
                                                                                + "\r\nContent-Disposition: form-da");
        assertThat(send(open(client(HttpVersion.HTTP_1_1), port, "/upload"), truncated).status()).isEqualTo(400);
        // a body with another boundary than the one of its Content-Type
        HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
        request.putHeader(HttpHeaders.CONTENT_TYPE, "multipart/form-data; boundary=other");
        assertThat(send(request, twoParts()).status()).isEqualTo(400);
        // ends with its closing boundary, without a line break after it
        Buffer complete = fileHead("file", "b.txt", "text/plain").appendString("World\r\n--" + BOUNDARY + "--");
        assertThat(send(open(client(HttpVersion.HTTP_1_1), port, "/upload"), complete).status()).isEqualTo(204);
        assertThat(received).endsWith("World");
    }

    @Test
    void fileBeyondTheMaximumNumberOfFormFieldsIsNotGivenToTheRoute() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        CountDownLatch routeDone = new CountDownLatch(1);
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .onCompletion().process(exchange -> routeDone.countDown()).end()
                        .split(body()).streaming()
                            .process(exchange -> received.add(exchange.getMessage().getHeader(
                                    PlatformHttpConstants.PART_NAME, String.class)))
                        .end();
            }
        });

        // 256 form fields, the most that Vert.x accepts by default, then the start of a file
        HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
        CompletableFuture<Reply> response = reply(request);
        Buffer fields = Buffer.buffer();
        for (int i = 0; i < 256; i++) {
            fields.appendBuffer(field("field" + i, "value"));
        }
        request.write(fields.appendBuffer(fileHead("file", "a.txt", "text/plain")).appendString("start of the file"));

        // answered before the client sends the rest of the file
        assertThat(response.get(TIMEOUT, TimeUnit.SECONDS).status()).isEqualTo(400);
        assertThat(routeDone.await(TIMEOUT, TimeUnit.SECONDS)).isTrue();
        assertThat(received).isEmpty();
    }

    @Test
    void contentTypeParametersAreAcceptedInAnyOrderAndQuoted() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .split(body()).streaming()
                            .process(exchange -> received.add(new String(
                                    exchange.getMessage().getBody(InputStream.class).readAllBytes(), StandardCharsets.UTF_8)))
                        .end();
            }
        });

        for (String contentType : List.of(
                "multipart/form-data; charset=UTF-8; boundary=" + BOUNDARY + "; extra=1",
                "multipart/form-data; boundary=" + BOUNDARY + "; charset=\"UTF-8\"",
                "multipart/form-data; boundary=\"" + BOUNDARY + "\"")) {
            received.clear();
            HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
            request.putHeader(HttpHeaders.CONTENT_TYPE, contentType);
            assertThat(send(request, twoParts()).status()).as(contentType).isEqualTo(204);
            assertThat(received).as(contentType).containsExactly("first", "second");
        }
    }

    @Test
    void largeResponseIsWrittenBeforeTheHttp2StreamIsReset() throws Exception {
        String large = "x".repeat(2 * 1024 * 1024);
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                // the parts are not read
                from("platform-http:/upload?useStreaming=true")
                        .setBody(constant(large));
            }
        });

        // the client takes the response within its flow control window of 64 KiB
        HttpClientRequest request = open(client(HttpVersion.HTTP_2), port, "/upload");
        assertThat(request.version()).isEqualTo(HttpVersion.HTTP_2);
        CompletableFuture<Throwable> reset = new CompletableFuture<>();
        request.exceptionHandler(reset::complete);
        CompletableFuture<Reply> response = reply(request);
        request.write(fileHead("file", "a.bin", "application/octet-stream").appendBytes(pattern(0, CHUNK)));

        Reply result = response.get(TIMEOUT, TimeUnit.SECONDS);
        assertThat(result.status()).isEqualTo(200);
        assertThat(result.body()).hasSize(large.length());
        assertThat(reset.get(TIMEOUT, TimeUnit.SECONDS)).isInstanceOfSatisfying(StreamResetException.class,
                e -> assertThat(e.getCode()).isZero());
    }

    @Test
    void mediaTypeIsNotCaseSensitive() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .split(body()).streaming()
                        .process(exchange -> received.add(new String(
                                exchange.getMessage().getBody(InputStream.class).readAllBytes(), StandardCharsets.UTF_8)))
                        .end();
            }
        });

        HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
        request.putHeader(HttpHeaders.CONTENT_TYPE, "Multipart/Form-Data; boundary=" + BOUNDARY);
        Reply response = send(request, twoParts());

        assertThat(response.status()).isEqualTo(204);
        assertThat(received).containsExactly("first", "second");
    }

    @Test
    void multipartRequestWithAContentTypeThatCannotBeDecodedGets400() throws Exception {
        AtomicInteger routeCalls = new AtomicInteger();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .process(exchange -> routeCalls.incrementAndGet());
            }
        });

        for (String contentType : List.of("multipart/form-data", "multipart/form-data; boundary=",
                "multipart/form-data; boundary=\"\"", "multipart/form-data; boundary=" + BOUNDARY + "; charset=nope",
                // the delimiters cannot be found in this charset
                "multipart/form-data; boundary=" + BOUNDARY + "; charset=UTF-16LE")) {
            HttpClientRequest request = open(client(HttpVersion.HTTP_1_1), port, "/upload");
            request.putHeader(HttpHeaders.CONTENT_TYPE, contentType);
            assertThat(send(request, twoParts()).status()).as(contentType).isEqualTo(400);
        }
        assertThat(routeCalls).hasValue(0);
        await().atMost(TIMEOUT, TimeUnit.SECONDS).until(() -> context.getInflightRepository().size() == 0);
    }

    @Test
    void partWithAnotherCharsetThanTheRequestKeepsIt() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .split(body()).streaming()
                        .process(exchange -> received.add(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE) + "|"
                                                          + exchange.getMessage().getBody(String.class)))
                        .end();
            }
        });

        Buffer body = fileHead("file", "a.txt", "text/plain; charset=ISO-8859-1")
                .appendBuffer(Buffer.buffer("H\u00e9llo", "ISO-8859-1")).appendString("\r\n")
                .appendBuffer(fileHead("other", "b.txt", "text/plain")).appendBuffer(Buffer.buffer("H\u00e9llo", "UTF-8"))
                .appendString("\r\n")
                .appendBuffer(end());
        Reply response = send(open(client(HttpVersion.HTTP_1_1), port, "/upload"), body);

        assertThat(response.status()).isEqualTo(204);
        assertThat(received).containsExactly("text/plain; charset=ISO-8859-1|H\u00e9llo", "text/plain|H\u00e9llo");
    }

    @Test
    void streamingIsDisabledForTheExchangeOfTheParts() throws Exception {
        AtomicReference<Object> bodyInDirectRoute = new AtomicReference<>();
        int port = start(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload?useStreaming=true")
                        .split(body()).streaming()
                            .to("direct:store")
                        .end()
                        .setBody(constant("done"));
                // stream caching is on by default, it would read the whole part before this route sees it
                from("direct:store")
                        .process(exchange -> bodyInDirectRoute.set(exchange.getMessage().getBody()))
                        .log(LoggingLevel.DEBUG, "${header.CamelPlatformHttpPartName}");
            }
        });

        Buffer body = fileHead("file", "a.txt", "text/plain").appendString("Hello\r\n").appendBuffer(end());
        Reply response = send(open(client(HttpVersion.HTTP_1_1), port, "/upload"), body);

        assertThat(response.status()).isEqualTo(200);
        assertThat(bodyInDirectRoute.get()).isNotNull().asString().contains("StreamingMultipartBody");
    }

    // helpers

    private int start(RouteBuilder routes) throws Exception {
        return start(null, routes);
    }

    private int start(VertxPlatformHttpEngineTest.ServerConfigurationCustomizer customizer, RouteBuilder routes)
            throws Exception {
        context = VertxPlatformHttpEngineTest.createCamelContext(0, customizer);
        context.addRoutes(routes);
        context.start();
        return context.hasService(VertxPlatformHttpServer.class).getPort();
    }

    private HttpClient client(HttpVersion version) {
        HttpClientOptions options = new HttpClientOptions().setProtocolVersion(version);
        if (version == HttpVersion.HTTP_2) {
            // HTTP/2 over cleartext, with prior knowledge
            options.setHttp2ClearTextUpgrade(false);
        }
        return clientVertx.createHttpClient(options);
    }

    private static HttpClientRequest open(HttpClient client, int port, String uri) throws Exception {
        HttpClientRequest request = result(client.request(new RequestOptions()
                .setMethod(HttpMethod.POST).setHost("localhost").setPort(port).setURI(uri)));
        request.putHeader(HttpHeaders.CONTENT_TYPE, "multipart/form-data; boundary=" + BOUNDARY);
        request.setChunked(true);
        return request;
    }

    private Throwable onEventLoop(ThrowingCall call) throws Exception {
        CompletableFuture<Throwable> result = new CompletableFuture<>();
        eventLoop.runOnContext(v -> {
            assertThat(Context.isOnEventLoopThread()).isTrue();
            try {
                call.call();
                result.complete(null);
            } catch (Throwable e) {
                result.complete(e);
            }
        });
        return result.get(TIMEOUT, TimeUnit.SECONDS);
    }

    /**
     * Writes the pattern from the offset 0 with the back pressure of the request, on the context of the client.
     */
    private CompletableFuture<Void> writePattern(
            HttpClientRequest request, long total, AtomicLong written, AtomicBoolean blocked) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        eventLoop.runOnContext(v -> writeMore(request, total, written, blocked, done));
        return done;
    }

    private void writeMore(
            HttpClientRequest request, long total, AtomicLong written, AtomicBoolean blocked, CompletableFuture<Void> done) {
        while (written.get() < total) {
            if (request.writeQueueFull()) {
                blocked.set(true);
                request.drainHandler(v -> {
                    blocked.set(false);
                    eventLoop.runOnContext(w -> writeMore(request, total, written, blocked, done));
                });
                return;
            }
            int n = (int) Math.min(CHUNK, total - written.get());
            request.write(Buffer.buffer(pattern(written.get(), n)));
            written.addAndGet(n);
        }
        done.complete(null);
    }

    /**
     * Writes the buffers with the back pressure of the request, on the context of the client.
     */
    private CompletableFuture<Void> writeAll(HttpClientRequest request, Iterator<Buffer> buffers) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        eventLoop.runOnContext(v -> writeNext(request, buffers, done));
        return done;
    }

    private void writeNext(HttpClientRequest request, Iterator<Buffer> buffers, CompletableFuture<Void> done) {
        while (buffers.hasNext()) {
            if (request.writeQueueFull()) {
                request.drainHandler(v -> eventLoop.runOnContext(w -> writeNext(request, buffers, done)));
                return;
            }
            request.write(buffers.next());
        }
        done.complete(null);
    }

    private static Reply send(HttpClientRequest request, Buffer body) throws Exception {
        return result(request.send(body).compose(Reply::of));
    }

    private static CompletableFuture<Reply> reply(HttpClientRequest request) {
        return request.response().compose(Reply::of).toCompletionStage().toCompletableFuture();
    }

    private static <T> T result(Future<T> future) throws Exception {
        return future.toCompletionStage().toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
    }

    private static Buffer fileHead(String name, String fileName, String contentType) {
        return Buffer.buffer("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"" + name + "\"; filename=\""
                             + fileName + "\"\r\nContent-Type: " + contentType + "\r\n\r\n");
    }

    private static Buffer field(String name, String value) {
        return Buffer.buffer("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n"
                             + value + "\r\n");
    }

    /**
     * A whole file, then a part whose charset is not a valid charset name, which the decoder fails on.
     */
    private static Buffer malformedCharsetBody() {
        return fileHead("file", "a.txt", "text/plain").appendString("Hello\r\n")
                .appendBuffer(fileHead("other", "b.txt", "text/plain; charset=not valid")).appendString("x\r\n")
                .appendBuffer(end());
    }

    private HttpClientRequest http2(int port) throws Exception {
        HttpClientRequest request = open(client(HttpVersion.HTTP_2), port, "/upload");
        assertThat(request.version()).isEqualTo(HttpVersion.HTTP_2);
        return request;
    }

    private static Buffer end() {
        return Buffer.buffer("--" + BOUNDARY + "--\r\n");
    }

    private static Buffer twoParts() {
        return Buffer.buffer()
                .appendBuffer(fileHead("first", "first.txt", "text/plain")).appendString("first\r\n")
                .appendBuffer(fileHead("second", "second.txt", "text/plain")).appendString("second\r\n")
                .appendBuffer(end());
    }

    private static byte patternByte(long offset) {
        return (byte) (offset * 31 + (offset >>> 13));
    }

    private static byte[] pattern(long offset, int length) {
        byte[] bytes = new byte[length];
        for (int i = 0; i < length; i++) {
            bytes[i] = patternByte(offset + i);
        }
        return bytes;
    }

    /**
     * Reads the stream to its end, checking that it has the pattern from the offset, and returns the bytes read.
     */
    private static long verifyPattern(InputStream in, long offset) throws IOException {
        return verifyPattern(in, offset, new AtomicLong());
    }

    /**
     * Same as {@link #verifyPattern(InputStream, long)}, counting the bytes read in the given counter as they are read.
     */
    private static long verifyPattern(InputStream in, long offset, AtomicLong read) throws IOException {
        byte[] buffer = new byte[8192];
        long position = offset;
        int n;
        while ((n = in.read(buffer)) != -1) {
            for (int i = 0; i < n; i++) {
                if (buffer[i] != patternByte(position + i)) {
                    throw new AssertionError("Unexpected byte at offset " + (position + i));
                }
            }
            position += n;
            read.addAndGet(n);
        }
        return position - offset;
    }

    /**
     * A response with its body, which is read as soon as the response arrives, on the context of the client.
     */
    private record Reply(int status, MultiMap headers, String body) {
        static Future<Reply> of(HttpClientResponse response) {
            return response.body().map(body -> new Reply(response.statusCode(), response.headers(), body.toString()));
        }
    }

    @FunctionalInterface
    private interface ThrowingCall {
        void call() throws Exception;
    }

    private static final class RecordingHandler implements ExceptionHandler {
        private final List<Throwable> failures;

        RecordingHandler(List<Throwable> failures) {
            this.failures = failures;
        }

        @Override
        public void handleException(Throwable exception) {
            failures.add(exception);
        }

        @Override
        public void handleException(String message, Throwable exception) {
            failures.add(exception);
        }

        @Override
        public void handleException(String message, Exchange exchange, Throwable exception) {
            failures.add(exception);
        }
    }
}
