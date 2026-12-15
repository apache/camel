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
package org.apache.camel.component.hashicorp.vault.vault;

import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.hashicorp.vault.HashicorpVaultClient;
import org.apache.camel.component.hashicorp.vault.HashicorpVaultClientSettings;
import org.apache.camel.component.hashicorp.vault.HashicorpVaultPropertiesFunction;
import org.apache.camel.spi.ContextReloadStrategy;
import org.apache.camel.spi.PropertiesComponent;
import org.apache.camel.spi.PropertiesFunction;
import org.apache.camel.spi.annotations.PeriodicTask;
import org.apache.camel.support.PatternHelper;
import org.apache.camel.support.SecretRotationRetryPolicy;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.vault.HashicorpVaultConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.vault.core.VaultTemplate;
import org.springframework.vault.support.VaultResponse;

/**
 * Period task which checks if Hashicorp Vault secrets has been updated and can trigger Camel to be reloaded.
 */
@PeriodicTask("hashicorp-secret-refresh")
public class HashicorpVaultReloadTriggerTask extends ServiceSupport implements CamelContextAware, Runnable {

    private static final Logger LOG = LoggerFactory.getLogger(HashicorpVaultReloadTriggerTask.class);
    // A failed update remains pending, but automatic full-context reload attempts are bounded.
    private CamelContext camelContext;
    private boolean reloadEnabled = true;
    private String secrets;
    private volatile VaultTemplate client;
    private HashicorpVaultClient vaultClient;
    private HashicorpVaultPropertiesFunction propertiesFunction;
    private volatile Instant lastCheckTime;
    private volatile Instant lastReloadTime;
    private final Map<String, Instant> updates = new HashMap<>();
    private final Map<String, Integer> versionsMap = new HashMap<>();
    private boolean cloud;
    private String namespace;
    // the reloads in a row that failed for the updates not marked as seen yet
    private volatile int failedReloads;

    public HashicorpVaultReloadTriggerTask() {
    }

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    public boolean isReloadEnabled() {
        return reloadEnabled;
    }

    /**
     * Whether Camel should be reloaded on Hashicorp Vault secret updated
     */
    public void setReloadEnabled(boolean reloadEnabled) {
        this.reloadEnabled = reloadEnabled;
    }

    /**
     * A map of the updated secrets with the latest updated time.
     */
    public Map<String, Instant> getUpdates() {
        return Collections.unmodifiableMap(updates);
    }

    /**
     * Last time this task checked Hashicorp Vault for updated secrets.
     */
    public Instant getLastCheckTime() {
        return lastCheckTime;
    }

    /**
     * Last time Hashicorp Vault secrets update triggered reload.
     */
    public Instant getLastReloadTime() {
        return lastReloadTime;
    }

    /** Number of consecutive reload failures for the pending update. */
    public int getFailedReloads() {
        return failedReloads;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        failedReloads = 0;

        // auto-detect secrets in-use
        PropertiesComponent pc = camelContext.getPropertiesComponent();
        if (pc.hasPropertiesFunction("hashicorp")) {
            PropertiesFunction pf = pc.getPropertiesFunction("hashicorp");
            if (pf instanceof HashicorpVaultPropertiesFunction vaultPropertiesFunction) {
                propertiesFunction = vaultPropertiesFunction;
                LOG.debug("Auto-detecting secrets from properties-function: {}", pf.getName());
            }
        }
        // specific secrets
        HashicorpVaultConfiguration hashicorpVaultConfiguration = getCamelContext().getVaultConfiguration().hashicorp();
        secrets = hashicorpVaultConfiguration.getSecrets();
        if (ObjectHelper.isEmpty(secrets) && propertiesFunction == null) {
            throw new IllegalArgumentException("Secrets must be configured on Hashicorp vault configuration");
        }

        HashicorpVaultClientSettings settings
                = HashicorpVaultClientSettings.fromEnvironmentOrConfiguration(hashicorpVaultConfiguration);
        cloud = settings.isCloud();
        namespace = settings.getNamespace();
        try {
            vaultClient = HashicorpVaultClient.create(camelContext, this, settings);
        } catch (IllegalArgumentException e) {
            throw new RuntimeCamelException(
                    "Cannot use the Hashicorp Vault Secrets Refresh Task: " + e.getMessage(), e);
        }
        client = vaultClient.getVaultTemplate();
    }

    @Override
    protected synchronized void doStop() throws Exception {
        if (vaultClient != null) {
            // stop renewing the token, and revoke the token of the login
            vaultClient.close();
            vaultClient = null;
        }
        client = null;
        super.doStop();
    }

    @Override
    protected synchronized void doShutdown() throws Exception {
        super.doShutdown();

        client = null;
        // Keep the observed version watermark when a reload failed. The next task start compares against this
        // last-successful version and can detect the still-pending rotation again.
        if (failedReloads == 0) {
            updates.clear();
            versionsMap.clear();
        }
        failedReloads = 0;
    }

    // Intentionally serialized with doStop()/doShutdown(): a check uses the Vault client and may synchronously
    // reload the CamelContext. Lifecycle shutdown waits for the in-flight check/reload before closing the client.
    @Override
    public synchronized void run() {
        VaultTemplate vault = client;
        if (vault == null) {
            // stopped
            return;
        }
        lastCheckTime = Instant.now();
        boolean triggerReloading = false;
        // the new versions this check found, stored in versionsMap when they are marked as seen. When the check
        // triggers a reload, that is only once the reload succeeded, so that after a failed reload the next run sees
        // the new versions again and reloads again
        Map<String, Integer> newVersions = new HashMap<>();

        try {
            // Get set of secrets to check
            Set<String> secretsToCheck = new HashSet<>();
            if (secrets != null) {
                for (String entry : secrets.split(",")) {
                    if (!entry.isBlank()) {
                        secretsToCheck.add(entry.trim());
                    }
                }
            }
            if (propertiesFunction != null) {
                secretsToCheck.addAll(propertiesFunction.getSecrets());
            }

            // Check each secret for updates
            for (String secretName : secretsToCheck) {
                if (matchSecret(secretName)) {
                    try {
                        // Query metadata endpoint to get current version
                        String metadataPath = buildMetadataPath(secretName);
                        VaultResponse response = vault.read(metadataPath);

                        if (response != null && response.getData() != null) {
                            Object currentVersionObj = response.getData().get("current_version");
                            if (currentVersionObj != null) {
                                Integer currentVersion = Integer.valueOf(currentVersionObj.toString());
                                Integer lastKnownVersion = versionsMap.get(secretName);

                                if (lastKnownVersion == null && propertiesFunction != null) {
                                    // First time seeing this secret: start from the version the properties
                                    // function resolved, as the secret may have been updated since then
                                    lastKnownVersion = propertiesFunction.getSecretVersion(secretName);
                                    if (lastKnownVersion != null) {
                                        versionsMap.put(secretName, lastKnownVersion);
                                    }
                                }
                                if (lastKnownVersion == null) {
                                    // First time seeing this secret, just record the version
                                    versionsMap.put(secretName, currentVersion);
                                    LOG.debug("Tracking secret {} at version {}", secretName, currentVersion);
                                } else if (!currentVersion.equals(lastKnownVersion)) {
                                    // Version changed, trigger reload
                                    newVersions.put(secretName, currentVersion);
                                    updates.put(secretName, Instant.now());
                                    if (isReloadEnabled()) {
                                        LOG.info(
                                                "Update for Hashicorp Vault secret: {} detected (version {} -> {}), triggering CamelContext reload",
                                                secretName, lastKnownVersion, currentVersion);
                                        triggerReloading = true;
                                    }
                                }
                            }
                        }
                    } catch (Exception e) {
                        LOG.warn("Error checking secret {} for updates: {}. Will retry on next run.",
                                secretName, e.getMessage());
                        LOG.debug("Exception details:", e);
                    }
                }
            }
        } catch (Exception e) {
            LOG.warn(
                    "Error during Hashicorp Vault Secrets Refresh Task due to {}. This exception is ignored. Will try again on next run.",
                    e.getMessage(), e);
        }

        if (triggerReloading) {
            ContextReloadStrategy reload = camelContext.hasService(ContextReloadStrategy.class);
            if (reload == null) {
                LOG.warn("No ContextReloadStrategy is available for HashiCorp Vault secret refresh; "
                         + "leaving the new version pending");
                return;
            }
            if (reload != null) {
                // Do not issue another expensive full-context reload after the retry budget is exhausted. The
                // versions map is deliberately not advanced, so the new Vault version remains pending.
                if (SecretRotationRetryPolicy.isExhausted(failedReloads)) {
                    return;
                }
                lastReloadTime = Instant.now();
                if (!reload(reload)) {
                    failedReloads = SecretRotationRetryPolicy.increment(failedReloads);
                    if (SecretRotationRetryPolicy.isExhausted(failedReloads)) {
                        LOG.error("The HashiCorp Vault secret refresh retry limit of {} failed reload attempts was reached. "
                                  + "The new version remains pending; restart CamelContext after correcting the cause.",
                                SecretRotationRetryPolicy.getMaxReloadAttempts());
                    } else if (failedReloads == 1 || (failedReloads & (failedReloads - 1)) == 0) {
                        LOG.warn("Reloading CamelContext after an update of Hashicorp Vault secrets failed "
                                 + "(consecutive attempt {}). The detected update remains pending and will be retried "
                                 + "on the next refresh cycle.",
                                failedReloads);
                    }
                    return;
                }
                failedReloads = 0;
            } else {
                LOG.warn("A Hashicorp Vault secret update was detected but no ContextReloadStrategy is available; "
                         + "keeping it pending");
                return;
            }
        }
        versionsMap.putAll(newVersions);
    }

    /**
     * Reloads the CamelContext, and tells whether the reload succeeded: the reload strategy logs and counts a failed
     * reload, it does not throw it.
     */
    private boolean reload(ContextReloadStrategy reload) {
        try {
            return reload.tryReload(this);
        } catch (Exception e) {
            LOG.warn("Error reloading CamelContext due to {}", e.getMessage(), e);
            return false;
        }
    }

    protected boolean matchSecret(String name) {
        Set<String> set = new HashSet<>();
        if (secrets != null) {
            for (String entry : secrets.split(",")) {
                if (!entry.isBlank()) {
                    set.add(entry.trim());
                }
            }
        }
        if (propertiesFunction != null) {
            set.addAll(propertiesFunction.getSecrets());
        }

        for (String part : set) {
            boolean result = name.contains(part) || PatternHelper.matchPattern(name, part);
            LOG.trace("Matching secret id: {}={} -> {}", name, part, result);
            if (result) {
                return true;
            }
        }

        return false;
    }

    private String buildMetadataPath(String secretName) {
        // Extract engine and secret name from the secret identifier
        // Format can be "engine:secretname" or just "secretname" (defaults to "secret" engine)
        // Use ':' as separator since secret names can contain '/'
        String engine = "secret"; // default engine
        String actualSecretName = secretName;

        // Check if secretName contains ':' which separates engine from secret path
        if (secretName.contains(":")) {
            int colonIndex = secretName.indexOf(':');
            engine = secretName.substring(0, colonIndex);
            actualSecretName = secretName.substring(colonIndex + 1);
        }

        String metadataPath;
        if (!cloud) {
            metadataPath = engine + "/" + "metadata" + "/" + actualSecretName;
        } else {
            if (ObjectHelper.isNotEmpty(namespace)) {
                metadataPath = namespace + "/" + engine + "/" + "metadata" + "/" + actualSecretName;
            } else {
                metadataPath = engine + "/" + "metadata" + "/" + actualSecretName;
            }
        }
        return metadataPath;
    }

    @Override
    public String toString() {
        return "Hashicorp Vault Secrets Refresh Task";
    }
}
