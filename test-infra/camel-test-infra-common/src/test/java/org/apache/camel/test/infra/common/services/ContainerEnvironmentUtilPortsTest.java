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
package org.apache.camel.test.infra.common.services;

import org.apache.camel.test.infra.common.services.ContainerEnvironmentUtil.PortConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * camel infra run can bind a container port to a different host port, so that services that listen on the same
 * container port (such as 8080) do not clash on the host (CAMEL-28271). The container is never started, so Docker is
 * not needed.
 */
@SuppressWarnings("resource")
@ResourceLock(ContainerEnvironmentUtil.INFRA_PORT_PROPERTY)
class ContainerEnvironmentUtilPortsTest {

    private static GenericContainer<?> newContainer() {
        return new GenericContainer<>(DockerImageName.parse("alpine:3.20"));
    }

    @Test
    void theHostPortIsTheContainerPortByDefault() {
        assertEquals(8080, PortConfig.primary(8080).hostPort());
        assertEquals(8080, PortConfig.secondary(8080).hostPort());
    }

    @Test
    void theHostPortCanDifferFromTheContainerPort() {
        PortConfig primary = PortConfig.primary(8080, 8084);
        assertEquals(8080, primary.containerPort());
        assertEquals(8084, primary.hostPort());
        assertTrue(primary.primary());

        PortConfig secondary = PortConfig.secondary(8080, 8089);
        assertEquals(8080, secondary.containerPort());
        assertEquals(8089, secondary.hostPort());
        assertFalse(secondary.primary());
    }

    @Test
    void fixedPortModeBindsTheHostPorts() {
        GenericContainer<?> container = newContainer();

        ContainerEnvironmentUtil.configurePorts(container, true, PortConfig.primary(6650),
                PortConfig.secondary(8080, 8089));

        assertTrue(container.getExposedPorts().contains(8080), container.getExposedPorts().toString());
        assertTrue(container.getPortBindings().contains("6650:6650/tcp"), container.getPortBindings().toString());
        assertTrue(container.getPortBindings().contains("8089:8080/tcp"), container.getPortBindings().toString());
    }

    @Test
    void configurePortWithADefaultHostPort() {
        GenericContainer<?> container = newContainer();

        ContainerEnvironmentUtil.configurePort(container, true, 8080, 8087);

        assertTrue(container.getExposedPorts().contains(8080), container.getExposedPorts().toString());
        assertTrue(container.getPortBindings().contains("8087:8080/tcp"), container.getPortBindings().toString());
    }

    @Test
    void randomPortModeHasNoBindings() {
        GenericContainer<?> container = newContainer();

        ContainerEnvironmentUtil.configurePort(container, false, 8080, 8087);

        assertTrue(container.getExposedPorts().contains(8080), container.getExposedPorts().toString());
        assertTrue(container.getPortBindings().isEmpty(), container.getPortBindings().toString());
    }

    @Test
    void theConfiguredPortOverridesTheDefaultHostPortOfThePrimaryPort() {
        String previous = System.getProperty(ContainerEnvironmentUtil.INFRA_PORT_PROPERTY);
        System.setProperty(ContainerEnvironmentUtil.INFRA_PORT_PROPERTY, "9999");
        try {
            GenericContainer<?> container = newContainer();

            ContainerEnvironmentUtil.configurePorts(container, true, PortConfig.primary(8080, 8087),
                    PortConfig.secondary(9000, 8089));

            assertTrue(container.getPortBindings().contains("9999:8080/tcp"), container.getPortBindings().toString());
            assertTrue(container.getPortBindings().contains("8089:9000/tcp"), container.getPortBindings().toString());
        } finally {
            if (previous == null) {
                System.clearProperty(ContainerEnvironmentUtil.INFRA_PORT_PROPERTY);
            } else {
                System.setProperty(ContainerEnvironmentUtil.INFRA_PORT_PROPERTY, previous);
            }
        }
    }
}
