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

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.jivesoftware.smack.ConnectionConfiguration;
import org.jivesoftware.smack.tcp.XMPPTCPConnectionConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The producers of an endpoint without the user option (an anonymous login), and the producer to a participant without
 * a domain.
 */
class XmppProducerWithoutUserTest {

    private static final String ROOM = "dev@conference." + FakeXmppServer.DOMAIN;

    private DefaultCamelContext context;
    private FakeXmppServer server;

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
    }

    @AfterEach
    void stop() throws Exception {
        context.stop();
        server.close();
    }

    @Test
    void privateChatToParticipantWithoutDomain() throws Exception {
        startRoute("xmpp://127.0.0.1:" + server.getPort() + "/bob?connectionConfig=#connectionConfig");

        context.createProducerTemplate().sendBody("direct:start", "hello");

        // the participant is completed with the XMPP domain of the server, as the consumer does
        await().atMost(10, TimeUnit.SECONDS)
                .until(() -> server.messagesTo("bob@" + FakeXmppServer.DOMAIN).contains("hello"));
    }

    @Test
    void roomWithoutUser() throws Exception {
        startRoute("xmpp://127.0.0.1:" + server.getPort() + "?room=" + ROOM
                   + "&nickname=camel&connectionConfig=#connectionConfig");

        context.createProducerTemplate().sendBody("direct:start", "hello");

        await().atMost(10, TimeUnit.SECONDS).until(() -> server.messagesTo(ROOM).contains("hello"));
    }

    @Test
    void roomWithoutUserNeedsNickname() throws Exception {
        Exception e = assertThrows(Exception.class,
                () -> startRoute("xmpp://127.0.0.1:" + server.getPort() + "?room=" + ROOM
                                 + "&connectionConfig=#connectionConfig"));
        assertTrue(messages(e).contains("The nickname option must be set"), messages(e));
    }

    private void startRoute(String uri) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to(uri);
            }
        });
        context.start();
    }

    private static String messages(Throwable e) {
        StringBuilder sb = new StringBuilder();
        for (Throwable t = e; t != null; t = t.getCause()) {
            sb.append(t.getMessage()).append('\n');
        }
        return sb.toString();
    }
}
