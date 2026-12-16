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
package org.apache.camel.vault;

import org.apache.camel.spi.Metadata;
import org.jspecify.annotations.Nullable;

/**
 * Configuration for access to Azure Key Vault.
 *
 * @since 3.17
 */
public class AzureVaultConfiguration extends VaultConfiguration {

    @Metadata(required = true, description = "The name of the vault in Azure Key Vault: Camel reads the secrets from"
                                             + " https://{vaultName}.vault.azure.net.")
    private @Nullable String vaultName;

    @Metadata(security = "secret",
              description = "The client ID of the Microsoft Entra ID application that accesses Azure Key Vault, together"
                            + " with clientSecret and tenantId. Not used when azureIdentityEnabled is enabled.")
    private @Nullable String clientId;

    @Metadata(security = "secret",
              description = "The client secret of the Microsoft Entra ID application in clientId. Not used when"
                            + " azureIdentityEnabled is enabled.")
    private @Nullable String clientSecret;

    @Metadata(security = "secret",
              description = "The ID of the Microsoft Entra ID tenant of the application in clientId. Not used when"
                            + " azureIdentityEnabled is enabled.")
    private @Nullable String tenantId;

    @Metadata(description = "Whether to authenticate with DefaultAzureCredential of the Azure Identity library (such as"
                            + " environment variables, workload identity, managed identity or the Azure CLI login), instead of"
                            + " clientId, clientSecret and tenantId.")
    private boolean azureIdentityEnabled;

    @Metadata(description = "Whether to reload the CamelContext when a new version of a secret is created in Azure Key Vault"
                            + " (a Microsoft.KeyVault.SecretNewVersionCreated event). Camel receives the events from the Azure"
                            + " Event Hubs event hub in eventhubConnectionString.")
    private boolean refreshEnabled;

    @Metadata(defaultValue = "30000",
              description = "The period (millis) of the secret refresh task. The secret updates arrive as Azure Event Hubs"
                            + " events, which trigger the reload when they arrive, so the period does not delay a reload.")
    private long refreshPeriod = 30000;

    @Metadata(defaultValue = "10",
              description = "Maximum consecutive failed full CamelContext reload attempts for automatic secret refresh.")
    private int refreshMaxReloadAttempts = 10;

    @Metadata(description = "The secrets whose updates trigger the reload, separated by comma: a secret matches when its"
                            + " name contains the value, or matches it as a wildcard or regular expression pattern. The"
                            + " secrets that the azure: property placeholders have read are checked as well.")
    private @Nullable String secrets;

    @Metadata(security = "secret",
              description = "The connection string of the Azure Event Hubs event hub that receives the Azure Key Vault"
                            + " events of the vault (through Azure Event Grid), for the secret refresh. It must include the"
                            + " name of the event hub (EntityPath).")
    private @Nullable String eventhubConnectionString;

    @Metadata(security = "secret",
              description = "The access key of the Azure Storage account in blobAccountName, which the Azure Event Hubs"
                            + " event processor of the secret refresh uses as checkpoint store.")
    private @Nullable String blobAccessKey;

    @Metadata(description = "The name of the Azure Storage account that the Azure Event Hubs event processor of the secret"
                            + " refresh uses as checkpoint store.")
    private @Nullable String blobAccountName;

    @Metadata(description = "The name of the blob container, in the Azure Storage account in blobAccountName, that the Azure"
                            + " Event Hubs event processor of the secret refresh uses as checkpoint store.")
    private @Nullable String blobContainerName;

    public @Nullable String getVaultName() {
        return vaultName;
    }

    /**
     * The name of the vault in Azure Key Vault: Camel reads the secrets from https://{vaultName}.vault.azure.net.
     */
    public void setVaultName(@Nullable String vaultName) {
        this.vaultName = vaultName;
    }

    public @Nullable String getClientId() {
        return clientId;
    }

    /**
     * The client ID of the Microsoft Entra ID application that accesses Azure Key Vault, together with clientSecret and
     * tenantId. Not used when azureIdentityEnabled is enabled.
     */
    public void setClientId(@Nullable String clientId) {
        this.clientId = clientId;
    }

    public @Nullable String getClientSecret() {
        return clientSecret;
    }

    /**
     * The client secret of the Microsoft Entra ID application in clientId. Not used when azureIdentityEnabled is
     * enabled.
     */
    public void setClientSecret(@Nullable String clientSecret) {
        this.clientSecret = clientSecret;
    }

    public @Nullable String getTenantId() {
        return tenantId;
    }

    /**
     * The ID of the Microsoft Entra ID tenant of the application in clientId. Not used when azureIdentityEnabled is
     * enabled.
     */
    public void setTenantId(@Nullable String tenantId) {
        this.tenantId = tenantId;
    }

    public boolean isAzureIdentityEnabled() {
        return azureIdentityEnabled;
    }

    /**
     * Whether to authenticate with DefaultAzureCredential of the Azure Identity library (such as environment variables,
     * workload identity, managed identity or the Azure CLI login), instead of clientId, clientSecret and tenantId.
     */
    public void setAzureIdentityEnabled(boolean azureIdentityEnabled) {
        this.azureIdentityEnabled = azureIdentityEnabled;
    }

    public boolean isRefreshEnabled() {
        return refreshEnabled;
    }

    /**
     * Whether to reload the CamelContext when a new version of a secret is created in Azure Key Vault (a
     * Microsoft.KeyVault.SecretNewVersionCreated event). Camel receives the events from the Azure Event Hubs event hub
     * in eventhubConnectionString.
     */
    public void setRefreshEnabled(boolean refreshEnabled) {
        this.refreshEnabled = refreshEnabled;
    }

    public long getRefreshPeriod() {
        return refreshPeriod;
    }

    /**
     * The period (millis) of the secret refresh task. The secret updates arrive as Azure Event Hubs events, which
     * trigger the reload when they arrive, so the period does not delay a reload.
     */
    public void setRefreshPeriod(long refreshPeriod) {
        this.refreshPeriod = refreshPeriod;
    }

    /**
     * @since 4.25
     */
    public int getRefreshMaxReloadAttempts() {
        return refreshMaxReloadAttempts;
    }

    /**
     * Maximum consecutive failed full CamelContext reload attempts for automatic secret refresh.
     *
     * @since 4.25
     */
    public void setRefreshMaxReloadAttempts(int refreshMaxReloadAttempts) {
        if (refreshMaxReloadAttempts < 1) {
            throw new IllegalArgumentException("refreshMaxReloadAttempts must be greater than zero");
        }
        this.refreshMaxReloadAttempts = refreshMaxReloadAttempts;
    }

    public @Nullable String getSecrets() {
        return secrets;
    }

    /**
     * The secrets whose updates trigger the reload, separated by comma: a secret matches when its name contains the
     * value, or matches it as a wildcard or regular expression pattern. The secrets that the azure: property
     * placeholders have read are checked as well.
     */
    public void setSecrets(@Nullable String secrets) {
        this.secrets = secrets;
    }

    public @Nullable String getEventhubConnectionString() {
        return eventhubConnectionString;
    }

    /**
     * The connection string of the Azure Event Hubs event hub that receives the Azure Key Vault events of the vault
     * (through Azure Event Grid), for the secret refresh. It must include the name of the event hub (EntityPath).
     */
    public void setEventhubConnectionString(@Nullable String eventhubConnectionString) {
        this.eventhubConnectionString = eventhubConnectionString;
    }

    public @Nullable String getBlobAccessKey() {
        return blobAccessKey;
    }

    /**
     * The access key of the Azure Storage account in blobAccountName, which the Azure Event Hubs event processor of the
     * secret refresh uses as checkpoint store.
     */
    public void setBlobAccessKey(@Nullable String blobAccessKey) {
        this.blobAccessKey = blobAccessKey;
    }

    public @Nullable String getBlobAccountName() {
        return blobAccountName;
    }

    /**
     * The name of the Azure Storage account that the Azure Event Hubs event processor of the secret refresh uses as
     * checkpoint store.
     */
    public void setBlobAccountName(@Nullable String blobAccountName) {
        this.blobAccountName = blobAccountName;
    }

    public @Nullable String getBlobContainerName() {
        return blobContainerName;
    }

    /**
     * The name of the blob container, in the Azure Storage account in blobAccountName, that the Azure Event Hubs event
     * processor of the secret refresh uses as checkpoint store.
     */
    public void setBlobContainerName(@Nullable String blobContainerName) {
        this.blobContainerName = blobContainerName;
    }
}
