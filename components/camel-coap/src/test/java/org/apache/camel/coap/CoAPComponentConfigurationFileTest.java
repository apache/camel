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
package org.apache.camel.coap;

import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.eclipse.californium.core.CoapServer;
import org.eclipse.californium.core.config.CoapConfig;
import org.eclipse.californium.elements.config.Configuration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * The configuration file is used by the servers and clients of the component, and does not replace the JVM-wide
 * standard configuration of Californium.
 */
@ResourceLock("californium-standard-configuration")
public class CoAPComponentConfigurationFileTest extends CoAPTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getComponent("coap", CoAPComponent.class).setConfigurationFile("coap-test-configuration.properties");
        return context;
    }

    @Test
    void configurationFileDoesNotReplaceTheStandardConfiguration() throws Exception {
        Configuration standard = new Configuration();
        Configuration.setStandard(standard);
        try {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    fromF("coap://localhost:%d/hello", PORT.getPort()).routeId("server").setBody(constant("Hello"));
                }
            });
            assertEquals("Hello",
                    template.requestBody("coap://localhost:" + PORT.getPort() + "/hello", null, String.class));

            assertSame(standard, Configuration.getStandard());

            CoAPEndpoint endpoint = (CoAPEndpoint) context.getRoute("server").getEndpoint();
            CoapServer server = endpoint.getCoapServer();
            assertNotSame(standard, server.getConfig());
            assertEquals(3000L, server.getConfig().get(CoapConfig.ACK_TIMEOUT, TimeUnit.MILLISECONDS));

            Configuration loaded = context.getComponent("coap", CoAPComponent.class).loadConfiguration();
            assertEquals(3000L, loaded.get(CoapConfig.ACK_TIMEOUT, TimeUnit.MILLISECONDS));
            assertSame(standard, Configuration.getStandard());
        } finally {
            // as CoAPTestSupport sets it
            Configuration.createStandardWithoutFile();
        }
    }
}
