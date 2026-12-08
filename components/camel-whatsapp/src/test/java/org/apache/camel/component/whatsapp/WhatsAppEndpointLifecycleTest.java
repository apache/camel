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
package org.apache.camel.component.whatsapp;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import com.sun.net.httpserver.HttpServer;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.whatsapp.model.MessageResponse;
import org.apache.camel.component.whatsapp.model.TextMessage;
import org.apache.camel.component.whatsapp.model.TextMessageRequest;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An endpoint can be stopped and started again: it must close and recreate only the HttpClient and the WhatsAppService
 * that it created itself, and keep the ones that the user set, which it does not own.
 */
class WhatsAppEndpointLifecycleTest extends CamelTestSupport {

    private HttpServer server;
    private final HttpClient userClient = HttpClient.newHttpClient();
    private final WhatsAppService userService = (exchange, callback, message) -> callback.done(true);

    @Override
    protected void setupResources() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            byte[] body = "{\"messaging_product\":\"whatsapp\",\"messages\":[{\"id\":\"wamid.1\"}]}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @Override
    protected void cleanupResources() {
        server.stop(0);
        userClient.close();
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        WhatsAppComponent component = new WhatsAppComponent();
        component.setAuthorizationToken("token");
        context.addComponent("whatsapp", component);
        return context;
    }

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("userClient", userClient);
        registry.bind("userService", userService);
    }

    @Test
    void closesAndRecreatesTheClientAndServiceItCreated() throws Exception {
        WhatsAppEndpoint endpoint = endpointOf("default");
        HttpClient createdClient = endpoint.getHttpClient();
        WhatsAppService createdService = endpoint.getWhatsappService();

        endpoint.stop();

        // the client is shut down, not only dropped, so that its threads and connections are released
        assertThat(createdClient.awaitTermination(Duration.ofSeconds(10))).isTrue();

        endpoint.start();

        assertThat(endpoint.getHttpClient()).isNotNull().isNotSameAs(createdClient);
        // a service kept from before the restart would still use the closed client
        assertThat(endpoint.getWhatsappService()).isNotNull().isNotSameAs(createdService);
        Exchange exchange = template.asyncSend("direct:default", e -> e.getIn().setBody(textMessage()))
                .get(30, TimeUnit.SECONDS);
        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getBody()).isInstanceOf(MessageResponse.class);
    }

    @Test
    void keepsTheClientOfTheUser() throws Exception {
        WhatsAppEndpoint endpoint = endpointOf("userClient");
        assertThat(endpoint.getHttpClient()).isSameAs(userClient);

        endpoint.stop();
        endpoint.start();

        // the endpoint does not own the client of the user: it neither closes it nor replaces it with a default one
        assertThat(userClient.isTerminated()).isFalse();
        assertThat(endpoint.getHttpClient()).isSameAs(userClient);
        Exchange exchange = template.asyncSend("direct:userClient", e -> e.getIn().setBody(textMessage()))
                .get(30, TimeUnit.SECONDS);
        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getBody()).isInstanceOf(MessageResponse.class);
    }

    @Test
    void keepsTheServiceOfTheUser() throws Exception {
        WhatsAppEndpoint endpoint = endpointOf("userService");
        assertThat(endpoint.getWhatsappService()).isSameAs(userService);

        endpoint.stop();
        endpoint.start();

        assertThat(endpoint.getWhatsappService()).isSameAs(userService);
        // only the built-in service needs a client: creating one here would start threads that nothing uses
        assertThat(endpoint.getHttpClient()).isNull();
    }

    @Test
    void stopDoesNotWaitForARequestThatIsNeverAnswered() throws Exception {
        try (ServerSocket silentServer = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            silentServer.setSoTimeout(30000);
            // without a request timeout, nothing but the stop of the endpoint can end the request
            WhatsAppEndpoint endpoint = context.getEndpoint(
                    "whatsapp:123?requestTimeout=0&baseUri=http://localhost:" + silentServer.getLocalPort(),
                    WhatsAppEndpoint.class);
            CompletableFuture<Exchange> response
                    = template.asyncSend(endpoint, e -> e.getIn().setBody(textMessage()));

            try (Socket connection = silentServer.accept()) {
                // the request is in flight once the server has received it
                assertThat(connection.getInputStream().read()).isNotEqualTo(-1);

                CompletableFuture<Void> stop = CompletableFuture.runAsync(endpoint::stop);

                assertThat(stop).succeedsWithin(10, TimeUnit.SECONDS);
                // the aborted request must still complete its exchange, as failed
                assertThat(response.get(10, TimeUnit.SECONDS).getException()).isNotNull();
            }
        }
    }

    private WhatsAppEndpoint endpointOf(String name) {
        return context.getEndpoint(uriOf(name), WhatsAppEndpoint.class);
    }

    private String uriOf(String name) {
        String baseUri = "http://localhost:" + server.getAddress().getPort();
        return switch (name) {
            case "default" -> "whatsapp:123?baseUri=" + baseUri;
            case "userClient" -> "whatsapp:123?httpClient=#userClient&baseUri=" + baseUri;
            default -> "whatsapp:123?whatsappService=#userService";
        };
    }

    private static TextMessageRequest textMessage() {
        TextMessageRequest request = new TextMessageRequest();
        request.setTo("15550001111");
        request.setText(new TextMessage());
        request.getText().setBody("Hello");
        return request;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:default").to(uriOf("default"));
                from("direct:userClient").to(uriOf("userClient"));
                from("direct:userService").to(uriOf("userService"));
            }
        };
    }
}
