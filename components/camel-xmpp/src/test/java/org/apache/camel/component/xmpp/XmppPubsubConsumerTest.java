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
 * A pubsub consumer routes the pubsub notifications, and routes a chat message (a normal message with a body from a
 * full JID) only once, and only from its participant.
 */
class XmppPubsubConsumerTest {

    private static final String ALICE = "alice@" + FakeXmppServer.DOMAIN;
    private static final String CAROL = "carol@" + FakeXmppServer.DOMAIN;

    private DefaultCamelContext context;
    private FakeXmppServer server;

    @AfterEach
    void stop() throws Exception {
        if (context != null) {
            context.stop();
        }
        if (server != null) {
            server.close();
        }
    }

    @Test
    void normalChatMessageIsRoutedOnce() throws Exception {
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
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("xmpp://127.0.0.1:" + server.getPort() + "/" + ALICE + "?pubsub=true&connectionConfig=#connectionConfig")
                        .to("mock:out");
            }
        });
        context.start();
        await().atMost(10, TimeUnit.SECONDS).until(() -> server.boundSessions() == 1);

        MockEndpoint mock = context.getEndpoint("mock:out", MockEndpoint.class);
        mock.expectedMessageCount(2);
        // no message comes in after the expected ones
        mock.setAssertPeriod(1000);

        // the type of message that the private chat producer sends: not from the participant, then from it
        server.sendMessage(CAROL + "/phone", "normal", "<body>from carol</body>");
        server.sendMessage(ALICE + "/phone", "normal", "<body>hello</body>");
        // a pubsub notification
        server.sendMessage("pubsub." + FakeXmppServer.DOMAIN, "headline",
                "<event xmlns='http://jabber.org/protocol/pubsub#event'><items node='news'/></event>");

        MockEndpoint.assertIsSatisfied(context, 10, TimeUnit.SECONDS);
        // with pubsub (and so doc), the body is the Smack message
        List<Message> messages = mock.getReceivedExchanges().stream()
                .map(e -> assertInstanceOf(Message.class, e.getIn().getBody())).toList();
        assertEquals(1, messages.stream().filter(m -> "hello".equals(m.getBody())).count(), "the chat message is routed once");
        assertEquals(1, messages.stream().filter(m -> m.getType() == Message.Type.headline).count(), "the notification");
    }
}
