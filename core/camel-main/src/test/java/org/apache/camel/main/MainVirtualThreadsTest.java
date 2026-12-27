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
package org.apache.camel.main;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.apache.camel.util.concurrent.ThreadType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class MainVirtualThreadsTest {

    @BeforeEach
    @AfterEach
    void resetThreadType() throws Exception {
        Field field = ThreadType.class.getDeclaredField("current");
        field.setAccessible(true);
        field.set(null, null);
        System.clearProperty("camel.threads.virtual.enabled");
    }

    @Test
    void testProgrammaticVirtualThreadsEnabled() {
        Main main = new Main();
        main.configure().withVirtualThreadsEnabled(true);
        main.start();
        try {
            assertEquals(ThreadType.VIRTUAL, ThreadType.current());
        } finally {
            main.stop();
        }
    }

    @Test
    void testInitialPropertyVirtualThreadsEnabled() {
        Main main = new Main();
        main.addInitialProperty("camel.main.virtualThreadsEnabled", "true");
        main.start();
        try {
            assertEquals(ThreadType.VIRTUAL, ThreadType.current());
        } finally {
            main.stop();
        }
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void testFixedThreadPoolLargerThanMaxQueueSizeRunsAllTasks() throws Exception {
        Main main = new Main();
        main.configure().withVirtualThreadsEnabled(true);
        main.addInitialProperty("camel.threadpool.max-queue-size", "2");
        main.start();
        try {
            ExecutorService pool = main.getCamelContext().getExecutorServiceManager().newFixedThreadPool(this, "test", 5);
            CountDownLatch allRunning = new CountDownLatch(5);
            List<Future<Boolean>> tasks = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                tasks.add(pool.submit(() -> {
                    allRunning.countDown();
                    return allRunning.await(5, TimeUnit.SECONDS);
                }));
            }

            for (Future<Boolean> task : tasks) {
                assertTrue(task.get(), "The 5 tasks did not run at the same time");
            }
        } finally {
            main.stop();
        }
    }
}
