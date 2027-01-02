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
package org.apache.camel.component.vertx.common;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;

import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerOptions;
import io.vertx.core.http.HttpVersion;
import io.vertx.core.http.WebSocket;
import io.vertx.core.http.WebSocketClient;
import io.vertx.core.http.WebSocketClientOptions;
import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.jsse.KeyManagersParameters;
import org.apache.camel.support.jsse.KeyStoreParameters;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.jsse.SSLContextServerParameters;
import org.apache.camel.support.jsse.TrustManagersParameters;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The clients and servers of Vert.x use the SSLContext that a subclass of SSLContextParameters creates.
 */
public class VertxHelperSSLContextTest {

    private CamelContext context;
    private Vertx vertx;
    // Vert.x closes a server or client that is garbage collected, so keep a reference to it during the test
    private HttpServer server;

    @BeforeEach
    public void setUp() {
        context = new DefaultCamelContext();
        vertx = Vertx.vertx();
    }

    @AfterEach
    public void tearDown() throws Exception {
        if (vertx != null) {
            result(vertx.close());
        }
        if (context != null) {
            context.stop();
        }
    }

    @Test
    public void testClientAndServerUseTheSslContext() throws Exception {
        startServer(new DelegatingSSLContextParameters(parameters(true, false)));

        HttpClientOptions options = new HttpClientOptions().setSsl(true);
        VertxHelper.setupSSLOptions(context, new DelegatingSSLContextParameters(parameters(false, true)), options);
        assertThat(get(options)).isEqualTo("HTTP_1_1");
    }

    @Test
    public void testAlpnSelectsHttp2() throws Exception {
        startServer(new DelegatingSSLContextParameters(parameters(true, false)));

        HttpClientOptions options = new HttpClientOptions().setProtocolVersion(HttpVersion.HTTP_2).setUseAlpn(true);
        VertxHelper.setupSSLOptions(context, new DelegatingSSLContextParameters(parameters(false, true)), options);
        assertThat(get(options)).isEqualTo("HTTP_2");
    }

    @Test
    public void testWebSocketClientUsesTheSslContext() throws Exception {
        startServer(parameters(true, false));

        WebSocketClientOptions options = new WebSocketClientOptions();
        VertxHelper.setupSSLOptions(context, new DelegatingSSLContextParameters(parameters(false, true)), options);
        WebSocketClient client = vertx.createWebSocketClient(options);
        try {
            WebSocket webSocket = result(client.connect(server.actualPort(), "localhost", "/"));
            assertThat(webSocket.isSsl()).isTrue();
        } finally {
            result(client.close());
        }
    }

    @Test
    public void testServerAppliesTheClientAuthentication() throws Exception {
        SSLContextParameters serverParameters = new DelegatingSSLContextParameters(parameters(true, true));
        SSLContextServerParameters clientAuthentication = new SSLContextServerParameters();
        clientAuthentication.setClientAuthentication("REQUIRE");
        serverParameters.setServerParameters(clientAuthentication);
        startServer(serverParameters);

        // the key manager of the SSLContext gives the client its certificate
        HttpClientOptions options = new HttpClientOptions();
        VertxHelper.setupSSLOptions(context, new DelegatingSSLContextParameters(parameters(true, true)), options);
        assertThat(get(options)).isEqualTo("HTTP_1_1");

        HttpClientOptions withoutKey = new HttpClientOptions();
        VertxHelper.setupSSLOptions(context, new DelegatingSSLContextParameters(parameters(false, true)), withoutKey);
        assertThatThrownBy(() -> get(withoutKey)).isInstanceOf(ExecutionException.class);
    }

    @Test
    public void testClientRefusesServerThatTheSslContextDoesNotTrust() throws Exception {
        startServer(parameters(true, false));

        // the trust options accept the certificate of the server, and the SSLContext does not
        HttpClientOptions options = new HttpClientOptions();
        VertxHelper.setupSSLOptions(context, parameters(false, true), options);
        VertxHelper.setupSSLOptions(context, new DelegatingSSLContextParameters(parameters(false, false)), options);
        assertThat(options.getTrustOptions()).isNotNull();
        assertThatThrownBy(() -> get(options)).isInstanceOf(ExecutionException.class)
                .hasStackTraceContaining(SSLHandshakeException.class.getSimpleName());
    }

    private void startServer(SSLContextParameters parameters) throws Exception {
        HttpServerOptions options = new HttpServerOptions().setHost("127.0.0.1").setPort(0).setUseAlpn(true);
        VertxHelper.setupSSLOptions(context, parameters, options);
        server = result(vertx.createHttpServer(options)
                .webSocketHandler(ws -> {
                })
                .requestHandler(request -> request.response().end(request.version().name()))
                .listen());
    }

    private String get(HttpClientOptions options) throws Exception {
        HttpClient client = vertx.createHttpClient(options);
        try {
            return result(client.request(HttpMethod.GET, server.actualPort(), "localhost", "/")
                    .compose(HttpClientRequest::send)
                    .compose(HttpClientResponse::body)
                    .map(Buffer::toString));
        } finally {
            result(client.close());
        }
    }

    private static SSLContextParameters parameters(boolean key, boolean trust) {
        SSLContextParameters answer = new SSLContextParameters();
        if (key) {
            KeyManagersParameters keyManagers = new KeyManagersParameters();
            keyManagers.setKeyStore(keyStore("jsse/service.jks", "security"));
            keyManagers.setKeyPassword("security");
            answer.setKeyManagers(keyManagers);
        }
        if (trust) {
            TrustManagersParameters trustManagers = new TrustManagersParameters();
            trustManagers.setKeyStore(keyStore("jsse/truststore.jks", "storepass"));
            answer.setTrustManagers(trustManagers);
        }
        return answer;
    }

    private static KeyStoreParameters keyStore(String resource, String password) {
        KeyStoreParameters answer = new KeyStoreParameters();
        answer.setResource(resource);
        answer.setPassword(password);
        return answer;
    }

    private static <T> T result(Future<T> future) throws Exception {
        return future.toCompletionStage().toCompletableFuture().get(30, TimeUnit.SECONDS);
    }

    /**
     * Has no key and trust managers of its own, only an SSLContext that has them.
     */
    private static final class DelegatingSSLContextParameters extends SSLContextParameters {
        private final SSLContextParameters delegate;

        private DelegatingSSLContextParameters(SSLContextParameters delegate) {
            this.delegate = delegate;
        }

        @Override
        public SSLContext createSSLContext(CamelContext camelContext) {
            try {
                return delegate.createSSLContext(camelContext);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
