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
package org.apache.camel.component.atom;

import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.processor.idempotent.FileIdempotentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The idempotentRepository is started and stopped by Camel (CAMEL-29154).
 */
class AtomIdempotentRepositoryLifecycleTest {

    private static final String FEED = "atom:file:src/test/data/feed.atom?throttleEntries=false&initialDelay=0&delay=100"
                                       + "&idempotentStrategy=repository";
    private static final int ENTRIES = 7;

    @TempDir
    Path dir;

    @Test
    void repositoryIsStartedAndKeepsTheIds() throws Exception {
        FileIdempotentRepository seen = repository();
        try (CamelContext context = context(seen)) {
            context.addRoutes(route("a", FEED + "&idempotentRepository=#seen"));
            MockEndpoint a = context.getEndpoint("mock:a", MockEndpoint.class);
            a.expectedMessageCount(ENTRIES);
            context.start();
            a.assertIsSatisfied();
            assertEquals(ServiceStatus.Started, seen.getStatus());
        }
        assertTrue(seen.isStopped());

        // another application with the same file does not get the entries again, only the one that is not in the file
        FileIdempotentRepository again = repository();
        try (CamelContext context = context(again)) {
            context.addRoutes(route("a", FEED + "&idempotentRepository=#seen"));
            context.start();
            again.remove("tag:blogger.com,1999:blog-637417304187784899.post-459928383168678386");
            MockEndpoint a = context.getEndpoint("mock:a", MockEndpoint.class);
            a.expectedMessageCount(1);
            a.assertIsSatisfied();
        }
    }

    @Test
    void repositoryUsedByTwoRoutesIsNotStoppedWithOneOfThem() throws Exception {
        FileIdempotentRepository seen = repository();
        try (CamelContext context = context(seen)) {
            context.addRoutes(route("a", FEED + "&idempotentRepository=#seen"));
            context.addRoutes(route("b", FEED + "&idempotentRepository=#seen&sortEntries=true"));
            context.start();
            MockEndpoint a = context.getEndpoint("mock:a", MockEndpoint.class);
            MockEndpoint b = context.getEndpoint("mock:b", MockEndpoint.class);
            await().atMost(20, TimeUnit.SECONDS).until(() -> a.getReceivedCounter() + b.getReceivedCounter() == ENTRIES);

            // also removes the endpoint of the route
            context.getRouteController().stopRoute("a");
            assertTrue(context.removeRoute("a"));
            context.removeEndpoints(FEED + "&idempotentRepository=#seen");
            assertEquals(ServiceStatus.Started, seen.getStatus());

            b.reset();
            b.expectedMessageCount(1);
            seen.remove("tag:blogger.com,1999:blog-637417304187784899.post-459928383168678386");
            b.assertIsSatisfied();
        }
    }

    @Test
    void defaultRepositoryKeepsTheIdsWhenTheRouteIsRestarted() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(route("a", FEED));
            MockEndpoint a = context.getEndpoint("mock:a", MockEndpoint.class);
            a.expectedMessageCount(ENTRIES);
            context.start();
            a.assertIsSatisfied();

            context.getRouteController().stopRoute("a");
            a.reset();
            a.expectedMessageCount(0);
            a.setAssertPeriod(500);
            context.getRouteController().startRoute("a");
            a.assertIsSatisfied();
        }
    }

    private FileIdempotentRepository repository() {
        FileIdempotentRepository answer = new FileIdempotentRepository();
        answer.setFileStore(dir.resolve("seen.dat").toFile());
        return answer;
    }

    private static CamelContext context(FileIdempotentRepository repository) {
        CamelContext context = new DefaultCamelContext();
        context.getRegistry().bind("seen", repository);
        return context;
    }

    private static RouteBuilder route(String id, String uri) {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from(uri).routeId(id).to("mock:" + id);
            }
        };
    }
}
