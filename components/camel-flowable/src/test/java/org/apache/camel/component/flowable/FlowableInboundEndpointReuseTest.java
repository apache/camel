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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.eventregistry.model.CamelInboundChannelModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Tests that deploying an inbound channel reuses an existing {@link FlowableEndpoint} registered for the same URI
 * rather than replacing it. This prevents breaking user-defined producers ({@code to("flowable:<key>")}) that obtained
 * a reference to the endpoint before the channel was deployed, and verifies that the reused endpoint is updated with
 * the channel model and engine configuration needed for event routing.
 */
class FlowableInboundEndpointReuseTest extends CamelFlowableTestCase {

    @Override
    protected RouteBuilder createRouteBuilder() {
        // A user-defined route that sends directly to a flowable channel key.
        // This route is added BEFORE the inbound channel model is deployed, so the endpoint
        // starts as a bare FlowableEndpoint with no camelInboundChannel set.
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:userInboundSend").to("flowable:userInboundReuseChannel");
            }
        };
    }

    @Test
    void testInboundChannelDeploymentReusesExistingEndpoint() throws Exception {
        // The user's route already holds a reference to the flowable endpoint at startup.
        Endpoint endpointBeforeDeploy = context.hasEndpoint("flowable:userInboundReuseChannel");
        assertInstanceOf(FlowableEndpoint.class, endpointBeforeDeploy,
                "Expected a FlowableEndpoint to be registered for 'flowable:userInboundReuseChannel'");

        // Now deploy the inbound channel model — this triggers processInboundDefinition().
        eventRegistryEngineConfiguration.getEventRepositoryService().createDeployment()
                .addClasspathResource("channel/userInboundReuseChannel.channel")
                .addClasspathResource("event/userEvent.event")
                .deploy();

        // The endpoint registered in CamelContext must be the same object instance.
        // If it were replaced, the user's producer would silently use the stale old endpoint.
        Endpoint endpointAfterDeploy = context.hasEndpoint("flowable:userInboundReuseChannel");
        assertNotNull(endpointAfterDeploy, "Endpoint must still be registered after channel deployment");
        assertSame(endpointBeforeDeploy, endpointAfterDeploy,
                "Inbound channel deployment must reuse the existing endpoint, not replace it");

        // Verify that both setters were called on the reused endpoint.
        // Without these, FlowableProducer.process() cannot route events through the channel.
        FlowableEndpoint reusedEndpoint = (FlowableEndpoint) endpointAfterDeploy;
        CamelInboundChannelModel channelModel = reusedEndpoint.getCamelInboundChannel();
        assertNotNull(channelModel,
                "setCamelInboundChannel must be called on the reused endpoint so producers can route events");
        assertNotNull(reusedEndpoint.getEventRegistryEngineConfiguration(),
                "setEventRegistryEngineConfiguration must be called on the reused endpoint");

        // Verify the channel model identifies the right channel.
        assertEquals("userInboundReuseChannel", channelModel.getKey());

        // Verify that the reused endpoint can still deliver events through the inbound channel.
        // Deploy a process that starts when it receives a userEvent, then send an event through
        // the channel's sourceUri (direct:inboundReuseSource) and check a process instance started.
        String deploymentId = deployProcessDefinition("process/start.bpmn20.xml");
        try {
            ObjectNode bodyNode = new ObjectMapper().createObjectNode();
            bodyNode.put("name", "Jane Doe");
            bodyNode.put("age", 42);
            Exchange exchange = context.getEndpoint("direct:inboundReuseSource").createExchange();
            exchange.getIn().setBody(bodyNode);
            template.send("direct:inboundReuseSource", exchange);

            ProcessInstance processInstance
                    = runtimeService.createProcessInstanceQuery().processDefinitionKey("camelProcess").singleResult();
            assertNotNull(processInstance,
                    "Sending through the inbound channel's sourceUri must start a process instance");
            assertEquals("Jane Doe", runtimeService.getVariable(processInstance.getId(), "name"));
            assertEquals(42, runtimeService.getVariable(processInstance.getId(), "age"));
        } finally {
            // Use cascade=true to also delete the running process instance before removing the deployment.
            repositoryService.deleteDeployment(deploymentId, true);
        }
    }
}
