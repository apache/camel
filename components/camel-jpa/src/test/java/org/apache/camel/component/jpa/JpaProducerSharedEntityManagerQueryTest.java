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

import java.util.List;
import java.util.UUID;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.examples.SendEmail;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.orm.jpa.JpaTransactionManager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Spring's shared EntityManager uses the EntityManager of the transaction that is active when the query is created, so
 * the producer must create the query in the transaction that runs it. Otherwise an update or delete query fails outside
 * a transacted route, as it belongs to an EntityManager without a transaction.
 * <p>
 * Uses the native Hibernate bootstrap, so it runs with Hibernate whatever maven profile is in use.
 */
public class JpaProducerSharedEntityManagerQueryTest extends CamelTestSupport {

    private static final String ENTITY = SendEmail.class.getName();
    private static final String SHARED = "jpa://" + ENTITY + "?sharedEntityManager=true&joinTransaction=false";
    private static final String DELETE_QUERY = SHARED + "&query=delete from " + ENTITY;

    private EntityManagerFactory entityManagerFactory;

    @Override
    protected void setupResources() {
        entityManagerFactory = new Configuration()
                .addAnnotatedClass(SendEmail.class)
                .setProperty("hibernate.connection.url",
                        "jdbc:h2:mem:jpa-shared-query-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1")
                .setProperty("hibernate.hbm2ddl.auto", "create-drop")
                .buildSessionFactory();
        try (EntityManager em = entityManagerFactory.createEntityManager()) {
            entityManagerFactory.addNamedQuery("deleteAll", em.createQuery("delete from " + ENTITY));
        }
    }

    @Override
    protected void cleanupResources() {
        entityManagerFactory.close();
    }

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("entityManagerFactory", entityManagerFactory);
        // used by both transacted() and the jpa endpoints
        registry.bind("transactionManager", new JpaTransactionManager(entityManagerFactory));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:transactedDelete")
                        .transacted()
                        .to(DELETE_QUERY);

                from("direct:transactedRollback")
                        .transacted()
                        .to(DELETE_QUERY)
                        .to("mock:deleted")
                        .throwException(new IllegalStateException("Forced"));

                from("direct:transactedInvalidParameter")
                        .transacted()
                        .to(DELETE_QUERY)
                        .doTry()
                            .setBody(constant("not a number"))
                            .to(SHARED + "&query=select x from " + ENTITY
                                + " x where x.id = :id&parameters.id=${mandatoryBodyAs(Long)}")
                        .doCatch(Exception.class)
                            .to("mock:caught")
                        .end();

                from("direct:transactedInvalidMaximumResults")
                        .transacted()
                        .to(DELETE_QUERY)
                        .doTry()
                            .setHeader(JpaConstants.JPA_MAXIMUM_RESULTS, constant("not a number"))
                            .to(SHARED + "&query=select x from " + ENTITY + " x")
                        .doCatch(Exception.class)
                            .to("mock:caught")
                        .end();
            }
        };
    }

    @BeforeEach
    public void insertEntities() {
        try (EntityManager em = entityManagerFactory.createEntityManager()) {
            em.getTransaction().begin();
            em.persist(new SendEmail("one@beer.org"));
            em.persist(new SendEmail("two@beer.org"));
            em.persist(new SendEmail("two@beer.org"));
            em.getTransaction().commit();
        }
    }

    @Test
    public void testDeleteQuery() {
        assertEquals(3, template.requestBody(DELETE_QUERY, "body"));
        assertEquals(0, countEntities());
    }

    @Test
    public void testDeleteQueryWithParameter() {
        assertEquals(2, template.requestBody(
                DELETE_QUERY + " x where x.address = :address&parameters.address=${body}", "two@beer.org"));
        assertEquals(1, countEntities());
    }

    @Test
    public void testDeleteNativeQuery() {
        assertEquals(3, template.requestBody(SHARED + "&nativeQuery=delete from SendEmail", "body"));
        assertEquals(0, countEntities());
    }

    @Test
    public void testDeleteNamedQuery() {
        assertEquals(3, template.requestBody(SHARED + "&namedQuery=deleteAll&useExecuteUpdate=true", "body"));
        assertEquals(0, countEntities());
    }

    @Test
    public void testSelectQueryWithParameterAndMaximumResults() {
        List<?> answer = template.requestBody(
                SHARED + "&maximumResults=1&query=select x from " + ENTITY
                                              + " x where x.address = :address&parameters.address=${body}",
                "two@beer.org", List.class);
        assertEquals(1, answer.size());
        assertEquals("two@beer.org", assertInstanceOf(SendEmail.class, answer.get(0)).getAddress());
    }

    @Test
    public void testParameterThatEvaluatesToNull() {
        List<?> answer = template.requestBody(
                SHARED + "&query=select x from " + ENTITY
                                              + " x where x.address = :address&parameters.address=${header.missing}",
                "body", List.class);
        assertEquals(0, answer.size());
    }

    @Test
    public void testTransactedRouteCommitsTheDelete() {
        assertEquals(3, template.requestBody("direct:transactedDelete", "body"));
        assertEquals(0, countEntities());
    }

    @Test
    public void testTransactedRouteRollsBackTheDelete() throws Exception {
        // the delete was run, and it was run in the transaction of the route
        getMockEndpoint("mock:deleted").expectedBodiesReceived(3);

        assertThrows(CamelExecutionException.class, () -> template.requestBody("direct:transactedRollback", "body"));

        MockEndpoint.assertIsSatisfied(context);
        assertEquals(3, countEntities());
    }

    @Test
    public void testHandledParameterFailureDoesNotRollBackTheTransactedRoute() throws Exception {
        // the parameters are evaluated before the producer takes part in the transaction, so a failure that the route
        // handles must not mark the transaction of the route as rollback only
        getMockEndpoint("mock:caught").expectedMessageCount(1);

        template.requestBody("direct:transactedInvalidParameter", "body");

        MockEndpoint.assertIsSatisfied(context);
        assertEquals(0, countEntities());
    }

    @Test
    public void testHandledMaximumResultsFailureDoesNotRollBackTheTransactedRoute() throws Exception {
        // the same for the paging headers, which are converted before the producer takes part in the transaction
        getMockEndpoint("mock:caught").expectedMessageCount(1);

        template.requestBody("direct:transactedInvalidMaximumResults", "body");

        MockEndpoint.assertIsSatisfied(context);
        assertEquals(0, countEntities());
    }

    private long countEntities() {
        try (EntityManager em = entityManagerFactory.createEntityManager()) {
            return em.createQuery("select count(x) from " + ENTITY + " x", Long.class).getSingleResult();
        }
    }
}
