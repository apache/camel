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
package org.apache.camel.component.vertx.http;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerOptions;
import io.vertx.core.net.JksOptions;
import io.vertx.ext.web.client.WebClientOptions;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.spi.Registry;
import org.apache.camel.support.jsse.KeyStoreParameters;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.jsse.TrustManagersParameters;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.ObjectHelper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * An SSLContextParameters that only overrides createSSLContext, and has no key and trust managers of its own.
 */
public class VertxHttpSslContextSubclassTest extends CamelTestSupport {

    private static Vertx serverVertx;
    // Vert.x closes a server that is garbage collected, so keep a reference to it
    private static HttpServer server;

    @BeforeAll
    public static void startServer() throws Exception {
        serverVertx = Vertx.vertx();
        // the certificate of the server is for localhost
        HttpServerOptions options = new HttpServerOptions()
                .setHost("127.0.0.1")
                .setPort(0)
                .setSsl(true)
                .setKeyCertOptions(new JksOptions().setPath("server.jks").setPassword("security"));
        server = serverVertx.createHttpServer(options)
                .requestHandler(request -> request.response().end("Hello World"))
                .listen()
                .toCompletionStage().toCompletableFuture().get(30, TimeUnit.SECONDS);
    }

    @AfterAll
    public static void stopServer() throws Exception {
        if (serverVertx != null) {
            serverVertx.close().toCompletionStage().toCompletableFuture().get(30, TimeUnit.SECONDS);
        }
    }

    @Test
    public void testRequestWithMatchingSslContext() {
        assertEquals("Hello World", request("localhost", "sslContextParameters=#matching"));
    }

    @Test
    public void testRequestWithSslContextForOtherCertificates() {
        // the SSLContext decides, also when the trust options of webClientOptions accept the server
        assertHandshakeFails("localhost", "sslContextParameters=#other&webClientOptions=#trustingOptions");
    }

    @Test
    public void testHostNameIsVerified() {
        assertHandshakeFails("127.0.0.1", "sslContextParameters=#matching");
        // the host name is the only difference
        assertEquals("Hello World",
                request("127.0.0.1", "sslContextParameters=#matching&webClientOptions=#noHostNameVerification"));
    }

    @Test
    public void testFailingSslContextFailsTheEndpoint() {
        Exception e = assertThrows(Exception.class, () -> request("localhost", "sslContextParameters=#failing"));
        GeneralSecurityException cause = ObjectHelper.getException(GeneralSecurityException.class, e);
        assertNotNull(cause);
        assertEquals("Forced", cause.getMessage());
    }

    private String request(String host, String options) {
        return template.requestBody("vertx-http:https://" + host + ":" + server.actualPort() + "?" + options, null,
                String.class);
    }

    private void assertHandshakeFails(String host, String options) {
        CamelExecutionException e = assertThrows(CamelExecutionException.class, () -> request(host, options));
        assertNotNull(ObjectHelper.getException(SSLHandshakeException.class, e));
    }

    @Override
    protected void bindToRegistry(Registry registry) {
        KeyStoreParameters truststore = new KeyStoreParameters();
        truststore.setResource("client.jks");
        truststore.setPassword("storepass");
        TrustManagersParameters trustManagers = new TrustManagersParameters();
        trustManagers.setKeyStore(truststore);
        SSLContextParameters trustingServer = new SSLContextParameters();
        trustingServer.setTrustManagers(trustManagers);

        registry.bind("matching", new CustomSSLContextParameters(trustingServer));
        // the trusted certificates of the JVM do not include the one of the server
        registry.bind("other", new CustomSSLContextParameters(new SSLContextParameters()));
        registry.bind("failing", new CustomSSLContextParameters(null));
        registry.bind("trustingOptions", new WebClientOptions()
                .setTrustOptions(new JksOptions().setPath("client.jks").setPassword("storepass")));
        registry.bind("noHostNameVerification", new WebClientOptions().setVerifyHost(false));
    }

    private static final class CustomSSLContextParameters extends SSLContextParameters {
        private final SSLContextParameters delegate;

        private CustomSSLContextParameters(SSLContextParameters delegate) {
            this.delegate = delegate;
        }

        @Override
        public SSLContext createSSLContext(CamelContext camelContext) throws GeneralSecurityException, IOException {
            if (delegate == null) {
                throw new GeneralSecurityException("Forced");
            }
            return delegate.createSSLContext(camelContext);
        }
    }
}
