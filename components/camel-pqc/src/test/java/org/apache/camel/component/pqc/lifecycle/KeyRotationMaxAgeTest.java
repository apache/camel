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
package org.apache.camel.component.pqc.lifecycle;

import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Security;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import com.azure.security.keyvault.secrets.SecretClient;
import org.bouncycastle.jcajce.spec.MLDSAParameterSpec;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.vault.core.VaultKeyValueOperations;
import org.springframework.vault.core.VaultTemplate;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * needsRotation compares the exact age of a key with maxAge (CAMEL-27960). It used to compare whole days, so a maxAge
 * below one day only rotated keys after the first full day, and 90 days only rotated a key once it was 91 full days
 * old.
 */
class KeyRotationMaxAgeTest {

    @TempDir
    static Path tempDir;

    private static KeyPair keyPair;

    @BeforeAll
    static void startup() throws Exception {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
        KeyPairGenerator generator = KeyPairGenerator.getInstance("ML-DSA", BouncyCastleProvider.PROVIDER_NAME);
        generator.initialize(MLDSAParameterSpec.ml_dsa_44);
        keyPair = generator.generateKeyPair();
    }

    /**
     * All five managers share the same needsRotation age check. The cloud managers run against mocked clients: they
     * cache the metadata that storeKey writes, so needsRotation never reads it back from the mock.
     */
    static List<KeyLifecycleManager> managers() throws Exception {
        VaultTemplate vaultTemplate = mock(VaultTemplate.class);
        when(vaultTemplate.opsForKeyValue(anyString(), any())).thenReturn(mock(VaultKeyValueOperations.class));
        return List.of(
                new InMemoryKeyLifecycleManager(),
                new FileBasedKeyLifecycleManager(tempDir.toString()),
                new AwsSecretsManagerKeyLifecycleManager(mock(SecretsManagerClient.class), "pqc-keys"),
                new AzureKeyVaultKeyLifecycleManager(mock(SecretClient.class), "pqc-keys"),
                new HashicorpVaultKeyLifecycleManager(vaultTemplate, "secret", "pqc-keys"));
    }

    @ParameterizedTest
    @MethodSource("managers")
    void maxAgeBelowOneDayRotatesOnceExceeded(KeyLifecycleManager manager) throws Exception {
        storeKeyAged(manager, "two-hours", Duration.ofHours(2));
        storeKeyAged(manager, "half-hour", Duration.ofMinutes(30));

        assertTrue(manager.needsRotation("two-hours", Duration.ofHours(1), 0),
                "a 2h old key exceeds a 1h max age");
        assertFalse(manager.needsRotation("half-hour", Duration.ofHours(1), 0),
                "a 30min old key is within a 1h max age");
    }

    @ParameterizedTest
    @MethodSource("managers")
    void maxAgeInDaysRotatesWithoutWaitingAnExtraDay(KeyLifecycleManager manager) throws Exception {
        storeKeyAged(manager, "just-over", Duration.ofDays(90).plusHours(1));
        storeKeyAged(manager, "just-under", Duration.ofDays(90).minusHours(1));

        assertTrue(manager.needsRotation("just-over", Duration.ofDays(90), 0),
                "a key older than 90 days must rotate before it is 91 full days old");
        assertFalse(manager.needsRotation("just-under", Duration.ofDays(90), 0),
                "a key younger than 90 days must not rotate");
    }

    private static void storeKeyAged(KeyLifecycleManager manager, String keyId, Duration age) throws Exception {
        manager.storeKey(keyId, keyPair, new KeyMetadata(keyId, "DILITHIUM", Instant.now().minus(age)));
    }
}
