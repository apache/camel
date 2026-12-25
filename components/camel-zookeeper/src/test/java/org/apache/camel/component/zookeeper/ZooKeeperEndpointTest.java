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
package org.apache.camel.component.zookeeper;

import java.util.List;

import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ZooKeeperEndpointTest extends CamelTestSupport {

    @Test
    public void multipleZooKeeperServers() {
        ZooKeeperEndpoint endpoint = context.getEndpoint("zookeeper:someserver1,someserver2:1234/zoo", ZooKeeperEndpoint.class);
        assertEquals(2, endpoint.getConfiguration().getServers().size(), "Get wrong number of servers");
        assertEquals("someserver1", endpoint.getConfiguration().getServers().get(0), "The first server address is wrong");
        assertEquals("someserver2:1234", endpoint.getConfiguration().getServers().get(1), "The second server address is wrong");
    }

    @Test
    public void endpointsDoNotShareTheServersOfTheComponentConfiguration() {
        ZooKeeperConfiguration configuration = new ZooKeeperConfiguration();
        configuration.addZookeeperServer("shared:2181");
        ZooKeeperComponent component = new ZooKeeperComponent(configuration);
        context.addComponent("zk-shared", component);

        ZooKeeperEndpoint first = context.getEndpoint("zk-shared:first:2181/zoo", ZooKeeperEndpoint.class);
        ZooKeeperEndpoint second = context.getEndpoint("zk-shared:second:2181/zoo", ZooKeeperEndpoint.class);

        assertEquals(List.of("shared:2181"), configuration.getServers(), "the component configuration was changed");
        assertEquals("shared:2181,first:2181", first.getConfiguration().getConnectString());
        assertEquals("shared:2181,second:2181", second.getConfiguration().getConnectString());
    }

    @Test
    public void unknownCreateModeFailsTheEndpoint() {
        Exception e = assertThrows(Exception.class,
                () -> context.getEndpoint("zookeeper:someserver:2181/zoo?create=true&createMode=FOO"));

        Throwable cause = e;
        while (cause.getCause() != null && !(cause instanceof IllegalArgumentException)) {
            cause = cause.getCause();
        }
        assertInstanceOf(IllegalArgumentException.class, cause);
        assertTrue(cause.getMessage().contains("Unknown create mode 'FOO'"), cause.getMessage());
    }

    @Test
    public void knownCreateModeIsAccepted() {
        ZooKeeperEndpoint endpoint = context.getEndpoint("zookeeper:someserver:2181/zoo?create=true&createMode=PERSISTENT",
                ZooKeeperEndpoint.class);
        assertEquals("PERSISTENT", endpoint.getConfiguration().getCreateMode());
    }

}
