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
package org.apache.camel.component.a2a.state;

import java.util.ArrayDeque;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Internal write scope for one task. Queue events with their writes, then deliver them after the scope releases its
 * lock. A2A 1.0 section 3.5.2 requires every active stream for the task to receive the same sequence of events.
 */
public final class TaskUpdate implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(TaskUpdate.class);
    private static final ConcurrentHashMap<Key, TaskUpdate> ACTIVE = new ConcurrentHashMap<>();

    private record Key(A2ATaskStore store, String id) {
        @Override
        public boolean equals(Object other) {
            return other instanceof Key key && store == key.store && id.equals(key.id);
        }

        @Override
        public int hashCode() {
            return 31 * System.identityHashCode(store) + id.hashCode();
        }
    }

    private final Key key;
    private final ReentrantLock lock;
    private final ArrayDeque<Runnable> pending = new ArrayDeque<>();
    private int writers;
    private boolean delivering;
    private boolean routing;
    private Runnable storeCleanup;

    private TaskUpdate(Key key, ReentrantLock lock) {
        this.key = key;
        this.lock = lock;
    }

    public static TaskUpdate begin(A2ATaskStore store, String id) {
        while (store instanceof GuardedTaskStore guarded) {
            store = guarded.delegate();
        }
        ReentrantLock lock = GuardedTaskStore.lockFor(store);
        Key key = new Key(Objects.requireNonNull(store, "store"), Objects.requireNonNull(id, "taskId"));
        lock.lock();
        TaskUpdate update = ACTIVE.computeIfAbsent(key, k -> new TaskUpdate(k, lock));
        update.writers++;
        return update;
    }

    /** A route may emit INPUT_REQUIRED before it has returned its reply. */
    public boolean isRouting() {
        return routing;
    }

    public void setRouting(boolean routing) {
        this.routing = routing;
    }

    private void removeIfIdle() {
        if (!routing) {
            ACTIVE.remove(key);
        }
    }

    /** Enqueue the action while this write scope holds the store lock. */
    public void afterDelivery(Runnable action) {
        pending.add(action);
    }

    /** One store-wide sweep covers all cleanup requests made during this write. */
    public void requestStoreCleanup(Runnable cleanup) {
        storeCleanup = cleanup;
    }

    @Override
    public void close() {
        Runnable cleanup;
        boolean startDelivery = false;
        try {
            if (--writers != 0) {
                return;
            }
            cleanup = storeCleanup;
            storeCleanup = null;
            if (!delivering) {
                if (pending.isEmpty()) {
                    removeIfIdle();
                } else {
                    delivering = true;
                    startDelivery = true;
                }
            }
        } finally {
            lock.unlock();
        }
        try {
            if (cleanup != null) {
                cleanup.run();
            }
        } finally {
            if (startDelivery) {
                drain();
            }
        }
    }

    private void drain() {
        Error failure = null;
        while (true) {
            Runnable next;
            lock.lock();
            try {
                next = pending.poll();
                if (next == null) {
                    delivering = false;
                    removeIfIdle();
                    break;
                }
            } finally {
                lock.unlock();
            }
            try {
                next.run();
            } catch (RuntimeException e) {
                LOG.warn("Failed to deliver task event for {}", key.id(), e);
            } catch (Error e) {
                // Propagate the first error after releasing the queue and delivering any pending terminal event.
                if (failure == null) {
                    failure = e;
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }
}
