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
package org.apache.camel.component.xmpp;

import java.net.InetAddress;
import java.util.concurrent.TimeUnit;

import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.jivesoftware.smack.ConnectionConfiguration;
import org.jivesoftware.smack.tcp.XMPPTCPConnectionConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * With testConnectionOnStartup=false, a server that is reachable but refuses the first login or the first room entry
 * does not fail the start: the consumer tries again in the background, and the producers at the first message.
 */
class XmppStartFailureTest {

    private static final String ROOM = "dev@conference." + FakeXmppServer.DOMAIN;
    private static final String BOB = "bob@" + FakeXmppServer.DOMAIN;

    private DefaultCamelContext context;
    private FakeXmppServer server;
    private String options;

    @BeforeEach
    void start() throws Exception {
        server = new FakeXmppServer();
        context = new DefaultCamelContext();
        // the test server has no TLS
        context.getRegistry().bind("connectionConfig", XMPPTCPConnectionConfiguration.builder()
                .setHostAddress(InetAddress.getLoopbackAddress())
                .setPort(server.getPort())
                .setXmppDomain(FakeXmppServer.DOMAIN)
                .setSecurityMode(ConnectionConfiguration.SecurityMode.disabled)
                .performSaslAnonymousAuthentication()
                .build());
        options = "connectionConfig=#connectionConfig&connectionPollDelay=1&testConnectionOnStartup=false";
    }

    @AfterEach
    void stop() throws Exception {
        context.stop();
        server.close();
    }

    @Test
    void consumerStartsWhenTheFirstLoginFailed() throws Exception {
        server.failLogins(1);
        startRoute("xmpp://127.0.0.1:" + server.getPort() + "/" + BOB + "?" + options, "mock:out");

        await().atMost(20, TimeUnit.SECONDS).until(() -> server.boundSessions() == 1);
        assertEquals(2, server.logins(), "the failed login, then the one that worked");

        MockEndpoint mock = context.getEndpoint("mock:out", MockEndpoint.class);
        mock.expectedBodiesReceived("hello");
        server.sendChat(BOB, "hello");
        MockEndpoint.assertIsSatisfied(context, 10, TimeUnit.SECONDS);
    }

    @Test
    void consumerStartsWhenTheFirstRoomEntryWasRefused() throws Exception {
        server.rejectRoomJoins(1);
        startRoute("xmpp://127.0.0.1:" + server.getPort() + "?room=" + ROOM + "&nickname=camel&" + options, "mock:out");

        await().atMost(20, TimeUnit.SECONDS).until(() -> server.occupants(ROOM) == 1);
        assertEquals(2, server.roomJoinAttempts(), "the refused entry, then the one that was accepted");

        MockEndpoint mock = context.getEndpoint("mock:out", MockEndpoint.class);
        mock.expectedBodiesReceived("hello");
        server.sendGroupChat(ROOM, "alice", "hello");
        MockEndpoint.assertIsSatisfied(context, 10, TimeUnit.SECONDS);
    }

    @Test
    void privateChatProducerConnectsAtTheFirstMessageWhenTheFirstLoginFailed() throws Exception {
        server.failLogins(1);
        startRoute("direct:start", "xmpp://127.0.0.1:" + server.getPort() + "/" + BOB + "?" + options);

        context.createProducerTemplate().sendBody("direct:start", "hello");

        await().atMost(10, TimeUnit.SECONDS).until(() -> server.messagesTo(BOB).contains("hello"));
    }

    @Test
    void roomProducerEntersTheRoomAtTheFirstMessageWhenTheFirstEntryWasRefused() throws Exception {
        server.rejectRoomJoins(1);
        startRoute("direct:start",
                "xmpp://127.0.0.1:" + server.getPort() + "?room=" + ROOM + "&nickname=camel&" + options);

        context.createProducerTemplate().sendBody("direct:start", "hello");

        await().atMost(10, TimeUnit.SECONDS).until(() -> server.messagesTo(ROOM).contains("hello"));
        assertEquals(2, server.roomJoinAttempts(), "the refused entry, then the one that was accepted");
    }

    private void startRoute(String from, String to) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(from).routeId("route").to(to);
            }
        });
        context.start();
        assertEquals(ServiceStatus.Started, context.getRouteController().getRouteStatus("route"));
    }
}
