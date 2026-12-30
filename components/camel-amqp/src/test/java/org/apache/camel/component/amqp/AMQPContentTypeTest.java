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
package org.apache.camel.component.amqp;

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.component.jms.JmsEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.apache.qpid.jms.JmsConnectionFactory;
import org.apache.qpid.jms.message.JmsBytesMessage;
import org.apache.qpid.jms.message.JmsTextMessage;
import org.apache.qpid.jms.provider.amqp.message.AmqpJmsBytesMessageFacade;
import org.apache.qpid.jms.provider.amqp.message.AmqpJmsTextMessageFacade;
import org.apache.qpid.proton.amqp.Symbol;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Verifies AMQP content-type mapping to and from the CamelAmqpContentType header (CAMEL-28728).
 */
class AMQPContentTypeTest {

    private CamelContext context;

    @BeforeEach
    void setUp() {
        context = new DefaultCamelContext();
        context.start();
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    @Test
    void extractHeadersFromJmsSetsContentTypeWhenAnnotationsDisabled() {
        AMQPJmsBinding binding = binding(false);
        AmqpJmsTextMessageFacade facade = new AmqpJmsTextMessageFacade();
        facade.setContentType(Symbol.valueOf("application/json"));
        JmsTextMessage message = facade.asJmsMessage();

        Map<String, Object> headers = binding.extractHeadersFromJms(message, new DefaultExchange(context));

        assertEquals("application/json", headers.get("CamelAmqpContentType"));
    }

    @Test
    void extractHeadersFromJmsSetsContentTypeAlongsideAnnotationsWhenEnabled() {
        AMQPJmsBinding binding = binding(true);
        AmqpJmsTextMessageFacade facade = new AmqpJmsTextMessageFacade();
        facade.setContentType(Symbol.valueOf("text/plain"));
        facade.setTracingAnnotation("x-opt-trace", "abc");
        JmsTextMessage message = facade.asJmsMessage();

        Map<String, Object> headers = binding.extractHeadersFromJms(message, new DefaultExchange(context));

        assertEquals("text/plain", headers.get("CamelAmqpContentType"));
        assertEquals("abc", headers.get(AMQPConstants.JMS_AMQP_MA_PREFIX + "x-opt-trace"));
    }

    @Test
    void extractHeadersFromJmsOmitsContentTypeWhenAbsent() {
        AMQPJmsBinding binding = binding(false);
        AmqpJmsTextMessageFacade facade = new AmqpJmsTextMessageFacade();
        JmsTextMessage message = facade.asJmsMessage();

        Map<String, Object> headers = binding.extractHeadersFromJms(message, new DefaultExchange(context));

        assertFalse(headers.containsKey("CamelAmqpContentType"));
    }

    @Test
    void appendJmsPropertiesSetsAmqpContentTypeOnBytesMessageWithoutApplicationProperty() throws Exception {
        AMQPJmsBinding binding = binding(false);
        AmqpJmsBytesMessageFacade facade = new AmqpJmsBytesMessageFacade();
        JmsBytesMessage message = facade.asJmsMessage();
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader("CamelAmqpContentType", "application/json");

        binding.appendJmsProperties(message, exchange);

        assertEquals(Symbol.valueOf("application/json"), facade.getContentType());
        assertFalse(message.propertyExists("CamelAmqpContentType"));
    }

    @Test
    void appendJmsPropertiesIgnoresContentTypeOnNonBytesMessage() throws Exception {
        AMQPJmsBinding binding = binding(false);
        AmqpJmsTextMessageFacade facade = new AmqpJmsTextMessageFacade();
        JmsTextMessage message = facade.asJmsMessage();
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader("CamelAmqpContentType", "application/json");

        binding.appendJmsProperties(message, exchange);

        assertNull(facade.getContentType());
        assertFalse(message.propertyExists("CamelAmqpContentType"));
    }

    @Test
    void appendJmsPropertiesIgnoresNullOrBlankContentType() throws Exception {
        AMQPJmsBinding binding = binding(false);
        AmqpJmsBytesMessageFacade facade = new AmqpJmsBytesMessageFacade();
        JmsBytesMessage message = facade.asJmsMessage();

        Exchange nullExchange = new DefaultExchange(context);
        nullExchange.getIn().setHeader("CamelAmqpContentType", null);
        binding.appendJmsProperties(message, nullExchange);

        Exchange blankExchange = new DefaultExchange(context);
        blankExchange.getIn().setHeader("CamelAmqpContentType", "   ");
        binding.appendJmsProperties(message, blankExchange);

        assertNull(facade.getContentType());
        assertFalse(message.propertyExists("CamelAmqpContentType"));
    }

    private AMQPJmsBinding binding(boolean includeAmqpAnnotations) {
        AMQPComponent component = new AMQPComponent(new JmsConnectionFactory("amqp://localhost:5672"));
        context.addComponent("amqp-test", component);
        JmsEndpoint endpoint = context.getEndpoint(
                "amqp-test:queue:orders?includeAmqpAnnotations=" + includeAmqpAnnotations, JmsEndpoint.class);
        return new AMQPJmsBinding(endpoint);
    }
}
