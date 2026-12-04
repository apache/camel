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
import java.util.Arrays;

import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.pqc.jcajce.provider.BouncyCastlePQCProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class KeyAlgorithmSupportTest {

    @BeforeAll
    static void startup() {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
        if (Security.getProvider(BouncyCastlePQCProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastlePQCProvider());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "MAYO", "SNOVA" })
    void getDefaultParameterSpecResolvesForNamedParameterSignatureAlgorithms(String algorithm) {
        assertNotNull(KeyAlgorithmSupport.getDefaultParameterSpec(algorithm));
    }

    @ParameterizedTest
    @ValueSource(strings = { "MAYO", "SNOVA" })
    void generateKeyPairUsesDefaultParameterSet(String algorithm) throws Exception {
        KeyPair keyPair = KeyAlgorithmSupport.generateKeyPair(algorithm, null);
        assertNotNull(keyPair);
        assertNotNull(keyPair.getPublic());
        assertNotNull(keyPair.getPrivate());
    }

    @ParameterizedTest
    @ValueSource(strings = { "MAYO", "SNOVA" })
    void lifecycleGenerateAndRotateKeyUseDefaultParameterSet(String algorithm) throws Exception {
        InMemoryKeyLifecycleManager keyManager = new InMemoryKeyLifecycleManager();
        KeyPair initialKey = keyManager.generateKeyPair(algorithm, "key-1");
        assertNotNull(initialKey);
        assertEquals(KeyMetadata.KeyStatus.ACTIVE, keyManager.getKeyMetadata("key-1").getStatus());

        KeyPair rotatedKey = keyManager.rotateKey("key-1", "key-2", algorithm);
        assertNotNull(rotatedKey);
        assertEquals(KeyMetadata.KeyStatus.DEPRECATED, keyManager.getKeyMetadata("key-1").getStatus());
        assertEquals(KeyMetadata.KeyStatus.ACTIVE, keyManager.getKeyMetadata("key-2").getStatus());
        assertFalse(Arrays.equals(initialKey.getPublic().getEncoded(), rotatedKey.getPublic().getEncoded()));
    }
}
