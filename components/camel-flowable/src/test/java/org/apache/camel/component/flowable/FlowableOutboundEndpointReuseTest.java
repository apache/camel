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

import java.util.Collections;

import org.apache.camel.Endpoint;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.flowable.eventregistry.api.OutboundEventChannelAdapter;
import org.flowable.eventregistry.model.CamelOutboundChannelModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Tests that deploying an outbound channel reuses an existing {@link FlowableEndpoint} registered for the same URI
 * rather than replacing it. This prevents breaking user-defined producers ({@code to("flowable:<key>")}) that obtained
 * a reference to the endpoint before the channel was deployed.
 */
class FlowableOutboundEndpointReuseTest extends CamelFlowableTestCase {

    @Override
    protected RouteBuilder createRouteBuilder() {
        // A user-defined route that sends directly to a flowable channel key.
        // This route is added BEFORE the outbound channel model is deployed.
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:userSend").to("flowable:userOutboundReuseChannel");
            }
        };
    }

    @Test
    void testOutboundChannelDeploymentReusesExistingEndpoint() throws Exception {
        // The user's route already holds a reference to the flowable endpoint at startup.
        Endpoint endpointBeforeDeploy = context.hasEndpoint("flowable:userOutboundReuseChannel");
        assertInstanceOf(FlowableEndpoint.class, endpointBeforeDeploy,
                "Expected a FlowableEndpoint to be registered for 'flowable:userOutboundReuseChannel'");

        // Now deploy the outbound channel model — this triggers createOutboundEventChannelAdapter().
        eventRegistryEngineConfiguration.getEventRepositoryService().createDeployment()
                .addClasspathResource("channel/userOutboundReuseChannel.channel")
                .addClasspathResource("event/userEvent.event")
                .deploy();

        // The endpoint registered in CamelContext must be the same object instance.
        // If it were replaced, the user's producer would silently use the stale old endpoint.
        Endpoint endpointAfterDeploy = context.hasEndpoint("flowable:userOutboundReuseChannel");
        assertNotNull(endpointAfterDeploy, "Endpoint must still be registered after channel deployment");
        assertSame(endpointBeforeDeploy, endpointAfterDeploy,
                "Outbound channel deployment must reuse the existing endpoint, not replace it");

        // Verify that the reused endpoint can still deliver events to the channel's destination.
        // The channel model's adapter routes events through the reused endpoint's consumer to mock:reuseTestQueue.
        CamelOutboundChannelModel channelModel = (CamelOutboundChannelModel) eventRegistryEngineConfiguration
                .getEventRepositoryService().getChannelModelByKey("userOutboundReuseChannel");
        assertNotNull(channelModel, "Channel model must be retrievable after deployment");

        @SuppressWarnings("unchecked")
        OutboundEventChannelAdapter<String> adapter
                = (OutboundEventChannelAdapter<String>) channelModel.getOutboundEventChannelAdapter();
        assertNotNull(adapter, "Outbound adapter must be set on the channel model after deployment");

        MockEndpoint mockReuseTestQueue = getMockEndpoint("mock:reuseTestQueue");
        mockReuseTestQueue.expectedMessageCount(1);

        adapter.sendEvent("{\"name\":\"Jane\",\"age\":30}", Collections.emptyMap());

        mockReuseTestQueue.assertIsSatisfied();
    }
}
