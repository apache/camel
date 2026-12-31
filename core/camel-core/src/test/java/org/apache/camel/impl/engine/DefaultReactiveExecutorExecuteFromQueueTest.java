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
package org.apache.camel.impl.engine;

import java.util.ArrayList;
import java.util.List;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.spi.ReactiveExecutor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A task that waits for its own work with executeFromQueue gets all of that work, also when a part of it was put aside
 * by scheduleMain, but not the work that was already pending before the task started.
 */
public class DefaultReactiveExecutorExecuteFromQueueTest extends ContextTestSupport {

    @Test
    public void testWorkPutAsideWhileWaiting() {
        ReactiveExecutor executor = context.getCamelContextExtension().getReactiveExecutor();
        List<String> order = new ArrayList<>();

        executor.scheduleMain(() -> {
            // pending work of the outer flow
            executor.schedule(() -> order.add("outer"));
            executor.schedule(() -> {
                order.add("wait-start");
                executor.scheduleMain(() -> {
                    order.add("first");
                    // puts the second task aside
                    executor.scheduleMain(() -> order.add("nested"));
                });
                executor.schedule(() -> order.add("second"));
                drain(executor);
                order.add("wait-end");
            });
            executor.schedule(() -> order.add("outer-last"));
        });

        assertEquals(List.of("outer", "wait-start", "first", "nested", "second", "wait-end", "outer-last"), order);
    }

    @Test
    public void testWorkPutAsideWhenPendingWorkIsInTheSameQueue() {
        ReactiveExecutor executor = context.getCamelContextExtension().getReactiveExecutor();
        List<String> order = new ArrayList<>();

        executor.scheduleMain(() -> {
            executor.schedule(() -> {
                order.add("wait-start");
                // schedule does not put the pending work aside, so it runs first
                executor.schedule(() -> {
                    order.add("first");
                    executor.scheduleMain(() -> order.add("nested"));
                });
                executor.schedule(() -> order.add("second"));
                drain(executor);
                order.add("wait-end");
            });
            executor.schedule(() -> order.add("outer"));
        });

        assertEquals(List.of("wait-start", "outer", "first", "nested", "second", "wait-end"), order);
    }

    private static void drain(ReactiveExecutor executor) {
        while (executor.executeFromQueue()) {
            // run the next task
        }
    }

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }
}
