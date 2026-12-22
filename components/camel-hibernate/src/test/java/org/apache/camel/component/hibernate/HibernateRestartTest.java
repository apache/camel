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
package org.apache.camel.component.hibernate;

import java.util.List;
import java.util.UUID;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Producer;
import org.apache.camel.component.hibernate.entity.HibernateTestEntity;
import org.apache.camel.impl.DefaultCamelContext;
import org.h2.jdbcx.JdbcDataSource;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.Transaction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stopping and starting the component and its endpoints again must keep the SessionFactory that was configured on the
 * component, and the endpoints must use the SessionFactory of the component after the restart, not the one from before
 * the stop.
 */
class HibernateRestartTest {

    @Test
    void componentCreatedSessionFactoryIsCreatedAgainAfterRestart() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            JdbcDataSource ds = new JdbcDataSource();
            ds.setURL("jdbc:h2:mem:restartOwned" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");

            HibernateComponent component = new HibernateComponent();
            component.setCamelContext(context);
            component.setDataSource(ds);
            component.setEntityClasses(new Class<?>[] { HibernateTestEntity.class });
            component.setSchemaAction("create");
            component.start();

            HibernateEndpoint endpoint = createSelectEndpoint(component);
            endpoint.start();
            SessionFactory first = component.getSessionFactory();
            assertSame(first, endpoint.getSessionFactory());
            insert(first, 1L);
            assertEquals(1, select(endpoint).size());

            endpoint.stop();
            component.stop();
            assertTrue(first.isClosed(), "The component closes the SessionFactory that it created");

            component.start();
            endpoint.start();
            SessionFactory second = component.getSessionFactory();
            assertNotSame(first, second);
            assertFalse(second.isClosed());
            // the endpoint must use the new SessionFactory, not the closed one from before the stop
            assertSame(second, endpoint.getSessionFactory());
            // schemaAction=create creates the table again, so only the entity inserted after the restart is there
            insert(second, 2L);
            assertEquals(1, select(endpoint).size());

            endpoint.stop();
            component.stop();
        }
    }

    @Test
    void configuredSessionFactoryIsKeptAfterRestart() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            JdbcDataSource ds = new JdbcDataSource();
            ds.setURL("jdbc:h2:mem:restartConfigured" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");

            // a SessionFactory that the application owns, created by another component that is not stopped in between
            HibernateComponent factory = new HibernateComponent();
            factory.setCamelContext(context);
            factory.setDataSource(ds);
            factory.setEntityClasses(new Class<?>[] { HibernateTestEntity.class });
            factory.setSchemaAction("create");
            factory.start();
            SessionFactory sessionFactory = factory.getSessionFactory();
            try {
                insert(sessionFactory, 1L);

                HibernateComponent component = new HibernateComponent();
                component.setCamelContext(context);
                component.setSessionFactory(sessionFactory);
                component.start();

                HibernateEndpoint endpoint = createSelectEndpoint(component);
                endpoint.start();
                assertSame(sessionFactory, endpoint.getSessionFactory());
                assertEquals(1, select(endpoint).size());

                endpoint.stop();
                component.stop();
                assertFalse(sessionFactory.isClosed(), "The component must not close a configured SessionFactory");

                component.start();
                endpoint.start();
                assertSame(sessionFactory, component.getSessionFactory(),
                        "The configured SessionFactory must be used again after a restart");
                assertSame(sessionFactory, endpoint.getSessionFactory());
                assertEquals(1, select(endpoint).size());

                endpoint.stop();
                component.stop();
                assertFalse(sessionFactory.isClosed(), "The component must not close a configured SessionFactory");
            } finally {
                factory.stop();
            }
        }
    }

    @Test
    void endpointSessionFactoryIsKeptAfterRestart() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            JdbcDataSource ds = new JdbcDataSource();
            ds.setURL("jdbc:h2:mem:restartEndpoint" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");

            HibernateComponent component = new HibernateComponent();
            component.setCamelContext(context);
            component.setDataSource(ds);
            component.setEntityClasses(new Class<?>[] { HibernateTestEntity.class });
            component.setSchemaAction("create");
            component.start();
            try {
                SessionFactory sessionFactory = component.getSessionFactory();
                HibernateEndpoint endpoint = createSelectEndpoint(component);
                endpoint.setSessionFactory(sessionFactory);

                endpoint.start();
                endpoint.stop();
                assertSame(sessionFactory, endpoint.getSessionFactory(),
                        "A SessionFactory set on the endpoint must be kept when the endpoint stops");
            } finally {
                component.stop();
            }
        }
    }

    private static HibernateEndpoint createSelectEndpoint(HibernateComponent component) throws Exception {
        return (HibernateEndpoint) component.createEndpoint(
                "hibernate:" + HibernateTestEntity.class.getName() + "?selectionQuery=from%20HibernateTestEntity");
    }

    private static List<?> select(HibernateEndpoint endpoint) throws Exception {
        Exchange exchange = endpoint.createExchange();
        Producer producer = endpoint.createProducer();
        producer.start();
        try {
            producer.process(exchange);
        } finally {
            producer.stop();
        }
        if (exchange.getException() != null) {
            throw exchange.getException();
        }
        return assertInstanceOf(List.class, exchange.getMessage().getBody());
    }

    private static void insert(SessionFactory sessionFactory, long id) {
        try (Session session = sessionFactory.openSession()) {
            Transaction transaction = session.beginTransaction();
            HibernateTestEntity entity = new HibernateTestEntity();
            entity.setId(id);
            entity.setName("n" + id);
            session.persist(entity);
            transaction.commit();
        }
    }
}
