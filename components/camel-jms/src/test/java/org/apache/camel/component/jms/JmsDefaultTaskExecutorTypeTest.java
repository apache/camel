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
package org.apache.camel.component.jms;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import jakarta.jms.ConnectionFactory;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.infra.artemis.common.ConnectionFactoryHelper;
import org.apache.camel.test.infra.artemis.services.ArtemisService;
import org.apache.camel.test.infra.artemis.services.ArtemisServiceFactory;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.concurrent.ThreadHelper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.component.jms.JmsComponent.jmsComponentAutoAcknowledge;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * This test cannot run in parallel: running this test in parallel messes with the number of threads in the pools,
 * resulting in failures.
 */
@Tags({ @Tag("not-parallel"), @Tag("slow") })
@Timeout(120)
class JmsDefaultTaskExecutorTypeTest extends CamelTestSupport {
    // enough request/replies to tell a thread per task from a pool, few enough for a slow CI node (CAMEL-25233)
    public static final int MESSAGE_COUNT = 200;
    public static final int POOL_SIZE = 5;
    // a thread per task (SimpleAsync) starts a new thread for (at least) every message
    private static final long MIN_THREADS_THREAD_PER_TASK = MESSAGE_COUNT * 8L / 10;
    // a pool reuses its threads: their number depends on the concurrent consumers, not on the messages
    private static final long MAX_THREADS_POOLED = 50;

    private static final Logger LOG = LoggerFactory.getLogger(JmsDefaultTaskExecutorTypeTest.class);

    @RegisterExtension
    public static ArtemisService service = ArtemisServiceFactory.createVMService();

    @Test
    void testThreadPoolTaskExecutor() throws Exception {
        context.getRouteController().startRoute("threadPool");
        long beforeThreadCount = currentThreadCount();
        getMockEndpoint("mock:result.threadPool").expectedMessageCount(MESSAGE_COUNT);
        doSendMessages("activemq:queue:foo.JmsDefaultTaskExecutorTypeTest.threadPool?defaultTaskExecutorType=ThreadPool");
        MockEndpoint.assertIsSatisfied(context, 30, TimeUnit.SECONDS);
        long numberThreadsCreated = currentThreadCount() - beforeThreadCount;
        LOG.info("Number of threads created, testThreadPoolTaskExecutor: {}", numberThreadsCreated);
        assertTrue(numberThreadsCreated <= MAX_THREADS_POOLED,
                "Number of threads created should be equal or lower than " + MAX_THREADS_POOLED
                                                               + " with ThreadPoolTaskExecutor: " + numberThreadsCreated);
    }

    @Test
    void testSimpleAsyncTaskExecutor() throws Exception {
        context.getRouteController().startRoute("simpleAsync");
        long beforeThreadCount = currentThreadCount();
        getMockEndpoint("mock:result.simpleAsync").expectedMessageCount(MESSAGE_COUNT);
        doSendMessages("activemq:queue:foo.JmsDefaultTaskExecutorTypeTest.simpleAsync?defaultTaskExecutorType=SimpleAsync");
        MockEndpoint.assertIsSatisfied(context, 30, TimeUnit.SECONDS);
        long numberThreadsCreated = currentThreadCount() - beforeThreadCount;
        LOG.info("Number of threads created, testSimpleAsyncTaskExecutor: {}", numberThreadsCreated);
        assertTrue(numberThreadsCreated >= MIN_THREADS_THREAD_PER_TASK,
                "Number of threads created should be equal or higher than " + MIN_THREADS_THREAD_PER_TASK
                                                                        + " with SimpleAsyncTaskExecutor: "
                                                                        + numberThreadsCreated);
    }

    @Test
    void testDefaultTaskExecutor() throws Exception {
        context.getRouteController().startRoute("default");
        long beforeThreadCount = currentThreadCount();
        getMockEndpoint("mock:result.default").expectedMessageCount(MESSAGE_COUNT);
        doSendMessages("activemq:queue:foo.JmsDefaultTaskExecutorTypeTest.default");
        MockEndpoint.assertIsSatisfied(context, 30, TimeUnit.SECONDS);
        long numberThreadsCreated = currentThreadCount() - beforeThreadCount;
        LOG.info("Number of threads created, testDefaultTaskExecutor: {}", numberThreadsCreated);
        // the consumer uses a cached pool, but the reply manager starts a thread per task by default
        assertTrue(numberThreadsCreated >= MIN_THREADS_THREAD_PER_TASK,
                "Number of threads created should be equal or higher than " + MIN_THREADS_THREAD_PER_TASK
                                                                        + " with default behaviour: " + numberThreadsCreated);
    }

    @Test
    void testDefaultTaskExecutorThreadPoolAtComponentConfig() throws Exception {
        // the component sets ThreadPool, and the endpoints have no defaultTaskExecutorType option: without the
        // component config, the reply manager would start a thread per task
        context.getRouteController().startRoute("componentConfig");
        long beforeThreadCount = currentThreadCount();
        getMockEndpoint("mock:result.componentConfig").expectedMessageCount(MESSAGE_COUNT);
        doSendMessages("activemqThreadPool:queue:foo.JmsDefaultTaskExecutorTypeTest.componentConfig");
        MockEndpoint.assertIsSatisfied(context, 30, TimeUnit.SECONDS);
        long numberThreadsCreated = currentThreadCount() - beforeThreadCount;
        LOG.info("Number of threads created, testDefaultTaskExecutorThreadPoolAtComponentConfig: {}", numberThreadsCreated);
        assertTrue(numberThreadsCreated <= MAX_THREADS_POOLED,
                "Number of threads created should be equal or lower than " + MAX_THREADS_POOLED
                                                               + " with ThreadPoolTaskExecutor as a component default: "
                                                               + numberThreadsCreated);
    }

    private Long currentThreadCount()
            throws NoSuchMethodException,
            IllegalAccessException, InvocationTargetException {
        Method m = ThreadHelper.class.getDeclaredMethod("nextThreadCounter", (Class<?>[]) null);
        m.setAccessible(true);
        return (Long) m.invoke(null);
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext camelContext = super.createCamelContext();
        ConnectionFactory connectionFactory = ConnectionFactoryHelper.createConnectionFactory(service);
        camelContext.addComponent("activemq", createJmsComponent(connectionFactory));

        JmsComponent threadPoolComponent = createJmsComponent(connectionFactory);
        threadPoolComponent.getConfiguration().setDefaultTaskExecutorType(DefaultTaskExecutorType.ThreadPool);
        camelContext.addComponent("activemqThreadPool", threadPoolComponent);
        return camelContext;
    }

    private static JmsComponent createJmsComponent(ConnectionFactory connectionFactory) {
        JmsComponent jmsComponent = jmsComponentAutoAcknowledge(connectionFactory);
        jmsComponent.getConfiguration().setMaxMessagesPerTask(1);
        jmsComponent.getConfiguration().setIdleTaskExecutionLimit(1);
        jmsComponent.getConfiguration().setConcurrentConsumers(3);
        jmsComponent.getConfiguration().setMaxConcurrentConsumers(10);
        jmsComponent.getConfiguration().setReceiveTimeout(50);
        return jmsComponent;
    }

    private void doSendMessages(final String uri) throws InterruptedException {
        final ExecutorService executor = Executors.newFixedThreadPool(POOL_SIZE);
        final CountDownLatch latch = new CountDownLatch(MESSAGE_COUNT);

        try {
            for (int i = 0; i < MESSAGE_COUNT; i++) {
                final int index = i;
                executor.submit(() -> {
                    template.requestBody(uri, "Message " + index);
                    latch.countDown();
                    return null;
                });
            }
            executor.shutdown();
            assertTrue(latch.await(30, TimeUnit.SECONDS),
                    "All the replies should be received, but " + latch.getCount() + " are missing");
        } finally {
            executor.shutdownNow();
            // a sender stuck in request/reply only gives up after the requestTimeout (20 s by default),
            // so wait for it instead of leaving it running into the next test
            executor.awaitTermination(30, TimeUnit.SECONDS);
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("activemq:queue:foo.JmsDefaultTaskExecutorTypeTest.simpleAsync?defaultTaskExecutorType=SimpleAsync")
                        .routeId("simpleAsync")
                        .autoStartup(false)
                        .to("mock:result.simpleAsync")
                        .setBody(constant("Reply"));

                from("activemq:queue:foo.JmsDefaultTaskExecutorTypeTest.threadPool?defaultTaskExecutorType=ThreadPool")
                        .routeId("threadPool")
                        .autoStartup(false)
                        .to("mock:result.threadPool")
                        .setBody(constant("Reply"));

                from("activemq:queue:foo.JmsDefaultTaskExecutorTypeTest.default").routeId("default")
                        .autoStartup(false)
                        .to("mock:result.default")
                        .setBody(constant("Reply"));

                from("activemqThreadPool:queue:foo.JmsDefaultTaskExecutorTypeTest.componentConfig")
                        .routeId("componentConfig")
                        .autoStartup(false)
                        .to("mock:result.componentConfig")
                        .setBody(constant("Reply"));
            }
        };
    }
}
