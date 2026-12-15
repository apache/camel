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

import org.apache.camel.spi.BootstrapCloseable;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;

/**
 * Global configuration for MicroProfile Fault Tolerance EIP circuit breaker.
 */
@Configurer(extended = true)
public class FaultToleranceConfigurationProperties implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    @Metadata(description = "Refers to an existing io.smallrye.faulttolerance.api.TypedGuard instance to lookup and use from"
                            + " the registry. When using this, then any other TypedGuard circuit breaker options are not in"
                            + " use.")
    private String typedGuard;

    @Metadata(defaultValue = "5000",
              description = "How long, in milliseconds, the circuit breaker stays open before it turns half-open and lets"
                            + " trial calls through. The default is 5000 (5 seconds).")
    private Long delay;

    @Metadata(defaultValue = "1",
              description = "The number of successful trial calls in the half-open state that close the circuit breaker"
                            + " again; a failed trial call opens it again. The default is 1.")
    private Integer successThreshold;

    @Metadata(defaultValue = "20",
              description = "The size of the rolling window of calls, while the circuit breaker is closed, from which the"
                            + " failure ratio is computed. The circuit breaker does not open before the window is full. The"
                            + " default is 20.")
    private Integer requestVolumeThreshold;

    @Metadata(defaultValue = "50",
              description = "The failure ratio, in percent from 1 to 100, of the calls in the rolling window at which the"
                            + " circuit breaker opens and starts rejecting calls. The default is 50.")
    private Integer failureRatio;

    @Metadata(defaultValue = "false",
              description = "Whether a call that takes longer than timeoutDuration fails with a timeout. The default is"
                            + " false.")
    private Boolean timeoutEnabled;

    @Metadata(defaultValue = "1000",
              description = "The timeout of a call, in milliseconds, when timeoutEnabled is true. The default is 1000 (1"
                            + " second).")
    private Long timeoutDuration;

    @Metadata(defaultValue = "false", description = "Whether to limit the number of concurrent calls with a bulkhead (see"
                                                    + " bulkheadMaxConcurrentCalls). The default is false.")
    private Boolean bulkheadEnabled;

    @Metadata(defaultValue = "10",
              description = "Configures the max amount of concurrent calls the bulkhead will support. Default value is 10.")
    private Integer bulkheadMaxConcurrentCalls;

    @Metadata(defaultValue = "10",
              description = "Configures the task queue size for holding waiting tasks to be processed by the bulkhead."
                            + " Default value is 10.")
    private Integer bulkheadWaitingTaskQueue;

    @Metadata(description = "The id of a thread pool (an ExecutorService in the registry, or a thread pool profile) that"
                            + " runs the guarded calls. By default Camel creates a cached thread pool.")
    private String threadOffloadExecutorService;

    public FaultToleranceConfigurationProperties(MainConfigurationProperties parent) {
        this.parent = parent;
    }

    public MainConfigurationProperties end() {
        return parent;
    }

    @Override
    public void close() {
        parent = null;
    }

    // getter and setters
    // --------------------------------------------------------------

    public String getTypedGuard() {
        return typedGuard;
    }

    /**
     * Refers to an existing io.smallrye.faulttolerance.api.TypedGuard instance to lookup and use from the registry.
     * When using this, then any other TypedGuard circuit breaker options are not in use.
     */
    public void setTypedGuard(String typedGuard) {
        this.typedGuard = typedGuard;
    }

    public Long getDelay() {
        return delay;
    }

    /**
     * How long, in milliseconds, the circuit breaker stays open before it turns half-open and lets trial calls through.
     * The default is 5000 (5 seconds).
     */
    public void setDelay(Long delay) {
        this.delay = delay;
    }

    public Integer getSuccessThreshold() {
        return successThreshold;
    }

    /**
     * The number of successful trial calls in the half-open state that close the circuit breaker again; a failed trial
     * call opens it again. The default is 1.
     */
    public void setSuccessThreshold(Integer successThreshold) {
        this.successThreshold = successThreshold;
    }

    public Integer getRequestVolumeThreshold() {
        return requestVolumeThreshold;
    }

    /**
     * The size of the rolling window of calls, while the circuit breaker is closed, from which the failure ratio is
     * computed. The circuit breaker does not open before the window is full. The default is 20.
     */
    public void setRequestVolumeThreshold(Integer requestVolumeThreshold) {
        this.requestVolumeThreshold = requestVolumeThreshold;
    }

    public Integer getFailureRatio() {
        return failureRatio;
    }

    /**
     * The failure ratio, in percent from 1 to 100, of the calls in the rolling window at which the circuit breaker
     * opens and starts rejecting calls. The default is 50.
     */
    public void setFailureRatio(Integer failureRatio) {
        this.failureRatio = failureRatio;
    }

    public Boolean getTimeoutEnabled() {
        return timeoutEnabled;
    }

    /**
     * Whether a call that takes longer than timeoutDuration fails with a timeout. The default is false.
     */
    public void setTimeoutEnabled(Boolean timeoutEnabled) {
        this.timeoutEnabled = timeoutEnabled;
    }

    public Long getTimeoutDuration() {
        return timeoutDuration;
    }

    /**
     * The timeout of a call, in milliseconds, when timeoutEnabled is true. The default is 1000 (1 second).
     */
    public void setTimeoutDuration(Long timeoutDuration) {
        this.timeoutDuration = timeoutDuration;
    }

    public Boolean getBulkheadEnabled() {
        return bulkheadEnabled;
    }

    /**
     * Whether to limit the number of concurrent calls with a bulkhead (see bulkheadMaxConcurrentCalls). The default is
     * false.
     */
    public void setBulkheadEnabled(Boolean bulkheadEnabled) {
        this.bulkheadEnabled = bulkheadEnabled;
    }

    public Integer getBulkheadMaxConcurrentCalls() {
        return bulkheadMaxConcurrentCalls;
    }

    /**
     * Configures the max amount of concurrent calls the bulkhead will support. Default value is 10.
     */
    public void setBulkheadMaxConcurrentCalls(Integer bulkheadMaxConcurrentCalls) {
        this.bulkheadMaxConcurrentCalls = bulkheadMaxConcurrentCalls;
    }

    public Integer getBulkheadWaitingTaskQueue() {
        return bulkheadWaitingTaskQueue;
    }

    /**
     * Configures the task queue size for holding waiting tasks to be processed by the bulkhead. Default value is 10.
     */
    public void setBulkheadWaitingTaskQueue(Integer bulkheadWaitingTaskQueue) {
        this.bulkheadWaitingTaskQueue = bulkheadWaitingTaskQueue;
    }

    public String getThreadOffloadExecutorService() {
        return threadOffloadExecutorService;
    }

    /**
     * The id of a thread pool (an ExecutorService in the registry, or a thread pool profile) that runs the guarded
     * calls. By default Camel creates a cached thread pool.
     */
    public void setThreadOffloadExecutorService(String threadOffloadExecutorService) {
        this.threadOffloadExecutorService = threadOffloadExecutorService;
    }

    /**
     * Refers to an existing io.smallrye.faulttolerance.api.TypedGuard instance to lookup and use from the registry.
     * When using this, then any other TypedGuard circuit breaker options are not in use.
     */
    public FaultToleranceConfigurationProperties withTypedGuard(String typedGuard) {
        this.typedGuard = typedGuard;
        return this;
    }

    /**
     * How long, in milliseconds, the circuit breaker stays open before it turns half-open and lets trial calls through.
     * The default is 5000 (5 seconds).
     */
    public FaultToleranceConfigurationProperties withDelay(Long delay) {
        this.delay = delay;
        return this;
    }

    /**
     * The number of successful trial calls in the half-open state that close the circuit breaker again; a failed trial
     * call opens it again. The default is 1.
     */
    public FaultToleranceConfigurationProperties withSuccessThreshold(Integer successThreshold) {
        this.successThreshold = successThreshold;
        return this;
    }

    /**
     * The size of the rolling window of calls, while the circuit breaker is closed, from which the failure ratio is
     * computed. The circuit breaker does not open before the window is full. The default is 20.
     */
    public FaultToleranceConfigurationProperties withRequestVolumeThreshold(Integer requestVolumeThreshold) {
        this.requestVolumeThreshold = requestVolumeThreshold;
        return this;
    }

    /**
     * The failure ratio, in percent from 1 to 100, of the calls in the rolling window at which the circuit breaker
     * opens and starts rejecting calls. The default is 50.
     */
    public FaultToleranceConfigurationProperties withFailureRatio(Integer failureRatio) {
        this.failureRatio = failureRatio;
        return this;
    }

    /**
     * Whether a call that takes longer than timeoutDuration fails with a timeout. The default is false.
     */
    public FaultToleranceConfigurationProperties withTimeoutEnabled(Boolean timeoutEnabled) {
        this.timeoutEnabled = timeoutEnabled;
        return this;
    }

    /**
     * The timeout of a call, in milliseconds, when timeoutEnabled is true. The default is 1000 (1 second).
     */
    public FaultToleranceConfigurationProperties withTimeoutDuration(Long timeoutDuration) {
        this.timeoutDuration = timeoutDuration;
        return this;
    }

    /**
     * Whether to limit the number of concurrent calls with a bulkhead (see bulkheadMaxConcurrentCalls). The default is
     * false.
     */
    public FaultToleranceConfigurationProperties withBulkheadEnabled(Boolean bulkheadEnabled) {
        this.bulkheadEnabled = bulkheadEnabled;
        return this;
    }

    /**
     * Configures the max amount of concurrent calls the bulkhead will support. Default value is 10.
     */
    public FaultToleranceConfigurationProperties withBulkheadMaxConcurrentCalls(Integer bulkheadMaxConcurrentCalls) {
        this.bulkheadMaxConcurrentCalls = bulkheadMaxConcurrentCalls;
        return this;
    }

    /**
     * Configures the task queue size for holding waiting tasks to be processed by the bulkhead. Default value is 10.
     */
    public FaultToleranceConfigurationProperties withBulkheadWaitingTaskQueue(Integer bulkheadWaitingTaskQueue) {
        this.bulkheadWaitingTaskQueue = bulkheadWaitingTaskQueue;
        return this;
    }

    /**
     * The id of a thread pool (an ExecutorService in the registry, or a thread pool profile) that runs the guarded
     * calls. By default Camel creates a cached thread pool.
     */
    public FaultToleranceConfigurationProperties withThreadOffloadExecutorServiceRef(String threadOffloadExecutorServiceRef) {
        this.threadOffloadExecutorService = threadOffloadExecutorServiceRef;
        return this;
    }
}
