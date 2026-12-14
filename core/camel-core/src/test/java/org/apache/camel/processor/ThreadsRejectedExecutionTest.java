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
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.NotifyBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.util.concurrent.ThreadPoolRejectedPolicy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ThreadsRejectedExecutionTest extends ContextTestSupport {

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    public void testThreadsRejectedExecution() throws Exception {
        CountDownLatch release = new CountDownLatch(1);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // use a custom pool which rejects any new tasks while currently
                // in progress
                // this should force the ThreadsProcessor to run the tasks
                // itself
                ExecutorService pool = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new SynchronousQueue<Runnable>());

                from("seda:start").to("log:before")
                        // will use our custom pool
                        .threads().executorService(pool)
                        .process(e -> {
                            if ("Hello World".equals(e.getMessage().getBody(String.class))) {
                                release.await(30, TimeUnit.SECONDS);
                            }
                        })
                        .to("log:after").to("mock:result");
            }
        });
        context.start();

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(3);

        NotifyBuilder callerRan = new NotifyBuilder(context).whenDone(2).create();

        template.sendBody("seda:start", "Hello World");
        template.sendBody("seda:start", "Hi World");
        template.sendBody("seda:start", "Bye World");

        try {
            // messages 2 and 3 are rejected and run by the caller while message 1 holds the only pool thread
            assertTrue(callerRan.matches(30, TimeUnit.SECONDS));
            assertEquals(2, mock.getReceivedCounter());
        } finally {
            release.countDown();
        }

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testThreadsRejectedExecutionCallerNotRuns() throws Exception {
        CountDownLatch release = new CountDownLatch(1);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // use a custom pool which rejects any new tasks while currently
                // in progress
                // this should force the ThreadsProcessor to run the tasks
                // itself
                ExecutorService pool = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new SynchronousQueue<Runnable>());

                from("seda:start").to("log:before")
                        // will use our custom pool
                        .threads().executorService(pool).callerRunsWhenRejected(false)
                        .process(e -> release.await(30, TimeUnit.SECONDS))
                        .to("log:after")
                        .to("mock:result");
            }
        });
        context.start();

        NotifyBuilder rejected = new NotifyBuilder(context).whenFailed(2).create();
        NotifyBuilder done = new NotifyBuilder(context).whenDone(3).create();

        template.sendBody("seda:start", "Hello World");
        template.sendBody("seda:start", "Hi World");
        template.sendBody("seda:start", "Bye World");

        try {
            // messages 2 and 3 are rejected while message 1 holds the only pool thread
            assertTrue(rejected.matches(30, TimeUnit.SECONDS));
        } finally {
            release.countDown();
        }

        assertTrue(done.matches(30, TimeUnit.SECONDS));
        assertEquals(1, getMockEndpoint("mock:result").getReceivedCounter());
    }

    @Test
    public void testThreadsRejectedAbort() throws Exception {
        CountDownLatch release = new CountDownLatch(1);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("seda:start").to("log:before").threads(1, 1).maxPoolSize(1).maxQueueSize(2)
                        .rejectedPolicy(ThreadPoolRejectedPolicy.Abort)
                        .process(e -> release.await(30, TimeUnit.SECONDS))
                        .to("log:after")
                        .to("mock:result");
            }
        });
        context.start();

        NotifyBuilder rejected = new NotifyBuilder(context).whenFailed(7).create();
        NotifyBuilder done = new NotifyBuilder(context).whenDone(10).create();

        for (int i = 0; i < 10; i++) {
            template.sendBody("seda:start", "Message " + i);
        }

        try {
            // messages 4 to 10 are rejected while message 1 holds the thread and messages 2 and 3 fill the queue
            assertTrue(rejected.matches(30, TimeUnit.SECONDS));
        } finally {
            release.countDown();
        }

        assertTrue(done.matches(30, TimeUnit.SECONDS));
        assertEquals(3, getMockEndpoint("mock:result").getReceivedCounter());
    }

    @Test
    public void testThreadsRejectedCallerRuns() throws Exception {
        CountDownLatch release = new CountDownLatch(1);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("seda:start").to("log:before").threads(1, 1).maxPoolSize(1).maxQueueSize(2)
                        .rejectedPolicy(ThreadPoolRejectedPolicy.CallerRuns)
                        .process(e -> {
                            if ("Message 0".equals(e.getMessage().getBody(String.class))) {
                                release.await(30, TimeUnit.SECONDS);
                            }
                        })
                        .to("log:after")
                        .to("mock:result");
            }
        });
        context.start();

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(10);

        NotifyBuilder callerRan = new NotifyBuilder(context).whenDone(7).create();

        for (int i = 0; i < 10; i++) {
            template.sendBody("seda:start", "Message " + i);
        }

        try {
            // messages 4 to 10 are rejected and run by the caller while message 1 holds the thread and messages 2 and 3 fill the queue
            assertTrue(callerRan.matches(30, TimeUnit.SECONDS));
            assertEquals(7, mock.getReceivedCounter());
        } finally {
            release.countDown();
        }

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testThreadsRejectedAbortErrorHandled() throws Exception {
        CountDownLatch release = new CountDownLatch(1);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                onException(Exception.class).redeliveryDelay(50).maximumRedeliveries(3).handled(true).to("mock:error");

                from("seda:start").to("log:before").threads(1, 1).maxPoolSize(1).maxQueueSize(2)
                        .rejectedPolicy(ThreadPoolRejectedPolicy.Abort)
                        .process(e -> release.await(30, TimeUnit.SECONDS))
                        .to("log:after")
                        .to("mock:result");
            }
        });
        context.start();

        MockEndpoint mockError = getMockEndpoint("mock:error");
        mockError.expectedMessageCount(7);

        MockEndpoint mockResult = getMockEndpoint("mock:result");
        mockResult.expectedMessageCount(3);

        for (int i = 0; i < 10; i++) {
            template.sendBody("seda:start", "Message " + i);
        }

        try {
            // 7 rejected messages exhaust redeliveries while the pool thread is held and are handled at mock:error
            mockError.assertIsSatisfied();
        } finally {
            // release the pool thread so the 3 accepted messages (1 running + 2 queued) can proceed
            release.countDown();
        }

        mockResult.assertIsSatisfied();
    }

}
