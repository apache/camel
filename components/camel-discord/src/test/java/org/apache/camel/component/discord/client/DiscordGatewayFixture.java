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

import org.apache.camel.component.discord.DiscordException;
import org.apache.camel.util.json.JsonObject;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Plays the server side of the gateway in virtual time: no test waits.
 */
abstract class DiscordGatewayFixture {

    static final String TOKEN = "secret-token";
    static final String FIRST_URL = "wss://gateway.test";
    static final String QUERY = "/?v=10&encoding=json";
    static final String HELLO = "{\"op\":10,\"d\":{\"heartbeat_interval\":40000}}";
    static final String READY = """
            {"op":0,"s":1,"t":"READY","d":{"session_id":"session-1",\
            "resume_gateway_url":"wss://resume.test","user":{"id":"42"}}}""";
    static final String RESUMED = "{\"op\":0,\"s\":9,\"t\":\"RESUMED\",\"d\":{}}";
    static final String ACK = "{\"op\":11}";
    static final long MINUTE = 60_000;

    final FakeScheduler scheduler = new FakeScheduler();
    final FakeTransport transport = new FakeTransport();
    final RecordingListener events = new RecordingListener();
    double random = 0.5;
    int gatewayBotCalls;
    CompletableFuture<JsonObject> gatewayBot = CompletableFuture.completedFuture(gatewayBot(FIRST_URL, 1000, 0));
    DiscordGateway gateway;

    void create(String gatewayUrl) {
        gateway = new DiscordGateway(transport, scheduler, () -> random, () -> {
            gatewayBotCalls++;
            return gatewayBot;
        }, gatewayUrl, TOKEN, DiscordGateway.intents(true), events);
    }

    void start() {
        start(null);
    }

    void start(String gatewayUrl) {
        create(gatewayUrl);
        gateway.start();
        scheduler.advance(0);
    }

    void open() {
        transport.open();
        transport.completeConnect();
        scheduler.advance(0);
    }

    void receive(String frame) {
        transport.receive(frame);
        scheduler.advance(0);
    }

    void close(int code) {
        transport.serverClose(code);
        scheduler.advance(0);
    }

    void becomeReady() {
        start();
        open();
        receive(HELLO);
        receive(READY);
        assertThat(events.log).containsExactly("ready");
    }

    // both URLs come from Discord
    void becomeReady(String firstUrl, String resumeUrl) {
        gatewayBot = CompletableFuture.completedFuture(gatewayBot(firstUrl, 1000, 0));
        start();
        open();
        receive(HELLO);
        receive(READY.replace("wss://resume.test", resumeUrl));
    }

    void loseAndReconnect(int code) {
        close(code);
        delayUntilNextConnect();
        open();
    }

    // moves the time to the next connect, in steps of 10 ms
    long delayUntilNextConnect() {
        int before = transport.connects().size();
        long start = scheduler.now();
        scheduler.advance(0);
        while (transport.connects().size() == before) {
            assertThat(scheduler.now() - start).as("time without a new connect").isLessThan(2 * MINUTE);
            scheduler.advance(10);
        }
        return scheduler.now() - start;
    }

    int lastOp() {
        return ((Number) transport.lastSent().get("op")).intValue();
    }

    long lastHeartbeatSequence() {
        assertThat(lastOp()).isEqualTo(1);
        return ((Number) transport.lastSent().get("d")).longValue();
    }

    long heartbeats() {
        return transport.sent().stream().filter(frame -> ((Number) frame.get("op")).intValue() == 1).count();
    }

    void assertResumeSent(String session, long sequence) {
        assertThat(lastOp()).isEqualTo(6);
        JsonObject data = transport.lastSent().getJsonObject("d");
        assertThat(data).containsEntry("session_id", session);
        assertThat(((Number) data.get("seq")).longValue()).isEqualTo(sequence);
    }

    static String message(long sequence, String content) {
        return "{\"op\":0,\"s\":" + sequence + ",\"t\":\"MESSAGE_CREATE\",\"d\":{\"content\":\"" + content + "\"}}";
    }

    static JsonObject gatewayBot(String url, int remaining, long resetAfter) {
        JsonObject limit = new JsonObject();
        limit.put("remaining", remaining);
        limit.put("reset_after", resetAfter);
        JsonObject answer = new JsonObject();
        answer.put("url", url);
        answer.put("session_start_limit", limit);
        return answer;
    }

    static final class RecordingListener implements DiscordGateway.Listener {

        final List<String> log = new ArrayList<>();
        DiscordException fatal;
        RuntimeException failure;
        Runnable onEvent = () -> {
        };

        @Override
        public void onReady() {
            record("ready");
        }

        @Override
        public void onMessage(JsonObject message, String ownUserId) {
            record("message " + message.get("content") + " for " + ownUserId);
        }

        @Override
        public void onDisconnected(String reason) {
            record("disconnected " + reason);
        }

        @Override
        public void onFatal(DiscordException cause) {
            fatal = cause;
            record("fatal");
        }

        private void record(String event) {
            log.add(event);
            onEvent.run();
            if (failure != null) {
                throw failure;
            }
        }
    }
}
