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
package org.apache.camel.component.iggy;

import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.SSLContextParametersAware;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;

@Component("iggy")
public class IggyComponent extends DefaultComponent implements SSLContextParametersAware {

    @Metadata(description = "Allows to pre-configure the Iggy component with common options that the endpoints will "
                            + "reuse.")
    private IggyConfiguration configuration = new IggyConfiguration();

    @Metadata(label = "security", defaultValue = "false",
              description = "Not supported: when true and a global SSLContextParameters is configured, the endpoints fail to"
                            + " start, as the Iggy Java client has no option for these TLS settings. Use tlsEnabled and"
                            + " tlsCertificatePath instead.")
    private boolean useGlobalSslContextParameters;

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        IggyConfiguration config = configuration.copy();

        IggyEndpoint endpoint = new IggyEndpoint(uri, this, config);
        endpoint.setTopicName(remaining);
        setProperties(endpoint, parameters);

        if (config.getSslContextParameters() == null) {
            config.setSslContextParameters(retrieveGlobalSslContextParameters());
        }

        return endpoint;
    }

    public IggyConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * Allows to pre-configure the Iggy component with common options that the endpoints will reuse.
     */
    public void setConfiguration(IggyConfiguration configuration) {
        this.configuration = configuration;
    }

    @Override
    public boolean isUseGlobalSslContextParameters() {
        return this.useGlobalSslContextParameters;
    }

    /**
     * Not supported: when true and a global SSLContextParameters is configured, the endpoints fail to start, as the
     * Iggy Java client has no option for these TLS settings. Use tlsEnabled and tlsCertificatePath instead.
     */
    @Override
    public void setUseGlobalSslContextParameters(boolean useGlobalSslContextParameters) {
        this.useGlobalSslContextParameters = useGlobalSslContextParameters;
    }
}
