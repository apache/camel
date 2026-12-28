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
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.apache.camel.component.discord.DiscordException;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Connecting, identifying, heartbeats and dispatches.
 */
class DiscordGatewayTest extends DiscordGatewayFixture {

    @Test
    void identifiesAfterHello() {
        start();
        open();
        assertThat(transport.sent()).isEmpty();

        receive(HELLO);

        assertThat(transport.connects()).containsExactly(URI.create("wss://gateway.test/?v=10&encoding=json"));
        assertThat(transport.sent()).hasSize(1);
        assertThat(lastOp()).isEqualTo(2);
        JsonObject data = transport.lastSent().getJsonObject("d");
        assertThat(data).containsEntry("token", TOKEN);
        assertThat(((Number) data.get("intents")).intValue()).isEqualTo(33280);
        assertThat(data.getJsonObject("properties"))
                .containsEntry("browser", "camel").containsEntry("device", "camel").containsKey("os");
    }

    @Test
    void withoutContentTheIntentIsNotRequested() {
        assertThat(DiscordGateway.intents(false)).isEqualTo(512);
        assertThat(DiscordGateway.intents(true)).isEqualTo(33280);
    }

    @Test
    void aConfiguredUrlReplacesTheReturnedOne() {
        start("wss://configured.test/");

        assertThat(gatewayBotCalls).as("asked for the quota").isEqualTo(1);
        assertThat(transport.connects()).containsExactly(URI.create("wss://configured.test" + QUERY));
    }

    @Test
    void aSecondStartIsIgnored() {
        start();
        open();

        gateway.start();
        scheduler.advance(0);

        assertThat(gatewayBotCalls).isEqualTo(1);
        assertThat(transport.connects()).hasSize(1);
        assertThat(transport.aborted()).isFalse();
    }

    @Test
    void aSecondHelloIsIgnored() {
        start();
        open();
        receive(HELLO);
        receive(HELLO);
        assertThat(transport.sent()).as("one Identify").hasSize(1);

        receive(READY);
        scheduler.advance(10_000);
        receive(HELLO);
        receive("{\"op\":10,\"d\":null}");
        assertThat(transport.sent()).hasSize(1);
        scheduler.advance(10_000);

        assertThat(heartbeats()).as("the heartbeats keep their rhythm").isEqualTo(1);
        assertThat(events.log).containsExactly("ready");
    }

    @Test
    void helloDuringTheHandshakeIsAnswered() {
        start();
        transport.open();
        transport.receive(HELLO);
        scheduler.advance(0);
        assertThat(lastOp()).isEqualTo(2);

        transport.completeConnect();
        receive(READY);

        assertThat(events.log).containsExactly("ready");
    }

    @Test
    void callbacksAreMovedToTheScheduler() {
        CompletableFuture<JsonObject> answer = gatewayBot;
        gatewayBot = new CompletableFuture<>();
        start();

        gatewayBot.complete(answer.join());
        assertThat(transport.connects()).isEmpty();
        scheduler.advance(0);
        assertThat(transport.connects()).hasSize(1);

        transport.open();
        transport.receive(HELLO);
        assertThat(transport.sent()).isEmpty();
        scheduler.advance(0);
        assertThat(transport.sent()).hasSize(1);

        transport.receive(READY);
        transport.serverClose(4000);
        transport.failConnect(new ConnectException());
        assertThat(events.log).isEmpty();
        scheduler.advance(0);
        assertThat(events.log).hasSize(2).startsWith("ready");
    }

    @Test
    void firstHeartbeatIsJittered() {
        becomeReady();

        scheduler.advance(19_999);
        assertThat(heartbeats()).isZero();
        scheduler.advance(1);
        assertThat(heartbeats()).isEqualTo(1);
        receive(ACK);
        scheduler.advance(39_999);
        assertThat(heartbeats()).isEqualTo(1);
        scheduler.advance(1);
        assertThat(heartbeats()).isEqualTo(2);
    }

    @Test
    void heartbeatCarriesTheLastSequence() {
        start();
        open();
        receive(HELLO);
        receive("{\"op\":1}");
        assertThat(lastOp()).isEqualTo(1);
        assertThat(transport.lastSent()).containsEntry("d", null);

        receive(READY);
        receive("{\"op\":0,\"s\":5,\"t\":\"TYPING_START\",\"d\":{}}");
        scheduler.advance(20_000);

        assertThat(lastOp()).isEqualTo(1);
        assertThat(lastHeartbeatSequence()).isEqualTo(5);
    }

    @Test
    void answersAHeartbeatRequest() {
        becomeReady();

        receive("{\"op\":1,\"d\":null}");

        assertThat(heartbeats()).isEqualTo(1);
    }

    @Test
    void aRequestedHeartbeatIsNotTakenForAMissedAck() {
        becomeReady();
        scheduler.advance(19_999);
        receive("{\"op\":1}");

        scheduler.advance(1);

        assertThat(transport.aborted()).isFalse();
        assertThat(heartbeats()).isEqualTo(2);
    }

    @Test
    void passesTheOwnUserId() {
        becomeReady();
        receive(message(2, "one"));
        loseAndReconnect(4000);
        receive(HELLO);
        receive(RESUMED);
        receive(message(10, "two"));

        assertThat(events.log).contains("message one for 42", "message two for 42");
    }

    @Test
    void otherDispatchesAreIgnored() {
        becomeReady();

        receive("{\"op\":0,\"s\":2,\"t\":\"MESSAGE_UPDATE\",\"d\":{\"content\":\"edited\"}}");

        assertThat(events.log).containsExactly("ready");
    }

    @Test
    void aFailingListenerDoesNotBreakTheSession() {
        events.failure = new IllegalStateException("listener");
        becomeReady();
        receive(message(2, "one"));
        receive(message(3, "two"));
        scheduler.advance(20_000);
        assertThat(heartbeats()).isEqualTo(1);
        assertThat(transport.aborted()).isFalse();

        loseAndReconnect(4000);
        receive(HELLO);

        assertResumeSent("session-1", 3);
        assertThat(events.log).contains("message one for 42", "message two for 42");
    }

    @ParameterizedTest
    @ValueSource(ints = { 401, 403 })
    void aRejectedTokenIsFatal(int status) {
        DiscordException rejected = new DiscordException(status, 0, "rejected");
        gatewayBot = CompletableFuture.failedFuture(rejected);

        start();

        assertThat(events.log).containsExactly("fatal");
        assertThat(events.fatal).isSameAs(rejected);
        scheduler.advance(60 * MINUTE);
        assertThat(gatewayBotCalls).isEqualTo(1);
    }

    @Test
    void aForbiddenGatewayBotIsRetriedAfterTheFirstReady() {
        CompletableFuture<JsonObject> answer = gatewayBot;
        becomeReady();
        gatewayBot = CompletableFuture.failedFuture(new DiscordException(403, 0, "from a proxy"));
        close(4009);
        scheduler.advance(5_000);
        assertThat(gatewayBotCalls).isEqualTo(2);
        assertThat(events.log).last().asString().startsWith("disconnected").contains("from a proxy");

        gatewayBot = answer;

        assertThat(delayUntilNextConnect()).as("the second wait").isEqualTo(1_500);
        assertThat(events.fatal).isNull();
    }

    @ParameterizedTest
    @CsvSource({ "401, 0", "403, 40001" })
    void aRejectionByDiscordIsFatalAlsoAfterTheFirstReady(int status, int code) {
        becomeReady();
        DiscordException rejected = new DiscordException(status, code, "rejected");
        gatewayBot = CompletableFuture.failedFuture(rejected);

        close(4009);
        scheduler.advance(60 * MINUTE);

        assertThat(events.fatal).isSameAs(rejected);
        assertThat(gatewayBotCalls).isEqualTo(2);
    }

    @Test
    void aServerErrorOnGatewayBotIsRetried() {
        CompletableFuture<JsonObject> answer = gatewayBot;
        gatewayBot = CompletableFuture.failedFuture(new DiscordException(503, 0, "unavailable"));
        start();
        assertThat(events.log).hasSize(1).first().asString().startsWith("disconnected").contains("unavailable");
        assertThat(transport.connects()).isEmpty();

        gatewayBot = answer;
        scheduler.advance(750);

        assertThat(transport.connects()).hasSize(1);
    }

    @Test
    void waitsWhenTheIdentifyQuotaIsUsedUp() {
        gatewayBot = CompletableFuture.completedFuture(gatewayBot(FIRST_URL, 0, 5_000));
        start();
        gatewayBot = CompletableFuture.completedFuture(gatewayBot(FIRST_URL, 1000, 0));

        assertThat(events.log).hasSize(1).first().asString()
                .startsWith("disconnected").contains("daily limit").contains("5 s");
        scheduler.advance(4_999);
        assertThat(transport.connects()).isEmpty();
        assertThat(gatewayBotCalls).isEqualTo(1);
        scheduler.advance(1);

        assertThat(transport.connects()).hasSize(1);
        assertThat(events.log).as("told once").hasSize(1);
    }

    @Test
    void theIdentifyQuotaAlsoAppliesToAConfiguredUrl() {
        gatewayBot = CompletableFuture.completedFuture(gatewayBot(FIRST_URL, 0, 5_000));
        start("wss://configured.test");
        gatewayBot = CompletableFuture.completedFuture(gatewayBot(FIRST_URL, 1000, 0));

        scheduler.advance(4_999);
        assertThat(transport.connects()).isEmpty();
        scheduler.advance(1);

        assertThat(transport.connects()).containsExactly(URI.create("wss://configured.test" + QUERY));
    }

    @Test
    void aDayOfInvalidSessionsStaysWithinTheIdentifyQuota() {
        long day = 24 * 60 * MINUTE;
        int remaining = 1000;
        int answered = 0;
        // the shortest delays that are possible
        random = 0;
        gatewayBot = CompletableFuture.completedFuture(gatewayBot(FIRST_URL, remaining, day));
        start("wss://configured.test");

        int identifies = 0;
        while (scheduler.now() < day) {
            if (transport.connects().size() > answered) {
                answered++;
                open();
                receive(HELLO);
                identifies += transport.sent().stream().anyMatch(frame -> ((Number) frame.get("op")).intValue() == 2) ? 1 : 0;
                remaining = Math.max(0, remaining - 1);
                gatewayBot = CompletableFuture.completedFuture(gatewayBot(FIRST_URL, remaining, day - scheduler.now()));
                receive("{\"op\":9,\"d\":false}");
            }
            scheduler.advance(1_000);
        }

        assertThat(identifies).as("the quota is reached and not exceeded").isEqualTo(1000);
        assertThat(events.log).last().asString().contains("daily limit");
    }

    @Test
    void anUnusableAnswerOfGatewayBotIsRetriedWithBackoff() {
        random = 1.0;
        List<JsonObject> answers = List.of(gatewayBot(FIRST_URL, 0, 0), gatewayBot(null, 1000, 0), new JsonObject());
        gatewayBot = CompletableFuture.completedFuture(answers.get(0));
        start();
        gatewayBot = CompletableFuture.completedFuture(answers.get(1));
        scheduler.advance(1_000);
        gatewayBot = CompletableFuture.completedFuture(answers.get(2));
        scheduler.advance(2_000);

        assertThat(events.log).hasSize(3);
        assertThat(gatewayBotCalls).isEqualTo(3);
        assertThat(transport.connects()).isEmpty();
        assertThat(scheduler.activeTimers()).isEqualTo(1);
    }
}
