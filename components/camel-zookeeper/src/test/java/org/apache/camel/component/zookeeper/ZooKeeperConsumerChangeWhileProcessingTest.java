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
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.zookeeper.CreateMode;
import org.apache.zookeeper.Watcher.Event.EventType;
import org.apache.zookeeper.Watcher.Event.KeeperState;
import org.apache.zookeeper.ZooDefs.Ids;
import org.apache.zookeeper.ZooKeeper;
import org.apache.zookeeper.server.NIOServerCnxnFactory;
import org.apache.zookeeper.server.ZooKeeperServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A change of the znode that is made after the consumer read it, and before the consumer waits for the next change,
 * must be consumed too. The routes make such a change themselves, while they process the first exchange. The ZooKeeper
 * server runs in the test JVM.
 */
class ZooKeeperConsumerChangeWhileProcessingTest extends CamelTestSupport {

    private static final String NODE = "/camel-change-while-processing";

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
        client.create(NODE, bytes("one"), Ids.OPEN_ACL_UNSAFE, CreateMode.PERSISTENT);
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
                // each test starts the route it needs
                String uri = "zookeeper://127.0.0.1:" + port + NODE + "?repeat=true";
                from(uri).routeId("data").autoStartup(false)
                        .process(onFirstExchange(e -> client.setData(NODE, bytes("two"), -1)))
                        .to("mock:data");
                from(uri + "&sendEmptyMessageOnDelete=true").routeId("delete").autoStartup(false)
                        .process(onFirstExchange(e -> client.delete(NODE, -1)))
                        .to("mock:delete");
                from(uri + "&listChildren=true").routeId("children").autoStartup(false)
                        .process(onFirstExchange(
                                e -> client.create(NODE + "/child", null, Ids.OPEN_ACL_UNSAFE, CreateMode.PERSISTENT)))
                        .to("mock:children");
            }
        };
    }

    @Test
    void consumesDataThatChangedWhileProcessing() throws Exception {
        List<Exchange> received = consumeTwo("data");

        assertArrayEquals(bytes("one"), received.get(0).getMessage().getBody(byte[].class));
        assertArrayEquals(bytes("two"), received.get(1).getMessage().getBody(byte[].class));
        assertEquals(EventType.NodeDataChanged, eventType(received.get(1)));
    }

    @Test
    void consumesDeleteWhileProcessing() throws Exception {
        List<Exchange> received = consumeTwo("delete");

        assertNull(received.get(1).getMessage().getBody());
        assertEquals(EventType.NodeDeleted, eventType(received.get(1)));
    }

    @Test
    void consumesChildThatWasAddedWhileProcessing() throws Exception {
        List<Exchange> received = consumeTwo("children");

        assertEquals(List.of(), received.get(0).getMessage().getBody());
        assertEquals(List.of("child"), received.get(1).getMessage().getBody());
        assertEquals(EventType.NodeChildrenChanged, eventType(received.get(1)));
    }

    private List<Exchange> consumeTwo(String routeId) throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:" + routeId);
        mock.expectedMessageCount(2);
        context.getRouteController().startRoute(routeId);
        MockEndpoint.assertIsSatisfied(context, 10, TimeUnit.SECONDS);
        return mock.getReceivedExchanges();
    }

    private static Processor onFirstExchange(Processor change) {
        AtomicBoolean first = new AtomicBoolean(true);
        return e -> {
            if (first.getAndSet(false)) {
                change.process(e);
            }
        };
    }

    private static Object eventType(Exchange exchange) {
        return exchange.getMessage().getHeader(ZooKeeperMessage.ZOOKEEPER_EVENT_TYPE);
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }
}
