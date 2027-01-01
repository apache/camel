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
package org.apache.camel.component.graphql;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.camel.Consumer;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.graphql.server.GraphqlSubscriptionServer;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GraphqlSubscriptionConsumerTest extends CamelTestSupport {

    @Test
    void shouldCreateGraphqlSubscriptionConsumer() throws Exception {
        GraphqlEndpoint endpoint = context.getEndpoint("graphql://ws://localhost/graphql", GraphqlEndpoint.class);
        try (Consumer consumer = endpoint.createConsumer(exchange -> {
        })) {
            assertInstanceOf(GraphqlConsumer.class, consumer);
        }
    }

    @Test
    void shouldRejectInvalidAuthorizationWithoutExposingTheToken() throws Exception {
        GraphqlEndpoint endpoint = context.getEndpoint(
                "graphql://wss://localhost/graphql?queryFile=bookAdded.graphql&accessToken=test-token", GraphqlEndpoint.class);
        endpoint.setAccessToken("test-token\r\n");
        try (Consumer consumer = endpoint.createConsumer(exchange -> {
        })) {
            assertFalse(consumer.toString().contains("test-token"));
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class, consumer::start);
            assertEquals("Invalid GraphQL Authorization header", error.getMessage());
            assertNull(error.getCause());
        }
    }

    @Test
    void shouldWaitForAcknowledgementBeforeSubscribing() throws Exception {
        try (GraphqlSubscriptionServer server = new GraphqlSubscriptionServer()) {
            server.disableAutoAcknowledge();
            GraphqlEndpoint endpoint
                    = context.getEndpoint(server.start() + "?queryFile=bookAdded.graphql", GraphqlEndpoint.class);
            try (Consumer consumer = endpoint.createConsumer(exchange -> {
            })) {
                CompletableFuture<Void> started = CompletableFuture.runAsync(consumer::start);
                assertEquals("connection_init", server.receive().get("type"));
                // A ping is legal before the ack. The next client message must be pong, never subscribe.
                server.send("{\"type\":\"ping\"}");
                assertEquals("pong", server.receive().get("type"));
                server.send("{\"type\":\"connection_ack\"}");
                started.get(10, TimeUnit.SECONDS);
                assertEquals("subscribe", server.receive().get("type"));
            }
            assertEquals("complete", server.receive().get("type"));
            assertEquals(1000, server.closeCode());
        }
    }

    @Test
    void shouldRequireSubscriptionDocumentAtStartup() throws Exception {
        GraphqlEndpoint endpoint = context.getEndpoint("graphql://ws://localhost/graphql", GraphqlEndpoint.class);
        try (Consumer consumer = endpoint.createConsumer(exchange -> {
        })) {
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class, consumer::start);
            assertEquals("GraphQL subscriptions require query or queryFile", error.getMessage());
        }
    }

    @Test
    void shouldDeliverSubscriptionEventsInOrderAndUnsubscribeOnStop() throws Exception {
        try (GraphqlSubscriptionServer server = new GraphqlSubscriptionServer()) {
            String uri = server.start();
            String query = "subscription Books($id: ID!) { bookAdded(id: $id) { name } }";
            JsonObject variables = new JsonObject();
            variables.put("id", "book-1");
            context.getRegistry().bind("bookVariables", variables);
            MockEndpoint result = getMockEndpoint("mock:books");
            result.expectedBodiesReceived("{\"data\":{\"bookAdded\":{\"name\":\"One\"}}}",
                    "{\"data\":{\"bookAdded\":null},\"errors\":[{\"message\":\"Unavailable\"}]}");
            result.expectedHeaderReceived(Exchange.CONTENT_TYPE, "application/json");

            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(uri + "?query=" + query + "&operationName=Books&variables=#bookVariables&accessToken=test-token")
                            .routeId("books").to(result);
                }
            });

            assertEquals("connection_init", server.receive().get("type"));
            assertEquals("Bearer test-token", server.authorization());
            JsonObject subscribe = server.receive();
            assertEquals("subscribe", subscribe.get("type"));
            String id = subscribe.getString("id");
            assertNotNull(id);
            JsonObject payload = subscribe.getJsonObject("payload");
            assertEquals(query, payload.get("query"));
            assertEquals("Books", payload.get("operationName"));
            assertEquals(variables, payload.get("variables"));

            server.send("{\"type\":\"ping\",\"payload\":{\"token\":\"abc\"}}");
            JsonObject pong = server.receive();
            assertEquals("pong", pong.get("type"));
            assertEquals("abc", pong.pathString("payload.token"));
            server.send("{\"id\":\"other\",\"type\":\"next\",\"payload\":{\"data\":{}}}");
            server.sendFragments("{\"id\":\"" + id + "\",\"type\":\"next\",\"pay",
                    "load\":{\"data\":{\"bookAdded\":{\"name\":\"One\"}}}}");
            server.send("{\"id\":\"" + id + "\",\"type\":\"next\",\"payload\":{\"data\":{\"bookAdded\":null},"
                        + "\"errors\":[{\"message\":\"Unavailable\"}]}}");
            result.assertIsSatisfied();
            assertNull(result.getExchanges().get(0).getMessage().getHeader(GraphqlConstants.AUTHORIZATION));

            context.getRouteController().stopRoute("books");
            JsonObject complete = server.receive();
            assertEquals("complete", complete.get("type"));
            assertEquals(id, complete.get("id"));
            assertEquals(1000, server.closeCode());
        }
    }

    @Test
    void shouldCloseOnServerCompletionWithoutDeliveringAControlMessage() throws Exception {
        try (GraphqlSubscriptionServer server = new GraphqlSubscriptionServer()) {
            GraphqlEndpoint endpoint
                    = context.getEndpoint(server.start() + "?queryFile=bookAdded.graphql", GraphqlEndpoint.class);
            MockEndpoint result = getMockEndpoint("mock:complete");
            try (GraphqlConsumer consumer = (GraphqlConsumer) endpoint.createConsumer(result.createProducer())) {
                consumer.start();
                assertEquals(HealthCheck.State.UP, consumer.getHealthCheck().call().getState());
                assertEquals("connection_init", server.receive().get("type"));
                JsonObject subscribe = server.receive();
                assertEquals("subscription { bookAdded { name } }", subscribe.pathString("payload.query").trim());
                server.send("{\"type\":\"complete\",\"id\":\"" + subscribe.getString("id") + "\"}");
                assertEquals(1000, server.closeCode());
                assertEquals(0, result.getReceivedCounter());
                HealthCheck.Result health = consumer.getHealthCheck().call();
                assertEquals(HealthCheck.State.DOWN, health.getState());
                assertTrue(health.getError().isEmpty());

                consumer.stop();
                assertEquals(HealthCheck.State.UNKNOWN, consumer.getHealthCheck().call().getState());
                consumer.start();
                assertEquals("connection_init", server.receive().get("type"));
                assertEquals("subscribe", server.receive().get("type"));
                assertEquals(HealthCheck.State.UP, consumer.getHealthCheck().call().getState());
            }
            assertEquals("complete", server.receive().get("type"));
            assertEquals(1000, server.closeCode());
        }
    }

    @Test
    void shouldBridgeSubscriptionErrorsToTheRouteErrorHandler() throws Exception {
        try (GraphqlSubscriptionServer server = new GraphqlSubscriptionServer()) {
            String uri = server.start();
            MockEndpoint errors = getMockEndpoint("mock:errors");
            errors.expectedMessageCount(1);
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    onException(IOException.class).handled(true).to(errors);
                    from(uri + "?query=subscription { bookAdded { name } }&bridgeErrorHandler=true")
                            .routeId("rejected").to("mock:unexpected");
                }
            });

            assertEquals("connection_init", server.receive().get("type"));
            String id = server.receive().getString("id");
            server.send("{\"type\":\"error\",\"id\":\"" + id + "\",\"payload\":[{\"message\":\"Invalid operation\"}]}");
            errors.assertIsSatisfied();
            assertEquals(1000, server.closeCode());
            GraphqlSubscriptionException error = errors.getExchanges().get(0)
                    .getProperty(Exchange.EXCEPTION_CAUGHT, GraphqlSubscriptionException.class);
            assertEquals("Invalid operation", error.getErrors().getJsonObject(0).get("message"));
            assertFalse(error.toString().contains("Invalid operation"));
            GraphqlConsumer consumer = (GraphqlConsumer) context.getRoute("rejected").getConsumer();
            HealthCheck.Result health = consumer.getHealthCheck().call();
            assertEquals(HealthCheck.State.DOWN, health.getState());
            assertSame(error, health.getError().orElseThrow());
            assertFalse(health.getMessage().orElseThrow().contains("Invalid operation"));
            assertEquals(0, getMockEndpoint("mock:unexpected").getReceivedCounter());
        }
    }

    @Test
    void shouldReportAnUnexpectedDisconnectWithoutLoggingTheServerReason() throws Exception {
        try (GraphqlSubscriptionServer server = new GraphqlSubscriptionServer()) {
            String uri = server.start();
            MockEndpoint errors = getMockEndpoint("mock:disconnect");
            errors.expectedMessageCount(1);
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    onException(IOException.class).handled(true).to(errors);
                    from(uri + "?queryFile=bookAdded.graphql&bridgeErrorHandler=true")
                            .routeId("disconnect").to("mock:unexpected");
                }
            });
            assertEquals("connection_init", server.receive().get("type"));
            assertEquals("subscribe", server.receive().get("type"));
            server.closeConnection(1011, "sensitive server details");
            errors.assertIsSatisfied();
            GraphqlConsumer consumer = (GraphqlConsumer) context.getRoute("disconnect").getConsumer();
            assertEquals(HealthCheck.State.DOWN, consumer.getHealthCheck().call().getState());
            context.getRouteController().stopRoute("disconnect");
            Throwable failure = errors.getExchanges().get(0).getProperty(Exchange.EXCEPTION_CAUGHT, Throwable.class);
            assertEquals("GraphQL WebSocket closed with status 1011", failure.getMessage());
            assertEquals(0, getMockEndpoint("mock:unexpected").getReceivedCounter());
            assertEquals(1, errors.getReceivedCounter());
        }
    }

    @Test
    void shouldCleanupConnectionWhenAcknowledgementTimesOut() throws Exception {
        try (GraphqlSubscriptionServer server = new GraphqlSubscriptionServer()) {
            server.disableAutoAcknowledge();
            GraphqlEndpoint endpoint = context.getEndpoint(
                    server.start() + "?queryFile=bookAdded.graphql&connectionInitWaitTimeout=300", GraphqlEndpoint.class);

            try (Consumer consumer = endpoint.createConsumer(exchange -> {
            })) {

                CompletableFuture<Void> started = CompletableFuture.runAsync(consumer::start);
                assertEquals("connection_init", server.receive().get("type"));
                ExecutionException failure = assertThrows(
                        ExecutionException.class,
                        () -> started.get(5, TimeUnit.SECONDS));
                Throwable cause = failure;
                while (cause.getCause() != null) {
                    cause = cause.getCause();
                }
                assertInstanceOf(TimeoutException.class, cause);

                // Startup must close the connection before the consumer is explicitly closed.
                assertTrue(server.closeCode() >= 1000,
                        "WebSocket must close after acknowledgement timeout");
            }
        }
    }

    @Test
    void shouldRejectNonPositiveSubscriptionLimits() {
        GraphqlEndpoint endpoint = context.getEndpoint("graphql://ws://localhost/graphql", GraphqlEndpoint.class);
        assertEquals(10000, endpoint.getConnectionInitWaitTimeout());
        assertThrows(IllegalArgumentException.class, () -> endpoint.setConnectionInitWaitTimeout(0));
        assertThrows(IllegalArgumentException.class, () -> endpoint.setWebSocketTimeout(-1));
        assertThrows(IllegalArgumentException.class, () -> endpoint.setMaxMessageSize(0));
        assertThrows(IllegalArgumentException.class, () -> endpoint.setQueueSize(-1));
    }
}
