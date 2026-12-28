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
package org.apache.camel.component.discord.connection;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.apache.camel.component.discord.DiscordException;
import org.apache.camel.component.discord.client.DiscordGateway;
import org.apache.camel.component.discord.client.FakeScheduler;
import org.apache.camel.component.discord.client.FakeTransport;
import org.apache.camel.component.discord.connection.DiscordConnectionRegistry.Key;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.awaitility.Awaitility;
import org.awaitility.core.ConditionFactory;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Builds connections whose network and time are played by the test, and acquires them on other threads.
 */
abstract class DiscordConnectionFixture {

    static final Key KEY = new Key("s3cret", true, "http://rest.test", null);
    static final String HELLO = "{\"op\":10,\"d\":{\"heartbeat_interval\":40000}}";
    static final String READY
            = "{\"op\":0,\"s\":1,\"t\":\"READY\",\"d\":{\"session_id\":\"session-1\",\"user\":{\"id\":\"42\"}}}";
    static final int INTENT_NOT_ALLOWED = 4014;
    static final int UNKNOWN_ERROR = 4000;
    static final long WAIT = 20;
    // for an acquire that must time out: nothing else may have to happen meanwhile
    static final Duration SHORT_TIMEOUT = Duration.ofSeconds(1);

    // one for each call of the factory
    final List<Fake> fakes = new CopyOnWriteArrayList<>();
    final RecordingListener first = new RecordingListener("1");
    final RecordingListener second = new RecordingListener("2");
    DiscordConnectionRegistry registry = registry(Duration.ofSeconds(30));
    // what happens to new connections inside the set-up, so before an acquire starts to wait
    Consumer<Fake> duringSetUp = fake -> {
    };
    // passed by the acquiring threads first
    CyclicBarrier barrier = new CyclicBarrier(1);

    static ConditionFactory waitFor() {
        return Awaitility.await().atMost(WAIT, TimeUnit.SECONDS).pollDelay(Duration.ZERO)
                .pollInterval(Duration.ofMillis(2)).pollInSameThread();
    }

    static void assertOpen(Fake fake) {
        fake.runTasks();
        assertThat(fake.released).isZero();
        assertThat(fake.transport.closedWith()).isNull();
    }

    static void assertClosed(Fake fake) {
        assertReleased(fake);
        assertThat(fake.transport.closedWith()).isEqualTo(1000);
    }

    static void assertReleased(Fake fake) {
        fake.runTasks();
        assertThat(fake.released).isEqualTo(1);
    }

    DiscordConnectionRegistry registry(Duration startTimeout) {
        return new DiscordConnectionRegistry(key -> {
            Fake fake = new Fake(duringSetUp);
            fakes.add(fake);
            return fake.connection;
        }, startTimeout);
    }

    DiscordConnection acquireReady(Key key, DiscordMessageListener listener) throws Exception {
        int index = fakes.size();
        Acquire acquire = new Acquire(key, listener);
        fake(index).becomeReady();
        return acquire.get();
    }

    Fake fake(int index) {
        waitFor().until(() -> fakes.size() > index);
        return fakes.get(index);
    }

    /** A connection whose network and time are played by the test. */
    static final class Fake {

        final FakeTransport transport = new FakeTransport();
        final FakeScheduler scheduler = new FakeScheduler();
        final DiscordConnection connection = new DiscordConnection(this::open);
        final Consumer<Fake> duringSetUp;
        volatile int released;

        Fake(Consumer<Fake> duringSetUp) {
            this.duringSetUp = duringSetUp;
        }

        DiscordConnection.Session open(DiscordGateway.Listener listener) {
            JsonObject answer = Jsoner.deserialize("{\"url\":\"wss://gateway.test\"}", new JsonObject());
            DiscordGateway gateway = new DiscordGateway(
                    transport, scheduler, () -> 0.5, () -> CompletableFuture.completedFuture(answer), null, KEY.token(),
                    DiscordGateway.intents(true), listener);
            // the connection starts it again, which has no effect
            gateway.start();
            duringSetUp.accept(this);
            return new DiscordConnection.Session(gateway, () -> released++);
        }

        void runTasks() {
            scheduler.advance(0);
        }

        // up to where only READY is missing
        void connect() {
            awaitConnect(0, 0);
        }

        void connectAgain() {
            awaitConnect(transport.connects().size(), 1000);
        }

        private void awaitConnect(int known, long step) {
            waitFor().until(() -> {
                scheduler.advance(step);
                return transport.connects().size() > known;
            });
            transport.open();
            transport.completeConnect();
            transport.receive(HELLO);
            runTasks();
        }

        void becomeReady() {
            connect();
            transport.receive(READY);
            runTasks();
        }

        void reconnect() {
            connectAgain();
            transport.receive("{\"op\":0,\"s\":2,\"t\":\"RESUMED\",\"d\":{}}");
            runTasks();
        }

        void serverClose(int code) {
            transport.serverClose(code);
            runTasks();
        }

        void message(String channelId, String content) {
            transport.receive("{\"op\":0,\"s\":3,\"t\":\"MESSAGE_CREATE\",\"d\":{\"channel_id\":\"" + channelId
                              + "\",\"content\":\"" + content + "\"}}");
            runTasks();
        }
    }

    /** Calls acquire, which blocks, on its own thread. */
    final class Acquire extends Thread {

        final CompletableFuture<DiscordConnection> result = new CompletableFuture<>();
        final DiscordConnectionRegistry target = registry;
        final CyclicBarrier startLine = barrier;
        final Key key;
        final DiscordMessageListener listener;
        volatile boolean interruptedAfterwards;

        Acquire(Key key, DiscordMessageListener listener) {
            this.key = key;
            this.listener = listener;
            setDaemon(true);
            start();
        }

        @Override
        public void run() {
            try {
                startLine.await(WAIT, TimeUnit.SECONDS);
                result.complete(target.acquire(key, listener));
            } catch (Throwable e) {
                interruptedAfterwards = isInterrupted();
                result.completeExceptionally(e);
            }
        }

        // only the wait for ready has a time limit
        void awaitWaiting() {
            waitFor().until(() -> getState() == State.TIMED_WAITING);
        }

        DiscordConnection get() throws Exception {
            try {
                return result.get(WAIT, TimeUnit.SECONDS);
            } catch (ExecutionException e) {
                if (e.getCause() instanceof Exception cause) {
                    throw cause;
                }
                throw e;
            }
        }
    }

    static final class RecordingListener implements DiscordMessageListener {

        final Supplier<String> channelId;
        final List<String> events = new CopyOnWriteArrayList<>();
        Runnable onEvent = () -> {
        };

        RecordingListener(String channelId) {
            this(() -> channelId);
        }

        RecordingListener(Supplier<String> channelId) {
            this.channelId = channelId;
        }

        @Override
        public String channelId() {
            return channelId.get();
        }

        @Override
        public void onMessage(JsonObject message, String ownUserId) {
            events.add("message " + message.get("content") + " for " + ownUserId);
            onEvent.run();
        }

        @Override
        public void onFatal(DiscordException cause) {
            events.add("fatal " + cause.getCode());
            onEvent.run();
        }
    }
}
