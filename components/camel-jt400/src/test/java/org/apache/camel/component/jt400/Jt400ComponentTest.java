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

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import com.ibm.as400.access.AS400ConnectionPool;
import org.apache.camel.Endpoint;
import org.apache.camel.ResolveEndpointFailedException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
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

    @Test
    public void testUserIDAndPasswordAsQueryParameters() {
        Jt400Endpoint endpoint = context.getEndpoint(
                "jt400://host/qsys.lib/library.lib/queue.dtaq?connectionPool=#mockPool&userID=bob&password=RAW(se&cr+t)",
                Jt400Endpoint.class);
        assertEquals("host", endpoint.getConfiguration().getSystemName());
        assertEquals("/qsys.lib/library.lib/queue.dtaq", endpoint.getConfiguration().getObjectPath());
        assertEquals("bob", endpoint.getUserID());
        assertEquals("se&cr+t", endpoint.getPassword());
        assertFalse(endpoint.toString().contains("se&cr+t"), endpoint.toString());
    }

    @Test
    public void testEndpointUriFactory() throws Exception {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("systemName", "host");
        params.put("objectPath", "qsys.lib/library.lib/queue.dtaq");
        params.put("userID", "bob");
        params.put("password", "secret");
        params.put("connectionPool", "#mockPool");
        String uri = context.getCamelContextExtension().getEndpointUriFactory("jt400").buildUri("jt400", params);
        Jt400Endpoint endpoint = context.getEndpoint(uri, Jt400Endpoint.class);
        assertEquals("host", endpoint.getConfiguration().getSystemName());
        assertEquals("/qsys.lib/library.lib/queue.dtaq", endpoint.getConfiguration().getObjectPath());
        assertEquals("bob", endpoint.getUserID());
        assertEquals("secret", endpoint.getPassword());
    }

    @Test
    public void testUserInUserInfoAndPasswordAsQueryParameter() {
        Jt400Endpoint endpoint = context.getEndpoint(
                "jt400://bob@host/qsys.lib/library.lib/queue.dtaq?connectionPool=#mockPool&password=secret",
                Jt400Endpoint.class);
        assertEquals("bob", endpoint.getUserID());
        assertEquals("secret", endpoint.getPassword());
        assertFalse(endpoint.toString().contains("secret"), endpoint.toString());
    }

    @Test
    public void testUserIDAndPasswordInUserInfo() {
        Jt400Endpoint endpoint = context.getEndpoint(
                "jt400://bob:secret@host/qsys.lib/library.lib/queue.dtaq?connectionPool=#mockPool", Jt400Endpoint.class);
        assertEquals("host", endpoint.getConfiguration().getSystemName());
        assertEquals("bob", endpoint.getUserID());
        assertEquals("secret", endpoint.getPassword());
        assertFalse(endpoint.toString().contains("secret"), endpoint.toString());
    }

    @Test
    public void testSameValueInUserInfoAndQueryParameter() {
        Jt400Endpoint endpoint = context.getEndpoint(
                "jt400://bob:secret@host/qsys.lib/library.lib/queue.dtaq?connectionPool=#mockPool&userID=bob&password=secret",
                Jt400Endpoint.class);
        assertEquals("bob", endpoint.getUserID());
        assertEquals("secret", endpoint.getPassword());
    }

    @Test
    public void testConflictingPassword() {
        IllegalArgumentException e = assertEndpointFails(
                "jt400://bob:s3cr3t@host/qsys.lib/library.lib/queue.dtaq?connectionPool=#mockPool&password=0th3r");
        assertTrue(e.getMessage().contains("two different values for password"), e.getMessage());
        assertFalse(e.getMessage().contains("s3cr3t"), e.getMessage());
        assertFalse(e.getMessage().contains("0th3r"), e.getMessage());
    }

    @Test
    public void testConflictingUserID() {
        IllegalArgumentException e = assertEndpointFails(
                "jt400://bob:secret@host/qsys.lib/library.lib/queue.dtaq?connectionPool=#mockPool&userID=alice");
        assertTrue(e.getMessage().contains("two different values for userID"), e.getMessage());
    }

    @Test
    public void testMissingPassword() {
        IllegalArgumentException e = assertEndpointFails(
                "jt400://host/qsys.lib/library.lib/queue.dtaq?connectionPool=#mockPool&userID=bob");
        assertTrue(e.getMessage().contains("needs the password"), e.getMessage());
        e = assertEndpointFails("jt400://bob@host/qsys.lib/library.lib/queue.dtaq?connectionPool=#mockPool");
        assertTrue(e.getMessage().contains("needs the password"), e.getMessage());
    }

    @Test
    public void testMissingUserID() {
        IllegalArgumentException e = assertEndpointFails(
                "jt400://host/qsys.lib/library.lib/queue.dtaq?connectionPool=#mockPool&password=secret");
        assertTrue(e.getMessage().contains("needs the user profile"), e.getMessage());
        assertFalse(e.getMessage().contains("secret"), e.getMessage());
    }

    private IllegalArgumentException assertEndpointFails(String uri) {
        ResolveEndpointFailedException e
                = assertThrows(ResolveEndpointFailedException.class, () -> context.getEndpoint(uri));
        return assertInstanceOf(IllegalArgumentException.class, e.getCause());
    }

}
