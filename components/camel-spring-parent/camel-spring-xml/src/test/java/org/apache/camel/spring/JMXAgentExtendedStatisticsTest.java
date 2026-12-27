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
package org.apache.camel.spring;

import org.apache.camel.ManagementMBeansLevel;
import org.apache.camel.ManagementStatisticsLevel;
import org.apache.camel.spi.ManagementAgent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.context.support.AbstractXmlApplicationContext;
import org.springframework.context.support.ClassPathXmlApplicationContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Test that the statistics and mbeans levels of {@code <jmxAgent>} are applied to the management agent.
 */
@Isolated
public class JMXAgentExtendedStatisticsTest extends SpringTestSupport {

    @Override
    protected boolean useJmx() {
        return true;
    }

    @Override
    protected AbstractXmlApplicationContext createApplicationContext() {
        return new ClassPathXmlApplicationContext("org/apache/camel/spring/jmxConfigExtendedStatistics.xml");
    }

    @Test
    public void testExtendedStatistics() {
        ManagementAgent agent = context.getManagementStrategy().getManagementAgent();
        assertEquals(ManagementStatisticsLevel.Extended, agent.getStatisticsLevel());
        assertEquals(ManagementMBeansLevel.RoutesOnly, agent.getMBeansLevel());

        // endpoint runtime statistics is not set explicitly, but the Extended level turns it on
        assertNull(agent.getEndpointRuntimeStatisticsEnabled());
        assertNotNull(context.getRuntimeEndpointRegistry(), "Extended statistics should gather endpoint runtime statistics");
    }

}
