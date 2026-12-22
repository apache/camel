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
package org.apache.camel.component.sjms2;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.activemq.artemis.jms.client.ActiveMQConnectionFactory;
import org.apache.camel.CamelContext;
import org.apache.camel.Consumer;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A topic consumer with durable or shared, but without a subscription name, creates a plain non-durable, non-shared
 * consumer: the endpoint warns about it when it creates the consumer.
 */
public class Sjms2EndpointSubscriptionWarnTest extends CamelTestSupport {

    private final WarnCaptor captor = new WarnCaptor();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext camelContext = super.createCamelContext();
        // creating a consumer does not connect, so no broker is needed
        Sjms2Component component = new Sjms2Component();
        component.setConnectionFactory(new ActiveMQConnectionFactory("vm://0"));
        camelContext.addComponent("sjms2", component);
        return camelContext;
    }

    @BeforeEach
    void addCaptor() {
        ((Logger) LogManager.getLogger(Sjms2Endpoint.class)).addAppender(captor);
    }

    @AfterEach
    void removeCaptor() {
        ((Logger) LogManager.getLogger(Sjms2Endpoint.class)).removeAppender(captor);
        captor.stop();
    }

    @ParameterizedTest
    @CsvSource({
            "topic, durable=true, true",
            "topic, shared=true, true",
            "topic, durable=true&shared=true, true",
            "topic, durable=true&subscriptionId=sub1, false",
            "topic, shared=true&subscriptionId=sub1, false",
            "topic, durableSubscriptionName=sub1, false",
            "topic, durableSubscriptionName=sub1&shared=true, false",
            "topic, subscriptionId=sub1, false",
            "queue, durable=true&shared=true, false" })
    void warnsWithoutSubscriptionName(String type, String options, boolean warned) throws Exception {
        // a unique destination, so warnings of other tests in the same JVM are not counted
        String name = "warn." + UUID.randomUUID();
        Sjms2Endpoint endpoint = context.getEndpoint("sjms2:" + type + ":" + name + "?" + options, Sjms2Endpoint.class);

        Consumer consumer = endpoint.createConsumer(exchange -> {
        });

        assertEquals(warned, captor.count(name) == 1, () -> "Warnings: " + captor.messages);
        if (warned) {
            assertTrue(captor.find(name).contains("plain non-durable, non-shared consumer"), captor.find(name));
        }
        consumer.close();
    }

    private static final class WarnCaptor extends AbstractAppender {
        private final List<String> messages = new CopyOnWriteArrayList<>();

        WarnCaptor() {
            super("Sjms2EndpointSubscriptionWarnTestCaptor", null, null, false, Property.EMPTY_ARRAY);
            start();
        }

        @Override
        public void append(LogEvent event) {
            if (event.getLevel() == Level.WARN) {
                messages.add(event.getMessage().getFormattedMessage());
            }
        }

        long count(String text) {
            return messages.stream().filter(m -> m.contains(text)).count();
        }

        String find(String text) {
            return messages.stream().filter(m -> m.contains(text)).findFirst().orElse("");
        }
    }
}
