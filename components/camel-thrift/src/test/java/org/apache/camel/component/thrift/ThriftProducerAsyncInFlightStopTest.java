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
package org.apache.camel.component.thrift;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.SocketChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelExchangeException;
import org.apache.camel.Exchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.thrift.TException;
import org.apache.thrift.async.AsyncMethodCallback;
import org.apache.thrift.transport.TNonblockingSocket;
import org.apache.thrift.transport.TNonblockingTransport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stopping the client manager of the asynchronous producer ends its selector thread without completing the calls it
 * still has: the producer must fail their exchanges when it stops, else they never complete.
 */
class ThriftProducerAsyncInFlightStopTest extends CamelTestSupport {

    @Test
    void stoppingTheProducerFailsAnInFlightCall() throws Exception {
        CountDownLatch requestReceived = new CountDownLatch(1);
        try (ServerSocket server = new ServerSocket(0)) {
            startSilentServer(server, requestReceived);

            String uri = pingUri(server.getLocalPort());
            ThriftProducer producer = (ThriftProducer) context.getEndpoint(uri).createProducer();
            producer.start();
            try {
                Exchange exchange = context.getEndpoint(uri).createExchange();
                CountDownLatch done = new CountDownLatch(1);
                producer.process(exchange, doneSync -> done.countDown());
                assertTrue(requestReceived.await(10, TimeUnit.SECONDS), "the call must be sent");
                assertEquals(1, producer.getPendingCallbackCount());

                producer.stop();

                assertTrue(done.await(10, TimeUnit.SECONDS), "the exchange of the call must complete");
                assertStoppedBeforeTheCallCompleted(exchange);
                assertEquals(0, producer.getPendingCallbackCount());
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void stoppingTheProducerFailsTheQueuedCalls() throws Exception {
        CountDownLatch requestReceived = new CountDownLatch(1);
        try (ServerSocket server = new ServerSocket(0)) {
            startSilentServer(server, requestReceived);

            String uri = pingUri(server.getLocalPort());
            ThriftProducer producer = (ThriftProducer) context.getEndpoint(uri).createProducer();
            producer.start();
            try {
                // the first call stays in flight, the others wait for their turn
                List<Exchange> exchanges = new ArrayList<>();
                CountDownLatch done = new CountDownLatch(5);
                for (int i = 0; i < 5; i++) {
                    Exchange exchange = context.getEndpoint(uri).createExchange();
                    exchanges.add(exchange);
                    assertFalse(producer.process(exchange, doneSync -> done.countDown()));
                }
                assertTrue(requestReceived.await(10, TimeUnit.SECONDS), "the first call must be sent");
                assertEquals(5, producer.getPendingCallbackCount());
                assertEquals(5, done.getCount(), "no exchange completes while the first call is in flight");

                producer.stop();

                assertTrue(done.await(10, TimeUnit.SECONDS), "the exchanges of all the calls must complete");
                for (Exchange exchange : exchanges) {
                    assertStoppedBeforeTheCallCompleted(exchange);
                }
                assertEquals(0, producer.getPendingCallbackCount());
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void aQueuedCallStartsWhenTheCallBeforeItFailsToStart() throws Exception {
        ThriftProducer producer = startProducerOnClosedPort();
        try {
            QueueingClient client = new QueueingClient();
            setClient(producer, client);
            Exchange first = producer.getEndpoint().createExchange();
            Exchange second = producer.getEndpoint().createExchange();
            Exchange third = producer.getEndpoint().createExchange();
            List<Boolean> done = new CopyOnWriteArrayList<>();

            assertFalse(producer.process(first, done::add));
            assertFalse(producer.process(second, done::add));
            assertFalse(producer.process(third, done::add));
            assertEquals(1, client.calls.size(), "one call at a time");

            // the first call fails: the second call cannot be made (the client has an error), the third is made
            client.failNextCall = true;
            client.calls.get(0).onError(new TException("connection lost"));

            assertEquals(2, client.calls.size());
            assertEquals(List.of(false, false), done);
            assertInstanceOf(TException.class, first.getException());
            assertInstanceOf(IllegalStateException.class, second.getException().getCause());
            assertEquals(1, producer.getPendingCallbackCount());

            client.calls.get(1).onComplete(null);
            assertEquals(List.of(false, false, false), done);
            assertFalse(third.isFailed());
            assertEquals(0, producer.getPendingCallbackCount());
        } finally {
            producer.stop();
        }
    }

    @Test
    void aContinuationThatThrowsDoesNotKeepTheSelectorThreadRunning() throws Exception {
        CountDownLatch requestReceived = new CountDownLatch(1);
        try (ServerSocket server = new ServerSocket(0)) {
            startSilentServer(server, requestReceived);

            String uri = pingUri(server.getLocalPort());
            ThriftProducer producer = (ThriftProducer) context.getEndpoint(uri).createProducer();
            Set<Thread> before = Thread.getAllStackTraces().keySet();
            producer.start();
            try {
                List<Thread> selectors = Thread.getAllStackTraces().keySet().stream()
                        .filter(t -> !before.contains(t) && t.getName().startsWith("TAsyncClientManager#SelectorThread"))
                        .toList();
                assertEquals(1, selectors.size(), "the selector thread of the producer");

                Exchange exchange = context.getEndpoint(uri).createExchange();
                CountDownLatch done = new CountDownLatch(1);
                producer.process(exchange, doneSync -> {
                    done.countDown();
                    throw new IllegalStateException("the continuation of the exchange fails");
                });
                assertTrue(requestReceived.await(10, TimeUnit.SECONDS), "the call must be sent");

                // the continuation runs on the stopping thread and throws
                assertDoesNotThrow(producer::stop);

                assertTrue(done.await(10, TimeUnit.SECONDS), "the exchange of the call must complete");
                assertStoppedBeforeTheCallCompleted(exchange);
                assertEquals(0, producer.getPendingCallbackCount());
                selectors.get(0).join(TimeUnit.SECONDS.toMillis(10));
                assertFalse(selectors.get(0).isAlive(), "the selector thread must end");
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void aCompletedCallIsNotPending() throws Exception {
        // control: the callback of a call that completed (here with an error: nothing listens) is not kept
        int port;
        try (ServerSocket closed = new ServerSocket(0)) {
            port = closed.getLocalPort();
        }
        String uri = pingUri(port);
        ThriftProducer producer = (ThriftProducer) context.getEndpoint(uri).createProducer();
        producer.start();
        try {
            Exchange exchange = context.getEndpoint(uri).createExchange();
            CountDownLatch done = new CountDownLatch(1);
            producer.process(exchange, doneSync -> done.countDown());

            assertTrue(done.await(10, TimeUnit.SECONDS));
            assertTrue(exchange.isFailed());
            assertEquals(0, producer.getPendingCallbackCount());
        } finally {
            producer.stop();
        }
    }

    @Test
    void aCallThatFailsToStartWhileTheProducerStopsIsCompletedOnce() throws Exception {
        ThriftProducer producer = startProducerOnClosedPort();
        try {
            // the stop runs between the registration of the call and the failure to start it: it completes the
            // exchange (asynchronously), so the failure must not complete it again
            setClient(producer, new StoppingClient(producer));
            Exchange exchange = producer.getEndpoint().createExchange();
            List<Boolean> done = new CopyOnWriteArrayList<>();

            boolean sync = producer.process(exchange, done::add);

            assertEquals(List.of(false), done, "the exchange must complete once, asynchronously");
            assertFalse(sync, "process must return the doneSync passed to the callback");
            assertStoppedBeforeTheCallCompleted(exchange);
            assertEquals(0, producer.getPendingCallbackCount());
        } finally {
            producer.stop();
        }
    }

    @Test
    void aCallThatFailsToStartIsCompletedSynchronously() throws Exception {
        // control: without a stop, the failure to start the call completes the exchange synchronously
        ThriftProducer producer = startProducerOnClosedPort();
        try {
            setClient(producer, new FailingClient());
            Exchange exchange = producer.getEndpoint().createExchange();
            List<Boolean> done = new CopyOnWriteArrayList<>();

            boolean sync = producer.process(exchange, done::add);

            assertEquals(List.of(true), done);
            assertTrue(sync);
            assertInstanceOf(TException.class, exchange.getException());
            assertEquals(0, producer.getPendingCallbackCount());
        } finally {
            producer.stop();
        }
    }

    @Test
    void aCallAcceptedAfterTheProducerFailedItsPendingCallsIsFailed() throws Exception {
        aCallTheStopDoesNotSeeIsFailed(false);
    }

    @Test
    void aCallAcceptedAfterTheProducerFailedItsPendingCallsIsFailedAlsoWhenTheProducerStartsAgain() throws Exception {
        aCallTheStopDoesNotSeeIsFailed(true);
    }

    private void aCallTheStopDoesNotSeeIsFailed(boolean startAgain) throws Exception {
        ThriftProducer producer = startProducerOnClosedPort();
        try {
            // the stop fails the pending calls while this call is being registered, so it does not see it, and a
            // selector thread that is still ending accepts the call and never completes it
            setClient(producer, new UnseenByTheStopClient(producer, startAgain));
            Exchange exchange = producer.getEndpoint().createExchange();
            List<Boolean> done = new CopyOnWriteArrayList<>();

            boolean sync = producer.process(exchange, done::add);

            assertEquals(List.of(false), done, "the exchange must complete once");
            assertFalse(sync);
            assertStoppedBeforeTheCallCompleted(exchange);
            assertEquals(0, producer.getPendingCallbackCount());
        } finally {
            producer.stop();
        }
    }

    @Test
    void aCallToAStoppedProducerIsFailed() throws Exception {
        ThriftProducer producer = startProducerOnClosedPort();
        producer.stop();

        Exchange exchange = producer.getEndpoint().createExchange();
        List<Boolean> done = new CopyOnWriteArrayList<>();
        boolean sync = producer.process(exchange, done::add);

        assertEquals(List.of(false), done, "the exchange must complete once");
        assertFalse(sync);
        assertStoppedBeforeTheCallCompleted(exchange);
        assertEquals(0, producer.getPendingCallbackCount());
    }

    @Test
    void thePendingCallsAreFailedBeforeTheTransportIsClosed() throws Exception {
        // closing the transport first lets the selector thread, still running, fail the call in flight with a
        // transport error (ClosedChannelException): the exchange must already be failed by the producer when it closes
        ThriftProducer producer = startProducerOnClosedPort();
        TNonblockingTransport original = (TNonblockingTransport) getField(producer, "asyncTransport");
        try (ServerSocket server = new ServerSocket(0)) {
            ClosingTransport transport = new ClosingTransport(server);
            setField(producer, "asyncTransport", transport);
            setClient(producer, new SilentClient());
            Exchange exchange = producer.getEndpoint().createExchange();
            transport.exchange = exchange;
            List<Boolean> done = new CopyOnWriteArrayList<>();
            producer.process(exchange, done::add);
            assertEquals(1, producer.getPendingCallbackCount());

            producer.stop();

            assertEquals(1, transport.closed.get(), "the transport must be closed once");
            assertEquals(List.of(false), done, "the exchange must complete once");
            assertInstanceOf(CamelExchangeException.class, transport.exceptionWhenClosed,
                    "the exchange must be failed by the producer before the transport is closed");
            assertStoppedBeforeTheCallCompleted(exchange);
            assertEquals(0, producer.getPendingCallbackCount());
        } finally {
            original.close();
            producer.stop();
        }
    }

    private ThriftProducer startProducerOnClosedPort() throws Exception {
        int port;
        try (ServerSocket closed = new ServerSocket(0)) {
            port = closed.getLocalPort();
        }
        ThriftProducer producer = (ThriftProducer) context.getEndpoint(pingUri(port)).createProducer();
        producer.start();
        return producer;
    }

    private static void setClient(ThriftProducer producer, Object client) throws Exception {
        setField(producer, "thriftClient", client);
    }

    private static void setField(ThriftProducer producer, String name, Object value) throws Exception {
        Field field = ThriftProducer.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(producer, value);
    }

    private static Object getField(ThriftProducer producer, String name) throws Exception {
        Field field = ThriftProducer.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(producer);
    }

    // records the exception of the exchange at the time the transport is closed
    private static class ClosingTransport extends TNonblockingSocket {
        final AtomicInteger closed = new AtomicInteger();
        volatile Exchange exchange;
        volatile Exception exceptionWhenClosed;

        ClosingTransport(ServerSocket server) throws Exception {
            super(SocketChannel.open(new InetSocketAddress("localhost", server.getLocalPort())));
        }

        @Override
        public void close() {
            closed.incrementAndGet();
            exceptionWhenClosed = exchange.getException();
            super.close();
        }
    }

    // accepts the call and never completes it
    public static class SilentClient {
        public void ping(AsyncMethodCallback<Void> resultHandler) {
            // the call stays in flight
        }
    }

    // stops the producer, then fails to start the call as a stopped client manager does
    public static class StoppingClient {
        private final ThriftProducer producer;

        StoppingClient(ThriftProducer producer) {
            this.producer = producer;
        }

        public void ping(AsyncMethodCallback<Void> resultHandler) throws TException {
            producer.stop();
            throw new TException("SelectThread is not running");
        }
    }

    // records the calls; fails to make a call when asked, as a client with an error does
    public static class QueueingClient {
        final List<AsyncMethodCallback<Void>> calls = new CopyOnWriteArrayList<>();
        volatile boolean failNextCall;

        public void ping(AsyncMethodCallback<Void> resultHandler) {
            if (failNextCall) {
                failNextCall = false;
                throw new IllegalStateException("Client has an error!");
            }
            calls.add(resultHandler);
        }
    }

    public static class FailingClient {
        public void ping(AsyncMethodCallback<Void> resultHandler) throws TException {
            throw new TException("SelectThread is not running");
        }
    }

    // accepts the call and never completes it, while the producer stops without seeing the call (and may start again)
    public static class UnseenByTheStopClient {
        private final ThriftProducer producer;
        private final boolean startAgain;

        UnseenByTheStopClient(ThriftProducer producer, boolean startAgain) {
            this.producer = producer;
            this.startAgain = startAgain;
        }

        public void ping(AsyncMethodCallback<Void> resultHandler) throws Exception {
            // the stop fails the pending calls before this one is registered
            Field field = ThriftProducer.class.getDeclaredField("pendingCallbacks");
            field.setAccessible(true);
            ((Set<?>) field.get(producer)).clear();
            producer.stop();
            if (startAgain) {
                producer.start();
            }
        }
    }

    private static String pingUri(int port) {
        return "thrift://localhost:" + port + "/org.apache.camel.component.thrift.generated.Calculator?method=ping";
    }

    // a server that reads the request and never answers
    private static void startSilentServer(ServerSocket server, CountDownLatch requestReceived) {
        Thread silent = new Thread(() -> {
            try (Socket socket = server.accept(); InputStream in = socket.getInputStream()) {
                if (in.read() != -1) {
                    requestReceived.countDown();
                }
                while (in.read() != -1) {
                    // keep the connection open until the client closes it
                }
            } catch (Exception e) {
                // the test ends
            }
        });
        silent.setDaemon(true);
        silent.start();
    }

    private static void assertStoppedBeforeTheCallCompleted(Exchange exchange) {
        assertInstanceOf(CamelExchangeException.class, exchange.getException());
        assertTrue(exchange.getException().getMessage().startsWith(
                "The Thrift producer was stopped before the call of method ping completed"),
                exchange.getException().getMessage());
    }
}
