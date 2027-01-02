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
package org.apache.camel.component.discord.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * A scheduler with virtual time. Tasks can be given from any thread, but they only run inside {@link #advance(long)},
 * on the thread that calls it. Use {@code advance(0)} to run what is due now.
 */
public final class FakeScheduler implements GatewayScheduler {

    private final List<Task> tasks = new ArrayList<>();
    private long now;
    private long sequence;

    @Override
    public void execute(Runnable task) {
        add(task, 0, false);
    }

    @Override
    public Runnable schedule(Runnable task, long delayMillis) {
        Task timer = add(task, delayMillis, true);
        return () -> remove(timer);
    }

    /**
     * Moves the time forward and runs the tasks that become due, in time order, tasks that they add included.
     */
    public void advance(long millis) {
        long end = now() + millis;
        for (Task task = next(end); task != null; task = next(end)) {
            task.action().run();
        }
        moveTo(end);
    }

    /**
     * The number of timers that have neither run nor been cancelled.
     */
    public synchronized int activeTimers() {
        return (int) tasks.stream().filter(Task::timer).count();
    }

    /**
     * The time until the next timer is due in milliseconds, or -1 when there is no timer.
     */
    public synchronized long untilNextTimer() {
        return tasks.stream().filter(Task::timer).mapToLong(task -> task.dueAt() - now).min().orElse(-1);
    }

    /**
     * The virtual time in milliseconds, which starts at 0.
     */
    public synchronized long now() {
        return now;
    }

    private synchronized Task add(Runnable action, long delayMillis, boolean timer) {
        Task task = new Task(action, now + delayMillis, sequence++, timer);
        tasks.add(task);
        return task;
    }

    private synchronized void remove(Task task) {
        tasks.remove(task);
    }

    private synchronized Task next(long end) {
        Task task = tasks.stream()
                .filter(candidate -> candidate.dueAt() <= end)
                .min(Comparator.comparingLong(Task::dueAt).thenComparingLong(Task::sequence))
                .orElse(null);
        if (task != null) {
            tasks.remove(task);
            now = task.dueAt();
        }
        return task;
    }

    private synchronized void moveTo(long time) {
        now = time;
    }

    private record Task(Runnable action, long dueAt, long sequence, boolean timer) {
    }
}
