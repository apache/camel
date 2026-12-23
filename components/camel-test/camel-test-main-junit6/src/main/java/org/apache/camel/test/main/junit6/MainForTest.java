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
package org.apache.camel.test.main.junit6;

import java.util.StringJoiner;

import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.main.MainSupport;
import org.apache.camel.spi.PropertiesComponent;

/**
 * An internal implementation of a {@link MainSupport} used to initialize the Camel context the same manner as a real
 * Camel Main application.
 */
final class MainForTest extends MainSupport {

    private final StringJoiner routeLocations = new StringJoiner(",");
    private String methodPropertyLocations;

    void addRouteLocations(String... locations) {
        for (String location : locations) {
            routeLocations.add(location);
        }
    }

    void setMethodPropertyLocations(String locations) {
        methodPropertyLocations = locations;
    }

    @Override
    protected void configurePropertiesService(CamelContext context) throws Exception {
        super.configurePropertiesService(context);
        if (methodPropertyLocations != null) {
            // Main has resolved the profile and class locations. The first file wins on duplicate keys.
            PropertiesComponent properties = context.getPropertiesComponent();
            String existing = String.join(",", properties.getLocations());
            properties.setLocation(existing.isEmpty() ? methodPropertyLocations : methodPropertyLocations + "," + existing);
            // Main binds an explicit component location later, replacing the bootstrap locations.
            String key = "camel.component.properties.location";
            properties.resolveProperty(key)
                    .ifPresent(location -> properties.addOverrideProperty(key, methodPropertyLocations + "," + location));
        }
    }

    @Override
    protected void configureRoutes(CamelContext context) throws Exception {
        if (routeLocations.length() > 0) {
            // Main has now bound the effective pattern, including application.properties and @Configure.
            String pattern = configure().getRoutesIncludePattern();
            configure().setRoutesIncludePattern(pattern == null || pattern.isBlank() || "false".equals(pattern)
                    ? routeLocations.toString() : pattern + "," + routeLocations);
        }
        super.configureRoutes(context);
    }

    @Override
    protected ProducerTemplate findOrCreateCamelTemplate() {
        throw new UnsupportedOperationException();
    }

    @Override
    protected CamelContext createCamelContext() {
        throw new UnsupportedOperationException();
    }

    /**
     * Initialize the given Camel context like a Camel Main application.
     *
     * @param  camelContext the Camel context to initialize.
     * @throws Exception    if an error occurs while initializing the Camel context.
     */
    void init(CamelContext camelContext) throws Exception {
        postProcessCamelContext(camelContext);
    }
}
