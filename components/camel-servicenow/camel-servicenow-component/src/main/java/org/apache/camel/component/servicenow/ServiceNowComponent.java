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
package org.apache.camel.component.servicenow;

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.SSLContextParametersAware;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.PropertiesHelper;

/**
 * Represents the component that manages {@link ServiceNowEndpoint}.
 */
@Metadata(label = "verifiers", enums = "parameters,connectivity")
@Component("servicenow")
public class ServiceNowComponent extends DefaultComponent implements SSLContextParametersAware {
    @Metadata(label = "advanced",
              description = "The name of the ServiceNow instance for the endpoints whose URI does not name one.")
    private String instanceName;
    @Metadata(description = "The shared configuration of the endpoints. Each endpoint starts from a copy of it.")
    private ServiceNowConfiguration configuration;
    @Metadata(label = "security", defaultValue = "false",
              description = "Whether to use the global SSL context parameters of the CamelContext when the "
                            + "sslContextParameters option is not set.")
    private boolean useGlobalSslContextParameters;

    public ServiceNowComponent() {
        this(null);
    }

    public ServiceNowComponent(CamelContext camelContext) {
        super(camelContext);

        this.configuration = new ServiceNowConfiguration();
        registerExtension(ServiceNowMetaDataExtension::new);
    }

    // ****************************************
    // Properties
    // ****************************************

    public String getInstanceName() {
        return instanceName;
    }

    /**
     * The name of the ServiceNow instance for the endpoints whose URI does not name one.
     */
    public void setInstanceName(String instanceName) {
        this.instanceName = instanceName;
    }

    public ServiceNowConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * The shared configuration of the endpoints. Each endpoint starts from a copy of it.
     */
    public void setConfiguration(ServiceNowConfiguration configuration) {
        this.configuration = configuration;
    }

    @Override
    public boolean isUseGlobalSslContextParameters() {
        return this.useGlobalSslContextParameters;
    }

    /**
     * Whether to use the global SSL context parameters of the CamelContext when the sslContextParameters option is not
     * set.
     */
    @Override
    public void setUseGlobalSslContextParameters(boolean useGlobalSslContextParameters) {
        this.useGlobalSslContextParameters = useGlobalSslContextParameters;
    }

    // ****************************************
    // Component impl
    // ****************************************

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        final CamelContext context = getCamelContext();
        final ServiceNowConfiguration configuration = this.configuration.copy();

        Map<String, Object> models = PropertiesHelper.extractProperties(parameters, "model.");
        for (Map.Entry<String, Object> entry : models.entrySet()) {
            configuration.addModel(
                    entry.getKey(),
                    EndpointHelper.resolveParameter(context, (String) entry.getValue(), Class.class));
        }

        // request-model. is the prefix of the requestModels option, and requestModel. the older form
        for (String prefix : new String[] { "request-model.", "requestModel." }) {
            Map<String, Object> requestModels = PropertiesHelper.extractProperties(parameters, prefix);
            for (Map.Entry<String, Object> entry : requestModels.entrySet()) {
                configuration.addRequestModel(
                        entry.getKey(),
                        EndpointHelper.resolveParameter(context, (String) entry.getValue(), Class.class));
            }
        }

        // response-model. is the prefix of the responseModels option, and responseModel. the older form
        for (String prefix : new String[] { "response-model.", "responseModel." }) {
            Map<String, Object> responseModels = PropertiesHelper.extractProperties(parameters, prefix);
            for (Map.Entry<String, Object> entry : responseModels.entrySet()) {
                configuration.addResponseModel(
                        entry.getKey(),
                        EndpointHelper.resolveParameter(context, (String) entry.getValue(), Class.class));
            }
        }

        if (ObjectHelper.isEmpty(remaining)) {
            // If an instance is not set on the endpoint uri, use the one set on component.
            remaining = instanceName;
        }

        String instanceName = getCamelContext().resolvePropertyPlaceholders(remaining);
        ServiceNowEndpoint endpoint = new ServiceNowEndpoint(uri, this, configuration, instanceName);
        setProperties(endpoint, parameters);

        if (!configuration.hasApiUrl()) {
            configuration.setApiUrl(String.format("https://%s.service-now.com/api", instanceName));
        }
        if (!configuration.hasOauthTokenUrl()) {
            configuration.setOauthTokenUrl(String.format("https://%s.service-now.com/oauth_token.do", instanceName));
        }
        if (configuration.getSslContextParameters() == null) {
            configuration.setSslContextParameters(retrieveGlobalSslContextParameters());
        }

        return endpoint;
    }

}
