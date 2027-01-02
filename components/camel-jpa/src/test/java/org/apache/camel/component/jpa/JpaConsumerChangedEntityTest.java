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

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.hibernate.proxy.HibernateProxy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * An entity that another transaction changes after the query of the consumer, and before the consumer locks it, is not
 * routed: it may not match the query any more. JpaConsumerChangedEntityIT runs two consumers at the same time.
 */
class JpaConsumerChangedEntityTest extends CamelTestSupport {

    private static final String URL = "jdbc:h2:mem:changedEntity;DB_CLOSE_DELAY=-1";

    private LocalContainerEntityManagerFactoryBean entityManagerFactoryBean;
    private EntityManagerFactory entityManagerFactory;
    private final List<String> routed = new ArrayList<>();
    private Consumer<Exchange> whenFirstRouted = exchange -> {
    };

    @Override
    protected CamelContext createCamelContext() throws Exception {
        entityManagerFactoryBean = new LocalContainerEntityManagerFactoryBean();
        entityManagerFactoryBean.setDataSource(new DriverManagerDataSource(URL, "sa", ""));
        entityManagerFactoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        entityManagerFactoryBean.setManagedTypes(
                PersistenceManagedTypes.of(MarkedItem.class.getName(), MarkedItem.Details.class.getName(),
                        MarkedNode.class.getName()));
        entityManagerFactoryBean.setMappingResources("org/apache/camel/component/jpa/marked-item-orm.xml");
        entityManagerFactoryBean.setPersistenceUnitName("changedEntity");
        entityManagerFactoryBean.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop"));
        entityManagerFactoryBean.afterPropertiesSet();
        entityManagerFactory = entityManagerFactoryBean.getObject();

        CamelContext context = super.createCamelContext();
        JpaComponent jpa = new JpaComponent();
        jpa.setEntityManagerFactory(entityManagerFactory);
        context.addComponent("jpa", jpa);
        return context;
    }

    @Override
    protected void cleanupResources() throws Exception {
        if (entityManagerFactoryBean != null) {
            entityManagerFactoryBean.destroy();
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                for (String options : List.of("", "&skipLockedEntity=true", "&consumeLockEntity=false")) {
                    from("jpa://" + MarkedItem.class.getName() + "?startScheduler=false"
                         + "&query=select x from MarkedItem x where x.status = 'NEW' order by x.id" + options)
                            .routeId("consumer" + options)
                            .process(exchange -> {
                                MarkedItem item = exchange.getMessage().getBody(MarkedItem.class);
                                routed.add(item.getId() + ":" + item.getName());
                                if (routed.size() == 1) {
                                    whenFirstRouted.accept(exchange);
                                }
                            });
                }
                from("jpa://" + MarkedItem.class.getName() + "?startScheduler=false&resultClass=" + MarkedItem.class.getName()
                     + "&nativeQuery=select id, status, price, upper(name) as name from marked_item"
                     + " where status = 'NEW' order by id")
                        .routeId("consumerNative")
                        .process(exchange -> routed.add(exchange.getMessage().getBody(MarkedItem.class).getName()));
                from("jpa://" + MarkedNode.class.getName() + "?startScheduler=false"
                     + "&query=select x from MarkedNode x where x.status = 'NEW' order by x.id")
                        .routeId("consumerNode")
                        .process(exchange -> {
                            MarkedNode node = exchange.getMessage().getBody(MarkedNode.class);
                            routed.add("node" + node.getId());
                            if (node.getParent() != null && "SHARED".equals(node.getParent().getStatus())) {
                                node.getParent().count();
                            }
                            if (routed.size() == 1) {
                                whenFirstRouted.accept(exchange);
                            }
                        });
            }
        };
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "&skipLockedEntity=true" })
    void entityMarkedByAnotherConsumerIsNotRouted(String options) throws Exception {
        insertItems("a", "b", "c");
        whenFirstRouted = exchange -> update("update marked_item set status = 'DONE' where id = 2");

        poll(options);
        assertEquals(List.of("1:a", "3:c"), routed);

        poll(options);
        assertEquals(List.of("1:a", "3:c"), routed);
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "&skipLockedEntity=true" })
    void changedEntityThatStillMatchesIsRoutedWithItsNewValue(String options) throws Exception {
        insertItems("a", "b", "c");
        whenFirstRouted = exchange -> update("update marked_item set name = 'new' where id = 2");

        poll(options);
        assertEquals(List.of("1:a", "3:c", "2:new"), routed);

        poll(options);
        assertEquals(3, routed.size());
    }

    @Test
    void maxMessagesPerPollIsKeptWhenAnEntityIsSkipped() throws Exception {
        insertItems("a", "secret:b", "c", "d");
        JpaConsumer consumer = (JpaConsumer) context.getRoute("consumer").getConsumer();
        consumer.setMaxMessagesPerPoll(2);

        poll("");
        assertEquals(List.of("1:a", "2:b"), routed);
        poll("");
        assertEquals(List.of("1:a", "2:b", "3:c", "4:d"), routed);
    }

    @Test
    void changeOfTheRouteIsKept() throws Exception {
        insertItems("a", "b", "c");
        whenFirstRouted = exchange -> entityManager(exchange).find(MarkedItem.class, 2L).setName("route");

        poll("");
        assertEquals(List.of("1:a", "2:route", "3:c"), routed);
        assertEquals("route", name(2L));
    }

    @Test
    void changeThatTheRouteHasFlushedIsKept() throws Exception {
        insertItems("a", "b", "c");
        whenFirstRouted = exchange -> {
            EntityManager em = entityManager(exchange);
            em.find(MarkedItem.class, 2L).setName("route");
            em.flush();
        };

        poll("");
        assertEquals(List.of("1:a", "2:route", "3:c"), routed);
        assertEquals("route", name(2L));
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "&skipLockedEntity=true" })
    void entityThatDiffersFromItsRowIsRouted(String options) throws Exception {
        // the entity never has the value of its row, as it changes it when it is loaded: it must not be skipped for ever
        insertItems("secret:a", "secret:b", "c");
        poll(options);
        assertEquals(List.of("3:c", "1:a", "2:b"), routed);

        // the other attributes are still checked
        routed.clear();
        update("update marked_item set status = 'NEW', name = 'secret:x'");
        whenFirstRouted = exchange -> update("update marked_item set status = 'DONE' where id = 2");
        poll(options);
        assertEquals(List.of("1:x", "3:x"), routed);
    }

    @Test
    void changeIsSeenWhenTheEntityAlsoDiffersFromItsRow() throws Exception {
        insertItems("a", "secret:b", "secret:c");
        whenFirstRouted = exchange -> update("update marked_item set status = 'DONE' where id = 2");

        poll("");
        assertEquals(List.of("1:a", "3:c"), routed);
    }

    @Test
    void entityWithAnotherValueEachTimeIsRouted() throws Exception {
        insertItems("time", "time");
        poll("");
        assertEquals(2, routed.size());
    }

    @Test
    void changeThatIsMadeAgainInTheNextPollIsSeen() throws Exception {
        insertItems("a", "b", "c", "d");
        for (int i = 0; i < 3; i++) {
            routed.clear();
            update("update marked_item set status = 'NEW'");
            whenFirstRouted = exchange -> update("update marked_item set status = 'DONE' where id = 2");
            poll("");
            assertEquals(List.of("1:a", "3:c", "4:d"), routed);
        }
    }

    @Test
    void changeOfAnotherApplicationIsNotOverwritten() throws Exception {
        insertItems("a", "b");
        whenFirstRouted = exchange -> update("update marked_item set status = 'DONE', name = 'other' where id = 2");

        poll("");
        assertEquals(List.of("1:a"), routed);
        assertEquals("other", name(2L));
    }

    @Test
    void changesOfARoutedChildAreKeptWhenItsParentIsSkipped() throws Exception {
        insertNodes(new long[][] { { 2, 0, 0 }, { 1, 2, 0 } });
        whenFirstRouted = exchange -> update("update marked_node set status = 'DONE' where id = 2");

        poll("Node");
        poll("Node");
        assertEquals(List.of("node1"), routed);
    }

    @Test
    void changesOfASharedEntityAreKeptWhenAnEntityIsSkipped() throws Exception {
        insertNodes(new long[][] { { 9, 0, 0 }, { 1, 9, 0 }, { 2, 9, 0 }, { 3, 9, 0 } });
        update("update marked_node set status = 'SHARED' where id = 9");
        whenFirstRouted = exchange -> update("update marked_node set status = 'DONE' where id = 2");

        poll("Node");
        assertEquals(List.of("node1", "node3"), routed);
        assertEquals(2, entityManagerFactory.<Integer> callInTransaction(em -> em.find(MarkedNode.class, 9L).getCounter()));
    }

    @Test
    void changeOfAnEntityThatTheQueryReturnsAsAProxyIsSeen() throws Exception {
        insertNodes(new long[][] { { 2, 0, 0 }, { 1, 0, 2 } });
        whenFirstRouted = exchange -> {
            assertInstanceOf(HibernateProxy.class, entityManager(exchange).getReference(MarkedNode.class, 2L));
            update("update marked_node set status = 'DONE' where id = 2");
        };

        poll("Node");
        poll("Node");
        assertEquals(List.of("node1"), routed);
    }

    @Test
    void entityOfANativeQueryWithAComputedColumnIsRouted() throws Exception {
        // the query never gives the entity the value of its row
        insertItems("a", "b");

        poll("Native");
        assertEquals(List.of("A", "B"), routed);
    }

    @Test
    void entityThatTheRouteRollsBackIsNotRoutedAgainInTheSamePoll() throws Exception {
        insertItems("a", "secret:b");
        whenFirstRouted = exchange -> exchange.setRollbackOnly(true);

        poll("");
        assertEquals(List.of("1:a", "2:b"), routed);
        poll("");
        assertEquals(List.of("1:a", "2:b", "1:a"), routed);
    }

    @Test
    void notCheckedWithoutALock() throws Exception {
        insertItems("a", "b");
        whenFirstRouted = exchange -> update("update marked_item set status = 'DONE' where id = 2");

        poll("&consumeLockEntity=false");
        assertEquals(List.of("1:a", "2:b"), routed);
    }

    private void poll(String options) throws Exception {
        ((JpaConsumer) context.getRoute("consumer" + options).getConsumer()).poll();
    }

    private static EntityManager entityManager(Exchange exchange) {
        return exchange.getMessage().getHeader(JpaConstants.ENTITY_MANAGER, EntityManager.class);
    }

    private void insertItems(String... names) {
        entityManagerFactory.runInTransaction(em -> {
            for (int i = 0; i < names.length; i++) {
                em.persist(new MarkedItem(i + 1L, names[i]));
            }
        });
    }

    /**
     * Each node has an id, the id of its parent, and the id of the next one, or 0 for none.
     */
    private void insertNodes(long[][] nodes) {
        entityManagerFactory.runInTransaction(em -> {
            for (long[] node : nodes) {
                em.persist(new MarkedNode(
                        node[0], em.find(MarkedNode.class, node[1]), em.find(MarkedNode.class, node[2])));
            }
        });
    }

    private String name(long id) {
        return entityManagerFactory.callInTransaction(em -> em.find(MarkedItem.class, id).getName());
    }

    private static void update(String sql) {
        try (Connection connection = DriverManager.getConnection(URL, "sa", "");
             Statement st = connection.createStatement()) {
            st.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }
}
