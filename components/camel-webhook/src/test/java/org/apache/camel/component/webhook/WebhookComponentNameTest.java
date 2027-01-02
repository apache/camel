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
package org.apache.camel.component.webhook;

import org.apache.camel.CamelContext;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.component.webhook.support.TestComponent;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The webhookComponentName of the endpoint is checked against the REST configuration, like the one of the component.
 */
public class WebhookComponentNameTest {

    private CamelContext context;

    @BeforeEach
    public void createContext() {
        context = new DefaultCamelContext();
        context.getRegistry().bind("wb-delegate-component", new TestComponent());
        context.getRestConfiguration().setComponent("jetty");
    }

    @AfterEach
    public void stopContext() {
        context.stop();
    }

    @Test
    public void testEndpointComponentNameOtherThanRestConfiguration() {
        ResolveEndpointFailedException e = assertThrows(ResolveEndpointFailedException.class,
                () -> context.getEndpoint("webhook:wb-delegate://xx?webhookComponentName=platform-http"));
        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        assertTrue(cause.getMessage().contains("platform-http"), cause.getMessage());
    }

    @Test
    public void testComponentComponentNameOtherThanRestConfiguration() {
        WebhookComponent comp = context.getComponent("webhook", WebhookComponent.class);
        comp.getConfiguration().setWebhookComponentName("platform-http");

        ResolveEndpointFailedException e = assertThrows(ResolveEndpointFailedException.class,
                () -> context.getEndpoint("webhook:wb-delegate://xx"));
        assertInstanceOf(IllegalArgumentException.class, e.getCause());
    }

    @Test
    public void testEndpointComponentNameSameAsRestConfiguration() {
        WebhookEndpoint endpoint
                = context.getEndpoint("webhook:wb-delegate://xx?webhookComponentName=jetty", WebhookEndpoint.class);
        assertEquals("jetty", endpoint.getConfiguration().getWebhookComponentName());
        assertSame(context.getRestConfiguration(), endpoint.getConfiguration().retrieveRestConfiguration());
    }
}
