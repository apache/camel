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
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.snmp4j.mp.SnmpConstants;
import org.snmp4j.security.AuthHMAC192SHA256;
import org.snmp4j.security.UsmUser;
import org.snmp4j.smi.OctetString;

public class ProducerTest extends SnmpRespondTestSupport {

    private static final String SHA256_SECURITY_NAME = "sha256";
    private static final String SHA256_PASSPHRASE = "sha256pass";

    private String oids = "1.3.6.1.2.1.1.3.0,1.3.6.1.2.1.25.3.2.1.5.1,1.3.6.1.2.1.25.3.5.1.1.1,1.3.6.1.2.1.43.5.1.1.11.1";

    @BeforeAll
    void addSha256User() {
        snmpResponder.getUSM().addUser(new UsmUser(
                new OctetString(SHA256_SECURITY_NAME), AuthHMAC192SHA256.ID, new OctetString(SHA256_PASSPHRASE), null, null));
    }

    @ParameterizedTest
    @MethodSource("supportedVersions")
    public void testSnmpProducer(int version) throws Exception {
        template.sendBody("direct:inV" + version, "");

        MockEndpoint mock = getMockEndpoint("mock:resultV" + version);
        mock.expectedMinimumMessageCount(1);

        mock.assertIsSatisfied();

        SnmpMessage snmpMessage = mock.getReceivedExchanges().get(0).getIn().getBody(SnmpMessage.class);
        String responseToMatch = "My Printer - response #\\d+, using version: " + version;
        String receivedMessage = snmpMessage.getSnmpMessage().getVariable(SnmpConstants.sysDescr).toString();
        Assertions.assertTrue(receivedMessage.matches(responseToMatch),
                "Expected string matching '" + responseToMatch + "'. Got: " + receivedMessage);
    }

    @Test
    public void testSnmpProducerWithSha256Authentication() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:resultSha256");
        mock.expectedMessageCount(1);

        template.sendBody("direct:inSha256", "");

        mock.assertIsSatisfied();

        SnmpMessage snmpMessage = mock.getReceivedExchanges().get(0).getIn().getBody(SnmpMessage.class);
        String receivedMessage = snmpMessage.getSnmpMessage().getVariable(SnmpConstants.sysDescr).toString();
        Assertions.assertTrue(receivedMessage.matches("My Printer - response #\\d+, using version: 3"),
                "Unexpected response: " + receivedMessage);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("direct:inV0")
                        .to("snmp://" + getListeningAddress() + "?oids=" + oids)
                        .log("V0: ${body}")
                        .to("mock:resultV0");

                from("direct:inV1")
                        .to("snmp://" + getListeningAddress() + "?snmpVersion=1&oids=" + oids)
                        .log("V0: ${body}")
                        .to("mock:resultV1");

                from("direct:inV3")
                        .to("snmp://" + getListeningAddress() + "?securityName=test&securityLevel=1&snmpVersion=3&oids=" + oids)
                        .log("V0: ${body}")
                        .to("mock:resultV3");

                from("direct:inSha256")
                        .to("snmp://" + getListeningAddress() + "?securityName=" + SHA256_SECURITY_NAME
                            + "&securityLevel=2&snmpVersion=3&authenticationProtocol=HMAC192SHA256"
                            + "&authenticationPassphrase=" + SHA256_PASSPHRASE + "&oids=" + oids)
                        .to("mock:resultSha256");
            }
        };
    }
}
