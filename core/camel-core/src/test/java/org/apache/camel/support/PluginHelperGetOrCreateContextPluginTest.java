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
package org.apache.camel.support;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PluginHelperGetOrCreateContextPluginTest {

    static final class MyPlugin {
    }

    @Test
    void createsOncePerContext() throws Exception {
        try (CamelContext context = new DefaultCamelContext(); CamelContext other = new DefaultCamelContext()) {
            AtomicInteger created = new AtomicInteger();

            MyPlugin first = PluginHelper.getOrCreateContextPlugin(context, MyPlugin.class, () -> {
                created.incrementAndGet();
                return new MyPlugin();
            });

            assertThat(PluginHelper.getOrCreateContextPlugin(context, MyPlugin.class, MyPlugin::new)).isSameAs(first);
            assertThat(context.getCamelContextExtension().getContextPlugin(MyPlugin.class)).isSameAs(first);
            assertThat(PluginHelper.getOrCreateContextPlugin(other, MyPlugin.class, MyPlugin::new)).isNotSameAs(first);
            assertThat(created).hasValue(1);
        }
    }

    @Test
    void concurrentCallersGetTheSameInstance() throws Exception {
        int callers = 4;
        try (CamelContext context = new DefaultCamelContext()) {
            AtomicInteger created = new AtomicInteger();
            CountDownLatch start = new CountDownLatch(1);
            CountDownLatch inFactory = new CountDownLatch(callers);
            // a slow factory: it waits until every caller is in the factory, or 1 second when the lock lets only one in
            Supplier<MyPlugin> slowFactory = () -> {
                created.incrementAndGet();
                inFactory.countDown();
                try {
                    inFactory.await(1, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return new MyPlugin();
            };

            ExecutorService executor = Executors.newFixedThreadPool(callers);
            try {
                List<Future<MyPlugin>> futures = new ArrayList<>();
                for (int i = 0; i < callers; i++) {
                    futures.add(executor.submit(() -> {
                        start.await();
                        return PluginHelper.getOrCreateContextPlugin(context, MyPlugin.class, slowFactory);
                    }));
                }
                start.countDown();

                for (Future<MyPlugin> future : futures) {
                    assertThat(future.get(30, TimeUnit.SECONDS))
                            .isSameAs(context.getCamelContextExtension().getContextPlugin(MyPlugin.class));
                }
            } finally {
                executor.shutdownNow();
            }
            assertThat(created).hasValue(1);
        }
    }
}
