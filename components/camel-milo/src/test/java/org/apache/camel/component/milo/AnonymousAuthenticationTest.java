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
package org.apache.camel.component.milo;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.milo.server.MiloServerComponent;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.test.AvailablePortFinder;
import org.eclipse.milo.opcua.stack.core.security.SecurityPolicy;
import org.eclipse.milo.opcua.stack.core.types.builtin.DataValue;
import org.eclipse.milo.opcua.stack.core.types.builtin.StatusCode;
import org.eclipse.milo.opcua.stack.core.types.builtin.Variant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.apache.camel.component.milo.NodeIds.nodeValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that {@code milo-server} accepts anonymous clients when {@code enableAnonymousAuthentication=true}, both
 * with and without {@code userAuthenticationCredentials} configured.
 */
class AnonymousAuthenticationTest {

    @RegisterExtension
    AvailablePortFinder.Port portHolder = AvailablePortFinder.find();

    @Test
    void anonymousClientConnectsWhenOnlyAnonymousEnabled() throws Exception {
        int port = portHolder.getPort();
        try (CamelContext context = new DefaultCamelContext()) {
            MiloServerComponent server = context.getComponent("milo-server", MiloServerComponent.class);
            server.setBindAddresses("localhost");
            server.setPort(port);
            server.setSecurityPoliciesById("None");
            server.setEnableAnonymousAuthentication(true);

            String node = nodeValue(MiloServerComponent.DEFAULT_NAMESPACE_URI, "anonOnly");
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("milo-server:anonOnly").to("mock:serverResult");
                    from("direct:clientWrite")
                            .to("milo-client:opc.tcp://localhost:" + port
                                + "?node=" + node
                                + "&overrideHost=true&allowedSecurityPolicies=None&defaultAwaitWrites=true");
                }
            });
            context.start();

            MockEndpoint mock = context.getEndpoint("mock:serverResult", MockEndpoint.class);
            mock.expectedMessageCount(1);

            StatusCode status = context.createProducerTemplate()
                    .requestBody("direct:clientWrite", new Variant("helloAnon"), StatusCode.class);
            assertNotNull(status);
            assertTrue(status.isGood(), "Expected Good status for anonymous client write, got: " + status);

            mock.assertIsSatisfied();
            DataValue received = mock.getExchanges().get(0).getMessage().getBody(DataValue.class);
            assertNotNull(received);
            assertEquals("helloAnon", received.getValue().getValue());
        }
    }

    @Test
    void anonymousAndUsernameClientsBothConnectWhenBothConfigured() throws Exception {
        int port = portHolder.getPort();
        try (CamelContext context = new DefaultCamelContext()) {
            MiloServerComponent server = context.getComponent("milo-server", MiloServerComponent.class);
            server.setBindAddresses("localhost");
            server.setPort(port);
            server.setUserAuthenticationCredentials("alice:secret");
            server.setUsernameSecurityPolicyUri(SecurityPolicy.None);
            server.setSecurityPoliciesById("None");
            server.setEnableAnonymousAuthentication(true);

            String node = nodeValue(MiloServerComponent.DEFAULT_NAMESPACE_URI, "anonAndUser");
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("milo-server:anonAndUser").to("mock:serverResult");
                    from("direct:anonWrite")
                            .to("milo-client:opc.tcp://localhost:" + port
                                + "?node=" + node
                                + "&clientId=anon&overrideHost=true&allowedSecurityPolicies=None&defaultAwaitWrites=true");
                    from("direct:userWrite")
                            .to("milo-client:opc.tcp://alice:secret@localhost:" + port
                                + "?node=" + node
                                + "&clientId=user&overrideHost=true&allowedSecurityPolicies=None&defaultAwaitWrites=true");
                    from("direct:badUserWrite")
                            .to("milo-client:opc.tcp://alice:wrong@localhost:" + port
                                + "?node=" + node
                                + "&clientId=badUser&overrideHost=true&allowedSecurityPolicies=None&defaultAwaitWrites=true"
                                + "&requestTimeout=2000&reconnectTimeout=2000");
                }
            });
            context.start();

            MockEndpoint mock = context.getEndpoint("mock:serverResult", MockEndpoint.class);
            mock.expectedMessageCount(2);

            StatusCode anonStatus = context.createProducerTemplate()
                    .requestBody("direct:anonWrite", new Variant("fromAnon"), StatusCode.class);
            assertNotNull(anonStatus);
            assertTrue(anonStatus.isGood(), "Expected Good status for anonymous client, got: " + anonStatus);

            StatusCode userStatus = context.createProducerTemplate()
                    .requestBody("direct:userWrite", new Variant("fromAlice"), StatusCode.class);
            assertNotNull(userStatus);
            assertTrue(userStatus.isGood(), "Expected Good status for username client, got: " + userStatus);

            var template = context.createProducerTemplate();
            assertThrows(CamelExecutionException.class,
                    () -> template.requestBody("direct:badUserWrite", new Variant("fromBadUser"), StatusCode.class));

            mock.assertIsSatisfied();
            assertEquals("fromAnon",
                    mock.getExchanges().get(0).getMessage().getBody(DataValue.class).getValue().getValue());
            assertEquals("fromAlice",
                    mock.getExchanges().get(1).getMessage().getBody(DataValue.class).getValue().getValue());
        }
    }

    @Test
    void anonymousClientRejectedWhenAnonymousDisabled() throws Exception {
        int port = portHolder.getPort();
        try (CamelContext context = new DefaultCamelContext()) {
            MiloServerComponent server = context.getComponent("milo-server", MiloServerComponent.class);
            server.setBindAddresses("localhost");
            server.setPort(port);
            server.setUserAuthenticationCredentials("alice:secret");
            server.setUsernameSecurityPolicyUri(SecurityPolicy.None);
            server.setSecurityPoliciesById("None");
            server.setEnableAnonymousAuthentication(false);

            String node = nodeValue(MiloServerComponent.DEFAULT_NAMESPACE_URI, "userOnly");
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("milo-server:userOnly").to("mock:serverResult");
                    from("direct:anonWrite")
                            .to("milo-client:opc.tcp://localhost:" + port
                                + "?node=" + node
                                + "&overrideHost=true&allowedSecurityPolicies=None&defaultAwaitWrites=true"
                                + "&requestTimeout=2000&reconnectTimeout=2000");
                }
            });
            context.start();

            var template = context.createProducerTemplate();
            assertThrows(CamelExecutionException.class,
                    () -> template.requestBody("direct:anonWrite", new Variant("shouldFail"), StatusCode.class));
        }
    }
}
