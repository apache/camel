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
package org.apache.camel.component.drill;

import org.apache.camel.Endpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class EndpointTest extends CamelTestSupport {

    private static final String HOST = "my.host.me";
    private static final Integer PORT = 4000;
    private static final String DIRECTORY = "directory";
    private static final String CLUSTERID = "clusterId";
    private static final DrillConnectionMode MODE = DrillConnectionMode.ZK;

    @Test
    void testZKJdbcURL() {
        Endpoint endpoint = context.getEndpoint(
                "drill://" + HOST + "?port=" + PORT + "&directory=" + DIRECTORY + "&clusterId=" + CLUSTERID + "&mode=" + MODE);

        final String uri = "jdbc:drill:zk=" + HOST + ":" + PORT + "/" + DIRECTORY + "/" + CLUSTERID;

        assertTrue(endpoint instanceof DrillEndpoint);

        assertEquals(HOST, ((DrillEndpoint) endpoint).getHost());
        assertEquals(PORT, ((DrillEndpoint) endpoint).getPort());
        assertEquals(DIRECTORY, ((DrillEndpoint) endpoint).getDirectory());
        assertEquals(CLUSTERID, ((DrillEndpoint) endpoint).getClusterId());
        assertEquals(MODE, ((DrillEndpoint) endpoint).getMode());

        assertEquals(uri, ((DrillEndpoint) endpoint).toJDBCUri());
    }

    @Test
    void testZKJdbcURLWithoutDirectoryAndClusterId() {
        assertEquals("jdbc:drill:zk=" + HOST + ":" + PORT, jdbcUri("drill://" + HOST + "?port=" + PORT));
    }

    @Test
    void testZKJdbcURLWithDirectoryOnly() {
        // a single path segment would be a ZooKeeper chroot for the Drill JDBC driver
        assertEquals("jdbc:drill:zk=" + HOST + ":" + PORT + "/" + DIRECTORY + "/drillbits1",
                jdbcUri("drill://" + HOST + "?port=" + PORT + "&directory=" + DIRECTORY));
    }

    @Test
    void testZKJdbcURLWithClusterIdOnly() {
        assertEquals("jdbc:drill:zk=" + HOST + ":" + PORT + "/drill/" + CLUSTERID,
                jdbcUri("drill://" + HOST + "?port=" + PORT + "&clusterId=" + CLUSTERID));
    }

    @Test
    void testZKJdbcURLLocal() {
        assertEquals("jdbc:drill:zk=local", jdbcUri("drill://local"));
        assertEquals("jdbc:drill:zk=local",
                jdbcUri("drill://local?port=" + PORT + "&directory=" + DIRECTORY + "&clusterId=" + CLUSTERID));
    }

    @Test
    void testDrillbitJdbcURL() {
        assertEquals("jdbc:drill:drillbit=" + HOST + ":31010",
                jdbcUri("drill://" + HOST + "?port=31010&mode=DRILLBIT&directory=" + DIRECTORY + "&clusterId=" + CLUSTERID));
        assertEquals("jdbc:drill:drillbit=local:31010", jdbcUri("drill://local?port=31010&mode=DRILLBIT"));
    }

    private String jdbcUri(String uri) {
        return context.getEndpoint(uri, DrillEndpoint.class).toJDBCUri();
    }

}
