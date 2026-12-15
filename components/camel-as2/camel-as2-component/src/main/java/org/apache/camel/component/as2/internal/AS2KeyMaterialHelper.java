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
package org.apache.camel.component.as2.internal;

import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.Collection;
import java.util.Collections;

import org.apache.camel.CamelContext;
import org.apache.camel.component.as2.AS2Configuration;
import org.apache.camel.support.ResourceHelper;

/**
 * Sets the keys and certificates of an AS2 configuration from its keystore, truststore and certificate resource
 * options, so that they can be configured as text (in YAML, XML, properties and tooling) and not only as Java objects.
 * <p>
 * A key or certificate option that is set already takes precedence and is kept.
 */
public final class AS2KeyMaterialHelper {

    private AS2KeyMaterialHelper() {
    }

    public static void resolveKeyMaterial(CamelContext context, AS2Configuration configuration) {
        resolveOwnKeys(context, configuration);
        resolvePartnerCertificates(context, configuration);
    }

    private static void resolveOwnKeys(CamelContext context, AS2Configuration configuration) {
        String signingAlias = configuration.getSigningKeyAlias();
        String decryptingAlias = configuration.getDecryptingKeyAlias() != null
                ? configuration.getDecryptingKeyAlias() : signingAlias;
        if (configuration.getKeyStore() == null) {
            if (signingAlias != null || decryptingAlias != null) {
                throw new IllegalArgumentException("signingKeyAlias and decryptingKeyAlias need the keyStore option");
            }
            return;
        }
        if (signingAlias == null && decryptingAlias == null) {
            throw new IllegalArgumentException(
                    "The keyStore option needs signingKeyAlias or decryptingKeyAlias to choose its key entry");
        }

        KeyStore keyStore = loadKeyStore(context, "keyStore", configuration.getKeyStore(), configuration.getKeyStoreType(),
                configuration.getKeyStorePassword());
        String keyPassword = configuration.getKeyPassword() != null
                ? configuration.getKeyPassword() : configuration.getKeyStorePassword();

        if (signingAlias != null) {
            if (configuration.getSigningPrivateKey() == null) {
                configuration.setSigningPrivateKey(privateKey(keyStore, "signingKeyAlias", signingAlias, keyPassword));
            }
            if (configuration.getSigningCertificateChain() == null) {
                configuration.setSigningCertificateChain(
                        certificateChain(keyStore, "keyStore", "signingKeyAlias", signingAlias));
            }
        }
        if (decryptingAlias != null && configuration.getDecryptingPrivateKey() == null) {
            String option = configuration.getDecryptingKeyAlias() != null ? "decryptingKeyAlias" : "signingKeyAlias";
            configuration.setDecryptingPrivateKey(privateKey(keyStore, option, decryptingAlias, keyPassword));
        }
    }

    private static void resolvePartnerCertificates(CamelContext context, AS2Configuration configuration) {
        String encryptingAlias = configuration.getEncryptingCertificateAlias();
        String validateAlias = configuration.getValidateSigningCertificateAlias();
        checkNotBoth(encryptingAlias, configuration.getEncryptingCertificateResource(),
                "encryptingCertificateAlias", "encryptingCertificateResource");
        checkNotBoth(validateAlias, configuration.getValidateSigningCertificateResource(),
                "validateSigningCertificateAlias", "validateSigningCertificateResource");

        KeyStore trustStore = null;
        if (configuration.getTrustStore() != null) {
            trustStore = loadKeyStore(context, "trustStore", configuration.getTrustStore(), configuration.getTrustStoreType(),
                    configuration.getTrustStorePassword());
        } else if (encryptingAlias != null || validateAlias != null) {
            throw new IllegalArgumentException(
                    "encryptingCertificateAlias and validateSigningCertificateAlias need the trustStore option");
        }

        if (configuration.getEncryptingCertificateChain() == null) {
            if (encryptingAlias != null) {
                configuration.setEncryptingCertificateChain(
                        certificateChain(trustStore, "trustStore", "encryptingCertificateAlias", encryptingAlias));
            } else if (configuration.getEncryptingCertificateResource() != null) {
                configuration.setEncryptingCertificateChain(loadCertificates(context, "encryptingCertificateResource",
                        configuration.getEncryptingCertificateResource()));
            }
        }
        if (configuration.getValidateSigningCertificateChain() == null) {
            if (validateAlias != null) {
                configuration.setValidateSigningCertificateChain(
                        certificateChain(trustStore, "trustStore", "validateSigningCertificateAlias", validateAlias));
            } else if (configuration.getValidateSigningCertificateResource() != null) {
                configuration.setValidateSigningCertificateChain(loadCertificates(context,
                        "validateSigningCertificateResource", configuration.getValidateSigningCertificateResource()));
            }
        }
    }

    private static void checkNotBoth(String alias, String resource, String aliasOption, String resourceOption) {
        if (alias != null && resource != null) {
            throw new IllegalArgumentException("Set either " + aliasOption + " or " + resourceOption + ", not both");
        }
    }

    private static KeyStore loadKeyStore(
            CamelContext context, String option, String resource, String type, String password) {
        try (InputStream is = ResourceHelper.resolveMandatoryResourceAsInputStream(context, resource)) {
            KeyStore keyStore = KeyStore.getInstance(type != null ? type : "PKCS12");
            keyStore.load(is, password != null ? password.toCharArray() : null);
            return keyStore;
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalArgumentException("Cannot load the " + option + " " + resource + ": " + e.getMessage(), e);
        }
    }

    private static PrivateKey privateKey(KeyStore keyStore, String option, String alias, String password) {
        Key key;
        try {
            key = keyStore.getKey(alias, password != null ? password.toCharArray() : null);
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException(
                    "Cannot read the private key " + alias + " (" + option + ") of the keyStore: " + e.getMessage(), e);
        }
        if (key instanceof PrivateKey privateKey) {
            return privateKey;
        }
        throw new IllegalArgumentException(
                "The keyStore has no private key entry " + alias + " (" + option + "). Its entries are: "
                                           + aliases(keyStore));
    }

    private static Certificate[] certificateChain(KeyStore keyStore, String store, String option, String alias) {
        try {
            Certificate[] chain = keyStore.getCertificateChain(alias);
            if (chain != null && chain.length > 0) {
                return chain;
            }
            Certificate certificate = keyStore.getCertificate(alias);
            if (certificate != null) {
                return new Certificate[] { certificate };
            }
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException(
                    "Cannot read the certificate " + alias + " (" + option + ") of the " + store + ": " + e.getMessage(), e);
        }
        throw new IllegalArgumentException(
                "The " + store + " has no certificate " + alias + " (" + option + "). Its entries are: " + aliases(keyStore));
    }

    private static Certificate[] loadCertificates(CamelContext context, String option, String resource) {
        Collection<? extends Certificate> certificates;
        try (InputStream is = ResourceHelper.resolveMandatoryResourceAsInputStream(context, resource)) {
            certificates = CertificateFactory.getInstance("X.509").generateCertificates(is);
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalArgumentException(
                    "Cannot load the certificates of " + option + " " + resource + ": " + e.getMessage(), e);
        }
        if (certificates.isEmpty()) {
            throw new IllegalArgumentException("The " + option + " " + resource + " has no certificate");
        }
        return certificates.toArray(new Certificate[0]);
    }

    private static String aliases(KeyStore keyStore) {
        try {
            return String.join(", ", Collections.list(keyStore.aliases()));
        } catch (GeneralSecurityException e) {
            return "(unknown)";
        }
    }
}
