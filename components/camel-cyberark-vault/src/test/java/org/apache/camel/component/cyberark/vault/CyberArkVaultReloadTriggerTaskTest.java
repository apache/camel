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

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultContextReloadStrategy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CyberArkVaultReloadTriggerTaskTest {

    @Test
    void failedReloadKeepsFingerprintPendingUntilSuccess() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            AtomicBoolean reloadSucceeds = new AtomicBoolean(false);
            context.addService(new DefaultContextReloadStrategy() {
                @Override
                public boolean tryReload(Object source) {
                    return reloadSucceeds.get();
                }
            });
            context.start();

            Map<String, String> acknowledged = new HashMap<>();
            CyberArkVaultPropertiesFunction function = new CyberArkVaultPropertiesFunction() {
                @Override
                public Set<String> getSecrets() {
                    return Set.of("database-password");
                }

                @Override
                Map<String, String> getLoadedSecretFingerprints() {
                    return Map.of("database-password", "old-fingerprint");
                }

                @Override
                String getCurrentSecretFingerprint(String secretId) {
                    return "new-fingerprint";
                }

                @Override
                void setSecretFingerprint(String secretId, String fingerprint) {
                    acknowledged.put(secretId, fingerprint);
                }
            };

            CyberArkVaultReloadTriggerTask task = new CyberArkVaultReloadTriggerTask();
            task.setCamelContext(context);
            setField(task, "propertiesFunction", function);

            // Simulate the route resolving its placeholder after the periodic task has started.
            task.run();
            assertEquals(1, task.getFailedReloads());
            assertEquals(Map.of(), acknowledged, "a failed reload must not acknowledge the new fingerprint");

            reloadSucceeds.set(true);
            task.run();
            assertEquals(0, task.getFailedReloads());
            assertEquals(Map.of("database-password", "new-fingerprint"), acknowledged);
        }
    }

    @Test
    void failedReloadAttemptsAreBoundedAndLaterFingerprintIsProcessed() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.getVaultConfiguration().cyberark().setRefreshMaxReloadAttempts(2);
            AtomicBoolean reloadSucceeds = new AtomicBoolean(false);
            AtomicInteger reloadAttempts = new AtomicInteger();
            context.addService(new DefaultContextReloadStrategy() {
                @Override
                public boolean tryReload(Object source) {
                    reloadAttempts.incrementAndGet();
                    return reloadSucceeds.get();
                }
            });
            context.start();

            Map<String, String> acknowledged = new HashMap<>();
            AtomicReference<String> currentFingerprint = new AtomicReference<>("new-fingerprint");
            CyberArkVaultPropertiesFunction function = new CyberArkVaultPropertiesFunction() {
                @Override
                public Set<String> getSecrets() {
                    return Set.of("database-password");
                }

                @Override
                Map<String, String> getLoadedSecretFingerprints() {
                    return Map.of("database-password", "old-fingerprint");
                }

                @Override
                String getCurrentSecretFingerprint(String secretId) {
                    return currentFingerprint.get();
                }

                @Override
                void setSecretFingerprint(String secretId, String fingerprint) {
                    acknowledged.put(secretId, fingerprint);
                }
            };
            CyberArkVaultReloadTriggerTask task = new CyberArkVaultReloadTriggerTask();
            task.setCamelContext(context);
            setField(task, "propertiesFunction", function);

            // Two permitted reload attempts fail. The failed fingerprint is then terminally recorded,
            // preventing an endless retry of this same value.
            task.run();
            task.run();
            task.run();
            assertEquals(2, reloadAttempts.get(), "no full-context reload should occur after the configured limit");
            assertEquals(0, task.getFailedReloads(), "the retry counter resets after terminalizing the fingerprint");
            assertEquals(Map.of("database-password", "new-fingerprint"), acknowledged,
                    "the exhausted fingerprint is terminally recorded");

            // A distinct later fingerprint starts a fresh retry cycle and can be acknowledged after success.
            currentFingerprint.set("later-fingerprint");
            reloadSucceeds.set(true);
            task.run();
            assertEquals(3, reloadAttempts.get(), "a later fingerprint must be processed");
            assertEquals(0, task.getFailedReloads());
            assertEquals(Map.of("database-password", "later-fingerprint"), acknowledged);
        }
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

}
