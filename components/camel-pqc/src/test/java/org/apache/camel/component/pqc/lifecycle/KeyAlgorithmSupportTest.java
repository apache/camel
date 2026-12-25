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
import java.security.spec.AlgorithmParameterSpec;

import org.apache.camel.component.pqc.PQCKeyEncapsulationAlgorithms;
import org.apache.camel.component.pqc.PQCParameterSpecResolver;
import org.apache.camel.component.pqc.PQCSignatureAlgorithms;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.pqc.jcajce.provider.BouncyCastlePQCProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KeyAlgorithmSupportTest {

    @BeforeEach
    void ensureProviders() {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
        if (Security.getProvider(BouncyCastlePQCProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastlePQCProvider());
        }
    }

    @Test
    void defaultParameterSpecCoversAllSignatureAndKemAlgorithms() {
        for (PQCSignatureAlgorithms algorithm : PQCSignatureAlgorithms.values()) {
            AlgorithmParameterSpec spec = KeyAlgorithmSupport.getDefaultParameterSpec(algorithm.name());
            assertNotNull(spec, "Missing default parameter spec for signature algorithm " + algorithm.name());
        }
        for (PQCKeyEncapsulationAlgorithms algorithm : PQCKeyEncapsulationAlgorithms.values()) {
            AlgorithmParameterSpec spec = KeyAlgorithmSupport.getDefaultParameterSpec(algorithm.name());
            assertNotNull(spec, "Missing default parameter spec for KEM algorithm " + algorithm.name());
        }
    }

    @Test
    void defaultParameterSpecResolvesMayoAndSnova() {
        assertNotNull(KeyAlgorithmSupport.getDefaultParameterSpec(PQCSignatureAlgorithms.MAYO.name()));
        assertNotNull(KeyAlgorithmSupport.getDefaultParameterSpec(PQCSignatureAlgorithms.SNOVA.name()));
        assertNull(KeyAlgorithmSupport.getDefaultParameterSpec("RSA"));
    }

    @Test
    void generateKeyPairFailsWithoutDefaultParameterSpec() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> KeyAlgorithmSupport.generateKeyPair("RSA", null));
        assertTrue(ex.getMessage().contains("parameterSpec"));
    }

    @Test
    void generateAndRotateKeyPairUsesDefaultParameterSetForMayoAndSnova() throws Exception {
        InMemoryKeyLifecycleManager keyManager = new InMemoryKeyLifecycleManager();

        KeyPair mayoKey = keyManager.generateKeyPair(PQCSignatureAlgorithms.MAYO.name(), "mayo-1");
        assertNotNull(mayoKey);
        assertNotNull(mayoKey.getPublic());
        assertNotNull(mayoKey.getPrivate());

        KeyPair mayoRotated = keyManager.rotateKey("mayo-1", "mayo-2", PQCSignatureAlgorithms.MAYO.name());
        assertNotNull(mayoRotated);
        assertEquals(KeyMetadata.KeyStatus.DEPRECATED, keyManager.getKeyMetadata("mayo-1").getStatus());
        assertEquals(KeyMetadata.KeyStatus.ACTIVE, keyManager.getKeyMetadata("mayo-2").getStatus());

        KeyPair snovaKey = keyManager.generateKeyPair(PQCSignatureAlgorithms.SNOVA.name(), "snova-1");
        assertNotNull(snovaKey);
        assertNotNull(snovaKey.getPublic());
        assertNotNull(snovaKey.getPrivate());

        KeyPair snovaRotated = keyManager.rotateKey("snova-1", "snova-2", PQCSignatureAlgorithms.SNOVA.name());
        assertNotNull(snovaRotated);
        assertEquals(KeyMetadata.KeyStatus.DEPRECATED, keyManager.getKeyMetadata("snova-1").getStatus());
        assertEquals(KeyMetadata.KeyStatus.ACTIVE, keyManager.getKeyMetadata("snova-2").getStatus());
    }

    @Test
    void failedRotationLeavesOldKeyActive() throws Exception {
        InMemoryKeyLifecycleManager keyManager = new InMemoryKeyLifecycleManager();
        keyManager.generateKeyPair(PQCSignatureAlgorithms.MAYO.name(), "active-key");

        assertThrows(IllegalArgumentException.class,
                () -> keyManager.rotateKey("active-key", "replacement-key", "RSA"));

        assertEquals(KeyMetadata.KeyStatus.ACTIVE, keyManager.getKeyMetadata("active-key").getStatus());
        assertNull(keyManager.getKeyMetadata("replacement-key"));
    }

    @Test
    void rotationRejectsSameOldAndNewKeyId() throws Exception {
        InMemoryKeyLifecycleManager keyManager = new InMemoryKeyLifecycleManager();
        keyManager.generateKeyPair(PQCSignatureAlgorithms.MAYO.name(), "same-key");

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> keyManager.rotateKey("same-key", "same-key", PQCSignatureAlgorithms.MAYO.name()));
        assertTrue(ex.getMessage().contains("must differ"));
        assertEquals(KeyMetadata.KeyStatus.ACTIVE, keyManager.getKeyMetadata("same-key").getStatus());
    }

    @Test
    void fileBasedManagerGeneratesAndRotatesMayoAndSnova(@TempDir Path tempDir) throws Exception {
        FileBasedKeyLifecycleManager keyManager = new FileBasedKeyLifecycleManager(tempDir.toString());

        KeyPair mayoKey = keyManager.generateKeyPair(PQCSignatureAlgorithms.MAYO.name(), "fb-mayo-1");
        assertNotNull(mayoKey);
        KeyPair mayoRotated = keyManager.rotateKey("fb-mayo-1", "fb-mayo-2", PQCSignatureAlgorithms.MAYO.name());
        assertNotNull(mayoRotated);
        assertEquals(KeyMetadata.KeyStatus.DEPRECATED, keyManager.getKeyMetadata("fb-mayo-1").getStatus());
        assertEquals(KeyMetadata.KeyStatus.ACTIVE, keyManager.getKeyMetadata("fb-mayo-2").getStatus());

        KeyPair snovaKey = keyManager.generateKeyPair(PQCSignatureAlgorithms.SNOVA.name(), "fb-snova-1");
        assertNotNull(snovaKey);
        KeyPair snovaRotated = keyManager.rotateKey("fb-snova-1", "fb-snova-2", PQCSignatureAlgorithms.SNOVA.name());
        assertNotNull(snovaRotated);
        assertEquals(KeyMetadata.KeyStatus.DEPRECATED, keyManager.getKeyMetadata("fb-snova-1").getStatus());
        assertEquals(KeyMetadata.KeyStatus.ACTIVE, keyManager.getKeyMetadata("fb-snova-2").getStatus());
    }

    @ParameterizedTest
    @CsvSource({
            "MLDSA, ML-DSA-87",
            "DILITHIUM, ML-DSA-65",
            "SLHDSA, SLH-DSA-SHAKE-256F",
            "SPHINCSPLUS, SLH-DSA-SHA2-192F",
            "FALCON, FALCON-1024",
            "MAYO, mayo3",
            "SNOVA, SNOVA_24_5_4_ESK",
            "MLKEM, ML-KEM-1024",
            "KYBER, ML-KEM-512",
            "NTRU, ntruhps4096821",
            "NTRULPRime, ntrulpr857",
            "SNTRUPrime, sntrup857",
            "BIKE, bike192",
            "HQC, hqc192",
            "CMCE, mceliece6688128f",
            "FRODO, frodokem1344shake",
            "SABER, firesaberkem256r3" })
    void rotationKeepsTheParameterSetOfTheOldKey(String algorithm, String parameterSet, @TempDir Path tempDir)
            throws Exception {
        AlgorithmParameterSpec parameterSpec = PQCParameterSpecResolver.resolve(algorithm, parameterSet);

        InMemoryKeyLifecycleManager inMemory = new InMemoryKeyLifecycleManager();
        KeyPair oldKey = inMemory.generateKeyPair(algorithm, "old-key", parameterSpec);
        assertSameParameterSet(oldKey, inMemory.rotateKey("old-key", "new-key", algorithm));

        // an imported private key has no public key
        KeyPair imported = inMemory.importKey(
                oldKey.getPrivate().getEncoded(), KeyLifecycleManager.KeyFormat.DER, algorithm);
        assertNull(imported.getPublic());
        inMemory.storeKey("imported", imported, new KeyMetadata("imported", algorithm));
        assertSameParameterSet(oldKey, inMemory.rotateKey("imported", "imported-new", algorithm));

        // a second manager, so the old key is read back from the files as after a restart
        oldKey = new FileBasedKeyLifecycleManager(tempDir.toString()).generateKeyPair(algorithm, "old-key", parameterSpec);
        assertSameParameterSet(oldKey,
                new FileBasedKeyLifecycleManager(tempDir.toString()).rotateKey("old-key", "new-key", algorithm));
    }

    private static void assertSameParameterSet(KeyPair oldKey, KeyPair newKey) {
        assertEquals(oldKey.getPublic().getAlgorithm(), newKey.getPublic().getAlgorithm());
        assertEquals(oldKey.getPublic().getEncoded().length, newKey.getPublic().getEncoded().length);
        assertNotEquals(oldKey.getPublic(), newKey.getPublic());
    }

    @Test
    void rotationFailsWhenTheParameterSetIsUnknown() throws Exception {
        InMemoryKeyLifecycleManager keyManager = new InMemoryKeyLifecycleManager();
        KeyPair otherKey = KeyPairGenerator.getInstance("EC").generateKeyPair();
        keyManager.storeKey("old-key", otherKey, new KeyMetadata("old-key", "MLDSA"));

        assertThrows(IllegalArgumentException.class, () -> keyManager.rotateKey("old-key", "new-key", "MLDSA"));

        assertEquals(KeyMetadata.KeyStatus.ACTIVE, keyManager.getKeyMetadata("old-key").getStatus());
        assertNull(keyManager.getKeyMetadata("new-key"));
    }

    @Test
    void rotationToAnotherAlgorithmUsesItsDefaultParameterSet() throws Exception {
        InMemoryKeyLifecycleManager keyManager = new InMemoryKeyLifecycleManager();
        keyManager.generateKeyPair("MLDSA", "old-key", PQCParameterSpecResolver.resolve("MLDSA", "ML-DSA-87"));

        KeyPair newKey = keyManager.rotateKey("old-key", "new-key", "SLHDSA");

        assertEquals("SLH-DSA-SHA2-128S", newKey.getPublic().getAlgorithm());
    }
}
