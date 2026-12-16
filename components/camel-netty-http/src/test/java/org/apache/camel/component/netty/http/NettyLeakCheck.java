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
package org.apache.camel.component.netty.http;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

import io.netty.buffer.ByteBufAllocator;
import io.netty.buffer.ByteBufUtil;
import io.netty.util.ResourceLeakDetector;

/**
 * Fails a test class that leaked a Netty buffer. Call {@link #start()} before the class and {@link #verify()} after it.
 * <p>
 * Netty only detects the leak of a buffer it tracks, and reports it from a later tracked allocation once the GC
 * collected the buffer. Below PARANOID it tracks 1 allocation in 128, so both the leak and the report are left to
 * chance: the check only runs at PARANOID, which the leak tests set (and camel-netty with -Pleaks).
 * <p>
 * The leaks are counted with the leak listener of Netty, not from its log: Netty logs a leak only once per JVM, so a
 * class that is run again in the same fork (surefire.rerunFailingTestsCount) would pass with the same leak.
 * <p>
 * The state is static: the check assumes that the test classes of a fork do not run concurrently, which is the default
 * (camel.surefire.parallel=false).
 */
final class NettyLeakCheck {

    private static final Queue<String> LEAKS = new ConcurrentLinkedQueue<>();
    private static boolean listening;
    private static ResourceLeakDetector.Level startLevel;

    private NettyLeakCheck() {
    }

    /**
     * Starts the check of a test class: forgets the leaks of before, and keeps the level to restore after the class.
     */
    static synchronized void start() {
        if (!listening) {
            // called for every leak, from the thread that allocates a buffer
            ByteBufUtil.setLeakListener((resourceType, records) -> LEAKS.add(resourceType + " " + records));
            listening = true;
        }
        LEAKS.clear();
        startLevel = ResourceLeakDetector.getLevel();
    }

    /**
     * Fails if a buffer leaked since {@link #start()}, when the level is PARANOID, and restores the level of the start
     * so that a leak test does not leave PARANOID to the next test classes of the fork.
     */
    static void verify() throws InterruptedException {
        try {
            if (ResourceLeakDetector.getLevel() == ResourceLeakDetector.Level.PARANOID) {
                collectGarbage();
                // a tracked allocation reports the leaked buffers that the GC collected
                ByteBufAllocator.DEFAULT.buffer(1).release();
                if (!LEAKS.isEmpty()) {
                    String message = "Leaks detected while running tests: " + LEAKS;
                    LEAKS.clear();
                    throw new AssertionError(message);
                }
            }
        } finally {
            if (startLevel != null) {
                ResourceLeakDetector.setLevel(startLevel);
            }
        }
    }

    /**
     * Runs two full GCs, and waits for a weak reference cleared by each. The JVM queues the references that a GC
     * cleared in its Reference Handler thread, one batch after the other: once the reference of the second GC is
     * queued, all the references that the first GC cleared, such as those of the leaked buffers, are queued.
     */
    private static void collectGarbage() throws InterruptedException {
        for (int i = 0; i < 2; i++) {
            ReferenceQueue<Object> queue = new ReferenceQueue<>();
            WeakReference<Object> sentinel = new WeakReference<>(new Object(), queue);
            System.gc();
            if (queue.remove(10000) == null) {
                throw new AssertionError("System.gc() did not clear a weak reference within 10 s, the leak check cannot run");
            }
            Reference.reachabilityFence(sentinel);
        }
    }
}
