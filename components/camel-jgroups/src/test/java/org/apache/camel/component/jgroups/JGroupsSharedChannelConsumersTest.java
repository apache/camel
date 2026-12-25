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
package org.apache.camel.component.jgroups;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.NoSuchHeaderException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.jgroups.JChannel;
import org.jgroups.ObjectMessage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The channel of the component, and a channel given to several endpoints, is used by the consumers of several
 * endpoints: each of them receives the messages of the channel. A JChannel joins one cluster, so an endpoint that names
 * another cluster than the one its channel is connected to fails to start.
 */
class JGroupsSharedChannelConsumersTest extends CamelTestSupport {

    private static final String CLUSTER = "sharedChannelConsumers";
    private static final String OTHER_CLUSTER = "sharedChannelConsumersEndpoint";

    private JChannel componentChannel;
    private JChannel endpointChannel;
    private JChannel sender;

    @Override
    protected void setupResources() throws Exception {
        super.setupResources();
        componentChannel = new JChannel();
        sender = new JChannel();
        sender.connect(CLUSTER);
    }

    @Override
    protected void bindToRegistry(Registry registry) throws Exception {
        endpointChannel = new JChannel();
        registry.bind("endpointChannel", endpointChannel);
    }

    @Override
    protected void cleanupResources() {
        sender.close();
        componentChannel.close();
        endpointChannel.close();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                JGroupsComponent component = new JGroupsComponent();
                component.setChannel(componentChannel);
                context.addComponent("jgroups", component);

                // two endpoints that use the channel of the component
                from("jgroups:" + CLUSTER + "?acceptAllObjects=true").routeId("first").to("mock:first");
                from("jgroups:" + CLUSTER + "?acceptAllObjects=true&deserializationFilter=java.lang.String")
                        .routeId("second").to("mock:second");
                from("direct:send").routeId("producer").to("jgroups:" + CLUSTER);

                // two endpoints that are given the same channel
                from("jgroups:" + OTHER_CLUSTER + "?channel=#endpointChannel&acceptAllObjects=true").routeId("endpointFirst")
                        .to("mock:endpointFirst");
                from("jgroups:" + OTHER_CLUSTER + "?channel=#endpointChannel&acceptAllObjects=true&enableViewMessages=false")
                        .routeId("endpointSecond").to("mock:endpointSecond");
            }
        };
    }

    @Test
    void eachConsumerOfTheChannelOfTheComponentReceives() throws Exception {
        getMockEndpoint("mock:first").expectedBodiesReceived("to all the consumers");
        getMockEndpoint("mock:second").expectedBodiesReceived("to all the consumers");

        sender.send(new ObjectMessage(null, "to all the consumers"));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void theOtherConsumersKeepReceivingWhenOneStops() throws Exception {
        context.getRouteController().stopRoute("second");

        MockEndpoint first = getMockEndpoint("mock:first");
        first.expectedBodiesReceived("after a consumer stopped");

        sender.send(new ObjectMessage(null, "after a consumer stopped"));

        first.assertIsSatisfied();
        assertEquals(0, getMockEndpoint("mock:second").getReceivedCounter());
    }

    @Test
    void eachConsumerOfAChannelGivenToSeveralEndpointsReceives() throws Exception {
        getMockEndpoint("mock:endpointFirst").expectedBodiesReceived("to both endpoints");
        getMockEndpoint("mock:endpointSecond").expectedBodiesReceived("to both endpoints");

        try (JChannel otherSender = new JChannel()) {
            otherSender.connect(OTHER_CLUSTER);
            otherSender.send(new ObjectMessage(null, "to both endpoints"));
            MockEndpoint.assertIsSatisfied(context);
        }
    }

    @Test
    void aConsumerWithAnotherClusterNameOnTheChannelOfTheComponentFailsToStart() {
        Exception e = assertThrows(Exception.class, () -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("jgroups:" + CLUSTER + "Other?acceptAllObjects=true").routeId("other").to("mock:other");
            }
        }));
        JGroupsException cause = assertInstanceOf(JGroupsException.class, rootCause(e));
        assertTrue(cause.getMessage().contains("cannot join the cluster '" + CLUSTER + "Other'"), cause.getMessage());
        assertTrue(cause.getMessage().contains("connected to the cluster '" + CLUSTER + "'"), cause.getMessage());
        assertTrue(componentChannel.isConnected());
        assertEquals(CLUSTER, componentChannel.getClusterName());
    }

    @Test
    void aProducerWithAnotherClusterNameOnTheChannelOfTheComponentFailsToStart() {
        Exception e = assertThrows(Exception.class, () -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:other").routeId("otherProducer").to("jgroups:" + CLUSTER + "Other");
            }
        }));
        assertInstanceOf(JGroupsException.class, rootCause(e));
    }

    @Test
    void aDestinationHeaderThatIsNotAnAddressFails() {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeader("direct:send", "to one member", JGroupsConstants.HEADER_JGROUPS_DEST,
                        "someMember"));
        NoSuchHeaderException cause = assertInstanceOf(NoSuchHeaderException.class, e.getCause());
        assertEquals(JGroupsConstants.HEADER_JGROUPS_DEST, cause.getHeaderName());
    }

    @Test
    void aSourceHeaderThatIsNotAnAddressFails() {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeader("direct:send", "from a member", JGroupsConstants.HEADER_JGROUPS_SRC,
                        "someMember"));
        NoSuchHeaderException cause = assertInstanceOf(NoSuchHeaderException.class, e.getCause());
        assertEquals(JGroupsConstants.HEADER_JGROUPS_SRC, cause.getHeaderName());
    }

    @Test
    void anAddressDestinationHeaderSendsToThatMember() throws Exception {
        MockEndpoint first = getMockEndpoint("mock:first");
        first.expectedBodiesReceived("to this member");

        template.sendBodyAndHeader("direct:send", "to this member", JGroupsConstants.HEADER_JGROUPS_DEST,
                componentChannel.getAddress());

        first.assertIsSatisfied();
    }

    private static Throwable rootCause(Throwable e) {
        Throwable cause = e;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause;
    }
}
