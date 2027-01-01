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
package org.apache.camel.component.azure.storage.blob;

import java.util.Map;

import com.azure.storage.blob.BlobServiceClient;
import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.component.azure.common.CredentialType;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.HealthCheckComponent;
import org.apache.camel.util.ObjectHelper;

import static org.apache.camel.component.azure.common.CredentialType.*;

/**
 * Azure Blob Storage component using azure java sdk v12.x
 */
@Component("azure-storage-blob")
public class BlobComponent extends HealthCheckComponent {
    @Metadata(description = "The configuration that each endpoint of this component starts from, before the options of"
                            + " the endpoint are applied.")
    private BlobConfiguration configuration = new BlobConfiguration();

    public BlobComponent() {
    }

    public BlobComponent(final CamelContext camelContext) {
        super(camelContext);
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {

        if (remaining == null || remaining.isBlank()) {
            throw new IllegalArgumentException("At least the account name must be specified.");
        }

        final BlobConfiguration config = this.configuration != null ? this.configuration.copy() : new BlobConfiguration();

        // accountName/containerName, a trailing slash is ignored but extra path segments are not supported
        final String[] parts = remaining.split("/", 3);
        if (parts.length > 2 && !stripSlashes(parts[2]).isEmpty()) {
            throw new IllegalArgumentException(
                    "The URI path must be accountName/containerName; extra path segments [" + stripSlashes(parts[2])
                                               + "] are not supported, set the blob name with the blobName option");
        }

        // only account name is being set
        config.setAccountName(parts[0]);

        // also container name is being set
        if (parts.length > 1 && !parts[1].isEmpty()) {
            config.setContainerName(parts[1]);
        }

        final BlobEndpoint endpoint = new BlobEndpoint(uri, this, config);
        setProperties(endpoint, parameters);

        initCredentialConfig(config);
        validateConfigurations(config);

        return endpoint;
    }

    private static String stripSlashes(String segments) {
        int end = segments.length();
        while (end > 0 && segments.charAt(end - 1) == '/') {
            end--;
        }
        return segments.substring(0, end);
    }

    public BlobConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * The configuration that each endpoint of this component starts from, before the options of the endpoint are
     * applied.
     */
    public void setConfiguration(BlobConfiguration configuration) {
        this.configuration = configuration;
    }

    private void initCredentialConfig(final BlobConfiguration configuration) {
        final BlobServiceClient client = configuration.getServiceClient();

        if (client == null && configuration.getCredentialType() == null) {
            // Prefer a complete client-secret identity configuration, then infer from the other credential options.
            if (ObjectHelper.isNotEmpty(configuration.getAzureClientId())
                    && ObjectHelper.isNotEmpty(configuration.getAzureClientSecret())
                    && ObjectHelper.isNotEmpty(configuration.getAzureTenantId())) {
                configuration.setCredentialType(AZURE_IDENTITY);
            } else if (configuration.getCredentials() != null) {
                configuration.setCredentialType(CredentialType.SHARED_KEY_CREDENTIAL);
            } else if (ObjectHelper.isNotEmpty(configuration.getAccessKey())) {
                configuration.setCredentialType(SHARED_ACCOUNT_KEY);
            } else if (ObjectHelper.isNotEmpty(configuration.getSasToken())) {
                configuration.setCredentialType(AZURE_SAS);
            } else {
                configuration.setCredentialType(AZURE_IDENTITY);
            }
        }
    }

    private void validateConfigurations(final BlobConfiguration configuration) {
        if (configuration.getServiceClient() == null) {
            if (SHARED_KEY_CREDENTIAL.equals(configuration.getCredentialType()) && configuration.getCredentials() == null) {
                throw new IllegalArgumentException("When using shared key credential, credentials must be provided.");
            } else if (SHARED_ACCOUNT_KEY.equals(configuration.getCredentialType()) && configuration.getAccessKey() == null) {
                throw new IllegalArgumentException("When using shared account key, access key must be provided.");
            } else if (AZURE_SAS.equals(configuration.getCredentialType()) && configuration.getSasToken() == null) {
                throw new IllegalArgumentException("When using Azure SAS, SAS Token must be provided.");
            } else if (AZURE_IDENTITY.equals(configuration.getCredentialType())) {
                validateAzureIdentityCredentials(configuration);
            }
        }
    }

    private void validateAzureIdentityCredentials(final BlobConfiguration configuration) {
        boolean hasClientId = configuration.getAzureClientId() != null && !configuration.getAzureClientId().trim().isEmpty();
        boolean hasClientSecret
                = configuration.getAzureClientSecret() != null && !configuration.getAzureClientSecret().trim().isEmpty();
        boolean hasTenantId = configuration.getAzureTenantId() != null && !configuration.getAzureTenantId().trim().isEmpty();

        // If any client credentials are provided, all three must be provided
        if ((hasClientId || hasClientSecret || hasTenantId) &&
                !(hasClientId && hasClientSecret && hasTenantId)) {
            throw new IllegalArgumentException(
                    "When using AZURE_IDENTITY with client credentials, all three parameters are required: " +
                                               "azureClientId, azureClientSecret, and azureTenantId. " +
                                               "Alternatively, omit all three to use environment variables or other credential sources.");
        }
    }
}
