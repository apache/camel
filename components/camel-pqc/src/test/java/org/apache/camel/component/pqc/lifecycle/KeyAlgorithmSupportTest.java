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

import org.apache.camel.component.pqc.PQCKeyEncapsulationAlgorithms;
import org.apache.camel.component.pqc.PQCSignatureAlgorithms;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.pqc.jcajce.provider.BouncyCastlePQCProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
    @EnumSource(PQCSignatureAlgorithms.class)
    void signatureAlgorithmsHaveDefaultParameterSpec(PQCSignatureAlgorithms algorithm) {
        assertNotNull(KeyAlgorithmSupport.getDefaultParameterSpec(algorithm.name()),
                "Expected non-null default parameter spec for signature algorithm " + algorithm.name());
    }

    @ParameterizedTest
    @EnumSource(PQCKeyEncapsulationAlgorithms.class)
    void kemAlgorithmsHaveDefaultParameterSpec(PQCKeyEncapsulationAlgorithms algorithm) {
        assertNotNull(KeyAlgorithmSupport.getDefaultParameterSpec(algorithm.name()),
                "Expected non-null default parameter spec for KEM algorithm " + algorithm.name());
    }

    @ParameterizedTest
    @ValueSource(strings = { "MAYO", "SNOVA" })
    void generateKeyPairWithoutExplicitSpecSucceeds(String algorithm) throws Exception {
        KeyPair keyPair = KeyAlgorithmSupport.generateKeyPair(algorithm, null);
        assertNotNull(keyPair);
        assertNotNull(keyPair.getPublic());
        assertNotNull(keyPair.getPrivate());
    }

    @Test
    void unmappedAlgorithmWithoutSpecThrowsIllegalArgumentException() throws Exception {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> KeyAlgorithmSupport.generateKeyPair("RSA", null));
        assertTrue(ex.getMessage().contains("RSA"));

        // Explicit Integer key size branch remains supported
        KeyPair rsaPair = KeyAlgorithmSupport.generateKeyPair("RSA", 2048);
        assertNotNull(rsaPair);
        assertNotNull(rsaPair.getPublic());
        assertNotNull(rsaPair.getPrivate());
    }
}
