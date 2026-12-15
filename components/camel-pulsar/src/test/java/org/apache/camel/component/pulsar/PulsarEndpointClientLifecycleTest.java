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
package org.apache.camel.component.pulsar;

import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.pulsar.client.api.PulsarClient;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * The endpoint closes the PulsarClient it created, with its threads and broker connections, when it stops, and not a
 * client that was given to it.
 */
public class PulsarEndpointClientLifecycleTest extends CamelTestSupport {

    private static final String URI = "pulsar:persistent://public/default/camel-client-lifecycle";

    @Test
    public void testTheClientCreatedByTheEndpointIsClosed() throws Exception {
        // the Pulsar client connects lazily: no broker is needed to build and close it
        PulsarEndpoint endpoint
                = context.getEndpoint(URI + "?serviceUrl=pulsar://localhost:6650", PulsarEndpoint.class);
        endpoint.start();
        PulsarClient client = endpoint.getPulsarClient();
        assertNotNull(client);

        endpoint.stop();

        assertTrue(client.isClosed(), "the client created by the endpoint must be closed when it stops");
        assertNull(endpoint.getPulsarClient());
    }

    @Test
    public void testANewClientIsCreatedWhenTheEndpointStartsAgain() throws Exception {
        PulsarEndpoint endpoint
                = context.getEndpoint(URI + "?serviceUrl=pulsar://localhost:6650", PulsarEndpoint.class);
        endpoint.start();
        PulsarClient first = endpoint.getPulsarClient();
        endpoint.stop();

        endpoint.start();
        try {
            assertNotNull(endpoint.getPulsarClient());
            assertNotSame(first, endpoint.getPulsarClient());
        } finally {
            endpoint.stop();
        }
    }

    @Test
    public void testAClientGivenToTheComponentIsNotClosed() throws Exception {
        PulsarClient given = mock(PulsarClient.class);
        PulsarComponent component = context.getComponent("pulsar", PulsarComponent.class);
        component.setPulsarClient(given);

        PulsarEndpoint endpoint = context.getEndpoint(URI, PulsarEndpoint.class);
        endpoint.start();
        assertSame(given, endpoint.getPulsarClient());

        endpoint.stop();

        verify(given, never()).close();
        assertSame(given, endpoint.getPulsarClient());
    }

    @Test
    public void testAClientSetWhileTheEndpointRunsIsNotClosed() throws Exception {
        PulsarEndpoint endpoint
                = context.getEndpoint(URI + "?serviceUrl=pulsar://localhost:6650", PulsarEndpoint.class);
        endpoint.start();
        PulsarClient created = endpoint.getPulsarClient();
        PulsarClient given = mock(PulsarClient.class);
        endpoint.setPulsarClient(given);
        try {
            endpoint.stop();

            verify(given, never()).close();
            assertSame(given, endpoint.getPulsarClient());
        } finally {
            created.close();
        }
    }
}
