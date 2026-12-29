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

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Exchange;
import org.apache.camel.component.discord.MockDiscordServer.Response;
import org.apache.camel.component.discord.client.RawWebSocketServer.Peer;
import org.apache.camel.health.HealthCheck.Result;
import org.apache.camel.health.HealthCheck.State;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** A virtual machine error stops the consumer until the route is restarted. */
class DiscordConsumerFatalErrorTest extends DiscordConsumerFixture {

    private final CountDownLatch release = new CountDownLatch(1);

    @Test
    void stopsConsumingUntilARestart() throws Exception {
        Peer peer = startRoute("", this::failOnOom);
        deliver(text("oom"));
        deliver(text("next"));
        release.countDown();

        // it leaves the gateway
        assertThat(peer.pollCloseCode(WAIT, TimeUnit.SECONDS)).isEqualTo(1000);
        DiscordConsumer consumer = consumer();
        assertThat(consumer.getFatalError()).isInstanceOf(OutOfMemoryError.class);
        assertThat(consumer.isRunAllowed()).isFalse();
        waitFor().until(() -> pools.get(0).getQueue().isEmpty() && pools.get(0).getActiveCount() == 0);
        deliver(text("late"));
        waitFor().until(() -> pools.get(0).getQueue().isEmpty() && pools.get(0).getActiveCount() == 0);
        assertThat(bodies()).containsExactly("oom");
        Result health = consumer.getHealthCheck().call();
        assertThat(health.getState()).isEqualTo(State.DOWN);
        assertThat(health.getError()).containsSame(consumer.getFatalError());

        context.getRouteController().stopRoute(ROUTE);
        Peer again = startAgain();
        send(again, text("good"));

        awaitBodies("oom", "good");
        assertThat(consumer().getFatalError()).isNull();
        assertThat(consumer().getHealthCheck().call().getState()).isEqualTo(State.UP);
    }

    @Test
    void leavesTheGatewayAfterAFatalErrorDuringTheStart() throws Exception {
        release.countDown();
        DiscordConsumer consumer = (DiscordConsumer) context
                .getEndpoint(uri("1", "&exceptionHandler=#failures"), DiscordEndpoint.class)
                .createConsumer(this::failOnOom);
        rest.respondWith(request -> {
            // now the consumer waits for the gateway
            consumer.onMessage(json(text("oom")), OWN_ID);
            waitFor().until(() -> consumer.getFatalError() != null);
            return new Response(200, "{\"url\":\"wss://unused.test\"}");
        });
        context.start();

        Peer peer = connect(consumer::start);

        assertThat(peer.pollCloseCode(WAIT, TimeUnit.SECONDS)).isEqualTo(1000);
        assertThat(consumer.getConnection()).isNull();
        consumer.stop();
    }

    private void failOnOom(Exchange exchange) throws InterruptedException {
        received.add(exchange);
        awaitLatch(release);
        if ("oom".equals(exchange.getMessage().getBody())) {
            throw new OutOfMemoryError("on purpose");
        }
    }
}
