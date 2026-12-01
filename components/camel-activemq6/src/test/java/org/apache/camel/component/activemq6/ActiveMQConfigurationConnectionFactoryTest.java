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

import org.apache.activemq.ActiveMQConnectionFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies correct broker URL handling in {@link ActiveMQConfiguration#setConnectionFactory}.
 * <p>
 * Regression test for CAMEL-27897: when the component configuration has its ConnectionFactory set via
 * {@link ActiveMQConfiguration#setConnectionFactory}, the internal call to {@link ActiveMQConfiguration#setBrokerURL}
 * in the else branch was marking customBrokerURL=true. A cloned endpoint configuration inheriting that flag would then
 * have the component's broker URL overwritten into the endpoint's own ConnectionFactory.
 */
class ActiveMQConfigurationConnectionFactoryTest {

    private static final String COMPONENT_BROKER_URL = "tcp://component-broker:61616";
    private static final String ENDPOINT_BROKER_URL = "tcp://endpoint-broker:61617";

    /**
     * CAMEL-27897: setting a CF on a configuration must not mark customBrokerURL=true.
     * <p>
     * When customBrokerURL is not set, an endpoint's cloned config must be able to accept its own CF without having the
     * component's URL pushed into it.
     */
    @Test
    void settingConnectionFactoryAloneDoesNotCorruptEndpointCF() {
        // Simulate component config: CF set, no explicit setBrokerURL call
        ActiveMQConfiguration config = new ActiveMQConfiguration();
        config.setConnectionFactory(new ActiveMQConnectionFactory(COMPONENT_BROKER_URL));
        assertEquals(COMPONENT_BROKER_URL, config.getBrokerURL()); // precondition: config absorbed the component CF's URL

        // Simulate endpoint config (cloned from component): set a different CF.
        // Before the fix: setConnectionFactory in the else branch called setBrokerURL(), which set
        // customBrokerURL=true. On the next setConnectionFactory call, the if(customBrokerURL) branch fired
        // and overwrote the endpoint CF's URL with the component's URL.
        // After the fix: direct field assignment keeps customBrokerURL=false throughout.
        ActiveMQConnectionFactory endpointCF = new ActiveMQConnectionFactory(ENDPOINT_BROKER_URL);
        config.setConnectionFactory(endpointCF);

        assertEquals(ENDPOINT_BROKER_URL, endpointCF.getBrokerURL(),
                "Endpoint CF must not have the component's broker URL applied to it");
        assertEquals(ENDPOINT_BROKER_URL, config.getBrokerURL(),
                "Config brokerURL must reflect the endpoint CF's URL");
    }

    /**
     * When a custom broker URL is set explicitly (via setBrokerURL), it must be pushed into the CF's internal URL.
     */
    @Test
    void customBrokerURLIsAppliedToConnectionFactory() {
        ActiveMQConfiguration config = new ActiveMQConfiguration();
        config.setBrokerURL("tcp://custom:61616");

        ActiveMQConnectionFactory cf = new ActiveMQConnectionFactory("tcp://original:61616");
        config.setConnectionFactory(cf);

        assertEquals("tcp://custom:61616", cf.getBrokerURL(),
                "Custom broker URL must be pushed into the ActiveMQConnectionFactory");
    }

    /**
     * Without an explicit broker URL, repeated setConnectionFactory calls must keep reflecting the latest CF's URL.
     */
    @Test
    void noBrokerURLOverrideLetsCFUrlWin() {
        ActiveMQConfiguration config = new ActiveMQConfiguration();

        config.setConnectionFactory(new ActiveMQConnectionFactory("tcp://first:61616"));
        assertEquals("tcp://first:61616", config.getBrokerURL());

        config.setConnectionFactory(new ActiveMQConnectionFactory("tcp://second:61617"));
        assertEquals("tcp://second:61617", config.getBrokerURL(),
                "Without a custom broker URL, the latest CF's own URL must win");
    }
}
