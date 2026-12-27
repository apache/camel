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
package org.apache.camel.coap;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.eclipse.californium.core.CoapServer;
import org.eclipse.californium.core.network.CoapEndpoint;
import org.eclipse.californium.elements.tcp.netty.TcpServerConnector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoAPComponentSamePortTest extends CamelTestSupport {

    @RegisterExtension
    static CoAPTestPorts.Port PORT = CoAPTestPorts.findUdpPort();

    @RegisterExtension
    static CoAPTestPorts.Port SHARED_COMPONENT_PORT = CoAPTestPorts.findUdpPort();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        // register one component instance under both schemes so they share the servers map
        CoAPComponent shared = new CoAPComponent();
        context.addComponent("coap", shared);
        context.addComponent("coap+tcp", shared);
        return context;
    }

    @Test
    void testCoapAndCoapTcpRoutesAreReachableOnSamePort() {
        CoAPComponent coapComponent = context.getComponent("coap", CoAPComponent.class);
        CoAPComponent tcpComponent = context.getComponent("coap+tcp", CoAPComponent.class);
        assertSame(coapComponent, tcpComponent);

        CoapServer udpServer = coapComponent.servers.get(new CoAPComponent.ServerKey(PORT.getPort(), "coap"));
        CoapServer tcpServer = coapComponent.servers.get(new CoAPComponent.ServerKey(PORT.getPort(), "coap+tcp"));

        assertNotNull(udpServer);
        assertNotNull(tcpServer);
        assertNotSame(udpServer, tcpServer);

        String udpReply = template.requestBody("coap://localhost:" + PORT.getPort() + "/udp", null, String.class);
        String tcpReply = template.requestBody("coap+tcp://localhost:" + PORT.getPort() + "/tcp", null, String.class);

        assertEquals("udp-ok", udpReply);
        assertEquals("tcp-ok", tcpReply);
    }

    @Test
    void testSingleComponentCreatesSeparateUdpAndTcpServersOnSamePort() throws Exception {
        CoAPComponent component = context.getComponent("coap", CoAPComponent.class);
        int port = SHARED_COMPONENT_PORT.getPort();
        CoAPEndpoint udpEndpoint = (CoAPEndpoint) component.createEndpoint("coap://localhost:" + port + "/udp");
        CoAPEndpoint tcpEndpoint = (CoAPEndpoint) component.createEndpoint("coap+tcp://localhost:" + port + "/tcp");

        CoapServer udpServer = component.getServer(port, udpEndpoint);
        CoapServer tcpServer = component.getServer(port, tcpEndpoint);

        assertNotSame(udpServer, tcpServer);
        CoapEndpoint udp = assertInstanceOf(CoapEndpoint.class, udpServer.getEndpoints().get(0));
        CoapEndpoint tcp = assertInstanceOf(CoapEndpoint.class, tcpServer.getEndpoints().get(0));
        assertFalse(udp.getConnector() instanceof TcpServerConnector);
        assertInstanceOf(TcpServerConnector.class, tcp.getConnector());
    }

    @Test
    void testSameSchemeSharesServerOnSamePort() throws Exception {
        CoAPComponent component = context.getComponent("coap", CoAPComponent.class);
        CoAPEndpoint first = context.getEndpoint("coap://localhost:" + PORT.getPort() + "/udp", CoAPEndpoint.class);
        CoAPEndpoint second = context.getEndpoint("coap://localhost:" + PORT.getPort() + "/other", CoAPEndpoint.class);

        assertSame(component.getServer(PORT.getPort(), first), component.getServer(PORT.getPort(), second));
    }

    @Test
    void testConflictingSchemesOnSameTransportFail() {
        CoAPComponent coapComponent = context.getComponent("coap", CoAPComponent.class);
        CoAPComponent tcpComponent = context.getComponent("coap+tcp", CoAPComponent.class);
        CoAPEndpoint coapsEndpoint = context.getEndpoint("coaps://localhost:" + PORT.getPort() + "/secure", CoAPEndpoint.class);
        CoAPEndpoint coapsTcpEndpoint
                = context.getEndpoint("coaps+tcp://localhost:" + PORT.getPort() + "/secure", CoAPEndpoint.class);

        IllegalStateException udpError = assertThrows(IllegalStateException.class,
                () -> coapComponent.getServer(PORT.getPort(), coapsEndpoint));
        assertTrue(udpError.getMessage().contains("Cannot create a coaps server on port " + PORT.getPort()),
                udpError.getMessage());
        assertTrue(udpError.getMessage().contains("a coap server is already registered on that port"),
                udpError.getMessage());

        IllegalStateException tcpError = assertThrows(IllegalStateException.class,
                () -> tcpComponent.getServer(PORT.getPort(), coapsTcpEndpoint));
        assertTrue(tcpError.getMessage().contains("Cannot create a coaps+tcp server on port " + PORT.getPort()),
                tcpError.getMessage());
        assertTrue(tcpError.getMessage().contains("a coap+tcp server is already registered on that port"),
                tcpError.getMessage());

        assertEquals(2, coapComponent.servers.size());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                fromF("coap://localhost:%d/udp", PORT.getPort()).setBody(constant("udp-ok"));
                fromF("coap+tcp://localhost:%d/tcp", PORT.getPort()).setBody(constant("tcp-ok"));
            }
        };
    }
}
