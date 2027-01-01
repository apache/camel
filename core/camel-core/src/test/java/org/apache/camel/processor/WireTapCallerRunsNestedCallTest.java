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
package org.apache.camel.processor;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.builder.ThreadPoolBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.util.concurrent.ThreadPoolRejectedPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * When the thread pool of the Wire Tap is full, the tapped exchange runs on the thread of the caller. The caller must
 * get its reply, also when it calls the route from a processor of another route.
 */
public class WireTapCallerRunsNestedCallTest extends ContextTestSupport {

    private final CountDownLatch latch = new CountDownLatch(1);
    private ExecutorService pool;

    @Override
    @AfterEach
    public void tearDown() throws Exception {
        latch.countDown();
        super.tearDown();
        if (pool != null) {
            pool.shutdownNow();
        }
    }

    @Test
    public void testCallFromProcessorOfAnotherRoute() throws Exception {
        MockEndpoint tap = getMockEndpoint("mock:tap");
        tap.expectedBodiesReceivedInAnyOrder("0", "1", "2", "3", "4");
        getMockEndpoint("mock:result").expectedBodiesReceived("0", "1", "2", "3", "4");

        Future<String> reply = template.asyncRequestBody("direct:outer", "start", String.class);
        assertEquals("done", reply.get(10, TimeUnit.SECONDS));

        // let the first tapped exchange continue, which kept the thread pool full
        latch.countDown();
        assertMockEndpointsSatisfied();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() throws Exception {
                pool = new ThreadPoolBuilder(context)
                        .poolSize(1).maxPoolSize(1).maxQueueSize(1)
                        .rejectedPolicy(ThreadPoolRejectedPolicy.CallerRuns)
                        .build();

                from("direct:outer")
                        .process(e -> {
                            for (int i = 0; i < 5; i++) {
                                template.sendBody("direct:in", String.valueOf(i));
                            }
                        })
                        .setBody(constant("done"));

                from("direct:in")
                        .wireTap("direct:tap").executorService(pool)
                        .to("mock:result");

                from("direct:tap")
                        .process(e -> {
                            if ("0".equals(e.getMessage().getBody())) {
                                latch.await(20, TimeUnit.SECONDS);
                            }
                        })
                        .to("mock:tap");
            }
        };
    }
}
