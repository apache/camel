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
package org.apache.camel.component.netty.http;

import java.util.concurrent.TimeUnit;

import io.netty.channel.EventLoopGroup;
import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.netty.NettyWorkerPoolBuilder;
import org.apache.camel.test.AvailablePortFinder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.apache.camel.component.netty.http.RawHttpClient.get;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The server closes the connections it accepted when it stops, also when the worker event loop group is configured,
 * which the server does not shut down (CAMEL-28117).
 */
public class NettyHttpStopClosesConnectionsTest extends BaseNettyTestSupport {

    private static final int CLOSE_TIMEOUT = 20000;

    @RegisterExtension
    AvailablePortFinder.Port port2 = AvailablePortFinder.find();

    @BindToRegistry("serverWorkers")
    private final EventLoopGroup serverWorkers
            = new NettyWorkerPoolBuilder().withWorkerCount(2).withName("NettyHttpServer").build();

    @AfterEach
    public void shutdownWorkers() throws Exception {
        // the server does not shut down a configured worker group, so stop the routes first, then the group
        context.stop();
        serverWorkers.shutdownGracefully(0, 5, TimeUnit.SECONDS).await(10, TimeUnit.SECONDS);
    }

    @Test
    public void testStopClosesKeptAliveConnectionOnceTheLastRouteOfThePortStops() throws Exception {
        try (RawHttpClient client = new RawHttpClient(getPort())) {
            assertEquals("Bye foo", client.send(get("/foo")).body());

            // another route on the same port stops: the server keeps running, and so does the connection
            context.getRouteController().stopRoute("other");
            assertEquals("Bye foo", client.send(get("/foo")).body());

            // the last route on the port stops: the server stops and closes the connection
            context.getRouteController().stopRoute("foo");
            assertTrue(client.awaitClose(CLOSE_TIMEOUT), "The kept-alive connection should be closed when the server stops");
        }
    }

    @Test
    public void testSuspendClosesKeptAliveConnection() throws Exception {
        try (RawHttpClient client = new RawHttpClient(port2.getPort())) {
            assertEquals("Bye bar", client.send(get("/bar")).body());

            context.getRouteController().suspendRoute("bar");
            assertTrue(client.awaitClose(CLOSE_TIMEOUT),
                    "The kept-alive connection should be closed when the consumer is suspended");
        }

        context.getRouteController().resumeRoute("bar");
        try (RawHttpClient client = new RawHttpClient(port2.getPort())) {
            assertEquals("Bye bar", client.send(get("/bar")).body());
            assertFalse(client.awaitClose(100), "The connection should be kept alive while the route runs");
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("netty-http:http://localhost:" + getPort() + "/foo?workerGroup=#serverWorkers").routeId("foo")
                        .setBody(constant("Bye foo"));

                from("netty-http:http://localhost:" + getPort() + "/other?workerGroup=#serverWorkers").routeId("other")
                        .setBody(constant("Bye other"));

                from("netty-http:http://localhost:" + port2.getPort()
                     + "/bar?workerGroup=#serverWorkers&send503whenSuspended=false").routeId("bar")
                        .setBody(constant("Bye bar"));
            }
        };
    }
}
