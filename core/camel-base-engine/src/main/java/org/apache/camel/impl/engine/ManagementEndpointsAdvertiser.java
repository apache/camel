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

import java.util.List;

import org.apache.camel.spi.PropertiesComponent;
import org.apache.camel.util.StringHelper;

/**
 * Scans the configured properties for the port, health path and metrics path of the management services, so the startup
 * log can advertise them in the same way for all runtimes (Camel Main, Spring Boot and Quarkus).
 * <p/>
 * Only configured values are reported. When a value is not configured via properties it is reported as {@code default}
 * without naming the default, as it differs per runtime.
 */
final class ManagementEndpointsAdvertiser {

    static final String DEFAULT = "default";

    private static final String ADVERTISE_ENABLED_KEY = "camel.managementAdvertiseEnabled";

    // the keys are tried in order, and the first one configured wins
    private static final List<String> ENABLED_KEYS = List.of(
            "camel.management.enabled",
            "quarkus.management.enabled");
    private static final List<String> PORT_KEYS = List.of(
            "camel.management.port",
            "management.server.port",
            "quarkus.management.port");
    private static final List<String> HEALTH_PATH_KEYS = List.of(
            "camel.management.healthPath",
            "management.endpoints.web.path-mapping.health",
            "quarkus.smallrye-health.root-path");
    private static final List<String> METRICS_PATH_KEYS = List.of(
            "camel.metrics.path",
            "management.endpoints.web.path-mapping.prometheus",
            "quarkus.micrometer.export.prometheus.path");

    private ManagementEndpointsAdvertiser() {
    }

    /**
     * Builds the message advertising the management port and paths.
     *
     * @param  pc the properties component to scan
     * @return    the message, or <tt>null</tt> if nothing about the management services is configured, or if the
     *            advertise is disabled
     */
    static String describe(PropertiesComponent pc) {
        if ("false".equalsIgnoreCase(find(pc, List.of(ADVERTISE_ENABLED_KEY)))) {
            return null;
        }
        String enabled = find(pc, ENABLED_KEYS);
        String port = find(pc, PORT_KEYS);
        String health = find(pc, HEALTH_PATH_KEYS);
        String metrics = find(pc, METRICS_PATH_KEYS);

        boolean configured = "true".equalsIgnoreCase(enabled) || port != null || health != null || metrics != null;
        if (!configured) {
            return null;
        }
        return "Management services: port: " + orDefault(port)
               + ", health path: " + orDefault(health)
               + ", metrics path: " + orDefault(metrics);
    }

    private static String orDefault(String value) {
        return value != null ? value : DEFAULT;
    }

    private static String find(PropertiesComponent pc, List<String> keys) {
        for (String key : keys) {
            // properties may be configured with camelCase or dash-case keys
            String value = pc.resolveProperty(key)
                    .or(() -> pc.resolveProperty(StringHelper.camelCaseToDash(key)))
                    .orElse(null);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }
}
