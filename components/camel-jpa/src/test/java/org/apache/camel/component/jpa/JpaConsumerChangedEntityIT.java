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
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;

import jakarta.persistence.EntityManagerFactory;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.infra.postgres.services.PostgresService;
import org.apache.camel.test.infra.postgres.services.PostgresServiceFactory;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Two consumers of the same table that mark the entities with a {@link Consumed} method, at the same time on
 * PostgreSQL: each entity is routed by one of them only.
 */
class JpaConsumerChangedEntityIT extends CamelTestSupport {

    private static final int ITEMS = 60;

    @RegisterExtension
    static PostgresService service = PostgresServiceFactory.createSingletonService();

    private LocalContainerEntityManagerFactoryBean entityManagerFactoryBean;
    private EntityManagerFactory entityManagerFactory;
    private final Queue<Long> routed = new ConcurrentLinkedQueue<>();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        entityManagerFactoryBean = new LocalContainerEntityManagerFactoryBean();
        entityManagerFactoryBean.setDataSource(
                new DriverManagerDataSource(service.jdbcUrl(), service.userName(), service.password()));
        entityManagerFactoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        entityManagerFactoryBean.setManagedTypes(
                PersistenceManagedTypes.of(MarkedItem.class.getName(), MarkedItem.Details.class.getName()));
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

    @ParameterizedTest
    @ValueSource(strings = {
            "&maximumResults=5", "&maximumResults=5&skipLockedEntity=true", "&maximumResults=1&skipLockedEntity=true" })
    void eachEntityIsRoutedOnce(String options) throws Exception {
        entityManagerFactory.runInTransaction(em -> {
            for (long id = 1; id <= ITEMS; id++) {
                em.persist(new MarkedItem(id, "item"));
            }
        });

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // one is slower than the other, so that their polls overlap in different ways
                for (int i = 1; i <= 2; i++) {
                    from("jpa://" + MarkedItem.class.getName() + "?initialDelay=0&delay=" + (4 + i) + options
                         + "&query=select x from MarkedItem x where x.status = 'NEW' order by x.id")
                            .process(exchange -> routed.add(exchange.getMessage().getBody(MarkedItem.class).getId()))
                            .delay(i * 5L);
                }
            }
        });

        await().atMost(60, TimeUnit.SECONDS).until(() -> countNew() == 0);
        context.stop();
        assertEquals(LongStream.rangeClosed(1, ITEMS).boxed().toList(), sorted());
    }

    private List<Long> sorted() {
        return routed.stream().sorted().toList();
    }

    private long countNew() {
        return entityManagerFactory.callInTransaction(em -> em
                .createQuery("select count(x) from MarkedItem x where x.status = 'NEW'", Long.class).getSingleResult());
    }
}
