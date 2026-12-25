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
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.zookeeper.CreateMode;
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
 * The consumer's session expires while the server is down: the consumer cannot connect within connectTimeout, and keeps
 * trying (after the backoff) until the server is back. The server runs in the test JVM. Every wait is bounded (20
 * seconds).
 */
class ZooKeeperConsumerServerOutageTest extends CamelTestSupport {

    private static final String NODE = "/camel-server-outage";

    @TempDir
    Path dataDir;

    private final CountDownLatch processing = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);

    private int port;
    private ZooKeeperServer server;
    private NIOServerCnxnFactory factory;

    @Override
    protected void setupResources() throws Exception {
        startServer(0);
        port = factory.getLocalPort();
        ZooKeeper client = connect(0, null);
        try {
            client.create(NODE, bytes("one"), Ids.OPEN_ACL_UNSAFE, CreateMode.PERSISTENT);
        } finally {
            client.close();
        }
    }

    @Override
    protected void cleanupResources() throws Exception {
        release.countDown();
        stopServer();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // without repeat, nothing but the restart after the failure runs the sequence again
                // the first exchange holds the operations thread of the consumer until the test releases it
                from("zookeeper://127.0.0.1:" + port + NODE + "?backoff=300&connectTimeout=300")
                        .routeId("outage")
                        .process(e -> {
                            if (processing.getCount() > 0) {
                                processing.countDown();
                                assertTrue(release.await(20, TimeUnit.SECONDS), "the test did not release the route");
                            }
                        })
                        .to("mock:data");
            }
        };
    }

    @Test
    void reconnectsWhenTheServerIsBack() throws Exception {
        assertTrue(processing.await(20, TimeUnit.SECONDS), "the route did not receive the first data");

        // expire the session while the operations thread routes the first exchange, then stop the server: the
        // consumer must open a new session, and cannot while the server is down
        ZooKeeperEndpoint endpoint = (ZooKeeperEndpoint) context.getRoute("outage").getEndpoint();
        ZooKeeper consumerHandle = endpoint.getConnectionManager().getConnection();
        expire(consumerHandle);
        await().atMost(20, TimeUnit.SECONDS).until(() -> !consumerHandle.getState().isAlive());
        stopServer();
        release.countDown();

        // the consumer waits for a connection, gives up after connectTimeout, and waits for the backoff to try again
        await().atMost(20, TimeUnit.SECONDS).pollInterval(10, TimeUnit.MILLISECONDS)
                .until(() -> operationsThreadIn(ConnectionHolder.class.getName(), "getZooKeeper"));
        await().atMost(20, TimeUnit.SECONDS).pollInterval(10, TimeUnit.MILLISECONDS)
                .until(() -> !operationsThreadIn(ConnectionHolder.class.getName(), "getZooKeeper")
                        && operationsThreadIn(ZooKeeperConsumer.class.getName() + "$OperationsExecutor",
                                "backoffAndThenRestart"));

        startServer(port);

        // the restarted sequence reads the data again on the new session (without repeat, only a restart reads it)
        MockEndpoint mock = getMockEndpoint("mock:data");
        await().atMost(20, TimeUnit.SECONDS).until(() -> mock.getReceivedCounter() == 2);
        assertTrue(mock.getReceivedExchanges().stream()
                .allMatch(e -> "one".equals(new String(e.getIn().getBody(byte[].class), StandardCharsets.UTF_8))));
    }

    private void startServer(int bindPort) throws Exception {
        File dir = dataDir.toFile();
        server = new ZooKeeperServer(dir, dir, 2000);
        factory = new NIOServerCnxnFactory();
        factory.configure(new InetSocketAddress("127.0.0.1", bindPort), 60);
        factory.startup(server);
    }

    private void stopServer() {
        if (factory != null) {
            factory.shutdown();
            factory = null;
        }
        if (server != null) {
            server.shutdown();
            server = null;
        }
    }

    private static boolean operationsThreadIn(String className, String methodName) {
        return Thread.getAllStackTraces().entrySet().stream()
                .filter(e -> e.getKey().getName().contains("Camel-Zookeeper OperationsExecutor"))
                .anyMatch(e -> Arrays.stream(e.getValue())
                        .anyMatch(f -> className.equals(f.getClassName()) && methodName.equals(f.getMethodName())));
    }

    private ZooKeeper connect(long sessionId, byte[] password) throws Exception {
        CountDownLatch connected = new CountDownLatch(1);
        ZooKeeper zk = password == null
                ? new ZooKeeper("127.0.0.1:" + port, 10000, e -> countDownWhenConnected(e.getState(), connected))
                : new ZooKeeper(
                        "127.0.0.1:" + port, 10000, e -> countDownWhenConnected(e.getState(), connected), sessionId,
                        password);
        assertTrue(connected.await(20, TimeUnit.SECONDS), "the test client did not connect");
        return zk;
    }

    private static void countDownWhenConnected(KeeperState state, CountDownLatch connected) {
        if (state == KeeperState.SyncConnected) {
            connected.countDown();
        }
    }

    /**
     * Closes the session of the given handle from a second client, so that the server expires it for the handle.
     */
    private void expire(ZooKeeper handle) throws Exception {
        ZooKeeper other = connect(handle.getSessionId(), handle.getSessionPasswd());
        other.close();
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }
}
