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

import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Exchange;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.springrabbit.SpringRabbitMQConstants;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Delayed delivery with the delivery time that the quorum queues of RabbitMQ 4.4 support.
 */
public class RabbitMQDeliveryTimeIT extends RabbitMQITSupport {

    private static final String RAW_HEADER = "x-opt-delivery-time";
    private static final long DELAY = 5000;
    // RabbitMQ compares the delivery time with its own clock, which can be a bit ahead of the clock of the test
    private static final long CLOCK_DIFFERENCE = 1000;

    // a quorum queue is durable, so each test has its own exchanges and queues, which RabbitMQ deletes when they are not
    // used for a minute
    private final String id = UUID.randomUUID().toString();

    @Test
    public void testRawHeader() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:orders");
        mock.expectedBodiesReceived("later");

        long deliveryTime = System.currentTimeMillis() + DELAY;
        template.sendBodyAndHeader("direct:orders", "later", RAW_HEADER, deliveryTime);

        MockEndpoint.assertIsSatisfied(context, 60, TimeUnit.SECONDS);
        assertNotReceivedBefore(deliveryTime, mock.getReceivedExchanges().get(0));
    }

    @Test
    public void testDeliveryTimeHeader() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:orders");
        mock.expectedBodiesReceived("later");
        MockEndpoint forwarded = getMockEndpoint("mock:forwarded");
        forwarded.expectedBodiesReceived("later");

        long before = System.currentTimeMillis();
        // the header of Camel wins over the header that RabbitMQ uses
        template.sendBodyAndHeader("direct:reminder", "later", RAW_HEADER, 1L);

        MockEndpoint.assertIsSatisfied(context, 60, TimeUnit.SECONDS);
        Exchange later = mock.getReceivedExchanges().get(0);
        assertNotReceivedBefore(before + DELAY, later);
        // the same time, which has passed: the message is not held back again in the next queue
        assertEquals(later.getMessage().getHeader(RAW_HEADER),
                forwarded.getReceivedExchanges().get(0).getMessage().getHeader(RAW_HEADER));
    }

    @Test
    public void testDeliveryTimeHeaderThatIsNotATime() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:orders");
        mock.expectedBodiesReceived("now");

        Exchange failed = template.send("direct:orders", e -> {
            e.getMessage().setBody("later");
            e.getMessage().setHeader(SpringRabbitMQConstants.DELIVERY_TIME, "tomorrow");
        });
        template.sendBody("direct:orders", "now");

        assertInstanceOf(IllegalArgumentException.class, failed.getException());
        MockEndpoint.assertIsSatisfied(context, 60, TimeUnit.SECONDS);
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:reminder")
                        .setHeader(SpringRabbitMQConstants.DELIVERY_TIME, simple("${date:now+5s}"))
                        .to("direct:orders");

                from("direct:orders")
                        .to(producer("orders"));

                from(consumer("orders"))
                        .process(RabbitMQDeliveryTimeIT::receivedAt)
                        .to("mock:orders")
                        .to(producer("forwarded"));

                from(consumer("forwarded"))
                        .to("mock:forwarded");
            }
        };
    }

    private String producer(String name) {
        return "spring-rabbitmq:" + queue(name) + "?routingKey=orders";
    }

    private String consumer(String name) {
        return producer(name) + "&queues=" + queue(name) + "&arg.queue.x-queue-type=quorum"
               + "&arg.queue.x-expires=60000&arg.exchange.autoDelete=true";
    }

    private String queue(String name) {
        return uniqueName(name) + "-" + id;
    }

    private static void receivedAt(Exchange exchange) {
        exchange.setProperty("receivedAt", System.currentTimeMillis());
    }

    private void assertNotReceivedBefore(long time, Exchange exchange) {
        long deliveryTime = assertInstanceOf(Long.class, exchange.getMessage().getHeader(RAW_HEADER));
        assertTrue(deliveryTime >= time, () -> "Delivery time " + deliveryTime + " is before " + time);
        assertNull(exchange.getMessage().getHeader(SpringRabbitMQConstants.DELIVERY_TIME));

        long receivedAt = exchange.getProperty("receivedAt", long.class);
        log.info("Received {} ms after the delivery time", receivedAt - deliveryTime);
        assertTrue(receivedAt >= deliveryTime - CLOCK_DIFFERENCE,
                () -> "Received " + (deliveryTime - receivedAt) + " ms before the delivery time");
    }
}
