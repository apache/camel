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
package org.apache.camel.component.weaviate;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.weaviate.client6.v1.api.WeaviateClient;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The client option: a single WeaviateClient bean in the registry is autowired, and the option can be set on the
 * endpoint. No host is configured, so without the client the endpoint cannot create one. A fake Weaviate, its REST API
 * on a JDK HttpServer, records the requests of the client.
 */
class WeaviateClientOptionTest extends CamelTestSupport {

    private static final String ID = "6f0b5a6e-4b5e-4b8e-9d5e-0a8c7a2a9a11";

    private final List<String> restRequests = new CopyOnWriteArrayList<>();
    private HttpServer rest;
    private WeaviateClient client;
    private WeaviateClient otherClient;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        rest = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        rest.createContext("/", this::handle);
        rest.start();
        client = connect();

        CamelContext context = super.createCamelContext();
        context.getRegistry().bind("myClient", client);
        return context;
    }

    @AfterEach
    void stopFakeWeaviate() throws Exception {
        if (otherClient != null) {
            otherClient.close();
        }
        client.close();
        rest.stop(0);
    }

    @Test
    void autowiredClient() {
        assertThat(context.getComponent("weaviate", WeaviateVectorDbComponent.class).getConfiguration().getClient())
                .isSameAs(client);
        assertThat(context.getEndpoint("weaviate:Articles", WeaviateVectorDbEndpoint.class).getClient()).isSameAs(client);

        Exchange result = fluentTemplate.to("weaviate:Articles?action=DELETE_BY_ID")
                .withHeader(WeaviateVectorDbHeaders.INDEX_ID, ID)
                .request(Exchange.class);

        assertThat(result.getException()).isNull();
        assertThat(restRequests).anyMatch(request -> request.startsWith("DELETE /v1/objects/Articles/" + ID));
    }

    @Test
    void clientOnTheEndpoint() throws Exception {
        otherClient = connect();
        context.getRegistry().bind("otherClient", otherClient);

        WeaviateVectorDbEndpoint endpoint
                = context.getEndpoint("weaviate:Articles?client=#otherClient", WeaviateVectorDbEndpoint.class);

        assertThat(endpoint.getConfiguration().getClient()).isSameAs(otherClient);
        assertThat(endpoint.getClient()).isSameAs(otherClient);
    }

    @Test
    void theClientIsNotClosedWhenTheEndpointStops() throws Exception {
        WeaviateVectorDbEndpoint endpoint = context.getEndpoint("weaviate:Articles", WeaviateVectorDbEndpoint.class);
        assertThat(endpoint.getClient()).isSameAs(client);

        endpoint.stop();

        assertThat(client.isLive()).isTrue();
    }

    private WeaviateClient connect() {
        return WeaviateClient.connectToCustom(conn -> conn.scheme("http")
                .httpHost("localhost")
                .httpPort(rest.getAddress().getPort())
                .grpcHost("localhost")
                .grpcPort(rest.getAddress().getPort()));
    }

    private void handle(HttpExchange http) throws IOException {
        String body = new String(http.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String path = http.getRequestURI().getPath();
        restRequests.add(http.getRequestMethod() + " " + path + " " + body);
        String response;
        if (path.endsWith("/meta")) {
            response = "{\"hostname\":\"http://[::]:8080\",\"version\":\"1.37.4\",\"modules\":{}}";
        } else {
            response = "";
        }
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        http.getResponseHeaders().add("Content-Type", "application/json");
        http.sendResponseHeaders(response.isEmpty() ? 204 : 200, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            http.getResponseBody().write(bytes);
        }
        http.close();
    }
}
