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
package org.apache.camel.component.snmp;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.snmp4j.mp.SnmpConstants;
import org.snmp4j.security.SecurityModel;
import org.snmp4j.security.SecurityModels;
import org.snmp4j.security.UsmUser;
import org.snmp4j.smi.Integer32;
import org.snmp4j.smi.OctetString;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Several SNMPv3 endpoints with different users in one CamelContext: each producer and poll consumer sends its requests
 * with its own user, whatever the order in which the endpoints start and stop.
 */
public class TwoSnmpV3EndpointsTest extends SnmpRespondTestSupport {

    private static final String OTHER_SECURITY_NAME = "other";

    @BeforeAll
    void addOtherUser() {
        // the responder knows both users, without authentication and privacy
        snmpResponder.getUSM().addUser(new UsmUser(new OctetString(OTHER_SECURITY_NAME), null, null, null, null));
    }

    @BeforeEach
    void resetMocks() {
        // the CamelContext is shared by the tests of the class
        MockEndpoint.resetMocks(context);
    }

    @Test
    public void eachEndpointUsesItsOwnUser() throws Exception {
        MockEndpoint poll = getMockEndpoint("mock:poll");
        poll.expectedMinimumMessageCount(1);
        MockEndpoint test = getMockEndpoint("mock:test");
        test.expectedMessageCount(1);
        MockEndpoint other = getMockEndpoint("mock:other");
        other.expectedMessageCount(1);

        // the producer of the user "other" started last
        template.sendBody("direct:test", "");
        template.sendBody("direct:other", "");

        MockEndpoint.assertIsSatisfied(context);
        assertSnmpV3Response(poll);
        assertSnmpV3Response(test);
        assertSnmpV3Response(other);
        // the endpoints do not register their users in the JVM-wide SecurityModels of SNMP4J
        assertNull(SecurityModels.getInstance().getSecurityModel(new Integer32(SecurityModel.SECURITY_MODEL_USM)));
    }

    @Test
    public void stoppingOneProducerKeepsTheOtherEndpointsWorking() throws Exception {
        context.getRouteController().stopRoute(OTHER_SECURITY_NAME);
        try {
            MockEndpoint.resetMocks(context);
            MockEndpoint test = getMockEndpoint("mock:test");
            test.expectedMessageCount(1);
            // the poll consumer still receives responses
            MockEndpoint poll = getMockEndpoint("mock:poll");
            poll.expectedMinimumMessageCount(1);

            template.sendBody("direct:test", "");

            MockEndpoint.assertIsSatisfied(context);
            assertSnmpV3Response(test);
            assertSnmpV3Response(poll);
        } finally {
            context.getRouteController().startRoute(OTHER_SECURITY_NAME);
        }
    }

    private static void assertSnmpV3Response(MockEndpoint mock) {
        SnmpMessage snmpMessage = mock.getReceivedExchanges().get(0).getIn().getBody(SnmpMessage.class);
        String receivedMessage = snmpMessage.getSnmpMessage().getVariable(SnmpConstants.sysDescr).toString();
        assertTrue(receivedMessage.matches("My Printer - response #\\d+, using version: 3"),
                "Unexpected response: " + receivedMessage);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from(String.format(
                        "snmp:%s?protocol=udp&type=POLL&snmpVersion=3&securityName=%s&securityLevel=1&oids=%s&delay=100",
                        getListeningAddress(), SECURITY_NAME, SnmpConstants.sysName))
                        .routeId("poll")
                        .to("mock:poll");

                from("direct:test")
                        .routeId(SECURITY_NAME)
                        .to(String.format("snmp:%s?snmpVersion=3&securityName=%s&securityLevel=1&oids=%s",
                                getListeningAddress(), SECURITY_NAME, SnmpConstants.sysName))
                        .to("mock:test");

                from("direct:other")
                        .routeId(OTHER_SECURITY_NAME)
                        .to(String.format("snmp:%s?snmpVersion=3&securityName=%s&securityLevel=1&oids=%s",
                                getListeningAddress(), OTHER_SECURITY_NAME, SnmpConstants.sysName))
                        .to("mock:other");
            }
        };
    }
}
