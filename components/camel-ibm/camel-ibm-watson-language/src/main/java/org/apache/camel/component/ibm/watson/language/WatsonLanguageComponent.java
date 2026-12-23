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
package org.apache.camel.component.ibm.watson.language;

import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.HealthCheckComponent;

@Component("ibm-watson-language")
@Deprecated(since = "4.24")
public class WatsonLanguageComponent extends HealthCheckComponent {

    @Metadata(description = "The configuration shared by the endpoints. Each endpoint starts from a copy of it, and its"
                            + " endpoint options replace single values.")
    private WatsonLanguageConfiguration configuration = new WatsonLanguageConfiguration();

    public WatsonLanguageComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        WatsonLanguageConfiguration config = configuration != null ? configuration.copy() : new WatsonLanguageConfiguration();

        WatsonLanguageEndpoint endpoint = new WatsonLanguageEndpoint(uri, this, config);
        setProperties(endpoint, parameters);

        return endpoint;
    }

    public WatsonLanguageConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * The configuration shared by the endpoints. Each endpoint starts from a copy of it, and its endpoint options
     * replace single values.
     */
    public void setConfiguration(WatsonLanguageConfiguration configuration) {
        this.configuration = configuration;
    }

    @Override
    @Deprecated(since = "4.25")
    public boolean isHealthCheckConsumerEnabled() {
        return super.isHealthCheckConsumerEnabled();
    }

    /**
     * Used for enabling or disabling all consumer based health checks from this component
     */
    @Override
    @Deprecated(since = "4.25")
    @Metadata(label = "health", defaultValue = "true",
              description = "Used for enabling or disabling all consumer based health checks from this component",
              deprecationNote = "Has no effect: this component has no consumer and no health checks.")
    public void setHealthCheckConsumerEnabled(boolean healthCheckConsumerEnabled) {
        super.setHealthCheckConsumerEnabled(healthCheckConsumerEnabled);
    }

    @Override
    @Deprecated(since = "4.25")
    public boolean isHealthCheckProducerEnabled() {
        return super.isHealthCheckProducerEnabled();
    }

    /**
     * Used for enabling or disabling all producer based health checks from this component. Notice: Camel has by default
     * disabled all producer based health-checks. You can turn on producer checks globally by setting
     * camel.health.producersEnabled=true.
     */
    @Override
    @Deprecated(since = "4.25")
    @Metadata(label = "health", defaultValue = "true",
              description = "Used for enabling or disabling all producer based health checks from this component."
                            + " Notice: Camel has by default disabled all producer based health-checks."
                            + " You can turn on producer checks globally by setting camel.health.producersEnabled=true.",
              deprecationNote = "Has no effect: the producer of this component has no health check.")
    public void setHealthCheckProducerEnabled(boolean healthCheckProducerEnabled) {
        super.setHealthCheckProducerEnabled(healthCheckProducerEnabled);
    }
}
