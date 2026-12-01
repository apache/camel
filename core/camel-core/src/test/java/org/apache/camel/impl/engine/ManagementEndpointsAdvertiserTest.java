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
package org.apache.camel.impl.engine;

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.PropertiesComponent;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ManagementEndpointsAdvertiserTest {

    private static String describe(Map<String, String> properties) throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            PropertiesComponent pc = context.getPropertiesComponent();
            properties.forEach(pc::addInitialProperty);
            return ManagementEndpointsAdvertiser.describe(pc);
        }
    }

    @Test
    void nothingConfigured() throws Exception {
        assertThat(describe(Map.of())).isNull();
    }

    @Test
    void camelMain() throws Exception {
        assertThat(describe(Map.of(
                "camel.management.port", "9000",
                "camel.management.healthPath", "/health",
                "camel.metrics.path", "/metrics")))
                .isEqualTo("Management services: port: 9000, health path: /health, metrics path: /metrics");
    }

    @Test
    void springBoot() throws Exception {
        assertThat(describe(Map.of(
                "management.server.port", "9001",
                "management.endpoints.web.path-mapping.health", "/h")))
                .isEqualTo("Management services: port: 9001, health path: /h, metrics path: default");
    }

    @Test
    void quarkus() throws Exception {
        assertThat(describe(Map.of(
                "quarkus.management.port", "9002",
                "quarkus.micrometer.export.prometheus.path", "/prom")))
                .isEqualTo("Management services: port: 9002, health path: default, metrics path: /prom");
    }

    @Test
    void dashCaseKey() throws Exception {
        assertThat(describe(Map.of("camel.management.health-path", "/live")))
                .isEqualTo("Management services: port: default, health path: /live, metrics path: default");
    }

    @Test
    void enabledWithoutAnyValueDoesNotNameTheDefaults() throws Exception {
        assertThat(describe(Map.of("camel.management.enabled", "true")))
                .isEqualTo("Management services: port: default, health path: default, metrics path: default");
    }

    @Test
    void advertiseDisabled() throws Exception {
        assertThat(describe(Map.of(
                "camel.managementAdvertiseEnabled", "false",
                "camel.management.port", "9000")))
                .isNull();
    }

    @Test
    void advertiseDisabledWithDashCaseKey() throws Exception {
        assertThat(describe(Map.of(
                "camel.management-advertise-enabled", "false",
                "camel.management.port", "9000")))
                .isNull();
    }

    @Test
    void advertiseExplicitlyEnabled() throws Exception {
        assertThat(describe(Map.of(
                "camel.managementAdvertiseEnabled", "true",
                "camel.management.port", "9000")))
                .isEqualTo("Management services: port: 9000, health path: default, metrics path: default");
    }

    @Test
    void disabledAndNothingElseIsNotAdvertised() throws Exception {
        assertThat(describe(Map.of("camel.management.enabled", "false"))).isNull();
    }
}
