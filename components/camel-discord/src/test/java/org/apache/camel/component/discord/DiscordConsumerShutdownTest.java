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

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.ServiceStatus;
import org.apache.camel.component.discord.client.RawWebSocketServer.Peer;
import org.apache.camel.impl.engine.PooledExchangeFactory;
import org.apache.camel.support.AsyncProcessorSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What a stop or a suspend of the route does with the messages that are routed or wait. */
class DiscordConsumerShutdownTest extends DiscordConsumerFixture {

    private static final long POOL_TIMEOUT = 200;

    private final CountDownLatch release = new CountDownLatch(1);

    @BeforeEach
    void makeThePoolsImpatient() {
        // the thread pools give up long before the shutdown strategy does
        context.getExecutorServiceManager().setShutdownAwaitTermination(POOL_TIMEOUT);
        context.getShutdownStrategy().setTimeout(WAIT);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void waitsForTheMessagesAsLongAsTheShutdownStrategy(boolean suspend) throws Exception {
        Peer peer = startRoute("", this::routeSlowly);
        deliver(text("a"));
        deliver(text("b"));
        deliver(text("c"));

        CompletableFuture<Void> stopped = inBackground(() -> {
            if (suspend) {
                context.getRouteController().suspendRoute(ROUTE);
            } else {
                context.getRouteController().stopRoute(ROUTE);
            }
        });
        // the session ends first, so that nothing new arrives
        assertThat(peer.pollCloseCode(WAIT, TimeUnit.SECONDS)).isEqualTo(1000);
        // longer than the pools would wait
        Thread.sleep(5 * POOL_TIMEOUT);
        assertThat(stopped).isNotDone();
        release.countDown();
        stopped.get(WAIT, TimeUnit.SECONDS);

        assertThat(bodies()).containsExactly("a", "b", "c");
        assertThat(failures.exceptions).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void receivesAgainAfterASuspend(boolean resume) throws Exception {
        Peer first = startRoute("", received::add);
        context.getRouteController().suspendRoute(ROUTE);
        assertThat(first.pollCloseCode(WAIT, TimeUnit.SECONDS)).isEqualTo(1000);
        assertThat(context.getRouteController().getRouteStatus(ROUTE)).isEqualTo(ServiceStatus.Suspended);
        assertThat(consumer().getConnection()).isNull();
        assertThat(consumer().getHealthCheck()).isNull();

        Peer second = connect(() -> {
            if (resume) {
                context.getRouteController().resumeRoute(ROUTE);
            } else {
                context.getRouteController().startRoute(ROUTE);
            }
        });

        send(second, text("a"));
        awaitBodies("a");
        assertThat(consumer().getHealthCheck()).isNotNull();
        context.getRouteController().stopRoute(ROUTE);
        assertPoolsEnd();
    }

    @Test
    void canBeStartedAfterAFailedResume() throws Exception {
        startRoute("", received::add);
        context.getRouteController().suspendRoute(ROUTE);
        DiscordConsumer consumer = consumer();

        CompletableFuture<Void> failing = inBackground(consumer::resume);
        gateway.accept().sendClose(4004, "");
        assertThatThrownBy(() -> failing.get(WAIT, TimeUnit.SECONDS)).rootCause().isInstanceOf(DiscordException.class);
        assertPoolsEnd();

        Peer peer = connect(consumer::start);
        send(peer, text("a"));
        awaitBodies("a");
    }

    @Test
    void anAbortedStopKeepsTheMessagesAndReceivesAgain() throws Exception {
        startRoute("", this::routeSlowly);
        deliver(text("a"));
        deliver(text("b"));

        Peer peer = connect(
                () -> assertThat(context.getRouteController().stopRoute(ROUTE, 1, TimeUnit.SECONDS, true)).isFalse());
        send(peer, text("c"));
        release.countDown();

        awaitBodies("a", "b", "c");
        assertThat(pools).hasSize(1);
    }

    @Test
    void interruptsTheRouteAtTheTimeoutOfTheShutdownStrategy() throws Exception {
        // with these the pools would wait much longer
        context.getExecutorServiceManager().setShutdownAwaitTermination(TimeUnit.MINUTES.toMillis(5));
        context.getShutdownStrategy().setTimeout(1);
        startRoute("", exchange -> {
            received.add(exchange);
            release.await();
        });
        deliver(text("a"));
        deliver(text("b"));
        awaitBodies("a");

        inBackground(() -> context.getRouteController().stopRoute(ROUTE)).get(WAIT, TimeUnit.SECONDS);

        assertPoolsEnd();
        assertThat(bodies()).containsExactly("a");
    }

    @Test
    void anInterruptedAsynchronousRouteKeepsItsExchange() throws Exception {
        context.getCamelContextExtension().setExchangeFactory(new PooledExchangeFactory());
        context.getShutdownStrategy().setTimeout(1);
        List<Object> seen = new CopyOnWriteArrayList<>();
        startRoute("", new AsyncProcessorSupport() {
            @Override
            public boolean process(Exchange exchange, AsyncCallback callback) {
                inBackground(() -> {
                    seen.add(exchange.getMessage().getBody());
                    awaitLatch(release);
                    seen.add(exchange.getMessage().getBody());
                    seen.add(exchange.getMessage().getHeader(DiscordConstants.MESSAGE_ID));
                    callback.done(false);
                });
                return false;
            }
        });
        deliver(text("a"));
        waitFor().until(() -> seen.size() == 1);

        context.getRouteController().stopRoute(ROUTE);
        assertPoolsEnd();
        release.countDown();

        waitFor().untilAsserted(() -> assertThat(seen).containsExactly("a", "a", "5"));
    }

    private void routeSlowly(Exchange exchange) throws InterruptedException {
        awaitLatch(release);
        received.add(exchange);
    }

    private void assertPoolsEnd() {
        waitFor().until(() -> !pools.isEmpty() && pools.stream().allMatch(ThreadPoolExecutor::isTerminated));
    }
}
