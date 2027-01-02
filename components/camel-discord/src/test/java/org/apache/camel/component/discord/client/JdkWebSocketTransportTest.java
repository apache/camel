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
package org.apache.camel.component.discord.client;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdkWebSocketTransportTest {

    private static final long WAIT = 20;
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private final Events events = new Events();
    private RawWebSocketServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = new RawWebSocketServer();
    }

    @AfterEach
    void stopServer() throws Exception {
        if (events.connection != null) {
            events.connection.abort();
        }
        server.close();
    }

    @Test
    void onOpenComesBeforeTheFirstMessage() throws Exception {
        server.greet("hello");

        CompletableFuture<Void> connecting = new JdkWebSocketTransport(HTTP).connect(server.uri(), events);

        assertThat(connecting).succeedsWithin(WAIT, TimeUnit.SECONDS);
        assertThat(events.next()).isEqualTo("open");
        assertThat(events.next()).isEqualTo("text:hello");
    }

    @Test
    void joinsAFragmentedMessage() throws Exception {
        RawWebSocketServer.Peer peer = open();
        String message = "0123456789".repeat(4000);

        peer.sendText(message, 5);
        // 6 bytes in 6 frames: both characters are cut
        peer.sendText("é😀", 6);

        assertThat(events.next()).isEqualTo("text:" + message);
        assertThat(events.next()).isEqualTo("text:é😀");
    }

    @Test
    void deliversManyMessagesInOrder() throws Exception {
        RawWebSocketServer.Peer peer = open();

        IntStream.range(0, 500).forEach(i -> peer.sendText("message " + i));

        for (int i = 0; i < 500; i++) {
            assertThat(events.next()).isEqualTo("text:message " + i);
        }
    }

    @Test
    void sendsDoNotOverlap() throws Exception {
        server.holdReading();
        RawWebSocketServer.Peer peer = open();
        // more than the socket buffers hold, so that sends are pending when the next ones are asked for
        List<String> messages = IntStream.range(0, 200).mapToObj(i -> i + ":" + "x".repeat(100_000)).toList();

        messages.forEach(events.connection::sendText);
        peer.startReading();

        // one at a time, to fail at the first one that is missing
        for (String message : messages) {
            assertThat(peer.pollText(WAIT, TimeUnit.SECONDS)).isEqualTo(message);
        }
    }

    @Test
    void reportsTheCloseCode() throws Exception {
        RawWebSocketServer.Peer peer = open();

        peer.sendClose(4014, "Disallowed intent(s).");

        assertThat(events.next()).isEqualTo("closed:4014:Disallowed intent(s).");
    }

    @Test
    void aDroppedSocketIsReportedOnce() throws Exception {
        RawWebSocketServer.Peer peer = open();

        peer.drop();

        assertThat(events.next()).startsWith("closed:-1:");
        // a send on the dead connection must not report it again
        events.connection.sendText("too late");
        events.assertNothingMore();
    }

    @Test
    void sendsTheCloseAfterTheQueuedMessages() throws Exception {
        server.holdReading();
        // long, so that the close cannot time out during the transfer
        RawWebSocketServer.Peer peer = open(Duration.ofMinutes(1));
        // more than the socket buffers hold, so that it is still pending at the close
        String large = "x".repeat(20_000_000);

        events.connection.sendText(large);
        events.connection.sendText("last");
        events.connection.close(4000, "bye");
        peer.startReading();

        assertThat(peer.pollText(WAIT, TimeUnit.SECONDS)).isEqualTo(large);
        assertThat(peer.pollText(WAIT, TimeUnit.SECONDS)).isEqualTo("last");
        assertThat(peer.pollCloseCode(WAIT, TimeUnit.SECONDS)).isEqualTo(4000);
        assertThat(events.next()).isEqualTo("closed:4000:bye");
    }

    @Test
    void aCloseThatTheServerDoesNotFinishEndsInAnAbort() throws Exception {
        server.ignoreClose();
        RawWebSocketServer.Peer peer = open(Duration.ofMillis(200));

        events.connection.close(1000, "");

        assertThat(peer.pollCloseCode(WAIT, TimeUnit.SECONDS)).isEqualTo(1000);
        assertThat(peer.awaitDisconnect(WAIT, TimeUnit.SECONDS)).isTrue();
        assertThat(events.next()).isEqualTo("closed:-1:");
        events.assertNothingMore();
    }

    @Test
    void repeatedClosesAreQuiet() throws Exception {
        server.ignoreClose();
        // long, so that only the abort can end the connection
        RawWebSocketServer.Peer peer = open(Duration.ofMinutes(1));

        events.connection.close(4000, "");
        events.connection.close(4001, "");
        events.connection.sendText("after the close");

        assertThat(peer.pollCloseCode(WAIT, TimeUnit.SECONDS)).isEqualTo(4000);
        // an abort does not wait for the close to finish
        events.connection.abort();
        events.connection.abort();
        assertThat(peer.awaitDisconnect(WAIT, TimeUnit.SECONDS)).isTrue();
        assertThat(peer.pollCloseCode(0, TimeUnit.SECONDS)).isNull();
        assertThat(peer.pollText(0, TimeUnit.SECONDS)).isNull();
        events.assertNothingMore();
    }

    @Test
    void aSocketStillSendingAfterTheCloseOfTheServerIsAborted() throws Exception {
        assertReleased(closedByServerWhileSending(Duration.ofMillis(200)));
        events.assertNothingMore();
    }

    @Test
    void abortEndsTheSocketAfterTheCloseOfTheServer() throws Exception {
        RawWebSocketServer.Peer peer = closedByServerWhileSending(Duration.ofMinutes(1));

        events.connection.abort();

        assertReleased(peer);
        events.assertNothingMore();
    }

    @Test
    void abortReportsAtMostOneClose() throws Exception {
        RawWebSocketServer.Peer peer = open();

        events.connection.abort();
        events.connection.abort();
        events.connection.close(1000, "");
        events.connection.sendText("after the abort");

        assertThat(peer.awaitDisconnect(WAIT, TimeUnit.SECONDS)).isTrue();
        assertThat(peer.pollCloseCode(0, TimeUnit.SECONDS)).isNull();
        assertThat(peer.pollText(0, TimeUnit.SECONDS)).isNull();
        events.assertNothingMore();
    }

    @Test
    void aListenerThatThrowsKeepsReceiving() throws Exception {
        events.failing = true;
        RawWebSocketServer.Peer peer = open();

        peer.sendText("one");
        peer.sendText("two");
        peer.sendClose(4000, "");

        assertThat(events.next()).isEqualTo("text:one");
        assertThat(events.next()).isEqualTo("text:two");
        assertThat(events.next()).isEqualTo("closed:4000:");
    }

    @Test
    void anInvalidUriFailsTheFutureWithoutRepeatingIt() {
        URI uri = URI.create(server.uri() + "?secret=1#fragment");

        CompletableFuture<Void> connecting = new JdkWebSocketTransport(HTTP).connect(uri, events);

        assertThatThrownBy(() -> connecting.get(WAIT, TimeUnit.SECONDS))
                .hasCauseInstanceOf(IllegalArgumentException.class)
                .satisfies(failure -> assertThat(Stream.iterate(failure, Objects::nonNull, Throwable::getCause))
                        .noneMatch(cause -> String.valueOf(cause.getMessage()).contains("secret")));
    }

    @Test
    void aRejectedOrRefusedHandshakeFailsTheFuture() throws Exception {
        URI uri = server.uri();
        server.reject();
        assertConnectFails(uri);

        server.close();
        assertConnectFails(uri);
        events.assertNothingMore();
    }

    // the cases below need a socket that fails or delivers on demand, which a server cannot bring about

    @Test
    void aFailedSendLosesTheConnectionOnce() throws Exception {
        WebSocket socket = mock(WebSocket.class);
        CompletableFuture<WebSocket> first = new CompletableFuture<>();
        when(socket.sendText(any(), anyBoolean())).thenReturn(first);
        openOn(socket);
        // the first abort waits, so that the second failure is handled while the first one still is
        CountDownLatch aborts = new CountDownLatch(2);
        doAnswer(call -> {
            aborts.countDown();
            return aborts.await(1, TimeUnit.SECONDS);
        }).when(socket).abort();

        events.connection.sendText("one");
        events.connection.sendText("two");
        // the second waits for the first
        verify(socket).sendText(any(), anyBoolean());

        first.completeExceptionally(new IOException("broken"));

        assertThat(events.next()).isEqualTo("closed:-1:Sending a message failed");
        verify(socket).abort();
        verify(socket).sendText(any(), anyBoolean());
        events.assertNothingMore();
    }

    @Test
    void nothingIsReportedAfterAnAbortOrAClose() throws Exception {
        WebSocket aborted = mock(WebSocket.class);
        WebSocket.Listener receiver = openOn(aborted);
        events.connection.abort();
        receiver.onText(aborted, "late", true);
        receiver.onClose(aborted, 1000, "");
        events.assertNothingMore();

        WebSocket socket = mock(WebSocket.class);
        receiver = openOn(socket);
        receiver.onClose(socket, 4000, "done");
        receiver.onText(socket, "late", true);
        receiver.onError(socket, new IOException("late"));
        events.connection.sendText("late");

        assertThat(events.next()).isEqualTo("closed:4000:done");
        events.assertNothingMore();
        verify(socket, never()).sendText(any(), anyBoolean());
    }

    // connects through a mocked client, and gives back what the JDK would call
    private WebSocket.Listener openOn(WebSocket socket) throws InterruptedException {
        HttpClient http = mock(HttpClient.class);
        WebSocket.Builder builder = mock(WebSocket.Builder.class);
        ArgumentCaptor<WebSocket.Listener> receiver = ArgumentCaptor.forClass(WebSocket.Listener.class);
        when(http.newWebSocketBuilder()).thenReturn(builder);
        when(builder.connectTimeout(any())).thenReturn(builder);
        when(builder.buildAsync(any(), receiver.capture())).thenReturn(new CompletableFuture<>());
        new JdkWebSocketTransport(http).connect(server.uri(), events);
        verify(builder).connectTimeout(Duration.ofSeconds(20));
        receiver.getValue().onOpen(socket);
        assertThat(events.next()).isEqualTo("open");
        return receiver.getValue();
    }

    // the server closes while it reads nothing, so the answer of the JDK cannot go out
    private RawWebSocketServer.Peer closedByServerWhileSending(Duration closeTimeout) throws InterruptedException {
        server.holdReading();
        RawWebSocketServer.Peer peer = open(closeTimeout);
        events.connection.sendText("x".repeat(20_000_000));
        peer.sendClose(4000, "");
        assertThat(events.next()).isEqualTo("closed:4000:");
        return peer;
    }

    // writing to a socket that the client has closed fails
    private static void assertReleased(RawWebSocketServer.Peer peer) {
        await().atMost(WAIT, TimeUnit.SECONDS)
                .untilAsserted(() -> assertThatThrownBy(() -> peer.sendText("still there?"))
                        .isInstanceOf(UncheckedIOException.class));
    }

    private void assertConnectFails(URI uri) {
        CompletableFuture<Void> connecting = new JdkWebSocketTransport(HTTP).connect(uri, events);
        assertThatThrownBy(() -> connecting.get(WAIT, TimeUnit.SECONDS)).hasCauseInstanceOf(IOException.class);
    }

    private RawWebSocketServer.Peer open() throws InterruptedException {
        return open(Duration.ofSeconds(5));
    }

    private RawWebSocketServer.Peer open(Duration closeTimeout) throws InterruptedException {
        new JdkWebSocketTransport(HTTP, closeTimeout).connect(server.uri(), events);
        RawWebSocketServer.Peer peer = server.accept();
        assertThat(events.next()).isEqualTo("open");
        return peer;
    }

    private static final class Events implements GatewayTransport.Listener {

        private final BlockingQueue<String> queue = new LinkedBlockingQueue<>();
        private volatile GatewayTransport.Connection connection;
        private volatile boolean failing;

        @Override
        public void onOpen(GatewayTransport.Connection opened) {
            connection = opened;
            record("open");
        }

        @Override
        public void onText(String message) {
            record("text:" + message);
        }

        @Override
        public void onClosed(int code, String reason) {
            record("closed:" + code + ":" + reason);
        }

        private void record(String event) {
            queue.add(event);
            if (failing) {
                throw new IllegalStateException("a failing listener");
            }
        }

        String next() throws InterruptedException {
            String event = queue.poll(WAIT, TimeUnit.SECONDS);
            assertThat(event).as("event within " + WAIT + " s").isNotNull();
            return event;
        }

        void assertNothingMore() throws InterruptedException {
            assertThat(queue.poll(500, TimeUnit.MILLISECONDS)).isNull();
        }
    }
}
