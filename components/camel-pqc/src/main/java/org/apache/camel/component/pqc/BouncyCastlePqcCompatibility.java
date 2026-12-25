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

import java.security.Key;
import java.security.PrivateKey;
import java.security.spec.AlgorithmParameterSpec;
import java.util.Locale;

import org.bouncycastle.jcajce.interfaces.LMSPrivateKey;
import org.bouncycastle.jcajce.interfaces.XMSSMTPrivateKey;
import org.bouncycastle.jcajce.interfaces.XMSSPrivateKey;
import org.bouncycastle.jcajce.spec.FrodoKEMParameterSpec;
import org.bouncycastle.jcajce.spec.LMSHSSKeyGenParameterSpec;
import org.bouncycastle.jcajce.spec.LMSKeyGenParameterSpec;
import org.bouncycastle.jcajce.spec.SLHDSAParameterSpec;
import org.bouncycastle.jcajce.spec.XMSSMTParameterSpec;
import org.bouncycastle.jcajce.spec.XMSSParameterSpec;
import org.bouncycastle.pqc.jcajce.interfaces.BIKEKey;
import org.bouncycastle.pqc.jcajce.interfaces.NTRUKey;
import org.bouncycastle.pqc.jcajce.interfaces.NTRULPRimeKey;
import org.bouncycastle.pqc.jcajce.interfaces.SABERKey;
import org.bouncycastle.pqc.jcajce.interfaces.SNTRUPrimeKey;
import org.bouncycastle.pqc.jcajce.spec.BIKEParameterSpec;
import org.bouncycastle.pqc.jcajce.spec.FalconParameterSpec;
import org.bouncycastle.pqc.jcajce.spec.HQCParameterSpec;
import org.bouncycastle.pqc.jcajce.spec.MayoParameterSpec;
import org.bouncycastle.pqc.jcajce.spec.NTRULPRimeParameterSpec;
import org.bouncycastle.pqc.jcajce.spec.NTRUParameterSpec;
import org.bouncycastle.pqc.jcajce.spec.SABERParameterSpec;
import org.bouncycastle.pqc.jcajce.spec.SNTRUPrimeParameterSpec;
import org.bouncycastle.pqc.jcajce.spec.SnovaParameterSpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Typed access to the public Bouncy Castle JCA parameter-set APIs. */
public final class BouncyCastlePqcCompatibility {

    private static final Logger LOG = LoggerFactory.getLogger(BouncyCastlePqcCompatibility.class);

    private BouncyCastlePqcCompatibility() {
    }

    public static AlgorithmParameterSpec resolveParameterSpec(String algorithm, String parameterName) {
        if (algorithm == null || parameterName == null || parameterName.isBlank()) {
            throw new IllegalArgumentException("Algorithm and parameter-set name must be non-blank");
        }
        return switch (algorithm.toUpperCase(Locale.ROOT)) {
            case "SLHDSA", "SPHINCSPLUS" -> SLHDSAParameterSpec.fromName(parameterName);
            case "FALCON" -> FalconParameterSpec.fromName(parameterName);
            case "MAYO" -> MayoParameterSpec.fromName(parameterName);
            case "SNOVA" -> SnovaParameterSpec.fromName(parameterName);
            case "NTRU" -> NTRUParameterSpec.fromName(parameterName);
            case "NTRULPRIME" -> NTRULPRimeParameterSpec.fromName(parameterName);
            case "SNTRUPRIME" -> SNTRUPrimeParameterSpec.fromName(parameterName);
            case "BIKE" -> BIKEParameterSpec.fromName(parameterName);
            case "HQC" -> HQCParameterSpec.fromName(parameterName);
            case "FRODO" -> FrodoKEMParameterSpec.fromName(parameterName);
            case "SABER" -> SABERParameterSpec.fromName(parameterName);
            default -> throw new IllegalArgumentException("No named parameter-set resolver for " + algorithm);
        };
    }

    public static AlgorithmParameterSpec namedParameterSpec(String algorithm, String parameterName) {
        return resolveParameterSpec(algorithm, parameterName);
    }

    /**
     * The name of the parameter set of a public or private key. Most Bouncy Castle keys report it as their algorithm,
     * for example {@code ML-DSA-87}; the others report only the algorithm family there.
     */
    public static String parameterSetName(Key pqcKey) {
        if (pqcKey instanceof NTRUKey key) {
            return key.getParameterSpec().getName();
        }
        if (pqcKey instanceof NTRULPRimeKey key) {
            return key.getParameterSpec().getName();
        }
        if (pqcKey instanceof SNTRUPrimeKey key) {
            return key.getParameterSpec().getName();
        }
        if (pqcKey instanceof BIKEKey key) {
            return key.getParameterSpec().getName();
        }
        if (pqcKey instanceof SABERKey key) {
            return key.getParameterSpec().getName();
        }
        return pqcKey.getAlgorithm();
    }

    enum StatefulApi {
        BC_187,
        BC_186,
        UNAVAILABLE
    }

    private static final class ApiHolder {
        private static final StatefulApi API = detectApi();

        private static StatefulApi detectApi() {
            try {
                Bc187Access.verifyAvailable();
                return StatefulApi.BC_187;
            } catch (LinkageError | RuntimeException unavailable187) {
                LOG.debug(
                        "Bouncy Castle 1.87 PQC API probe failed; trying the 1.86 API",
                        unavailable187);
                try {
                    Bc186Access.verifyAvailable();
                    return StatefulApi.BC_186;
                } catch (LinkageError | RuntimeException unavailable186) {
                    LOG.debug(
                            "Bouncy Castle 1.86 PQC API probe failed; stateful-key support is unavailable",
                            unavailable186);
                    return StatefulApi.UNAVAILABLE;
                }
            }
        }
    }

    public static AlgorithmParameterSpec lmsKeyGenParameterSpec(String signatureName, String otsName) {
        return switch (ApiHolder.API) {
            case BC_187 -> Bc187Access.lmsKeyGenParameterSpec(signatureName, otsName);
            case BC_186 -> Bc186Access.lmsKeyGenParameterSpec(signatureName, otsName);
            case UNAVAILABLE -> throw unsupportedStatefulApi("LMS");
        };
    }

    public static AlgorithmParameterSpec lmsHssKeyGenParameterSpec(String[] signatureNames, String[] otsNames) {
        return switch (ApiHolder.API) {
            case BC_187 -> Bc187Access.lmsHssKeyGenParameterSpec(signatureNames, otsNames);
            case BC_186 -> Bc186Access.lmsHssKeyGenParameterSpec(signatureNames, otsNames);
            case UNAVAILABLE -> throw unsupportedStatefulApi("HSS");
        };
    }

    public static AlgorithmParameterSpec xmssParameterSpec(int height, String treeDigest) {
        return switch (ApiHolder.API) {
            case BC_187 -> Bc187Access.xmssParameterSpec(height, treeDigest);
            case BC_186 -> Bc186Access.xmssParameterSpec(height, treeDigest);
            case UNAVAILABLE -> throw unsupportedStatefulApi("XMSS");
        };
    }

    public static AlgorithmParameterSpec xmssMtParameterSpec(int height, int layers, String treeDigest) {
        return switch (ApiHolder.API) {
            case BC_187 -> Bc187Access.xmssMtParameterSpec(height, layers, treeDigest);
            case BC_186 -> Bc186Access.xmssMtParameterSpec(height, layers, treeDigest);
            case UNAVAILABLE -> throw unsupportedStatefulApi("XMSSMT");
        };
    }

    public static long getStatefulKeyRemaining(PrivateKey privateKey) {
        return getStatefulKeyRemaining(privateKey, ApiHolder.API);
    }

    static long getStatefulKeyRemaining(PrivateKey privateKey, StatefulApi api) {
        if (api == StatefulApi.UNAVAILABLE && isStatefulKey(privateKey)) {
            throw unsupportedStatefulApi(privateKey.getAlgorithm());
        }
        return switch (api) {
            case BC_187 -> Bc187Access.getStatefulKeyRemaining(privateKey);
            case BC_186 -> Bc186Access.getStatefulKeyRemaining(privateKey);
            case UNAVAILABLE -> -1L;
        };
    }

    public static long getStatefulKeyIndex(PrivateKey privateKey) {
        return getStatefulKeyIndex(privateKey, ApiHolder.API);
    }

    static long getStatefulKeyIndex(PrivateKey privateKey, StatefulApi api) {
        if (api == StatefulApi.UNAVAILABLE && isStatefulKey(privateKey)) {
            throw unsupportedStatefulApi(privateKey.getAlgorithm());
        }
        return switch (api) {
            case BC_187 -> Bc187Access.getStatefulKeyIndex(privateKey);
            case BC_186 -> Bc186Access.getStatefulKeyIndex(privateKey);
            case UNAVAILABLE -> 0L;
        };
    }

    private static boolean isStatefulKey(PrivateKey privateKey) {
        if (privateKey == null || privateKey.getAlgorithm() == null) {
            return false;
        }
        return switch (privateKey.getAlgorithm().toUpperCase(Locale.ROOT)) {
            case "LMS", "HSS", "XMSS", "XMSSMT" -> true;
            default -> false;
        };
    }

    private static IllegalStateException unsupportedStatefulApi(String algorithm) {
        return new IllegalStateException(
                "The installed Bouncy Castle runtime exposes neither the 1.87 nor 1.86 typed JCA API "
                                         + "required to configure " + algorithm + " stateful keys.");
    }

    private static IllegalStateException unsupportedStatefulKeyType(String algorithm) {
        return new IllegalStateException(
                "The private key declares the stateful algorithm " + algorithm
                                         + " but does not implement a supported Bouncy Castle stateful-key interface.");
    }

    /** Bouncy Castle 1.87+ package layout. Loaded only when stateful-key support is first requested. */
    private static final class Bc187Access {
        private static void verifyAvailable() {
            lmsKeyGenParameterSpec("lms_sha256_n32_h5", "sha256_n32_w1");
            lmsHssKeyGenParameterSpec(
                    new String[] { "lms_sha256_n32_h5", "lms_sha256_n32_h5" },
                    new String[] { "sha256_n32_w2", "sha256_n32_w2" });
            xmssParameterSpec(2, "SHA256");
            xmssMtParameterSpec(20, 2, "SHA256");
            isLmsPrivateKey(null);
            isXmssPrivateKey(null);
            isXmssMtPrivateKey(null);
        }

        private static boolean isLmsPrivateKey(PrivateKey privateKey) {
            return privateKey instanceof LMSPrivateKey;
        }

        private static boolean isXmssPrivateKey(PrivateKey privateKey) {
            return privateKey instanceof XMSSPrivateKey;
        }

        private static boolean isXmssMtPrivateKey(PrivateKey privateKey) {
            return privateKey instanceof XMSSMTPrivateKey;
        }

        private static AlgorithmParameterSpec lmsKeyGenParameterSpec(String signatureName, String otsName) {
            return LMSKeyGenParameterSpec.fromNames(
                    signatureName.replace('_', '-'), otsName.replace('_', '-'));
        }

        private static AlgorithmParameterSpec lmsHssKeyGenParameterSpec(String[] signatureNames, String[] otsNames) {
            if (signatureNames == null || otsNames == null || signatureNames.length == 0
                    || signatureNames.length != otsNames.length) {
                throw new IllegalArgumentException("HSS requires matching, non-empty LMS and LM-OTS parameter arrays");
            }
            LMSKeyGenParameterSpec[] specs
                    = new LMSKeyGenParameterSpec[signatureNames.length];
            for (int i = 0; i < specs.length; i++) {
                specs[i] = LMSKeyGenParameterSpec.fromNames(
                        signatureNames[i].replace('_', '-'), otsNames[i].replace('_', '-'));
            }
            return new LMSHSSKeyGenParameterSpec(specs);
        }

        private static AlgorithmParameterSpec xmssParameterSpec(int height, String treeDigest) {
            return new XMSSParameterSpec(height, treeDigest);
        }

        private static AlgorithmParameterSpec xmssMtParameterSpec(int height, int layers, String treeDigest) {
            return new XMSSMTParameterSpec(height, layers, treeDigest);
        }

        private static long getStatefulKeyRemaining(PrivateKey privateKey) {
            if (privateKey instanceof XMSSPrivateKey xmss) {
                return xmss.getUsagesRemaining();
            }
            if (privateKey instanceof XMSSMTPrivateKey xmssMt) {
                return xmssMt.getUsagesRemaining();
            }
            if (privateKey instanceof LMSPrivateKey lms) {
                return lms.getUsagesRemaining();
            }
            if (isStatefulKey(privateKey)) {
                throw unsupportedStatefulKeyType(privateKey.getAlgorithm());
            }
            return -1;
        }

        private static long getStatefulKeyIndex(PrivateKey privateKey) {
            if (privateKey instanceof XMSSPrivateKey xmss) {
                return xmss.getIndex();
            }
            if (privateKey instanceof XMSSMTPrivateKey xmssMt) {
                return xmssMt.getIndex();
            }
            if (privateKey instanceof LMSPrivateKey lms) {
                return lms.getIndex();
            }
            if (isStatefulKey(privateKey)) {
                throw unsupportedStatefulKeyType(privateKey.getAlgorithm());
            }
            return 0;
        }
    }

    /**
     * Temporary BC 1.86 compatibility for consumers whose dependency baseline still lags Camel's BC 1.87 baseline.
     * Remove this path when the supported Camel runtime baselines are aligned on BC 1.87; do not add per-release
     * compatibility adapters.
     *
     * BC 1.87 retains these types as deprecated aliases.
     */
    @SuppressWarnings("deprecation")
    private static final class Bc186Access {
        private static void verifyAvailable() {
            lmsKeyGenParameterSpec("lms_sha256_n32_h5", "sha256_n32_w1");
            lmsHssKeyGenParameterSpec(
                    new String[] { "lms_sha256_n32_h5", "lms_sha256_n32_h5" },
                    new String[] { "sha256_n32_w2", "sha256_n32_w2" });
            xmssParameterSpec(2, "SHA256");
            xmssMtParameterSpec(20, 2, "SHA256");
            isLmsPrivateKey(null);
            isXmssPrivateKey(null);
            isXmssMtPrivateKey(null);
        }

        private static boolean isLmsPrivateKey(PrivateKey privateKey) {
            return privateKey instanceof org.bouncycastle.pqc.jcajce.interfaces.LMSPrivateKey;
        }

        private static boolean isXmssPrivateKey(PrivateKey privateKey) {
            return privateKey instanceof org.bouncycastle.pqc.jcajce.interfaces.XMSSPrivateKey;
        }

        private static boolean isXmssMtPrivateKey(PrivateKey privateKey) {
            return privateKey instanceof org.bouncycastle.pqc.jcajce.interfaces.XMSSMTPrivateKey;
        }

        private static AlgorithmParameterSpec lmsKeyGenParameterSpec(String signatureName, String otsName) {
            return org.bouncycastle.pqc.jcajce.spec.LMSKeyGenParameterSpec.fromNames(
                    signatureName.replace('_', '-'), otsName.replace('_', '-'));
        }

        private static AlgorithmParameterSpec lmsHssKeyGenParameterSpec(String[] signatureNames, String[] otsNames) {
            if (signatureNames == null || otsNames == null || signatureNames.length == 0
                    || signatureNames.length != otsNames.length) {
                throw new IllegalArgumentException("HSS requires matching, non-empty LMS and LM-OTS parameter arrays");
            }
            org.bouncycastle.pqc.jcajce.spec.LMSKeyGenParameterSpec[] specs
                    = new org.bouncycastle.pqc.jcajce.spec.LMSKeyGenParameterSpec[signatureNames.length];
            for (int i = 0; i < specs.length; i++) {
                specs[i] = org.bouncycastle.pqc.jcajce.spec.LMSKeyGenParameterSpec.fromNames(
                        signatureNames[i].replace('_', '-'), otsNames[i].replace('_', '-'));
            }
            return new org.bouncycastle.pqc.jcajce.spec.LMSHSSKeyGenParameterSpec(specs);
        }

        private static AlgorithmParameterSpec xmssParameterSpec(int height, String treeDigest) {
            return new org.bouncycastle.pqc.jcajce.spec.XMSSParameterSpec(height, treeDigest);
        }

        private static AlgorithmParameterSpec xmssMtParameterSpec(int height, int layers, String treeDigest) {
            return new org.bouncycastle.pqc.jcajce.spec.XMSSMTParameterSpec(height, layers, treeDigest);
        }

        private static long getStatefulKeyRemaining(PrivateKey privateKey) {
            if (privateKey instanceof org.bouncycastle.pqc.jcajce.interfaces.XMSSPrivateKey xmss) {
                return xmss.getUsagesRemaining();
            }
            if (privateKey instanceof org.bouncycastle.pqc.jcajce.interfaces.XMSSMTPrivateKey xmssMt) {
                return xmssMt.getUsagesRemaining();
            }
            if (privateKey instanceof org.bouncycastle.pqc.jcajce.interfaces.LMSPrivateKey lms) {
                return lms.getUsagesRemaining();
            }
            if (isStatefulKey(privateKey)) {
                throw unsupportedStatefulKeyType(privateKey.getAlgorithm());
            }
            return -1;
        }

        private static long getStatefulKeyIndex(PrivateKey privateKey) {
            if (privateKey instanceof org.bouncycastle.pqc.jcajce.interfaces.XMSSPrivateKey xmss) {
                return xmss.getIndex();
            }
            if (privateKey instanceof org.bouncycastle.pqc.jcajce.interfaces.XMSSMTPrivateKey xmssMt) {
                return xmssMt.getIndex();
            }
            if (privateKey instanceof org.bouncycastle.pqc.jcajce.interfaces.LMSPrivateKey lms) {
                return lms.getIndex();
            }
            if (isStatefulKey(privateKey)) {
                throw unsupportedStatefulKeyType(privateKey.getAlgorithm());
            }
            return 0;
        }
    }
}
