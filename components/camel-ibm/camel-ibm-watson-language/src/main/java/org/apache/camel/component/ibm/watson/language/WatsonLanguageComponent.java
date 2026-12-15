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
}
