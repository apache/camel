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
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.jivesoftware.smack.ConnectionConfiguration;
import org.jivesoftware.smack.packet.Message;
import org.jivesoftware.smack.tcp.XMPPTCPConnectionConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * The listeners a consumer adds to its connection: a room consumer with pubsub routes the room messages and the pubsub
 * notifications, and a consumer without a participant, a room and a user (an anonymous login) starts and routes the
 * messages of every sender.
 */
class XmppConsumerListenersTest {

    private static final String ROOM = "dev@conference." + FakeXmppServer.DOMAIN;
    private static final String CAROL = "carol@" + FakeXmppServer.DOMAIN;
    private static final String PUBSUB = "pubsub." + FakeXmppServer.DOMAIN;
    private static final String EVENT
            = "<event xmlns='http://jabber.org/protocol/pubsub#event'><items node='news'/></event>";

    private DefaultCamelContext context;
    private FakeXmppServer server;

    @AfterEach
    void stop() throws Exception {
        // stop the routes before the server, so the consumers do not try to connect to a server that is closed
        if (context != null) {
            context.stop();
        }
        if (server != null) {
            server.close();
        }
    }

    @Test
    void roomConsumerWithPubsubRoutesTheNotifications() throws Exception {
        startRoute(false, "xmpp://bot@127.0.0.1:%d?room=" + ROOM + "&pubsub=true&password=secret");
        await().atMost(20, TimeUnit.SECONDS).until(() -> server.occupants(ROOM) == 1);

        MockEndpoint mock = context.getEndpoint("mock:out", MockEndpoint.class);
        mock.expectedMessageCount(2);
        server.sendGroupChat(ROOM, "alice", "hello room");
        server.sendMessage(PUBSUB, "headline", EVENT);

        MockEndpoint.assertIsSatisfied(context, 20, TimeUnit.SECONDS);
        // with pubsub (and so doc), the body is the Smack message
        List<Message.Type> types = mock.getReceivedExchanges().stream()
                .map(e -> assertInstanceOf(Message.class, e.getIn().getBody()).getType()).toList();
        assertEquals(1, types.stream().filter(t -> t == Message.Type.groupchat).count(), "the room message");
        assertEquals(1, types.stream().filter(t -> t == Message.Type.headline).count(), "the pubsub notification");
    }

    @Test
    void consumerWithoutParticipantRoomAndUserStarts() throws Exception {
        startRoute(true, "xmpp://127.0.0.1:%d?pubsub=true");
        await().atMost(20, TimeUnit.SECONDS).until(() -> server.boundSessions() == 1);

        MockEndpoint mock = context.getEndpoint("mock:out", MockEndpoint.class);
        mock.expectedMessageCount(2);
        server.sendChat(CAROL, "from carol");
        server.sendMessage(PUBSUB, "headline", EVENT);

        MockEndpoint.assertIsSatisfied(context, 20, TimeUnit.SECONDS);
        List<Message> messages = mock.getReceivedExchanges().stream()
                .map(e -> assertInstanceOf(Message.class, e.getIn().getBody())).toList();
        assertEquals(1, messages.stream().filter(m -> "from carol".equals(m.getBody())).count(), "the chat message");
        assertEquals(1, messages.stream().filter(m -> m.getType() == Message.Type.headline).count(),
                "the pubsub notification");
    }

    private void startRoute(boolean anonymous, String uri) throws Exception {
        server = new FakeXmppServer();
        context = new DefaultCamelContext();
        // the test server has no TLS
        XMPPTCPConnectionConfiguration.Builder config = XMPPTCPConnectionConfiguration.builder()
                .setHostAddress(InetAddress.getLoopbackAddress())
                .setPort(server.getPort())
                .setXmppDomain(FakeXmppServer.DOMAIN)
                .setSecurityMode(ConnectionConfiguration.SecurityMode.disabled);
        if (anonymous) {
            config.performSaslAnonymousAuthentication();
        }
        context.getRegistry().bind("connectionConfig", config.build());
        String from = String.format(uri, server.getPort()) + "&connectionConfig=#connectionConfig";
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(from).to("mock:out");
            }
        });
        context.start();
    }
}
