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
package org.apache.camel.component.reactive.streams.engine;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;

import org.apache.camel.component.reactive.streams.ReactiveStreamsBackpressureStrategy;
import org.apache.camel.component.reactive.streams.ReactiveStreamsComponent;
import org.apache.camel.component.reactive.streams.ReactiveStreamsConstants;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class DefaultCamelReactiveStreamsServiceTest {

    @Test
    void testDefaultWorkerPoolCoreSize() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        ReactiveStreamsComponent component = new ReactiveStreamsComponent();
        context.addComponent(ReactiveStreamsConstants.SCHEME, component);

        try {
            context.start();

            DefaultCamelReactiveStreamsService service
                    = (DefaultCamelReactiveStreamsService) component.getReactiveStreamsService();

            ThreadPoolExecutor workerPool = (ThreadPoolExecutor) service.getWorkerPool();

            assertEquals(10, workerPool.getCorePoolSize());
        } finally {
            context.stop();
        }
    }

    @Test
    void testWorkerPoolCoreSizeDoesNotExceedMaxSize() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();
        ReactiveStreamsComponent component = new ReactiveStreamsComponent();

        component.setThreadPoolMaxSize(5);
        context.addComponent(ReactiveStreamsConstants.SCHEME, component);

        try {
            context.start();

            DefaultCamelReactiveStreamsService service
                    = (DefaultCamelReactiveStreamsService) component.getReactiveStreamsService();

            ThreadPoolExecutor workerPool = (ThreadPoolExecutor) service.getWorkerPool();

            assertEquals(5, workerPool.getCorePoolSize());
            assertEquals(5, workerPool.getMaximumPoolSize());
        } finally {
            context.stop();
        }
    }

    @Test
    void testDeprecatedConstructorUsesConfiguredBackpressureStrategy() {
        DefaultCamelContext context = new DefaultCamelContext();
        ReactiveStreamsComponent component = new ReactiveStreamsComponent();
        component.setBackpressureStrategy(ReactiveStreamsBackpressureStrategy.LATEST);
        context.addComponent(ReactiveStreamsConstants.SCHEME, component);

        ExecutorService workerPool = Executors.newSingleThreadExecutor();

        try {
            CamelPublisher publisher = new CamelPublisher(workerPool, context, "test-stream");

            assertEquals(ReactiveStreamsBackpressureStrategy.LATEST, publisher.getBackpressureStrategy());
        } finally {
            workerPool.shutdownNow();
        }
    }
}
