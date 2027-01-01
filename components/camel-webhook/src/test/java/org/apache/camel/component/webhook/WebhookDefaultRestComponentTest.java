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

import java.util.HashMap;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Endpoint;
import org.apache.camel.Processor;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.ComponentResolver;
import org.apache.camel.spi.RestConfiguration;
import org.apache.camel.spi.RestConsumerFactory;
import org.apache.camel.support.DefaultComponent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Which REST component a webhook uses when no component is configured: the components on the classpath are the ones the
 * component resolver of this test finds.
 */
public class WebhookDefaultRestComponentTest {

    private final Map<String, Component> classpath = new HashMap<>();
    private CamelContext context;

    @BeforeEach
    public void createContext() {
        context = new DefaultCamelContext();
        context.getCamelContextExtension().addContextPlugin(ComponentResolver.class, (name, ctx) -> classpath.get(name));
        context.start();
    }

    @AfterEach
    public void stopContext() {
        context.stop();
    }

    @Test
    public void testOnlyPlatformHttp() {
        Component platformHttp = onClasspath("platform-http");

        assertSame(platformHttp, locate());
    }

    @Test
    public void testTheOnlyOtherComponentBeforePlatformHttp() {
        // platform-http can be on the classpath without an HTTP server, as a dependency of another component
        onClasspath("platform-http");
        Component undertow = onClasspath("undertow");

        assertSame(undertow, locate());
        assertSame(undertow, locate());
    }

    @Test
    public void testPlatformHttpWhenSeveralOtherComponents() {
        Component platformHttp = onClasspath("platform-http");
        onClasspath("jetty");
        onClasspath("undertow");

        assertSame(platformHttp, locate());
        // and the next webhook uses the same component
        assertSame(platformHttp, locate());
    }

    @Test
    public void testSeveralOtherComponentsWithoutPlatformHttp() {
        onClasspath("jetty");
        onClasspath("undertow");

        assertThrows(IllegalArgumentException.class, this::locate);
    }

    @Test
    public void testNoComponent() {
        assertThrows(IllegalStateException.class, this::locate);
    }

    private RestConsumerFactory locate() {
        return WebhookUtils.locateRestConsumerFactory(context, new WebhookConfiguration());
    }

    private Component onClasspath(String name) {
        Component component = new RestComponent();
        classpath.put(name, component);
        return component;
    }

    private static class RestComponent extends DefaultComponent implements RestConsumerFactory {

        @Override
        protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Consumer createConsumer(
                CamelContext camelContext, Processor processor, String verb, String basePath, String uriTemplate,
                String consumes, String produces, RestConfiguration configuration, Map<String, Object> parameters) {
            throw new UnsupportedOperationException();
        }
    }
}
