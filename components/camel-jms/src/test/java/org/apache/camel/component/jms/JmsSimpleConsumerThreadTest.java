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

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.infra.core.CamelContextExtension;
import org.apache.camel.test.infra.core.DefaultCamelContextExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * With consumerType=Simple, the route runs on the thread of the JMS session. So a session has one message at a time,
 * and to acknowledge or commit it does not include another one that is still in progress.
 */
class JmsSimpleConsumerThreadTest extends AbstractJMSTest {

    @Order(2)
    @RegisterExtension
    public static CamelContextExtension camelContextExtension = new DefaultCamelContextExtension();

    protected CamelContext context;
    protected ProducerTemplate template;

    @ParameterizedTest
    @ValueSource(strings = { "transacted=true", "acknowledgementModeName=CLIENT_ACKNOWLEDGE" })
    void failedMessageIsNotLost(String options) throws Exception {
        String queue = "JmsSimpleConsumerThreadTest." + options.replaceAll("\\W", "");
        CountDownLatch otherDone = new CountDownLatch(1);
        Set<String> failed = ConcurrentHashMap.newKeySet();
        template.sendBody("activemq:queue:" + queue, "A");
        template.sendBody("activemq:queue:" + queue, "B");
        MockEndpoint mock = context.getEndpoint("mock:" + queue, MockEndpoint.class);
        mock.expectedBodiesReceivedInAnyOrder("A", "B");

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("activemq:queue:" + queue + "?consumerType=Simple&" + options)
                        .process(exchange -> {
                            if ("A".equals(exchange.getMessage().getBody(String.class)) && failed.add("A")) {
                                // B must not be able to acknowledge or commit A meanwhile
                                otherDone.await(1, TimeUnit.SECONDS);
                                throw new IllegalStateException("Forced");
                            }
                        })
                        .to("mock:" + queue)
                        .onCompletion().process(exchange -> otherDone.countDown());
            }
        });

        mock.assertIsSatisfied();
    }

    @Test
    void concurrentConsumersIsTheLimit() throws Exception {
        String queue = "JmsSimpleConsumerThreadTest.concurrent";
        AtomicInteger current = new AtomicInteger();
        AtomicInteger max = new AtomicInteger();
        MockEndpoint mock = context.getEndpoint("mock:" + queue, MockEndpoint.class);
        mock.expectedMessageCount(6);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("activemq:queue:" + queue + "?consumerType=Simple&concurrentConsumers=2")
                        .process(exchange -> max.accumulateAndGet(current.incrementAndGet(), Math::max))
                        .delay(200)
                        .process(exchange -> current.decrementAndGet())
                        .to("mock:" + queue);
            }
        });

        // both consumers are there, so each of them gets messages
        for (int i = 0; i < 6; i++) {
            template.sendBody("activemq:queue:" + queue, "message " + i);
        }

        mock.assertIsSatisfied();
        assertTrue(max.get() <= 2, "messages at the same time: " + max.get());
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
    }
}
