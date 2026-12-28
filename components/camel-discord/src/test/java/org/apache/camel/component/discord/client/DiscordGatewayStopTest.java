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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Ending the session, and the scheduler on a real executor.
 */
class DiscordGatewayStopTest extends DiscordGatewayFixture {

    @Test
    void aFatalCloseStops() {
        start();
        open();
        receive(HELLO);
        close(4014);

        assertThat(events.log).containsExactly("fatal");
        assertThat(events.fatal.getCode()).isEqualTo(4014);
        assertThat(events.fatal)
                .hasMessage("Message Content intent is not enabled for this bot in the developer portal");
        assertThat(scheduler.activeTimers()).isZero();
        scheduler.advance(60 * MINUTE);
        assertThat(transport.connects()).hasSize(1);
        assertThat(events.log).containsExactly("fatal");
    }

    @Test
    void stopClosesWith1000AndSilencesCallbacks() {
        becomeReady();
        transport.receive(message(2, "queued before the stop"));

        gateway.stop();
        scheduler.advance(0);

        assertThat(transport.closedWith()).isEqualTo(1000);
        assertThat(transport.aborted()).isFalse();
        assertThat(scheduler.activeTimers()).isZero();
        receive(message(3, "late"));
        close(4014);
        scheduler.advance(60 * MINUTE);
        assertThat(events.log).containsExactly("ready");
        assertThat(transport.connects()).hasSize(1);
    }

    @Test
    void stopBeforeTheStartHasRunPreventsIt() {
        create(null);
        gateway.start();
        gateway.stop();
        scheduler.advance(MINUTE);

        assertThat(gatewayBotCalls).isZero();
        assertThat(scheduler.activeTimers()).isZero();
    }

    @Test
    void stopWhileAskingForTheUrlPreventsTheConnection() {
        CompletableFuture<JsonObject> answer = gatewayBot;
        gatewayBot = new CompletableFuture<>();
        start();
        gateway.stop();
        gatewayBot.complete(answer.join());
        scheduler.advance(MINUTE);

        assertThat(transport.connects()).isEmpty();
        assertThat(scheduler.activeTimers()).isZero();
        assertThat(events.log).isEmpty();
    }

    @Test
    void stopDuringTheHandshakeAbortsAConnectionThatOpensLater() {
        start();
        gateway.stop();
        scheduler.advance(0);
        assertThat(scheduler.activeTimers()).isZero();

        transport.open();

        assertThat(transport.aborted()).as("without the scheduler, which can be shut down").isTrue();
        assertThat(events.log).isEmpty();
    }

    @Test
    void stopClosesAConnectionWhoseOpeningIsStillQueued() {
        start();
        transport.open();
        gateway.stop();
        scheduler.advance(0);

        assertThat(transport.closedWith()).isEqualTo(1000);
        assertThat(scheduler.activeTimers()).isZero();
    }

    @Test
    void aConnectionThatOpensWhileTheSchedulerShutsDownIsAborted() {
        // stops the session and drops all tasks at the moment when the opening is handed over
        AtomicBoolean shutDown = new AtomicBoolean();
        AtomicBoolean opening = new AtomicBoolean();
        GatewayScheduler closing = new GatewayScheduler() {
            @Override
            public void execute(Runnable task) {
                if (opening.compareAndSet(true, false)) {
                    shutDown.set(true);
                    gateway.stop();
                } else if (!shutDown.get()) {
                    scheduler.execute(task);
                }
            }

            @Override
            public Runnable schedule(Runnable task, long delayMillis) {
                return scheduler.schedule(task, delayMillis);
            }
        };
        gateway = new DiscordGateway(
                transport, closing, () -> random, () -> gatewayBot, null, TOKEN, DiscordGateway.intents(true), events);
        gateway.start();
        scheduler.advance(0);

        opening.set(true);
        transport.open();

        assertThat(transport.aborted()).isTrue();
    }

    @Test
    void stopWhileWaitingForAReconnectCancelsIt() {
        becomeReady();
        close(4000);
        assertThat(scheduler.activeTimers()).isEqualTo(1);

        gateway.stop();
        scheduler.advance(0);

        assertThat(scheduler.activeTimers()).isZero();
        scheduler.advance(60 * MINUTE);
        assertThat(transport.connects()).hasSize(1);
    }

    @Test
    void stopTwiceFromAnotherThread() throws Exception {
        becomeReady();
        Thread other = new Thread(() -> {
            gateway.stop();
            gateway.stop();
        });
        other.start();
        other.join(10_000);
        assertThat(transport.closedWith()).as("closed by the scheduler, not by the caller").isNull();

        scheduler.advance(0);

        assertThat(transport.closedWith()).isEqualTo(1000);
        assertThat(scheduler.activeTimers()).isZero();
        assertThat(events.log).containsExactly("ready");
    }

    @Test
    void stopFromACallbackLeavesNoTimers() {
        events.onEvent = () -> gateway.stop();
        start();
        open();
        close(4000);

        assertThat(events.log).hasSize(1);
        assertThat(scheduler.activeTimers()).isZero();
    }

    @Test
    void theExecutorSchedulerRunsAndCancelsTasks() throws Exception {
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1);
        executor.setRemoveOnCancelPolicy(true);
        try {
            GatewayScheduler real = new ExecutorGatewayScheduler(executor);
            CountDownLatch ran = new CountDownLatch(2);
            real.execute(ran::countDown);
            real.schedule(ran::countDown, 1);
            assertThat(ran.await(10, TimeUnit.SECONDS)).isTrue();

            Runnable canceller = real.schedule(ran::countDown, TimeUnit.HOURS.toMillis(1));
            assertThat(executor.getQueue()).hasSize(1);
            canceller.run();
            assertThat(executor.getQueue()).isEmpty();
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void theExecutorSchedulerIgnoresTasksAfterTheShutdown() {
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1);
        executor.shutdownNow();
        GatewayScheduler real = new ExecutorGatewayScheduler(executor);
        List<String> ran = new ArrayList<>();

        real.execute(() -> ran.add("task"));
        real.schedule(() -> ran.add("timer"), 0).run();

        assertThat(ran).isEmpty();
    }
}
