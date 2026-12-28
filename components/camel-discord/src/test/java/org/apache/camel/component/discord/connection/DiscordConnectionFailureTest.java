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
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.component.discord.DiscordException;
import org.apache.camel.component.discord.client.DiscordGateway;
import org.apache.camel.component.discord.client.GatewayScheduler;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

class DiscordConnectionFailureTest extends DiscordConnectionFixture {

    @Test
    void aFatalStartFailsAcquireWithItsCause() {
        Acquire acquire = new Acquire(KEY, first);
        Fake fake = fake(0);
        fake.connect();
        fake.serverClose(INTENT_NOT_ALLOWED);

        assertThatThrownBy(acquire::get)
                .isExactlyInstanceOf(DiscordException.class)
                .isSameAs(fake.connection.failure())
                .extracting(e -> ((DiscordException) e).getCode()).isEqualTo(INTENT_NOT_ALLOWED);
        assertThat(first.events).isEmpty();
        assertReleased(fake);
    }

    @Test
    void aConnectionThatCannotBeSetUpFailsAcquire() throws Exception {
        IllegalStateException cause = new IllegalStateException("no threads left");
        registry = new DiscordConnectionRegistry(key -> new DiscordConnection(listener -> {
            throw cause;
        }), Duration.ofSeconds(30));
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(new Acquire(KEY, first)::get).isInstanceOf(DiscordException.class).hasCause(cause);
        }
    }

    @Test
    void anErrorDuringTheSetUpFailsEveryAcquire() throws Exception {
        Error cause = new OutOfMemoryError("unable to create native thread");
        AtomicReference<Acquire> joined = new AtomicReference<>();
        duringSetUp = fake -> {
            joined.set(new Acquire(KEY, second));
            joined.get().awaitWaiting();
            throw cause;
        };

        assertThatThrownBy(new Acquire(KEY, first)::get).isInstanceOf(DiscordException.class).hasCause(cause);
        assertThatThrownBy(joined.get()::get).isInstanceOf(DiscordException.class).hasCause(cause);
        duringSetUp = fake -> {
        };
        assertThat(acquireReady(KEY, first)).isNotSameAs(fakes.get(0).connection);
    }

    @Test
    void anErrorOfTheThreadOfTheSessionFailsAcquire() {
        // as when the executor creates its thread, which it does for the first task
        Error cause = new OutOfMemoryError("unable to create native thread");
        GatewayScheduler broken = mock(GatewayScheduler.class);
        doThrow(cause).when(broken).execute(any());
        AtomicInteger released = new AtomicInteger();
        registry = new DiscordConnectionRegistry(key -> new DiscordConnection(listener -> {
            DiscordGateway gateway = new DiscordGateway(null, broken, null, null, null, null, 0, listener);
            return new DiscordConnection.Session(gateway, released::incrementAndGet);
        }), Duration.ofSeconds(30));

        assertThatThrownBy(new Acquire(KEY, first)::get).isInstanceOf(DiscordException.class).hasCause(cause);
        assertThat(released).hasValue(1);
    }

    @Test
    void aFatalErrorReachesEveryListener() throws Exception {
        DiscordConnection connection = acquireReady(KEY, first);
        new Acquire(KEY, second).get();
        // on the thread of the gateway
        first.onEvent = () -> registry.release(connection, first);

        fakes.get(0).serverClose(INTENT_NOT_ALLOWED);

        assertThat(first.events).containsExactly("fatal 4014");
        assertThat(second.events).containsExactly("fatal 4014");
        assertThat(connection.isReady()).isFalse();
        assertThat(connection.failure().getCode()).isEqualTo(INTENT_NOT_ALLOWED);
        // an acquire that found the connection just before the registry dropped it
        assertThat(connection.register(second).acquired()).isCompletedExceptionally();
        assertThat(fakes.get(0).released).isEqualTo(1);
    }

    @Test
    void acquireAfterAFatalErrorStartsAfresh() throws Exception {
        DiscordConnection failed = acquireReady(KEY, first);
        fakes.get(0).serverClose(INTENT_NOT_ALLOWED);

        DiscordConnection fresh = acquireReady(KEY, second);
        registry.release(failed, first);

        assertThat(fresh).isNotSameAs(failed);
        assertOpen(fakes.get(1));
        assertThat(new Acquire(KEY, first).get()).isSameAs(fresh);
    }

    @Test
    void aFatalErrorFailsAWaitingAcquireWithoutTellingItsListener() throws Exception {
        DiscordConnection connection = acquireReady(KEY, first);
        Fake fake = fakes.get(0);
        fake.serverClose(UNKNOWN_ERROR);
        Acquire acquire = new Acquire(KEY, second);
        acquire.awaitWaiting();
        fake.connectAgain();
        fake.serverClose(INTENT_NOT_ALLOWED);

        assertThatThrownBy(acquire::get).isSameAs(connection.failure());
        assertThat(first.events).containsExactly("fatal 4014");
        assertThat(second.events).isEmpty();
    }

    @Test
    void aFatalErrorRacingWithAnAcquireIsReportedExactlyOnce() throws Exception {
        for (int i = 0; i < 200; i++) {
            fakes.clear();
            DiscordConnection connection = acquireReady(KEY, first);
            RecordingListener racing = new RecordingListener("2");
            barrier = new CyclicBarrier(2);
            Acquire acquire = new Acquire(KEY, racing);
            barrier.await(WAIT, TimeUnit.SECONDS);
            barrier = new CyclicBarrier(1);
            fakes.get(0).serverClose(INTENT_NOT_ALLOWED);
            // it can have come too late for the failed connection
            waitFor().until(() -> acquire.result.isDone() || fakes.size() == 2);
            if (fakes.size() == 2) {
                fake(1).becomeReady();
            }
            DiscordConnection acquired = null;
            try {
                acquired = acquire.get();
            } catch (DiscordException e) {
                assertThat(e).isSameAs(connection.failure());
            }
            assertThat(racing.events).hasSize(acquired == connection ? 1 : 0);
            if (acquired != null) {
                registry.release(acquired, racing);
            }
        }
    }

    @Test
    void aFatalErrorRightAfterReadyReachesTheListener() throws Exception {
        Acquire acquire = new Acquire(KEY, first);
        Fake fake = fake(0);
        fake.connect();
        // both before the waiting thread has to have noticed the first
        fake.transport.receive(READY);
        fake.serverClose(INTENT_NOT_ALLOWED);

        assertThat(acquire.get().failure()).isNotNull();
        assertThat(first.events).containsExactly("fatal 4014");
    }
}
