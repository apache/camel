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
package org.apache.camel.dsl.yaml;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.apache.camel.BeanInject;
import org.apache.camel.CamelContext;
import org.apache.camel.EndpointInject;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.main.junit6.CamelMainTest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class MethodCamelTest {

    @BeanInject
    CamelContext context;

    @EndpointInject("direct:method")
    ProducerTemplate template;

    @EndpointInject("mock:unavailable:out")
    MockEndpoint mock;

    @CamelMainTest(properties = "message=method=value", replaceEndpointsWithMock = "unavailable:*")
    void shouldOverrideDefaultPropertiesAndLoadDefaultYamlRoutes() throws Exception {
        mock.expectedBodiesReceived("method=value");
        assertEquals("method=value", template.requestBody("direct:method", "ignored", String.class));
        mock.assertIsSatisfied();
        assertEquals("from-file", context.resolvePropertyPlaceholders("{{fileOnly}}"));
        assertNull(context.getComponent("unavailable", false));
        assertSame(mock, context.getEndpoint("unavailable:out?invalid=true"));
    }

    @DefaultRouteTest
    void shouldSupportComposedAnnotationsWithoutLeakingProperties() throws Exception {
        mock.expectedBodiesReceived("default");
        assertEquals("default", template.requestBody("direct:method", "ignored", String.class));
        mock.assertIsSatisfied();
    }

    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    @CamelMainTest(replaceEndpointsWithMock = "unavailable:*")
    @interface DefaultRouteTest {
    }
}
