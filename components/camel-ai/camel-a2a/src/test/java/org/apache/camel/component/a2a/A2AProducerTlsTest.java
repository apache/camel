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
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.security.UnrecoverableKeyException;
import java.security.cert.CertificateException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.X509KeyManager;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsExchange;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;
import org.apache.camel.Exchange;
import org.apache.camel.component.a2a.model.AgentCard;
import org.apache.camel.component.a2a.util.A2AJsonMapper;
import org.apache.camel.support.jsse.AliasedX509ExtendedKeyManager;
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

    private static final String AGENT_CARD = """
            {"name":"TLS agent","supportedInterfaces":[{"url":"https://unused.invalid","protocolBinding":"HTTP+JSON"}],
             "securitySchemes":{"client":{"mtlsSecurityScheme":{}}},"securityRequirements":[{"schemes":{"client":{"list":[]}}}]}
            """;

    private final List<String> peers = new CopyOnWriteArrayList<>();
    private final List<HttpsServer> servers = new ArrayList<>();

    @AfterEach
    void stopAgent() {
        servers.forEach(server -> server.stop(0));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void endpointClientKeyAuthenticatesDiscoveryAndOperation(boolean lazyStartProducer) throws Exception {
        URI agent = startAgent(true);
        SSLContextParameters client = tls("client");
        client.setCertAlias("client");
        context.getRegistry().bind("client", client);
        String result = template.requestBody(
                "a2a:" + agent + "?sslContextParameters=#client&lazyStartProducer=" + lazyStartProducer, "hello", String.class);

        assertThat(result).isEqualTo("authenticated");
        assertThat(peers).containsExactly("CN=camel-client", "CN=camel-client");
    }

    @Test
    void discoveryRejectsATrustedCertificateForAnotherHost() throws Exception {
        URI agent = startAgent(false, "other-host");
        SSLContextParameters client = tls(null);
        client.getTrustManagers().setKeyStore(store("other-host"));
        context.getRegistry().bind("client", client);

        Throwable failure
                = catchThrowable(() -> template.requestBody("a2a:" + agent + "?sslContextParameters=#client", "hello"));
        assertThat(ObjectHelper.getException(SSLHandshakeException.class, failure)).isNotNull();
        assertThat(ObjectHelper.getException(CertificateException.class, failure)).hasMessageContaining("localhost");
        assertThat(peers).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void engineSelectedClientKeyAuthenticatesTheOperation(boolean localCard) throws Exception {
        URI agent = startAgent(true);
        SSLContextParameters client = tls("client");
        client.createSSLContext(context);
        X509KeyManager delegate = (X509KeyManager) client.getKeyManagers().createKeyManagers()[0];
        KeyManagersParameters keys = new KeyManagersParameters();
        keys.setKeyManager(new AliasedX509ExtendedKeyManager("client", delegate) {
            @Override
            public String chooseClientAlias(String[] types, Principal[] issuers, Socket socket) {
                return null;
            }

            @Override
            public String chooseEngineClientAlias(String[] types, Principal[] issuers, SSLEngine engine) {
                return engine.getHandshakeSession() != null && "localhost".equals(engine.getPeerHost()) ? "client" : null;
            }
        });
        client.setKeyManagers(keys);
        context.getRegistry().bind("client", client);
        String uri = "a2a:" + agent + "?sslContextParameters=#client";
        if (localCard) {
            uri = localCardEndpoint(agent);
        }
        CompletableFuture<Object> first = template.asyncRequestBody(uri, "first");
        CompletableFuture<Object> second = template.asyncRequestBody(uri, "second");
        assertThat(first.get(30, TimeUnit.SECONDS)).isEqualTo("authenticated");
        assertThat(second.get(30, TimeUnit.SECONDS)).isEqualTo("authenticated");
        assertThat(peers).containsExactly(localCard ? "HEAD CN=camel-client" : "CN=camel-client", "CN=camel-client",
                "CN=camel-client");
    }

    @Test
    void retriesFailedCertificateProbeOnTheNextMessage() throws Exception {
        URI origin = startAgent(true);
        HttpsServer agent = servers.getFirst();
        AtomicBoolean dropResponse = new AtomicBoolean(true);
        agent.removeContext("/");
        agent.createContext("/", exchange -> {
            try (exchange) {
                if (!dropResponse.get()) {
                    exchange.sendResponseHeaders(200, -1);
                }
            }
        });
        context.getRegistry().bind("client", tls("client"));
        String uri = localCardEndpoint(origin);

        Exchange failed = template.request(uri, e -> e.getMessage().setBody("first"));
        assertThat(failed.getException()).hasMessageContaining("Cannot check the A2A client certificate");
        assertThat(peers).isEmpty();

        dropResponse.set(false);
        assertThat(template.requestBody(uri, "retry", String.class)).isEqualTo("authenticated");
        assertThat(peers).containsExactly("CN=camel-client");
    }

    private String localCardEndpoint(URI origin) throws Exception {
        context.getRegistry().bind("localCard", A2AJsonMapper.instance().readValue(AGENT_CARD, AgentCard.class));
        return "a2a:local?agentCard=#localCard&sslContextParameters=#client&host=" + origin;
    }

    @Test
    void invalidKeyConfigurationNamesTheEndpointOptionAndPreservesTheCause() {
        SSLContextParameters invalid = tls("client");
        invalid.getKeyManagers().setKeyPassword("wrong-password");
        context.getRegistry().bind("invalid", invalid);
        Throwable failure = catchThrowable(() -> template.requestBody("a2a:agent?sslContextParameters=#invalid", "hello"));
        assertThat(failure).hasMessageContaining("Cannot initialize A2A sslContextParameters");
        assertThat(ObjectHelper.getException(UnrecoverableKeyException.class, failure)).isNotNull();
    }

    @Test
    void globalClientKeyRequiresOptIn() throws Exception {
        URI agent = startAgent(true);
        context.setSSLContextParameters(tls("client"));
        Throwable failure = catchThrowable(() -> template.requestBody("a2a:" + agent, "hello"));
        assertThat(ObjectHelper.getException(SSLHandshakeException.class, failure)).isNotNull();

        context.getComponent("a2a", A2AComponent.class).setUseGlobalSslContextParameters(true);
        assertThat(template.requestBody("a2a:" + agent + "?name=global", "hello", String.class)).isEqualTo("authenticated");
        assertThat(peers).containsExactly("CN=camel-client", "CN=camel-client");
    }

    @Test
    void endpointTrustStoreOverridesGlobalClientKeyAndCannotSatisfyMutualTls() throws Exception {
        URI agent = startAgent(false);
        context.setSSLContextParameters(tls("client"));
        context.getComponent("a2a", A2AComponent.class).setUseGlobalSslContextParameters(true);
        context.getRegistry().bind("trustOnly", tls(null));

        Exchange result
                = template.request("a2a:" + agent + "?sslContextParameters=#trustOnly", e -> e.getMessage().setBody("hello"));
        assertThat(result.getException()).hasMessageContaining("sslContextParameters with a client key");
        assertThat(peers).containsExactly("discovery");
    }

    @Test
    void certificateOnlyKeyStoreCannotSatisfyMutualTls() throws Exception {
        URI agent = startAgent(false);
        context.getRegistry().bind("noPrivateKey", tls("truststore"));

        Exchange result = template.request("a2a:" + agent + "?sslContextParameters=#noPrivateKey",
                e -> e.getMessage().setBody("hello"));
        assertThat(result.getException()).hasMessageContaining("sslContextParameters with a client key");
        assertThat(peers).containsExactly("discovery");
    }

    @Test
    void authenticatedDiscoveryDoesNotSatisfyMutualTlsAtAnotherOrigin() throws Exception {
        URI discovery = startAgent(true);
        URI operation = startAgent(false);
        context.getRegistry().bind("client", tls("client"));

        Exchange result = template.request("a2a:" + discovery + "?sslContextParameters=#client&host=" + operation,
                e -> e.getMessage().setBody("hello"));
        assertThat(result.getException()).hasMessageContaining("sslContextParameters with a client key");
        assertThat(peers).containsExactly("CN=camel-client", "HEAD anonymous");
    }

    @Test
    void clientKeyCannotSatisfyMutualTlsOnAnHttpOperation() throws Exception {
        URI agent = startAgent(true);
        context.getRegistry().bind("client", tls("client"));
        String uri = "a2a:" + agent + "?sslContextParameters=#client&host=http://" + agent.getRawAuthority();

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

        assertThat(result.getException()).hasMessageContaining("TLS key managers")
                .hasMessageContaining("explicit host or HTTP(S) agentCardSource");
    }

    private URI startAgent(boolean requireClientCertificate) throws Exception {
        return startAgent(requireClientCertificate, "server");
    }

    private URI startAgent(boolean requireClientCertificate, String serverKeyStore) throws Exception {
        SSLContext ssl = tls(serverKeyStore).createSSLContext(context);
        HttpsServer server = HttpsServer.create(new InetSocketAddress("localhost", 0), 0);
        servers.add(server);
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
            respond(e, AGENT_CARD);
        });
        server.createContext("/message:send", e -> {
            peers.add(((HttpsExchange) e).getSSLSession().getPeerPrincipal().getName());
            respond(e, """
                    {"message":{"messageId":"reply","role":"agent","parts":[{"text":"authenticated"}]}}
                    """);
        });
        server.createContext("/", e -> {
            try (e) {
                String peer = requireClientCertificate
                        ? ((HttpsExchange) e).getSSLSession().getPeerPrincipal().getName() : "anonymous";
                peers.add(e.getRequestMethod() + " " + peer);
                e.sendResponseHeaders(405, -1);
            }
        });
        server.start();
        return URI.create("https://localhost:" + server.getAddress().getPort());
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
