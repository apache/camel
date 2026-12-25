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
package org.apache.camel.component.springrabbit.integration;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.springrabbit.SpringRabbitMQComponent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Without the queues option, the consumer consumes a queue with a generated name, which is not durable, exclusive and
 * auto-delete: RabbitMQ deletes it when the consumer stops, and the consumer declares it again when it is resumed. With
 * a CachingConnectionFactory in CONNECTION cache mode, or an AmqpAdmin on another connection factory, it is durable,
 * not exclusive and auto-delete. A quorum queue is durable, not exclusive and not auto-delete.
 */
public class RabbitMQConsumerGeneratedQueueIT extends RabbitMQITSupport {

    private static final Pattern DESTINATION = Pattern.compile("\"destination\":\"([^\"]+)\"");

    private final HttpClient http = HttpClient.newHttpClient();
    // the test publishes with its own connection factory
    private CachingConnectionFactory testConnectionFactory;

    @AfterEach
    void destroyTestConnectionFactory() {
        if (testConnectionFactory != null) {
            testConnectionFactory.destroy();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "DMLC", "SMLC" })
    public void testGeneratedQueue(String containerType) throws Exception {
        String exchange = uniqueName("news") + "-" + containerType;
        String routeId = containerType;
        context.getRouteController().startRoute(routeId);
        testConnectionFactory = (CachingConnectionFactory) createConnectionFactory(false);
        RabbitTemplate rabbitTemplate = new RabbitTemplate(testConnectionFactory);

        MockEndpoint mock = getMockEndpoint("mock:" + containerType);
        mock.expectedBodiesReceived("news 1", "news 2");

        String queue = await().atMost(30, TimeUnit.SECONDS).until(() -> boundQueue(exchange), q -> q != null);
        assertTrue(queue.startsWith("spring.gen-"), queue);
        String json = queueJson(queue);
        assertTrue(json.contains("\"durable\":false"), json);
        assertTrue(json.contains("\"exclusive\":true"), json);
        assertTrue(json.contains("\"auto_delete\":true"), json);
        // concurrentConsumers=2 consume the exclusive queue on the shared connection
        await().atMost(30, TimeUnit.SECONDS).until(() -> queueJson(queue).contains("\"consumers\":2"));

        rabbitTemplate.convertAndSend(exchange, "", "news 1");
        await().atMost(30, TimeUnit.SECONDS).until(() -> mock.getReceivedCounter() == 1);

        // the consumers are cancelled: RabbitMQ deletes the auto-delete queue
        context.getRouteController().suspendRoute(routeId);
        await().atMost(30, TimeUnit.SECONDS).until(() -> queueJson(queue) == null);

        // the consumer declares and binds the same queue again
        context.getRouteController().resumeRoute(routeId);
        await().atMost(30, TimeUnit.SECONDS).until(() -> {
            String q = queueJson(queue);
            return q != null && q.contains("\"consumers\":2");
        });
        assertEquals(queue, boundQueue(exchange));

        rabbitTemplate.convertAndSend(exchange, "", "news 2");
        MockEndpoint.assertIsSatisfied(context, 30, TimeUnit.SECONDS);

        // no queue is left behind
        context.getRouteController().stopRoute(routeId);
        await().atMost(30, TimeUnit.SECONDS).until(() -> queueJson(queue) == null);
    }

    @Test
    public void testGeneratedQueueWithConnectionCacheMode() throws Exception {
        String exchange = uniqueName("news") + "-connection";
        CachingConnectionFactory connectionCache = (CachingConnectionFactory) createConnectionFactory(false);
        connectionCache.setCacheMode(CachingConnectionFactory.CacheMode.CONNECTION);
        try {
            context.getRegistry().bind("connectionCache", connectionCache);
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("spring-rabbitmq:" + exchange + "?exchangeType=fanout&connectionFactory=#connectionCache")
                            .routeId("connection")
                            .to("mock:connection");
                }
            });
            testConnectionFactory = (CachingConnectionFactory) createConnectionFactory(false);
            RabbitTemplate rabbitTemplate = new RabbitTemplate(testConnectionFactory);

            MockEndpoint mock = getMockEndpoint("mock:connection");
            mock.expectedBodiesReceived("news 1");

            // not exclusive, as the consumer does not use the connection that declares the queue, and so durable:
            // RabbitMQ (4.3 or newer by default) rejects a queue that is neither durable nor exclusive
            String queue = await().atMost(30, TimeUnit.SECONDS).until(() -> boundQueue(exchange), q -> q != null);
            assertTrue(queue.startsWith("spring.gen-"), queue);
            String json = queueJson(queue);
            assertTrue(json.contains("\"durable\":true"), json);
            assertTrue(json.contains("\"exclusive\":false"), json);
            assertTrue(json.contains("\"auto_delete\":true"), json);
            await().atMost(30, TimeUnit.SECONDS).until(() -> queueJson(queue).contains("\"consumers\":1"));

            rabbitTemplate.convertAndSend(exchange, "", "news 1");
            MockEndpoint.assertIsSatisfied(context, 30, TimeUnit.SECONDS);

            // the consumer is cancelled: RabbitMQ deletes the auto-delete queue
            context.getRouteController().stopRoute("connection");
            await().atMost(30, TimeUnit.SECONDS).until(() -> queueJson(queue) == null);
        } finally {
            if (context.getRoute("connection") != null) {
                context.getRouteController().stopRoute("connection");
            }
            connectionCache.destroy();
        }
    }

    @Test
    public void testGeneratedQueueWithAdminOnAnotherConnectionFactory() throws Exception {
        String exchange = uniqueName("news") + "-admin";
        // the AmqpAdmin of the component (such as the RabbitAdmin of Spring Boot) is on another connection factory than
        // the one of the endpoint
        CachingConnectionFactory adminConnectionFactory = (CachingConnectionFactory) createConnectionFactory(false);
        CachingConnectionFactory endpointConnectionFactory = (CachingConnectionFactory) createConnectionFactory(false);
        try {
            context.getComponent("spring-rabbitmq", SpringRabbitMQComponent.class)
                    .setAmqpAdmin(new RabbitAdmin(adminConnectionFactory));
            context.getRegistry().bind("endpointConnectionFactory", endpointConnectionFactory);
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("spring-rabbitmq:" + exchange
                         + "?exchangeType=fanout&concurrentConsumers=2&connectionFactory=#endpointConnectionFactory")
                            .routeId("admin")
                            .to("mock:admin");
                }
            });
            testConnectionFactory = (CachingConnectionFactory) createConnectionFactory(false);
            RabbitTemplate rabbitTemplate = new RabbitTemplate(testConnectionFactory);

            MockEndpoint mock = getMockEndpoint("mock:admin");
            mock.expectedBodiesReceived("news 1");

            // not exclusive, as the admin declares it on another connection than the one of the consumers
            String queue = await().atMost(30, TimeUnit.SECONDS).until(() -> boundQueue(exchange), q -> q != null);
            assertTrue(queue.startsWith("spring.gen-"), queue);
            String json = queueJson(queue);
            assertTrue(json.contains("\"durable\":true"), json);
            assertTrue(json.contains("\"exclusive\":false"), json);
            assertTrue(json.contains("\"auto_delete\":true"), json);
            await().atMost(30, TimeUnit.SECONDS).until(() -> queueJson(queue).contains("\"consumers\":2"));

            rabbitTemplate.convertAndSend(exchange, "", "news 1");
            MockEndpoint.assertIsSatisfied(context, 30, TimeUnit.SECONDS);

            // the consumers are cancelled: RabbitMQ deletes the auto-delete queue
            context.getRouteController().stopRoute("admin");
            await().atMost(30, TimeUnit.SECONDS).until(() -> queueJson(queue) == null);
        } finally {
            if (context.getRoute("admin") != null) {
                context.getRouteController().stopRoute("admin");
            }
            adminConnectionFactory.destroy();
            endpointConnectionFactory.destroy();
        }
    }

    @Test
    public void testGeneratedQuorumQueue() throws Exception {
        String exchange = uniqueName("news") + "-quorum";
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("spring-rabbitmq:" + exchange + "?exchangeType=fanout&arg.queue.x-queue-type=quorum")
                        .routeId("quorum")
                        .to("mock:quorum");
            }
        });
        testConnectionFactory = (CachingConnectionFactory) createConnectionFactory(false);
        RabbitTemplate rabbitTemplate = new RabbitTemplate(testConnectionFactory);
        String queue = null;
        try {
            MockEndpoint mock = getMockEndpoint("mock:quorum");
            mock.expectedBodiesReceived("news 1");

            // RabbitMQ declares a quorum queue only as durable, not exclusive and not auto-delete
            queue = await().atMost(30, TimeUnit.SECONDS).until(() -> boundQueue(exchange), q -> q != null);
            assertTrue(queue.startsWith("spring.gen-"), queue);
            String json = queueJson(queue);
            assertTrue(json.contains("\"type\":\"quorum\""), json);
            assertTrue(json.contains("\"durable\":true"), json);
            assertTrue(json.contains("\"exclusive\":false"), json);
            assertTrue(json.contains("\"auto_delete\":false"), json);
            String declared = queue;
            await().atMost(30, TimeUnit.SECONDS).until(() -> queueJson(declared).contains("\"consumers\":1"));

            rabbitTemplate.convertAndSend(exchange, "", "news 1");
            MockEndpoint.assertIsSatisfied(context, 30, TimeUnit.SECONDS);
        } finally {
            if (context.getRoute("quorum") != null) {
                context.getRouteController().stopRoute("quorum");
            }
            // a durable queue that is not auto-delete stays
            if (queue != null) {
                new RabbitAdmin(testConnectionFactory).deleteQueue(queue);
            }
        }
    }

    /**
     * The name of the queue bound to the exchange, with the management API of RabbitMQ.
     */
    private String boundQueue(String exchange) throws Exception {
        String json = send("/api/exchanges/%2F/" + encode(exchange) + "/bindings/source");
        if (json == null) {
            return null;
        }
        List<String> names = new ArrayList<>();
        Matcher destination = DESTINATION.matcher(json);
        while (destination.find()) {
            names.add(destination.group(1));
        }
        return names.size() == 1 ? names.get(0) : null;
    }

    /**
     * The queue as JSON, with the management API of RabbitMQ, or null when it does not exist.
     */
    private String queueJson(String queue) throws Exception {
        return send("/api/queues/%2F/" + encode(queue));
    }

    private static String encode(String name) {
        return URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private String send(String apiPath) throws Exception {
        String credentials = service.managementUsername() + ":" + service.managementPassword();
        HttpResponse<String> response = http.send(
                HttpRequest.newBuilder(URI.create(service.managementUri() + apiPath))
                        .header("Authorization",
                                "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8)))
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 404) {
            return null;
        }
        assertEquals(2, response.statusCode() / 100, response.body());
        return response.body();
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // one route per container type, on its own exchange; the test starts the one it uses
                for (String type : new String[] { "DMLC", "SMLC" }) {
                    from("spring-rabbitmq:" + uniqueName("news") + "-" + type
                         + "?exchangeType=fanout&concurrentConsumers=2&messageListenerContainerType=" + type)
                            .routeId(type).autoStartup(false)
                            .to("mock:" + type);
                }
            }
        };
    }
}
