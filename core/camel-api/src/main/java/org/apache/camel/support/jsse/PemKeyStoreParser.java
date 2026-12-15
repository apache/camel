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

import javax.crypto.Cipher;
import javax.crypto.EncryptedPrivateKeyInfo;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Loads PEM-encoded X.509 certificates and an optional PKCS#8, RSA PKCS#1 or EC SEC1 private key into a
 * {@link KeyStore}. Encrypted PKCS#8 keys are decrypted with the private-key password from
 * {@link KeyManagersParameters#getKeyPassword()}, falling back to the keystore password.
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

    static void load(KeyStore keyStore, String pem, char[] storePassword, char[] privateKeyPassword)
            throws GeneralSecurityException, IOException {
        if (pem == null || pem.isBlank()) {
            throw new IOException("PEM keystore resource is empty");
        }

        Matcher matcher = PEM_BLOCK.matcher(pem);
        List<byte[]> certificateBytes = new ArrayList<>();
        byte[] privateKeyBytes = null;
        String privateKeyType = null;
        try {
            int blockCount = 0;
            int previousEnd = 0;
            while (matcher.find()) {
                if (!pem.substring(previousEnd, matcher.start()).isBlank()) {
                    throw new IOException("PEM resource contains content outside PEM blocks");
                }
                previousEnd = matcher.end();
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
                } else if ("PRIVATE KEY".equals(blockType) || "ENCRYPTED PRIVATE KEY".equals(blockType)
                        || "RSA PRIVATE KEY".equals(blockType) || "EC PRIVATE KEY".equals(blockType)) {
                    if (privateKeyBytes != null) {
                        Arrays.fill(decoded, (byte) 0);
                        throw new IOException("PEM resource must contain at most one private key");
                    }
                    privateKeyBytes = decoded;
                    privateKeyType = blockType;
                } else {
                    Arrays.fill(decoded, (byte) 0);
                    throw new IOException(
                            "Unsupported PEM block type: " + blockType
                                          + ". Supported blocks are CERTIFICATE, PRIVATE KEY, ENCRYPTED PRIVATE KEY,"
                                          + " RSA PRIVATE KEY and EC PRIVATE KEY");
                }
            }

            if (blockCount == 0) {
                throw new IOException("PEM resource does not contain a supported PEM block");
            }
            if (!pem.substring(previousEnd).isBlank()) {
                throw new IOException("PEM resource contains content outside PEM blocks");
            }
            if (certificateBytes.isEmpty()) {
                throw new IOException(
                        privateKeyBytes != null
                                ? "PEM private-key material must include at least one X.509 certificate"
                                : "PEM resource does not contain any X.509 certificates");
            }

            CertificateFactory certificateFactory = CertificateFactory.getInstance("X.509");
            List<X509Certificate> certificates = new ArrayList<>(certificateBytes.size());
            for (byte[] encoded : certificateBytes) {
                try (ByteArrayInputStream input = new ByteArrayInputStream(encoded)) {
                    Certificate certificate = certificateFactory.generateCertificate(input);
                    if (!(certificate instanceof X509Certificate x509Certificate)) {
                        throw new GeneralSecurityException("PEM certificate is not an X.509 certificate");
                    }
                    // Match KeyStore.load behavior: certificate validity is evaluated by the TLS implementation
                    // during the handshake, not while loading a trust store.
                    certificates.add(x509Certificate);
                }
            }

            PrivateKey privateKey = null;
            if (privateKeyBytes != null) {
                char[] effectivePrivateKeyPassword = privateKeyPassword != null ? privateKeyPassword : storePassword;
                privateKey = createPrivateKey(privateKeyBytes, privateKeyType, effectivePrivateKeyPassword);
                verifyPrivateKeyMatchesCertificate(privateKey, certificates.get(0));
                verifyCertificateChain(certificates);
            }

            keyStore.load(null, storePassword);
            if (privateKey != null) {
                Certificate[] chain = certificates.toArray(Certificate[]::new);
                // Keep the entry password independent from the keystore password where the provider supports it.
                char[] keyPassword = privateKeyPassword != null ? privateKeyPassword
                        : storePassword != null ? storePassword : new char[0];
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

    private static PrivateKey createPrivateKey(byte[] encoded, String blockType, char[] password)
            throws GeneralSecurityException, IOException {
        byte[] pkcs8;
        switch (blockType) {
            case "PRIVATE KEY" -> pkcs8 = encoded;
            case "ENCRYPTED PRIVATE KEY" -> pkcs8 = decryptEncryptedPrivateKey(encoded, password);
            case "RSA PRIVATE KEY" -> pkcs8 = wrapRsaPrivateKey(encoded);
            case "EC PRIVATE KEY" -> pkcs8 = wrapEcPrivateKey(encoded);
            default -> throw new GeneralSecurityException("Unsupported PEM private-key block type: " + blockType);
        }
        try {
            return createPrivateKeyFromPkcs8(pkcs8);
        } finally {
            if (pkcs8 != encoded) {
                Arrays.fill(pkcs8, (byte) 0);
            }
        }
    }

    private static byte[] decryptEncryptedPrivateKey(byte[] encoded, char[] password)
            throws GeneralSecurityException, IOException {
        if (password == null || password.length == 0) {
            throw new GeneralSecurityException(
                    "Encrypted PEM PKCS#8 private key requires a key password");
        }
        EncryptedPrivateKeyInfo encrypted = new EncryptedPrivateKeyInfo(encoded);
        PBEKeySpec passwordSpec = new PBEKeySpec(password);
        try {
            String algorithm = encrypted.getAlgName();
            SecretKeyFactory keyFactory = SecretKeyFactory.getInstance(algorithm);
            SecretKey secretKey = keyFactory.generateSecret(passwordSpec);
            Cipher cipher = Cipher.getInstance(algorithm);
            cipher.init(Cipher.DECRYPT_MODE, secretKey, encrypted.getAlgParameters());
            return cipher.doFinal(encrypted.getEncryptedData());
        } catch (GeneralSecurityException e) {
            throw new GeneralSecurityException(
                    "Unable to decrypt PEM PKCS#8 private key; check the private-key password and JCA providers",
                    e);
        } finally {
            passwordSpec.clearPassword();
        }
    }

    private static PrivateKey createPrivateKeyFromPkcs8(byte[] encoded) throws GeneralSecurityException {
        // PKCS8EncodedKeySpec defensively copies its input. The JDK does not expose a way to clear that internal copy;
        // the temporary input buffer is still cleared by the caller as soon as key construction completes.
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
                "Unable to parse PEM private key as PKCS#8 RSA, EC, DSA, Ed25519 or Ed448 key", lastFailure);
    }

    private static byte[] wrapRsaPrivateKey(byte[] encoded) {
        byte[] rsaEncryptionOid = { 0x06, 0x09, 0x2a, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xf7, 0x0d, 0x01, 0x01, 0x01 };
        byte[] algorithmIdentifier = encodeDerSequence(rsaEncryptionOid, new byte[] { 0x05, 0x00 });
        byte[] privateKeyOctets = encodeDerValue(0x04, encoded);
        try {
            return encodeDerSequence(encodeDerValue(0x02, new byte[] { 0x00 }), algorithmIdentifier, privateKeyOctets);
        } finally {
            Arrays.fill(privateKeyOctets, (byte) 0);
        }
    }

    private static byte[] wrapEcPrivateKey(byte[] encoded) throws IOException {
        byte[] curveParameters = extractEcParameters(encoded);
        byte[] ecPublicKeyOid = { 0x06, 0x07, 0x2a, (byte) 0x86, 0x48, (byte) 0xce, 0x3d, 0x02, 0x01 };
        byte[] algorithmIdentifier = encodeDerSequence(ecPublicKeyOid, curveParameters);
        byte[] privateKeyOctets = encodeDerValue(0x04, encoded);
        try {
            return encodeDerSequence(encodeDerValue(0x02, new byte[] { 0x00 }), algorithmIdentifier, privateKeyOctets);
        } finally {
            Arrays.fill(curveParameters, (byte) 0);
            Arrays.fill(privateKeyOctets, (byte) 0);
        }
    }

    private static byte[] extractEcParameters(byte[] encoded) throws IOException {
        DerElement root = readDerElement(encoded, 0);
        if (root.tag != 0x30 || root.end != encoded.length) {
            throw new IOException("Invalid SEC1 EC private-key structure");
        }
        int offset = root.contentStart;
        while (offset < root.end) {
            DerElement element = readDerElement(encoded, offset);
            if (element.end > root.end) {
                throw new IOException("Invalid SEC1 EC private-key structure");
            }
            if (element.tag == 0xa0) {
                DerElement parameters = readDerElement(encoded, element.contentStart);
                if (parameters.end != element.end || parameters.tag != 0x06) {
                    throw new IOException("SEC1 EC private key must contain named-curve parameters");
                }
                return Arrays.copyOfRange(encoded, parameters.start, parameters.end);
            }
            offset = element.end;
        }
        throw new IOException("SEC1 EC private key must include named-curve parameters");
    }

    private record DerElement(int tag, int start, int contentStart, int end) {
    }

    private static DerElement readDerElement(byte[] encoded, int start) throws IOException {
        if (start < 0 || start >= encoded.length) {
            throw new IOException("Truncated DER data in PEM private key");
        }
        int tag = encoded[start] & 0xff;
        if ((tag & 0x1f) == 0x1f) {
            throw new IOException("Unsupported high-tag-number DER value in PEM private key");
        }
        int offset = start + 1;
        if (offset >= encoded.length) {
            throw new IOException("Truncated DER length in PEM private key");
        }
        int firstLength = encoded[offset++] & 0xff;
        long length;
        if ((firstLength & 0x80) == 0) {
            length = firstLength;
        } else {
            int lengthBytes = firstLength & 0x7f;
            if (lengthBytes == 0 || lengthBytes > 4 || offset + lengthBytes > encoded.length
                    || encoded[offset] == 0) {
                throw new IOException("Invalid DER length in PEM private key");
            }
            length = 0;
            for (int i = 0; i < lengthBytes; i++) {
                length = (length << 8) | (encoded[offset++] & 0xff);
            }
            if (length < 128 || length > Integer.MAX_VALUE) {
                throw new IOException("Non-canonical or oversized DER length in PEM private key");
            }
        }
        if (length > encoded.length - offset) {
            throw new IOException("Truncated DER value in PEM private key");
        }
        return new DerElement(tag, start, offset, offset + (int) length);
    }

    private static byte[] encodeDerSequence(byte[]... values) {
        byte[] content = concatenate(values);
        try {
            return encodeDerValue(0x30, content);
        } finally {
            Arrays.fill(content, (byte) 0);
        }
    }

    private static byte[] encodeDerValue(int tag, byte[] value) {
        int length = value.length;
        int lengthBytes = 0;
        if (length >= 128) {
            for (int remaining = length; remaining != 0; remaining >>>= 8) {
                lengthBytes++;
            }
        }
        int headerLength = length < 128 ? 2 : 2 + lengthBytes;
        byte[] encoded = new byte[Math.addExact(headerLength, length)];
        int offset = 0;
        encoded[offset++] = (byte) tag;
        if (length < 128) {
            encoded[offset++] = (byte) length;
        } else {
            encoded[offset++] = (byte) (0x80 | lengthBytes);
            for (int shift = (lengthBytes - 1) * 8; shift >= 0; shift -= 8) {
                encoded[offset++] = (byte) (length >>> shift);
            }
        }
        System.arraycopy(value, 0, encoded, offset, length);
        return encoded;
    }

    private static byte[] concatenate(byte[]... values) {
        int length = 0;
        for (byte[] value : values) {
            length = Math.addExact(length, value.length);
        }
        byte[] result = new byte[length];
        int offset = 0;
        for (byte[] value : values) {
            System.arraycopy(value, 0, result, offset, value.length);
            offset += value.length;
        }
        return result;
    }
}
