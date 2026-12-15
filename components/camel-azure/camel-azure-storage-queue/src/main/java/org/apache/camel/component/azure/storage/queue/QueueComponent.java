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
package org.apache.camel.component.azure.storage.queue;

import java.util.Map;
import java.util.Set;

import com.azure.storage.common.StorageSharedKeyCredential;
import com.azure.storage.queue.QueueServiceClient;
import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.component.azure.common.CredentialType;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.HealthCheckComponent;
import org.apache.camel.util.ObjectHelper;

/**
 * Azure Queue Storage component using azure java sdk v12.x
 */
@Component("azure-storage-queue")
public class QueueComponent extends HealthCheckComponent {
    @Metadata(description = "The configuration that each endpoint of the component starts from, as a copy. The options of"
                            + " the endpoint replace its values.")
    private QueueConfiguration configuration = new QueueConfiguration();

    public QueueComponent() {
    }

    public QueueComponent(final CamelContext camelContext) {
        super(camelContext);
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {

        if (remaining == null || remaining.isBlank()) {
            throw new IllegalArgumentException("At least the account name must be specified.");
        }

        final QueueConfiguration configuration
                = this.configuration != null ? this.configuration.copy() : new QueueConfiguration();

        final String[] parts = remaining.split("/");

        // only account name is being set
        configuration.setAccountName(parts[0]);

        // also queue name is being set
        if (parts.length > 1) {
            configuration.setQueueName(parts[1]);
        }

        final QueueEndpoint endpoint = new QueueEndpoint(uri, this, configuration);
        setProperties(endpoint, parameters);

        if (ObjectHelper.isEmpty(configuration.getServiceClient())) {
            // ensure we use default credential type if not configured
            if (configuration.getCredentials() == null) {
                if (configuration.getCredentialType() == null) {
                    configuration.setCredentialType(CredentialType.SHARED_ACCOUNT_KEY);
                }
            } else {
                if (configuration.getCredentialType() == null) {
                    configuration.setCredentialType(CredentialType.SHARED_KEY_CREDENTIAL);
                }
            }
        }

        return endpoint;
    }

    public QueueConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * The configuration that each endpoint of the component starts from, as a copy. The options of the endpoint replace
     * its values.
     */
    public void setConfiguration(QueueConfiguration configuration) {
        this.configuration = configuration;
    }

    private void checkCredentials(final QueueConfiguration configuration) {
        final QueueServiceClient client = configuration.getServiceClient();

        //if no QueueServiceClient is provided fallback to credentials
        if (client == null) {
            Set<StorageSharedKeyCredential> storageSharedKeyCredentials
                    = getCamelContext().getRegistry().findByType(StorageSharedKeyCredential.class);
            if (storageSharedKeyCredentials.size() == 1) {
                configuration.setCredentials(storageSharedKeyCredentials.stream().findFirst().get());
            }
        }
    }
}
