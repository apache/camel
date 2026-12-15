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
import java.security.KeyStore;
import java.security.Signature;

import javax.crypto.KeyAgreement;
import javax.crypto.KeyGenerator;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.pqc.lifecycle.KeyLifecycleManager;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

@UriParams
public class PQCConfiguration implements Cloneable {

    @UriPath(description = "A name for the endpoint. It only tells the endpoints apart and is not used by the operations.")
    @Metadata(required = true)
    private String label;
    @UriParam(description = "The key pair of the signature and key encapsulation operations (the PQC key pair of the"
                            + " hybrid ones): the private key signs and decapsulates, the public key verifies and"
                            + " encapsulates. The exportKey,"
                            + " getRemainingSignatures and getKeyState operations use it too. When none of this option,"
                            + " keyStore together with keyPairAlias, or signer (keyGenerator for key encapsulation) is"
                            + " set, the default key pair of signatureAlgorithm or keyEncapsulationAlgorithm is used.")
    @Metadata(label = "advanced", autowired = true)
    private KeyPair keyPair;
    @UriParam(description = "The operation to perform")
    @Metadata(required = true)
    private PQCOperations operation;
    @UriParam(description = "The java.security.Signature of the sign and verify operations, and of the PQC part of"
                            + " hybridSign and hybridVerify. When not set, the producer creates one for"
                            + " signatureAlgorithm. A configured instance is shared by the exchanges, which then use it"
                            + " one at a time.")
    @Metadata(label = "advanced", autowired = true)
    private Signature signer;
    @UriParam(enums = "MLDSA,SLHDSA,LMS,HSS,XMSS,XMSSMT,DILITHIUM,FALCON,SNOVA,MAYO,SPHINCSPLUS",
              description = "The PQC signature algorithm. When signer is not set, the Signature is created for this"
                            + " algorithm, and when none of signer, keyPair, or keyStore together with keyPairAlias is"
                            + " set, a default key pair of this algorithm is generated in memory and shared by the"
                            + " endpoints of the JVM that use the same algorithm. DILITHIUM and SPHINCSPLUS create ML-DSA and SLH-DSA keys,"
                            + " as MLDSA and SLHDSA do.")
    @Metadata(label = "advanced")
    private String signatureAlgorithm;
    @UriParam(description = "The javax.crypto.KeyGenerator of the key encapsulation operations, and of the PQC part of"
                            + " the hybrid ones. When not set, the producer creates one for keyEncapsulationAlgorithm. A"
                            + " configured instance is shared by the exchanges, which then use it one at a time.")
    @Metadata(label = "advanced", autowired = true)
    private KeyGenerator keyGenerator;
    @UriParam(enums = "MLKEM,BIKE,HQC,CMCE,SABER,FRODO,NTRU,NTRULPRime,SNTRUPrime,KYBER",
              description = "The PQC key encapsulation mechanism (KEM). When keyGenerator is not set, the KeyGenerator"
                            + " is created for this algorithm, and when none of keyGenerator, keyPair, or keyStore"
                            + " together with keyPairAlias is set, a default key pair of this algorithm is generated in"
                            + " memory and shared by the endpoints of the JVM that use the same algorithm. KYBER creates ML-KEM keys, as MLKEM"
                            + " does. CMCE is deprecated.")
    @Metadata(label = "advanced")
    private String keyEncapsulationAlgorithm;
    @UriParam(description = "The NIST parameter set (security level) to use for the configured signature or key "
                            + "encapsulation algorithm, using the BouncyCastle parameter-set names: for example "
                            + "ML-DSA-44, ML-DSA-65 or ML-DSA-87 for MLDSA, and ML-KEM-512, ML-KEM-768 or ML-KEM-1024 "
                            + "for MLKEM. Names are case-insensitive and the underscore form (ml_dsa_87) is accepted "
                            + "as an alias. When set, the key material is generated with this parameter set instead "
                            + "of the algorithm default. Not supported for the stateful signature algorithms (XMSS, "
                            + "XMSSMT, LMS, HSS) nor for the hybrid operations: for those, register a KeyPair bean in "
                            + "the registry instead.")
    @Metadata(label = "advanced")
    private String parameterSpec;
    @UriParam(enums = "AES,ARIA,RC2,RC5,CAMELLIA,CAST5,CAST6,CHACHA7539,DSTU7624,GOST28147,GOST3412_2015,GRAIN128,HC128,HC256,SALSA20,SEED,SM4,DESEDE",
              description = "The symmetric algorithm of the secret key that the key encapsulation operations derive from"
                            + " the shared secret, such as AES. Required by the key encapsulation operations and their"
                            + " hybrid forms.")
    @Metadata(label = "advanced")
    private String symmetricKeyAlgorithm;
    @UriParam(description = "The length in bits of the secret key that the key encapsulation operations derive from the"
                            + " shared secret. It must be a length that symmetricKeyAlgorithm accepts: the fixed-size"
                            + " ciphers, such as SEED and SM4, only accept 128, and GOST3412-2015 and CHACHA7539 only"
                            + " accept 256. The default of 256 keeps the strength of the shared secret the KEM produces.")
    @Metadata(label = "advanced", defaultValue = "256")
    private int symmetricKeyLength = 256;
    @UriParam(description = "Whether the extractSecretKeyFromEncapsulation and hybridExtractSecretKeyFromEncapsulation"
                            + " operations set the extracted secret key in the CamelPQCSecretKey header instead of the"
                            + " message body.")
    @Metadata(label = "advanced", defaultValue = "false")
    private boolean storeExtractedSecretKeyAsHeader = false;
    @UriParam(description = "A loaded java.security.KeyStore to read the key pair from: the private key and the"
                            + " certificate (for the public key) of the keyPairAlias entry. Used only when keyPairAlias"
                            + " is set too, and then it takes precedence over keyPair. An autowired keyStore without"
                            + " keyPairAlias is ignored; set on the endpoint without keyPairAlias, it fails the endpoint.")
    @Metadata(label = "advanced", autowired = true)
    private KeyStore keyStore;
    @UriParam(description = "The alias of the entry in keyStore that holds the key pair. When set, keyPair is not"
                            + " used, and keyStore and keyStorePassword are required: the producer fails to start without"
                            + " them, or when keyStore has no private key entry with a certificate under this alias.")
    @Metadata(label = "advanced")
    private String keyPairAlias;
    @UriParam(description = "The password of the private key of the keyPairAlias entry in keyStore.")
    @Metadata(label = "advanced", security = "secret")
    private String keyStorePassword;

    // Hybrid cryptography configuration
    @UriParam(enums = "ECDSA_P256,ECDSA_P384,ECDSA_P521,ED25519,ED448,RSA_2048,RSA_3072,RSA_4096",
              description = "The classical signature algorithm of hybridSign and hybridVerify. When classicalSigner is"
                            + " not set, the Signature is created for it: SHA256withECDSA, SHA384withECDSA and"
                            + " SHA512withECDSA for the ECDSA values, Ed25519 and Ed448, and SHA256withRSA,"
                            + " SHA384withRSA and SHA512withRSA for the RSA values. The curve or RSA key size is the one"
                            + " of classicalKeyPair; only ECDSA_P256 and ED25519 with signatureAlgorithm MLDSA get a"
                            + " default key pair.")
    @Metadata(label = "advanced")
    private String classicalSignatureAlgorithm;

    @UriParam(enums = "ECDH_P256,ECDH_P384,ECDH_P521,X25519,X448",
              description = "The classical key agreement algorithm of the hybrid key encapsulation operations. When"
                            + " classicalKeyAgreement is not set, the KeyAgreement is created for it: ECDH for the ECDH"
                            + " values, X25519 or X448. The curve is the one of classicalKeyPair; only X25519 and"
                            + " ECDH_P256 with keyEncapsulationAlgorithm MLKEM get a default key pair.")
    @Metadata(label = "advanced")
    private String classicalKEMAlgorithm;

    @UriParam(description = "The classical key pair of the hybrid operations: an EC, EdDSA or RSA key pair for"
                            + " hybridSign and hybridVerify, an EC or XDH key pair for the hybrid key encapsulation"
                            + " operations.")
    @Metadata(label = "advanced")
    private KeyPair classicalKeyPair;

    @UriParam(description = "The classical java.security.Signature of hybridSign and hybridVerify. When not set, the"
                            + " producer creates one for classicalSignatureAlgorithm.")
    @Metadata(label = "advanced")
    private Signature classicalSigner;

    @UriParam(description = "The classical javax.crypto.KeyAgreement of the hybrid key encapsulation operations. When"
                            + " not set, the producer creates one for classicalKEMAlgorithm.")
    @Metadata(label = "advanced", autowired = true)
    private KeyAgreement classicalKeyAgreement;

    @UriParam(defaultValue = "HKDF-SHA256", enums = "HKDF-SHA256,HKDF-SHA384,HKDF-SHA512",
              description = "The HKDF (RFC 5869) variant that combines the classical and the PQC shared secrets into"
                            + " the secret key of the hybrid key encapsulation operations. Both sides must use the same"
                            + " value.")
    @Metadata(label = "advanced")
    private String hybridKdfAlgorithm = "HKDF-SHA256";

    @UriParam(description = "The KeyLifecycleManager that stores the keys and their metadata. Required by the key"
                            + " lifecycle operations (generateKeyPair, exportKey, importKey, rotateKey, getKeyMetadata,"
                            + " listKeys, expireKey, revokeKey and deleteKeyState). The signing operations use it to"
                            + " record the usage of the key named in the CamelPQCKeyId header, and to store the state"
                            + " of a stateful key.")
    @Metadata(label = "advanced", autowired = true)
    private KeyLifecycleManager keyLifecycleManager;

    @UriParam(defaultValue = "true",
              description = "Whether to enforce key status checks before cryptographic operations. "
                            + "When enabled, REVOKED keys are rejected for all operations, "
                            + "EXPIRED keys are rejected for signing/encapsulation but allowed for verification/extraction, "
                            + "and DEPRECATED keys produce a warning but still function. "
                            + "Requires a KeyLifecycleManager and a CamelPQCKeyId header to be set.")
    @Metadata(label = "advanced")
    private boolean strictKeyLifecycle = true;

    @UriParam(defaultValue = "0.1",
              description = "The warning threshold for stateful key exhaustion as a fraction of total signatures (0.0 to 1.0). "
                            + "When the remaining signatures for a stateful key (XMSS, XMSSMT, LMS/HSS) drop to this "
                            + "fraction of the total capacity or below, a WARN is logged on signing and the producer "
                            + "health check reports a warning. When remaining signatures reach zero, "
                            + "an exception is thrown to prevent key reuse. Set to 0 to disable warnings.")
    @Metadata(label = "advanced")
    private double statefulKeyWarningThreshold = 0.1;

    @UriParam(defaultValue = "false", security = "insecure:dev",
              description = "Whether to sign with a stateful key (XMSS, XMSSMT, LMS/HSS) that the configured "
                            + "KeyLifecycleManager cannot claim for this process alone. These are one-time-signature "
                            + "schemes: when two processes load the same key from a shared store, both sign from the "
                            + "same index and the key is broken. Only enable it when something outside Camel "
                            + "guarantees a single signer.")
    @Metadata(label = "security,advanced")
    private boolean allowSharedStatefulKey;

    public PQCOperations getOperation() {
        return operation;
    }

    /**
     * The operation to perform
     */
    public void setOperation(PQCOperations operation) {
        this.operation = operation;
    }

    public KeyPair getKeyPair() {
        return keyPair;
    }

    /**
     * The key pair of the signature and key encapsulation operations (the PQC key pair of the hybrid ones): the private
     * key signs and decapsulates, the public key verifies and encapsulates. The exportKey, getRemainingSignatures and
     * getKeyState operations use it too. When none of this option, keyStore together with keyPairAlias, or signer
     * (keyGenerator for key encapsulation) is set, the default key pair of signatureAlgorithm or
     * keyEncapsulationAlgorithm is used.
     */
    public void setKeyPair(KeyPair keyPair) {
        this.keyPair = keyPair;
    }

    public Signature getSigner() {
        return signer;
    }

    /**
     * The java.security.Signature of the sign and verify operations, and of the PQC part of hybridSign and
     * hybridVerify. When not set, the producer creates one for signatureAlgorithm. A configured instance is shared by
     * the exchanges, which then use it one at a time.
     */
    public void setSigner(Signature signer) {
        this.signer = signer;
    }

    public String getSignatureAlgorithm() {
        return signatureAlgorithm;
    }

    /**
     * The PQC signature algorithm. When signer is not set, the Signature is created for this algorithm, and when none
     * of signer, keyPair, or keyStore together with keyPairAlias is set, a default key pair of this algorithm is
     * generated in memory and shared by the endpoints of the JVM that use the same algorithm. DILITHIUM and SPHINCSPLUS
     * create ML-DSA and SLH-DSA keys, as MLDSA and SLHDSA do.
     */
    public void setSignatureAlgorithm(String signatureAlgorithm) {
        this.signatureAlgorithm = signatureAlgorithm;
    }

    public KeyGenerator getKeyGenerator() {
        return keyGenerator;
    }

    /**
     * The javax.crypto.KeyGenerator of the key encapsulation operations, and of the PQC part of the hybrid ones. When
     * not set, the producer creates one for keyEncapsulationAlgorithm. A configured instance is shared by the
     * exchanges, which then use it one at a time.
     */
    public void setKeyGenerator(KeyGenerator keyGenerator) {
        this.keyGenerator = keyGenerator;
    }

    public String getKeyEncapsulationAlgorithm() {
        return keyEncapsulationAlgorithm;
    }

    /**
     * The PQC key encapsulation mechanism (KEM). When keyGenerator is not set, the KeyGenerator is created for this
     * algorithm, and when none of keyGenerator, keyPair, or keyStore together with keyPairAlias is set, a default key
     * pair of this algorithm is generated in memory and shared by the endpoints of the JVM that use the same algorithm.
     * KYBER creates ML-KEM keys, as MLKEM does. CMCE is deprecated.
     */
    public void setKeyEncapsulationAlgorithm(String keyEncapsulationAlgorithm) {
        this.keyEncapsulationAlgorithm = keyEncapsulationAlgorithm;
    }

    public String getParameterSpec() {
        return parameterSpec;
    }

    /**
     * The NIST parameter set (security level) to use for the configured signature or key encapsulation algorithm, using
     * the BouncyCastle parameter-set names: for example ML-DSA-44, ML-DSA-65 or ML-DSA-87 for MLDSA, and ML-KEM-512,
     * ML-KEM-768 or ML-KEM-1024 for MLKEM. Names are case-insensitive and the underscore form (ml_dsa_87) is accepted
     * as an alias. When set, the key material is generated with this parameter set instead of the algorithm default.
     * Not supported for the stateful signature algorithms (XMSS, XMSSMT, LMS, HSS) nor for the hybrid operations: for
     * those, register a KeyPair bean in the registry instead.
     */
    public void setParameterSpec(String parameterSpec) {
        this.parameterSpec = parameterSpec;
    }

    public String getSymmetricKeyAlgorithm() {
        return symmetricKeyAlgorithm;
    }

    /**
     * The symmetric algorithm of the secret key that the key encapsulation operations derive from the shared secret,
     * such as AES. Required by the key encapsulation operations and their hybrid forms.
     */
    public void setSymmetricKeyAlgorithm(String symmetricKeyAlgorithm) {
        this.symmetricKeyAlgorithm = symmetricKeyAlgorithm;
    }

    public int getSymmetricKeyLength() {
        return symmetricKeyLength;
    }

    /**
     * The length in bits of the secret key that the key encapsulation operations derive from the shared secret. It must
     * be a length that symmetricKeyAlgorithm accepts: the fixed-size ciphers, such as SEED and SM4, only accept 128,
     * and GOST3412-2015 and CHACHA7539 only accept 256. The default of 256 keeps the strength of the shared secret the
     * KEM produces.
     */
    public void setSymmetricKeyLength(int symmetricKeyLength) {
        this.symmetricKeyLength = symmetricKeyLength;
    }

    public boolean isStoreExtractedSecretKeyAsHeader() {
        return storeExtractedSecretKeyAsHeader;
    }

    /**
     * Whether the extractSecretKeyFromEncapsulation and hybridExtractSecretKeyFromEncapsulation operations set the
     * extracted secret key in the CamelPQCSecretKey header instead of the message body.
     */
    public void setStoreExtractedSecretKeyAsHeader(boolean storeExtractedSecretKeyAsHeader) {
        this.storeExtractedSecretKeyAsHeader = storeExtractedSecretKeyAsHeader;
    }

    public KeyStore getKeyStore() {
        return keyStore;
    }

    /**
     * A loaded java.security.KeyStore to read the key pair from: the private key and the certificate (for the public
     * key) of the keyPairAlias entry. Used only when keyPairAlias is set too, and then it takes precedence over
     * keyPair. An autowired keyStore without keyPairAlias is ignored; set on the endpoint without keyPairAlias, it
     * fails the endpoint.
     */
    public void setKeyStore(KeyStore keyStore) {
        this.keyStore = keyStore;
    }

    public String getKeyStorePassword() {
        return keyStorePassword;
    }

    /**
     * The password of the private key of the keyPairAlias entry in keyStore.
     */
    public void setKeyStorePassword(String keyStorePassword) {
        this.keyStorePassword = keyStorePassword;
    }

    public String getKeyPairAlias() {
        return keyPairAlias;
    }

    /**
     * The alias of the entry in keyStore that holds the key pair. When set, keyPair is not used, and keyStore and
     * keyStorePassword are required: the producer fails to start without them, or when keyStore has no private key
     * entry with a certificate under this alias.
     */
    public void setKeyPairAlias(String keyPairAlias) {
        this.keyPairAlias = keyPairAlias;
    }

    public String getClassicalSignatureAlgorithm() {
        return classicalSignatureAlgorithm;
    }

    /**
     * The classical signature algorithm of hybridSign and hybridVerify. When classicalSigner is not set, the Signature
     * is created for it: SHA256withECDSA, SHA384withECDSA and SHA512withECDSA for the ECDSA values, Ed25519 and Ed448,
     * and SHA256withRSA, SHA384withRSA and SHA512withRSA for the RSA values. The curve or RSA key size is the one of
     * classicalKeyPair; only ECDSA_P256 and ED25519 with signatureAlgorithm MLDSA get a default key pair.
     */
    public void setClassicalSignatureAlgorithm(String classicalSignatureAlgorithm) {
        this.classicalSignatureAlgorithm = classicalSignatureAlgorithm;
    }

    public String getClassicalKEMAlgorithm() {
        return classicalKEMAlgorithm;
    }

    /**
     * The classical key agreement algorithm of the hybrid key encapsulation operations. When classicalKeyAgreement is
     * not set, the KeyAgreement is created for it: ECDH for the ECDH values, X25519 or X448. The curve is the one of
     * classicalKeyPair; only X25519 and ECDH_P256 with keyEncapsulationAlgorithm MLKEM get a default key pair.
     */
    public void setClassicalKEMAlgorithm(String classicalKEMAlgorithm) {
        this.classicalKEMAlgorithm = classicalKEMAlgorithm;
    }

    public KeyPair getClassicalKeyPair() {
        return classicalKeyPair;
    }

    /**
     * The classical key pair of the hybrid operations: an EC, EdDSA or RSA key pair for hybridSign and hybridVerify, an
     * EC or XDH key pair for the hybrid key encapsulation operations.
     */
    public void setClassicalKeyPair(KeyPair classicalKeyPair) {
        this.classicalKeyPair = classicalKeyPair;
    }

    public Signature getClassicalSigner() {
        return classicalSigner;
    }

    /**
     * The classical java.security.Signature of hybridSign and hybridVerify. When not set, the producer creates one for
     * classicalSignatureAlgorithm.
     */
    public void setClassicalSigner(Signature classicalSigner) {
        this.classicalSigner = classicalSigner;
    }

    public KeyAgreement getClassicalKeyAgreement() {
        return classicalKeyAgreement;
    }

    /**
     * The classical javax.crypto.KeyAgreement of the hybrid key encapsulation operations. When not set, the producer
     * creates one for classicalKEMAlgorithm.
     */
    public void setClassicalKeyAgreement(KeyAgreement classicalKeyAgreement) {
        this.classicalKeyAgreement = classicalKeyAgreement;
    }

    public String getHybridKdfAlgorithm() {
        return hybridKdfAlgorithm;
    }

    /**
     * The HKDF (RFC 5869) variant that combines the classical and the PQC shared secrets into the secret key of the
     * hybrid key encapsulation operations. Both sides must use the same value.
     */
    public void setHybridKdfAlgorithm(String hybridKdfAlgorithm) {
        this.hybridKdfAlgorithm = hybridKdfAlgorithm;
    }

    public KeyLifecycleManager getKeyLifecycleManager() {
        return keyLifecycleManager;
    }

    /**
     * The KeyLifecycleManager that stores the keys and their metadata. Required by the key lifecycle operations
     * (generateKeyPair, exportKey, importKey, rotateKey, getKeyMetadata, listKeys, expireKey, revokeKey and
     * deleteKeyState). The signing operations use it to record the usage of the key named in the CamelPQCKeyId header,
     * and to store the state of a stateful key.
     */
    public void setKeyLifecycleManager(KeyLifecycleManager keyLifecycleManager) {
        this.keyLifecycleManager = keyLifecycleManager;
    }

    public boolean isStrictKeyLifecycle() {
        return strictKeyLifecycle;
    }

    /**
     * Whether to enforce key status checks before cryptographic operations. When enabled, REVOKED keys are rejected for
     * all operations, EXPIRED keys are rejected for signing/encapsulation but allowed for verification/extraction, and
     * DEPRECATED keys produce a warning but still function. Requires a KeyLifecycleManager and a CamelPQCKeyId header
     * to be set.
     */
    public void setStrictKeyLifecycle(boolean strictKeyLifecycle) {
        this.strictKeyLifecycle = strictKeyLifecycle;
    }

    public boolean isAllowSharedStatefulKey() {
        return allowSharedStatefulKey;
    }

    /**
     * Whether to sign with a stateful key (XMSS, XMSSMT, LMS/HSS) that the configured KeyLifecycleManager cannot claim
     * for this process alone. These are one-time-signature schemes: when two processes load the same key from a shared
     * store, both sign from the same index and the key is broken. Only enable it when something outside Camel
     * guarantees a single signer.
     */
    public void setAllowSharedStatefulKey(boolean allowSharedStatefulKey) {
        this.allowSharedStatefulKey = allowSharedStatefulKey;
    }

    public double getStatefulKeyWarningThreshold() {
        return statefulKeyWarningThreshold;
    }

    /**
     * The warning threshold for stateful key exhaustion as a fraction of total signatures (0.0 to 1.0). When the
     * remaining signatures for a stateful key (XMSS, XMSSMT, LMS/HSS) drop to this fraction of the total capacity or
     * below, a WARN is logged on signing and the producer health check reports a warning. When remaining signatures
     * reach zero, an exception is thrown to prevent key reuse. Set to 0 to disable warnings.
     */
    public void setStatefulKeyWarningThreshold(double statefulKeyWarningThreshold) {
        if (statefulKeyWarningThreshold < 0.0 || statefulKeyWarningThreshold > 1.0) {
            throw new IllegalArgumentException(
                    "statefulKeyWarningThreshold must be between 0.0 and 1.0, but was: " + statefulKeyWarningThreshold);
        }
        this.statefulKeyWarningThreshold = statefulKeyWarningThreshold;
    }

    // *************************************************
    //
    // *************************************************

    public PQCConfiguration copy() {
        try {
            return (PQCConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
