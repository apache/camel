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

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicReference;

import org.aopalliance.aop.Advice;
import org.aopalliance.intercept.MethodInvocation;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.config.StatelessRetryOperationsInterceptor;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.listener.AbstractMessageListenerContainer;
import org.springframework.core.retry.RetryListener;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryState;
import org.springframework.core.retry.Retryable;
import org.springframework.util.backoff.ExponentialBackOff;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class DefaultListenerContainerFactoryTest extends CamelTestSupport {

    @Test
    void queueNamesShouldBeTrimmedAfterSplit() {
        SpringRabbitMQEndpoint endpoint
                = context.getEndpoint("spring-rabbitmq:default?queues=myqueue, myotherqueue", SpringRabbitMQEndpoint.class);
        endpoint.setConnectionFactory(new CachingConnectionFactory("localhost"));

        DefaultListenerContainerFactory factory = new DefaultListenerContainerFactory();
        AbstractMessageListenerContainer listener = factory.createListenerContainer(endpoint);

        assertArrayEquals(new String[] { "myqueue", "myotherqueue" }, listener.getQueueNames(),
                "queue names must be trimmed after splitting on comma");
    }

    @Test
    void retryDelayZeroRetriesWithoutDelay() throws Throwable {
        ExponentialBackOff backOff = backOffOf("spring-rabbitmq:default?queues=myqueue&retryDelay=0");

        assertEquals(0, backOff.getInitialInterval());
        assertEquals(1.0, backOff.getMultiplier());
        assertEquals(5, backOff.getMaxAttempts());
    }

    @Test
    void negativeRetryDelayFails() {
        SpringRabbitMQEndpoint endpoint
                = context.getEndpoint("spring-rabbitmq:default?queues=myqueue&retryDelay=-1", SpringRabbitMQEndpoint.class);
        endpoint.setConnectionFactory(new CachingConnectionFactory("localhost"));
        DefaultListenerContainerFactory factory = new DefaultListenerContainerFactory();

        IllegalArgumentException e
                = assertThrows(IllegalArgumentException.class, () -> factory.createListenerContainer(endpoint));
        assertEquals("The retryDelay option must be 0 or positive, was: -1", e.getMessage());
    }

    /**
     * The back-off of the retry interceptor that the factory builds, captured when the interceptor retries an
     * invocation that fails once.
     */
    private ExponentialBackOff backOffOf(String uri) throws Throwable {
        SpringRabbitMQEndpoint endpoint = context.getEndpoint(uri, SpringRabbitMQEndpoint.class);
        endpoint.setConnectionFactory(new CachingConnectionFactory("localhost"));
        AbstractMessageListenerContainer listener = new DefaultListenerContainerFactory().createListenerContainer(endpoint);
        // the advice chain has no public getter
        Method getAdviceChain = AbstractMessageListenerContainer.class.getDeclaredMethod("getAdviceChain");
        getAdviceChain.setAccessible(true);
        Advice[] adviceChain = (Advice[]) getAdviceChain.invoke(listener);
        StatelessRetryOperationsInterceptor interceptor
                = assertInstanceOf(StatelessRetryOperationsInterceptor.class, adviceChain[0]);

        AtomicReference<RetryPolicy> policy = new AtomicReference<>();
        interceptor.setRetryListener(new RetryListener() {
            @Override
            public void onRetrySuccess(RetryPolicy retryPolicy, Retryable<?> retryable, RetryState state, Object result) {
                policy.set(retryPolicy);
            }
        });
        MethodInvocation invocation = mock(MethodInvocation.class);
        when(invocation.getArguments()).thenReturn(new Object[0]);
        when(invocation.proceed()).thenThrow(new IllegalStateException("first try fails")).thenReturn("ok");

        assertEquals("ok", interceptor.invoke(invocation));
        return assertInstanceOf(ExponentialBackOff.class, policy.get().getBackOff());
    }
}
