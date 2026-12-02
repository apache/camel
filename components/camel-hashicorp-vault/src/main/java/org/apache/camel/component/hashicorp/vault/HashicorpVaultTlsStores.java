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
package org.apache.camel.component.hashicorp.vault;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.function.Supplier;

import javax.net.ssl.SSLSocketFactory;

import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The TLS socket factory of the trust store and the key store of HashiCorp Vault, which reads the stores again when one
 * of their files changes, such as a client certificate renewed before it expires. The client then makes its next
 * connection with the new stores, since the JDK keeps connections alive per socket factory. A store that cannot be read
 * when its file changes, such as a file being written, leaves the previous stores in use until its file changes again.
 */
final class HashicorpVaultTlsStores implements Supplier<SSLSocketFactory> {

    private static final Logger LOG = LoggerFactory.getLogger(HashicorpVaultTlsStores.class);

    // the stores only, so that a change to the settings of the client after its creation does not apply
    private final HashicorpVaultClientSettings stores;
    private volatile Loaded current;
    // the files of a reload that failed, which are not read again until they change again
    private StoreFiles failed;

    private HashicorpVaultTlsStores(HashicorpVaultClientSettings stores, Loaded current) {
        this.stores = stores;
        this.current = current;
    }

    /**
     * The socket factory of the trust store and key store of the settings, or null when neither is set, so that the
     * client trusts the server as any other TLS connection of the JVM.
     *
     * @throws IllegalArgumentException when a store cannot be read
     */
    static HashicorpVaultTlsStores of(HashicorpVaultClientSettings settings) {
        if (ObjectHelper.isEmpty(settings.getTrustStore()) && ObjectHelper.isEmpty(settings.getKeyStore())) {
            return null;
        }
        HashicorpVaultClientSettings stores = new HashicorpVaultClientSettings();
        stores.setTrustStore(settings.getTrustStore());
        stores.setTrustStorePassword(settings.getTrustStorePassword());
        stores.setKeyStore(settings.getKeyStore());
        stores.setKeyStorePassword(settings.getKeyStorePassword());
        StoreFiles files = StoreFiles.of(stores);
        return new HashicorpVaultTlsStores(
                stores, new Loaded(files, HashicorpVaultTls.sslContext(stores, null).getSocketFactory()));
    }

    /**
     * The socket factory of the stores, read again first when one of their files changed
     */
    @Override
    public SSLSocketFactory get() {
        Loaded loaded = current;
        StoreFiles files = StoreFiles.of(stores);
        if (files.equals(loaded.files())) {
            return loaded.socketFactory();
        }
        synchronized (this) {
            if (!files.equals(current.files()) && !files.equals(failed)) {
                try {
                    current = new Loaded(files, HashicorpVaultTls.sslContext(stores, null).getSocketFactory());
                    failed = null;
                    LOG.info("Read again the TLS trust store and key store of HashiCorp Vault, whose files changed");
                } catch (RuntimeException e) {
                    // any failure to read a store keeps the previous ones, as documented
                    failed = files;
                    LOG.warn("Cannot read again the TLS trust store and key store of HashiCorp Vault, whose files changed: {}."
                             + " The previous ones are used until the files change again.",
                            e.getMessage(), e);
                }
            }
            return current.socketFactory();
        }
    }

    private record Loaded(StoreFiles files, SSLSocketFactory socketFactory) {
    }

    /**
     * The state of the files of the trust store and the key store, to tell when one changes
     */
    private record StoreFiles(FileState trustStore, FileState keyStore) {

        static StoreFiles of(HashicorpVaultClientSettings stores) {
            return new StoreFiles(FileState.of(stores.getTrustStore()), FileState.of(stores.getKeyStore()));
        }
    }

    /**
     * The modification time, size and identity of a file: a file replaced by another one, such as a mounted secret of
     * Kubernetes, has another identity
     */
    private record FileState(FileTime lastModified, long size, Object fileKey) {

        static FileState of(String file) {
            if (ObjectHelper.isEmpty(file)) {
                return null;
            }
            try {
                BasicFileAttributes attributes = Files.readAttributes(Path.of(file), BasicFileAttributes.class);
                return new FileState(attributes.lastModifiedTime(), attributes.size(), attributes.fileKey());
            } catch (IOException e) {
                // a file that cannot be read for now, such as one being replaced: as a changed file, read once it is back
                return new FileState(null, -1, null);
            }
        }
    }
}
