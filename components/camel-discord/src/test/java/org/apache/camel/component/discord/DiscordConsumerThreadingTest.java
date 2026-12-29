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
package org.apache.camel.component.discord;

import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import org.apache.camel.AsyncCallback;
import org.apache.camel.Consumer;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.ServiceStatus;
import org.apache.camel.component.discord.MockDiscordServer.Response;
import org.apache.camel.component.discord.client.RawWebSocketServer.Peer;
import org.apache.camel.impl.engine.PooledExchangeFactory;
import org.apache.camel.impl.engine.PrototypeExchangeFactory;
import org.apache.camel.spi.ExchangeFactory;
import org.apache.camel.support.AsyncProcessorSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The thread of the consumer, its failures, and how it starts and stops. */
class DiscordConsumerThreadingTest extends DiscordConsumerFixture {

    // more than the 1000 that a thread pool of Camel holds by default
    private static final int MANY = 1100;

    @Test
    void aSlowRouteDoesNotBlockTheCaller() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        List<String> threads = new CopyOnWriteArrayList<>();
        startRoute("", exchange -> {
            threads.add(Thread.currentThread().getName());
            awaitLatch(release);
            received.add(exchange);
        });

        // blocked by the route, the caller would never get to the release
        IntStream.range(0, MANY).forEach(i -> deliver(text("m" + i)));
        assertThat(received).isEmpty();
        release.countDown();

        awaitBodies(IntStream.range(0, MANY).mapToObj(i -> "m" + i).toArray());
        assertThat(threads).allMatch(name -> name.endsWith("DiscordConsumer"));
    }

    @Test
    void keepsTheOrder() throws Exception {
        Peer peer = startRoute("", received::add);

        IntStream.range(0, 100).forEach(i -> send(peer, text("m" + i)));

        awaitBodies(IntStream.range(0, 100).mapToObj(i -> "m" + i).toArray());
    }

    @Test
    void keepsTheOrderWithAnAsynchronousRoute() throws Exception {
        CountDownLatch secondDone = new CountDownLatch(1);
        startRoute("", new AsyncProcessorSupport() {
            @Override
            public boolean process(Exchange exchange, AsyncCallback callback) {
                boolean first = "first".equals(exchange.getMessage().getBody());
                inBackground(() -> {
                    if (first) {
                        // gives the second message the chance to overtake, which it must not take
                        secondDone.await(500, TimeUnit.MILLISECONDS);
                    }
                    received.add(exchange);
                    if (!first) {
                        secondDone.countDown();
                    }
                    callback.done(false);
                });
                return false;
            }
        });

        deliver(text("first"));
        deliver(text("second"));

        awaitBodies("first", "second");
    }

    @Test
    void anInterruptFlagThatTheRouteLeavesDoesNotChangeTheOrder() throws Exception {
        startRoute("", new AsyncProcessorSupport() {
            @Override
            public boolean process(Exchange exchange, AsyncCallback callback) {
                boolean first = "first".equals(exchange.getMessage().getBody());
                if (first) {
                    Thread.currentThread().interrupt();
                }
                inBackground(() -> {
                    if (first) {
                        Thread.sleep(300);
                    }
                    received.add(exchange);
                    callback.done(false);
                });
                return false;
            }
        });

        deliver(text("first"));
        deliver(text("second"));

        awaitBodies("first", "second");
    }

    @Test
    void aRouteFailureDoesNotStopTheConsumer() throws Exception {
        startRoute("", exchange -> {
            switch (exchange.getMessage().getBody(String.class)) {
                case "exception" -> throw new IllegalStateException("on purpose");
                case "error" -> throw new AssertionError("on purpose");
                default -> received.add(exchange);
            }
        });

        deliver(text("exception"));
        deliver(text("error"));
        deliver(text("good"));

        awaitBodies("good");
        assertThat(failures.exceptions).hasSize(2);
        assertThat(failures.exceptions.get(0)).isInstanceOf(IllegalStateException.class);
        assertThat(failures.exceptions.get(1)).hasRootCauseInstanceOf(AssertionError.class);
    }

    @Test
    void aFailureOutsideTheRouteDoesNotStopTheConsumer() throws Exception {
        List<Throwable> causes = List.of(new IllegalStateException("on purpose"), new AssertionError("on purpose"));
        Iterator<Throwable> next = causes.iterator();
        context.getCamelContextExtension().setExchangeFactory(new PrototypeExchangeFactory() {
            private Consumer user;

            @Override
            public ExchangeFactory newExchangeFactory(Consumer consumer) {
                user = consumer;
                return this;
            }

            @Override
            public Consumer getConsumer() {
                return user;
            }

            @Override
            public Exchange create(Endpoint fromEndpoint, boolean autoRelease) {
                if (next.hasNext()) {
                    throwIt(next.next());
                }
                return super.create(fromEndpoint, autoRelease);
            }
        });
        startRoute("", received::add);

        deliver(text("exception"));
        deliver(text("error"));
        deliver(text("good"));

        awaitBodies("good");
        assertThat(failures.exceptions).containsExactlyElementsOf(causes);
    }

    @Test
    @SuppressWarnings("deprecation")
    void anErrorThatTheProcessorThrowsIsHandled() throws Exception {
        context.getCamelContextExtension().setExchangeFactory(new PooledExchangeFactory());
        AssertionError error = new AssertionError("on purpose");
        // without a route, nothing between the consumer and the processor turns the error into an exception
        DiscordConsumer consumer = (DiscordConsumer) context
                .getEndpoint(uri("1", "&exceptionHandler=#failures"), DiscordEndpoint.class)
                .createConsumer(exchange -> {
                    received.add(exchange);
                    if (received.size() == 1) {
                        throw error;
                    }
                });
        context.start();
        connect(consumer::start);

        consumer.onMessage(json(text("error")), OWN_ID);
        consumer.onMessage(json(text("good")), OWN_ID);

        waitFor().until(() -> received.size() == 2);
        assertThat(failures.exceptions).singleElement().satisfies(e -> assertThat(e).hasRootCause(error));
        // it was given back
        assertThat(received.get(1)).isSameAs(received.get(0));
        consumer.stop();
    }

    @Test
    void processesQueuedMessagesOnStop() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        Peer peer = startRoute("", exchange -> {
            awaitLatch(release);
            received.add(exchange);
        });
        DiscordConsumer consumer = consumer();
        deliver(text("a"));
        deliver(text("b"));
        deliver(text("c"));

        CompletableFuture<Void> stopped = inBackground(() -> context.getRouteController().stopRoute(ROUTE));
        // the session ends first, while the messages still wait
        assertThat(peer.pollCloseCode(WAIT, TimeUnit.SECONDS)).isEqualTo(1000);
        assertThat(received).isEmpty();
        // a call that was under way when the session ended
        consumer.onMessage(json(text("late")), OWN_ID);
        release.countDown();
        stopped.get(WAIT, TimeUnit.SECONDS);

        assertThat(bodies()).containsExactly("a", "b", "c", "late");
        consumer.onMessage(json(text("later")), OWN_ID);
        consumer.onFatal(new DiscordException(0, 4014, "too late"));
        assertThat(bodies()).containsExactly("a", "b", "c", "late");
        assertThat(failures.exceptions).isEmpty();
        assertPoolsAreShutDown(1);
    }

    @Test
    void anEventThatMeetsTheShutdownIsDropped() throws Exception {
        startRoute("", received::add);
        // as when a stop comes right after the event has found the executor
        pools.get(0).shutdown();

        deliver(text("late"));
        consumer().onFatal(new DiscordException(0, 4014, "too late"));

        assertThat(received).isEmpty();
        assertThat(failures.exceptions).isEmpty();
    }

    @Test
    void takesMessagesWhileItStarts() throws Exception {
        DiscordEndpoint endpoint = context.getEndpoint(uri("1", ""), DiscordEndpoint.class);
        DiscordConsumer consumer = (DiscordConsumer) endpoint.createConsumer(received::add);
        rest.respondWith(request -> {
            // now the consumer waits for the gateway
            consumer.onMessage(json(text("early")), OWN_ID);
            return new Response(200, "{\"url\":\"wss://unused.test\"}");
        });
        context.start();

        connect(consumer::start);

        awaitBodies("early");
        consumer.stop();
    }

    @Test
    void stopsWithoutHavingStarted() throws Exception {
        DiscordEndpoint endpoint = context.getEndpoint(uri("1", ""), DiscordEndpoint.class);
        DiscordConsumer consumer = (DiscordConsumer) endpoint.createConsumer(received::add);

        consumer.stop();

        assertThat(consumer.getStatus()).isEqualTo(ServiceStatus.Stopped);
        assertThat(pools).isEmpty();
    }

    @Test
    void canBeStartedAgainAfterAFailedStart() throws Exception {
        addRoute(false, "", received::add);
        context.start();
        CompletableFuture<Void> failing = inBackground(() -> context.getRouteController().startRoute(ROUTE));
        Peer rejected = gateway.accept();
        rejected.sendClose(4004, "");
        assertThatThrownBy(() -> failing.get(WAIT, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
                .rootCause().isInstanceOf(DiscordException.class).hasMessage("Discord rejected the bot token");
        assertPoolsAreShutDown(1);
        // the caller of the start has heard of it already
        assertThat(failures.exceptions).isEmpty();

        assertReceivesOnce(startAgain());
    }

    @Test
    void canBeStartedAgainAfterAStop() throws Exception {
        Peer first = startRoute("", received::add);
        context.getRouteController().stopRoute(ROUTE);
        assertThat(first.pollCloseCode(WAIT, TimeUnit.SECONDS)).isEqualTo(1000);
        assertPoolsAreShutDown(1);

        assertReceivesOnce(startAgain());
    }

    @Test
    void aFatalErrorReachesTheExceptionHandler() throws Exception {
        Peer peer = startRoute("", received::add);

        peer.sendClose(4014, "");

        waitFor().until(() -> !failures.exceptions.isEmpty());
        assertThat(failures.exceptions).singleElement().isInstanceOfSatisfying(DiscordException.class,
                e -> assertThat(e.getCode()).isEqualTo(4014));
        assertThat(failures.threads).allMatch(name -> name.endsWith("DiscordConsumer"));
        assertThat(context.getRouteController().getRouteStatus(ROUTE)).isEqualTo(ServiceStatus.Started);
        // a restart brings it back
        context.getRouteController().stopRoute(ROUTE);
        assertReceivesOnce(startAgain());
    }

    @Test
    void aFatalErrorGoesIntoTheRouteWhenBridged() throws Exception {
        Peer peer = startRoute("&bridgeErrorHandler=true", received::add);

        peer.sendClose(4014, "");

        waitFor().until(() -> !received.isEmpty());
        assertThat(received.get(0).getProperty(Exchange.EXCEPTION_CAUGHT)).isInstanceOf(DiscordException.class);
    }

    private static void throwIt(Throwable cause) {
        if (cause instanceof Error error) {
            throw error;
        }
        throw (RuntimeException) cause;
    }

    private void assertReceivesOnce(Peer peer) {
        send(peer, text("a"));
        send(peer, text("b"));
        awaitBodies("a", "b");
    }

    // a pool without tasks has no thread that would show that it was left behind
    private void assertPoolsAreShutDown(int count) {
        assertThat(pools).hasSize(count).allMatch(ThreadPoolExecutor::isTerminated);
    }
}
