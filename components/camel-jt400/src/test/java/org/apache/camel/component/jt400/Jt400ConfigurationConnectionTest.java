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

import com.ibm.as400.access.AS400;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class Jt400ConfigurationConnectionTest extends Jt400TestSupport {

    private Jt400Configuration jt400Configuration;
    private AS400 connection;

    @Override
    public void doPostSetup() throws Exception {
        jt400Configuration
                = new Jt400Configuration("jt400://USER:password@host/QSYS.LIB/LIBRARY.LIB/QUEUE.DTAQ", getConnectionPool());
        jt400Configuration.setCcsid(37);
        connection = jt400Configuration.getConnection();
    }

    @Override
    protected void cleanupResources() {
        if (connection != null) {
            jt400Configuration.releaseConnection(connection);
        }
    }

    @Test
    public void testSystemName() {
        assertEquals("host", connection.getSystemName());
    }

    @Test
    public void testUserId() {
        assertEquals("USER", connection.getUserId());
    }

    @Test
    public void testCssid() {
        assertEquals(37, connection.getCcsid());
    }

    @Test
    public void testCcsidWithReusedConnection() throws Exception {
        AS400 pooled = new AS400("host", "USER", "password".toCharArray());
        // a pool that hands back the same AS400 object, like a real pool does after it is returned
        MockAS400ConnectionPool pool = new MockAS400ConnectionPool() {
            @Override
            public AS400 getConnection(String systemName, String userID, String password) {
                return pooled;
            }
        };
        try {
            Jt400Configuration configuration
                    = new Jt400Configuration("jt400://USER:password@host/QSYS.LIB/LIBRARY.LIB/QUEUE.DTAQ", pool);
            configuration.setCcsid(37);

            AS400 first = configuration.getConnection();
            assertEquals(37, first.getCcsid());
            // the properties of an AS400 object are frozen once it connects (getServicePort does the same offline)
            first.getServicePort(AS400.COMMAND);
            assertTrue(first.arePropertiesFrozen());

            AS400 second = configuration.getConnection();
            assertSame(first, second);
            assertEquals(37, second.getCcsid());
        } finally {
            pool.close();
        }
    }

    @Test
    public void testGuiAvailable() {
        assertFalse(connection.isGuiAvailable());
    }

}
