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
package org.apache.camel.support.jsse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Loads PEM-encoded X.509 certificates and an optional unencrypted PKCS#8 private key into a {@link KeyStore}.
 * <p>
 * A certificate-only input creates trust entries. When a private key is present, the first certificate is treated as
 * the leaf certificate and the remaining certificates are treated as its chain, in the order supplied.
 * <p>
 * This class is package-private because PEM is one of the resource formats supported by {@link KeyStoreParameters}, not
 * a separate public JSSE configuration API.
 */
final class PemKeyStoreParser {

    static final String KEY_ALIAS = "camel";

    private static final Pattern PEM_BLOCK = Pattern.compile(
            "-----BEGIN ([A-Z0-9 ]+)-----\\s*(.*?)\\s*-----END \\1-----", Pattern.DOTALL);

    private PemKeyStoreParser() {
    }

    static void load(KeyStore keyStore, String pem, char[] storePassword) throws GeneralSecurityException, IOException {
        if (pem == null || pem.isBlank()) {
            throw new IOException("PEM keystore resource is empty");
        }

        Matcher matcher = PEM_BLOCK.matcher(pem);
        String remaining = PEM_BLOCK.matcher(pem).replaceAll("");
        if (!remaining.isBlank()) {
            throw new IOException("PEM resource contains content outside PEM blocks");
        }

        List<byte[]> certificateBytes = new ArrayList<>();
        byte[] privateKeyBytes = null;
        try {
            int blockCount = 0;
            while (matcher.find()) {
                blockCount++;
                String blockType = matcher.group(1);
                String encoded = matcher.group(2).replaceAll("\\s", "");
                byte[] decoded;
                try {
                    decoded = Base64.getDecoder().decode(encoded);
                } catch (IllegalArgumentException e) {
                    // Avoid echoing any PEM content in diagnostics: it may include private-key material.
                    throw new IOException("Invalid Base64 content in PEM block " + blockType);
                }

                if ("CERTIFICATE".equals(blockType)) {
                    certificateBytes.add(decoded);
                } else if ("PRIVATE KEY".equals(blockType)) {
                    if (privateKeyBytes != null) {
                        Arrays.fill(decoded, (byte) 0);
                        throw new IOException("PEM resource must contain at most one private key");
                    }
                    privateKeyBytes = decoded;
                } else if ("ENCRYPTED PRIVATE KEY".equals(blockType)) {
                    Arrays.fill(decoded, (byte) 0);
                    throw new IOException("Encrypted PKCS#8 PEM private keys are not supported by this resource format");
                } else {
                    Arrays.fill(decoded, (byte) 0);
                    throw new IOException(
                            "Unsupported PEM block type: " + blockType
                                          + ". Supported blocks are CERTIFICATE and PRIVATE KEY");
                }
            }

            if (blockCount == 0) {
                throw new IOException("PEM resource does not contain a supported PEM block");
            }
            if (certificateBytes.isEmpty()) {
                throw new IOException("PEM private-key material must include at least one X.509 certificate");
            }

            CertificateFactory certificateFactory = CertificateFactory.getInstance("X.509");
            List<X509Certificate> certificates = new ArrayList<>(certificateBytes.size());
            for (byte[] encoded : certificateBytes) {
                try (ByteArrayInputStream input = new ByteArrayInputStream(encoded)) {
                    Certificate certificate = certificateFactory.generateCertificate(input);
                    if (!(certificate instanceof X509Certificate x509Certificate)) {
                        throw new GeneralSecurityException("PEM certificate is not an X.509 certificate");
                    }
                    certificates.add(x509Certificate);
                }
            }

            PrivateKey privateKey = null;
            if (privateKeyBytes != null) {
                privateKey = createPrivateKey(privateKeyBytes);
                verifyPrivateKeyMatchesCertificate(privateKey, certificates.get(0));
                verifyCertificateChain(certificates);
            }

            keyStore.load(null, storePassword);
            if (privateKey != null) {
                Certificate[] chain = certificates.toArray(Certificate[]::new);
                // KeyStore implementations such as PKCS12 require a non-null protection password.
                char[] keyPassword = storePassword != null ? storePassword : new char[0];
                keyStore.setKeyEntry(KEY_ALIAS, privateKey, keyPassword, chain);
            } else {
                int index = 1;
                for (X509Certificate certificate : certificates) {
                    keyStore.setCertificateEntry("certificate-" + index++, certificate);
                }
            }
        } finally {
            if (privateKeyBytes != null) {
                Arrays.fill(privateKeyBytes, (byte) 0);
            }
            for (byte[] encoded : certificateBytes) {
                Arrays.fill(encoded, (byte) 0);
            }
        }
    }

    /**
     * Verify that the private key belongs to the first certificate (the leaf certificate). A KeyStore can accept a
     * mismatched key/certificate pair, but a TLS handshake using that entry will fail.
     */
    private static void verifyPrivateKeyMatchesCertificate(PrivateKey privateKey, X509Certificate certificate)
            throws GeneralSecurityException {
        List<String> signatureAlgorithms = switch (privateKey.getAlgorithm().toUpperCase(Locale.ROOT)) {
            case "RSA" -> List.of("SHA256withRSA");
            case "EC", "ECDSA" -> List.of("SHA256withECDSA");
            case "DSA" -> List.of("SHA256withDSA");
            case "ED25519" -> List.of("Ed25519");
            case "ED448" -> List.of("Ed448");
            case "EDDSA" -> List.of("Ed25519", "Ed448");
            default -> throw new GeneralSecurityException(
                    "Unsupported PEM private-key algorithm for key/certificate validation: "
                                                          + privateKey.getAlgorithm());
        };

        byte[] challenge = "Apache Camel PEM key and certificate validation".getBytes(StandardCharsets.US_ASCII);
        GeneralSecurityException lastFailure = null;
        try {
            for (String algorithm : signatureAlgorithms) {
                byte[] signed = null;
                try {
                    Signature signer = Signature.getInstance(algorithm);
                    signer.initSign(privateKey);
                    signer.update(challenge);
                    signed = signer.sign();

                    Signature verifier = Signature.getInstance(algorithm);
                    verifier.initVerify(certificate.getPublicKey());
                    verifier.update(challenge);
                    if (verifier.verify(signed)) {
                        return;
                    }
                } catch (GeneralSecurityException e) {
                    lastFailure = e;
                } finally {
                    if (signed != null) {
                        Arrays.fill(signed, (byte) 0);
                    }
                }
            }
        } finally {
            Arrays.fill(challenge, (byte) 0);
        }

        if (lastFailure != null) {
            throw new GeneralSecurityException(
                    "Unable to verify that the PEM private key matches the leaf X.509 certificate", lastFailure);
        }
        throw new GeneralSecurityException("PEM private key does not match the leaf X.509 certificate");
    }

    /**
     * Check the supplied certificate chain in leaf-to-issuer order. A root certificate may be omitted, as is common for
     * TLS certificate chains, but every supplied issuer must match and validate the preceding certificate.
     */
    private static void verifyCertificateChain(List<X509Certificate> certificates) throws GeneralSecurityException {
        for (int i = 0; i < certificates.size() - 1; i++) {
            X509Certificate certificate = certificates.get(i);
            X509Certificate issuer = certificates.get(i + 1);
            if (!certificate.getIssuerX500Principal().equals(issuer.getSubjectX500Principal())) {
                throw new GeneralSecurityException(
                        "PEM certificate chain is not ordered from the leaf certificate to its issuer");
            }
            if (issuer.getBasicConstraints() < 0) {
                throw new GeneralSecurityException("PEM certificate chain contains a non-CA issuer certificate");
            }
            boolean[] keyUsage = issuer.getKeyUsage();
            if (keyUsage != null && (keyUsage.length <= 5 || !keyUsage[5])) {
                throw new GeneralSecurityException("PEM issuer certificate does not permit certificate signing");
            }
            certificate.verify(issuer.getPublicKey());
        }
    }

    private static PrivateKey createPrivateKey(byte[] encoded) throws GeneralSecurityException {
        PKCS8EncodedKeySpec keySpec = new PKCS8EncodedKeySpec(encoded);
        GeneralSecurityException lastFailure = null;
        for (String algorithm : List.of("RSA", "EC", "DSA", "Ed25519", "Ed448")) {
            try {
                return KeyFactory.getInstance(algorithm).generatePrivate(keySpec);
            } catch (NoSuchAlgorithmException | InvalidKeySpecException e) {
                lastFailure = e;
            }
        }
        throw new GeneralSecurityException(
                "Unable to parse PEM private key as an unencrypted PKCS#8 RSA, EC, DSA, Ed25519 or Ed448 key",
                lastFailure);
    }
}
