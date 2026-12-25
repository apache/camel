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

import java.security.Key;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.AlgorithmParameterSpec;

import org.apache.camel.component.pqc.BouncyCastlePqcCompatibility;
import org.apache.camel.component.pqc.PQCKeyEncapsulationAlgorithms;
import org.apache.camel.component.pqc.PQCParameterSpecResolver;
import org.apache.camel.component.pqc.PQCSignatureAlgorithms;
import org.apache.camel.util.SecureRandomHelper;

/**
 * Shared key-generation support for the {@link KeyLifecycleManager} implementations: resolves the JCE algorithm name,
 * the BouncyCastle provider and the default parameter set for a PQC algorithm, and generates key pairs from them.
 */
public final class KeyAlgorithmSupport {

    private KeyAlgorithmSupport() {
    }

    /**
     * Validates that rotation targets a distinct key id so generating the new key cannot be overwritten when the old
     * key metadata is marked deprecated.
     */
    public static void validateRotationKeyIds(String oldKeyId, String newKeyId) {
        if (oldKeyId != null && oldKeyId.equals(newKeyId)) {
            throw new IllegalArgumentException("New key id must differ from old key id: " + oldKeyId);
        }
    }

    /**
     * Generates a key pair for the given PQC algorithm.
     *
     * @param  algorithm     the Camel PQC algorithm name (see PQCSignatureAlgorithms / PQCKeyEncapsulationAlgorithms)
     * @param  parameterSpec an {@link AlgorithmParameterSpec} or an {@link Integer} key size; when {@code null} the
     *                       algorithm's default parameter set is used
     * @return               the generated key pair
     */
    public static KeyPair generateKeyPair(String algorithm, Object parameterSpec) throws Exception {
        KeyPairGenerator generator;
        String provider = determineProvider(algorithm);
        if (provider != null) {
            generator = KeyPairGenerator.getInstance(getAlgorithmName(algorithm), provider);
        } else {
            generator = KeyPairGenerator.getInstance(getAlgorithmName(algorithm));
        }

        if (parameterSpec != null) {
            if (parameterSpec instanceof AlgorithmParameterSpec algorithmParamSpec) {
                generator.initialize(algorithmParamSpec, SecureRandomHelper.getSecureRandom());
            } else if (parameterSpec instanceof Integer keySize) {
                generator.initialize(keySize, SecureRandomHelper.getSecureRandom());
            }
        } else {
            AlgorithmParameterSpec defaultSpec = getDefaultParameterSpec(algorithm);
            if (defaultSpec == null) {
                throw new IllegalArgumentException(
                        "No default parameter set for algorithm: " + algorithm + "; configure the parameterSpec option");
            }
            generator.initialize(defaultSpec, SecureRandomHelper.getSecureRandom());
        }

        return generator.generateKeyPair();
    }

    /**
     * The BouncyCastle provider for the given algorithm, or {@code null} when the algorithm is unknown.
     */
    public static String determineProvider(String algorithm) {
        return determineProvider(algorithm, "KeyPairGenerator");
    }

    public static String determineProvider(String algorithm, String serviceType) {
        try {
            return PQCSignatureAlgorithms.valueOf(algorithm).getBcProvider(serviceType);
        } catch (IllegalArgumentException e1) {
            try {
                return PQCKeyEncapsulationAlgorithms.valueOf(algorithm).getBcProvider(serviceType);
            } catch (IllegalArgumentException e2) {
                return null;
            }
        }
    }

    /**
     * The JCE algorithm name for the given algorithm, or the algorithm itself when it is unknown.
     */
    public static String getAlgorithmName(String algorithm) {
        try {
            return PQCSignatureAlgorithms.valueOf(algorithm).getAlgorithm();
        } catch (IllegalArgumentException e1) {
            try {
                return PQCKeyEncapsulationAlgorithms.valueOf(algorithm).getAlgorithm();
            } catch (IllegalArgumentException e2) {
                return algorithm;
            }
        }
    }

    /**
     * The parameter set to use when a key is rotated, so that the new key keeps the security level of the old one.
     *
     * @param  algorithm                the Camel PQC algorithm name to generate the new key for
     * @param  oldAlgorithm             the algorithm name in the metadata of the old key
     * @param  oldKeyPair               the old key pair; its private key is used when it has no public key, as is the
     *                                  case for an imported private key
     * @return                          the parameter set, or {@code null} to use the default one: the stateful
     *                                  algorithms have no parameter set that can be selected by name, and a rotation
     *                                  can also move to another algorithm
     * @throws IllegalArgumentException if the algorithm stays the same but the parameter set of the old key cannot be
     *                                  determined
     */
    public static AlgorithmParameterSpec getRotationParameterSpec(
            String algorithm, String oldAlgorithm, KeyPair oldKeyPair) {
        if (!PQCParameterSpecResolver.isSupported(algorithm)) {
            return null;
        }
        Key oldKey = oldKeyPair.getPublic() != null ? oldKeyPair.getPublic() : oldKeyPair.getPrivate();
        try {
            return PQCParameterSpecResolver.resolve(algorithm, BouncyCastlePqcCompatibility.parameterSetName(oldKey));
        } catch (IllegalArgumentException e) {
            if (algorithm.equals(oldAlgorithm)) {
                throw new IllegalArgumentException(
                        "Cannot determine the " + algorithm + " parameter set of the key to rotate", e);
            }
            return null;
        }
    }

    /**
     * The default parameter set for the given algorithm, or {@code null} when it has none.
     */
    public static AlgorithmParameterSpec getDefaultParameterSpec(String algorithm) {
        try {
            switch (algorithm) {
                case "DILITHIUM":
                case "MLDSA":
                    return PQCParameterSpecResolver.resolve("MLDSA", "ML-DSA-44");
                case "SLHDSA":
                case "SPHINCSPLUS":
                    return PQCParameterSpecResolver.resolve("SLHDSA", "SLH-DSA-SHA2-128S");
                case "FALCON":
                    return PQCParameterSpecResolver.resolve("FALCON", "FALCON-512");
                case "MAYO":
                    return PQCParameterSpecResolver.resolve("MAYO", "mayo5");
                case "SNOVA":
                    return PQCParameterSpecResolver.resolve("SNOVA", "SNOVA_24_5_5_SHAKE_SSK");
                case "XMSS":
                    return BouncyCastlePqcCompatibility.xmssParameterSpec(10, "SHA256");
                case "XMSSMT":
                    return BouncyCastlePqcCompatibility.xmssMtParameterSpec(20, 2, "SHA256");
                case "LMS":
                case "HSS":
                    return BouncyCastlePqcCompatibility.lmsKeyGenParameterSpec(
                            "lms_sha256_n32_h10", "sha256_n32_w4");
                case "MLKEM":
                case "KYBER":
                    return PQCParameterSpecResolver.resolve("MLKEM", "ML-KEM-768");
                case "NTRU":
                    return PQCParameterSpecResolver.resolve("NTRU", "ntruhps2048509");
                case "NTRULPRime":
                    return PQCParameterSpecResolver.resolve("NTRULPRime", "ntrulpr653");
                case "SNTRUPrime":
                    return PQCParameterSpecResolver.resolve("SNTRUPrime", "sntrup761");
                case "SABER":
                    return PQCParameterSpecResolver.resolve("SABER", "lightsaberkem128r3");
                case "FRODO":
                    return PQCParameterSpecResolver.resolve("FRODO", "frodokem976aes");
                case "BIKE":
                    return PQCParameterSpecResolver.resolve("BIKE", "bike128");
                case "HQC":
                    return PQCParameterSpecResolver.resolve("HQC", "hqc128");
                case "CMCE":
                    return PQCParameterSpecResolver.resolve("CMCE", "mceliece460896");
                default:
                    return null;
            }
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Failed to resolve the configured Bouncy Castle default parameter set for " + algorithm, e);
        }
    }

}
