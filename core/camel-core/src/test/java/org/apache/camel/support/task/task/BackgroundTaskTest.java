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
package org.apache.camel.support.task.task;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.task.BackgroundTask;
import org.apache.camel.support.task.Task;
import org.apache.camel.support.task.TaskManagerRegistry;
import org.apache.camel.support.task.Tasks;
import org.apache.camel.support.task.budget.Budgets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/*
 * On most tests we evaluate a range or task count executions within the time budget because:
 * very fast systems may be able to kick off the task very quickly (i.e.: at the 0th millisecond). Combined
 * with the time drift and limits in time precision for different platforms, as well as scheduler differences
 * between scheduler behavior for each OS, this means that an execution may happen at the last second (i.e:
 * at 0th, 1st, 2nd, 3rd and 4th).
 */
@Order(1)
public class BackgroundTaskTest extends TaskTestSupport {

    @DisplayName("Test that the task does not run for more than the max duration when using a supplier with no delay")
    @Test
    @Timeout(10)
    void testRunNoMoreSupplier() {
        /*
         * It should run at most 5 times in 4 seconds because:
         * 1) there is no delay.
         * 2) the interval is of 1 second
         */
        BackgroundTask task = Tasks.backgroundTask()
                .withScheduledExecutor(Executors.newSingleThreadScheduledExecutor())
                .withBudget(Budgets.timeBudget()
                        .withInterval(Duration.ofSeconds(1))
                        .withInitialDelay(Duration.ZERO)
                        .withMaxDuration(Duration.ofSeconds(4))
                        .build())
                .build();

        boolean completed = task.run(camelContext, this::booleanSupplier);
        assertTrue(taskCount.intValue() <= maxIterations);
        assertFalse(completed, "The task did not complete, the return should be false");

        Duration duration = task.elapsed();
        assertNotNull(duration);
        assertFalse(duration.isNegative());
        assertFalse(duration.isZero());
        assertTrue(duration.getSeconds() >= 4);
        assertTrue(duration.getSeconds() <= 5);
    }

    @DisplayName("Test that the task does not run for more than the max duration when using a supplier with delay")
    @Test
    @Timeout(10)
    void testRunNoMoreSupplierWithDelay() {
        /*
         * It should run approx most 4 times in 4 seconds because:
         * 1) there is a delay.
         * 2) the interval is of 1 second
         */
        BackgroundTask task = Tasks.backgroundTask()
                .withScheduledExecutor(Executors.newSingleThreadScheduledExecutor())
                .withBudget(Budgets.timeBudget()
                        .withInterval(Duration.ofSeconds(1))
                        .withInitialDelay(Duration.ofSeconds(1))
                        .withMaxDuration(Duration.ofSeconds(4))
                        .build())
                .build();

        boolean completed = task.run(camelContext, this::booleanSupplier);
        assertTrue(taskCount.intValue() < maxIterations, "number of runs: " + taskCount.intValue());
        assertFalse(completed, "The task did not complete, the return should be false");

        Duration duration = task.elapsed();
        assertNotNull(duration);
        assertFalse(duration.isNegative());
        assertFalse(duration.isZero());
        assertTrue(duration.getSeconds() >= 4);
        assertTrue(duration.getSeconds() <= 5);
    }

    @DisplayName("Test that the task does not run for more than the max duration when using a predicate and an initial delay")
    @Test
    @Timeout(10)
    void testRunNoMorePredicate() {
        /*
         * It should run at most 5 times in 4 seconds because:
         * 1) there is no delay.
         * 2) the interval is of 1 second
         */
        BackgroundTask task = Tasks.backgroundTask()
                .withScheduledExecutor(Executors.newSingleThreadScheduledExecutor())
                .withBudget(Budgets.timeBudget()
                        .withInterval(Duration.ofSeconds(1))
                        .withInitialDelay(Duration.ZERO)
                        .withMaxDuration(Duration.ofSeconds(4))
                        .build())
                .build();

        boolean completed = task.run(camelContext, this::taskPredicate, new Object());
        assertTrue(taskCount.intValue() <= maxIterations);
        assertFalse(completed, "The task did not complete, the return should be false");

        Duration duration = task.elapsed();
        assertNotNull(duration);
        assertFalse(duration.isNegative());
        assertFalse(duration.isZero());
        assertTrue(duration.getSeconds() >= 4);
        assertTrue(duration.getSeconds() <= 5);
    }

    @DisplayName("Test that the task stops running once the predicate is true")
    @Test
    @Timeout(10)
    void testRunNoMorePredicateWithSuccess() {
        /*
         * It should run 3 times in 4 seconds because when the task return successfully, the result must be
         * deterministic.
         */
        BackgroundTask task = Tasks.backgroundTask()
                .withScheduledExecutor(Executors.newSingleThreadScheduledExecutor())
                .withBudget(Budgets.timeBudget()
                        .withInterval(Duration.ofSeconds(1))
                        .withInitialDelay(Duration.ZERO)
                        .withMaxDuration(Duration.ofSeconds(4))
                        .build())
                .build();

        boolean completed = task.run(camelContext, this::taskPredicateWithDeterministicStop, Integer.valueOf(3));
        assertEquals(3, taskCount.intValue());
        assertTrue(completed, "The task did complete, the return should be true");
    }

    @DisplayName("Test that the task stops running once the predicate is true when the test is slow")
    @Test
    @Timeout(10)
    void testRunNoMorePredicateWithTimeout() {
        /*
         * Each execution takes 2 seconds to complete. Therefore, running the task every second means that the task
         * count should not exceed 2 because anything greater than that means that the timeout was exceeded.
         */
        BackgroundTask task = Tasks.backgroundTask()
                .withScheduledExecutor(Executors.newSingleThreadScheduledExecutor())
                .withBudget(Budgets.timeBudget()
                        .withInterval(Duration.ofSeconds(1))
                        .withInitialDelay(Duration.ZERO)
                        .withMaxDuration(Duration.ofSeconds(4))
                        .build())
                .build();

        boolean completed = task.run(camelContext, this::taskPredicateWithDeterministicStopSlow, Integer.valueOf(3));
        assertTrue(taskCount.intValue() <= 2, "Slow task: it should not run more than 2 times in 4 seconds");

        Duration duration = task.elapsed();
        assertNotNull(duration);
        assertFalse(duration.isNegative());
        assertFalse(duration.isZero());
        assertTrue(duration.getSeconds() >= 4);
        assertTrue(duration.getSeconds() <= 5);
        assertFalse(completed, "The task did not complete because of timeout, the return should be false");
    }

    @DisplayName("Test that the task stops running once the predicate is true when the test is slow")
    @Test
    @Timeout(10)
    void testRunNoMorePredicateWithTimeoutAndDelay() {
        /*
         * Each execution takes 2 seconds to complete, but it has a 1-second delay. Therefore, running the task every
         * second means that the task count should not exceed 1 because anything greater than that means that the
         * timeout was exceeded.
         */
        BackgroundTask task = Tasks.backgroundTask()
                .withScheduledExecutor(Executors.newSingleThreadScheduledExecutor())
                .withBudget(Budgets.timeBudget()
                        .withInterval(Duration.ofSeconds(1))
                        .withInitialDelay(Duration.ofSeconds(1))
                        .withMaxDuration(Duration.ofSeconds(4))
                        .build())
                .build();

        boolean completed = task.run(camelContext, this::taskPredicateWithDeterministicStopSlow, Integer.valueOf(3));
        Duration duration = task.elapsed();
        assertNotNull(duration);
        assertFalse(duration.isNegative());
        assertFalse(duration.isZero());
        assertTrue(duration.getSeconds() >= 4);
        assertTrue(duration.getSeconds() <= 5);
        assertFalse(completed, "The task did not complete because of timeout, the return should be false");
    }

    @DisplayName("Test that a scheduled task is unscheduled once it has completed")
    @Test
    @Timeout(10)
    void testScheduleStopsWhenCompleted() {
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
        try {
            BackgroundTask task = Tasks.backgroundTask()
                    .withScheduledExecutor(executor)
                    .withBudget(Budgets.iterationTimeBudget()
                            .withInterval(Duration.ofMillis(100))
                            .withInitialDelay(Duration.ZERO)
                            .withMaxIterations(maxIterations)
                            .build())
                    .build();

            Future<?> future = task.schedule(camelContext, () -> {
                taskCount.increment();
                return true;
            });

            await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> assertTrue(future.isCancelled(),
                    "A completed task should not stay scheduled"));
            assertEquals(1, taskCount.intValue(), "The supplier should have run exactly once");
            assertEquals(Task.Status.Completed, task.getStatus());
        } finally {
            executor.shutdownNow();
        }
    }

    @DisplayName("Test that a scheduled task is unscheduled once it runs out of budget")
    @Test
    @Timeout(10)
    void testScheduleStopsWhenExhausted() {
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
        try {
            BackgroundTask task = Tasks.backgroundTask()
                    .withScheduledExecutor(executor)
                    .withBudget(Budgets.iterationTimeBudget()
                            .withInterval(Duration.ofMillis(100))
                            .withInitialDelay(Duration.ZERO)
                            .withMaxIterations(maxIterations)
                            .build())
                    .build();

            Future<?> future = task.schedule(camelContext, this::booleanSupplier);

            await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> assertTrue(future.isCancelled(),
                    "An exhausted task should not stay scheduled"));
            assertEquals(maxIterations, taskCount.intValue());
            assertEquals(Task.Status.Exhausted, task.getStatus());
        } finally {
            executor.shutdownNow();
        }
    }

    @DisplayName("Test that a cancelled task is unscheduled and leaves the task registry")
    @Test
    @Timeout(20)
    void testCancelUnschedulesAndDeregisters() {
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
        try {
            BackgroundTask task = Tasks.backgroundTask()
                    .withScheduledExecutor(executor)
                    .withBudget(Budgets.iterationTimeBudget()
                            .withInterval(Duration.ofMillis(100))
                            .withInitialDelay(Duration.ZERO)
                            .withUnlimitedDuration()
                            .build())
                    .withName("cancelled")
                    .build();

            TaskManagerRegistry registry = PluginHelper.getTaskManagerRegistry(camelContext.getCamelContextExtension());
            Future<?> future = task.schedule(camelContext, this::booleanSupplier);
            await().atMost(5, TimeUnit.SECONDS).until(() -> registry.getTasks().contains(task));

            task.cancel(false);

            assertTrue(future.isCancelled(), "A cancelled task should not stay scheduled");
            // a run that had already started may still have re-added itself, it then removes itself again
            await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> assertFalse(registry.getTasks().contains(task),
                    "A cancelled task should not stay in the task registry"));
            assertEquals(Task.Status.Inactive, task.getStatus());
            assertFalse(task.isRunning(), "A cancelled task should not report itself as running");

            int attempts = taskCount.intValue();
            await().pollDelay(1, TimeUnit.SECONDS).atMost(5, TimeUnit.SECONDS).untilAsserted(
                    () -> assertEquals(attempts, taskCount.intValue(), "A cancelled task should not run again"));
        } finally {
            executor.shutdownNow();
        }
    }

    @DisplayName("Test that cancelling a task before its first run leaves nothing behind")
    @Test
    @Timeout(20)
    void testCancelBeforeTheFirstRun() {
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
        try {
            BackgroundTask task = Tasks.backgroundTask()
                    .withScheduledExecutor(executor)
                    .withBudget(Budgets.iterationTimeBudget()
                            .withInterval(Duration.ofMillis(100))
                            // long enough that the cancel below lands before the first run
                            .withInitialDelay(Duration.ofSeconds(3))
                            .withUnlimitedDuration()
                            .build())
                    .withName("cancelled-before-first-run")
                    .build();

            TaskManagerRegistry registry = PluginHelper.getTaskManagerRegistry(camelContext.getCamelContextExtension());
            Future<?> future = task.schedule(camelContext, this::booleanSupplier);

            task.cancel(false);

            assertTrue(future.isCancelled(), "A cancelled task should not stay scheduled");
            assertFalse(registry.getTasks().contains(task), "A cancelled task should not stay in the task registry");
            await().pollDelay(1, TimeUnit.SECONDS).atMost(10, TimeUnit.SECONDS).untilAsserted(() -> assertEquals(0,
                    taskCount.intValue(), "The supplier of a task cancelled before its first run should never run"));
        } finally {
            executor.shutdownNow();
        }
    }

    @DisplayName("Test that cancelling a task that already completed keeps the outcome of its last run")
    @Test
    @Timeout(20)
    void testCancelKeepsTheOutcomeOfACompletedTask() {
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
        try {
            BackgroundTask task = Tasks.backgroundTask()
                    .withScheduledExecutor(executor)
                    .withBudget(Budgets.iterationTimeBudget()
                            .withInterval(Duration.ofMillis(100))
                            .withInitialDelay(Duration.ZERO)
                            .withUnlimitedDuration()
                            .build())
                    .withName("completed-then-cancelled")
                    .build();

            task.schedule(camelContext, () -> true);
            await().atMost(5, TimeUnit.SECONDS).until(() -> task.getStatus() == Task.Status.Completed);

            // a caller that cancels defensively must not undo the success of the task
            task.cancel(false);

            assertEquals(Task.Status.Completed, task.getStatus());
        } finally {
            executor.shutdownNow();
        }
    }
}
