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

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import org.apache.camel.CamelContext;
import org.apache.camel.ConsumerTemplate;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.Route;
import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.support.RoutePolicySupport;
import org.apache.camel.test.infra.core.CamelContextExtension;
import org.apache.camel.test.infra.core.DefaultCamelContextExtension;
import org.apache.camel.throttling.ThrottlingExceptionRoutePolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.task.SyncTaskExecutor;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * With consumerType=Simple, a route policy suspends or stops the consumer on the thread of the JMS session, which the
 * JMS client does not allow to stop its connection. No message may be lost then.
 */
@Timeout(60)
class JmsSimpleConsumerRoutePolicyTest extends AbstractJMSTest {

    @Order(2)
    @RegisterExtension
    public static CamelContextExtension camelContextExtension = new DefaultCamelContextExtension();

    private static final AtomicInteger COUNTER = new AtomicInteger();
    private static final Object[] OTHERS = { "1", "2", "3", "4", "5" };

    protected CamelContext context;
    protected ProducerTemplate template;
    protected ConsumerTemplate consumer;

    @ParameterizedTest
    @ValueSource(strings = {
            "", "&transacted=true", "&acknowledgementModeName=CLIENT_ACKNOWLEDGE", "&concurrentConsumers=3",
            "&taskExecutor=#sync" })
    void messagesSentWhileTheCircuitIsOpen(String options) throws Exception {
        String queue = queue("circuit", options);
        MockEndpoint mock = expectOthers(queue);
        addRoute(queue, options, new ThrottlingExceptionRoutePolicy(1, 30000, 1500, null), true);

        template.sendBody("activemq:queue:" + queue, "first");
        awaitStatus(queue, ServiceStatus.Suspended);
        sendOthers(queue);

        mock.assertIsSatisfied();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "", "&transacted=true", "&acknowledgementModeName=CLIENT_ACKNOWLEDGE", "&concurrentConsumers=3" })
    void messagesThatAreAlreadyThere(String options) throws Exception {
        String queue = queue("waiting", options);
        MockEndpoint mock = expectOthers(queue);
        template.sendBody("activemq:queue:" + queue, "first");
        sendOthers(queue);

        addRoute(queue, options, new OncePolicy() {
            @Override
            void onFirst(Route route) throws Exception {
                suspendOrStopConsumer(route.getConsumer());
            }
        }, false);
        awaitStatus(queue, ServiceStatus.Suspended);
        ((JmsConsumer) context.getRoute(queue).getConsumer()).resume();

        mock.assertIsSatisfied();
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "&transacted=true" })
    void suspendedWhileMessagesAreDelivered(String options) throws Exception {
        String queue = queue("delivered", options);
        CountDownLatch started = new CountDownLatch(1);
        MockEndpoint mock = expectOthers(queue);
        sendOthers(queue);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("activemq:queue:" + queue + "?consumerType=Simple&concurrentConsumers=3" + options).routeId(queue)
                        .process(exchange -> started.countDown())
                        .delay(200)
                        .to("mock:" + queue);
            }
        });

        assertTrue(started.await(5, TimeUnit.SECONDS));
        JmsConsumer jmsConsumer = (JmsConsumer) context.getRoute(queue).getConsumer();
        jmsConsumer.suspend();
        jmsConsumer.resume();

        mock.assertIsSatisfied();
    }

    @RepeatedTest(5)
    void resumedAtOnce() throws Exception {
        String queue = queue("resumed", "") + COUNTER.incrementAndGet();
        MockEndpoint mock = expectOthers(queue);
        addRoute(queue, "", new OncePolicy() {
            @Override
            void onFirst(Route route) throws Exception {
                suspendOrStopConsumer(route.getConsumer());
                resumeOrStartConsumer(route.getConsumer());
            }
        }, false);

        template.sendBody("activemq:queue:" + queue, "first");
        sendOthers(queue);

        mock.assertIsSatisfied();
    }

    @Test
    void stoppedConsumerLeavesTheMessagesOnTheQueue() throws Exception {
        String queue = queue("stopped", "");
        addRoute(queue, "", new OncePolicy() {
            @Override
            void onFirst(Route route) throws Exception {
                stopConsumer(route.getConsumer());
            }
        }, false);

        template.sendBody("activemq:queue:" + queue, "first");
        awaitStatus(queue, ServiceStatus.Stopped);
        sendOthers(queue);

        for (Object other : OTHERS) {
            assertEquals(other, consumer.receiveBody("activemq:queue:" + queue, 5000, String.class));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "&transacted=true", "&concurrentConsumers=3" })
    void stoppedWhileMessagesAreDelivered(String options) throws Exception {
        String queue = queue("stopping", options);
        MockEndpoint mock = context.getEndpoint("mock:" + queue, MockEndpoint.class);
        Object[] bodies = IntStream.range(0, 30).mapToObj(Integer::toString).toArray();
        mock.expectedBodiesReceivedInAnyOrder(bodies);
        mock.setResultWaitTime(8000);
        for (Object body : bodies) {
            template.sendBody("activemq:queue:" + queue, body);
        }

        addRoute(queue, options, new OncePolicy() {
            @Override
            void onFirst(Route route) throws Exception {
                stopConsumer(route.getConsumer());
            }
        }, false);
        awaitStatus(queue, ServiceStatus.Stopped);
        // the messages that are not processed while the consumer stops are still on the queue
        ((JmsConsumer) context.getRoute(queue).getConsumer()).start();

        mock.assertIsSatisfied();
    }

    private abstract static class OncePolicy extends RoutePolicySupport {
        private final AtomicBoolean done = new AtomicBoolean();

        abstract void onFirst(Route route) throws Exception;

        @Override
        public void onExchangeDone(Route route, Exchange exchange) {
            if (done.compareAndSet(false, true)) {
                try {
                    onFirst(route);
                } catch (Exception e) {
                    handleException(e);
                }
            }
        }
    }

    private void addRoute(String queue, String options, RoutePolicySupport policy, boolean fail) throws Exception {
        AtomicBoolean failed = new AtomicBoolean(!fail);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("activemq:queue:" + queue + "?consumerType=Simple" + options).routeId(queue).routePolicy(policy)
                        .filter(body().isEqualTo("first"))
                        .process(exchange -> {
                            if (failed.compareAndSet(false, true)) {
                                throw new IllegalStateException("Forced");
                            }
                        })
                        .stop()
                        .end()
                        .to("mock:" + queue);
            }
        });
    }

    private static String queue(String name, String options) {
        return "JmsSimpleConsumerRoutePolicyTest." + name + options.replaceAll("\\W", "");
    }

    private MockEndpoint expectOthers(String queue) {
        MockEndpoint mock = context.getEndpoint("mock:" + queue, MockEndpoint.class);
        mock.expectedBodiesReceivedInAnyOrder(OTHERS);
        mock.setResultWaitTime(8000);
        return mock;
    }

    private void sendOthers(String queue) {
        for (Object other : OTHERS) {
            template.sendBody("activemq:queue:" + queue, other);
        }
    }

    private void awaitStatus(String queue, ServiceStatus status) {
        await().atMost(Duration.ofSeconds(50))
                .until(() -> ((JmsConsumer) context.getRoute(queue).getConsumer()).getStatus() == status);
    }

    @Override
    public String getComponentName() {
        return "activemq";
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return null;
    }

    @Override
    public CamelContextExtension getCamelContextExtension() {
        return camelContextExtension;
    }

    @BeforeEach
    void setUpRequirements() {
        context = camelContextExtension.getContext();
        template = camelContextExtension.getProducerTemplate();
        consumer = camelContextExtension.getConsumerTemplate();
        context.getRegistry().bind("sync", new SyncTaskExecutor());
    }
}
