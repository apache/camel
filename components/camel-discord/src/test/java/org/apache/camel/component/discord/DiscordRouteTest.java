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

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.discord.MockDiscordServer.Request;
import org.apache.camel.component.discord.client.RawWebSocketServer.Peer;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/** The whole component, in a route that starts with the context. */
class DiscordRouteTest extends DiscordConsumerFixture {

    @Test
    void bridgesTwoChannels() throws Exception {
        addBridge();
        Peer peer = connect(context::start);

        send(peer, text("hello"));

        waitFor().untilAsserted(() -> assertThat(rest.requests()).anySatisfy(this::isThePost));
        assertThat(rest.requests()).filteredOn(request -> request.method().equals("POST")).hasSize(1);
    }

    @Test
    void aRejectedTokenFailsTheStart() throws Exception {
        addBridge();
        CompletableFuture<Void> started = inBackground(context::start);
        gateway.accept().sendClose(4004, "");

        Throwable failure = catchThrowable(() -> started.get(WAIT, TimeUnit.SECONDS));

        assertThat(failure).isInstanceOf(ExecutionException.class)
                .rootCause().isInstanceOf(DiscordException.class).hasMessage("Discord rejected the bot token");
        StringWriter trace = new StringWriter();
        failure.printStackTrace(new PrintWriter(trace));
        assertThat(trace.toString()).doesNotContain(TOKEN);
    }

    @Test
    void recoversFromADroppedSocket() throws Exception {
        addBridge();
        Peer peer = connect(context::start);
        assertThat(peer.pollText(WAIT, TimeUnit.SECONDS)).contains("\"op\":2");

        peer.drop();
        Peer next = gateway.accept();
        hello(next);
        assertThat(next.pollText(WAIT, TimeUnit.SECONDS)).contains("\"op\":6").contains("session-1");
        next.sendText("{\"op\":0,\"s\":2,\"t\":\"RESUMED\",\"d\":{}}");
        send(next, text("hello"));

        waitFor().untilAsserted(() -> assertThat(rest.requests()).anySatisfy(this::isThePost));
    }

    private void addBridge() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(uri("1", "")).to(uri("2", ""));
            }
        });
    }

    private void isThePost(Request request) {
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.uri()).isEqualTo("/channels/2/messages");
        assertThat(json(request.body()).get("content")).isEqualTo("hello");
    }
}
