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

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.Security;

import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A representation of configuration options for creating and loading {@link KeyManager} instance(s).
 */
public class KeyManagersParameters extends JsseParameters {

    private static final Logger LOG = LoggerFactory.getLogger(KeyManagersParameters.class);

    protected @Nullable KeyStoreParameters keyStore;
    protected @Nullable String keyPassword;
    protected @Nullable String provider;
    protected @Nullable String algorithm;
    protected @Nullable KeyManager keyManager;

    /**
     * Creates {@link KeyManager}s based on this instance's configuration and the {@code KeyStore} produced by the
     * configuration returned from {@link #getKeyStore()}. The {@code KeyManager}s are produced from a factory created
     * by using the provider and algorithm identifiers returned by {@link #getProvider()} and {@link #getAlgorithm()},
     * respectively. If either of these methods returns null, the default JSSE value is used instead.
     * <p>
     * If an existing {@code KeyManager} is set with {@link #setKeyManager(KeyManager)}, it is returned instead, and the
     * key store, key password, provider and algorithm are not used. The cert alias of {@link SSLContextParameters}, if
     * set, still applies to an {@code X509KeyManager}.
     *
     * @return                          the initialized {@code KeyManager}s
     * @throws GeneralSecurityException if there is an error creating the {@code KeyManager}s or in creating the
     *                                  {@code KeyStore}
     * @throws IOException              if there is an error loading the {@code KeyStore}
     *
     * @see                             KeyStoreParameters#createKeyStore()
     */
    public KeyManager[] createKeyManagers() throws GeneralSecurityException, IOException {
        if (keyManager != null) {
            if (keyStore != null || keyPassword != null || provider != null || algorithm != null) {
                LOG.debug("Using the existing KeyManager [{}]: the keyStore, keyPassword, provider and algorithm"
                          + " of KeyManagersParameters [{}] are not used.",
                        keyManager, this);
            }
            return new KeyManager[] { keyManager };
        }

        LOG.trace("Creating KeyManager[] from KeyManagersParameters [{}].", this);
        KeyManager[] keyManagers;

        String kmfAlgorithm = this.parsePropertyValue(this.getAlgorithm());
        if (kmfAlgorithm == null) {
            kmfAlgorithm = KeyManagerFactory.getDefaultAlgorithm();
        }

        KeyManagerFactory kmf;
        if (this.getProvider() == null) {
            kmf = KeyManagerFactory.getInstance(kmfAlgorithm);
        } else {
            kmf = KeyManagerFactory.getInstance(kmfAlgorithm, this.parsePropertyValue(this.getProvider()));
        }

        LOG.debug("KeyManagerFactory [{}], initialized from [{}], is using provider [{}] and algorithm [{}].",
                kmf, this, kmf.getProvider(), kmf.getAlgorithm());

        char[] kmfPassword = null;
        if (this.getKeyPassword() != null) {
            String resolvedPassword = this.parsePropertyValue(this.getKeyPassword());
            kmfPassword = resolvedPassword != null ? resolvedPassword.toCharArray() : this.getKeyPassword().toCharArray();
        } else if (this.getKeyStore() != null && this.getKeyStore().getPassword() != null) {
            // Backwards-compatible fallback: when keyPassword is omitted, use the keystore password for
            // private-key entries. An explicit keyPassword always wins and may be different.
            String storePassword = this.parsePropertyValue(this.getKeyStore().getPassword());
            kmfPassword = storePassword != null
                    ? storePassword.toCharArray()
                    : this.getKeyStore().getPassword().toCharArray();
        }

        KeyStore ks = this.getKeyStore() == null ? null : this.getKeyStore().createKeyStore(kmfPassword);

        kmf.init(ks, kmfPassword);
        keyManagers = kmf.getKeyManagers();

        LOG.debug("KeyManager[] [{}], initialized from KeyManagerFactory [{}].", keyManagers, kmf);

        return keyManagers;
    }

    public @Nullable KeyStoreParameters getKeyStore() {
        return keyStore;
    }

    /**
     * The key store configuration used to create the {@link KeyStore} that the {@link KeyManager}s produced by this
     * object's configuration expose.
     *
     * @param value the configuration to use
     */
    public void setKeyStore(@Nullable KeyStoreParameters value) {
        this.keyStore = value;
    }

    public @Nullable String getKeyPassword() {
        return keyPassword;
    }

    /**
     * The password for recovering private keys in the key store. For PEM material this password is also used to decrypt
     * an encrypted PKCS#8 private key. It is independent of {@link KeyStoreParameters#getPassword()}; when omitted, the
     * keystore password is used as a compatibility fallback.
     *
     * @param value the value to use
     */
    public void setKeyPassword(@Nullable String value) {
        this.keyPassword = value;
    }

    public @Nullable String getProvider() {
        return provider;
    }

    /**
     * The provider identifier for the {@link KeyManagerFactory} used to create the {@link KeyManager}s represented by
     * this object's configuration.
     *
     * @param value the desired provider identifier or {@code null} to use the highest priority provider implementing
     *              the algorithm
     *
     * @see         Security#getProviders()
     */
    public void setProvider(@Nullable String value) {
        this.provider = value;
    }

    public @Nullable String getAlgorithm() {
        return algorithm;
    }

    /**
     * The algorithm name for the {@link KeyManagerFactory} used to create the {@link KeyManager}s represented by this
     * object's configuration. See the
     *
     * See https://docs.oracle.com/en/java/javase/21/docs/specs/security/standard-names.html
     *
     * @param value the desired algorithm or {@code null} to use default
     * @see         KeyManagerFactory#getDefaultAlgorithm()
     */
    public void setAlgorithm(@Nullable String value) {
        this.algorithm = value;
    }

    /**
     * The existing key manager to use instead of creating one with a {@link KeyManagerFactory}.
     *
     * @since 4.24
     */
    public @Nullable KeyManager getKeyManager() {
        return keyManager;
    }

    /**
     * To use an existing configured key manager instead of using {@link KeyManagerFactory} to get the
     * {@link KeyManager}. When set, the key store, key password, provider and algorithm are not used. The cert alias of
     * {@link SSLContextParameters}, if set, still applies to an {@code X509KeyManager}.
     *
     * @param keyManager the key manager to use. Vert.x based components and the cert alias require an
     *                   {@code X509KeyManager}
     * @since            4.24
     */
    public void setKeyManager(@Nullable KeyManager keyManager) {
        this.keyManager = keyManager;
    }

    @Override
    public String toString() {
        StringBuilder builder = new StringBuilder();
        builder.append("KeyManagersParameters[");
        if (keyManager != null) {
            builder.append("keyManager=");
            builder.append(keyManager);
            builder.append(", ");
        }
        builder.append("keyStore=");
        builder.append(keyStore);
        builder.append(", keyPassword=");
        builder.append("********");
        builder.append(", provider=");
        builder.append(provider);
        builder.append(", algorithm=");
        builder.append(algorithm);
        builder.append("]");
        return builder.toString();
    }
}
