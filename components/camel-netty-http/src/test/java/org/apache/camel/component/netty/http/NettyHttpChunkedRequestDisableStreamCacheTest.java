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
package org.apache.camel.component.netty.http;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.SequenceInputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import io.netty.channel.EventLoopGroup;
import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelExchangeException;
import org.apache.camel.Exchange;
import org.apache.camel.StreamCache;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.netty.http.RawHttpClient.Response;
import org.apache.camel.spi.ExceptionHandler;
import org.apache.camel.support.LoggingExceptionHandler;
import org.apache.camel.test.AvailablePortFinder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.apache.camel.component.netty.http.RawHttpClient.chunkedPost;
import static org.apache.camel.component.netty.http.RawHttpClient.get;
import static org.apache.camel.component.netty.http.RawHttpClient.send;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * With disableStreamCache=true, the server of a netty-http endpoint streams the body of a chunked request to the route.
 * The request is answered whether the route reads the body or not, and whether a route matches or not, and the
 * connection can be used for the next request. The server has one I/O thread, so a request that is not answered would
 * also hold the requests after it.
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class NettyHttpChunkedRequestDisableStreamCacheTest extends BaseNettyTestSupport {

    // 200 chunks of 1000 bytes: more than the server keeps waiting to be read
    private static final int CHUNKS = 200;

    // one I/O thread, kept for the JVM like the shared event loops of BaseNettyTestSupport, so that stopping the
    // servers does not wait for an event loop of their own
    private static final EventLoopGroup WORKER_GROUP
            = new SharedEventLoopGroup(1, "NettyTestChunkedRequestWorker");

    private volatile InputStream responseBody;
    private final AtomicReference<Throwable> reportedFailure = new AtomicReference<>();

    @BindToRegistry("streamErrors")
    public ExceptionHandler streamErrors() {
        return new LoggingExceptionHandler(context, getClass()) {
            @Override
            public void handleException(String message, Exchange exchange, Throwable exception) {
                reportedFailure.compareAndSet(null, exception);
            }
        };
    }

    @RegisterExtension
    AvailablePortFinder.Port port2 = AvailablePortFinder.find();

    @Test
    void testChunkedRequestRouteReadsBody() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:read");
        mock.expectedMessageCount(2);
        mock.allMessages().header("streamed").isEqualTo(true);

        try (RawHttpClient client = new RawHttpClient(getPort())) {
            // two requests on the same connection
            for (int i = 0; i < 2; i++) {
                Response response = client.send(chunkedPost("/read", CHUNKS));
                assertEquals("HTTP/1.1 200 OK", response.status());
                assertEquals(String.valueOf(CHUNKS * 1000), response.body());
            }
        }

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void testChunkedRequestRouteDoesNotReadBody() throws Exception {
        try (RawHttpClient client = new RawHttpClient(getPort())) {
            Response response = client.send(chunkedPost("/noread", CHUNKS));
            assertEquals("HTTP/1.1 200 OK", response.status());
            assertEquals("ok", response.body());

            // the rest of the body is discarded, and the next request on the connection is answered
            assertEquals("HTTP/1.1 200 OK", client.send(get("/hello")).status());
        }

        assertEquals("HTTP/1.1 200 OK", send(getPort(), get("/hello")).status());
    }

    @Test
    void testChunkedRequestBodySentBack() throws Exception {
        try (RawHttpClient client = new RawHttpClient(getPort())) {
            // two requests on the same connection
            for (int i = 0; i < 2; i++) {
                Response response = client.send(chunkedPost("/echo", "Hello ", "World"));
                assertEquals("HTTP/1.1 200 OK", response.status());
                assertEquals("Hello World", response.body());
            }
        }
    }

    @Test
    void testChunkedRequestBodySentBackInAnotherStream() throws Exception {
        try (RawHttpClient client = new RawHttpClient(getPort())) {
            // two requests on the same connection
            for (int i = 0; i < 2; i++) {
                Response response = client.send(chunkedPost("/wrap", "Hello ", "World"));
                assertEquals("HTTP/1.1 200 OK", response.status());
                assertEquals("Hello World", response.body());
            }
        }
    }

    @Test
    void testStreamedReplyCompletesBeforeConnectionCloses() throws Exception {
        try (RawHttpClient client = new RawHttpClient(getPort())) {
            Response response = client.send("GET /stream HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n");
            assertEquals("HTTP/1.1 200 OK", response.status());
            assertEquals("chunked", response.headers().get("transfer-encoding"));
            assertEquals("close", response.headers().get("connection"));
            assertEquals("streamed", response.body());
            assertTrue(client.awaitClose(RawHttpClient.TIMEOUT));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void testFailedStreamedReplyClosesKeepAliveConnection(boolean sendPrefix) throws Exception {
        IOException readFailure = new IOException("Cannot read the response body");
        InputStream failing = new InputStream() {
            @Override
            public int read() throws IOException {
                throw readFailure;
            }
        };
        byte[] prefix = "partial response".repeat(sendPrefix ? 2048 : 0).getBytes(StandardCharsets.US_ASCII);
        responseBody = new SequenceInputStream(new ByteArrayInputStream(prefix), failing);

        try (Socket socket = new Socket("localhost", getPort())) {
            socket.setSoTimeout(10000);
            socket.getOutputStream().write(get("/fail-stream").getBytes(StandardCharsets.US_ASCII));
            String reply = new String(socket.getInputStream().readAllBytes(), StandardCharsets.US_ASCII);
            assertTrue(reply.startsWith("HTTP/1.1 200 OK\r\n"));
            String[] parts = reply.split("\r\n\r\n", 2);
            assertEquals(2, parts.length);
            if (sendPrefix) {
                assertTrue(parts[1].contains("partial response"));
                assertFalse(parts[1].endsWith("\r\n0\r\n\r\n"));
            } else {
                assertEquals("", parts[1]);
            }
        }
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
            CamelExchangeException reported = assertInstanceOf(CamelExchangeException.class, reportedFailure.get());
            assertSame(readFailure, reported.getCause());
        });
    }

    @Test
    void testClientResetDuringStreamedReplyReachesExceptionHandler() throws Exception {
        responseBody = new InputStream() {
            @Override
            public int read() {
                return 'x';
            }
        };
        try (Socket socket = new Socket("localhost", getPort())) {
            socket.setSoTimeout(10000);
            socket.getOutputStream().write(get("/fail-stream").getBytes(StandardCharsets.US_ASCII));
            BufferedReader reply
                    = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            assertEquals("HTTP/1.1 200 OK", reply.readLine());
            String header;
            do {
                header = reply.readLine();
                assertNotNull(header);
            } while (!header.isEmpty());
            assertTrue(Integer.parseInt(reply.readLine(), 16) > 0);
            assertEquals('x', reply.read());
            socket.setSoLinger(true, 0);
        }
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
            CamelExchangeException reported = assertInstanceOf(CamelExchangeException.class, reportedFailure.get());
            assertInstanceOf(IOException.class, reported.getCause());
        });
    }

    @Test
    void testChunkedRequestStreamedReplyWithoutReadingBody() throws Exception {
        try (RawHttpClient client = new RawHttpClient(getPort())) {
            Response response = client.send(chunkedPost("/stream", CHUNKS));
            assertEquals("HTTP/1.1 200 OK", response.status());
            assertEquals("streamed", response.body());

            // the rest of the body is discarded once the reply is written, and the next request on the connection is
            // answered
            assertEquals("HTTP/1.1 200 OK", client.send(get("/hello")).status());
        }
    }

    @Test
    void testChunkedRequestBodySentBackBeforeReceived() throws Exception {
        try (RawHttpClient client = new RawHttpClient(getPort())) {
            // only the first chunk is sent: the reply cannot wait for the rest of the body on the I/O thread that
            // receives it, so the reply fails, and the connection is closed instead of waiting for the rest
            assertTrue(client.sendAndAwaitClose(
                    "POST /echo HTTP/1.1\r\nHost: localhost\r\nTransfer-Encoding: chunked\r\n\r\n6\r\nHello \r\n"));
        }

        assertEquals("HTTP/1.1 200 OK", send(getPort(), get("/hello")).status());
    }

    @Test
    void testChunkedRequestRouteFailsWithoutReadingBody() throws Exception {
        try (RawHttpClient client = new RawHttpClient(getPort())) {
            assertEquals("HTTP/1.1 500 Internal Server Error", client.send(chunkedPost("/fail", CHUNKS)).status());

            // the rest of the body is discarded, and the next request on the connection is answered
            assertEquals("HTTP/1.1 200 OK", client.send(get("/hello")).status());
        }
    }

    @Test
    void testChunkedRequestUnknownPath() throws Exception {
        assertEquals("HTTP/1.1 404 Not Found", send(getPort(), chunkedPost("/unknown", 4)).status());

        assertEquals("HTTP/1.1 200 OK", send(getPort(), get("/hello")).status());
    }

    @Test
    void testChunkedRequestWithoutExecutorService() throws Exception {
        Response response = send(port2.getPort(), chunkedPost("/read", 4));
        assertEquals("HTTP/1.1 200 OK", response.status());
        assertEquals("4000", response.body());

        assertEquals("HTTP/1.1 200 OK", send(port2.getPort(), get("/hello")).status());
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        // the servers must have one I/O thread
        context.getComponent("netty-http", NettyHttpComponent.class).getConfiguration().setWorkerGroup(WORKER_GROUP);
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                String options = "?disableStreamCache=true";

                // the routes do not use stream caching, which would read the body before the route
                from("netty-http:http://localhost:" + getPort() + "/read" + options)
                        .streamCache(false)
                        .process(e -> e.getMessage().setHeader("streamed",
                                e.getMessage().getBody() instanceof InputStream
                                        && !(e.getMessage().getBody() instanceof StreamCache)))
                        .to("mock:read")
                        .convertBodyTo(String.class)
                        .setBody(simple("${body.length()}"));

                from("netty-http:http://localhost:" + getPort() + "/noread" + options)
                        .streamCache(false)
                        .transform().constant("ok");

                // the reply sends the body back as it was received
                from("netty-http:http://localhost:" + getPort() + "/echo" + options)
                        .streamCache(false)
                        .log("Sending the body back");

                // the reply sends the body back in another stream
                from("netty-http:http://localhost:" + getPort() + "/wrap" + options)
                        .streamCache(false)
                        .process(e -> e.getMessage().setBody(
                                new BufferedInputStream(e.getMessage().getBody(InputStream.class))));

                // the reply is streamed, and the route does not read the body
                from("netty-http:http://localhost:" + getPort() + "/stream" + options)
                        .streamCache(false)
                        .process(e -> e.getMessage().setBody(
                                new ByteArrayInputStream("streamed".getBytes(StandardCharsets.UTF_8))));

                from("netty-http:http://localhost:" + getPort() + "/fail" + options)
                        .streamCache(false)
                        .throwException(new IllegalStateException("Forced"));

                from("netty-http:http://localhost:" + getPort() + "/fail-stream" + options + "&exceptionHandler=#streamErrors")
                        .streamCache(false)
                        .process(e -> e.getMessage().setBody(responseBody));

                from("netty-http:http://localhost:" + getPort() + "/hello" + options)
                        .transform().constant("hello");

                // the routes run on the I/O thread
                String noExecutor = options + "&usingExecutorService=false";

                from("netty-http:http://localhost:" + port2.getPort() + "/read" + noExecutor)
                        .convertBodyTo(String.class)
                        .setBody(simple("${body.length()}"));

                from("netty-http:http://localhost:" + port2.getPort() + "/hello" + noExecutor)
                        .transform().constant("hello");
            }
        };
    }
}
