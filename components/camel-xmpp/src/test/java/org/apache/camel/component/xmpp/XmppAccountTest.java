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
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.jivesoftware.smack.ConnectionConfiguration;
import org.jivesoftware.smack.tcp.XMPPTCPConnectionConfiguration;
import org.jivesoftware.smackx.iqregister.AccountManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The account options: the anonymous login without the user option, and createAccount once the account exists.
 */
class XmppAccountTest {

    private static final String ALICE = "alice@" + FakeXmppServer.DOMAIN;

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
    void connectionWithoutUserLogsInAnonymously() throws Exception {
        context = new DefaultCamelContext();
        context.start();

        XmppEndpoint anonymous = context.getEndpoint("xmpp://localhost:5222/" + ALICE, XmppEndpoint.class);
        XMPPTCPConnectionConfiguration conf = anonymous.createConnectionConfiguration();
        assertTrue(conf.isEnabledSaslMechanism("ANONYMOUS"));
        assertFalse(conf.isEnabledSaslMechanism("PLAIN"), "SASL ANONYMOUS only");

        XmppEndpoint withUser
                = context.getEndpoint("xmpp://localhost:5222/" + ALICE + "?user=bob&password=secret", XmppEndpoint.class);
        assertTrue(withUser.createConnectionConfiguration().isEnabledSaslMechanism("PLAIN"));
    }

    @Test
    @ResourceLock("AccountManager.sensitiveOperationOverInsecureConnectionDefault")
    void createAccountLogsInWhenTheAccountExists() throws Exception {
        // the test server has no TLS, and Smack registers accounts only over TLS unless it is allowed
        AccountManager.sensitiveOperationOverInsecureConnectionDefault(true);
        try {
            server = new FakeXmppServer();

            startConsumer();
            assertEquals(Set.of("bob"), server.accounts());
            assertEquals(1, server.registrations());
            context.stop();
            await().atMost(10, TimeUnit.SECONDS).until(() -> server.boundSessions() == 0);

            // the account exists now: the server refuses the registration with a conflict error
            startConsumer();
            assertEquals(2, server.registrations());
            await().atMost(10, TimeUnit.SECONDS).until(() -> server.boundSessions() == 1);

            MockEndpoint mock = context.getEndpoint("mock:out", MockEndpoint.class);
            mock.expectedBodiesReceived("hello");
            server.sendChat(ALICE, "hello");
            MockEndpoint.assertIsSatisfied(context, 10, TimeUnit.SECONDS);
        } finally {
            AccountManager.sensitiveOperationOverInsecureConnectionDefault(false);
        }
    }

    private void startConsumer() throws Exception {
        context = new DefaultCamelContext();
        // the test server has no TLS
        context.getRegistry().bind("connectionConfig", XMPPTCPConnectionConfiguration.builder()
                .setHostAddress(InetAddress.getLoopbackAddress())
                .setPort(server.getPort())
                .setXmppDomain(FakeXmppServer.DOMAIN)
                .setSecurityMode(ConnectionConfiguration.SecurityMode.disabled)
                .build());
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("xmpp://127.0.0.1:" + server.getPort() + "/" + ALICE
                     + "?user=bob&password=secret&createAccount=true&connectionConfig=#connectionConfig")
                        .routeId("in").to("mock:out");
            }
        });
        context.start();
        assertEquals(ServiceStatus.Started, context.getRouteController().getRouteStatus("in"));
    }
}
