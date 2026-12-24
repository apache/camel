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

import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Exchange;
import org.springframework.amqp.core.Queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

    private SpringRabbitMQEndpoint endpoint(String uri) {
        return context.getEndpoint(uri, SpringRabbitMQEndpoint.class);
    }

    private static AmqpAdmin admin() {
        AmqpAdmin admin = mock(AmqpAdmin.class);
        when(admin.declareQueue(any(Queue.class))).thenAnswer(invocation -> invocation.getArgument(0, Queue.class).getName());
        return admin;
    }
}
