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

import java.util.Collection;

import org.apache.camel.ServiceStatus;
import org.apache.camel.component.discord.client.RawWebSocketServer.Peer;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.health.HealthCheck.Result;
import org.apache.camel.health.HealthCheck.State;
import org.apache.camel.health.HealthCheckHelper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DiscordConsumerHealthCheckTest extends DiscordConsumerFixture {

    @Test
    void isUpWhenReady() throws Exception {
        startRoute("", received::add);

        Result result = check();

        assertThat(result.getState()).isEqualTo(State.UP);
        assertThat(result.getCheck().getId()).isEqualTo("consumer:discord-" + ROUTE);
        assertThat(result.getCheck().getGroup()).isEqualTo("camel");
    }

    @Test
    void isDownWhileDisconnected() throws Exception {
        Peer peer = startRoute("", received::add);

        peer.drop();

        Result down = awaitDown();
        assertThat(down.getMessage()).hasValueSatisfying(
                message -> assertThat(message).contains("The connection to the Discord gateway was lost"));
        assertThat(down.getError()).isEmpty();
        assertDetails(down);

        Peer resumed = gateway.accept();
        hello(resumed);
        resumed.sendText("{\"op\":0,\"s\":2,\"t\":\"RESUMED\",\"d\":{}}");
        waitFor().until(() -> check().getState() == State.UP);
    }

    @Test
    void isDownAfterAFatalError() throws Exception {
        Peer peer = startRoute("", received::add);
        send(peer, text("private words"));
        awaitBodies("private words");

        peer.sendClose(4014, "");

        Result down = awaitDown();
        assertThat(down.getMessage()).contains(
                "Message Content intent is not enabled for this bot in the developer portal");
        assertThat(down.getError()).containsInstanceOf(DiscordException.class);
        assertDetails(down);
        assertThat(down.getMessage() + " " + down.getError() + " " + down.getDetails())
                .doesNotContain(TOKEN, "private words");
        assertThat(context.getRouteController().getRouteStatus(ROUTE)).isEqualTo(ServiceStatus.Started);
    }

    @Test
    void isDownWhenOnlyTheComponentIsStopped() throws Exception {
        startRoute("", received::add);

        context.getComponent("discord").stop();

        Result down = check();
        assertThat(down.getState()).isEqualTo(State.DOWN);
        assertThat(down.getMessage()).isPresent();
        assertDetails(down);
    }

    @Test
    void theHealthOfTheContextIncludesTheConsumer() throws Exception {
        Peer peer = startRoute("", received::add);
        assertThat(consumerResults()).singleElement()
                .satisfies(result -> assertThat(result.getState()).isEqualTo(State.UP));

        peer.sendClose(4014, "");

        waitFor().untilAsserted(() -> assertThat(consumerResults()).singleElement().satisfies(result -> {
            assertThat(result.getState()).isEqualTo(State.DOWN);
            assertThat(result.getMessage()).hasValueSatisfying(
                    message -> assertThat(message).contains("Message Content intent"));
            assertThat(result.getDetails().toString()).doesNotContain(TOKEN);
        }));
    }

    @Test
    void aStoppedConsumerHasNoHealthCheck() throws Exception {
        startRoute("", received::add);
        DiscordConsumer consumer = consumer();

        context.getRouteController().stopRoute(ROUTE);

        assertThat(consumer.getHealthCheck()).isNull();
    }

    private Result check() {
        HealthCheck check = consumer().getHealthCheck();
        assertThat(check).isInstanceOf(DiscordConsumerHealthCheck.class);
        return check.call();
    }

    private Result awaitDown() {
        waitFor().until(() -> check().getState() == State.DOWN);
        return check();
    }

    private Collection<Result> consumerResults() {
        return HealthCheckHelper.invokeReadiness(context).stream()
                .filter(result -> result.getCheck().getId().equals("consumer:" + ROUTE))
                .toList();
    }

    private static void assertDetails(Result result) {
        assertThat(result.getDetails()).containsEntry("channel.id", "1").containsEntry("route.id", ROUTE);
    }
}
