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
package org.apache.camel.component.cyberark.vault;

import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.spi.ContextReloadStrategy;
import org.apache.camel.spi.PropertiesComponent;
import org.apache.camel.spi.PropertiesFunction;
import org.apache.camel.spi.annotations.PeriodicTask;
import org.apache.camel.support.PatternHelper;
import org.apache.camel.support.SecretRotationRetryPolicy;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.vault.CyberArkVaultConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Polls the latest values of CyberArk Conjur secrets used by unversioned cyberark: placeholders. Only SHA-256
 * fingerprints are retained; secret values are never stored by this task.
 *
 * @since 4.25
 */
@PeriodicTask("cyberark-secret-refresh")
public class CyberArkVaultReloadTriggerTask extends ServiceSupport implements CamelContextAware, Runnable {

    private static final Logger LOG = LoggerFactory.getLogger(CyberArkVaultReloadTriggerTask.class);

    private CamelContext camelContext;
    private String secrets;
    private CyberArkVaultPropertiesFunction propertiesFunction;
    private final Map<String, String> fingerprints = new ConcurrentHashMap<>();
    private final Map<String, Instant> updates = new ConcurrentHashMap<>();
    private volatile Instant lastCheckTime;
    private volatile Instant lastReloadTime;
    private volatile int failedReloads;

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        CyberArkVaultConfiguration configuration = camelContext.getVaultConfiguration().cyberark();
        secrets = configuration.getSecrets();

        PropertiesComponent properties = camelContext.getPropertiesComponent();
        PropertiesFunction function = properties.getPropertiesFunction("cyberark");
        if (function instanceof CyberArkVaultPropertiesFunction cyberArkFunction) {
            propertiesFunction = cyberArkFunction;
        }
        if (propertiesFunction == null) {
            throw new IllegalArgumentException(
                    "CyberArk secret refresh requires the cyberark: properties function to be active");
        }
        // These fingerprints were recorded when the routes initially resolved their secrets. A new update is
        // acknowledged only after tryReload succeeds, so a failed reload is retried on the next poll.
        fingerprints.putAll(propertiesFunction.getLoadedSecretFingerprints());
        updates.clear();
        failedReloads = 0;
    }

    @Override
    protected void doStop() throws Exception {
        fingerprints.clear();
        updates.clear();
        propertiesFunction = null;
        super.doStop();
    }

    @Override
    public synchronized void run() {
        CyberArkVaultPropertiesFunction function = propertiesFunction;
        if (function == null) {
            return;
        }
        lastCheckTime = Instant.now();

        Set<String> names = new HashSet<>(function.getSecrets());
        if (names.isEmpty()) {
            return;
        }
        Map<String, String> changed = new HashMap<>();
        boolean lookupFailed = false;
        for (String name : names) {
            if (!matchSecret(name)) {
                continue;
            }
            try {
                String current = function.getCurrentSecretFingerprint(name);
                String previous = fingerprints.get(name);
                if (previous == null) {
                    // Pick up values resolved by routes after this periodic task started; compare against what the
                    // route actually loaded, not merely the current vault value.
                    previous = function.getLoadedSecretFingerprints().get(name);
                    if (previous == null) {
                        fingerprints.put(name, current);
                        function.setSecretFingerprint(name, current);
                        continue;
                    }
                    fingerprints.put(name, previous);
                }
                if (!previous.equals(current)) {
                    changed.put(name, current);
                    updates.put(name, Instant.now());
                }
            } catch (Exception e) {
                // A failed read is not interpreted as a deletion or a new value; keep the previous fingerprint.
                lookupFailed = true;
                LOG.warn("Unable to check CyberArk Conjur secret {} for updates; it will be checked again: {}",
                        name, e.getMessage());
                LOG.debug("CyberArk Conjur secret fingerprint lookup failed", e);
            }
        }

        if (changed.isEmpty()) {
            // A successful read that finds no outstanding fingerprint change resolves the previous pending update.
            // A failed read does not reset the retry budget because it has not established that the update is gone.
            if (!lookupFailed) {
                failedReloads = 0;
            }
            return;
        }
        ContextReloadStrategy reload = camelContext.hasService(ContextReloadStrategy.class);
        if (reload == null) {
            LOG.warn("CyberArk secret updates were detected but no ContextReloadStrategy is available; "
                     + "keeping them pending");
            return;
        }
        lastReloadTime = Instant.now();
        boolean succeeded;
        try {
            succeeded = reload.tryReload(this);
        } catch (RuntimeException e) {
            LOG.warn("Error reloading CamelContext after a CyberArk secret update: {}", e.getMessage(), e);
            succeeded = false;
        }
        if (!succeeded) {
            failedReloads = SecretRotationRetryPolicy.increment(failedReloads);
            if (SecretRotationRetryPolicy.isExhausted(failedReloads,
                    camelContext.getVaultConfiguration().cyberark().getRefreshMaxReloadAttempts())) {
                LOG.error("The CyberArk secret refresh retry limit of {} failed reload attempts was reached. "
                          + "Treating this fingerprint change as terminal; later changes will still be processed.",
                        camelContext.getVaultConfiguration().cyberark().getRefreshMaxReloadAttempts());
                fingerprints.putAll(changed);
                changed.forEach(function::setSecretFingerprint);
                failedReloads = 0;
            } else {
                if (failedReloads == 1 || (failedReloads & (failedReloads - 1)) == 0) {
                    LOG.warn("Reloading CamelContext after a CyberArk secret update failed (consecutive attempt {}). "
                             + "The update remains pending and will be retried on the next refresh cycle.",
                            failedReloads);
                }
                return;
            }
            return;
        }

        fingerprints.putAll(changed);
        changed.forEach(function::setSecretFingerprint);
        failedReloads = 0;
    }

    protected boolean matchSecret(String name) {
        if (ObjectHelper.isEmpty(secrets)) {
            return true;
        }
        for (String entry : secrets.split(",")) {
            String filter = entry.trim();
            if (!filter.isEmpty() && (name.contains(filter) || PatternHelper.matchPattern(name, filter))) {
                return true;
            }
        }
        return false;
    }

    public Map<String, Instant> getUpdates() {
        return Collections.unmodifiableMap(updates);
    }

    public Instant getLastCheckTime() {
        return lastCheckTime;
    }

    public Instant getLastReloadTime() {
        return lastReloadTime;
    }

    /** Number of consecutive failed reloads for the currently pending update. */
    public int getFailedReloads() {
        return failedReloads;
    }

    @Override
    public String toString() {
        return "CyberArk Conjur Secrets Refresh Task";
    }
}
