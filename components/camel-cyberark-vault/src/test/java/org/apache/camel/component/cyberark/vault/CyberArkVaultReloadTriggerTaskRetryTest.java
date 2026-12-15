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

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.SecretRotationAware;
import org.apache.camel.spi.SecretRotationException;
import org.apache.camel.support.DefaultContextReloadStrategy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Exercises CyberArk secret refresh with a stubbed properties function.
 *
 * <p>
 * No Conjur endpoint is needed: the test drives the same fingerprint comparison and reload path with deterministic
 * in-memory fingerprints.
 */
class CyberArkVaultReloadTriggerTaskRetryTest {

    private static final String SECRET = "database-password";

    @Test
    void failedReloadKeepsTheFingerprintPendingUntilTheNextPollSucceeds() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            DefaultContextReloadStrategy reload = new DefaultContextReloadStrategy();
            context.addService(reload);

            StubCyberArkVaultPropertiesFunction propertiesFunction = new StubCyberArkVaultPropertiesFunction();
            propertiesFunction.track(SECRET, "fingerprint-v1", "fingerprint-v2");
            propertiesFunction.setCamelContext(context);
            context.getPropertiesComponent().addPropertiesFunction(propertiesFunction);

            AtomicBoolean failRotation = new AtomicBoolean(true);
            context.getRegistry().bind("cyberArkRotationProbe", (SecretRotationAware) source -> {
                if (failRotation.get()) {
                    throw new SecretRotationException("simulated resource refresh failure");
                }
            });

            context.start();

            CyberArkVaultReloadTriggerTask task = new CyberArkVaultReloadTriggerTask();
            task.setCamelContext(context);
            task.start();
            try {
                task.run();

                assertEquals("fingerprint-v1",
                        propertiesFunction.getLoadedSecretFingerprints().get(SECRET),
                        "a failed reload must not advance the fingerprint of the loaded secret");
                assertEquals(1, reload.getFailedCounter());

                failRotation.set(false);
                task.run();

                assertEquals("fingerprint-v2",
                        propertiesFunction.getLoadedSecretFingerprints().get(SECRET),
                        "the fingerprint advances only after the context reload succeeds");
                assertEquals(1, reload.getReloadCounter());

                task.run();
                assertEquals(1, reload.getReloadCounter(), "an unchanged secret must not trigger another reload");
            } finally {
                task.stop();
            }
        }
    }

    /**
     * Overrides only the external Conjur read. The production fingerprint storage and tracked-secret API remain in use,
     * so the test covers the same state transitions without a network dependency.
     */
    private static final class StubCyberArkVaultPropertiesFunction extends CyberArkVaultPropertiesFunction {

        private final Set<String> trackedSecrets = ConcurrentHashMap.newKeySet();
        private final Map<String, String> currentFingerprints = new ConcurrentHashMap<>();

        @Override
        protected void doStart() {
            // The stub has no external client to initialize.
        }

        @Override
        public Set<String> getSecrets() {
            return Set.copyOf(trackedSecrets);
        }

        @Override
        String getCurrentSecretFingerprint(String secretId) {
            String fingerprint = currentFingerprints.get(secretId);
            if (fingerprint == null) {
                throw new IllegalStateException("No test fingerprint configured for a tracked secret");
            }
            return fingerprint;
        }

        private void track(String secretId, String loadedFingerprint, String currentFingerprint) {
            trackedSecrets.add(secretId);
            setSecretFingerprint(secretId, loadedFingerprint);
            currentFingerprints.put(secretId, currentFingerprint);
        }
    }
}
