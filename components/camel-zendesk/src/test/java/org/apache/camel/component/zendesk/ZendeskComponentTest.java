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
package org.apache.camel.component.zendesk;

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.zendesk.client.v2.Zendesk;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Unit tests for CAMEL-27971:
 * <ol>
 * <li>Token set on ZendeskComponent must be propagated to the endpoint configuration.</li>
 * <li>Endpoints whose connection settings match those of the component must reuse the component's shared Zendesk
 * client.</li>
 * </ol>
 */
class ZendeskComponentTest {

    private CamelContext context;
    private ZendeskComponent component;

    @BeforeEach
    void setUp() throws Exception {
        context = new DefaultCamelContext();
        component = new ZendeskComponent(context);
        component.setServerUrl("https://test.zendesk.com");
        component.setUsername("user@example.com");
        component.setToken("my-api-token");
        context.addComponent("zendesk", component);
        context.start();
    }

    @AfterEach
    void tearDown() throws Exception {
        context.stop();
    }

    /**
     * CAMEL-27971 bug 1: ZendeskComponent.createEndpoint() was missing the call to
     * endpointConfiguration.setToken(token), so camel.component.zendesk.token had no effect on the endpoint.
     */
    @Test
    void tokenSetOnComponentMustBePropagatedToEndpoint() throws Exception {
        ZendeskEndpoint endpoint = (ZendeskEndpoint) context.getEndpoint("zendesk:getTicket");

        assertNotNull(endpoint.getConfiguration().getToken(),
                "token must be propagated from component to endpoint configuration");
    }

    /**
     * When the component has no token, the endpoint configuration must also have no token.
     */
    @Test
    void tokenIsNullWhenComponentHasNoToken() throws Exception {
        ZendeskComponent comp2 = new ZendeskComponent(context);
        comp2.setServerUrl("https://test.zendesk.com");
        comp2.setUsername("user@example.com");
        // no token set on the component
        context.addComponent("zendesk2", comp2);

        ZendeskEndpoint endpoint = (ZendeskEndpoint) context.getEndpoint("zendesk2:getTicket");
        assertNull(endpoint.getConfiguration().getToken(),
                "token must be null when the component has no token");
    }

    /**
     * CAMEL-27971 bug 2: ZendeskEndpoint.getZendesk() used to compare the full configurations (including methodName),
     * which always differed, so the shared client was never reused. The endpoint must now reuse the component's shared
     * client when the connection settings match.
     */
    @Test
    void endpointWithMatchingSettingsMustReuseComponentClient() throws Exception {
        // Inject a mock shared client into the component (bypassing ZendeskHelper.create())
        Zendesk sharedClient = mock(Zendesk.class);
        component.setZendesk(sharedClient);

        ZendeskEndpoint endpoint = (ZendeskEndpoint) context.getEndpoint("zendesk:getTicket");

        // getApiProxy() calls the private getZendesk(), which must return the shared client
        Object proxy = endpoint.getApiProxy(null, Map.of());

        assertSame(sharedClient, proxy,
                "endpoint must reuse the component's shared Zendesk client when connection settings match");
    }

    /**
     * When the endpoint overrides a connection setting (serverUrl), it must NOT reuse the component's client.
     */
    @Test
    void endpointWithDifferentServerUrlMustNotReuseComponentClient() throws Exception {
        Zendesk sharedClient = mock(Zendesk.class);
        component.setZendesk(sharedClient);

        // Override serverUrl in the URI — the endpoint gets its own client
        ZendeskEndpoint endpoint
                = (ZendeskEndpoint) context.getEndpoint("zendesk:getTicket?serverUrl=https://other.zendesk.com");

        Object proxy = endpoint.getApiProxy(null, Map.of());

        // must NOT be the shared client — the connection settings differ
        assertNotSame(sharedClient, proxy,
                "endpoint with a different serverUrl must not reuse the component's shared client");
    }

    /**
     * CAMEL-27971 null-client guard: when only component options are set (no Zendesk object injected), the endpoint
     * must create its own client instead of returning null. Before the fix, hasMatchingConnectionSettings() was always
     * true (options are copied to the endpoint in createEndpoint), so getZendesk() would return
     * getComponent().getZendesk() == null, causing an NPE at invoke time.
     */
    @Test
    void endpointMustCreateClientWhenComponentHasNoSharedClient() throws Exception {
        // No setZendesk() call — component has only options, no shared Zendesk instance
        ZendeskEndpoint endpoint = (ZendeskEndpoint) context.getEndpoint("zendesk:getTicket");

        Object proxy = endpoint.getApiProxy(null, Map.of());

        assertNotNull(proxy, "endpoint must create its own client when the component has no shared Zendesk instance");
    }

    /**
     * CAMEL-27971 double-close guard: stopping one endpoint that shares the component's Zendesk client must NOT close
     * that shared client. Only an endpoint that created its own client must close it on stop.
     */
    @Test
    void stoppingSharedEndpointMustNotCloseComponentClient() throws Exception {
        Zendesk sharedClient = mock(Zendesk.class);
        component.setZendesk(sharedClient);

        ZendeskEndpoint endpoint = (ZendeskEndpoint) context.getEndpoint("zendesk:getTicket");
        endpoint.start();

        // prime the shared proxy
        assertSame(sharedClient, endpoint.getApiProxy(null, Map.of()));

        // stopping the endpoint must not close the shared client
        endpoint.stop();

        // The component's shared Zendesk instance must still be alive (no close() call on mock)
        verify(sharedClient, never()).close();
    }
}
