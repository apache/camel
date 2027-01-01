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
 * Global configuration for Resilience EIP circuit breaker.
 */
@Configurer(extended = true)
public class Resilience4jConfigurationProperties implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    @Metadata(description = "Refers to an existing io.github.resilience4j.circuitbreaker.CircuitBreaker instance to lookup"
                            + " and use from the registry. When using this, then any other circuit breaker options are not in"
                            + " use.")
    private String circuitBreaker;

    @Metadata(description = "Refers to an existing io.github.resilience4j.circuitbreaker.CircuitBreakerConfig instance to"
                            + " lookup and use from the registry. It is used as the base configuration, and the other circuit"
                            + " breaker options that are configured are applied on top of it. When recordExceptions or"
                            + " ignoreExceptions are also set, they replace a custom record or ignore exception predicate of"
                            + " the referenced config instead of combining with it, while its exception classes are kept. When"
                            + " the circuitBreaker option is also set, that circuit breaker keeps its own configuration, and"
                            + " only the record and ignore exceptions of this config decide whether the fallback runs.")
    private String config;

    @Metadata(defaultValue = "50",
              description = "Configures the failure rate threshold in percentage. If the failure rate is equal or greater"
                            + " than the threshold the CircuitBreaker transitions to open and starts short-circuiting calls."
                            + " The threshold must be greater than 0 and not greater than 100. Default value is 50 percentage.")
    private Float failureRateThreshold;

    @Metadata(defaultValue = "10",
              description = "Configures the number of permitted calls when the CircuitBreaker is half open. The size must be"
                            + " greater than 0. Default size is 10.")
    private Integer permittedNumberOfCallsInHalfOpenState;

    @Metadata(defaultValue = "false",
              description = "Whether a call that the circuit breaker rejects, as it is open or half-open, fails with"
                            + " io.github.resilience4j.circuitbreaker.CallNotPermittedException, when there is no fallback."
                            + " When false, the exchange continues without an exception, and the exchange properties tell that"
                            + " the call was rejected.")
    private Boolean throwExceptionWhenHalfOpenOrOpenState;

    @Metadata(defaultValue = "100",
              description = "The size of the sliding window that records the outcome of the calls while the CircuitBreaker"
                            + " is closed: the last slidingWindowSize calls (COUNT_BASED) or the calls of the last"
                            + " slidingWindowSize seconds (TIME_BASED), see slidingWindowType. It must be greater than 0, and"
                            + " with COUNT_BASED not smaller than minimumNumberOfCalls. The default is 100.")
    private Integer slidingWindowSize;

    @Metadata(defaultValue = "COUNT_BASED", enums = "COUNT_BASED,TIME_BASED",
              description = "Configures the type of the sliding window which is used to record the outcome of calls when the"
                            + " CircuitBreaker is closed. Sliding window can either be count-based or time-based. If"
                            + " slidingWindowType is COUNT_BASED, the last slidingWindowSize calls are recorded and"
                            + " aggregated. If slidingWindowType is TIME_BASED, the calls of the last slidingWindowSize"
                            + " seconds are recorded and aggregated. Default slidingWindowType is COUNT_BASED.")
    private String slidingWindowType;

    @Metadata(defaultValue = "100",
              description = "The minimum number of calls that must be recorded (per sliding window period) before the"
                            + " CircuitBreaker can calculate the failure rate. For example, if minimumNumberOfCalls is 10,"
                            + " then at least 10 calls must be recorded before the failure rate can be calculated, and with 9"
                            + " recorded calls the CircuitBreaker does not open even if all 9 failed. The default is 100.")
    private Integer minimumNumberOfCalls;

    @Metadata(description = "Whether the exceptions of Resilience4j, such as CallNotPermittedException, have a stack trace."
                            + " When false, Exception.getStackTrace returns a zero length array, which reduces log spam when"
                            + " the circuit breaker is open, as the cause is already known. When not set, Resilience4j uses"
                            + " true.")
    private Boolean writableStackTraceEnabled;

    @Metadata(defaultValue = "60s",
              description = "Configures the wait duration which specifies how long the CircuitBreaker should stay open,"
                            + " before it switches to half open. Accepts Camel duration expressions (e.g. 60s, 1m) or"
                            + " millisecond values. Default value is 60 seconds.")
    private String waitDurationInOpenState;

    @Metadata(description = "Enables automatic transition from OPEN to HALF_OPEN state once the waitDurationInOpenState has"
                            + " passed.")
    private Boolean automaticTransitionFromOpenToHalfOpenEnabled;

    @Metadata(defaultValue = "100",
              description = "The threshold, in percent, of slow calls: a call is slow when it takes longer than"
                            + " slowCallDurationThreshold. When the percentage of slow calls is equal to or greater than the"
                            + " threshold, the CircuitBreaker opens and starts short-circuiting calls. It must be greater than"
                            + " 0 and not greater than 100. The default is 100, which means that all recorded calls must be"
                            + " slower than slowCallDurationThreshold.")
    private Float slowCallRateThreshold;

    @Metadata(defaultValue = "60s",
              description = "Configures the duration threshold above which calls are considered as slow and increase the"
                            + " slow calls percentage. Accepts Camel duration expressions (e.g. 60s, 1m) or millisecond"
                            + " values. Default value is 60 seconds.")
    private String slowCallDurationThreshold;

    @Metadata(defaultValue = "false", description = "Whether to limit the number of concurrent calls with a bulkhead (see"
                                                    + " bulkheadMaxConcurrentCalls). The default is false.")
    private Boolean bulkheadEnabled;

    @Metadata(description = "The maximum number of concurrent calls that the bulkhead lets through, when bulkheadEnabled is"
                            + " true. When not set, Resilience4j uses 25.")
    private Integer bulkheadMaxConcurrentCalls;

    @Metadata(description = "Configures a maximum amount of time which the calling thread will wait to enter the bulkhead."
                            + " Accepts Camel duration expressions (e.g. 500ms, 1s) or millisecond values. Default is 0 (no"
                            + " waiting).")
    private String bulkheadMaxWaitDuration;

    @Metadata(defaultValue = "false",
              description = "Whether a call that takes longer than timeoutDuration fails with a timeout. The calls then run"
                            + " on a thread pool (see timeoutExecutorService). The default is false.")
    private Boolean timeoutEnabled;

    @Metadata(description = "The id of a thread pool (an ExecutorService in the registry, or a thread pool profile) that"
                            + " runs the calls when timeoutEnabled is true; with asynchronous it must be a"
                            + " ScheduledExecutorService. By default Camel creates a thread pool from the default thread pool"
                            + " profile, or a scheduled thread pool with asynchronous.")
    private String timeoutExecutorService;

    @Metadata(defaultValue = "1000",
              description = "Configures the thread execution timeout. Accepts Camel duration expressions (e.g. 1s, 500ms) or"
                            + " millisecond values. Default value is 1000 millis (1 second).")
    private String timeoutDuration;

    @Metadata(defaultValue = "true",
              description = "Whether to cancel the running call (Future.cancel) when it times out. The default is true.")
    private Boolean timeoutCancelRunningFuture;

    @Metadata(defaultValue = "false",
              description = "Whether to enable collecting statistics using Micrometer. This requires adding"
                            + " camel-resilience4j-micrometer JAR to the classpath.")
    private Boolean micrometerEnabled;

    @Metadata(defaultValue = "SYNCHRONIZED", enums = "LOCK_FREE,SYNCHRONIZED",
              description = "Configures the synchronization strategy for the sliding window. LOCK_FREE uses a CAS-based"
                            + " lock-free algorithm for better performance under high concurrency. SYNCHRONIZED uses blocking"
                            + " locks with lower memory allocation.")
    private String slidingWindowSynchronizationStrategy;

    @Metadata(defaultValue = "0",
              description = "Configures the maximum wait duration which controls how long the CircuitBreaker should stay in"
                            + " Half Open state, before it switches to open. Value 0 means circuit breaker will wait in half"
                            + " open state until all permitted calls have been completed. Accepts Camel duration expressions"
                            + " (e.g. 10s, 1m) or millisecond values.")
    private String maxWaitDurationInHalfOpenState;

    @Metadata(defaultValue = "true",
              description = "Configures whether the bulkhead uses a fair calling strategy. When enabled (default), a fair"
                            + " strategy guarantees the order of incoming requests (FIFO). When disabled, no ordering is"
                            + " guaranteed and may improve throughput.")
    private Boolean bulkheadFairCallHandlingEnabled;

    @Metadata(defaultValue = "false", description = "Whether to use asynchronous (non-blocking) processing using Resilience4j's"
                                                    + " CompletionStage-based decorators. When enabled, the caller thread is released immediately and"
                                                    + " processing completes asynchronously.")
    private Boolean asynchronous;

    public Resilience4jConfigurationProperties(MainConfigurationProperties parent) {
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

    public String getCircuitBreaker() {
        return circuitBreaker;
    }

    /**
     * Refers to an existing io.github.resilience4j.circuitbreaker.CircuitBreaker instance to lookup and use from the
     * registry. When using this, then any other circuit breaker options are not in use.
     */
    public void setCircuitBreaker(String circuitBreaker) {
        this.circuitBreaker = circuitBreaker;
    }

    public String getConfig() {
        return config;
    }

    /**
     * Refers to an existing io.github.resilience4j.circuitbreaker.CircuitBreakerConfig instance to lookup and use from
     * the registry. It is used as the base configuration, and the other circuit breaker options that are configured are
     * applied on top of it. When recordExceptions or ignoreExceptions are also set, they replace a custom record or
     * ignore exception predicate of the referenced config instead of combining with it, while its exception classes are
     * kept. When the circuitBreaker option is also set, that circuit breaker keeps its own configuration, and only the
     * record and ignore exceptions of this config decide whether the fallback runs.
     */
    public void setConfig(String config) {
        this.config = config;
    }

    public Float getFailureRateThreshold() {
        return failureRateThreshold;
    }

    /**
     * Configures the failure rate threshold in percentage. If the failure rate is equal or greater than the threshold
     * the CircuitBreaker transitions to open and starts short-circuiting calls. The threshold must be greater than 0
     * and not greater than 100. Default value is 50 percentage.
     */
    public void setFailureRateThreshold(Float failureRateThreshold) {
        this.failureRateThreshold = failureRateThreshold;
    }

    public Integer getPermittedNumberOfCallsInHalfOpenState() {
        return permittedNumberOfCallsInHalfOpenState;
    }

    /**
     * Configures the number of permitted calls when the CircuitBreaker is half open. The size must be greater than 0.
     * Default size is 10.
     */
    public void setPermittedNumberOfCallsInHalfOpenState(Integer permittedNumberOfCallsInHalfOpenState) {
        this.permittedNumberOfCallsInHalfOpenState = permittedNumberOfCallsInHalfOpenState;
    }

    public Boolean getThrowExceptionWhenHalfOpenOrOpenState() {
        return throwExceptionWhenHalfOpenOrOpenState;
    }

    /**
     * Whether a call that the circuit breaker rejects, as it is open or half-open, fails with
     * io.github.resilience4j.circuitbreaker.CallNotPermittedException, when there is no fallback. When false, the
     * exchange continues without an exception, and the exchange properties tell that the call was rejected.
     */
    public void setThrowExceptionWhenHalfOpenOrOpenState(Boolean throwExceptionWhenHalfOpenOrOpenState) {
        this.throwExceptionWhenHalfOpenOrOpenState = throwExceptionWhenHalfOpenOrOpenState;
    }

    public Integer getSlidingWindowSize() {
        return slidingWindowSize;
    }

    /**
     * The size of the sliding window that records the outcome of the calls while the CircuitBreaker is closed: the last
     * slidingWindowSize calls (COUNT_BASED) or the calls of the last slidingWindowSize seconds (TIME_BASED), see
     * slidingWindowType. It must be greater than 0, and with COUNT_BASED not smaller than minimumNumberOfCalls. The
     * default is 100.
     */
    public void setSlidingWindowSize(Integer slidingWindowSize) {
        this.slidingWindowSize = slidingWindowSize;
    }

    public String getSlidingWindowType() {
        return slidingWindowType;
    }

    /**
     * Configures the type of the sliding window which is used to record the outcome of calls when the CircuitBreaker is
     * closed. Sliding window can either be count-based or time-based. If slidingWindowType is COUNT_BASED, the last
     * slidingWindowSize calls are recorded and aggregated. If slidingWindowType is TIME_BASED, the calls of the last
     * slidingWindowSize seconds are recorded and aggregated. Default slidingWindowType is COUNT_BASED.
     */
    public void setSlidingWindowType(String slidingWindowType) {
        this.slidingWindowType = slidingWindowType;
    }

    public Integer getMinimumNumberOfCalls() {
        return minimumNumberOfCalls;
    }

    /**
     * The minimum number of calls that must be recorded (per sliding window period) before the CircuitBreaker can
     * calculate the failure rate. For example, if minimumNumberOfCalls is 10, then at least 10 calls must be recorded
     * before the failure rate can be calculated, and with 9 recorded calls the CircuitBreaker does not open even if all
     * 9 failed. The default is 100.
     */
    public void setMinimumNumberOfCalls(Integer minimumNumberOfCalls) {
        this.minimumNumberOfCalls = minimumNumberOfCalls;
    }

    public Boolean getWritableStackTraceEnabled() {
        return writableStackTraceEnabled;
    }

    /**
     * Whether the exceptions of Resilience4j, such as CallNotPermittedException, have a stack trace. When false,
     * Exception.getStackTrace returns a zero length array, which reduces log spam when the circuit breaker is open, as
     * the cause is already known. When not set, Resilience4j uses true.
     */
    public void setWritableStackTraceEnabled(Boolean writableStackTraceEnabled) {
        this.writableStackTraceEnabled = writableStackTraceEnabled;
    }

    public String getWaitDurationInOpenState() {
        return waitDurationInOpenState;
    }

    /**
     * Configures the wait duration which specifies how long the CircuitBreaker should stay open, before it switches to
     * half open. Accepts Camel duration expressions (e.g. 60s, 1m) or millisecond values. Default value is 60 seconds.
     */
    public void setWaitDurationInOpenState(String waitDurationInOpenState) {
        this.waitDurationInOpenState = waitDurationInOpenState;
    }

    public Boolean getAutomaticTransitionFromOpenToHalfOpenEnabled() {
        return automaticTransitionFromOpenToHalfOpenEnabled;
    }

    /**
     * Enables automatic transition from OPEN to HALF_OPEN state once the waitDurationInOpenState has passed.
     */
    public void setAutomaticTransitionFromOpenToHalfOpenEnabled(Boolean automaticTransitionFromOpenToHalfOpenEnabled) {
        this.automaticTransitionFromOpenToHalfOpenEnabled = automaticTransitionFromOpenToHalfOpenEnabled;
    }

    public Float getSlowCallRateThreshold() {
        return slowCallRateThreshold;
    }

    /**
     * The threshold, in percent, of slow calls: a call is slow when it takes longer than slowCallDurationThreshold.
     * When the percentage of slow calls is equal to or greater than the threshold, the CircuitBreaker opens and starts
     * short-circuiting calls. It must be greater than 0 and not greater than 100. The default is 100, which means that
     * all recorded calls must be slower than slowCallDurationThreshold.
     */
    public void setSlowCallRateThreshold(Float slowCallRateThreshold) {
        this.slowCallRateThreshold = slowCallRateThreshold;
    }

    public String getSlowCallDurationThreshold() {
        return slowCallDurationThreshold;
    }

    /**
     * Configures the duration threshold above which calls are considered as slow and increase the slow calls
     * percentage. Accepts Camel duration expressions (e.g. 60s, 1m) or millisecond values. Default value is 60 seconds.
     */
    public void setSlowCallDurationThreshold(String slowCallDurationThreshold) {
        this.slowCallDurationThreshold = slowCallDurationThreshold;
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
     * The maximum number of concurrent calls that the bulkhead lets through, when bulkheadEnabled is true. When not
     * set, Resilience4j uses 25.
     */
    public void setBulkheadMaxConcurrentCalls(Integer bulkheadMaxConcurrentCalls) {
        this.bulkheadMaxConcurrentCalls = bulkheadMaxConcurrentCalls;
    }

    public String getBulkheadMaxWaitDuration() {
        return bulkheadMaxWaitDuration;
    }

    /**
     * Configures a maximum amount of time which the calling thread will wait to enter the bulkhead. Accepts Camel
     * duration expressions (e.g. 500ms, 1s) or millisecond values. Default is 0 (no waiting).
     */
    public void setBulkheadMaxWaitDuration(String bulkheadMaxWaitDuration) {
        this.bulkheadMaxWaitDuration = bulkheadMaxWaitDuration;
    }

    public Boolean getTimeoutEnabled() {
        return timeoutEnabled;
    }

    /**
     * Whether a call that takes longer than timeoutDuration fails with a timeout. The calls then run on a thread pool
     * (see timeoutExecutorService). The default is false.
     */
    public void setTimeoutEnabled(Boolean timeoutEnabled) {
        this.timeoutEnabled = timeoutEnabled;
    }

    public String getTimeoutExecutorService() {
        return timeoutExecutorService;
    }

    /**
     * The id of a thread pool (an ExecutorService in the registry, or a thread pool profile) that runs the calls when
     * timeoutEnabled is true; with asynchronous it must be a ScheduledExecutorService. By default Camel creates a
     * thread pool from the default thread pool profile, or a scheduled thread pool with asynchronous.
     */
    public void setTimeoutExecutorService(String timeoutExecutorService) {
        this.timeoutExecutorService = timeoutExecutorService;
    }

    public String getTimeoutDuration() {
        return timeoutDuration;
    }

    /**
     * Configures the thread execution timeout. Accepts Camel duration expressions (e.g. 1s, 500ms) or millisecond
     * values. Default value is 1000 millis (1 second).
     */
    public void setTimeoutDuration(String timeoutDuration) {
        this.timeoutDuration = timeoutDuration;
    }

    public Boolean getTimeoutCancelRunningFuture() {
        return timeoutCancelRunningFuture;
    }

    /**
     * Whether to cancel the running call (Future.cancel) when it times out. The default is true.
     */
    public void setTimeoutCancelRunningFuture(Boolean timeoutCancelRunningFuture) {
        this.timeoutCancelRunningFuture = timeoutCancelRunningFuture;
    }

    public Boolean getMicrometerEnabled() {
        return micrometerEnabled;
    }

    /**
     * Whether to enable collecting statistics using Micrometer. This requires adding camel-resilience4j-micrometer JAR
     * to the classpath.
     */
    public void setMicrometerEnabled(Boolean micrometerEnabled) {
        this.micrometerEnabled = micrometerEnabled;
    }

    public String getSlidingWindowSynchronizationStrategy() {
        return slidingWindowSynchronizationStrategy;
    }

    /**
     * Configures the synchronization strategy for the sliding window. LOCK_FREE uses a CAS-based lock-free algorithm
     * for better performance under high concurrency. SYNCHRONIZED uses blocking locks with lower memory allocation.
     */
    public void setSlidingWindowSynchronizationStrategy(String slidingWindowSynchronizationStrategy) {
        this.slidingWindowSynchronizationStrategy = slidingWindowSynchronizationStrategy;
    }

    public String getMaxWaitDurationInHalfOpenState() {
        return maxWaitDurationInHalfOpenState;
    }

    /**
     * Configures the maximum wait duration which controls how long the CircuitBreaker should stay in Half Open state,
     * before it switches to open. Value 0 means circuit breaker will wait in half open state until all permitted calls
     * have been completed. Accepts Camel duration expressions (e.g. 10s, 1m) or millisecond values.
     */
    public void setMaxWaitDurationInHalfOpenState(String maxWaitDurationInHalfOpenState) {
        this.maxWaitDurationInHalfOpenState = maxWaitDurationInHalfOpenState;
    }

    public Boolean getBulkheadFairCallHandlingEnabled() {
        return bulkheadFairCallHandlingEnabled;
    }

    /**
     * Configures whether the bulkhead uses a fair calling strategy. When enabled (default), a fair strategy guarantees
     * the order of incoming requests (FIFO). When disabled, no ordering is guaranteed and may improve throughput.
     */
    public void setBulkheadFairCallHandlingEnabled(Boolean bulkheadFairCallHandlingEnabled) {
        this.bulkheadFairCallHandlingEnabled = bulkheadFairCallHandlingEnabled;
    }

    public Boolean getAsynchronous() {
        return asynchronous;
    }

    /**
     * Whether to use asynchronous (non-blocking) processing using Resilience4j's CompletionStage-based decorators. When
     * enabled, the caller thread is released immediately and processing completes asynchronously.
     */
    public void setAsynchronous(Boolean asynchronous) {
        this.asynchronous = asynchronous;
    }

    /**
     * Refers to an existing io.github.resilience4j.circuitbreaker.CircuitBreaker instance to lookup and use from the
     * registry. When using this, then any other circuit breaker options are not in use.
     */
    public Resilience4jConfigurationProperties withCircuitBreakerRef(String circuitBreakerRef) {
        this.circuitBreaker = circuitBreakerRef;
        return this;
    }

    /**
     * Refers to an existing io.github.resilience4j.circuitbreaker.CircuitBreakerConfig instance to lookup and use from
     * the registry.
     */
    public Resilience4jConfigurationProperties withConfigRef(String configRef) {
        this.config = configRef;
        return this;
    }

    /**
     * Configures the failure rate threshold in percentage. If the failure rate is equal or greater than the threshold
     * the CircuitBreaker transitions to open and starts short-circuiting calls. The threshold must be greater than 0
     * and not greater than 100. Default value is 50 percentage.
     */
    public Resilience4jConfigurationProperties withFailureRateThreshold(Float failureRateThreshold) {
        this.failureRateThreshold = failureRateThreshold;
        return this;
    }

    /**
     * Configures the number of permitted calls when the CircuitBreaker is half open. The size must be greater than 0.
     * Default size is 10.
     */
    public Resilience4jConfigurationProperties withPermittedNumberOfCallsInHalfOpenState(
            Integer permittedNumberOfCallsInHalfOpenState) {
        this.permittedNumberOfCallsInHalfOpenState = permittedNumberOfCallsInHalfOpenState;
        return this;
    }

    /**
     * Whether a call that the circuit breaker rejects, as it is open or half-open, fails with
     * io.github.resilience4j.circuitbreaker.CallNotPermittedException, when there is no fallback. When false, the
     * exchange continues without an exception, and the exchange properties tell that the call was rejected.
     */
    public Resilience4jConfigurationProperties withThrowExceptionWhenHalfOpenOrOpenState(
            Boolean throwExceptionWhenHalfOpenOrOpenState) {
        this.throwExceptionWhenHalfOpenOrOpenState = throwExceptionWhenHalfOpenOrOpenState;
        return this;
    }

    /**
     * The size of the sliding window that records the outcome of the calls while the CircuitBreaker is closed: the last
     * slidingWindowSize calls (COUNT_BASED) or the calls of the last slidingWindowSize seconds (TIME_BASED), see
     * slidingWindowType. It must be greater than 0, and with COUNT_BASED not smaller than minimumNumberOfCalls. The
     * default is 100.
     */
    public Resilience4jConfigurationProperties withSlidingWindowSize(Integer slidingWindowSize) {
        this.slidingWindowSize = slidingWindowSize;
        return this;
    }

    /**
     * Configures the type of the sliding window which is used to record the outcome of calls when the CircuitBreaker is
     * closed. Sliding window can either be count-based or time-based. If slidingWindowType is COUNT_BASED, the last
     * slidingWindowSize calls are recorded and aggregated. If slidingWindowType is TIME_BASED, the calls of the last
     * slidingWindowSize seconds are recorded and aggregated. Default slidingWindowType is COUNT_BASED.
     */
    public Resilience4jConfigurationProperties withSlidingWindowType(String slidingWindowType) {
        this.slidingWindowType = slidingWindowType;
        return this;
    }

    /**
     * The minimum number of calls that must be recorded (per sliding window period) before the CircuitBreaker can
     * calculate the failure rate. For example, if minimumNumberOfCalls is 10, then at least 10 calls must be recorded
     * before the failure rate can be calculated, and with 9 recorded calls the CircuitBreaker does not open even if all
     * 9 failed. The default is 100.
     */
    public Resilience4jConfigurationProperties withMinimumNumberOfCalls(Integer minimumNumberOfCalls) {
        this.minimumNumberOfCalls = minimumNumberOfCalls;
        return this;
    }

    /**
     * Whether the exceptions of Resilience4j, such as CallNotPermittedException, have a stack trace. When false,
     * Exception.getStackTrace returns a zero length array, which reduces log spam when the circuit breaker is open, as
     * the cause is already known. When not set, Resilience4j uses true.
     */
    public Resilience4jConfigurationProperties withWritableStackTraceEnabled(Boolean writableStackTraceEnabled) {
        this.writableStackTraceEnabled = writableStackTraceEnabled;
        return this;
    }

    /**
     * Configures the wait duration which specifies how long the CircuitBreaker should stay open, before it switches to
     * half open. Accepts Camel duration expressions (e.g. 60s, 1m) or millisecond values. Default value is 60 seconds.
     */
    public Resilience4jConfigurationProperties withWaitDurationInOpenState(String waitDurationInOpenState) {
        this.waitDurationInOpenState = waitDurationInOpenState;
        return this;
    }

    public Resilience4jConfigurationProperties withAutomaticTransitionFromOpenToHalfOpenEnabled(
            Boolean automaticTransitionFromOpenToHalfOpenEnabled) {
        this.automaticTransitionFromOpenToHalfOpenEnabled = automaticTransitionFromOpenToHalfOpenEnabled;
        return this;
    }

    /**
     * The threshold, in percent, of slow calls: a call is slow when it takes longer than slowCallDurationThreshold.
     * When the percentage of slow calls is equal to or greater than the threshold, the CircuitBreaker opens and starts
     * short-circuiting calls. It must be greater than 0 and not greater than 100. The default is 100, which means that
     * all recorded calls must be slower than slowCallDurationThreshold.
     */
    public Resilience4jConfigurationProperties withSlowCallRateThreshold(Float slowCallRateThreshold) {
        this.slowCallRateThreshold = slowCallRateThreshold;
        return this;
    }

    /**
     * Configures the duration threshold above which calls are considered as slow and increase the slow calls
     * percentage. Accepts Camel duration expressions (e.g. 60s, 1m) or millisecond values. Default value is 60 seconds.
     */
    public Resilience4jConfigurationProperties withSlowCallDurationThreshold(String slowCallDurationThreshold) {
        this.slowCallDurationThreshold = slowCallDurationThreshold;
        return this;
    }

    /**
     * Whether to limit the number of concurrent calls with a bulkhead (see bulkheadMaxConcurrentCalls). The default is
     * false.
     */
    public Resilience4jConfigurationProperties withBulkheadEnabled(Boolean bulkheadEnabled) {
        this.bulkheadEnabled = bulkheadEnabled;
        return this;
    }

    /**
     * The maximum number of concurrent calls that the bulkhead lets through, when bulkheadEnabled is true. When not
     * set, Resilience4j uses 25.
     */
    public Resilience4jConfigurationProperties withBulkheadMaxConcurrentCalls(Integer bulkheadMaxConcurrentCalls) {
        this.bulkheadMaxConcurrentCalls = bulkheadMaxConcurrentCalls;
        return this;
    }

    /**
     * Configures a maximum amount of time which the calling thread will wait to enter the bulkhead. Accepts Camel
     * duration expressions (e.g. 500ms, 1s) or millisecond values. Default is 0 (no waiting).
     */
    public Resilience4jConfigurationProperties withBulkheadMaxWaitDuration(String bulkheadMaxWaitDuration) {
        this.bulkheadMaxWaitDuration = bulkheadMaxWaitDuration;
        return this;
    }

    /**
     * Whether a call that takes longer than timeoutDuration fails with a timeout. The calls then run on a thread pool
     * (see timeoutExecutorService). The default is false.
     */
    public Resilience4jConfigurationProperties withTimeoutEnabled(Boolean timeoutEnabled) {
        this.timeoutEnabled = timeoutEnabled;
        return this;
    }

    /**
     * References to a custom thread pool to use when timeout is enabled. By default, a thread pool is created from the
     * default thread pool profile. When asynchronous is enabled, this must be a ScheduledExecutorService.
     */
    public Resilience4jConfigurationProperties withTimeoutExecutorServiceRef(String timeoutExecutorServiceRef) {
        this.timeoutExecutorService = timeoutExecutorServiceRef;
        return this;
    }

    /**
     * Configures the thread execution timeout. Accepts Camel duration expressions (e.g. 1s, 500ms) or millisecond
     * values. Default value is 1000 millis (1 second).
     */
    public Resilience4jConfigurationProperties withTimeoutDuration(String timeoutDuration) {
        this.timeoutDuration = timeoutDuration;
        return this;
    }

    /**
     * Whether to cancel the running call (Future.cancel) when it times out. The default is true.
     */
    public Resilience4jConfigurationProperties withTimeoutCancelRunningFuture(Boolean timeoutCancelRunningFuture) {
        this.timeoutCancelRunningFuture = timeoutCancelRunningFuture;
        return this;
    }

    /**
     * Whether to enable collecting statistics using Micrometer. This requires adding camel-resilience4j-micrometer JAR
     * to the classpath.
     */
    public Resilience4jConfigurationProperties withMicrometerEnabled(Boolean micrometerEnabled) {
        this.micrometerEnabled = micrometerEnabled;
        return this;
    }

    /**
     * Configures the synchronization strategy for the sliding window. LOCK_FREE uses a CAS-based lock-free algorithm
     * for better performance under high concurrency. SYNCHRONIZED uses blocking locks with lower memory allocation.
     */
    public Resilience4jConfigurationProperties withSlidingWindowSynchronizationStrategy(
            String slidingWindowSynchronizationStrategy) {
        this.slidingWindowSynchronizationStrategy = slidingWindowSynchronizationStrategy;
        return this;
    }

    /**
     * Configures the maximum wait duration which controls how long the CircuitBreaker should stay in Half Open state,
     * before it switches to open. Value 0 means circuit breaker will wait in half open state until all permitted calls
     * have been completed. Accepts Camel duration expressions (e.g. 10s, 1m) or millisecond values.
     */
    public Resilience4jConfigurationProperties withMaxWaitDurationInHalfOpenState(
            String maxWaitDurationInHalfOpenState) {
        this.maxWaitDurationInHalfOpenState = maxWaitDurationInHalfOpenState;
        return this;
    }

    /**
     * Configures whether the bulkhead uses a fair calling strategy. When enabled (default), a fair strategy guarantees
     * the order of incoming requests (FIFO). When disabled, no ordering is guaranteed and may improve throughput.
     */
    public Resilience4jConfigurationProperties withBulkheadFairCallHandlingEnabled(
            Boolean bulkheadFairCallHandlingEnabled) {
        this.bulkheadFairCallHandlingEnabled = bulkheadFairCallHandlingEnabled;
        return this;
    }

    /**
     * Whether to use asynchronous (non-blocking) processing using Resilience4j's CompletionStage-based decorators. When
     * enabled, the caller thread is released immediately and processing completes asynchronously.
     */
    public Resilience4jConfigurationProperties withAsynchronous(Boolean asynchronous) {
        this.asynchronous = asynchronous;
        return this;
    }

}
