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

import org.apache.camel.BeanInject;
import org.apache.camel.CamelContext;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.main.junit5.CamelMainTest;
import org.apache.camel.test.main.junit5.common.MyConfiguration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class MethodCamelTest {

    @BeanInject
    CamelContext context;

    @CamelMainTest(configurationClasses = MyConfiguration.class, routeLocations = "method-routes/base.xml",
                   propertyPlaceholderLocations = "classpath:method-extra.properties")
    void shouldPreserveApplicationRoutesAndProperties() {
        assertEquals("Will", context.resolvePropertyPlaceholders("{{name}}"));
        assertEquals("extra-file", context.resolvePropertyPlaceholders("{{extraOnly}}"));
        assertNotNull(context.getRoute("foo"));
        assertNotNull(context.getRoute("method-base"));
    }

    @CamelMainTest(properties = {
            "camel.component.properties.location=classpath:method-base.properties",
            "camel.main.routesIncludePattern=method-routes/base.xml" },
                   propertyPlaceholderLocations = "classpath:method-extra.properties")
    void shouldPreserveExplicitComponentLocation() {
        assertEquals("base-file", context.resolvePropertyPlaceholders("{{baseOnly}}"));
        assertEquals("extra", context.resolvePropertyPlaceholders("{{sharedKey}}"));
    }

    @CamelMainTest(replaceEndpointsWithMock = "*", properties = "camel.main.routesIncludePattern=classpath:no-routes/*.xml")
    void shouldNotReplaceMockEndpointsAgain() {
        MockEndpoint replacement = context.getEndpoint("unavailable:any?invalid=true", MockEndpoint.class);
        assertSame(replacement, context.getEndpoint("mock:unavailable:any"));
        assertSame(context.getEndpoint("http://host?option=true"), context.getEndpoint("mock:http:host"));
        assertEquals("Will", context.resolvePropertyPlaceholders("{{name}}"));
    }
}
