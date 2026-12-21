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
package org.apache.camel.test.main.junit5.annotation;

import java.util.ArrayList;
import java.util.List;

import org.apache.camel.BeanInject;
import org.apache.camel.CamelContext;
import org.apache.camel.EndpointInject;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.ServiceStatus;
import org.apache.camel.api.management.ManagedCamelContext;
import org.apache.camel.test.main.junit5.CamelMainTest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.TestInstance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

@CamelMainTest(properties = { "camel.main.routesIncludePattern=method-routes/base.xml", "message=class" },
               propertyPlaceholderLocations = "classpath:method-base.properties", shutdownTimeout = 23)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MethodCamelTestPerClassTest {

    @BeanInject
    CamelContext context;

    @EndpointInject("direct:method")
    ProducerTemplate template;

    private final List<CamelContext> methodContexts = new ArrayList<>();
    private CamelContext sharedContext;

    @BeforeEach
    void checkLifecycle(TestInfo testInfo) {
        assertEquals(ServiceStatus.Started, context.getStatus());
        if (testInfo.getTestMethod().orElseThrow().isAnnotationPresent(CamelMainTest.class)) {
            for (CamelContext previous : methodContexts) {
                assertNotSame(previous, context);
                assertEquals(ServiceStatus.Stopped, previous.getStatus());
            }
            if (sharedContext != null) {
                assertNotSame(sharedContext, context);
                assertEquals(ServiceStatus.Started, sharedContext.getStatus());
            }
            methodContexts.add(context);
        } else if (testInfo.getTestClass().orElseThrow() == getClass()) {
            if (sharedContext == null) {
                sharedContext = context;
            } else {
                assertSame(sharedContext, context);
            }
        }
    }

    @AfterEach
    void contextIsStillRunning() {
        assertEquals(ServiceStatus.Started, context.getStatus());
    }

    @AfterAll
    void checkMethodContextsAreClosed() {
        for (CamelContext methodContext : methodContexts) {
            assertEquals(ServiceStatus.Stopped, methodContext.getStatus());
        }
        if (sharedContext != null) {
            assertEquals(ServiceStatus.Started, sharedContext.getStatus());
        }
    }

    @CamelMainTest(useJmx = true, shutdownTimeout = 7)
    void shouldOverrideClassSettingsForThisMethod() {
        assertEquals(7, context.getShutdownStrategy().getTimeout());
        assertNotNull(context.getCamelContextExtension().getContextPlugin(ManagedCamelContext.class).getManagedCamelContext());
    }

    @CamelMainTest(value = "method-routes/extra.xml", routeLocations = "method-routes/route.xml",
                   properties = "message=first")
    void shouldAppendBothRouteLocationAttributesAndOverrideClassProperties() throws Exception {
        assertEquals(23, context.getShutdownStrategy().getTimeout());
        assertEquals("first", template.requestBody("direct:method", "ignored", String.class));
        assertEquals("base", template.requestBody("direct:base", "ignored", String.class));
        assertEquals(3, context.getRoutes().size());
        assertEquals("base-file", context.resolvePropertyPlaceholders("{{baseOnly}}"));
    }

    @CamelMainTest(routeLocations = "method-routes/route.xml",
                   properties = "message=second",
                   propertyPlaceholderLocations = "classpath:method-extra.properties")
    void shouldUseIndependentPropertiesAndRoutes() throws Exception {
        assertEquals("second", template.requestBody("direct:method", "ignored", String.class));
        assertEquals(2, context.getRoutes().size());
        assertEquals("extra", context.resolvePropertyPlaceholders("{{sharedKey}}"));
        assertEquals("extra-file", context.resolvePropertyPlaceholders("{{extraOnly}}"));
        assertEquals("base-file", context.resolvePropertyPlaceholders("{{baseOnly}}"));
    }

    @Test
    void shouldKeepClassConfigurationForOrdinaryTests() {
        assertEquals("class", context.resolvePropertyPlaceholders("{{message}}"));
        assertEquals(1, context.getRoutes().size());
    }

    @Test
    void shouldStillShareTheOrdinaryTestContext() {
        assertEquals("class", context.resolvePropertyPlaceholders("{{message}}"));
        assertEquals(1, context.getRoutes().size());
    }

    @Nested
    @CamelMainTest(properties = "message=nested")
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class NestedTest {

        @CamelMainTest(routeLocations = "method-routes/route.xml")
        void shouldInheritNestedConfiguration() throws Exception {
            assertEquals("nested", template.requestBody("direct:method", "ignored", String.class));
        }

        @CamelMainTest(routeLocations = "method-routes/route.xml",
                       properties = "message=nested-method")
        void shouldOverrideNestedConfiguration() throws Exception {
            assertEquals("nested-method", template.requestBody("direct:method", "ignored", String.class));
        }
    }
}
