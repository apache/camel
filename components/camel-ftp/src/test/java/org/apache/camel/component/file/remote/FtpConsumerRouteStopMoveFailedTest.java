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
package org.apache.camel.component.file.remote;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-28794: a remote file whose exchange is cut off by a route stop is not moved to moveFailed. It stays in place,
 * and is consumed again when the route is started again.
 */
class FtpConsumerRouteStopMoveFailedTest extends CamelTestSupport {

    private final CountDownLatch started = new CountDownLatch(1);
    private final CountDownLatch proceed = new CountDownLatch(1);
    private FakeFtpServer server;

    @BeforeEach
    void startServer() throws Exception {
        server = new FakeFtpServer();
    }

    @AfterEach
    void stopServer() throws Exception {
        proceed.countDown();
        server.close();
    }

    @Test
    void cutOffFileStaysInPlaceAndIsConsumedAfterRestart() throws Exception {
        server.addFile("/inbox/hello.txt", "Hello World".getBytes(StandardCharsets.UTF_8));
        MockEndpoint mock = getMockEndpoint("mock:result");
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("ftp://camel@127.0.0.1:" + server.port() + "/inbox?password=secret&passiveMode=true"
                     + "&move=done&moveFailed=error&initialDelay=0&delay=100").routeId("foo")
                        .process(FtpConsumerRouteStopMoveFailedTest.this::block)
                        .convertBodyTo(String.class).to("mock:result");
            }
        });
        assertTrue(started.await(20, TimeUnit.SECONDS), "the file must be in flight");

        // the exchange is still in flight at the timeout, so the stop is forced
        context.getRouteController().stopRoute("foo", 100, TimeUnit.MILLISECONDS);
        proceed.countDown();
        await().atMost(20, TimeUnit.SECONDS).until(() -> context.getInflightRepository().size() == 0);

        assertEquals(0, mock.getReceivedCounter(), "the exchange must be cut off");
        assertEquals(Set.of("/inbox/hello.txt"), server.files().keySet());

        mock.expectedBodiesReceived("Hello World");
        context.getRouteController().startRoute("foo");
        mock.assertIsSatisfied();
        await().atMost(20, TimeUnit.SECONDS)
                .untilAsserted(() -> assertEquals(Set.of("/inbox/done/hello.txt"), server.files().keySet()));
    }

    /**
     * Blocks until the route is stopped, and swallows the interrupt of the forced stop, as a step can: with the thread
     * still interrupted, a rollback could not connect again to move the file, and it would stay in place by accident.
     */
    private void block(Exchange exchange) {
        started.countDown();
        while (proceed.getCount() > 0) {
            try {
                proceed.await();
            } catch (InterruptedException e) {
                // keep blocking
            }
        }
    }
}
