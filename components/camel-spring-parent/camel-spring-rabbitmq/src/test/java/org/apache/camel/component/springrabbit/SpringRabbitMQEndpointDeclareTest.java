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

import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Exchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.AbstractMessageListenerContainer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The elements and arguments that auto-declare declares, with a mocked {@link AmqpAdmin}.
 */
public class SpringRabbitMQEndpointDeclareTest extends CamelTestSupport {

    @Test
    void skipDeclareQueueWithoutQueuesDeclaresOnlyTheExchange() {
        AmqpAdmin admin = admin();
        SpringRabbitMQEndpoint endpoint = endpoint("spring-rabbitmq:orders?autoDeclareProducer=true&skipDeclareQueue=true");

        endpoint.declareElements(null, admin);

        verify(admin).declareExchange(any(Exchange.class));
        verify(admin, never()).declareQueue(any(Queue.class));
        // no queue: nothing to bind
        verify(admin, never()).declareBinding(any(Binding.class));
    }

    @Test
    void skipDeclareQueueWithQueuesBindsTheQueues() {
        AmqpAdmin admin = admin();
        SpringRabbitMQEndpoint endpoint = endpoint("spring-rabbitmq:orders?queues=orders&skipDeclareQueue=true");

        endpoint.declareElements(null, admin);

        verify(admin, never()).declareQueue(any(Queue.class));
        ArgumentCaptor<Binding> binding = ArgumentCaptor.forClass(Binding.class);
        verify(admin).declareBinding(binding.capture());
        assertEquals("orders", binding.getValue().getDestination());
    }

    @Test
    void deadLetterArgWithoutPrefixAppliesToEveryQueueAndEveryDeclaration() {
        AmqpAdmin admin = admin();
        SpringRabbitMQEndpoint endpoint = endpoint("spring-rabbitmq:orders?queues=a,b"
                                                   + "&arg.x-dead-letter-exchange=dlx&arg.x-dead-letter-routing-key=dead");

        endpoint.declareElements(null, admin);
        // declared again, as on a new connection
        endpoint.declareElements(null, admin);

        ArgumentCaptor<Queue> queues = ArgumentCaptor.forClass(Queue.class);
        verify(admin, times(4)).declareQueue(queues.capture());
        assertEquals(List.of("a", "b", "a", "b"), queues.getAllValues().stream().map(Queue::getName).toList());
        for (Queue queue : queues.getAllValues()) {
            assertEquals("dlx", queue.getArguments().get("x-dead-letter-exchange"), queue.getName());
            assertEquals("dead", queue.getArguments().get("x-dead-letter-routing-key"), queue.getName());
        }
        // the endpoint args are not changed
        assertEquals(Map.of("x-dead-letter-exchange", "dlx", "x-dead-letter-routing-key", "dead"), endpoint.getArgs());
    }

    @Test
    void queueArgTakesPrecedenceOverDeadLetterArgWithoutPrefix() {
        AmqpAdmin admin = admin();
        SpringRabbitMQEndpoint endpoint = endpoint("spring-rabbitmq:orders?queues=orders"
                                                   + "&arg.x-dead-letter-exchange=dlx&arg.queue.x-dead-letter-exchange=queue-dlx");

        endpoint.declareElements(null, admin);

        ArgumentCaptor<Queue> queue = ArgumentCaptor.forClass(Queue.class);
        verify(admin).declareQueue(queue.capture());
        assertEquals("queue-dlx", queue.getValue().getArguments().get("x-dead-letter-exchange"));
    }

    @Test
    void consumerPriorityIsANumber() {
        SpringRabbitMQEndpoint endpoint = endpoint("spring-rabbitmq:orders?queues=orders&arg.consumer.x-priority=5");

        assertEquals(Map.of("x-priority", 5), endpoint.getConsumerArgs());
    }

    @Test
    void numericQueueArgsAreNumbers() {
        SpringRabbitMQEndpoint endpoint = endpoint("spring-rabbitmq:orders?queues=orders"
                                                   + "&arg.queue.x-consumer-timeout=60000"
                                                   + "&arg.queue.x-quorum-initial-group-size=3"
                                                   + "&arg.queue.x-initial-cluster-size=3"
                                                   + "&arg.queue.x-stream-max-segment-size-bytes=500000000");

        assertEquals(Map.of("x-consumer-timeout", 60000L, "x-quorum-initial-group-size", 3, "x-initial-cluster-size", 3,
                "x-stream-max-segment-size-bytes", 500000000L), endpoint.getQueueArgs());
    }

    @Test
    void generatedQueueIsNotDurableExclusiveAndAutoDelete() {
        SpringRabbitMQEndpoint endpoint = endpoint("spring-rabbitmq:orders?autoDeclareProducer=true");
        AmqpAdmin admin = rabbitAdmin(endpoint);

        endpoint.declareElements(null, admin);

        Queue queue = declaredQueue(admin);
        assertTrue(queue.getName().startsWith("spring.gen-"), queue.getName());
        assertFalse(queue.isDurable());
        assertTrue(queue.isAutoDelete());
        assertTrue(queue.isExclusive());
    }

    @ParameterizedTest
    @ValueSource(strings = { "DMLC", "SMLC" })
    void generatedQueueOfConsumerIsNotDurableExclusiveAndAutoDelete(String containerType) {
        SpringRabbitMQEndpoint endpoint = endpoint("spring-rabbitmq:orders?messageListenerContainerType=" + containerType);
        // a RabbitAdmin on the connection factory of the consumer
        AmqpAdmin admin = rabbitAdmin(endpoint);
        AbstractMessageListenerContainer container = container(endpoint);

        endpoint.declareElements(container, admin);

        Queue queue = declaredQueue(admin);
        assertArrayEquals(new String[] { queue.getName() }, container.getQueueNames());
        assertFalse(queue.isDurable());
        assertTrue(queue.isAutoDelete());
        assertTrue(queue.isExclusive());
    }

    @Test
    void generatedQueueFlagsFromEndpointArgs() {
        AmqpAdmin admin = admin();
        SpringRabbitMQEndpoint endpoint = endpoint("spring-rabbitmq:orders?autoDeclareProducer=true"
                                                   + "&arg.queue.durable=true&arg.queue.autoDelete=false&arg.queue.exclusive=false");

        endpoint.declareElements(null, admin);

        Queue queue = declaredQueue(admin);
        assertTrue(queue.isDurable());
        assertFalse(queue.isAutoDelete());
        assertFalse(queue.isExclusive());
    }

    @Test
    void generatedQueueFlagsFromComponentArgsAndEndpointArgs() {
        AmqpAdmin admin = admin();
        context.getComponent("spring-rabbitmq", SpringRabbitMQComponent.class)
                .setArgs(Map.of("queue.durable", "true", "queue.exclusive", "true"));
        // the endpoint arg takes precedence over the component arg
        SpringRabbitMQEndpoint endpoint
                = endpoint("spring-rabbitmq:orders?autoDeclareProducer=true&arg.queue.exclusive=false");

        endpoint.declareElements(null, admin);

        Queue queue = declaredQueue(admin);
        assertTrue(queue.isDurable());
        assertTrue(queue.isAutoDelete());
        assertFalse(queue.isExclusive());
    }

    @Test
    void generatedQueueThatIsNotExclusiveIsDurable() {
        AmqpAdmin admin = admin();
        SpringRabbitMQEndpoint endpoint
                = endpoint("spring-rabbitmq:orders?autoDeclareProducer=true&arg.queue.exclusive=false");

        endpoint.declareElements(null, admin);

        // a queue that is neither durable nor exclusive is deprecated by RabbitMQ (transient_nonexcl_queues)
        Queue queue = declaredQueue(admin);
        assertTrue(queue.isDurable());
        assertTrue(queue.isAutoDelete());
        assertFalse(queue.isExclusive());
    }

    @Test
    void generatedQueueIsNotExclusiveButDurableWithConnectionCacheMode() {
        CachingConnectionFactory cf = new CachingConnectionFactory("localhost");
        try {
            cf.setCacheMode(CachingConnectionFactory.CacheMode.CONNECTION);
            context.getRegistry().bind("connectionCache", cf);
            SpringRabbitMQEndpoint endpoint = endpoint("spring-rabbitmq:orders?connectionFactory=#connectionCache");
            // a RabbitAdmin on the same connection factory: not exclusive anyway, because of the cache mode
            AmqpAdmin admin = rabbitAdmin(endpoint);

            endpoint.declareElements(container(endpoint), admin);

            Queue queue = declaredQueue(admin);
            // durable, as RabbitMQ deprecates a queue that is neither durable nor exclusive (transient_nonexcl_queues)
            assertTrue(queue.isDurable());
            assertTrue(queue.isAutoDelete());
            // the consumers use other connections than the one that declares the queue
            assertFalse(queue.isExclusive());
        } finally {
            cf.destroy();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "DMLC", "SMLC" })
    void generatedQueueIsNotExclusiveButDurableWhenTheAdminDeclaresOnAnotherConnectionFactory(String containerType) {
        // the AmqpAdmin of the registry (such as the RabbitAdmin of Spring Boot) is on another connection factory than
        // the one of the endpoint
        RabbitAdmin admin = rabbitAdmin(mock(ConnectionFactory.class));
        context.getComponent("spring-rabbitmq", SpringRabbitMQComponent.class).setAmqpAdmin(admin);
        context.getRegistry().bind("other", mock(ConnectionFactory.class));
        SpringRabbitMQEndpoint endpoint = endpoint("spring-rabbitmq:orders?connectionFactory=#other"
                                                   + "&messageListenerContainerType=" + containerType);
        AbstractMessageListenerContainer container = container(endpoint);

        // with the admin of the listener container
        endpoint.declareElements(container);

        Queue queue = declaredQueue(admin);
        assertArrayEquals(new String[] { queue.getName() }, container.getQueueNames());
        // the admin declares it on another connection than the one of the consumers
        assertFalse(queue.isExclusive());
        assertTrue(queue.isDurable());
        assertTrue(queue.isAutoDelete());
    }

    @Test
    void generatedQueueIsNotExclusiveButDurableWithAnAdminThatIsNotARabbitAdmin() {
        // the connection of a custom AmqpAdmin is not known
        AmqpAdmin admin = admin();
        SpringRabbitMQEndpoint endpoint = endpoint("spring-rabbitmq:orders");

        endpoint.declareElements(container(endpoint), admin);

        Queue queue = declaredQueue(admin);
        assertFalse(queue.isExclusive());
        assertTrue(queue.isDurable());
        assertTrue(queue.isAutoDelete());
    }

    @ParameterizedTest
    @ValueSource(strings = { "quorum", "stream" })
    void generatedQuorumOrStreamQueueIsDurableNotExclusiveAndNotAutoDelete(String queueType) {
        SpringRabbitMQEndpoint endpoint = endpoint("spring-rabbitmq:orders?arg.queue.x-queue-type=" + queueType);
        AmqpAdmin admin = rabbitAdmin(endpoint);

        endpoint.declareElements(container(endpoint), admin);

        // RabbitMQ declares a quorum or stream queue only with these flags
        Queue queue = declaredQueue(admin);
        assertTrue(queue.getName().startsWith("spring.gen-"), queue.getName());
        assertEquals(queueType, queue.getArguments().get("x-queue-type"));
        assertTrue(queue.isDurable());
        assertFalse(queue.isAutoDelete());
        assertFalse(queue.isExclusive());
    }

    @Test
    void generatedQuorumQueueFromComponentArgsIsDurableNotExclusiveAndNotAutoDelete() {
        context.getComponent("spring-rabbitmq", SpringRabbitMQComponent.class)
                .setArgs(Map.of("queue.x-queue-type", "quorum"));
        SpringRabbitMQEndpoint endpoint = endpoint("spring-rabbitmq:orders?autoDeclareProducer=true");
        AmqpAdmin admin = rabbitAdmin(endpoint);

        endpoint.declareElements(null, admin);

        Queue queue = declaredQueue(admin);
        assertEquals("quorum", queue.getArguments().get("x-queue-type"));
        assertTrue(queue.isDurable());
        assertFalse(queue.isAutoDelete());
        assertFalse(queue.isExclusive());
    }

    @Test
    void generatedClassicQueueIsNotDurableExclusiveAndAutoDelete() {
        SpringRabbitMQEndpoint endpoint = endpoint("spring-rabbitmq:orders?arg.queue.x-queue-type=classic");
        AmqpAdmin admin = rabbitAdmin(endpoint);

        endpoint.declareElements(container(endpoint), admin);

        Queue queue = declaredQueue(admin);
        assertFalse(queue.isDurable());
        assertTrue(queue.isAutoDelete());
        assertTrue(queue.isExclusive());
    }

    @Test
    void namedQueueIsDurable() {
        AmqpAdmin admin = admin();
        SpringRabbitMQEndpoint endpoint = endpoint("spring-rabbitmq:orders?queues=orders");

        endpoint.declareElements(container(endpoint), admin);

        Queue queue = declaredQueue(admin);
        assertEquals("orders", queue.getName());
        assertTrue(queue.isDurable());
        assertFalse(queue.isAutoDelete());
        assertFalse(queue.isExclusive());
    }

    @ParameterizedTest
    @ValueSource(strings = { "DMLC", "SMLC" })
    void listenerContainerDeclaresAMissingQueueAgainWhenItStartsConsumers(String containerType) {
        AmqpAdmin admin = admin();
        SpringRabbitMQEndpoint endpoint = endpoint("spring-rabbitmq:orders?messageListenerContainerType=" + containerType);
        AbstractMessageListenerContainer container = container(endpoint);
        container.setAmqpAdmin(admin);
        endpoint.declareElements(container, admin);
        String generated = container.getQueueNames()[0];
        // the queue exists
        when(admin.getQueueProperties(generated)).thenReturn(new Properties());

        redeclareElementsIfNecessary(container);
        verify(admin, times(1)).declareQueue(any(Queue.class));

        // RabbitMQ deleted the auto-delete queue, as its last consumer was cancelled (such as on suspend)
        when(admin.getQueueProperties(generated)).thenReturn(null);
        redeclareElementsIfNecessary(container);

        ArgumentCaptor<Queue> queues = ArgumentCaptor.forClass(Queue.class);
        verify(admin, times(2)).declareQueue(queues.capture());
        assertEquals(generated, queues.getAllValues().get(1).getName());
        ArgumentCaptor<Binding> bindings = ArgumentCaptor.forClass(Binding.class);
        verify(admin, times(2)).declareBinding(bindings.capture());
        assertEquals(generated, bindings.getAllValues().get(1).getDestination());
    }

    @Test
    void listenerContainerDoesNotDeclareWithoutAutoDeclare() {
        AmqpAdmin admin = admin();
        SpringRabbitMQEndpoint endpoint = endpoint("spring-rabbitmq:orders?queues=orders&autoDeclare=false");
        AbstractMessageListenerContainer container = container(endpoint);
        container.setAmqpAdmin(admin);

        redeclareElementsIfNecessary(container);

        verify(admin, never()).getQueueProperties(any(String.class));
        verify(admin, never()).declareQueue(any(Queue.class));
    }

    private static void redeclareElementsIfNecessary(AbstractMessageListenerContainer container) {
        if (container instanceof CamelSimpleMessageListenerContainer smlc) {
            smlc.redeclareElementsIfNecessary();
        } else {
            ((CamelDirectMessageListenerContainer) container).redeclareElementsIfNecessary();
        }
    }

    private static AbstractMessageListenerContainer container(SpringRabbitMQEndpoint endpoint) {
        if (endpoint.getConnectionFactory() == null) {
            endpoint.setConnectionFactory(mock(ConnectionFactory.class));
        }
        return new DefaultListenerContainerFactory().createListenerContainer(endpoint);
    }

    private static Queue declaredQueue(AmqpAdmin admin) {
        ArgumentCaptor<Queue> queue = ArgumentCaptor.forClass(Queue.class);
        verify(admin).declareQueue(queue.capture());
        return queue.getValue();
    }

    private SpringRabbitMQEndpoint endpoint(String uri) {
        return context.getEndpoint(uri, SpringRabbitMQEndpoint.class);
    }

    private static AmqpAdmin admin() {
        AmqpAdmin admin = mock(AmqpAdmin.class);
        when(admin.declareQueue(any(Queue.class))).thenAnswer(invocation -> invocation.getArgument(0, Queue.class).getName());
        return admin;
    }

    /**
     * A RabbitAdmin on the connection factory of the endpoint (a mock when the endpoint has none).
     */
    private static RabbitAdmin rabbitAdmin(SpringRabbitMQEndpoint endpoint) {
        if (endpoint.getConnectionFactory() == null) {
            endpoint.setConnectionFactory(mock(ConnectionFactory.class));
        }
        return rabbitAdmin(endpoint.getConnectionFactory());
    }

    /**
     * A RabbitAdmin that declares on a connection of the given connection factory.
     */
    private static RabbitAdmin rabbitAdmin(ConnectionFactory cf) {
        RabbitTemplate template = mock(RabbitTemplate.class);
        when(template.getConnectionFactory()).thenReturn(cf);
        RabbitAdmin admin = mock(RabbitAdmin.class);
        when(admin.getRabbitTemplate()).thenReturn(template);
        when(admin.declareQueue(any(Queue.class))).thenAnswer(invocation -> invocation.getArgument(0, Queue.class).getName());
        return admin;
    }
}
