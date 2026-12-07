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
package org.apache.camel.component.box.internal;

import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;

import com.box.sdk.BoxAPIConnection;
import com.box.sdk.BoxAPIException;
import com.box.sdk.BoxAPIRequest;
import com.box.sdk.BoxAPIResponse;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import org.apache.camel.CamelContext;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.box.BoxConfiguration;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.jsse.KeyStoreParameters;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.jsse.TrustManagersParameters;
import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The connections of the Box SDK and the login page requests use the sslContextParameters of the configuration. An
 * HTTPS server on localhost with a self-signed certificate stands in for Box: only a client that trusts the certificate
 * through sslContextParameters can call it.
 */
class BoxConnectionHelperSslContextParametersTest {

    private static final String PASSWORD = "changeit";

    @TempDir
    static Path dir;

    private static HttpsServer server;
    private static String baseUrl;
    private static Path trustStore;
    private static CamelContext camelContext;

    @BeforeAll
    static void startServer() throws Exception {
        Path keyStore = dir.resolve("server.p12");
        trustStore = dir.resolve("trust.p12");
        Path certificate = dir.resolve("server.crt");
        keytool("-genkeypair", "-alias", "server", "-keyalg", "EC", "-groupname", "secp256r1",
                "-dname", "CN=localhost", "-ext", "SAN=dns:localhost,ip:127.0.0.1", "-validity", "2",
                "-keystore", keyStore.toString(), "-storetype", "PKCS12", "-storepass", PASSWORD);
        keytool("-exportcert", "-alias", "server", "-file", certificate.toString(),
                "-keystore", keyStore.toString(), "-storetype", "PKCS12", "-storepass", PASSWORD);
        keytool("-importcert", "-noprompt", "-alias", "server", "-file", certificate.toString(),
                "-keystore", trustStore.toString(), "-storetype", "PKCS12", "-storepass", PASSWORD);

        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(keyStore.toFile())) {
            ks.load(in, PASSWORD.toCharArray());
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, PASSWORD.toCharArray());
        SSLContext serverContext = SSLContext.getInstance("TLS");
        serverContext.init(kmf.getKeyManagers(), null, null);

        server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(serverContext));
        server.createContext("/", exchange -> {
            byte[] body = "{\"type\":\"user\",\"id\":\"1\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        baseUrl = "https://localhost:" + server.getAddress().getPort() + "/";

        camelContext = new DefaultCamelContext();
        camelContext.start();
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop(0);
        }
        if (camelContext != null) {
            camelContext.stop();
        }
    }

    @Test
    void sdkConnectionUsesTheTrustManagersOfSslContextParameters() throws Exception {
        BoxConnectionHelper.Tls tls = BoxConnectionHelper.createTls(camelContext, configuration(trustStore.toString()));
        assertNotNull(tls);
        assertNotNull(tls.trustManager());

        BoxAPIConnection connection = connection();
        BoxConnectionHelper.configure(connection, tls);

        BoxAPIRequest request = new BoxAPIRequest(connection, URI.create(baseUrl + "users/me").toURL(), "GET");
        try (BoxAPIResponse response = request.send()) {
            assertEquals(200, response.getResponseCode());
        }
    }

    @Test
    void sdkConnectionWithoutSslContextParametersDoesNotTrustTheServer() throws Exception {
        assertNull(BoxConnectionHelper.createTls(camelContext, new BoxConfiguration()));

        BoxAPIConnection connection = connection();
        BoxConnectionHelper.configure(connection, null);

        BoxAPIRequest request = new BoxAPIRequest(connection, URI.create(baseUrl + "users/me").toURL(), "GET");
        assertThrows(BoxAPIException.class, request::send);
    }

    @Test
    void loginRequestsUseTheSslContextOfSslContextParameters() throws Exception {
        BoxConnectionHelper.Tls tls = BoxConnectionHelper.createTls(camelContext, configuration(trustStore.toString()));

        Connection.Response response = BoxConnectionHelper.configure(Jsoup.connect(baseUrl), null, tls)
                .ignoreContentType(true)
                .timeout((int) TimeUnit.SECONDS.toMillis(20))
                .execute();
        assertEquals(200, response.statusCode());
    }

    @Test
    void invalidSslContextParametersFailTheConnection() {
        BoxConfiguration configuration = configuration(dir.resolve("missing.p12").toString());

        RuntimeCamelException e = assertThrows(RuntimeCamelException.class,
                () -> BoxConnectionHelper.createTls(camelContext, configuration));
        assertTrue(e.getMessage().contains("sslContextParameters"), e.getMessage());
    }

    @Test
    void trustManagersWithoutX509TrustManagerFailTheConnection() {
        TrustManagersParameters tmp = new TrustManagersParameters();
        tmp.setTrustManager(new TrustManager() {
        });
        SSLContextParameters parameters = new SSLContextParameters();
        parameters.setTrustManagers(tmp);
        BoxConfiguration configuration = new BoxConfiguration();
        configuration.setSslContextParameters(parameters);

        RuntimeCamelException e = assertThrows(RuntimeCamelException.class,
                () -> BoxConnectionHelper.createTls(camelContext, configuration));
        assertTrue(e.getMessage().contains("no X509TrustManager"), e.getMessage());
    }

    private static BoxConfiguration configuration(String trustStoreResource) {
        KeyStoreParameters ksp = new KeyStoreParameters();
        ksp.setResource("file:" + trustStoreResource);
        ksp.setType("PKCS12");
        ksp.setPassword(PASSWORD);
        TrustManagersParameters tmp = new TrustManagersParameters();
        tmp.setKeyStore(ksp);
        SSLContextParameters parameters = new SSLContextParameters();
        parameters.setTrustManagers(tmp);

        BoxConfiguration configuration = new BoxConfiguration();
        configuration.setSslContextParameters(parameters);
        return configuration;
    }

    private static BoxAPIConnection connection() {
        BoxAPIConnection connection = new BoxAPIConnection("token");
        connection.setMaxRetryAttempts(0);
        connection.setConnectTimeout((int) TimeUnit.SECONDS.toMillis(20));
        connection.setReadTimeout((int) TimeUnit.SECONDS.toMillis(20));
        return connection;
    }

    private static void keytool(String... args) throws Exception {
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "keytool").toString());
        command.addAll(List.of(args));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "keytool did not finish");
        assertEquals(0, process.exitValue(), output);
    }
}
