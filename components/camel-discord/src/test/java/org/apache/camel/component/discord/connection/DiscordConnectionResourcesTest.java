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

import java.net.http.HttpClient;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.apache.camel.component.discord.DiscordComponent;
import org.apache.camel.component.discord.MockDiscordServer;
import org.apache.camel.component.discord.client.RawWebSocketServer;
import org.apache.camel.component.discord.connection.DiscordConnectionRegistry.Key;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class DiscordConnectionResourcesTest extends DiscordConnectionFixture {

    // an HTTP client that is not shut down lives until the garbage collector finds it, so its threads do not show it
    @Test
    void theHttpClientIsShutDown() throws Exception {
        HttpClient used = mock(HttpClient.class);
        HttpClient unused = mock(HttpClient.class);
        try (DefaultCamelContext context = new DefaultCamelContext();
             MockedStatic<HttpClient> clients = mockStatic(HttpClient.class)) {
            clients.when(HttpClient::newHttpClient).thenReturn(used, unused);
            DiscordConnection connection = DiscordConnection.create(KEY, context);
            connection.start(() -> {
            });
            verify(used, never()).shutdown();
            connection.close();
            verify(used).shutdown();

            // no base URL: the session cannot be created
            DiscordConnection broken = DiscordConnection.create(new Key("s3cret", true, null, null), context);
            broken.start(() -> {
            });
            verify(unused).shutdown();
            assertThat(broken.failure()).isNotNull();
            assertThat(broken.failure().toString() + broken.failure().getCause()).doesNotContain("s3cret");
        }
    }

    @Test
    void stoppingTheComponentEndsTheSessionAndItsThreads() throws Exception {
        Set<Thread> before = Thread.getAllStackTraces().keySet();
        try (MockDiscordServer rest = new MockDiscordServer();
             RawWebSocketServer server = new RawWebSocketServer();
             DefaultCamelContext context = new DefaultCamelContext()) {
            rest.respondWith(request -> new MockDiscordServer.Response(
                    200, "{\"url\":\"" + server.uri() + "\",\"session_start_limit\":{\"remaining\":1000}}"));
            DiscordComponent component = context.getComponent("discord", DiscordComponent.class);
            Key key = new Key("s3cret", true, rest.baseUrl(), null);
            context.start();
            // the component can be started again
            for (int i = 0; i < 2; i++) {
                registry = component.getConnectionRegistry();
                Acquire acquire = new Acquire(key, first);
                RawWebSocketServer.Peer peer = server.accept();
                peer.sendText(HELLO);
                peer.sendText(READY);
                assertThat(acquire.get().isReady()).isTrue();
                assertThat(sessionThreads(before)).hasSize(2);

                component.stop();

                assertThat(peer.pollCloseCode(WAIT, TimeUnit.SECONDS)).isEqualTo(1000);
                waitFor().untilAsserted(() -> assertThat(sessionThreads(before)).isEmpty());
                component.start();
            }
        }
    }

    // the thread of the gateway and the one of the HTTP client
    private static List<String> sessionThreads(Set<Thread> before) {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> !before.contains(thread))
                .map(Thread::getName)
                .filter(name -> name.endsWith("DiscordGateway") || name.endsWith("SelectorManager"))
                .toList();
    }
}
