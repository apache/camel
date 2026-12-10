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
package org.apache.camel.component.docker;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.DefaultMessage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

public class DockerHelperTest {

    @Test
    void transformHeaderTestFromHeader() {
        String headerField = DockerHelper.transformFromHeaderName(DockerConstants.DOCKER_REGISTRY);
        assertEquals("registry", headerField);
    }

    @Test
    void registryHostOfImageReference() {
        assertEquals("docker.io", DockerHelper.getImageRegistryHost("ubuntu"));
        assertEquals("docker.io", DockerHelper.getImageRegistryHost("ubuntu:24.04"));
        assertEquals("docker.io", DockerHelper.getImageRegistryHost("library/ubuntu"));
        assertEquals("docker.io", DockerHelper.getImageRegistryHost("team/app:1.0"));
        assertEquals("docker.io", DockerHelper.getImageRegistryHost("docker.io/library/ubuntu"));
        assertEquals("docker.io", DockerHelper.getImageRegistryHost("index.docker.io/team/app"));
        assertEquals("docker.io", DockerHelper.getImageRegistryHost("registry-1.docker.io/team/app"));
        assertEquals("docker.io", DockerHelper.getImageRegistryHost("ubuntu@sha256:0123456789abcdef"));
        assertEquals("localhost", DockerHelper.getImageRegistryHost("localhost/app"));
        assertEquals("localhost:5000", DockerHelper.getImageRegistryHost("localhost:5000/team/app:1.0"));
        assertEquals("registry.example.com", DockerHelper.getImageRegistryHost("registry.example.com/team/app"));
        assertEquals("registry.example.com:5000",
                DockerHelper.getImageRegistryHost("Registry.Example.com:5000/team/app@sha256:0123456789abcdef"));
        assertEquals("myregistry", DockerHelper.getImageRegistryHost("MyRegistry/app"));
        assertNull(DockerHelper.getImageRegistryHost(null));
        assertNull(DockerHelper.getImageRegistryHost(""));
    }

    @Test
    void registryHostOfServerAddress() {
        assertEquals("docker.io", DockerHelper.getServerAddressRegistryHost("https://index.docker.io/v1/"));
        assertEquals("docker.io", DockerHelper.getServerAddressRegistryHost("http://docker.io/v1"));
        assertEquals("docker.io", DockerHelper.getServerAddressRegistryHost("docker.io"));
        assertEquals("docker.io", DockerHelper.getServerAddressRegistryHost("registry-1.docker.io"));
        assertEquals("registry.example.com:5000",
                DockerHelper.getServerAddressRegistryHost("https://Registry.Example.com:5000/v2/"));
        assertEquals("localhost:5000", DockerHelper.getServerAddressRegistryHost("localhost:5000"));
        assertNull(DockerHelper.getServerAddressRegistryHost(null));
        assertNull(DockerHelper.getServerAddressRegistryHost(" "));
    }

    @Test
    void getPropertyWithTypeConversion() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.start();
            Exchange exchange = new DefaultExchange(context);
            Message message = new DefaultMessage(exchange);

            DockerConfiguration configuration = new DockerConfiguration();
            configuration.getParameters().put("initialRange", "60000");

            // Test Long conversion from String
            Long result = DockerHelper.getProperty(DockerConstants.DOCKER_INITIAL_RANGE, configuration, message, Long.class);
            assertEquals(60000L, result);

            // Test Integer conversion from String
            configuration.getParameters().put("port", "2376");
            Integer portResult = DockerHelper.getProperty(DockerConstants.DOCKER_PORT, configuration, message, Integer.class);
            assertEquals(2376, portResult);

            // Test Boolean conversion from String
            configuration.getParameters().put("secure", "true");
            Boolean secureResult
                    = DockerHelper.getProperty(DockerConstants.DOCKER_SECURE, configuration, message, Boolean.class);
            assertEquals(Boolean.TRUE, secureResult);

            context.stop();
        }
    }

    @Test
    void getPropertyWithTypeConversionViaCamelContext() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.start();

            DockerConfiguration configuration = new DockerConfiguration();
            configuration.getParameters().put("initialRange", "60000");

            // Test Long conversion from String via CamelContext overload
            Long result
                    = DockerHelper.getProperty(DockerConstants.DOCKER_INITIAL_RANGE, configuration, context, Long.class, null);
            assertEquals(60000L, result);

            // Test Integer conversion from String via CamelContext overload
            configuration.getParameters().put("port", "2376");
            Integer portResult
                    = DockerHelper.getProperty(DockerConstants.DOCKER_PORT, configuration, context, Integer.class, null);
            assertEquals(2376, portResult);

            // Test Boolean conversion from String via CamelContext overload
            configuration.getParameters().put("secure", "true");
            Boolean secureResult
                    = DockerHelper.getProperty(DockerConstants.DOCKER_SECURE, configuration, context, Boolean.class, null);
            assertEquals(Boolean.TRUE, secureResult);

            // Test default value when property is not set
            Long defaultResult = DockerHelper.getProperty(DockerConstants.DOCKER_INITIAL_RANGE + "Missing", configuration,
                    context, Long.class, 42L);
            assertEquals(42L, defaultResult);

            // Test null when property is not set and no default
            Long nullResult = DockerHelper.getProperty(DockerConstants.DOCKER_INITIAL_RANGE + "Missing", configuration, context,
                    Long.class, null);
            assertNull(nullResult);

            context.stop();
        }
    }

}
