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
package org.apache.camel.component.langchain4j.agent;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.ai.guardrail.AiGuardrailConstants;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Two producers of one endpoint split the tags at the same time, and share the known types of the endpoint.
 */
class RouteGuardrailsSupportConcurrencyTest {

    @Test
    void typeSeenByAnotherProducerIsKeptWhenItsRouteIsRemovedDuringTheSplit() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("ai-guardrail:checkIn?type=input&tags=support").routeId("checkIn")
                            .setHeader(AiGuardrailConstants.OUTCOME, constant("success"));
                    from("ai-guardrail:checkOut?type=output&tags=support").routeId("checkOut")
                            .setHeader(AiGuardrailConstants.OUTCOME, constant("success"));
                }
            });
            context.start();

            HookedTypes knownTypes = new HookedTypes();
            List<String> tags = List.of("support");
            // first producer: counts both routes, then pauses before it records the types
            CompletableFuture<RouteGuardrailsSupport.Attachment> first = CompletableFuture.supplyAsync(
                    () -> RouteGuardrailsSupport.resolve(context, tags, "concurrent", knownTypes));
            assertThat(knownTypes.firstCounted.await(20, TimeUnit.SECONDS)).isTrue();

            context.getRouteController().stopRoute("checkIn");
            context.removeRoute("checkIn");

            // second producer: sees no input route any more, so it must find the input type the first one saw
            CompletableFuture<RouteGuardrailsSupport.Attachment> second = CompletableFuture.supplyAsync(
                    () -> RouteGuardrailsSupport.resolve(context, tags, "concurrent", knownTypes));

            assertThat(first.get(20, TimeUnit.SECONDS).input()).isNotNull();
            RouteGuardrailsSupport.Attachment attachment = second.get(20, TimeUnit.SECONDS);
            assertThat(attachment.input()).as("the removed input route stays checked (fail closed)").isNotNull();
            assertThat(attachment.output()).isNotNull();
            assertThat(knownTypes.get("support")).containsExactlyInAnyOrder("input", "output");
        }
    }

    /**
     * Lets the second split read the known types while the first one has counted the routes but not recorded them. A
     * split that holds the others off never lets the second one read: the first waits in vain, which only costs time.
     */
    private static final class HookedTypes extends ConcurrentHashMap<String, Set<String>> {

        final CountDownLatch firstCounted = new CountDownLatch(1);
        final CountDownLatch secondRead = new CountDownLatch(1);
        final AtomicInteger reads = new AtomicInteger();

        @Override
        public Set<String> getOrDefault(Object key, Set<String> defaultValue) {
            if (reads.incrementAndGet() == 1) {
                firstCounted.countDown();
                try {
                    secondRead.await(2, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return super.getOrDefault(key, defaultValue);
            }
            Set<String> answer = super.getOrDefault(key, defaultValue);
            secondRead.countDown();
            return answer;
        }
    }
}
