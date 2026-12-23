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
package org.apache.camel.component.pg.replication.slot;

import java.util.Properties;

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.util.ObjectHelper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.postgresql.Driver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

@ExtendWith(MockitoExtension.class)
public class PgReplicationSlotEndpointTest {

    @Test
    public void testUriParsing() {
        PgReplicationSlotEndpoint endpoint = null;
        PgReplicationSlotComponent component = mock(PgReplicationSlotComponent.class);

        endpoint = new PgReplicationSlotEndpoint("pg-replication-slot:/database/slot:plugin", component);

        assertEquals("database", endpoint.getDatabase());
        assertEquals(Integer.valueOf(5432), endpoint.getPort());
        assertEquals("localhost", endpoint.getHost());
        assertEquals("slot", endpoint.getSlot());
        assertEquals("plugin", endpoint.getOutputPlugin());

        endpoint = new PgReplicationSlotEndpoint("pg-replication-slot:remote-server/database/slot:plugin", component);

        assertEquals("database", endpoint.getDatabase());
        assertEquals(Integer.valueOf(5432), endpoint.getPort());
        assertEquals("remote-server", endpoint.getHost());
        assertEquals("slot", endpoint.getSlot());
        assertEquals("plugin", endpoint.getOutputPlugin());

        endpoint = new PgReplicationSlotEndpoint("pg-replication-slot:remote-server:333/database/slot:plugin", component);

        assertEquals("database", endpoint.getDatabase());
        assertEquals(Integer.valueOf(333), endpoint.getPort());
        assertEquals("remote-server", endpoint.getHost());
        assertEquals("slot", endpoint.getSlot());
        assertEquals("plugin", endpoint.getOutputPlugin());

        endpoint = new PgReplicationSlotEndpoint("pg-replication-slot://remote-server:333/database/slot:plugin", component);

        assertEquals("database", endpoint.getDatabase());
        assertEquals(Integer.valueOf(333), endpoint.getPort());
        assertEquals("remote-server", endpoint.getHost());
        assertEquals("slot", endpoint.getSlot());
        assertEquals("plugin", endpoint.getOutputPlugin());
    }

    @Test
    public void testParsingBadUri() {
        PgReplicationSlotComponent component = mock(PgReplicationSlotComponent.class);
        assertThrows(IllegalArgumentException.class,
                () -> new PgReplicationSlotEndpoint("pg-replication-slot:/database/slot", component));
    }

    @Test
    public void testDatabaseNameWithHyphen() {
        PgReplicationSlotComponent component = mock(PgReplicationSlotComponent.class);
        PgReplicationSlotEndpoint endpoint
                = new PgReplicationSlotEndpoint("pg-replication-slot://remote-server:333/my-db/slot:plugin", component);

        assertEquals("my-db", endpoint.getDatabase());
        assertEquals("remote-server", endpoint.getHost());
        assertEquals(Integer.valueOf(333), endpoint.getPort());
        assertEquals("slot", endpoint.getSlot());
        assertEquals("plugin", endpoint.getOutputPlugin());
        assertEquals("my-db", jdbcUrlProperties(endpoint).getProperty("PGDBNAME"));
    }

    @Test
    public void testIpv6Host() throws Exception {
        PgReplicationSlotComponent component = mock(PgReplicationSlotComponent.class);
        PgReplicationSlotEndpoint endpoint
                = new PgReplicationSlotEndpoint("pg-replication-slot://[::1]:333/database/slot:plugin", component);

        assertEquals("::1", endpoint.getHost());
        assertEquals(Integer.valueOf(333), endpoint.getPort());
        assertEquals("database", endpoint.getDatabase());
        assertEquals("jdbc:postgresql://[::1]:333/database", endpoint.jdbcUrl());
        Properties props = jdbcUrlProperties(endpoint);
        assertEquals("[::1]", props.getProperty("PGHOST"));
        assertEquals("333", props.getProperty("PGPORT"));

        // without a port
        endpoint = new PgReplicationSlotEndpoint("pg-replication-slot://[2001:db8::1]/database/slot:plugin", component);
        assertEquals("2001:db8::1", endpoint.getHost());
        assertEquals(Integer.valueOf(5432), endpoint.getPort());

        // Camel encodes the brackets in the endpoint URI that it passes to the component
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.addComponent("pg-replication-slot", new PgReplicationSlotComponent());
            PgReplicationSlotEndpoint fromContext = context.getEndpoint(
                    "pg-replication-slot://[::1]:333/my-db/slot:test_decoding?statusInterval=5",
                    PgReplicationSlotEndpoint.class);
            assertEquals("::1", fromContext.getHost());
            assertEquals(Integer.valueOf(333), fromContext.getPort());
            assertEquals("my-db", fromContext.getDatabase());
            assertEquals("slot", fromContext.getSlot());
            assertEquals("test_decoding", fromContext.getOutputPlugin());
            assertEquals(Integer.valueOf(5), fromContext.getStatusInterval());
        }
    }

    @Test
    public void testBadUriNamesThePartThatIsWrong() {
        PgReplicationSlotComponent component = mock(PgReplicationSlotComponent.class);

        assertBadUri(component, "pg-replication-slot:/database/slot", "slot:outputPlugin");
        assertBadUri(component, "pg-replication-slot:/database/slot-1:plugin", "slot:outputPlugin");
        assertBadUri(component, "pg-replication-slot://host/slot:plugin", "The database or the slot is missing");
        assertBadUri(component, "pg-replication-slot://::1:5432/database/slot:plugin", "The host and port");
        assertBadUri(component, "pg-replication-slot://host:5432/a/b/slot:plugin", "The database must be a single");
        // the query may hold a password: it is not in the message
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> new PgReplicationSlotEndpoint("pg-replication-slot:/database/slot?password=secret", component));
        assertFalse(e.getMessage().contains("secret"), e.getMessage());
    }

    @Test
    public void testNegativeStatusIntervalFailsAtStartup() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.start();

            Exception e = assertThrows(Exception.class,
                    () -> context.getEndpoint("pg-replication-slot://localhost/database/slot:plugin?statusInterval=-1"));
            IllegalArgumentException cause = ObjectHelper.getException(IllegalArgumentException.class, e);
            assertNotNull(cause, "IllegalArgumentException expected as cause of " + e);
            assertTrue(cause.getMessage().contains("statusInterval"), cause.getMessage());
            assertTrue(cause.getMessage().contains("-1"), cause.getMessage());

            // 0 turns the status updates off and is accepted
            PgReplicationSlotEndpoint endpoint = context.getEndpoint(
                    "pg-replication-slot://localhost/database/slot:plugin?statusInterval=0", PgReplicationSlotEndpoint.class);
            assertEquals(Integer.valueOf(0), endpoint.getStatusInterval());
        }
    }

    private static void assertBadUri(PgReplicationSlotComponent component, String uri, String expected) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> new PgReplicationSlotEndpoint(uri, component));
        assertTrue(e.getMessage().contains(expected), e.getMessage());
        assertTrue(e.getMessage().contains("pg-replication-slot://host:port/database/slot:outputPlugin"), e.getMessage());
    }

    private static Properties jdbcUrlProperties(PgReplicationSlotEndpoint endpoint) {
        Properties props = Driver.parseURL(endpoint.jdbcUrl(), new Properties());
        assertNotNull(props, "the PostgreSQL JDBC driver does not accept the URL " + endpoint.jdbcUrl());
        return props;
    }
}
