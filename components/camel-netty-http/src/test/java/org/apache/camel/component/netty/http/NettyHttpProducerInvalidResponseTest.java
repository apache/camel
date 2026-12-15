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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import io.netty.handler.codec.TooLongFrameException;
import org.apache.camel.CamelExchangeException;
import org.apache.camel.Exchange;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The producer receives responses that the HTTP decoder cannot read. Such a response must fail the exchange instead of
 * looking like a valid one, and the producer must close its connection: the decoder discards everything else received
 * on it, so a request that reuses it would never get its reply. A plain socket server sends the responses, as a
 * netty-http consumer cannot send an invalid one.
 */
public class NettyHttpProducerInvalidResponseTest extends BaseNettyTestSupport {

    private static final String LONG_STATUS_LINE = "HTTP/1.1 200 " + "x".repeat(200) + "\r\nContent-Length: 2\r\n\r\nok";

    private ServerSocket serverSocket;
    private ExecutorService executor;
    private volatile String response;
    private final CountDownLatch connectionClosed = new CountDownLatch(1);

    @BeforeEach
    public void startServer() throws IOException {
        serverSocket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        executor = Executors.newCachedThreadPool();
        executor.execute(() -> {
            while (!serverSocket.isClosed()) {
                try {
                    Socket socket = serverSocket.accept();
                    executor.execute(() -> serve(socket));
                } catch (IOException e) {
                    // the server socket is closed
                }
            }
        });
    }

    @AfterEach
    public void stopServer() throws IOException {
        serverSocket.close();
        executor.shutdownNow();
    }

    @Test
    public void testStatusLineAboveMaxInitialLineLength() throws Exception {
        response = LONG_STATUS_LINE;

        Exchange out = template.request(uri("maxInitialLineLength=64"), exchange -> exchange.getIn().setBody("Hello"));

        CamelExchangeException e = assertInstanceOf(CamelExchangeException.class, out.getException());
        assertInstanceOf(TooLongFrameException.class, e.getCause());
        assertTrue(e.getMessage().contains("maxInitialLineLength"), e.getMessage());
        assertNull(out.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        assertConnectionClosed();
    }

    @Test
    public void testStatusLineWithinMaxInitialLineLength() {
        response = LONG_STATUS_LINE;

        Exchange out = template.request(uri("maxInitialLineLength=4096"), exchange -> exchange.getIn().setBody("Hello"));

        assertNull(out.getException());
        assertEquals(200, out.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        assertEquals("ok", out.getMessage().getBody(String.class));
    }

    /**
     * A chunked body with an invalid chunk must not come back as a 200 OK with a truncated body.
     */
    @Test
    public void testInvalidChunk() throws Exception {
        response = "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n5\r\nhello\r\nzz\r\n";

        Exchange out = template.request(uri(null), exchange -> exchange.getIn().setBody("Hello"));

        assertInstanceOf(CamelExchangeException.class, out.getException());
        assertNull(out.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        assertConnectionClosed();
    }

    /**
     * When the body is streamed, the exchange completes with the headers, so the invalid chunk fails the reading of the
     * body; the connection must still be closed, as it would otherwise go back to the pool of the producer.
     */
    @Test
    public void testInvalidChunkStreamed() throws Exception {
        response = "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n5\r\nhello\r\nzz\r\n";

        Exchange out = template.request(uri("disableStreamCache=true"), exchange -> exchange.getIn().setBody("Hello"));

        assertNull(out.getException());
        InputStream body = out.getMessage().getBody(InputStream.class);
        IOException e = assertThrows(IOException.class, body::readAllBytes);
        assertTrue(e.getMessage().contains("Invalid chunked body"), e.getMessage());
        assertConnectionClosed();
    }

    /**
     * Data that the decoder cannot read after a complete response, while no request waits for a reply, must close the
     * pooled connection, so that the next request does not use it.
     */
    @Test
    public void testInvalidDataAfterResponse() throws Exception {
        response = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nokinvalid data\r\n\r\n";

        Exchange out = template.request(uri(null), exchange -> exchange.getIn().setBody("Hello"));

        assertNull(out.getException());
        assertEquals("ok", out.getMessage().getBody(String.class));
        assertConnectionClosed();
    }

    private String uri(String options) {
        // the request timeout makes a request on a connection that was not closed fail instead of hang
        return "netty-http:http://localhost:" + serverSocket.getLocalPort() + "/test?requestTimeout=10000"
               + (options != null ? "&" + options : "");
    }

    private void assertConnectionClosed() throws InterruptedException {
        assertTrue(connectionClosed.await(20, TimeUnit.SECONDS), "The producer did not close the connection");
    }

    /**
     * Replies to each request on the connection with the response of the test, and records when the producer closes the
     * connection.
     */
    private void serve(Socket socket) {
        try (socket) {
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();
            while (readRequest(in)) {
                out.write(response.getBytes(StandardCharsets.US_ASCII));
                out.flush();
            }
            connectionClosed.countDown();
        } catch (IOException e) {
            // a reset by the producer also closes the connection
            connectionClosed.countDown();
        }
    }

    /**
     * Reads the headers and the body of a request, and returns false when the connection is closed.
     */
    private static boolean readRequest(InputStream in) throws IOException {
        ByteArrayOutputStream headers = new ByteArrayOutputStream();
        int matched = 0;
        while (matched < 4) {
            int b = in.read();
            if (b == -1) {
                return false;
            }
            headers.write(b);
            matched = b == "\r\n\r\n".charAt(matched) ? matched + 1 : (b == '\r' ? 1 : 0);
        }
        int contentLength = 0;
        for (String line : headers.toString(StandardCharsets.US_ASCII).split("\r\n")) {
            if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
                contentLength = Integer.parseInt(line.substring("content-length:".length()).trim());
            }
        }
        return in.readNBytes(contentLength).length == contentLength;
    }

}
