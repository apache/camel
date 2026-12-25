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

import java.io.File;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.zookeeper.CreateMode;
import org.apache.zookeeper.Op;
import org.apache.zookeeper.Watcher.Event.KeeperState;
import org.apache.zookeeper.ZooDefs.Ids;
import org.apache.zookeeper.ZooKeeper;
import org.apache.zookeeper.server.NIOServerCnxnFactory;
import org.apache.zookeeper.server.ZooKeeperServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A consumer with listChildren and repeat against a ZooKeeper server that runs in the test JVM: it keeps consuming
 * after the watched znode was deleted and created again.
 */
class ZooKeeperConsumerListChildrenTest extends CamelTestSupport {

    private static final String NODE = "/camel-consumer-children";

    @TempDir
    Path dataDir;

    private ZooKeeperServer server;
    private NIOServerCnxnFactory factory;
    private ZooKeeper client;
    private int port;

    @Override
    protected void setupResources() throws Exception {
        File dir = dataDir.toFile();
        server = new ZooKeeperServer(dir, dir, 2000);
        factory = new NIOServerCnxnFactory();
        // port 0: the OS picks a free port
        factory.configure(new InetSocketAddress("127.0.0.1", 0), 60);
        factory.startup(server);
        port = factory.getLocalPort();

        CountDownLatch connected = new CountDownLatch(1);
        client = new ZooKeeper("127.0.0.1:" + port, 20000, e -> {
            if (e.getState() == KeeperState.SyncConnected) {
                connected.countDown();
            }
        });
        assertTrue(connected.await(20, TimeUnit.SECONDS), "the test client did not connect");
        client.create(NODE, null, Ids.OPEN_ACL_UNSAFE, CreateMode.PERSISTENT);
    }

    @Override
    protected void cleanupResources() throws Exception {
        if (client != null) {
            client.close();
        }
        if (factory != null) {
            factory.shutdown();
        }
        if (server != null) {
            server.shutdown();
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("zookeeper://127.0.0.1:" + port + NODE + "?listChildren=true&repeat=true")
                        .to("mock:children");
            }
        };
    }

    @Test
    void consumesAgainAfterTheNodeWasDeletedAndCreatedAgain() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:children");
        await().atMost(20, TimeUnit.SECONDS).until(() -> received(mock, List.of()));
        // the consumer watches the children once it has listed them; the delete must not leave it waiting for good
        // (the test client sets no watches, so a watch on the server is the one of the consumer)
        await().atMost(20, TimeUnit.SECONDS).until(() -> server.getZKDatabase().getDataTree().getWatchCount() > 0);

        client.delete(NODE, -1);
        // the delete used up the children watch; the consumer goes back to waiting for the znode to exist
        await().atMost(20, TimeUnit.SECONDS).until(() -> server.getZKDatabase().getDataTree().getWatchCount() > 0);

        // the znode and its child in one transaction, so the first listing of the new znode has the child
        client.multi(List.of(
                Op.create(NODE, null, Ids.OPEN_ACL_UNSAFE, CreateMode.PERSISTENT),
                Op.create(NODE + "/child", null, Ids.OPEN_ACL_UNSAFE, CreateMode.PERSISTENT)));

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> assertTrue(received(mock, List.of("child")),
                "the consumer did not list the children of the znode created again"));
    }

    private static boolean received(MockEndpoint mock, List<String> children) {
        for (Exchange exchange : mock.getReceivedExchanges()) {
            if (children.equals(exchange.getMessage().getBody(List.class))) {
                return true;
            }
        }
        return false;
    }
}
