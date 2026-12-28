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

import java.util.concurrent.CyclicBarrier;

import org.apache.camel.component.discord.DiscordException;
import org.apache.camel.component.discord.connection.DiscordConnectionRegistry.Key;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DiscordConnectionRegistryTest extends DiscordConnectionFixture {

    @Test
    void twoListenersShareOneConnection() throws Exception {
        DiscordConnection connection = acquireReady(KEY, first);
        assertThat(connection.isReady()).isTrue();
        assertThat(connection.failure()).isNull();

        assertThat(new Acquire(KEY, second).get()).isSameAs(connection);
        assertThat(fakes).hasSize(1);
    }

    @Test
    void theLastReleaseClosesTheConnection() throws Exception {
        DiscordConnection connection = acquireReady(KEY, first);
        new Acquire(KEY, second).get();

        registry.release(connection, first);
        assertOpen(fakes.get(0));

        registry.release(connection, second);
        assertClosed(fakes.get(0));
        assertThat(connection.isReady()).isFalse();
        assertThat(acquireReady(KEY, first)).isNotSameAs(connection);
    }

    @Test
    void differentContentSettingsDoNotShare() throws Exception {
        DiscordConnection connection = acquireReady(KEY, first);
        Key other = new Key(KEY.token(), false, KEY.restBaseUrl(), KEY.gatewayUrl());

        assertThat(acquireReady(other, second)).isNotSameAs(connection);
        assertThat(fakes).hasSize(2);
    }

    @Test
    void acquireWaitsForAConnectionThatIsReconnecting() throws Exception {
        DiscordConnection connection = acquireReady(KEY, first);
        Fake fake = fakes.get(0);
        fake.serverClose(UNKNOWN_ERROR);
        assertThat(connection.isReady()).isFalse();

        Acquire acquire = new Acquire(KEY, second);
        acquire.awaitWaiting();
        fake.reconnect();

        assertThat(acquire.get()).isSameAs(connection);
        assertThat(connection.isReady()).isTrue();
    }

    @Test
    void releaseWhileAnotherAcquireIsWaitingKeepsTheConnection() throws Exception {
        DiscordConnection connection = acquireReady(KEY, first);
        Fake fake = fakes.get(0);
        fake.serverClose(UNKNOWN_ERROR);
        Acquire acquire = new Acquire(KEY, second);
        acquire.awaitWaiting();

        registry.release(connection, first);
        assertThat(fake.released).isZero();
        fake.reconnect();

        assertThat(acquire.get()).isSameAs(connection);
        assertOpen(fake);
    }

    @Test
    void simultaneousAcquiresCreateOneConnection() throws Exception {
        barrier = new CyclicBarrier(2);
        for (int i = 0; i < 100; i++) {
            fakes.clear();
            Acquire one = new Acquire(KEY, first);
            Acquire two = new Acquire(KEY, second);
            fake(0).becomeReady();

            assertThat(one.get()).isSameAs(two.get());
            assertThat(fakes).hasSize(1);
            registry.release(one.get(), first);
            registry.release(two.get(), second);
        }
    }

    @Test
    void releaseIsIdempotent() throws Exception {
        DiscordConnection connection = acquireReady(KEY, first);
        new Acquire(KEY, second).get();

        registry.release(connection, first);
        registry.release(connection, first);
        assertOpen(fakes.get(0));

        registry.release(connection, second);
        registry.release(connection, second);
        assertClosed(fakes.get(0));
    }

    @Test
    void closeAllFailsAWaitingAcquire() throws Exception {
        Acquire acquire = new Acquire(KEY, first);
        Fake fake = fake(0);
        acquire.awaitWaiting();

        registry.closeAll();

        assertThatThrownBy(acquire::get).isInstanceOf(DiscordException.class).hasMessageContaining("closed");
        assertReleased(fake);
    }

    @Test
    void closeAllWhileAConnectionIsBeingSetUpClosesIt() {
        duringSetUp = fake -> registry.closeAll();

        assertThatThrownBy(new Acquire(KEY, first)::get).hasMessageContaining("closed");
        Fake fake = fakes.get(0);
        assertReleased(fake);
        assertThat(fake.transport.connects()).isEmpty();
    }

    @Test
    void aStartTimeoutFailsAcquireAndCleansUp() throws Exception {
        registry = registry(SHORT_TIMEOUT);
        duringSetUp = fake -> {
            fake.connect();
            fake.serverClose(UNKNOWN_ERROR);
        };
        Acquire acquire = new Acquire(KEY, first);
        Fake fake = fake(0);

        assertThatThrownBy(acquire::get)
                .isInstanceOf(DiscordException.class)
                .hasMessageContaining("1s")
                .satisfies(e -> assertThat(e).hasMessageContaining(fake.connection.lastDisconnectReason()));
        assertThat(fake.connection.lastDisconnectReason()).isNotBlank();
        assertReleased(fake);
        assertThat(fake.scheduler.activeTimers()).isZero();
        duringSetUp = Fake::becomeReady;
        assertThat(new Acquire(KEY, first).get()).isNotSameAs(fake.connection);
    }

    @Test
    void anInterruptedAcquireCleansUp() throws Exception {
        Acquire acquire = new Acquire(KEY, first);
        Fake fake = fake(0);
        acquire.awaitWaiting();
        acquire.interrupt();

        assertThatThrownBy(acquire::get).isInstanceOf(DiscordException.class).hasMessageContaining("Interrupted");
        assertThat(acquire.interruptedAfterwards).isTrue();
        assertReleased(fake);
        assertThat(acquireReady(KEY, first)).isNotSameAs(fake.connection);
    }

    @Test
    void aFailedAcquireOfAnActiveListenerKeepsItsRegistration() throws Exception {
        acquireReady(KEY, first);
        Fake fake = fakes.get(0);
        fake.serverClose(UNKNOWN_ERROR);
        Acquire again = new Acquire(KEY, first);
        again.awaitWaiting();
        again.interrupt();
        assertThatThrownBy(again::get).isInstanceOf(DiscordException.class);

        assertOpen(fake);
        fake.reconnect();
        fake.message("1", "hello");
        assertThat(first.events).containsExactly("message hello for 42");
    }

    @Test
    void aTimedOutAcquireLeavesTheOtherListenerAlone() throws Exception {
        registry = registry(SHORT_TIMEOUT);
        duringSetUp = Fake::becomeReady;
        new Acquire(KEY, first).get();
        Fake fake = fakes.get(0);
        fake.serverClose(UNKNOWN_ERROR);

        assertThatThrownBy(new Acquire(KEY, second)::get).isInstanceOf(DiscordException.class).hasMessageContaining("1s");
        assertOnlyTheFirstIsLeft(fake);
    }

    @Test
    void anInterruptedAcquireLeavesTheOtherListenerAlone() throws Exception {
        acquireReady(KEY, first);
        Fake fake = fakes.get(0);
        fake.serverClose(UNKNOWN_ERROR);
        Acquire acquire = new Acquire(KEY, second);
        acquire.awaitWaiting();
        acquire.interrupt();

        assertThatThrownBy(acquire::get).isInstanceOf(DiscordException.class).hasMessageContaining("Interrupted");
        assertOnlyTheFirstIsLeft(fake);
    }

    private void assertOnlyTheFirstIsLeft(Fake fake) throws Exception {
        assertOpen(fake);
        fake.reconnect();
        fake.message("1", "hello");
        fake.message("2", "hello");
        assertThat(first.events).containsExactly("message hello for 42");
        assertThat(second.events).isEmpty();
        assertThat(new Acquire(KEY, second).get()).isSameAs(fake.connection);
    }

    @Test
    void theKeyDoesNotShowTheToken() {
        assertThat(KEY.toString()).contains("http://rest.test").doesNotContain("s3cret");
    }
}
