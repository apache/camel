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
package org.apache.camel.component.jt400;

import java.util.concurrent.atomic.AtomicBoolean;

import com.ibm.as400.access.AS400ConnectionPool;
import org.apache.camel.Endpoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Test case for {@link Jt400Component}
 */
public class Jt400ComponentTest extends Jt400TestSupport {

    private Jt400Component component;

    @Override
    public void doPostSetup() {
        component = new Jt400Component();
        component.setCamelContext(context);
    }

    /**
     * Test creation of a {@link Jt400Endpoint} for Datq
     */
    @Test
    public void testCreateDatqEndpoint() throws Exception {
        Endpoint endpoint = component
                .createEndpoint("jt400://user:password@host/qsys.lib/library.lib/queue.dtaq?connectionPool=#mockPool");
        assertNotNull(endpoint);
        assertTrue(endpoint instanceof Jt400Endpoint);
    }

    /**
     * Test creation of a {@link Jt400Endpoint} for pgm calls
     */
    @Test
    public void testCreatePgmEndpoint() throws Exception {
        Endpoint endpoint = component
                .createEndpoint("jt400://user:password@host/qsys.lib/library.lib/queue.pgm?connectionPool=#mockPool");
        assertNotNull(endpoint);
        assertTrue(endpoint instanceof Jt400Endpoint);
    }

    /**
     * Test exception when trying to access any other object type on AS/400
     */
    @Test
    public void testCreateEndpointForOtherObjectType() {
        assertThrows(Exception.class,
                () -> component.createEndpoint("jt400://user:password@host/qsys.lib/library.lib/program.xxx"));
    }

    /**
     * Test creation of a {@link Jt400Endpoint} secured for Datq
     */
    @Test
    public void testCreateDatqSecuredEndpoint() throws Exception {
        Endpoint endpoint = component
                .createEndpoint(
                        "jt400://user:password@host/qsys.lib/library.lib/queue.dtaq?connectionPool=#mockPool&secured=true");
        assertNotNull(endpoint);
        assertTrue(endpoint instanceof Jt400Endpoint);
        assertTrue(((Jt400Endpoint) endpoint).isSecured());
    }

    /**
     * Test creation of a {@link Jt400Endpoint} secured for pgm calls
     */
    @Test
    public void testCreatePgmSecuredEndpoint() throws Exception {
        Endpoint endpoint = component
                .createEndpoint(
                        "jt400://user:password@host/qsys.lib/library.lib/queue.pgm?connectionPool=#mockPool&secured=true");
        assertNotNull(endpoint);
        assertTrue(endpoint instanceof Jt400Endpoint);
        assertTrue(((Jt400Endpoint) endpoint).isSecured());
    }

    @Test
    public void testUserConnectionPoolNotClosedOnShutdown() {
        AtomicBoolean closed = new AtomicBoolean();
        MockAS400ConnectionPool pool = new MockAS400ConnectionPool() {
            @Override
            public void close() {
                closed.set(true);
                super.close();
            }
        };
        try {
            Jt400Component jt400 = new Jt400Component();
            jt400.setCamelContext(context);
            jt400.setConnectionPool(pool);
            jt400.start();
            jt400.shutdown();

            assertFalse(closed.get(), "the connection pool of the user must not be closed");
        } finally {
            pool.close();
        }
    }

    @Test
    public void testDefaultConnectionPoolClosedOnShutdown() {
        Jt400Component jt400 = new Jt400Component();
        jt400.setCamelContext(context);
        jt400.start();
        AS400ConnectionPool pool = jt400.getConnectionPool();
        jt400.shutdown();

        // the default pool is closed and a new one is created on the next use
        assertNotSame(pool, jt400.getConnectionPool());
        jt400.getConnectionPool().close();
    }

}
