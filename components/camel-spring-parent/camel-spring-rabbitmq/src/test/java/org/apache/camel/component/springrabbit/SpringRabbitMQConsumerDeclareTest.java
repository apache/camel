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
package org.apache.camel.component.springrabbit;

import java.io.IOException;
import java.net.ConnectException;
import java.net.ServerSocket;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.CamelContext;
import org.apache.camel.FailedToStartRouteException;
import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Exchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.Connection;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionListener;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.AbstractMessageListenerContainer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * With {@code autoDeclare=true} (the default), the consumer declares the exchange, queue and binding when it starts,
 * and again on every new connection of the connection factory. When RabbitMQ is not available, the consumer starts
 * anyway, unless {@code testConnectionOnStartup} is enabled.
 */
class SpringRabbitMQConsumerDeclareTest {

    private final List<AbstractMessageListenerContainer> containers = new CopyOnWriteArrayList<>();
    private CamelContext context;
    private BrokerDownConnectionFactory brokerDown;

    @BeforeEach
    void setUp() {
        context = new DefaultCamelContext();
    }

    @AfterEach
    void tearDown() {
        context.stop();
        if (brokerDown != null) {
            brokerDown.destroy();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "DMLC", "SMLC" })
    void consumerStartsWhileTheBrokerIsDown(String containerType) throws Exception {
        brokerDown();
        addRoute("spring-rabbitmq:orders?connectionFactory=#cf&queues=orders&routingKey=new"
                 + "&messageListenerContainerType=" + containerType);

        assertDoesNotThrow(() -> context.start());
        assertEquals(ServiceStatus.Started, context.getRouteController().getRouteStatus("orders"));
    }

    @Test
    void consumerFailsToStartWhileTheBrokerIsDownWithTestConnectionOnStartup() throws Exception {
        brokerDown();
        addRoute("spring-rabbitmq:orders?connectionFactory=#cf&queues=orders&routingKey=new&testConnectionOnStartup=true");

        assertThrows(FailedToStartRouteException.class, () -> context.start());
    }

    @Test
    void consumerFailsToStartWhileTheBrokerIsDownWhenConnectionsAreCached() throws Exception {
        // as RabbitAdmin, the consumer does not declare on new connections with this cache mode: it declares on start only
        brokerDown().setCacheMode(CachingConnectionFactory.CacheMode.CONNECTION);
        addRoute("spring-rabbitmq:orders?connectionFactory=#cf&queues=orders&routingKey=new");

        assertThrows(FailedToStartRouteException.class, () -> context.start());
    }

    @Test
    void consumerDeclaresOnEveryNewConnection() throws Exception {
        ConnectionFactory cf = connectedConnectionFactory();
        AmqpAdmin admin = admin();
        addRoute("spring-rabbitmq:orders?connectionFactory=#cf&queues=orders&routingKey=new&autoStartup=false");

        context.start();

        // once, although the connection factory called the listener when it was added, as a connected one does
        ConnectionListener listener = connectionListener(cf);
        verify(admin).declareExchange(any(Exchange.class));
        verify(admin).declareQueue(any(Queue.class));
        verify(admin).declareBinding(any(Binding.class));

        listener.onCreate(mock(Connection.class));
        listener.onCreate(mock(Connection.class));

        verify(admin, times(3)).declareExchange(any(Exchange.class));
        ArgumentCaptor<Queue> queues = ArgumentCaptor.forClass(Queue.class);
        verify(admin, times(3)).declareQueue(queues.capture());
        assertEquals(List.of("orders", "orders", "orders"), queues.getAllValues().stream().map(Queue::getName).toList());
        verify(admin, times(3)).declareBinding(any(Binding.class));

        context.getRouteController().stopRoute("orders");
        verify(cf).removeConnectionListener(listener);
    }

    @Test
    void consumerDeclaresTheQueueItGeneratedOnEveryNewConnection() throws Exception {
        ConnectionFactory cf = connectedConnectionFactory();
        AmqpAdmin admin = admin();
        // no queues: the consumer declares a queue with a generated name
        addRoute("spring-rabbitmq:orders?connectionFactory=#cf&routingKey=new&autoStartup=false");

        context.start();
        connectionListener(cf).onCreate(mock(Connection.class));

        ArgumentCaptor<Queue> queues = ArgumentCaptor.forClass(Queue.class);
        verify(admin, times(2)).declareQueue(queues.capture());
        String generated = queues.getAllValues().get(0).getName();
        assertEquals(generated, queues.getAllValues().get(1).getName());
        ArgumentCaptor<Binding> bindings = ArgumentCaptor.forClass(Binding.class);
        verify(admin, times(2)).declareBinding(bindings.capture());
        assertEquals(List.of(generated, generated),
                bindings.getAllValues().stream().map(Binding::getDestination).toList());
    }

    @ParameterizedTest
    @ValueSource(strings = { "DMLC", "SMLC" })
    void consumerWithoutQueuesDeclaresTheSameQueueOnEveryNewConnectionWhenTheBrokerIsDownAtStart(String containerType)
            throws Exception {
        BrokerDownConnectionFactory cf = brokerDown();
        // a RabbitAdmin on the connection factory of the consumer: the generated queue is exclusive
        AmqpAdmin admin = rabbitAdmin(cf);
        // the declaration at start fails as the broker is down; it is up for the next ones
        doThrow(new AmqpConnectException(new ConnectException("Connection refused"))).doNothing()
                .when(admin).declareExchange(any(Exchange.class));
        // no queues: the consumer consumes a queue with a generated name
        addRoute("spring-rabbitmq:orders?connectionFactory=#cf&routingKey=new&messageListenerContainerType="
                 + containerType);

        context.start();
        assertEquals(ServiceStatus.Started, context.getRouteController().getRouteStatus("orders"));
        AbstractMessageListenerContainer container = containers.get(0);
        // the running container consumes that queue already, so that it connects to the broker by itself
        String[] queueNamesAtStart = container.getQueueNames();

        // the broker is up: each new connection declares the queue again
        ConnectionListener listener = cf.connectionListener();
        listener.onCreate(mock(Connection.class));
        listener.onCreate(mock(Connection.class));

        ArgumentCaptor<Queue> queues = ArgumentCaptor.forClass(Queue.class);
        verify(admin, times(2)).declareQueue(queues.capture());
        String generated = queues.getAllValues().get(0).getName();
        assertTrue(generated.startsWith("spring.gen-"), generated);
        // the same queue, with the flags of a generated queue: not durable, auto-delete, exclusive
        for (Queue queue : queues.getAllValues()) {
            assertEquals(generated, queue.getName());
            assertFalse(queue.isDurable());
            assertTrue(queue.isAutoDelete());
            assertTrue(queue.isExclusive());
        }
        ArgumentCaptor<Binding> bindings = ArgumentCaptor.forClass(Binding.class);
        verify(admin, times(2)).declareBinding(bindings.capture());
        assertEquals(List.of(generated, generated),
                bindings.getAllValues().stream().map(Binding::getDestination).toList());
        assertArrayEquals(new String[] { generated }, queueNamesAtStart);
        assertArrayEquals(new String[] { generated }, container.getQueueNames());
    }

    @Test
    void consumerWithoutAutoDeclareDoesNotListenToNewConnections() throws Exception {
        ConnectionFactory cf = connectedConnectionFactory();
        AmqpAdmin admin = admin();
        addRoute("spring-rabbitmq:orders?connectionFactory=#cf&queues=orders&routingKey=new&autoStartup=false"
                 + "&autoDeclare=false");

        context.start();

        verify(cf, never()).addConnectionListener(any(ConnectionListener.class));
        verify(admin, never()).declareQueue(any(Queue.class));
    }

    @ParameterizedTest
    @ValueSource(strings = { "fanout", "headers" })
    void deadLetterQueueIsBoundWithAnEmptyRoutingKeyWithoutDeadLetterRoutingKey(String type) throws Exception {
        connectedConnectionFactory();
        AmqpAdmin admin = admin();
        addRoute("spring-rabbitmq:orders?connectionFactory=#cf&queues=orders&autoStartup=false"
                 + "&deadLetterExchange=orders.dlx&deadLetterQueue=orders.dlq&deadLetterExchangeType=" + type);

        context.start();

        ArgumentCaptor<Exchange> exchanges = ArgumentCaptor.forClass(Exchange.class);
        verify(admin, times(2)).declareExchange(exchanges.capture());
        assertEquals("orders.dlx", exchanges.getAllValues().get(0).getName());
        assertEquals(type, exchanges.getAllValues().get(0).getType());
        Binding binding = deadLetterBinding(admin);
        assertEquals("orders.dlq", binding.getDestination());
        assertEquals("orders.dlx", binding.getExchange());
        assertEquals("", binding.getRoutingKey());
        // the consumer queue dead-letters with the original routing key
        Queue queue = consumerQueue(admin);
        assertEquals("orders.dlx", queue.getArguments().get("x-dead-letter-exchange"));
        assertFalse(queue.getArguments().containsKey("x-dead-letter-routing-key"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "direct", "fanout", "headers", "topic" })
    void deadLetterQueueIsBoundWithDeadLetterRoutingKey(String type) throws Exception {
        connectedConnectionFactory();
        AmqpAdmin admin = admin();
        addRoute("spring-rabbitmq:orders?connectionFactory=#cf&queues=orders&autoStartup=false"
                 + "&deadLetterExchange=orders.dlx&deadLetterQueue=orders.dlq&deadLetterRoutingKey=dead"
                 + "&deadLetterExchangeType=" + type);

        context.start();

        assertEquals("dead", deadLetterBinding(admin).getRoutingKey());
        assertEquals("dead", consumerQueue(admin).getArguments().get("x-dead-letter-routing-key"));
    }

    @Test
    void deadLetterQueueIsBoundWithTheDeadLetterRoutingKeyQueueArgument() throws Exception {
        connectedConnectionFactory();
        AmqpAdmin admin = admin();
        addRoute("spring-rabbitmq:orders?connectionFactory=#cf&queues=orders&autoStartup=false"
                 + "&deadLetterExchange=orders.dlx&deadLetterQueue=orders.dlq&arg.queue.x-dead-letter-routing-key=dead");

        context.start();

        assertEquals("dead", deadLetterBinding(admin).getRoutingKey());
        assertEquals("dead", consumerQueue(admin).getArguments().get("x-dead-letter-routing-key"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "direct", "topic" })
    void consumerFailsToStartWithDeadLetterQueueWithoutDeadLetterRoutingKey(String type) throws Exception {
        connectedConnectionFactory();
        AmqpAdmin admin = admin();
        addRoute("spring-rabbitmq:orders?connectionFactory=#cf&queues=orders&autoStartup=false"
                 + "&deadLetterExchange=orders.dlx&deadLetterQueue=orders.dlq&deadLetterExchangeType=" + type);

        Exception e = assertThrows(FailedToStartRouteException.class, () -> context.start());

        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, rootCause(e));
        assertEquals("Configure the deadLetterRoutingKey option to bind the deadLetterQueue orders.dlq to the " + type
                     + " deadLetterExchange orders.dlx (only a fanout or headers exchange does not need it)",
                cause.getMessage());
        // nothing is declared
        verify(admin, never()).declareExchange(any(Exchange.class));
        verify(admin, never()).declareQueue(any(Queue.class));
        verify(admin, never()).declareBinding(any(Binding.class));
    }

    @Test
    void deadLetterExchangeWithoutDeadLetterQueueNeedsNoDeadLetterRoutingKey() throws Exception {
        connectedConnectionFactory();
        AmqpAdmin admin = admin();
        addRoute("spring-rabbitmq:orders?connectionFactory=#cf&queues=orders&autoStartup=false"
                 + "&deadLetterExchange=orders.dlx");

        context.start();

        verify(admin, times(2)).declareExchange(any(Exchange.class));
        ArgumentCaptor<Binding> bindings = ArgumentCaptor.forClass(Binding.class);
        verify(admin).declareBinding(bindings.capture());
        assertEquals("orders", bindings.getValue().getDestination());
    }

    private static Binding deadLetterBinding(AmqpAdmin admin) {
        ArgumentCaptor<Binding> bindings = ArgumentCaptor.forClass(Binding.class);
        verify(admin, times(2)).declareBinding(bindings.capture());
        // the dead letter queue is declared first
        return bindings.getAllValues().get(0);
    }

    private static Queue consumerQueue(AmqpAdmin admin) {
        ArgumentCaptor<Queue> queues = ArgumentCaptor.forClass(Queue.class);
        verify(admin, times(2)).declareQueue(queues.capture());
        assertEquals(List.of("orders.dlq", "orders"), queues.getAllValues().stream().map(Queue::getName).toList());
        return queues.getAllValues().get(1);
    }

    private static Throwable rootCause(Throwable e) {
        Throwable answer = e;
        while (answer.getCause() != null) {
            answer = answer.getCause();
        }
        return answer;
    }

    private BrokerDownConnectionFactory brokerDown() throws IOException {
        // nothing listens on this port
        brokerDown = new BrokerDownConnectionFactory(closedPort());
        context.getRegistry().bind("cf", brokerDown);
        DefaultListenerContainerFactory factory = new DefaultListenerContainerFactory();
        context.getComponent("spring-rabbitmq", SpringRabbitMQComponent.class).setListenerContainerFactory(endpoint -> {
            AbstractMessageListenerContainer container = factory.createListenerContainer(endpoint);
            // the container retries to connect meanwhile: a short interval so that it stops quickly
            container.setRecoveryInterval(100);
            containers.add(container);
            return container;
        });
        return brokerDown;
    }

    /**
     * A connection factory that is connected: it calls a connection listener when the listener is added, as
     * {@link CachingConnectionFactory} does.
     */
    private ConnectionFactory connectedConnectionFactory() {
        ConnectionFactory cf = mock(ConnectionFactory.class);
        doAnswer(invocation -> {
            invocation.getArgument(0, ConnectionListener.class).onCreate(mock(Connection.class));
            return null;
        }).when(cf).addConnectionListener(any(ConnectionListener.class));
        context.getRegistry().bind("cf", cf);
        return cf;
    }

    private AmqpAdmin admin() {
        return admin(mock(AmqpAdmin.class));
    }

    /**
     * A RabbitAdmin that declares on a connection of the given connection factory.
     */
    private AmqpAdmin rabbitAdmin(ConnectionFactory cf) {
        RabbitTemplate template = mock(RabbitTemplate.class);
        when(template.getConnectionFactory()).thenReturn(cf);
        RabbitAdmin admin = mock(RabbitAdmin.class);
        when(admin.getRabbitTemplate()).thenReturn(template);
        return admin(admin);
    }

    private AmqpAdmin admin(AmqpAdmin admin) {
        when(admin.declareQueue(any(Queue.class))).thenAnswer(invocation -> invocation.getArgument(0, Queue.class).getName());
        // the queues exist: a running listener container does not declare them again when it (re)starts its consumers
        when(admin.getQueueProperties(any(String.class))).thenReturn(new Properties());
        context.getComponent("spring-rabbitmq", SpringRabbitMQComponent.class).setAmqpAdmin(admin);
        return admin;
    }

    private static ConnectionListener connectionListener(ConnectionFactory cf) {
        ArgumentCaptor<ConnectionListener> listener = ArgumentCaptor.forClass(ConnectionListener.class);
        verify(cf).addConnectionListener(listener.capture());
        return listener.getValue();
    }

    private void addRoute(String from) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(from).routeId("orders").to("mock:orders");
            }
        });
    }

    /**
     * A connection factory to a port where nothing listens, which keeps the connection listeners added to it.
     */
    private static final class BrokerDownConnectionFactory extends CachingConnectionFactory {

        private final List<ConnectionListener> listeners = new CopyOnWriteArrayList<>();

        private BrokerDownConnectionFactory(int port) {
            super("localhost", port);
        }

        @Override
        public void addConnectionListener(ConnectionListener listener) {
            super.addConnectionListener(listener);
            listeners.add(listener);
        }

        private ConnectionListener connectionListener() {
            assertEquals(1, listeners.size());
            return listeners.get(0);
        }
    }

    private static int closedPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
