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
import org.apache.camel.examples.Customer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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

    private void saveCustomer(String name) {
        Customer customer = new Customer();
        customer.setName(name);
        saveEntityInDB(customer);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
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
