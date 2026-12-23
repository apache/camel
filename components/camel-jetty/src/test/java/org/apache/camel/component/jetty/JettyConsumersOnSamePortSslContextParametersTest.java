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
package org.apache.camel.component.jetty;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.jsse.KeyManagersParameters;
import org.apache.camel.support.jsse.KeyStoreParameters;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.jsse.SSLContextServerParameters;
import org.apache.camel.support.jsse.TrustManagersParameters;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Consumers on the same host and port share one Jetty connector, so they must use the same SSLContextParameters.
 */
public class JettyConsumersOnSamePortSslContextParametersTest extends BaseJettyTest {

    private static final String PASSWORD = "changeit";

    private final SSLContextParameters serverSsl = serverSslContextParameters(null);

    @BindToRegistry("serverSsl")
    public SSLContextParameters serverSsl() {
        return serverSsl;
    }

    @BindToRegistry("clientCertificateSsl")
    public SSLContextParameters clientCertificateSsl() {
        return serverSslContextParameters("REQUIRE");
    }

    @Test
    public void consumerWithOtherSslContextParametersOnSamePortFailsToStart() throws Exception {
        addRoute("a", "https", "?sslContextParameters=#serverSsl");
        addRoute("b", "https", "?sslContextParameters=#clientCertificateSsl");
        context.getRouteController().startRoute("a");

        assertFailsToStart("b", "with other sslContextParameters");

        assertConnectorUsedByOneConsumer("https");
        assertEquals("a", get(tlsClient(), "https", "a"));
    }

    @Test
    public void consumerWithOtherSslContextParametersFailsToStartInReverseOrder() throws Exception {
        addRoute("a", "https", "?sslContextParameters=#serverSsl");
        addRoute("b", "https", "?sslContextParameters=#clientCertificateSsl");
        context.getRouteController().startRoute("b");

        assertFailsToStart("a", "with other sslContextParameters");
        assertConnectorUsedByOneConsumer("https");
    }

    @Test
    public void consumerWithSslContextParametersJoiningPlainConnectorFailsToStart() throws Exception {
        addRoute("a", "http", "");
        addRoute("b", "http", "?sslContextParameters=#serverSsl");
        context.getRouteController().startRoute("a");

        assertFailsToStart("b", "without sslContextParameters");

        assertConnectorUsedByOneConsumer("http");
        assertEquals("a", get(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(), "http", "a"));
    }

    @Test
    public void consumerWithoutSslContextParametersJoiningTlsConnectorFailsToStart() throws Exception {
        addRoute("a", "http", "?sslContextParameters=#serverSsl");
        addRoute("b", "http", "");
        context.getRouteController().startRoute("a");

        assertFailsToStart("b", "with sslContextParameters");

        assertConnectorUsedByOneConsumer("http");
        assertEquals("a", get(tlsClient(), "https", "a"));
    }

    @Test
    public void consumersWithSameSslContextParametersInstanceShareThePort() throws Exception {
        context.getComponent("jetty", JettyHttpComponent.class).setSslContextParameters(serverSsl);
        addRoute("a", "https", "");
        addRoute("b", "https", "?sslContextParameters=#serverSsl");
        context.getRouteController().startRoute("a");
        context.getRouteController().startRoute("b");

        HttpClient client = tlsClient();
        assertEquals("a", get(client, "https", "a"));
        assertEquals("b", get(client, "https", "b"));
    }

    @Test
    public void restDslWithComponentSslContextParametersSharesThePort() throws Exception {
        context.getComponent("jetty", JettyHttpComponent.class).setSslContextParameters(serverSsl);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                restConfiguration().component("jetty").host("localhost").port(getPort());

                rest().get("/a").to("direct:a").get("/b").to("direct:b");

                from("direct:a").setBody(constant("a"));
                from("direct:b").setBody(constant("b"));
            }
        });

        HttpClient client = tlsClient();
        assertEquals("a", get(client, "https", "a"));
        assertEquals("b", get(client, "https", "b"));
    }

    private void addRoute(String id, String scheme, String options) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("jetty:" + scheme + "://localhost:" + getPort() + "/" + id + options)
                        .routeId(id).autoStartup(false)
                        .setBody(constant(id));
            }
        });
    }

    private void assertFailsToStart(String routeId, String reason) {
        Exception exception = assertThrows(Exception.class, () -> context.getRouteController().startRoute(routeId));
        Throwable cause = exception;
        while (cause != null && !(cause instanceof IllegalArgumentException)) {
            cause = cause.getCause();
        }
        assertNotNull(cause, "Expected an IllegalArgumentException, got " + exception);
        assertTrue(cause.getMessage().contains("localhost:" + getPort() + " was created " + reason), cause.getMessage());
        assertTrue(cause.getMessage().contains("same SSLContextParameters instance"), cause.getMessage());
    }

    private void assertConnectorUsedByOneConsumer(String scheme) {
        // the consumer that failed to start does not release the connector of the running consumer
        JettyHttpComponent.ConnectorRef connectorRef
                = JettyHttpComponent.CONNECTORS.get(scheme + ":localhost:" + getPort());
        assertNotNull(connectorRef, "the connector of the running consumer is still registered");
        assertEquals(1, connectorRef.getRefCount());
    }

    private String get(HttpClient client, String scheme, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(scheme + "://localhost:" + getPort() + "/" + path))
                .timeout(Duration.ofSeconds(10)).build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        return response.body();
    }

    private HttpClient tlsClient() throws Exception {
        SSLContextParameters clientSsl = new SSLContextParameters();
        clientSsl.setTrustManagers(trustManagers());
        return HttpClient.newBuilder()
                .sslContext(clientSsl.createSSLContext(context))
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    private static SSLContextParameters serverSslContextParameters(String clientAuthentication) {
        KeyManagersParameters keyManagers = new KeyManagersParameters();
        keyManagers.setKeyPassword(PASSWORD);
        keyManagers.setKeyStore(localhostKeyStore());

        SSLContextParameters answer = new SSLContextParameters();
        answer.setKeyManagers(keyManagers);
        if (clientAuthentication != null) {
            answer.setTrustManagers(trustManagers());
            SSLContextServerParameters serverParameters = new SSLContextServerParameters();
            serverParameters.setClientAuthentication(clientAuthentication);
            answer.setServerParameters(serverParameters);
        }
        return answer;
    }

    private static TrustManagersParameters trustManagers() {
        TrustManagersParameters trustManagers = new TrustManagersParameters();
        trustManagers.setKeyStore(localhostKeyStore());
        return trustManagers;
    }

    private static KeyStoreParameters localhostKeyStore() {
        KeyStoreParameters keyStore = new KeyStoreParameters();
        keyStore.setResource("jsse/localhost.p12");
        keyStore.setPassword(PASSWORD);
        return keyStore;
    }
}
