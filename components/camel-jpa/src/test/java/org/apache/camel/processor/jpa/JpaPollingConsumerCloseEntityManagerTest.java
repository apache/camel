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
package org.apache.camel.processor.jpa;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.persistence.EntityManager;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.jpa.JpaConstants;
import org.apache.camel.component.jpa.JpaEndpoint;
import org.apache.camel.component.jpa.JpaPollingConsumer;
import org.apache.camel.examples.Customer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The polling consumer (pollEnrich, ConsumerTemplate) creates an EntityManager for each poll: it must be closed when
 * the polled exchange is done, otherwise every poll leaks an EntityManager and its JDBC connection.
 */
public class JpaPollingConsumerCloseEntityManagerTest extends AbstractJpaTest {
    protected static final String SELECT_ALL_STRING = "select x from " + Customer.class.getName() + " x";
    private static final String QUERY_URI
            = "jpa://" + Customer.class.getName() + "?query=select c from Customer c where c.name = 'Donald Duck'";

    private final AtomicReference<EntityManager> polledEntityManager = new AtomicReference<>();
    private final AtomicBoolean openDuringAggregation = new AtomicBoolean();
    private final AtomicReference<Object> propertyAfterPollEnrich = new AtomicReference<>();

    @Test
    public void testPollEnrichClosesEntityManagerWhenExchangeIsDone() {
        saveCustomer("Donald Duck");

        String reply = template.requestBody("direct:start", "Hello", String.class);
        assertEquals("Hello Donald Duck", reply);

        EntityManager em = polledEntityManager.get();
        assertNotNull(em, "The polled exchange should carry its EntityManager in the CamelEntityManager header");
        // the header must stay usable while the enriched exchange is routed
        assertTrue(openDuringAggregation.get(), "The EntityManager should be open while the exchange is routed");
        // and released once the enriched exchange is done
        assertFalse(em.isOpen(), "The EntityManager of the poll should be closed when the exchange is done");
    }

    @Test
    public void testConsumerTemplateClosesEntityManagerOnDoneUoW() {
        saveCustomer("Donald Duck");

        Exchange exchange = consumer.receive(QUERY_URI, 5000);
        assertNotNull(exchange);
        assertEquals("Donald Duck", exchange.getIn().getBody(Customer.class).getName());

        EntityManager em = exchange.getIn().getHeader(JpaConstants.ENTITY_MANAGER, EntityManager.class);
        assertNotNull(em);
        assertTrue(em.isOpen(), "The EntityManager should stay open until the caller is done with the exchange");

        consumer.doneUoW(exchange);

        assertFalse(em.isOpen(), "doneUoW should close the EntityManager of the poll");
    }

    @Test
    public void testPollEnrichDoesNotLeakEntityManagerPropertyToTheRoute() {
        saveCustomer("Donald Duck");

        template.sendBody("direct:defaultStrategy", "Hello");

        // the default pollEnrich strategy copies the properties of the polled exchange: a later jpa producer
        // would reuse the EntityManager of the poll instead of its own if the property were set
        assertNull(propertyAfterPollEnrich.get(), "The polled EntityManager must not be exposed as an exchange property");
    }

    @Test
    public void testFailedPollClosesEntityManager() throws Exception {
        AtomicReference<EntityManager> created = new AtomicReference<>();

        JpaEndpoint endpoint = context.getEndpoint("jpa:" + Customer.class.getName(), JpaEndpoint.class);
        JpaPollingConsumer polling = (JpaPollingConsumer) endpoint.createPollingConsumer();
        polling.setQueryFactory(em -> {
            created.set(em);
            throw new IllegalArgumentException("Invalid query");
        });
        polling.start();
        try {
            assertThrows(IllegalArgumentException.class, polling::receive);
        } finally {
            polling.stop();
        }

        EntityManager em = created.get();
        assertNotNull(em);
        // the exchange is never returned to the caller, so nobody else can close the EntityManager
        assertFalse(em.isOpen(), "The EntityManager must be closed when the poll fails");
    }

    private void saveCustomer(String name) {
        Customer customer = new Customer();
        customer.setName(name);
        saveEntityInDB(customer);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("direct:defaultStrategy")
                        .pollEnrich(QUERY_URI, 5000)
                        .process(exchange -> propertyAfterPollEnrich.set(exchange.getProperty(JpaConstants.ENTITY_MANAGER)));

                from("direct:start")
                        .pollEnrich(QUERY_URI, 5000, (original, polled) -> {
                            EntityManager em = polled.getIn().getHeader(JpaConstants.ENTITY_MANAGER, EntityManager.class);
                            polledEntityManager.set(em);
                            openDuringAggregation.set(em != null && em.isOpen());
                            String name = polled.getIn().getBody(Customer.class).getName();
                            original.getIn().setBody(original.getIn().getBody(String.class) + " " + name);
                            return original;
                        });
            }
        };
    }

    @Override
    protected String routeXml() {
        return "org/apache/camel/processor/jpa/springJpaRouteTest.xml";
    }

    @Override
    protected String selectAllString() {
        return SELECT_ALL_STRING;
    }
}
