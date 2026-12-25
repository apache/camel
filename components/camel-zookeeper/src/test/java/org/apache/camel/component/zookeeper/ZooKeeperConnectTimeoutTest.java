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

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Without a reachable ZooKeeper server, the wait for the connection ends after connectTimeout. The servers are a port
 * on which nobody listens. Every wait is bounded (20 seconds), far above the small connectTimeout of the tests.
 */
class ZooKeeperConnectTimeoutTest extends CamelTestSupport {

    private static final Duration BOUND = Duration.ofSeconds(20);

    private final String server = "127.0.0.1:" + freePort();

    private static int freePort() {
        // bind and close: nobody listens on the port afterwards
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void connectionHolderFailsAfterTheConnectTimeout() {
        ZooKeeperConfiguration configuration = new ZooKeeperConfiguration();
        configuration.addZookeeperServer(server);
        configuration.setConnectTimeout(300);
        ConnectionHolder holder = new ConnectionHolder(configuration);
        try {
            RuntimeCamelException e = assertTimeoutPreemptively(BOUND,
                    () -> assertThrows(RuntimeCamelException.class, holder::getZooKeeper));
            assertEquals("Could not connect to ZooKeeper at " + server + " within 300 ms (connectTimeout)", e.getMessage());

            // the handle that did not connect is closed, and the next call tries again with a new one
            RuntimeCamelException again = assertTimeoutPreemptively(BOUND,
                    () -> assertThrows(RuntimeCamelException.class, holder::getZooKeeper));
            assertEquals(e.getMessage(), again.getMessage());
        } finally {
            holder.closeConnection();
        }
    }

    @Test
    void consumerRouteFailsToStart() throws Exception {
        CamelContext other = new DefaultCamelContext();
        try {
            other.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("zookeeper://" + server + "/camel-connect-timeout?connectTimeout=300").routeId("zk")
                            .to("mock:result");
                }
            });
            Exception e = assertTimeoutPreemptively(BOUND, () -> assertThrows(Exception.class, other::start));
            assertNotNull(findConnectFailure(e), "the start must fail with the connect failure, was: " + e);
        } finally {
            other.stop();
        }
    }

    @Test
    void exchangeFailsWhenTheProducerCannotConnect() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // the producer starts with the first exchange, so the connect fails the exchange
                from("direct:start")
                        .to("zookeeper://" + server + "/camel-connect-timeout?connectTimeout=300&lazyStartProducer=true");
            }
        });
        CamelExecutionException e = assertTimeoutPreemptively(BOUND,
                () -> assertThrows(CamelExecutionException.class, () -> template.sendBody("direct:start", "hello")));
        assertNotNull(findConnectFailure(e), "the exchange must fail with the connect failure, was: " + e);
    }

    @Test
    void connectTimeoutMustBePositive() {
        Exception e = assertThrows(Exception.class,
                () -> context.getEndpoint("zookeeper:" + server + "/zoo?connectTimeout=0"));
        Throwable cause = e;
        while (cause.getCause() != null && !(cause instanceof IllegalArgumentException)) {
            cause = cause.getCause();
        }
        assertTrue(cause instanceof IllegalArgumentException, "expected an IllegalArgumentException, was: " + e);
        assertEquals("The connectTimeout option must be a positive number of milliseconds, was: 0", cause.getMessage());
    }

    private Throwable findConnectFailure(Throwable e) {
        Throwable cause = e;
        while (cause != null) {
            if (cause.getMessage() != null && cause.getMessage().startsWith("Could not connect to ZooKeeper at " + server)) {
                return cause;
            }
            cause = cause.getCause();
        }
        return null;
    }
}
