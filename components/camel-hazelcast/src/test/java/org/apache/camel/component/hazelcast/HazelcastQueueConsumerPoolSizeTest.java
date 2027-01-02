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
package org.apache.camel.component.hazelcast;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.hazelcast.config.Config;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import org.apache.camel.CamelContext;
import org.apache.camel.PropertyBindingException;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The poolSize and pollingTimeout options of the queue consumer in poll mode.
 */
class HazelcastQueueConsumerPoolSizeTest extends CamelTestSupport {

    private static HazelcastInstance member;

    private final CountDownLatch threeRouting = new CountDownLatch(3);
    private final CountDownLatch release = new CountDownLatch(1);
    private final AtomicInteger routing = new AtomicInteger();
    private final AtomicInteger mostRouting = new AtomicInteger();

    @BeforeAll
    static void startMember() {
        Config config = new Config();
        config.setClusterName("queue-pool-size-" + UUID.randomUUID());
        config.getMetricsConfig().setEnabled(false);
        config.getNetworkConfig().getJoin().getMulticastConfig().setEnabled(false);
        config.getNetworkConfig().getJoin().getAutoDetectionConfig().setEnabled(false);
        config.getNetworkConfig().getJoin().getTcpIpConfig().setEnabled(false);
        member = Hazelcast.newHazelcastInstance(config);
    }

    @AfterAll
    static void stopMember() {
        if (member != null) {
            member.shutdown();
        }
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        HazelcastCamelTestHelper.registerHazelcastComponents(context, member);
        return context;
    }

    @Test
    void poolSizeIsTheNumberOfItemsRoutedConcurrently() throws Exception {
        context.getRouteController().startRoute("pool");
        MockEndpoint mock = getMockEndpoint("mock:pool");
        mock.expectedBodiesReceivedInAnyOrder("a", "b", "c", "d", "e");
        member.getQueue("pool").addAll(List.of("a", "b", "c", "d", "e"));

        // each of the three items waits in the route until all three are there
        boolean concurrent = threeRouting.await(10, TimeUnit.SECONDS);
        release.countDown();
        assertTrue(concurrent, "Only " + mostRouting.get() + " of the items were routed concurrently");

        mock.assertIsSatisfied();
        assertEquals(3, mostRouting.get());
    }

    @Test
    void stopWaitsForAllItemsInTheRoute() throws Exception {
        context.getRouteController().startRoute("pool");
        MockEndpoint mock = getMockEndpoint("mock:pool");
        mock.expectedBodiesReceivedInAnyOrder("a", "b", "c");
        member.getQueue("pool").addAll(List.of("a", "b", "c"));
        assertTrue(threeRouting.await(10, TimeUnit.SECONDS), "The items were not routed concurrently");

        context.getExecutorServiceManager().newSingleThreadScheduledExecutor(this, "release")
                .schedule(release::countDown, 500, TimeUnit.MILLISECONDS);
        context.getRouteController().stopRoute("pool");

        mock.assertIsSatisfied();
        assertEquals(0, member.getQueue("pool").size());
    }

    @Test
    void defaultPoolSizeRoutesTheItemsInOrder() throws Exception {
        List<String> items = List.of("a", "b", "c", "d", "e", "f", "g", "h");
        MockEndpoint mock = getMockEndpoint("mock:single");
        mock.expectedBodiesReceived(items);
        member.getQueue("single").addAll(items);
        context.getRouteController().startRoute("single");

        mock.assertIsSatisfied();
        assertEquals(1, mostRouting.get());
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, -1 })
    void pollingTimeoutMustBePositive(int pollingTimeout) {
        ResolveEndpointFailedException e = assertThrows(ResolveEndpointFailedException.class,
                () -> context.getEndpoint("hazelcast-queue:foo?queueConsumerMode=Poll&pollingTimeout=" + pollingTimeout));
        assertInstanceOf(PropertyBindingException.class, e.getCause());
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, -1 })
    void poolSizeMustBePositive(int poolSize) {
        ResolveEndpointFailedException e = assertThrows(ResolveEndpointFailedException.class,
                () -> context.getEndpoint("hazelcast-queue:foo?queueConsumerMode=Poll&poolSize=" + poolSize));
        assertInstanceOf(PropertyBindingException.class, e.getCause());
    }

    private void enter() {
        mostRouting.accumulateAndGet(routing.incrementAndGet(), Math::max);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("hazelcast-queue:pool?queueConsumerMode=Poll&poolSize=3").routeId("pool").autoStartup(false)
                        .process(exchange -> {
                            enter();
                            threeRouting.countDown();
                            release.await(20, TimeUnit.SECONDS);
                            routing.decrementAndGet();
                        })
                        .to("mock:pool");

                from("hazelcast-queue:single?queueConsumerMode=Poll").routeId("single").autoStartup(false)
                        .process(exchange -> enter())
                        .process(exchange -> routing.decrementAndGet())
                        .to("mock:single");
            }
        };
    }
}
