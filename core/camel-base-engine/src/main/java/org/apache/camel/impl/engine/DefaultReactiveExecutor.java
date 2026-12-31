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

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

import org.apache.camel.StaticService;
import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.spi.ReactiveExecutor;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.concurrent.ContextValue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Default {@link ReactiveExecutor}.
 */
@ManagedResource(description = "Managed ReactiveExecutor")
public class DefaultReactiveExecutor extends ServiceSupport implements ReactiveExecutor, StaticService {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultReactiveExecutor.class);

    // use for statistics so we have insights at runtime
    private boolean statisticsEnabled;
    private final AtomicInteger createdWorkers = new AtomicInteger();
    private final LongAdder runningWorkers = new LongAdder();
    private final LongAdder pendingTasks = new LongAdder();

    private final ContextValue<Worker> workers = ContextValue.newThreadLocal("CamelReactiveWorker", () -> {
        int number = createdWorkers.incrementAndGet();
        return new Worker(number, DefaultReactiveExecutor.this);
    });

    @Override
    public void schedule(Runnable runnable) {
        workers.get().schedule(runnable, false, false, false);
    }

    @Override
    public void scheduleMain(Runnable runnable) {
        workers.get().schedule(runnable, true, true, false);
    }

    @Override
    public void scheduleSync(Runnable runnable) {
        workers.get().schedule(runnable, false, true, true);
    }

    @Override
    public void scheduleQueue(Runnable runnable) {
        workers.get().scheduleQueue(runnable);
    }

    @Override
    public boolean executeFromQueue() {
        return workers.get().executeFromQueue();
    }

    @Override
    @ManagedAttribute(description = "Whether statistics is enabled")
    public boolean isStatisticsEnabled() {
        return statisticsEnabled;
    }

    @Override
    public void setStatisticsEnabled(boolean statisticsEnabled) {
        this.statisticsEnabled = statisticsEnabled;
    }

    @ManagedAttribute(description = "Number of created workers")
    public int getCreatedWorkers() {
        return createdWorkers.get();
    }

    @ManagedAttribute(description = "Number of running workers")
    public int getRunningWorkers() {
        return runningWorkers.intValue();
    }

    @ManagedAttribute(description = "Number of pending tasks")
    public int getPendingTasks() {
        return pendingTasks.intValue();
    }

    @Override
    protected void doStop() throws Exception {
        if (LOG.isDebugEnabled() && statisticsEnabled) {
            LOG.debug("Stopping DefaultReactiveExecutor [createdWorkers: {}, runningWorkers: {}, pendingTasks: {}]",
                    getCreatedWorkers(), getRunningWorkers(), getPendingTasks());
        }
    }

    @Override
    protected void doShutdown() throws Exception {
        workers.remove();
    }

    private static class Worker {

        private final int number;
        private final DefaultReactiveExecutor executor;
        // The executor obtains each Worker from a ThreadLocal, so these fields are thread-confined.
        private Deque<Runnable> queue = new ArrayDeque<>();
        private Deque<Deque<Runnable>> back;
        // how many queues in back hold work that was pending before the current task started
        private int outerQueues;
        private boolean running;

        public Worker(int number, DefaultReactiveExecutor executor) {
            this.number = number;
            this.executor = executor;
        }

        void schedule(Runnable runnable, boolean first, boolean main, boolean sync) {
            if (LOG.isTraceEnabled()) {
                LOG.trace("Schedule [first={}, main={}, sync={}]: {}", first, main, sync, runnable);
            }
            if (main) {
                executeMainFlow();
            }
            if (first) {
                queue.addFirst(runnable);
            } else {
                queue.addLast(runnable);
            }

            incrementPendingTasks();
            tryExecuteReactiveWork(runnable, sync);
        }

        void scheduleQueue(Runnable runnable) {
            if (LOG.isTraceEnabled()) {
                LOG.trace("ScheduleQueue: {}", runnable);
            }
            queue.add(runnable);
            incrementPendingTasks();
        }

        private void executeMainFlow() {
            if (!queue.isEmpty()) {
                if (back == null) {
                    back = new ArrayDeque<>();
                }
                back.push(queue);
                queue = new ArrayDeque<>();
            }
        }

        private void tryExecuteReactiveWork(Runnable runnable, boolean sync) {
            if (!running || sync) {
                // a sync task can run while this worker is already running (nested), so restore the running state
                // afterwards, as otherwise the outer run would no longer be regarded as running
                final boolean wasRunning = running;
                running = true;
                incrementRunningWorkers();
                try {
                    executeReactiveWork();
                } finally {
                    running = wasRunning;
                    decrementRunningWorkers();
                }
            } else {
                if (LOG.isTraceEnabled()) {
                    LOG.trace("Queuing reactive work: {}", runnable);
                }
            }
        }

        private void executeReactiveWork() {
            for (;;) {
                final Runnable polled = queue.pollFirst();
                if (polled == null) {
                    if (back != null && !back.isEmpty()) {
                        queue = back.pollFirst();
                        continue;
                    } else {
                        break;
                    }
                }
                doRun(polled);
            }
        }

        private int backSize() {
            return back != null ? back.size() : 0;
        }

        private void doRun(Runnable polled) {
            final int previous = outerQueues;
            // the first scheduleMain of the task puts the rest of the queue aside
            outerQueues = queue.isEmpty() ? backSize() : backSize() + 1;
            try {
                decrementPendingTasks();
                if (LOG.isTraceEnabled()) {
                    LOG.trace("Worker #{} running: {}", number, polled);
                }
                polled.run();
            } catch (Exception t) {
                LOG.warn("Error executing reactive work due to {}. This exception is ignored.",
                        t.getMessage(), t);
            } finally {
                outerQueues = previous;
            }
        }

        private void decrementRunningWorkers() {
            if (executor.statisticsEnabled) {
                executor.runningWorkers.decrement();
            }
        }

        private void incrementRunningWorkers() {
            if (executor.statisticsEnabled) {
                executor.runningWorkers.increment();
            }
        }

        private void incrementPendingTasks() {
            if (executor.statisticsEnabled) {
                executor.pendingTasks.increment();
            }
        }

        private void decrementPendingTasks() {
            if (executor.statisticsEnabled) {
                executor.pendingTasks.decrement();
            }
        }

        /**
         * Runs the next task from the current queue. When that queue is empty, it continues with the queues that
         * scheduleMain has put aside since the current task started, but never with work that was pending before that.
         */
        boolean executeFromQueue() {
            // fewer queues means that the pending work was not put aside, but shares the queue with the current task
            outerQueues = Math.min(outerQueues, backSize());
            if (queue.isEmpty() && backSize() > outerQueues) {
                // continue with work of the current task that scheduleMain has put aside, as the caller waits for it
                queue = back.pollFirst();
            }
            final Runnable polled = queue.pollFirst();
            if (polled == null) {
                return false;
            }
            doRun(polled);
            return true;
        }

    }

}
