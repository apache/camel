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
package org.apache.camel.component.ibm.watson.tts;

import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.HealthCheckComponent;

@Component("ibm-watson-text-to-speech")
public class WatsonTextToSpeechComponent extends HealthCheckComponent {

    @Metadata(description = "The shared configuration of the endpoints. Each endpoint starts from a copy of it, and"
                            + " its endpoint options override the values.")
    private WatsonTextToSpeechConfiguration configuration = new WatsonTextToSpeechConfiguration();

    public WatsonTextToSpeechComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        WatsonTextToSpeechConfiguration config
                = configuration != null ? configuration.copy() : new WatsonTextToSpeechConfiguration();

        WatsonTextToSpeechEndpoint endpoint = new WatsonTextToSpeechEndpoint(uri, this, config);
        setProperties(endpoint, parameters);

        return endpoint;
    }

    public WatsonTextToSpeechConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * The shared configuration of the endpoints. Each endpoint starts from a copy of it, and its endpoint options
     * override the values.
     */
    public void setConfiguration(WatsonTextToSpeechConfiguration configuration) {
        this.configuration = configuration;
    }
}
