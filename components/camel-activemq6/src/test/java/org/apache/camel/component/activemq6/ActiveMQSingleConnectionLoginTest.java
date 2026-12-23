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
package org.apache.camel.component.activemq6;

import org.apache.activemq.broker.Broker;
import org.apache.activemq.broker.BrokerFilter;
import org.apache.activemq.broker.BrokerPlugin;
import org.apache.activemq.broker.BrokerService;
import org.apache.activemq.broker.ConnectionContext;
import org.apache.activemq.broker.TransportConnector;
import org.apache.activemq.command.ConnectionInfo;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * With useSingleConnection, the consumer and the producer log in to a broker that requires credentials.
 */
public class ActiveMQSingleConnectionLoginTest {

    private BrokerService broker;
    private String brokerUrl;

    @BeforeEach
    void startBroker() throws Exception {
        broker = new BrokerService();
        broker.setBrokerName("singleConnectionLogin");
        broker.setPersistent(false);
        broker.setUseJmx(false);
        broker.setPlugins(new BrokerPlugin[] { LoginBroker::new });
        TransportConnector connector = broker.addConnector("tcp://localhost:0");
        broker.start();
        broker.waitUntilStarted();
        brokerUrl = connector.getConnectUri().toString();
    }

    @AfterEach
    void stopBroker() throws Exception {
        broker.stop();
        broker.waitUntilStopped();
    }

    @Test
    public void credentialsOfTheComponent() throws Exception {
        ActiveMQComponent activemq = new ActiveMQComponent();
        activemq.setUsername("camel");
        activemq.setPassword("rider");

        assertSendAndReceive(activemq, "activemq:queue:login.component");
    }

    @Test
    public void credentialsOfTheEndpoint() throws Exception {
        assertSendAndReceive(new ActiveMQComponent(), "activemq:queue:login.endpoint?username=camel&password=rider");
    }

    private void assertSendAndReceive(ActiveMQComponent activemq, String uri) throws Exception {
        activemq.setBrokerURL(brokerUrl);
        activemq.setUseSingleConnection(true);
        try (CamelContext context = new DefaultCamelContext()) {
            context.addComponent("activemq", activemq);
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(uri).to("mock:result");
                }
            });
            context.start();

            MockEndpoint result = context.getEndpoint("mock:result", MockEndpoint.class);
            result.expectedBodiesReceived("Hello");
            context.createProducerTemplate().sendBody(uri, "Hello");
            MockEndpoint.assertIsSatisfied(context);
        }
    }

    /**
     * Refuses a connection with other credentials than camel/rider.
     */
    private static final class LoginBroker extends BrokerFilter {

        private LoginBroker(Broker next) {
            super(next);
        }

        @Override
        public void addConnection(ConnectionContext context, ConnectionInfo info) throws Exception {
            if (!"camel".equals(info.getUserName()) || !"rider".equals(info.getPassword())) {
                throw new SecurityException("Invalid credentials");
            }
            super.addConnection(context, info);
        }
    }
}
