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
package org.apache.camel.component.pqc;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Security;
import java.security.Signature;

import org.apache.camel.impl.DefaultCamelContext;
import org.bouncycastle.jcajce.spec.MLDSAParameterSpec;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * keyPair and classicalKeyPair are both KeyPair options. When both were autowired, a single KeyPair bean in the
 * registry filled the PQC and the classical slot, so one half of a hybrid signature got a key of the wrong algorithm
 * (CAMEL-27960). Only the PQC slot is autowired now; the classical slot gets the default classical key pair.
 */
class PQCHybridClassicalNotAutowiredTest {

    @BeforeAll
    static void startup() {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    @Test
    void singleKeyPairBeanFillsOnlyThePqcSlot() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("ML-DSA", BouncyCastleProvider.PROVIDER_NAME);
        generator.initialize(MLDSAParameterSpec.ml_dsa_65);
        KeyPair pqcKeyPair = generator.generateKeyPair();

        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("pqcKeyPair", pqcKeyPair);
            context.start();

            PQCEndpoint endpoint = context.getEndpoint(
                    "pqc:hybrid?operation=hybridSign&signatureAlgorithm=MLDSA&classicalSignatureAlgorithm=ECDSA_P256",
                    PQCEndpoint.class);
            PQCConfiguration configuration = endpoint.getConfiguration();

            assertSame(pqcKeyPair, configuration.getKeyPair(), "the KeyPair bean is still autowired as keyPair");
            assertNotSame(pqcKeyPair, configuration.getClassicalKeyPair(),
                    "the KeyPair bean must not also become the classical key pair");
            assertEquals("EC", configuration.getClassicalKeyPair().getPublic().getAlgorithm(),
                    "the classical slot gets the default ECDSA_P256 key pair");
        }
    }

    @Test
    void singleSignatureBeanFillsOnlyThePqcSlot() throws Exception {
        Signature pqcSigner = Signature.getInstance("ML-DSA", BouncyCastleProvider.PROVIDER_NAME);

        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("pqcSigner", pqcSigner);
            context.start();

            PQCConfiguration configuration = context.getEndpoint(
                    "pqc:hybrid?operation=hybridSign&signatureAlgorithm=MLDSA&classicalSignatureAlgorithm=ECDSA_P256",
                    PQCEndpoint.class).getConfiguration();

            assertSame(pqcSigner, configuration.getSigner(), "the Signature bean is still autowired as signer");
            assertNotSame(pqcSigner, configuration.getClassicalSigner(),
                    "the ML-DSA Signature bean must not also become the classical ECDSA signer");
        }
    }
}
