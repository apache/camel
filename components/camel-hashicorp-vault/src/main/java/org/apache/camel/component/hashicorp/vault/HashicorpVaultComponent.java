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
package org.apache.camel.component.hashicorp.vault;

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.SSLContextParametersAware;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.util.ObjectHelper;

/**
 * HashiCorp Vault component
 */
@Component("hashicorp-vault")
public class HashicorpVaultComponent extends DefaultComponent implements SSLContextParametersAware {
    @Metadata
    private HashicorpVaultConfiguration configuration = new HashicorpVaultConfiguration();
    @Metadata(label = "security",
              description = "Enable usage of global SSL context parameters, for an endpoint that sets neither "
                            + "sslContextParameters nor trustStore and keyStore.")
    private boolean useGlobalSslContextParameters;

    public HashicorpVaultComponent() {
    }

    public HashicorpVaultComponent(final CamelContext context) {
        super(context);
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        if (remaining == null || remaining.isBlank()) {
            throw new IllegalArgumentException("A vault name must be specified.");
        }

        final HashicorpVaultConfiguration epConfiguration
                = this.configuration != null ? this.configuration.copy() : new HashicorpVaultConfiguration();

        // set account or topic name
        epConfiguration.setSecretsEngine(remaining);

        final HashicorpVaultEndpoint endpoint = new HashicorpVaultEndpoint(uri, this, epConfiguration);
        setProperties(endpoint, parameters);

        if (epConfiguration.getSslContextParameters() == null && ObjectHelper.isEmpty(epConfiguration.getTrustStore())
                && ObjectHelper.isEmpty(epConfiguration.getKeyStore())) {
            // the global TLS configuration, unless the endpoint has one of its own
            epConfiguration.setSslContextParameters(retrieveGlobalSslContextParameters());
        }

        if (epConfiguration.getVaultTemplate() == null) {
            // without a vault template the endpoint logs in itself, with the login it is configured with
            HashicorpVaultClient.validate(endpoint.clientSettings());
        }

        return endpoint;
    }

    @Override
    public boolean isUseGlobalSslContextParameters() {
        return this.useGlobalSslContextParameters;
    }

    /**
     * Enable usage of global SSL context parameters, for an endpoint that sets neither sslContextParameters nor
     * trustStore and keyStore.
     */
    @Override
    public void setUseGlobalSslContextParameters(boolean useGlobalSslContextParameters) {
        this.useGlobalSslContextParameters = useGlobalSslContextParameters;
    }
}
