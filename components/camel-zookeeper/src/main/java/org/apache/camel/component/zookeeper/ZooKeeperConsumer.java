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
package org.apache.camel.component.zookeeper;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.component.zookeeper.operations.AnyOfOperations;
import org.apache.camel.component.zookeeper.operations.ChildrenChangedOperation;
import org.apache.camel.component.zookeeper.operations.DataChangedOperation;
import org.apache.camel.component.zookeeper.operations.ExistenceChangedOperation;
import org.apache.camel.component.zookeeper.operations.ExistsOperation;
import org.apache.camel.component.zookeeper.operations.GetChildrenOperation;
import org.apache.camel.component.zookeeper.operations.GetDataOperation;
import org.apache.camel.component.zookeeper.operations.OperationResult;
import org.apache.camel.component.zookeeper.operations.ZooKeeperOperation;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.support.task.Tasks;
import org.apache.camel.support.task.budget.Budgets;
import org.apache.zookeeper.WatchedEvent;
import org.apache.zookeeper.ZooKeeper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * <code>ZooKeeperConsumer</code> uses various {@link ZooKeeperOperation} to interact and consume data from a ZooKeeper
 * cluster.
 */
@SuppressWarnings("rawtypes")
public class ZooKeeperConsumer extends DefaultConsumer {

    private static final Logger LOG = LoggerFactory.getLogger(ZooKeeperConsumer.class);

    private final ZooKeeperConnectionManager zkm;
    private volatile ZooKeeper connection;
    private ZooKeeperConfiguration configuration;
    private LinkedBlockingQueue<ZooKeeperOperation> operations = new LinkedBlockingQueue<>();
    private ExecutorService executor;
    private ScheduledExecutorService taskExecutor;
    private volatile boolean shuttingDown;
    private volatile OperationsExecutor opsService;

    public ZooKeeperConsumer(ZooKeeperEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
        this.zkm = endpoint.getConnectionManager();
        this.configuration = endpoint.getConfiguration();
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        // the consumer can be stopped and started again (by a route policy or JMX)
        shuttingDown = false;
        connection = zkm.getConnection();
        if (LOG.isDebugEnabled()) {
            LOG.debug(String.format("Connected to Zookeeper cluster %s", configuration.getConnectString()));
        }

        initializeConsumer();
        executor = getEndpoint().getCamelContext().getExecutorServiceManager().newFixedThreadPool(this,
                "Camel-Zookeeper OperationsExecutor", 1);
        taskExecutor = getEndpoint().getCamelContext().getExecutorServiceManager()
                .newSingleThreadScheduledExecutor(this, "ZooKeeperReconnectTask");

        opsService = new OperationsExecutor();
        executor.submit(opsService);
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        shuttingDown = true;
        if (LOG.isTraceEnabled()) {
            LOG.trace(String.format("Shutting down zookeeper consumer of '%s'", configuration.getPath()));
        }
        if (taskExecutor != null) {
            getEndpoint().getCamelContext().getExecutorServiceManager().shutdown(taskExecutor);
            taskExecutor = null;
        }
        OperationsExecutor ops = opsService;
        if (ops != null) {
            // the thread of this start must end: it may wait for an operation or a watch that never comes, and it
            // must not take the operations of a later start
            ops.stop();
            opsService = null;
        }
        getEndpoint().getCamelContext().getExecutorServiceManager().shutdown(executor);
        zkm.shutdown();
    }

    private void initializeConsumer() {
        String node = configuration.getPath();
        if (configuration.isListChildren()) {
            initializeChildListingConsumer(node);
        } else {
            initializeDataConsumer(node);
        }
    }

    private void initializeDataConsumer(String node) {
        if (!shuttingDown) {
            if (LOG.isDebugEnabled()) {
                LOG.debug(String.format("Initializing consumption of data on node '%s'", node));
            }
            addBasicDataConsumeSequence(node);
        }
    }

    private void initializeChildListingConsumer(String node) {
        if (!shuttingDown) {
            if (LOG.isDebugEnabled()) {
                LOG.debug(String.format("Initializing child listing of node '%s'", node));
            }
            addBasicChildListingSequence(node);
        }
    }

    private Exchange createExchange(String path, OperationResult result, WatchedEvent watchedEvent) {
        Exchange exchange = createExchange(true);
        ZooKeeperMessage in = new ZooKeeperMessage(getEndpoint().getCamelContext(), path, result.getStatistics(), watchedEvent);
        exchange.setIn(in);
        if (result.isOk()) {
            in.setBody(result.getResult());
        } else {
            exchange.setException(result.getException());
        }
        return exchange;
    }

    private class OperationsExecutor implements Runnable {

        private ZooKeeperOperation current;

        private WatchedEvent watchedEvent;

        private volatile boolean stopped;

        private volatile Thread thread;

        // guards processing, and the check of stopped before an exchange is routed
        private final Lock lock = new ReentrantLock();

        // guarded by lock: an exchange is being routed on this thread
        private boolean processing;

        /**
         * Ends this thread: the consumer stopped. The thread is interrupted while it waits for an operation or a watch,
         * but not while it routes an exchange (a graceful shutdown stops the consumer first, then waits for the
         * exchange to complete), and not when the consumer is stopped from this thread (such as by a route policy when
         * an exchange is done). After the exchange, the loop sees the stop and ends.
         */
        void stop() {
            lock.lock();
            try {
                stopped = true;
                Thread t = thread;
                if (!processing && t != null && t != Thread.currentThread()) {
                    t.interrupt();
                }
            } finally {
                lock.unlock();
            }
        }

        private boolean isRunning() {
            return !stopped && isRunAllowed();
        }

        /**
         * @return false if the consumer was stopped, and no exchange must be routed
         */
        private boolean beginProcessing() {
            lock.lock();
            try {
                if (stopped) {
                    return false;
                }
                processing = true;
                return true;
            } finally {
                lock.unlock();
            }
        }

        private void endProcessing() {
            lock.lock();
            try {
                processing = false;
            } finally {
                lock.unlock();
            }
        }

        @Override
        public void run() {
            thread = Thread.currentThread();
            if (stopped) {
                return;
            }
            while (isRunning()) {
                try {
                    current = operations.take();
                    if (LOG.isTraceEnabled()) {
                        LOG.trace(String.format("Processing '%s' operation", current.getClass().getSimpleName()));
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    continue;
                }
                String node = current.getNode();
                boolean restarted = false;
                try {
                    OperationResult result = current.get();
                    if (ZooKeeperUtils.hasWatchedEvent(current)) {
                        watchedEvent = ZooKeeperUtils.getWatchedEvent(current);
                    }
                    if (result != null && current.shouldProduceExchange()) {
                        if (!beginProcessing()) {
                            // stopped while the operation completed: the exchange is not created
                            break;
                        }
                        try {
                            getProcessor().process(createExchange(node, result, watchedEvent));
                        } finally {
                            endProcessing();
                        }
                        watchedEvent = null;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    if (!isRunning()) {
                        // interrupted by the stop of the consumer
                        break;
                    }
                    handleException(e);
                    restarted = backoffAndThenRestart();
                } catch (Exception e) {
                    handleException(e);
                    restarted = backoffAndThenRestart();
                } finally {
                    // after a restart the queue already holds the operations of a new sequence
                    if (configuration.isRepeat() && !restarted && operations.isEmpty() && isRunning()) {
                        initializeConsumer();
                    }
                }
            }
        }

        /**
         * Waits for the backoff, then starts the sequence of operations again on the current connection, which is a new
         * one when the session of the previous one expired. When the connection cannot be made within connectTimeout
         * (the servers are down), it waits for the backoff and tries again, until it connects or the consumer stops.
         *
         * @return true when the sequence was started again
         */
        private boolean backoffAndThenRestart() {
            while (isRunning() && !Thread.currentThread().isInterrupted()) {
                try {
                    // Use Camel's task API for reconnection backoff delay instead of Thread.sleep()
                    // We use initialDelay for the actual delay, and maxIterations(1) to run once
                    Tasks.backgroundTask()
                            .withBudget(Budgets.iterationTimeBudget()
                                    .withMaxIterations(1)
                                    .withInitialDelay(Duration.ofMillis(configuration.getBackoff()))
                                    .withInterval(Duration.ofMillis(1))
                                    .withUnlimitedDuration()
                                    .build())
                            .withScheduledExecutor(taskExecutor)
                            .withName("ZooKeeperReconnectBackoff")
                            .build()
                            .run(getEndpoint().getCamelContext(), () -> true);

                    if (!isRunning()) {
                        return false;
                    }
                    connection = zkm.getConnection();
                    if (!isRunning()) {
                        // stopped while the connection was created: doStop may already have closed the holder,
                        // so close the new handle (and its client threads) here, unless the consumer was started
                        // again and uses it
                        if (!isRunAllowed()) {
                            zkm.shutdown();
                        }
                        return false;
                    }
                    initializeConsumer();
                    return true;
                } catch (Exception e) {
                    if (isRunning()) {
                        LOG.warn("Cannot connect to ZooKeeper for the consumer of '{}': {}. Trying again in {} ms.",
                                configuration.getPath(), e.getMessage(), configuration.getBackoff());
                    }
                }
            }
            return false;
        }
    }

    private void addBasicDataConsumeSequence(String node) {
        operations.clear();
        operations.add(new AnyOfOperations(
                node, new ExistsOperation(connection, node), new ExistenceChangedOperation(connection, node)));
        // the read sets the watch, so that no change is missed between the read and the wait for the next change
        DataChangedOperation changed
                = new DataChangedOperation(connection, node, false, configuration.isSendEmptyMessageOnDelete());
        operations.add(new GetDataOperation(connection, node, changed));
        operations.add(changed);
    }

    private void addBasicChildListingSequence(String node) {
        operations.clear();
        operations.add(new AnyOfOperations(
                node, new ExistsOperation(connection, node), new ExistenceChangedOperation(connection, node)));
        // the read sets the watch, so that no change is missed between the read and the wait for the next change
        ChildrenChangedOperation changed = new ChildrenChangedOperation(connection, node, false);
        operations.add(new GetChildrenOperation(connection, node, changed));
        operations.add(changed);
    }
}
