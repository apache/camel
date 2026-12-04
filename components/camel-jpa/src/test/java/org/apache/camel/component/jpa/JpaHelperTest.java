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

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class JpaHelperTest {

    private CamelContext camelContext;
    private EntityManagerFactory entityManagerFactory;
    private EntityManager closedEntityManager;
    private EntityManager newEntityManager;
    private Exchange exchange;

    @BeforeEach
    public void setUp() {
        camelContext = new DefaultCamelContext();
        entityManagerFactory = mock(EntityManagerFactory.class);
        closedEntityManager = mock(EntityManager.class);
        when(closedEntityManager.isOpen()).thenReturn(false);
        newEntityManager = mock(EntityManager.class);
        when(newEntityManager.isOpen()).thenReturn(true);
        when(entityManagerFactory.createEntityManager()).thenReturn(newEntityManager);

        exchange = new DefaultExchange(camelContext);
        exchange.getIn().setHeader(JpaConstants.ENTITY_MANAGER, closedEntityManager);
    }

    @AfterEach
    public void tearDown() throws Exception {
        camelContext.close();
    }

    @Test
    public void testClosedEntityManagerIsRecreatedWhenAllowed() {
        EntityManager em = JpaHelper.getTargetEntityManager(exchange, entityManagerFactory, true, false, true);

        assertSame(newEntityManager, em);
    }

    @Test
    public void testClosedEntityManagerIsKeptWhenRecreateIsNotAllowed() {
        // allowRecreate=false must be honoured: the passed-in EntityManager is returned as is
        EntityManager em = JpaHelper.getTargetEntityManager(exchange, entityManagerFactory, true, false, false);

        assertSame(closedEntityManager, em);
        verify(entityManagerFactory, never()).createEntityManager();
    }
}
