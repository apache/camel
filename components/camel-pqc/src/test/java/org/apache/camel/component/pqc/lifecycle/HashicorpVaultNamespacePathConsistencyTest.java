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

import java.security.KeyPair;
import java.security.Security;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.pqc.jcajce.provider.BouncyCastlePQCProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.vault.core.VaultKeyValueOperations;
import org.springframework.vault.core.VaultKeyValueOperationsSupport;
import org.springframework.vault.core.VaultTemplate;
import org.springframework.vault.support.VaultResponse;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies that {@link HashicorpVaultKeyLifecycleManager} applies the same Vault namespace and engine path across
 * write, update, delete, read, and list operations.
 */
class HashicorpVaultNamespacePathConsistencyTest {

    private Map<String, Map<String, Object>> store;
    private VaultTemplate vaultTemplate;

    @BeforeAll
    static void setupProviders() {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
        if (Security.getProvider(BouncyCastlePQCProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastlePQCProvider());
        }
    }

    @BeforeEach
    void setup() {
        store = new ConcurrentHashMap<>();
        vaultTemplate = mockVaultTemplate(store);
    }

    @SuppressWarnings("unchecked")
    private static VaultTemplate mockVaultTemplate(Map<String, Map<String, Object>> store) {
        VaultTemplate template = mock(VaultTemplate.class);

        when(template.opsForKeyValue(anyString(), any(VaultKeyValueOperationsSupport.KeyValueBackend.class)))
                .thenAnswer(inv -> {
                    String enginePath = inv.getArgument(0);
                    VaultKeyValueOperations ops = mock(VaultKeyValueOperations.class);
                    doAnswer(putInv -> {
                        String path = putInv.getArgument(0);
                        Object body = putInv.getArgument(1);
                        store.put(enginePath + "/data/" + path, Map.of("data", body));
                        return null;
                    }).when(ops).put(anyString(), any());
                    doAnswer(delInv -> {
                        String path = delInv.getArgument(0);
                        store.remove(enginePath + "/data/" + path);
                        return null;
                    }).when(ops).delete(anyString());
                    return ops;
                });

        when(template.read(anyString())).thenAnswer(inv -> {
            String fullPath = inv.getArgument(0);
            Map<String, Object> entry = store.get(fullPath);
            if (entry == null) {
                return null;
            }
            VaultResponse response = new VaultResponse();
            response.setData(entry);
            return response;
        });

        when(template.list(anyString())).thenAnswer(inv -> {
            String metadataPath = inv.getArgument(0);
            String dataPrefix = metadataPath.replaceFirst("/metadata/", "/data/") + "/";
            Set<String> keyIds = new LinkedHashSet<>();
            for (String key : store.keySet()) {
                if (key.startsWith(dataPrefix)) {
                    String remainder = key.substring(dataPrefix.length());
                    int slashIdx = remainder.indexOf('/');
                    if (slashIdx > 0) {
                        keyIds.add(remainder.substring(0, slashIdx) + "/");
                    }
                }
            }
            return List.copyOf(keyIds);
        });

        return template;
    }

    @Test
    void writeAndReadResolveSameNamespace() throws Exception {
        HashicorpVaultKeyLifecycleManager writer
                = new HashicorpVaultKeyLifecycleManager(vaultTemplate, "secret", "pqc/keys", true, "admin");
        KeyPair generated = writer.generateKeyPair("MLDSA", "ns-key");

        verify(vaultTemplate, atLeastOnce())
                .opsForKeyValue("admin/secret", VaultKeyValueOperationsSupport.KeyValueBackend.versioned());
        assertTrue(store.containsKey("admin/secret/data/pqc/keys/ns-key/private"));
        assertTrue(store.containsKey("admin/secret/data/pqc/keys/ns-key/public"));
        assertTrue(store.containsKey("admin/secret/data/pqc/keys/ns-key/metadata"));

        // Separate instance with an empty in-memory cache forces reads from Vault
        HashicorpVaultKeyLifecycleManager reader
                = new HashicorpVaultKeyLifecycleManager(vaultTemplate, "secret", "pqc/keys", true, "admin");
        KeyPair loaded = reader.getKey("ns-key");
        assertNotNull(loaded);
        assertArrayEquals(generated.getPublic().getEncoded(), loaded.getPublic().getEncoded());
        assertArrayEquals(generated.getPrivate().getEncoded(), loaded.getPrivate().getEncoded());

        KeyMetadata metadata = reader.getKeyMetadata("ns-key");
        assertNotNull(metadata);
        assertEquals("ns-key", metadata.getKeyId());
        assertEquals(1, reader.listKeys().size());
    }

    @Test
    void updateMetadataAndDeleteUseSameNamespace() throws Exception {
        HashicorpVaultKeyLifecycleManager writer
                = new HashicorpVaultKeyLifecycleManager(vaultTemplate, "secret", "pqc/keys", true, "admin");
        writer.generateKeyPair("MLDSA", "lifecycle-key");
        writer.revokeKey("lifecycle-key", "scheduled rotation");

        HashicorpVaultKeyLifecycleManager reader
                = new HashicorpVaultKeyLifecycleManager(vaultTemplate, "secret", "pqc/keys", true, "admin");
        KeyMetadata revoked = reader.getKeyMetadata("lifecycle-key");
        assertNotNull(revoked);
        assertEquals(KeyMetadata.KeyStatus.REVOKED, revoked.getStatus());

        writer.deleteKey("lifecycle-key");
        HashicorpVaultKeyLifecycleManager afterDelete
                = new HashicorpVaultKeyLifecycleManager(vaultTemplate, "secret", "pqc/keys", true, "admin");
        assertNull(afterDelete.getKeyMetadata("lifecycle-key"));
        assertTrue(store.isEmpty());
    }

    @Test
    void cloudFalseLeavesEnginePathUnchanged() throws Exception {
        HashicorpVaultKeyLifecycleManager writer
                = new HashicorpVaultKeyLifecycleManager(vaultTemplate, "secret", "pqc/keys", false, "admin");
        KeyPair generated = writer.generateKeyPair("MLDSA", "non-cloud-key");

        verify(vaultTemplate, atLeastOnce())
                .opsForKeyValue("secret", VaultKeyValueOperationsSupport.KeyValueBackend.versioned());
        assertTrue(store.containsKey("secret/data/pqc/keys/non-cloud-key/private"));

        HashicorpVaultKeyLifecycleManager reader
                = new HashicorpVaultKeyLifecycleManager(vaultTemplate, "secret", "pqc/keys", false, "admin");
        KeyPair loaded = reader.getKey("non-cloud-key");
        assertNotNull(loaded);
        assertArrayEquals(generated.getPublic().getEncoded(), loaded.getPublic().getEncoded());
    }

    @Test
    void cloudTrueWithEmptyNamespaceLeavesEnginePathUnchanged() throws Exception {
        HashicorpVaultKeyLifecycleManager writer
                = new HashicorpVaultKeyLifecycleManager(vaultTemplate, "secret", "pqc/keys", true, "");
        KeyPair generated = writer.generateKeyPair("MLDSA", "empty-ns-key");

        verify(vaultTemplate, atLeastOnce())
                .opsForKeyValue("secret", VaultKeyValueOperationsSupport.KeyValueBackend.versioned());
        assertTrue(store.containsKey("secret/data/pqc/keys/empty-ns-key/private"));

        HashicorpVaultKeyLifecycleManager reader
                = new HashicorpVaultKeyLifecycleManager(vaultTemplate, "secret", "pqc/keys", true, "");
        KeyPair loaded = reader.getKey("empty-ns-key");
        assertNotNull(loaded);
        assertArrayEquals(generated.getPublic().getEncoded(), loaded.getPublic().getEncoded());
    }
}
