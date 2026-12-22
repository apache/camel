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
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.Security;
import java.util.Arrays;
import java.util.Base64;
import java.util.Enumeration;
import java.util.LinkedList;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A representation of configuration options for creating and loading a {@link KeyStore} instance. A resource beginning
 * with {@code pem:} is parsed as PEM material and loaded into an in-memory key store. PEM input may contain X.509
 * certificates and a PKCS#8, RSA PKCS#1 or EC SEC1 private key. Encrypted PKCS#8 material uses
 * {@link KeyManagersParameters#getKeyPassword()} when provided, otherwise this configuration's password.
 */
public class KeyStoreParameters extends JsseParameters {

    private static final Logger LOG = LoggerFactory.getLogger(KeyStoreParameters.class);

    private static final String BASE64_RESOURCE_PREFIX = "base64:";
    private static final String PEM_RESOURCE_PREFIX = "pem:";
    private static final String PEM_BASE64_RESOURCE_PREFIX = "pem-base64:";

    protected @Nullable String type;
    protected @Nullable String password;
    protected @Nullable String provider;
    protected @Nullable KeyStore keyStore;
    protected @Nullable String resource;

    public @Nullable String getType() {
        return type;
    }

    /**
     * The type of the key store to create and load.
     *
     * See https://docs.oracle.com/en/java/javase/21/docs/specs/security/standard-names.html
     */
    public void setType(@Nullable String value) {
        this.type = value;
    }

    public @Nullable String getPassword() {
        return password;
    }

    /**
     * The password for reading/opening/verifying the key store. For a {@code pem:} resource, this is the fallback
     * password for the in-memory key entry and an {@code ENCRYPTED PRIVATE KEY} block when
     * {@link KeyManagersParameters#getKeyPassword()} is not set.
     */
    public void setPassword(@Nullable String value) {
        this.password = value;
    }

    public @Nullable String getProvider() {
        return provider;
    }

    /**
     * The provider identifier for instantiating the key store.
     *
     * @see Security#getProviders()
     */
    public void setProvider(@Nullable String value) {
        this.provider = value;
    }

    public @Nullable String getResource() {
        return resource;
    }

    /**
     * The keystore to load.
     *
     * The keystore is by default loaded from classpath. If you must load from file system, then use file: as prefix.
     *
     * file:nameOfFile (to refer to the file system) classpath:nameOfFile (to refer to the classpath; default) http:uri
     * (to load the resource using HTTP) ref:nameOfBean (to lookup an existing KeyStore instance from the registry, for
     * example for testing and development). A resource beginning with {@code base64:} is decoded and loaded directly
     * from memory. This is useful when the keystore is stored as Base64-encoded secret content and referenced through a
     * Camel property placeholder. A {@code pem-base64:} resource decodes a Base64-encoded PEM document, while
     * {@code pem:} accepts the PEM document directly. Camel Vault property functions resolve values as strings; native
     * binary secret values are not supported by that path and must be Base64-encoded. Use {@code base64:} for binary
     * JKS/PKCS12 content and {@code pem-base64:} for Base64-encoded PEM content.
     */
    public void setResource(@Nullable String value) {
        this.resource = value;
    }

    /**
     * To use an existing KeyStore instead of loading. You must also set password so this keystore can be used.
     */
    public void setKeyStore(@Nullable KeyStore keyStore) {
        this.keyStore = keyStore;
    }

    /**
     * Creates a {@link KeyStore} instance based off of the configuration state of this instance. If {@link #getType()}
     * returns {@code null}, the default key store type is loaded, otherwise the type will be of that specified.
     * <p>
     * The created instance will always be loaded, but if the type requires an input stream and {@link #getResource()}
     * returns {@code null}, the instance will be empty. The resource, if not {@code null}, is loaded with the
     * {@code ResourceLoader} of the Camel context: a resource without a prefix (such as {@code file:},
     * {@code classpath:} or {@code http:}) is loaded from the class path, and from the file system when it is not found
     * on the class path. An exception is thrown if the resource cannot be resolved to a readable input stream.
     *
     * @return                          a configured and loaded key store
     * @throws GeneralSecurityException if there is an error creating an instance with the given configuration
     * @throws IOException              if there is an error resolving the configured resource to an input stream
     */
    public KeyStore createKeyStore() throws GeneralSecurityException, IOException {
        return createKeyStore(null);
    }

    /**
     * Creates the key store using an optional private-key password supplied by KeyManagersParameters. The keystore
     * password continues to protect the keystore itself; the private-key password takes precedence only for PEM
     * decryption and the in-memory private-key entry.
     */
    KeyStore createKeyStore(char[] privateKeyPassword) throws GeneralSecurityException, IOException {
        // Resolve placeholders into a local variable. Do not retain resolved secret material in this configuration.
        String resolvedResource = this.parsePropertyValue(this.resource);

        if (this.keyStore == null && resolvedResource != null && resolvedResource.startsWith("ref:")) {
            String ref = resolvedResource.substring(4);
            if (getCamelContext() != null) {
                this.keyStore = getCamelContext().getRegistry().lookupByNameAndType(ref, KeyStore.class);
            }
        }
        if (keyStore != null) {
            if (LOG.isDebugEnabled()) {
                List<String> aliases = extractAliases(keyStore);
                LOG.debug(
                        "KeyStore [{}], initialized from [{}], is using provider [{}], has type [{}], and contains aliases {}.",
                        keyStore, this, keyStore.getProvider(), keyStore.getType(), aliases);
            }
            return keyStore;
        }

        LOG.trace("Creating KeyStore instance from KeyStoreParameters [{}].", this);

        String ksType = this.parsePropertyValue(this.type);
        if (ksType == null) {
            ksType = KeyStore.getDefaultType();
        }

        char[] ksPassword = null;
        if (this.password != null) {
            String resolvedPassword = this.parsePropertyValue(this.password);
            ksPassword = resolvedPassword != null ? resolvedPassword.toCharArray() : this.password.toCharArray();
        }

        KeyStore ks;
        if (this.provider == null) {
            ks = KeyStore.getInstance(ksType);
        } else {
            ks = KeyStore.getInstance(ksType, this.parsePropertyValue(this.provider));
        }

        if (resolvedResource == null) {
            ks.load(null, ksPassword);
        } else if (resolvedResource.startsWith(BASE64_RESOURCE_PREFIX)) {
            // Vault property functions return strings. A Base64 resource lets them carry binary JKS/PKCS12
            // content without writing secret material to a temporary file.
            String encoded = resolvedResource.substring(BASE64_RESOURCE_PREFIX.length()).replaceAll("\\s", "");
            byte[] bytes;
            try {
                bytes = Base64.getDecoder().decode(encoded);
            } catch (IllegalArgumentException e) {
                // Do not include the supplied value in the exception: it may contain secret material.
                throw new IOException("The Base64-encoded keystore resource could not be decoded", e);
            }
            try (InputStream is = new ByteArrayInputStream(bytes)) {
                ks.load(is, ksPassword);
            } finally {
                Arrays.fill(bytes, (byte) 0);
            }
        } else if (resolvedResource.startsWith(PEM_BASE64_RESOURCE_PREFIX)) {
            // A Vault property function returns text; this form carries a whole PEM document as Base64.
            String encoded = resolvedResource.substring(PEM_BASE64_RESOURCE_PREFIX.length()).replaceAll("\\s", "");
            byte[] bytes = null;
            try {
                bytes = Base64.getDecoder().decode(encoded);
                String pem = new String(bytes, StandardCharsets.UTF_8);
                PemKeyStoreParser.load(ks, pem, ksPassword, privateKeyPassword);
            } catch (IllegalArgumentException e) {
                throw new IOException("The Base64-encoded PEM resource could not be decoded", e);
            } finally {
                if (bytes != null) {
                    Arrays.fill(bytes, (byte) 0);
                }
            }
        } else if (resolvedResource.startsWith(PEM_RESOURCE_PREFIX)) {
            // PEM material is converted to an in-memory KeyStore; no temporary files are created.
            String pem = resolvedResource.substring(PEM_RESOURCE_PREFIX.length());
            PemKeyStoreParser.load(ks, pem, ksPassword, privateKeyPassword);
        } else {
            InputStream is = this.resolveResource(resolvedResource);
            if (is == null) {
                LOG.warn("No keystore could be found at {}.", resolvedResource);
            } else {
                try (is) {
                    ks.load(is, ksPassword);
                }
            }
        }

        if (LOG.isDebugEnabled()) {
            List<String> aliases = extractAliases(ks);
            LOG.debug("KeyStore [{}], initialized from [{}], is using provider [{}], has type [{}], and contains aliases {}.",
                    ks, this, ks.getProvider(), ks.getType(), aliases);
        }

        return ks;
    }

    private List<String> extractAliases(KeyStore ks) {
        List<String> aliases = new LinkedList<>();

        Enumeration<String> aliasEnum = null;
        try {
            aliasEnum = ks.aliases();
        } catch (KeyStoreException e) {
            // ignore - only used for logging purposes
        }
        if (aliasEnum != null) {
            while (aliasEnum.hasMoreElements()) {
                aliases.add(aliasEnum.nextElement());
            }
        }
        return aliases;
    }

    @Override
    public String toString() {
        StringBuilder builder = new StringBuilder();
        builder.append("KeyStoreParameters[type=");
        builder.append(type);
        builder.append(", password=");
        builder.append("********");
        builder.append(", provider=");
        builder.append(provider);
        builder.append(", resource=");
        if (resource != null && (resource.startsWith(BASE64_RESOURCE_PREFIX)
                || resource.startsWith(PEM_RESOURCE_PREFIX) || resource.startsWith(PEM_BASE64_RESOURCE_PREFIX))) {
            // The resource may contain private-key-bearing material. Never include it in diagnostics.
            String prefix = resource.startsWith(PEM_BASE64_RESOURCE_PREFIX) ? PEM_BASE64_RESOURCE_PREFIX
                    : resource.startsWith(PEM_RESOURCE_PREFIX) ? PEM_RESOURCE_PREFIX : BASE64_RESOURCE_PREFIX;
            builder.append(prefix).append("********");
        } else {
            builder.append(resource);
        }
        builder.append("]");
        return builder.toString();
    }
}
