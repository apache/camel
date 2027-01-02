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

import java.util.Collections;
import java.util.Map;

import jakarta.jms.DeliveryMode;
import jakarta.jms.Message;
import jakarta.jms.MessageProducer;

import org.apache.camel.CamelContext;
import org.apache.camel.ConsumerTemplate;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.jms.JmsConfiguration.CamelJmsTemplate;
import org.apache.camel.test.infra.core.CamelContextExtension;
import org.apache.camel.test.infra.core.DefaultCamelContextExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * With preserveMessageQos=true, a message that Camel creates without a JMSDeliveryMode or JMSPriority header is sent
 * with the values of the endpoint, and every message with its deliveryDelay.
 */
class JmsPreserveMessageQosEndpointOptionsTest extends AbstractJMSTest {

    @Order(2)
    @RegisterExtension
    public static CamelContextExtension camelContextExtension = new DefaultCamelContextExtension();

    private static final String QUEUE = "JmsPreserveMessageQosEndpointOptionsTest";

    protected CamelContext context;
    protected ProducerTemplate template;
    protected ConsumerTemplate consumer;

    @ParameterizedTest
    @CsvSource({
            "'',                                           2, 4",
            "'&deliveryPersistent=false',                  1, 4",
            "'&deliveryMode=1',                            1, 4",
            "'&priority=7',                                2, 7",
            "'&deliveryPersistent=false&priority=7',       1, 7",
            // the options are switched off, as without preserveMessageQos
            "'&deliveryPersistent=false&priority=7&explicitQosEnabled=false', 2, 4" })
    void withoutHeaders(String options, int deliveryMode, int priority) {
        assertSent(options, "hello", Map.of(), deliveryMode, priority);
    }

    @Test
    void withoutBody() {
        assertSent("&deliveryPersistent=false&priority=7", null, Map.of(), 1, 7);
    }

    @Test
    void headersOverrideTheEndpoint() {
        String options = "&deliveryPersistent=false&priority=7";
        assertSent(options, "hello", Map.of("JMSDeliveryMode", "PERSISTENT"), 2, 7);
        assertSent(options, "hello", Map.of("JMSPriority", 2), 1, 2);
        assertSent(options, "hello", Map.of("JMSDeliveryMode", 2, "JMSPriority", 2), 2, 2);
    }

    @Test
    void receivedMessageKeepsItsValues() {
        // the route sends the received JMS message on as it is
        template.sendBody("activemq:queue:" + QUEUE + ".in?priority=8&deliveryPersistent=false", "hello");

        assertReceived(QUEUE + ".out", 1, 8);
    }

    @ParameterizedTest
    @CsvSource({
            // the persistence of a reply is an option of its own, also with preserveMessageQos
            "persistent,    2",
            "nonPersistent, 1",
            "header,        1" })
    void replyWithoutHeaders(String route, int deliveryMode) {
        Exchange reply = template.request("activemq:queue:" + QUEUE + "." + route, e -> e.getMessage().setBody("hello"));

        assertEquals("bye", reply.getMessage().getBody());
        assertEquals(deliveryMode, reply.getMessage().getHeader("JMSDeliveryMode"), "delivery mode");
        assertEquals(7, reply.getMessage().getHeader("JMSPriority"), "priority");
    }

    @Test
    void exceptionReply() {
        Exchange reply = template.request(
                "activemq:queue:" + QUEUE + ".exception?transferException=true&objectMessageEnabled=true",
                e -> e.getMessage().setBody("hello"));

        assertEquals("Forced", assertInstanceOf(IllegalStateException.class, reply.getException()).getMessage());
    }

    @Test
    void deliveryDelay() throws Exception {
        MessageProducer producer = mock(MessageProducer.class);

        send("&deliveryDelay=5000", producer);

        var order = inOrder(producer);
        order.verify(producer).setDeliveryDelay(5000);
        order.verify(producer).send(any(), anyInt(), anyInt(), anyLong());
    }

    @Test
    void withoutDeliveryDelay() throws Exception {
        MessageProducer producer = mock(MessageProducer.class);

        send("", producer);

        verify(producer, never()).setDeliveryDelay(anyLong());
    }

    private void send(String options, MessageProducer producer) throws Exception {
        Message message = mock(Message.class);
        when(message.getJMSPriority()).thenReturn(4);
        when(message.getJMSDeliveryMode()).thenReturn(DeliveryMode.PERSISTENT);
        when(message.getPropertyNames()).thenReturn(Collections.emptyEnumeration());
        JmsEndpoint endpoint = context.getEndpoint("activemq:queue:qos?preserveMessageQos=true" + options, JmsEndpoint.class);
        ((CamelJmsTemplate) endpoint.createInOnlyTemplate()).doSend(producer, message);
    }

    private void assertSent(
            String options, Object body, Map<String, Object> headers, int deliveryMode, int priority) {
        template.sendBodyAndHeaders("activemq:queue:" + QUEUE + "?preserveMessageQos=true" + options, body, headers);
        assertReceived(QUEUE, deliveryMode, priority);
    }

    private void assertReceived(String queue, int deliveryMode, int priority) {
        Exchange received = consumer.receive("activemq:queue:" + queue, 10000);
        assertNotNull(received, "the message must reach the queue");
        assertEquals(deliveryMode, received.getMessage().getHeader("JMSDeliveryMode"), "delivery mode");
        assertEquals(priority, received.getMessage().getHeader("JMSPriority"), "priority");
    }

    @Override
    public String getComponentName() {
        return "activemq";
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("activemq:queue:" + QUEUE + ".in")
                        .to("activemq:queue:" + QUEUE + ".out?preserveMessageQos=true&priority=3&deliveryPersistent=true");

                String options = "?preserveMessageQos=true&priority=7";
                from("activemq:queue:" + QUEUE + ".persistent" + options + "&deliveryPersistent=false")
                        .removeHeaders("*")
                        .setBody(constant("bye"));
                from("activemq:queue:" + QUEUE + ".nonPersistent" + options + "&replyToDeliveryPersistent=false")
                        .removeHeaders("*")
                        .setBody(constant("bye"));
                from("activemq:queue:" + QUEUE + ".exception" + options
                     + "&transferException=true&objectMessageEnabled=true")
                        .throwException(new IllegalStateException("Forced"));
                from("activemq:queue:" + QUEUE + ".header" + options)
                        .removeHeaders("*")
                        .setHeader("JMSDeliveryMode", constant("NON_PERSISTENT"))
                        .setBody(constant("bye"));
            }
        };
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
    }
}
