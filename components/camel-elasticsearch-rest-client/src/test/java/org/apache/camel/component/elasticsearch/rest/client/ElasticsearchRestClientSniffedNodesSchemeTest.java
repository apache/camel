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
package org.apache.camel.component.elasticsearch.rest.client;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.service.ServiceHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * With enableSniffer, the nodes that the sniffer finds are contacted with the scheme of the configured hosts. The
 * configured host answers the read of the nodes with a second server, which then gets the requests of the producer.
 */
class ElasticsearchRestClientSniffedNodesSchemeTest {

    private static final String KEYSTORE = "localhost.p12";
    private static final String KEYSTORE_PASSWORD = "changeit";

    private final AtomicInteger requestsToSniffedNode = new AtomicInteger();
    @TempDir
    Path tempDir;

    private HttpServer configuredHost;
    private HttpServer sniffedNode;

    @AfterEach
    void stopServers() {
        if (configuredHost != null) {
            configuredHost.stop(0);
        }
        if (sniffedNode != null) {
            sniffedNode.stop(0);
        }
    }

    @Test
    void sniffedNodesKeepTheHttpsSchemeOfTheConfiguredHosts() throws Exception {
        startServers(true);

        sendUntilTheSniffedNodeAnswers(true);
    }

    @Test
    void sniffedNodesKeepTheHttpSchemeOfTheConfiguredHosts() throws Exception {
        startServers(false);

        sendUntilTheSniffedNodeAnswers(false);
    }

    @Test
    void mixedSchemesWithSnifferFailOnStart() throws Exception {
        startServers(false);

        try (CamelContext context = new DefaultCamelContext()) {
            ElasticsearchRestClientComponent component = new ElasticsearchRestClientComponent();
            component.setHostAddressesList("http://127.0.0.1:" + configuredHost.getAddress().getPort()
                                           + ",https://127.0.0.1:" + sniffedNode.getAddress().getPort());
            component.setEnableSniffer(true);
            context.addComponent("elasticsearch-rest-client", component);
            context.start();

            Endpoint endpoint = context.getEndpoint("elasticsearch-rest-client:camel?operation=GET_BY_ID&indexName=my_index");
            ElasticsearchRestClientProducer producer = (ElasticsearchRestClientProducer) endpoint.createProducer();
            try {
                assertThrows(IllegalArgumentException.class, producer::start);
            } finally {
                ServiceHelper.stopService(producer);
            }
        }
    }

    private void sendUntilTheSniffedNodeAnswers(boolean https) throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            ElasticsearchRestClientComponent component = new ElasticsearchRestClientComponent();
            component.setHostAddressesList(
                    (https ? "https" : "http") + "://127.0.0.1:" + configuredHost.getAddress().getPort());
            component.setEnableSniffer(true);
            component.setSnifferInterval(3600000);
            if (https) {
                // on this branch the client trusts the certificatePath, which is only applied with the user and password
                component.setCertificatePath(trustedCertificate());
                component.setUser("elastic");
                component.setPassword("changeme");
            }
            context.addComponent("elasticsearch-rest-client", component);
            context.start();

            Endpoint endpoint = context.getEndpoint("elasticsearch-rest-client:camel?operation=GET_BY_ID&indexName=my_index");
            ElasticsearchRestClientProducer producer = (ElasticsearchRestClientProducer) endpoint.createProducer();
            producer.start();
            try {
                // the first read of the nodes runs when the producer starts; once it is done the requests go to the
                // node it found
                await().atMost(20, TimeUnit.SECONDS).pollInterval(200, TimeUnit.MILLISECONDS).ignoreExceptions()
                        .until(() -> {
                            Exchange exchange = endpoint.createExchange();
                            exchange.getMessage().setHeader(ElasticSearchRestClientConstant.ID, "1");
                            producer.process(exchange);
                            return requestsToSniffedNode.get() > 0;
                        });
            } finally {
                producer.stop();
            }
        }
    }

    private void startServers(boolean https) throws Exception {
        sniffedNode = createServer(https);
        sniffedNode.createContext("/", exchange -> answer(exchange, true));
        sniffedNode.start();

        configuredHost = createServer(https);
        configuredHost.createContext("/", exchange -> answer(exchange, false));
        configuredHost.start();
    }

    private void answer(HttpExchange exchange, boolean fromSniffedNode) throws IOException {
        exchange.getRequestBody().readAllBytes();
        exchange.getResponseHeaders().add("X-Elastic-Product", "Elasticsearch");
        if (!exchange.getRequestURI().getPath().startsWith("/_nodes")) {
            if (fromSniffedNode) {
                requestsToSniffedNode.incrementAndGet();
            }
            respond(exchange, "{\"_id\":\"1\",\"found\":true,\"_source\":{}}");
            return;
        }
        int port = sniffedNode.getAddress().getPort();
        String nodes = "{\"nodes\":{\"node-1\":{\"name\":\"node-1\",\"version\":\"9.0.0\",\"roles\":[\"master\",\"data\"],"
                       + "\"http\":{\"bound_address\":[\"127.0.0.1:" + port + "\"],\"publish_address\":\"127.0.0.1:" + port
                       + "\"}}}}";
        respond(exchange, nodes);
    }

    private static void respond(HttpExchange exchange, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static HttpServer createServer(boolean https) throws Exception {
        InetSocketAddress address = new InetSocketAddress("127.0.0.1", 0);
        if (!https) {
            return HttpServer.create(address, 0);
        }
        HttpsServer server = HttpsServer.create(address, 0);
        server.setHttpsConfigurator(new HttpsConfigurator(serverSslContext()));
        return server;
    }

    private static SSLContext serverSslContext() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        try (InputStream in = ElasticsearchRestClientSniffedNodesSchemeTest.class.getClassLoader()
                .getResourceAsStream(KEYSTORE)) {
            keyStore.load(in, KEYSTORE_PASSWORD.toCharArray());
        }
        KeyManagerFactory keyManagerFactory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keyManagerFactory.init(keyStore, KEYSTORE_PASSWORD.toCharArray());
        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(keyManagerFactory.getKeyManagers(), null, null);
        return sslContext;
    }

    /**
     * The certificate of the test key store, written to a file for the certificatePath option.
     */
    private String trustedCertificate() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        try (InputStream in
                = ElasticsearchRestClientSniffedNodesSchemeTest.class.getClassLoader().getResourceAsStream(KEYSTORE)) {
            keyStore.load(in, KEYSTORE_PASSWORD.toCharArray());
        }
        Path file = tempDir.resolve("localhost.crt");
        Files.write(file, keyStore.getCertificate("localhost").getEncoded());
        return "file:" + file;
    }
}
