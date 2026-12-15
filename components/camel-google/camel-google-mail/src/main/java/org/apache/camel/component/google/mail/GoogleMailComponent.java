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
package org.apache.camel.component.google.mail;

import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import com.google.api.services.gmail.Gmail;
import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.component.google.mail.internal.GoogleMailApiCollection;
import org.apache.camel.component.google.mail.internal.GoogleMailApiName;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.component.AbstractApiComponent;

@Component("google-mail")
public class GoogleMailComponent
        extends AbstractApiComponent<GoogleMailApiName, GoogleMailConfiguration, GoogleMailApiCollection> {

    @Metadata(description = "The shared configuration of the component, whose options are the defaults of the options of"
                            + " each endpoint.")
    GoogleMailConfiguration configuration;
    @Metadata(label = "advanced", description = "To use a custom GoogleMailClientFactory as factory for creating the client."
                                                + " The default is BatchGoogleMailClientFactory.")
    private GoogleMailClientFactory clientFactory;
    private final Lock clientLock = new ReentrantLock();
    private volatile Gmail client;

    public GoogleMailComponent() {
        super(GoogleMailApiName.class, GoogleMailApiCollection.getCollection());
    }

    public GoogleMailComponent(CamelContext context) {
        super(context, GoogleMailApiName.class, GoogleMailApiCollection.getCollection());
    }

    @Override
    protected GoogleMailApiName getApiName(String apiNameStr) {
        return getCamelContext().getTypeConverter().convertTo(GoogleMailApiName.class, apiNameStr);
    }

    /**
     * Gets the client for the configuration of the component, created on first use and kept until the component stops.
     * It serves callers that have no endpoint, such as the {@code google-mail:update-message-labels} data type
     * transformer. Endpoints do not use it: each endpoint creates its own client from its own options.
     */
    public Gmail getClient() {
        Gmail answer = client;
        if (answer == null) {
            clientLock.lock();
            try {
                if (client == null) {
                    client = getClient(getConfiguration());
                }
                answer = client;
            } finally {
                clientLock.unlock();
            }
        }
        return answer;
    }

    /**
     * Creates a client for the given configuration with the client factory of the component. Each endpoint creates its
     * own client from its own options and keeps it for its lifetime.
     */
    public Gmail getClient(GoogleMailConfiguration config) {
        if (config.getClientId() != null && !config.getClientId().isBlank()
                && config.getClientSecret() != null && !config.getClientSecret().isBlank()) {
            return getClientFactory().makeClient(config.getClientId(),
                    config.getClientSecret(), config.getScopesAsList(),
                    config.getApplicationName(), config.getRefreshToken(), config.getAccessToken());
        } else if (config.getServiceAccountKey() != null && !config.getServiceAccountKey().isBlank()) {
            return getClientFactory().makeClient(getCamelContext(), config.getServiceAccountKey(),
                    config.getScopesAsList(), config.getApplicationName(), config.getDelegate());
        } else {
            throw new IllegalArgumentException(
                    "(clientId and clientSecret) or serviceAccountKey are required to create Gmail client");
        }
    }

    public GoogleMailClientFactory getClientFactory() {
        if (clientFactory == null) {
            clientFactory = new BatchGoogleMailClientFactory();
        }
        return clientFactory;
    }

    /**
     * The shared configuration of the component, whose options are the defaults of the options of each endpoint.
     */
    @Override
    public void setConfiguration(GoogleMailConfiguration configuration) {
        super.setConfiguration(configuration);
    }

    @Override
    public GoogleMailConfiguration getConfiguration() {
        if (configuration == null) {
            configuration = new GoogleMailConfiguration();
        }
        return super.getConfiguration();
    }

    /**
     * To use a custom GoogleMailClientFactory as factory for creating the client. The default is
     * BatchGoogleMailClientFactory.
     */
    public void setClientFactory(GoogleMailClientFactory clientFactory) {
        this.clientFactory = clientFactory;
    }

    @Override
    protected Endpoint createEndpoint(
            String uri, String methodName, GoogleMailApiName apiName, GoogleMailConfiguration endpointConfiguration) {
        endpointConfiguration.setApiName(apiName);
        endpointConfiguration.setMethodName(methodName);
        return new GoogleMailEndpoint(uri, this, apiName, methodName, endpointConfiguration);
    }

    @Override
    protected void doStop() throws Exception {
        client = null;
        super.doStop();
    }
}
