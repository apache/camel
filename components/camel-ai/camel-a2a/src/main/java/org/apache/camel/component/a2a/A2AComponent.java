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
package org.apache.camel.component.a2a;

import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.SSLContextParametersAware;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;

/**
 * A2A component for agent-to-agent communication.
 */
@Component(A2AConstants.SCHEME)
public class A2AComponent extends DefaultComponent implements SSLContextParametersAware {

    @Metadata(label = "security", defaultValue = "false",
              description = "Whether to use the CamelContext SSL configuration for HTTPS card discovery and producer calls when the endpoint has no sslContextParameters."
                            + " Global TLS key managers restrict the initial producer destination to host or the HTTP(S) agentCardSource origin."
                            + " Enabling followRedirects allows subsequent requests to other HTTPS origins.")
    private boolean useGlobalSslContextParameters;

    @Override
    public boolean isUseGlobalSslContextParameters() {
        return useGlobalSslContextParameters;
    }

    /**
     * Whether to use the CamelContext SSL configuration for HTTPS card discovery and producer calls when the endpoint
     * has no sslContextParameters. Global TLS key managers restrict the initial producer destination to host or the
     * HTTP(S) agentCardSource origin. Enabling followRedirects allows subsequent requests to other HTTPS origins.
     */
    @Override
    public void setUseGlobalSslContextParameters(boolean useGlobalSslContextParameters) {
        this.useGlobalSslContextParameters = useGlobalSslContextParameters;
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        A2AConfiguration configuration = new A2AConfiguration();
        A2AEndpoint endpoint = new A2AEndpoint(uri, this, configuration);
        endpoint.setAgentCardSource(remaining);
        setProperties(endpoint, parameters);
        if (configuration.getSslContextParameters() == null) {
            configuration.setSslContextParameters(retrieveGlobalSslContextParameters());
        }
        return endpoint;
    }
}
