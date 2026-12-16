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
package org.apache.camel.main;

import org.apache.camel.spi.BootstrapCloseable;
import org.apache.camel.spi.Configurer;
import org.apache.camel.vault.AzureVaultConfiguration;

/**
 * Configuration for access to Azure Key Vault Secret.
 */
@Configurer(extended = true)
public class AzureVaultConfigurationProperties extends AzureVaultConfiguration implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    public AzureVaultConfigurationProperties(MainConfigurationProperties parent) {
        this.parent = parent;
    }

    public MainConfigurationProperties end() {
        return parent;
    }

    @Override
    public void close() {
        parent = null;
    }

    // getter and setters
    // --------------------------------------------------------------

    // these are inherited from the parent class

    // fluent builders
    // --------------------------------------------------------------

    /**
     * The name of the vault in Azure Key Vault: Camel reads the secrets from https://{vaultName}.vault.azure.net.
     */
    public AzureVaultConfigurationProperties withVaultName(String vaultName) {
        setVaultName(vaultName);
        return this;
    }

    /**
     * The client ID of the Microsoft Entra ID application that accesses Azure Key Vault, together with clientSecret and
     * tenantId. Not used when azureIdentityEnabled is enabled.
     */
    public AzureVaultConfigurationProperties withClientId(String clientId) {
        setClientId(clientId);
        return this;
    }

    /**
     * The client secret of the Microsoft Entra ID application in clientId. Not used when azureIdentityEnabled is
     * enabled.
     */
    public AzureVaultConfigurationProperties withClientSecret(String clientSecret) {
        setClientSecret(clientSecret);
        return this;
    }

    /**
     * The ID of the Microsoft Entra ID tenant of the application in clientId. Not used when azureIdentityEnabled is
     * enabled.
     */
    public AzureVaultConfigurationProperties withTenantId(String tenantId) {
        setTenantId(tenantId);
        return this;
    }

    /**
     * Whether to authenticate with DefaultAzureCredential of the Azure Identity library (such as environment variables,
     * workload identity, managed identity or the Azure CLI login), instead of clientId, clientSecret and tenantId.
     */
    public AzureVaultConfigurationProperties withAzureIdentityEnabled(boolean azureIdentityEnabled) {
        setAzureIdentityEnabled(azureIdentityEnabled);
        return this;
    }

    /**
     * Whether to reload the CamelContext when a new version of a secret is created in Azure Key Vault (a
     * Microsoft.KeyVault.SecretNewVersionCreated event). Camel receives the events from the Azure Event Hubs event hub
     * in eventhubConnectionString.
     */
    public AzureVaultConfigurationProperties withRefreshEnabled(boolean refreshEnabled) {
        setRefreshEnabled(refreshEnabled);
        return this;
    }

    /**
     * The period (millis) of the secret refresh task. The secret updates arrive as Azure Event Hubs events, which
     * trigger the reload when they arrive, so the period does not delay a reload.
     */
    public AzureVaultConfigurationProperties withRefreshPeriod(long refreshPeriod) {
        setRefreshPeriod(refreshPeriod);
        return this;
    }

    /**
     * Maximum consecutive failed full CamelContext reload attempts for automatic secret refresh.
     */
    public AzureVaultConfigurationProperties withRefreshMaxReloadAttempts(int refreshMaxReloadAttempts) {
        setRefreshMaxReloadAttempts(refreshMaxReloadAttempts);
        return this;
    }

    /**
     * The secrets whose updates trigger the reload, separated by comma: a secret matches when its name contains the
     * value, or matches it as a wildcard or regular expression pattern. The secrets that the azure: property
     * placeholders have read are checked as well.
     */
    public AzureVaultConfigurationProperties withSecrets(String secrets) {
        setSecrets(secrets);
        return this;
    }

    /**
     * The connection string of the Azure Event Hubs event hub that receives the Azure Key Vault events of the vault
     * (through Azure Event Grid), for the secret refresh. It must include the name of the event hub (EntityPath).
     */
    public AzureVaultConfigurationProperties withEventhubConnectionString(String connectionString) {
        setEventhubConnectionString(connectionString);
        return this;
    }

    /**
     * The access key of the Azure Storage account in blobAccountName, which the Azure Event Hubs event processor of the
     * secret refresh uses as checkpoint store.
     */
    public AzureVaultConfigurationProperties withBlobAccessKey(String accessKey) {
        setBlobAccessKey(accessKey);
        return this;
    }

    /**
     * The name of the Azure Storage account that the Azure Event Hubs event processor of the secret refresh uses as
     * checkpoint store.
     */
    public AzureVaultConfigurationProperties withBlobAccountName(String accountName) {
        setBlobAccountName(accountName);
        return this;
    }

    /**
     * The name of the blob container, in the Azure Storage account in blobAccountName, that the Azure Event Hubs event
     * processor of the secret refresh uses as checkpoint store.
     */
    public AzureVaultConfigurationProperties withBlobContainerName(String containerName) {
        setBlobContainerName(containerName);
        return this;
    }
}
