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
package org.apache.camel.component.a2a;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLParameters;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsExchange;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;
import org.apache.camel.Exchange;
import org.apache.camel.support.jsse.KeyManagersParameters;
import org.apache.camel.support.jsse.KeyStoreParameters;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.jsse.TrustManagersParameters;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.ObjectHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class A2AProducerTlsTest extends CamelTestSupport {

    private final List<String> peers = new CopyOnWriteArrayList<>();
    private HttpsServer server;

    @AfterEach
    void stopAgent() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void endpointClientKeyAuthenticatesDiscoveryAndOperation() throws Exception {
        String agent = startAgent(true);
        SSLContextParameters client = tls("client");
        client.setCertAlias("client");
        context.getRegistry().bind("client", client);
        String result = template.requestBody(agent + "?sslContextParameters=#client", "hello", String.class);

        assertThat(result).isEqualTo("authenticated");
        assertThat(peers).containsExactly("CN=camel-client", "CN=camel-client");
    }

    @Test
    void globalClientKeyRequiresOptIn() throws Exception {
        String agent = startAgent(true);
        context.setSSLContextParameters(tls("client"));
        Throwable failure = catchThrowable(() -> template.requestBody(agent, "hello"));
        assertThat(ObjectHelper.getException(SSLHandshakeException.class, failure)).isNotNull();

        context.getComponent("a2a", A2AComponent.class).setUseGlobalSslContextParameters(true);
        assertThat(template.requestBody(agent + "?name=global", "hello", String.class)).isEqualTo("authenticated");
        assertThat(peers).containsExactly("CN=camel-client", "CN=camel-client");
    }

    @Test
    void endpointTrustStoreOverridesGlobalClientKeyAndCannotSatisfyMutualTls() throws Exception {
        String agent = startAgent(false);
        context.setSSLContextParameters(tls("client"));
        context.getComponent("a2a", A2AComponent.class).setUseGlobalSslContextParameters(true);
        context.getRegistry().bind("trustOnly", tls(null));

        Exchange result = template.request(agent + "?sslContextParameters=#trustOnly", e -> e.getMessage().setBody("hello"));
        assertThat(result.getException()).hasMessageContaining("sslContextParameters with a client key");
        assertThat(peers).containsExactly("discovery");
    }

    @Test
    void certificateOnlyKeyStoreCannotSatisfyMutualTls() throws Exception {
        String agent = startAgent(false);
        context.getRegistry().bind("noPrivateKey", tls("truststore"));

        Exchange result = template.request(agent + "?sslContextParameters=#noPrivateKey", e -> e.getMessage().setBody("hello"));
        assertThat(result.getException()).hasMessageContaining("sslContextParameters with a client key");
        assertThat(peers).containsExactly("discovery");
    }

    @Test
    void clientKeyCannotSatisfyMutualTlsOnAnHttpOperation() throws Exception {
        String agent = startAgent(true);
        context.getRegistry().bind("client", tls("client"));
        String uri = agent + "?sslContextParameters=#client&host=http://localhost&port=" + server.getAddress().getPort();

        Exchange result = template.request(uri, e -> e.getMessage().setBody("hello"));
        assertThat(result.getException()).hasMessageContaining("use HTTPS");
        assertThat(peers).containsExactly("CN=camel-client");
    }

    @ParameterizedTest
    @ValueSource(strings = { "client", "truststore" })
    void configuredKeyManagersPinTheDestinationEvenWhenTheCardDeclaresNoTlsScheme(String store) {
        context.getRegistry().bind("certificates", tls(store));
        Exchange result
                = template.request("a2a:agent?sslContextParameters=#certificates", e -> e.getMessage().setBody("hello"));

        assertThat(result.getException()).hasMessageContaining("explicit host or HTTP(S) agentCardSource");
    }

    private String startAgent(boolean requireClientCertificate) throws Exception {
        SSLContext ssl = tls("server").createSSLContext(context);
        server = HttpsServer.create(new InetSocketAddress("localhost", 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(ssl) {
            @Override
            public void configure(HttpsParameters parameters) {
                SSLParameters settings = ssl.getDefaultSSLParameters();
                settings.setNeedClientAuth(requireClientCertificate);
                parameters.setSSLParameters(settings);
            }
        });
        server.createContext(A2AConstants.WELL_KNOWN_PATH, e -> {
            peers.add(
                    requireClientCertificate ? ((HttpsExchange) e).getSSLSession().getPeerPrincipal().getName() : "discovery");
            // A configured client identity is bound to the card source, even if the card declares another address.
            respond(e,
                    """
                            {"name":"TLS agent","supportedInterfaces":[{"url":"https://unused.invalid","protocolBinding":"HTTP+JSON"}],
                             "securitySchemes":{"client":{"mtlsSecurityScheme":{}}},"securityRequirements":[{"schemes":{"client":{"list":[]}}}]}
                            """);
        });
        server.createContext("/message:send", e -> {
            peers.add(((HttpsExchange) e).getSSLSession().getPeerPrincipal().getName());
            respond(e, """
                    {"message":{"messageId":"reply","role":"agent","parts":[{"text":"authenticated"}]}}
                    """);
        });
        server.start();
        return "a2a:https://localhost:" + server.getAddress().getPort();
    }

    private static void respond(HttpExchange exchange, String json) throws IOException {
        try (exchange) {
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    private static SSLContextParameters tls(String keyStore) {
        SSLContextParameters ssl = new SSLContextParameters();
        TrustManagersParameters trust = new TrustManagersParameters();
        trust.setKeyStore(store("truststore"));
        ssl.setTrustManagers(trust);
        if (keyStore != null) {
            KeyManagersParameters keys = new KeyManagersParameters();
            keys.setKeyStore(store(keyStore));
            keys.setKeyPassword("changeit");
            ssl.setKeyManagers(keys);
        }
        return ssl;
    }

    private static KeyStoreParameters store(String name) {
        KeyStoreParameters store = new KeyStoreParameters();
        store.setResource("tls/" + name + ".p12");
        store.setType("PKCS12");
        store.setPassword("changeit");
        return store;
    }
}
