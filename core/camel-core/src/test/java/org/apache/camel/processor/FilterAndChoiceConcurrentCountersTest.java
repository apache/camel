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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

public class FilterAndChoiceConcurrentCountersTest extends ContextTestSupport {

    @Test
    public void testConcurrentFilterAndChoiceCountersDoNotLoseUpdates() throws Exception {
        final int threads = 8;
        final int rounds = 100;
        final int messagesPerRound = 200;
        final long expectedTotal = (long) threads * rounds * messagesPerRound;

        CyclicBarrier barrier = new CyclicBarrier(threads);
        List<Future<?>> futures = new ArrayList<>(threads);
        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            for (int t = 0; t < threads; t++) {
                futures.add(executor.submit(() -> {
                    for (int r = 0; r < rounds; r++) {
                        barrier.await(30, TimeUnit.SECONDS);
                        for (int i = 0; i < messagesPerRound; i++) {
                            template.sendBody("direct:filter", i);
                            template.sendBody("direct:choiceOtherwise", i);
                            template.sendBody("direct:choiceWhen", i);
                        }
                    }
                    return null;
                }));
            }
            for (Future<?> future : futures) {
                future.get(60, TimeUnit.SECONDS);
            }
        }

        FilterProcessor filterProcessor = context.getProcessor("filterStep", FilterProcessor.class);
        ChoiceProcessor choiceOtherwiseProcessor = context.getProcessor("choiceOtherwiseStep", ChoiceProcessor.class);
        ChoiceProcessor choiceWhenProcessor = context.getProcessor("choiceWhenStep", ChoiceProcessor.class);

        assertThat(filterProcessor.getFilteredCount()).isEqualTo(expectedTotal);
        assertThat(choiceOtherwiseProcessor.getNotFilteredCount()).isEqualTo(expectedTotal);
        assertThat(choiceOtherwiseProcessor.getFilters().get(0).getFilteredCount()).isZero();
        assertThat(choiceWhenProcessor.getFilters().get(0).getFilteredCount()).isEqualTo(expectedTotal);
        assertThat(choiceWhenProcessor.getNotFilteredCount()).isZero();

        filterProcessor.reset();
        choiceOtherwiseProcessor.reset();
        choiceWhenProcessor.reset();

        assertThat(filterProcessor.getFilteredCount()).isZero();
        assertThat(choiceOtherwiseProcessor.getNotFilteredCount()).isZero();
        assertThat(choiceWhenProcessor.getFilters().get(0).getFilteredCount()).isZero();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:filter")
                        .filter(constant(true)).id("filterStep")
                        .setBody(constant("in"))
                        .end();

                from("direct:choiceOtherwise")
                        .choice().id("choiceOtherwiseStep")
                        .when(constant(false)).setBody(constant("no"))
                        .otherwise().setBody(constant("o"))
                        .end();

                from("direct:choiceWhen")
                        .choice().id("choiceWhenStep")
                        .when(constant(true)).setBody(constant("yes"))
                        .otherwise().setBody(constant("no"))
                        .end();
            }
        };
    }
}
