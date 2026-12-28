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

import java.net.ConnectException;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Losing a connection, and the time until the next one.
 */
class DiscordGatewayReconnectTest extends DiscordGatewayFixture {

    @Test
    void repeatedInvalidSessionsKeepSlowingDown() {
        random = 1.0;
        start();
        List<Long> delays = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            open();
            receive(HELLO);
            receive("{\"op\":9,\"d\":false}");
            delays.add(delayUntilNextConnect());
        }

        assertThat(delays).containsExactly(5_000L, 5_000L, 5_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L);
    }

    @Test
    void backoffGrowsAndIsCapped() {
        random = 1.0;
        start();

        List<Long> delays = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            transport.failConnect(new ConnectException("refused"));
            delays.add(delayUntilNextConnect());
        }

        assertThat(delays)
                .containsExactly(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L);
    }

    @Test
    void aFlappingSessionKeepsBackingOff() {
        random = 1.0;
        becomeReady();
        List<Long> delays = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            scheduler.advance(59_000);
            receive(ACK);
            transport.serverClose(4000);
            delays.add(delayUntilNextConnect());
            open();
            receive(HELLO);
            receive(RESUMED);
        }

        assertThat(delays).containsExactly(1_000L, 2_000L, 4_000L, 8_000L, 16_000L);
    }

    @Test
    void backoffResetsAfterAStableMinute() {
        start();
        for (int i = 0; i < 4; i++) {
            transport.failConnect(new ConnectException("refused"));
            delayUntilNextConnect();
        }
        open();
        receive(HELLO);
        receive(READY);
        scheduler.advance(20_000);
        receive(ACK);
        scheduler.advance(40_000);

        transport.serverClose(4000);

        assertThat(delayUntilNextConnect()).isEqualTo(750);
    }

    @Test
    void noHelloTimesOut() {
        start();
        open();
        scheduler.advance(19_999);
        assertThat(transport.aborted()).isFalse();

        scheduler.advance(1);

        assertThat(transport.aborted()).isTrue();
        assertThat(events.log).hasSize(1).first().asString().startsWith("disconnected");
        assertThat(delayUntilNextConnect()).isEqualTo(750);
    }

    @Test
    void noReadyTimesOut() {
        random = 0.9;
        start();
        open();
        receive(HELLO);
        scheduler.advance(19_999);
        assertThat(transport.aborted()).isFalse();

        scheduler.advance(1);

        assertThat(transport.aborted()).isTrue();
        assertThat(delayUntilNextConnect()).as("an Identify was sent").isEqualTo(5_000);
    }

    @Test
    void aConnectionThatOpensTooLateIsAborted() {
        start();
        scheduler.advance(20_000);
        assertThat(events.log).hasSize(1);

        transport.connection(0).open();
        scheduler.advance(0);

        assertThat(transport.connection(0).aborted()).isTrue();
    }

    @Test
    void eventsOfAnOldConnectionAreIgnored() {
        becomeReady();
        loseAndReconnect(4000);
        receive(HELLO);
        receive(RESUMED);
        int before = events.log.size();

        FakeTransport.FakeConnection old = transport.connection(0);
        old.receive(message(99, "late"));
        old.receive("{\"op\":7}");
        old.serverClose(4014);
        old.failConnect(new ConnectException());
        scheduler.advance(0);

        assertThat(events.log).hasSize(before);
        assertThat(transport.aborted()).isFalse();
        scheduler.advance(20_000);
        assertThat(lastHeartbeatSequence()).isEqualTo(9);
    }

    @Test
    void oneAttemptIsLostOnlyOnce() {
        start();
        transport.open();
        transport.failConnect(new ConnectException("refused"));
        transport.serverClose(-1);
        scheduler.advance(0);

        assertThat(events.log).hasSize(1);
        assertThat(scheduler.activeTimers()).isEqualTo(1);
        assertThat(delayUntilNextConnect()).isEqualTo(750);
        assertThat(transport.connects()).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "not json", "", "[]", "7", "null", "{\"op\":null}", "{}", "{\"op\":\"7\"}", "{\"op\":99}",
            "{\"op\":0}", "{\"op\":0,\"s\":\"x\",\"t\":5,\"d\":[]}", "{\"op\":0,\"t\":\"MESSAGE_CREATE\"}",
            "{\"op\":0,\"t\":\"MESSAGE_CREATE\",\"d\":\"text\"}" })
    void malformedFramesAreIgnored(String frame) {
        becomeReady();

        receive(frame);

        assertThat(transport.aborted()).isFalse();
        assertThat(events.log).containsExactly("ready");
        scheduler.advance(20_000);
        assertThat(lastHeartbeatSequence()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"op\":10}", "{\"op\":10,\"d\":null}", "{\"op\":10,\"d\":[]}", "{\"op\":10,\"d\":{}}",
            "{\"op\":10,\"d\":{\"heartbeat_interval\":null}}", "{\"op\":10,\"d\":{\"heartbeat_interval\":\"1\"}}",
            "{\"op\":10,\"d\":{\"heartbeat_interval\":0}}", "{\"op\":10,\"d\":{\"heartbeat_interval\":-5}}" })
    void anUnusableHelloLosesTheConnection(String hello) {
        start();
        open();

        receive(hello);

        assertThat(transport.aborted()).isTrue();
        assertThat(transport.sent()).isEmpty();
        assertThat(events.log).hasSize(1);
        assertThat(delayUntilNextConnect()).isEqualTo(750);
    }

    @Test
    void numbersOfAnyTypeAreAccepted() {
        start();
        open();
        receive("{\"op\":10.0,\"d\":{\"heartbeat_interval\":4.0e4}}");
        assertThat(lastOp()).isEqualTo(2);
        receive(READY);
        receive("{\"op\":0,\"s\":5000000000,\"t\":\"OTHER\",\"d\":{}}");

        scheduler.advance(20_000);

        assertThat(lastHeartbeatSequence()).isEqualTo(5_000_000_000L);
    }

    @Test
    void anUnexpectedFailureLosesTheConnection() {
        becomeReady();
        transport.connection(0).failSends(new IllegalStateException("with " + TOKEN));

        scheduler.advance(20_000);

        assertThat(transport.aborted()).isTrue();
        assertThat(events.log).hasSize(2).last().asString()
                .startsWith("disconnected").contains("IllegalStateException").doesNotContain(TOKEN);
        assertThat(delayUntilNextConnect()).isEqualTo(750);
    }

    @Test
    void anErrorWhileConnectingLeadsToANewAttempt() {
        List<Error> errors = new ArrayList<>(List.of(new NoClassDefFoundError("with " + TOKEN), new LinkageError()));
        gateway = new DiscordGateway(transport, scheduler, () -> random, () -> {
            if (!errors.isEmpty()) {
                throw errors.remove(0);
            }
            return gatewayBot;
        }, null, TOKEN, DiscordGateway.intents(true), events);
        gateway.start();
        scheduler.advance(0);

        assertThat(events.log).hasSize(1).first().asString()
                .startsWith("disconnected").contains("NoClassDefFoundError").doesNotContain(TOKEN);
        assertThat(delayUntilNextConnect()).as("after two failures").isEqualTo(750 + 1_500);
        assertThat(events.log).hasSize(2);
    }

    @Test
    void anInvalidUrlIsRetriedWithBackoff() {
        start("wss://not a host");

        assertThat(events.log).hasSize(1);
        scheduler.advance(750);
        assertThat(events.log).hasSize(2);
        assertThat(scheduler.activeTimers()).isEqualTo(1);
    }

    @Test
    void theReasonOfAFailedConnectDoesNotQuoteTheCause() {
        start();

        transport.failConnect(new ConnectException("with " + TOKEN));
        scheduler.advance(0);

        assertThat(events.log).hasSize(1).first().asString().contains("ConnectException").doesNotContain(TOKEN);
    }

    @Test
    void failedConnectsDoNotDelayTheAnswerToAnInvalidSession() {
        becomeReady();
        close(-1);
        for (int i = 0; i < 10; i++) {
            delayUntilNextConnect();
            transport.failConnect(new ConnectException("unreachable"));
        }
        delayUntilNextConnect();
        open();
        receive(HELLO);

        receive("{\"op\":9,\"d\":false}");

        assertThat(delayUntilNextConnect()).isEqualTo(3_000);
    }

    @Test
    void aStableMinuteForgetsTheInvalidSessions() {
        start();
        for (int i = 0; i < 6; i++) {
            open();
            receive(HELLO);
            receive("{\"op\":9,\"d\":false}");
            delayUntilNextConnect();
        }
        open();
        receive(HELLO);
        receive(READY);
        scheduler.advance(20_000);
        receive(ACK);
        scheduler.advance(40_000);

        receive("{\"op\":9,\"d\":false}");

        assertThat(delayUntilNextConnect()).isEqualTo(3_000);
    }

    @Test
    void anIdentifyAfterAClosedSessionWaitsFiveSeconds() {
        becomeReady();

        close(4009);

        assertThat(delayUntilNextConnect()).isEqualTo(5_000);
        transport.failConnect(new ConnectException("refused"));
        assertThat(delayUntilNextConnect()).as("only the first wait is longer").isEqualTo(1_500);
    }

    @Test
    void anIdentifyAfterAnUnansweredOneWaitsFiveSeconds() {
        start();
        open();
        receive(HELLO);
        assertThat(lastOp()).isEqualTo(2);

        close(4000);
        assertThat(delayUntilNextConnect()).isEqualTo(5_000);

        // no Identify was sent on this connection
        open();
        close(4000);
        assertThat(delayUntilNextConnect()).isEqualTo(1_500);
    }

    @Test
    void aResumeAfterAnIdentifyKeepsTheNormalBackoff() {
        becomeReady();

        close(4000);

        assertThat(delayUntilNextConnect()).isEqualTo(750);
    }

    @Test
    void anIdentifyAfterThreeFailedResumesWaitsFiveSeconds() {
        random = 0;
        becomeReady();
        for (int i = 0; i < 3; i++) {
            loseAndReconnect(4000);
            receive(HELLO);
        }

        close(4000);

        assertThat(delayUntilNextConnect()).as("the backoff alone is 4 s").isEqualTo(5_000);
    }

    @Test
    void anIdentifyAfterAnInvalidSessionHasItsOwnDelay() {
        random = 0;
        becomeReady();

        receive("{\"op\":9,\"d\":false}");

        assertThat(delayUntilNextConnect()).isEqualTo(1_000);
    }
}
