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
package org.apache.camel.component.jpa;

import java.util.UUID;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceException;
import jakarta.persistence.TransactionRequiredException;

import org.apache.camel.Exchange;
import org.apache.camel.PollingConsumer;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.examples.SendEmail;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.ObjectHelper;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The EntityManager of a RESOURCE_LOCAL EntityManagerFactory that was built outside Spring cannot join a Spring
 * transaction. The JPA provider then only says that there is no transaction, although Camel started one, so the
 * exception must say which transaction manager was used, and which setups work.
 * <p>
 * Uses the native Hibernate bootstrap, so it runs with Hibernate whatever maven profile is in use.
 */
public class JpaTransactionRequiredTest extends CamelTestSupport {

    private static final String ENTITY = SendEmail.class.getName();
    private static final String ENDPOINT_URI = "jpa://" + ENTITY;

    private static final TransactionRequiredException ROUTE_EXCEPTION
            = new TransactionRequiredException("Thrown by the route");

    private EntityManagerFactory entityManagerFactory;

    @Override
    protected void setupResources() {
        entityManagerFactory = new Configuration()
                .addAnnotatedClass(SendEmail.class)
                .setProperty("hibernate.connection.url",
                        "jdbc:h2:mem:jpa-transaction-required-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1")
                .setProperty("hibernate.hbm2ddl.auto", "create-drop")
                .buildSessionFactory();
    }

    @Override
    protected void cleanupResources() {
        entityManagerFactory.close();
    }

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("entityManagerFactory", entityManagerFactory);
        // two of them, so that none is autowired and the endpoints use the DefaultTransactionStrategy
        registry.bind("noTransaction", new TransactionStrategy() {
            @Override
            public void executeInTransaction(Runnable runnable) {
                runnable.run();
            }

            @Override
            public String toString() {
                return "MyNoTransactionStrategy";
            }
        });
        registry.bind("failing", new TransactionStrategy() {
            @Override
            public void executeInTransaction(Runnable runnable) {
                throw new IllegalStateException("Forced");
            }
        });
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from(ENDPOINT_URI + "?startScheduler=false").routeId("consumer")
                        .to("mock:result");

                // without the lock, the poll gets as far as the producer in the route
                from(ENDPOINT_URI + "?startScheduler=false&transacted=true&consumeLockEntity=false").routeId("nested")
                        .to(ENDPOINT_URI + "?flushOnSend=true");

                from(ENDPOINT_URI + "?startScheduler=false&transacted=true&consumeLockEntity=false&maximumResults=1")
                        .routeId("bean")
                        .process(e -> {
                            throw ROUTE_EXCEPTION;
                        });
            }
        };
    }

    @Test
    public void testProducerEntity() {
        assertExplained(send("?usePersist=true", new SendEmail("foo@beer.org")));
        assertEquals(0, countEntities());
    }

    @Test
    public void testProducerQuery() {
        assertExplained(send("?query=delete from " + ENTITY, "body"));
    }

    @Test
    public void testProducerFind() {
        assertExplained(send("?findEntity=true", 1L));
    }

    @Test
    public void testSharedEntityManagerStoresTheEntity() {
        // the fix that the message gives for this EntityManagerFactory must work
        assertNull(send("?usePersist=true&sharedEntityManager=true&joinTransaction=false", new SendEmail("foo@beer.org")));
        assertEquals(1, countEntities());
    }

    @Test
    public void testCustomTransactionStrategyIsNamed() {
        TransactionRequiredException e = assertInstanceOf(TransactionRequiredException.class,
                send("?usePersist=true&joinTransaction=false&sharedEntityManager=true&transactionStrategy=#noTransaction",
                        new SendEmail("foo@beer.org")));
        assertTrue(e.getMessage().contains("MyNoTransactionStrategy (joinTransaction=false, sharedEntityManager=true)"),
                e.getMessage());
    }

    @Test
    public void testOtherExceptionIsNotChanged() {
        IllegalStateException e = assertInstanceOf(IllegalStateException.class,
                send("?transactionStrategy=#failing", new SendEmail("foo@beer.org")));
        assertEquals("Forced", e.getMessage());
        assertNull(e.getCause());
    }

    @Test
    public void testConsumer() {
        JpaConsumer consumer = (JpaConsumer) context.getRoute("consumer").getConsumer();

        PersistenceException e = assertThrows(PersistenceException.class, consumer::poll);

        assertExplained(e.getCause());
    }

    @Test
    public void testPollingConsumer() throws Exception {
        try (PollingConsumer consumer = context.getEndpoint(ENDPOINT_URI).createPollingConsumer()) {
            consumer.start();
            assertExplained(assertThrows(TransactionRequiredException.class, consumer::receiveNoWait));
        }
    }

    @Test
    public void testProducerInRouteOfConsumerIsExplainedOnce() {
        insertEntity();
        JpaConsumer consumer = (JpaConsumer) context.getRoute("nested").getConsumer();

        PersistenceException e = assertThrows(PersistenceException.class, consumer::poll);

        Throwable explained = e.getCause();
        assertExplained(explained);
        assertTrue(explained.getMessage().contains("flushOnSend=true"),
                "Should name the endpoint of the producer, which failed: " + explained.getMessage());
    }

    @Test
    public void testExceptionOfRouteIsNotBlamedOnConsumer() {
        insertEntity();
        JpaConsumer consumer = (JpaConsumer) context.getRoute("bean").getConsumer();

        PersistenceException e = assertThrows(PersistenceException.class, consumer::poll);

        assertSame(ROUTE_EXCEPTION, e.getCause(),
                "The route failed, not the EntityManager of the consumer, so the exception must not be changed");
    }

    private Exception send(String options, Object body) {
        Exchange out = template.send(ENDPOINT_URI + options, e -> e.getIn().setBody(body));
        return out.getException();
    }

    private static void assertExplained(Throwable e) {
        assertNotNull(e);
        assertSame(TransactionRequiredException.class, e.getClass());
        String message = e.getMessage();
        // only the part before the options: the advice after it always names JpaTransactionManager
        String setup = message.substring(0, message.indexOf("(joinTransaction="));
        assertTrue(setup.contains("DefaultTransactionStrategy[transactionManager="), message);
        assertTrue(setup.contains("JpaTransactionManager"), message);
        assertTrue(message.contains("LocalContainerEntityManagerFactoryBean"), message);
        assertTrue(message.contains("sharedEntityManager=true and joinTransaction=false"), message);
        assertTrue(message.contains("(joinTransaction=true, sharedEntityManager=false)"), message);
        assertTrue(message.contains("transactionStrategy option"), message);

        // the exception of the JPA provider is the cause, and its message is kept
        TransactionRequiredException cause = assertInstanceOf(TransactionRequiredException.class, e.getCause());
        assertTrue(message.endsWith(cause.getMessage()), message);
        assertNull(ObjectHelper.getException(TransactionRequiredException.class, cause.getCause()),
                "Should be explained only once");
    }

    private void insertEntity() {
        try (EntityManager em = entityManagerFactory.createEntityManager()) {
            em.getTransaction().begin();
            em.persist(new SendEmail("foo@beer.org"));
            em.getTransaction().commit();
        }
    }

    private long countEntities() {
        try (EntityManager em = entityManagerFactory.createEntityManager()) {
            return em.createQuery("select count(x) from " + ENTITY + " x", Long.class).getSingleResult();
        }
    }
}
