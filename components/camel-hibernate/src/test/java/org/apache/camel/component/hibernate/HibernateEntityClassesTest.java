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
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.metamodel.EntityType;

import org.apache.camel.component.hibernate.entity.HibernateTestEntity;
import org.apache.camel.main.Main;
import org.h2.jdbcx.JdbcDataSource;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The entityClasses option set with class names, as in application.properties.
 */
class HibernateEntityClassesTest {

    private static final String OPTION = "camel.component.hibernate.entity-classes";
    private static final String FIRST = HibernateTestEntity.class.getName();
    private static final String SECOND = SecondEntity.class.getName();

    @Test
    void oneClassName() throws Exception {
        assertEquals(Set.of(HibernateTestEntity.class), entities(Map.of(OPTION, FIRST)));
    }

    @Test
    void classNamesSeparatedByComma() throws Exception {
        assertEquals(Set.of(HibernateTestEntity.class, SecondEntity.class),
                entities(Map.of(OPTION, " " + FIRST + " , " + SECOND + " ")));
    }

    @Test
    void unknownClassName() {
        Exception e = assertThrows(Exception.class, () -> entities(Map.of(OPTION, FIRST + ",com.foo.Unknown")));

        Throwable root = e;
        boolean found = false;
        while (root != null) {
            found |= String.valueOf(root.getMessage()).contains("Entity class 'com.foo.Unknown'");
            root = root.getCause();
        }
        assertTrue(found, () -> "Should name the class: " + e);
    }

    @Test
    void classes() {
        HibernateComponent component = new HibernateComponent();
        Class<?>[] classes = { HibernateTestEntity.class, SecondEntity.class };

        component.setEntityClasses(classes);
        assertArrayEquals(classes, component.getEntityClasses());

        component.setEntityClasses(List.of(HibernateTestEntity.class, SecondEntity.class));
        assertArrayEquals(classes, component.getEntityClasses());
    }

    private static Set<Class<?>> entities(Map<String, String> options) throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");

        Main main = new Main();
        try {
            main.bind("shopDb", dataSource);
            main.addInitialProperty("camel.component.hibernate.data-source", "#bean:shopDb");
            options.forEach(main::addInitialProperty);
            main.start();

            SessionFactory sessionFactory
                    = main.getCamelContext().getComponent("hibernate", HibernateComponent.class).getSessionFactory();
            return sessionFactory.getMetamodel().getEntities().stream()
                    .map(EntityType::getJavaType).collect(Collectors.toSet());
        } finally {
            main.stop();
        }
    }

    @Entity
    public static class SecondEntity {
        @Id
        private Long id;
    }
}
