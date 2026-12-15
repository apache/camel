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
package org.apache.camel.component.dapr;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.util.PropertiesHelper;

@Component("dapr")
public class DaprComponent extends DefaultComponent {

    @Metadata(description = "The configuration shared by the endpoints of this component.")
    private DaprConfiguration configuration = new DaprConfiguration();
    @Metadata(label = "advanced",
              description = "To use a custom HeaderFilterStrategy to filter header to and from Camel message.")
    private HeaderFilterStrategy headerFilterStrategy;

    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        if (remaining == null || remaining.isBlank()) {
            throw new IllegalArgumentException("Operation name must be specified.");
        }

        final DaprConfiguration config = this.configuration != null ? this.configuration.copy() : new DaprConfiguration();
        config.setOperation(DaprOperation.valueOf(remaining));

        Map<String, Object> metadata = PropertiesHelper.extractProperties(parameters, "metadata.");
        if (!metadata.isEmpty()) {
            Map<String, String> merged = new LinkedHashMap<>();
            if (config.getMetadata() != null) {
                merged.putAll(config.getMetadata());
            }
            metadata.forEach((k, v) -> merged.put(k, v != null ? v.toString() : null));
            config.setMetadata(merged);
        }

        DaprEndpoint endpoint = new DaprEndpoint(uri, this, config);
        endpoint.setHeaderFilterStrategy(headerFilterStrategy);
        setProperties(endpoint, parameters);

        return endpoint;
    }

    public DaprConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * The configuration shared by the endpoints of this component.
     */
    public void setConfiguration(DaprConfiguration configuration) {
        this.configuration = configuration;
    }

    public HeaderFilterStrategy getHeaderFilterStrategy() {
        return headerFilterStrategy;
    }

    /**
     * To use a custom HeaderFilterStrategy to filter header to and from Camel message.
     */
    public void setHeaderFilterStrategy(HeaderFilterStrategy headerFilterStrategy) {
        this.headerFilterStrategy = headerFilterStrategy;
    }
}
