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
package org.apache.camel.component.flowable;

import org.flowable.common.engine.api.FlowableException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that channel deployment failures preserve the original exception cause in the thrown {@link FlowableException},
 * so callers can diagnose root causes such as invalid URIs.
 */
class FlowableChannelDeploymentErrorTest extends CamelFlowableTestCase {

    @Test
    void testInboundChannelDeploymentErrorPreservesCause() {
        // Deploy a channel whose sourceUri references a component that does not exist.
        // CamelChannelModelProcessor.processInboundDefinition() must throw a FlowableException
        // that wraps the original exception as its cause.
        FlowableException ex = assertThrows(FlowableException.class, () -> eventRegistryEngineConfiguration
                .getEventRepositoryService().createDeployment()
                .addClasspathResource("channel/invalidInboundChannel.channel")
                .addClasspathResource("event/userEvent.event")
                .deploy());

        assertNotNull(ex.getCause(), "FlowableException must carry the original cause so callers can diagnose it");
        assertTrue(ex.getMessage().contains("invalidInboundChannel"),
                "Exception message should identify the channel key; was: " + ex.getMessage());
    }
}
