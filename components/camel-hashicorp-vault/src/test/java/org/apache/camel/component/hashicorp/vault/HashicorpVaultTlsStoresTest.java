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
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import javax.net.ssl.SSLHandshakeException;

import org.apache.camel.CamelContext;
import org.apache.camel.component.hashicorp.vault.FakeVault.Request;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.vault.support.VaultResponse;

import static org.apache.camel.component.hashicorp.vault.FakeVault.tlsFile;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The client reads its trust store and key store again when their files change, against a fake Vault over HTTPS. The
 * stores are copies of the test material of tls/ (see HashicorpVaultTlsTest), replaced while the client runs.
 */
class HashicorpVaultTlsStoresTest {

    @TempDir
    Path dir;

    private FakeVault vault;
    private CamelContext context;
    private HashicorpVaultClient client;
    private int changes;

    @BeforeEach
    void startContext() {
        context = new DefaultCamelContext();
        context.start();
    }

    @AfterEach
    void stopVault() {
        if (client != null) {
            client.close();
        }
        context.stop();
        vault.close();
    }

    @Test
    void readsTheTrustStoreAgainWhenItsFileChanges() throws Exception {
        startVault();
        Path trustStore = copy("ca.pem");
        HashicorpVaultClientSettings settings = token();
        settings.setTrustStore(trustStore.toString());
        client = HashicorpVaultClient.create(context, this, settings);
        assertEquals("pw", readPassword());

        // a trust store without the test CA: the next connection no longer trusts Vault
        replace(trustStore, "client-ec.pem");
        Exception e = assertThrows(Exception.class, this::readPassword);
        assertTrue(hasCause(e, SSLHandshakeException.class), "Vault is no longer trusted: " + e);

        replace(trustStore, "ca.pem");
        assertEquals("pw", readPassword());
    }

    @Test
    void presentsTheClientCertificateOfTheKeyStoreOnceItsFileChanges() throws Exception {
        startVault("client-ec.pem");
        vault.on("auth/cert/login", request -> FakeVault.login("cert-token", 3600));
        Path keyStore = copy("client.pem");
        HashicorpVaultClientSettings settings = token();
        settings.setToken(null);
        settings.setAuthentication("cert");
        settings.setTrustStore(tlsFile("ca.pem"));
        settings.setKeyStore(keyStore.toString());
        client = HashicorpVaultClient.create(context, this, settings);
        assertEquals("pw", readPassword());
        assertEquals("CN=camel-client", vault.requests("auth/cert/login").get(0).clientCertificate());

        // the client certificate renewed in its file, such as by the Vault agent
        replace(keyStore, "client-ec.pem");
        assertEquals("pw", readPassword());

        List<Request> reads = vault.requests("secret/data/api");
        assertEquals("CN=camel-client-ec", reads.get(reads.size() - 1).clientCertificate());
    }

    @Test
    void keepsTheStoresWhileTheChangedFileCannotBeRead() throws Exception {
        startVault();
        Path trustStore = copy("ca.pem");
        HashicorpVaultClientSettings settings = token();
        settings.setTrustStore(trustStore.toString());
        client = HashicorpVaultClient.create(context, this, settings);
        assertEquals("pw", readPassword());

        // such as a file being written
        Files.writeString(trustStore, "-----BEGIN CERTIFICATE-----");
        touch(trustStore);
        assertEquals("pw", readPassword(), "the previous trust store is kept");

        // once the file changes again it is read again
        replace(trustStore, "client-ec.pem");
        assertThrows(Exception.class, this::readPassword);
    }

    private void startVault(String... trustedClientCertificates) throws Exception {
        vault = FakeVault.https(trustedClientCertificates);
        vault.on("secret/data/api", request -> FakeVault.secret("pw"));
        vault.on("auth/token/revoke-self", request -> FakeVault.noContent());
    }

    private Path copy(String name) throws IOException {
        return Files.copy(Path.of(tlsFile(name)), dir.resolve(name));
    }

    private void replace(Path file, String name) throws IOException {
        Files.copy(Path.of(tlsFile(name)), file, StandardCopyOption.REPLACE_EXISTING);
        touch(file);
    }

    // a new modification time, also on a file system that stores it to the second
    private void touch(Path file) throws IOException {
        Files.setLastModifiedTime(file, FileTime.from(Instant.now().plusSeconds(10L * ++changes)));
    }

    private HashicorpVaultClientSettings token() {
        HashicorpVaultClientSettings settings = new HashicorpVaultClientSettings();
        settings.setHost("localhost");
        settings.setPort(String.valueOf(vault.port()));
        settings.setScheme("https");
        settings.setToken("my-token");
        return settings;
    }

    private String readPassword() {
        VaultResponse response = client.getVaultTemplate().read("secret/data/api");
        return ((Map<?, ?>) response.getData().get("data")).get("password").toString();
    }

    private static boolean hasCause(Throwable e, Class<? extends Throwable> type) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return true;
            }
        }
        return false;
    }
}
