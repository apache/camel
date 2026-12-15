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

import org.apache.camel.spi.Metadata;

/**
 * Constants used in PQC module
 */
public interface PQCConstants {
    /**
     * The operation we want to perform. It must be one the endpoint holds the key material for: an override crossing
     * between the signature and the key encapsulation operations is rejected
     */
    @Metadata(description = "The operation we want to perform. It must be one the endpoint holds the key material for:"
                            + " an override crossing between the signature and the key encapsulation operations is rejected",
              javaType = "org.apache.camel.component.pqc.PQCOperations")
    String OPERATION = "CamelPQCOperation";

    /**
     * The signature of the message body: set by sign, read by verify.
     */
    @Metadata(description = "The signature of the message body: set by sign, read by verify.", javaType = "byte[]")
    String SIGNATURE = "CamelPQCSignature";

    /**
     * Whether the signature matches the message body: set by verify and hybridVerify.
     */
    @Metadata(description = "Whether the signature matches the message body: set by verify and hybridVerify.",
              javaType = "Boolean")
    String VERIFY = "CamelPQCVerification";

    /**
     * The secret key extracted by extractSecretKeyFromEncapsulation or hybridExtractSecretKeyFromEncapsulation, when
     * storeExtractedSecretKeyAsHeader is enabled.
     */
    @Metadata(description = "The secret key extracted by extractSecretKeyFromEncapsulation or"
                            + " hybridExtractSecretKeyFromEncapsulation, when storeExtractedSecretKeyAsHeader is enabled.",
              javaType = "javax.crypto.SecretKey")
    String SECRET_KEY = "CamelPQCSecretKey";

    /**
     * The number of signatures left in the stateful key (XMSS, XMSSMT, LMS/HSS) of the endpoint: set by
     * getRemainingSignatures.
     */
    @Metadata(description = "The number of signatures left in the stateful key (XMSS, XMSSMT, LMS/HSS) of the endpoint:"
                            + " set by getRemainingSignatures.",
              javaType = "Long")
    String REMAINING_SIGNATURES = "CamelPQCRemainingSignatures";

    /**
     * The state of the stateful key of the endpoint (algorithm, index and remaining signatures): set by getKeyState.
     */
    @Metadata(description = "The state of the stateful key of the endpoint (algorithm, index and remaining signatures):"
                            + " set by getKeyState.",
              javaType = "org.apache.camel.component.pqc.stateful.StatefulKeyState")
    String KEY_STATE = "CamelPQCKeyState";

    /**
     * The ID of the key in the keyLifecycleManager. Required by generateKeyPair, rotateKey (the key to rotate),
     * getKeyMetadata, expireKey, revokeKey and deleteKeyState. With the signing operations it names the key whose usage
     * is recorded. With exportKey it names the key to export; without it the endpoint key pair is exported, so it is
     * required when the endpoint has none. It selects a stored key, so never set it from untrusted input.
     */
    @Metadata(description = "The ID of the key in the keyLifecycleManager. Required by generateKeyPair, rotateKey (the key"
                            + " to rotate), getKeyMetadata, expireKey, revokeKey and deleteKeyState. With the signing"
                            + " operations it names the key whose usage is recorded. With exportKey it names the key to"
                            + " export; without it the endpoint key pair is exported, so it is required when the"
                            + " endpoint has none. It selects a stored key, so never set it from untrusted input.",
              javaType = "String")
    String KEY_ID = "CamelPQCKeyId";

    /**
     * The key ID of the new key, for the rotateKey operation. Required by that operation, which rotates the key held
     * under CamelPQCKeyId into this one.
     */
    @Metadata(description = "The key ID of the new key, for the rotateKey operation. Required by that operation,"
                            + " which rotates the key held under CamelPQCKeyId into this one.",
              javaType = "String")
    String NEW_KEY_ID = "CamelPQCNewKeyId";

    /**
     * The key pair returned by generateKeyPair, importKey and rotateKey.
     */
    @Metadata(description = "The key pair returned by generateKeyPair, importKey and rotateKey.",
              javaType = "java.security.KeyPair")
    String KEY_PAIR = "CamelPQCKeyPair";

    /**
     * The format of the key for exportKey and importKey: PEM, DER, PKCS8 or X509. Defaults to DER.
     */
    @Metadata(description = "The format of the key for exportKey and importKey: PEM, DER, PKCS8 or X509. Defaults to DER.",
              javaType = "String")
    String KEY_FORMAT = "CamelPQCKeyFormat";

    /**
     * The key exported by exportKey: the public key of the key named in CamelPQCKeyId, or of the endpoint key pair when
     * that header is not set, also with its private key when CamelPQCIncludePrivate is true.
     */
    @Metadata(description = "The key exported by exportKey: the public key of the key named in CamelPQCKeyId, or of the"
                            + " endpoint key pair when that header is not set, also with its private key when"
                            + " CamelPQCIncludePrivate is true.",
              javaType = "byte[]")
    String EXPORTED_KEY = "CamelPQCExportedKey";

    /**
     * The metadata of the key named in CamelPQCKeyId: set by getKeyMetadata.
     */
    @Metadata(description = "The metadata of the key named in CamelPQCKeyId: set by getKeyMetadata.",
              javaType = "org.apache.camel.component.pqc.lifecycle.KeyMetadata")
    String KEY_METADATA = "CamelPQCKeyMetadata";

    /**
     * The metadata of all the keys of the keyLifecycleManager: set by listKeys.
     */
    @Metadata(description = "The metadata of all the keys of the keyLifecycleManager: set by listKeys.",
              javaType = "java.util.List")
    String KEY_LIST = "CamelPQCKeyList";

    /**
     * The algorithm of the key, such as MLDSA or MLKEM (a signatureAlgorithm or keyEncapsulationAlgorithm value).
     * Required by generateKeyPair, importKey and rotateKey.
     */
    @Metadata(description = "The algorithm of the key, such as MLDSA or MLKEM (a signatureAlgorithm or"
                            + " keyEncapsulationAlgorithm value). Required by generateKeyPair, importKey and rotateKey.",
              javaType = "String")
    String ALGORITHM = "CamelPQCAlgorithm";

    /**
     * Whether exportKey exports the private key too. Defaults to false. Never set it from untrusted input.
     */
    @Metadata(description = "Whether exportKey exports the private key too. Defaults to false. Never set it from"
                            + " untrusted input.",
              javaType = "Boolean")
    String INCLUDE_PRIVATE = "CamelPQCIncludePrivate";

    /**
     * The reason that revokeKey records with the revoked key.
     */
    @Metadata(description = "The reason that revokeKey records with the revoked key.", javaType = "String")
    String REVOCATION_REASON = "CamelPQCRevocationReason";

    // Hybrid cryptography headers
    /**
     * The hybrid signature, which holds both the classical and the PQC signature: set by hybridSign, read by
     * hybridVerify.
     */
    @Metadata(description = "The hybrid signature, which holds both the classical and the PQC signature: set by"
                            + " hybridSign, read by hybridVerify.",
              javaType = "byte[]")
    String HYBRID_SIGNATURE = "CamelPQCHybridSignature";

    /**
     * The classical signature component of a hybrid signature
     */
    @Metadata(description = "The classical signature component of a hybrid signature", javaType = "byte[]")
    String CLASSICAL_SIGNATURE = "CamelPQCClassicalSignature";

    /**
     * The PQC signature component of a hybrid signature
     */
    @Metadata(description = "The PQC signature component of a hybrid signature", javaType = "byte[]")
    String PQC_SIGNATURE = "CamelPQCPqcSignature";

    /**
     * The classical encapsulation component of a hybrid KEM
     */
    @Metadata(description = "The classical encapsulation component of a hybrid KEM", javaType = "byte[]")
    String CLASSICAL_ENCAPSULATION = "CamelPQCClassicalEncapsulation";

    /**
     * The PQC encapsulation component of a hybrid KEM
     */
    @Metadata(description = "The PQC encapsulation component of a hybrid KEM", javaType = "byte[]")
    String PQC_ENCAPSULATION = "CamelPQCPqcEncapsulation";

    /**
     * The secret key combined from the classical and the PQC shared secrets: set by
     * hybridGenerateSecretKeyEncapsulation and hybridExtractSecretKeyEncapsulation, read by
     * hybridExtractSecretKeyFromEncapsulation, which falls back to the message body.
     */
    @Metadata(description = "The secret key combined from the classical and the PQC shared secrets: set by"
                            + " hybridGenerateSecretKeyEncapsulation and hybridExtractSecretKeyEncapsulation, read by"
                            + " hybridExtractSecretKeyFromEncapsulation, which falls back to the message body.",
              javaType = "javax.crypto.SecretKey")
    String HYBRID_SECRET_KEY = "CamelPQCHybridSecretKey";

    /**
     * The hybrid encapsulation, which holds both the classical and the PQC encapsulation: set by
     * hybridGenerateSecretKeyEncapsulation, read by hybridExtractSecretKeyEncapsulation.
     */
    @Metadata(description = "The hybrid encapsulation, which holds both the classical and the PQC encapsulation: set by"
                            + " hybridGenerateSecretKeyEncapsulation, read by hybridExtractSecretKeyEncapsulation.",
              javaType = "byte[]")
    String HYBRID_ENCAPSULATION = "CamelPQCHybridEncapsulation";

    /**
     * The verification result of hybrid signature (both must pass)
     */
    @Metadata(description = "The verification result of hybrid signature (both must pass)", javaType = "Boolean")
    String HYBRID_VERIFY = "CamelPQCHybridVerification";
}
