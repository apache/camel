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
import java.net.URI;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Resuming the session, or giving it up.
 */
class DiscordGatewayResumeTest extends DiscordGatewayFixture {

    @Test
    void aMissedAckReconnectsAndResumes() {
        becomeReady();
        receive(message(5, "hi"));
        scheduler.advance(20_000);
        assertThat(transport.aborted()).isFalse();

        scheduler.advance(40_000);
        assertThat(transport.aborted()).isTrue();
        assertThat(transport.closedWith()).isNull();
        delayUntilNextConnect();
        open();
        receive(HELLO);

        assertThat(transport.connects()).hasSize(2).last().isEqualTo(URI.create("wss://resume.test" + QUERY));
        assertResumeSent("session-1", 5);
        assertThat(transport.lastSent().getJsonObject("d")).containsEntry("token", TOKEN);
    }

    @Test
    void messagesReplayedBeforeResumedAreDelivered() {
        becomeReady();
        loseAndReconnect(4000);
        receive(HELLO);

        receive(message(6, "replayed"));
        receive(RESUMED);

        assertThat(events.log).containsSubsequence("ready", "message replayed for 42", "ready");
    }

    @Test
    void reconnectRequestResumes() {
        becomeReady();

        receive("{\"op\":7,\"d\":null}");
        assertThat(transport.aborted()).isTrue();
        assertThat(transport.closedWith()).isNull();
        scheduler.advance(750);
        open();
        receive(HELLO);

        assertResumeSent("session-1", 1);
    }

    @Test
    void invalidSessionIdentifiesAgain() {
        becomeReady();

        receive("{\"op\":9,\"d\":false}");
        assertThat(transport.aborted()).isTrue();
        scheduler.advance(2_999);
        assertThat(transport.connects()).hasSize(1);
        scheduler.advance(1);
        assertThat(transport.connects()).hasSize(2).last().isEqualTo(URI.create(FIRST_URL + QUERY));
        open();
        receive(HELLO);

        assertThat(lastOp()).isEqualTo(2);
        receive("{\"op\":1}");
        assertThat(transport.lastSent()).as("the sequence of the old session is gone").containsEntry("d", null);
    }

    @Test
    void resumableInvalidSessionResumes() {
        becomeReady();

        receive("{\"op\":9,\"d\":true}");
        assertThat(transport.aborted()).isTrue();
        scheduler.advance(2_999);
        assertThat(transport.connects()).hasSize(1);
        scheduler.advance(1);
        open();
        receive(HELLO);

        assertResumeSent("session-1", 1);
    }

    @ParameterizedTest
    @ValueSource(ints = { 1000, 1001 })
    void aNormalCloseByTheServerResumes(int code) {
        becomeReady();
        receive(message(5, "before the close"));

        loseAndReconnect(code);
        receive(HELLO);

        assertThat(transport.connects().get(1)).isEqualTo(URI.create("wss://resume.test" + QUERY));
        assertResumeSent("session-1", 5);
    }

    @ParameterizedTest
    @ValueSource(ints = { 4007, 4009 })
    void aCloseThatEndsTheSessionIdentifiesAgain(int code) {
        becomeReady();

        loseAndReconnect(code);
        receive(HELLO);

        assertThat(transport.connects().get(1)).isEqualTo(URI.create(FIRST_URL + QUERY));
        assertThat(lastOp()).isEqualTo(2);
        assertThat(events.log).hasSize(2).last().asString().contains(String.valueOf(code));
    }

    @Test
    void threeFailedResumesFallBackToIdentify() {
        becomeReady();
        for (int i = 0; i < 3; i++) {
            loseAndReconnect(4000);
            receive(HELLO);
            assertResumeSent("session-1", 1);
        }

        loseAndReconnect(4000);
        receive(HELLO);

        assertThat(transport.connects()).hasSize(5).last().isEqualTo(URI.create(FIRST_URL + QUERY));
        assertThat(lastOp()).isEqualTo(2);
    }

    @Test
    void aLongOutageKeepsTheSession() {
        becomeReady();
        receive(message(5, "before the outage"));
        close(-1);
        for (int i = 0; i < 10; i++) {
            delayUntilNextConnect();
            transport.failConnect(new ConnectException("unreachable"));
        }

        delayUntilNextConnect();
        open();
        receive(HELLO);

        assertThat(transport.connects()).hasSize(12);
        assertResumeSent("session-1", 5);
        receive(message(6, "missed"));
        assertThat(events.log).last().isEqualTo("message missed for 42");
    }

    @Test
    void theFirstUrlIsUsedAfterThreeConnectionsWithoutHello() {
        URI first = URI.create(FIRST_URL + QUERY);
        URI resume = URI.create("wss://resume.test" + QUERY);
        becomeReady();
        close(4000);

        // refused, closed before Hello, and silent until the timeout
        delayUntilNextConnect();
        transport.failConnect(new ConnectException("refused"));
        delayUntilNextConnect();
        open();
        close(-1);
        delayUntilNextConnect();
        scheduler.advance(20_000);
        delayUntilNextConnect();
        transport.failConnect(new ConnectException("refused"));
        delayUntilNextConnect();
        assertThat(transport.connects()).containsExactly(first, resume, resume, resume, first, first);

        open();
        receive(HELLO);
        assertResumeSent("session-1", 1);
        assertThat(gatewayBotCalls).isEqualTo(1);

        close(4000);
        delayUntilNextConnect();
        assertThat(transport.connects()).as("back to normal after a Hello").last().isEqualTo(resume);
    }

    @Test
    void failedConnectsBetweenResumesDoNotCountAsResumes() {
        becomeReady();
        for (int i = 0; i < 3; i++) {
            close(4000);
            delayUntilNextConnect();
            transport.failConnect(new ConnectException("unreachable"));
            delayUntilNextConnect();
            open();
            receive(HELLO);
            assertResumeSent("session-1", 1);
        }

        loseAndReconnect(4000);
        receive(HELLO);

        assertThat(lastOp()).as("three resumes were sent in vain").isEqualTo(2);
    }

    @Test
    void aSuccessfulResumeStartsTheCountOfFailedOnesAgain() {
        becomeReady();
        for (int i = 0; i < 6; i++) {
            loseAndReconnect(4000);
            receive(HELLO);
            assertThat(lastOp()).isEqualTo(6);
            if (i % 2 == 1) {
                receive(RESUMED);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "ws://evil.test", "http://evil.test", "evil", "" })
    void anUnsafeResumeUrlIsNotUsed(String url) {
        becomeReady(FIRST_URL, url);

        loseAndReconnect(4000);
        receive(HELLO);

        assertThat(transport.connects().get(1)).isEqualTo(URI.create(FIRST_URL + QUERY));
        assertThat(lastOp()).isEqualTo(6);
    }

    @Test
    void aPlainResumeUrlIsUsedAfterAPlainStart() {
        becomeReady("ws://localhost:1234", "ws://localhost:5678");

        loseAndReconnect(4000);

        assertThat(transport.connects().get(1)).isEqualTo(URI.create("ws://localhost:5678" + QUERY));
    }

    @Test
    void aReadyWithoutDetailsStillCounts() {
        start();
        open();
        receive(HELLO);
        receive("{\"op\":0,\"s\":1,\"t\":\"READY\",\"d\":{\"session_id\":7,\"user\":\"x\"}}");
        assertThat(events.log).containsExactly("ready");

        close(4000);
        assertThat(delayUntilNextConnect()).as("between two Identifies").isEqualTo(5_000);
        open();
        receive(HELLO);

        assertThat(lastOp()).as("there is no session to resume").isEqualTo(2);
    }

    @Test
    void aConfiguredUrlIsAlsoUsedToResume() {
        start("wss://configured.test");
        open();
        receive(HELLO);
        receive(READY);

        loseAndReconnect(4000);
        receive(HELLO);

        assertThat(transport.connects().get(1)).isEqualTo(URI.create("wss://configured.test" + QUERY));
        assertResumeSent("session-1", 1);
    }
}
