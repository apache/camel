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

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.camel.spi.BootstrapCloseable;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.util.concurrent.ThreadPoolRejectedPolicy;

/**
 * Global configuration for thread pools
 */
@Configurer(extended = true)
public class ThreadPoolConfigurationProperties implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    // default values
    @Metadata(description = "The core pool size (the number of threads to keep in the pool) of the default thread pool"
                            + " profile. The default is 10.")
    private Integer poolSize;

    @Metadata(description = "The maximum pool size of the default thread pool profile. The default is 20.")
    private Integer maxPoolSize;

    @Metadata(description = "How long idle threads above the core pool size are kept alive in the default thread pool"
                            + " profile, in timeUnit. The default is 60 (seconds).")
    private Long keepAliveTime;

    @Metadata(description = "The time unit of keepAliveTime in the default thread pool profile. The default is SECONDS.")
    private TimeUnit timeUnit;

    @Metadata(description = "Sets the default maximum number of tasks in the work queue. Use 0 or -1 for no work queue: each"
                            + " task goes directly to a thread, up to maxPoolSize threads, and then the rejected policy"
                            + " applies. Use Integer.MAX_VALUE for an unbounded queue. For a scheduled thread pool, 0 or -1"
                            + " means the queue is not limited.")
    private Integer maxQueueSize;

    @Metadata(defaultValue = "true",
              description = "Whether the core threads of the default thread pool profile also stop when they are idle longer"
                            + " than keepAliveTime. The default is true.")
    private Boolean allowCoreThreadTimeOut;

    @Metadata(description = "What the default thread pool profile does with a task when all threads are busy and the queue"
                            + " is full: Abort rejects the task, CallerRuns runs it in the calling thread, and Block waits"
                            + " until there is room in the queue. The default is CallerRuns.")
    private ThreadPoolRejectedPolicy rejectedPolicy;

    // profile specific values
    @Metadata(description = "Thread pool profiles by id, each configured with the same options; an option that a profile"
                            + " does not set is taken from the default thread pool profile.")
    private Map<String, ThreadPoolProfileConfigurationProperties> config = new HashMap<>();

    public ThreadPoolConfigurationProperties(MainConfigurationProperties parent) {
        this.parent = parent;
    }

    public MainConfigurationProperties end() {
        return parent;
    }

    @Override
    public void close() {
        parent = null;
        config.clear();
        config = null;
    }

    public Integer getPoolSize() {
        return poolSize;
    }

    /**
     * The core pool size (the number of threads to keep in the pool) of the default thread pool profile. The default is
     * 10.
     */
    public void setPoolSize(Integer poolSize) {
        this.poolSize = poolSize;
    }

    public Integer getMaxPoolSize() {
        return maxPoolSize;
    }

    /**
     * The maximum pool size of the default thread pool profile. The default is 20.
     */
    public void setMaxPoolSize(Integer maxPoolSize) {
        this.maxPoolSize = maxPoolSize;
    }

    public Long getKeepAliveTime() {
        return keepAliveTime;
    }

    /**
     * How long idle threads above the core pool size are kept alive in the default thread pool profile, in timeUnit.
     * The default is 60 (seconds).
     */
    public void setKeepAliveTime(Long keepAliveTime) {
        this.keepAliveTime = keepAliveTime;
    }

    public TimeUnit getTimeUnit() {
        return timeUnit;
    }

    /**
     * The time unit of keepAliveTime in the default thread pool profile. The default is SECONDS.
     */
    public void setTimeUnit(TimeUnit timeUnit) {
        this.timeUnit = timeUnit;
    }

    public Integer getMaxQueueSize() {
        return maxQueueSize;
    }

    /**
     * Sets the default maximum number of tasks in the work queue. Use 0 or -1 for no work queue: each task goes
     * directly to a thread, up to maxPoolSize threads, and then the rejected policy applies. Use Integer.MAX_VALUE for
     * an unbounded queue. For a scheduled thread pool, 0 or -1 means the queue is not limited.
     */
    public void setMaxQueueSize(Integer maxQueueSize) {
        this.maxQueueSize = maxQueueSize;
    }

    public Boolean getAllowCoreThreadTimeOut() {
        return allowCoreThreadTimeOut;
    }

    /**
     * Whether the core threads of the default thread pool profile also stop when they are idle longer than
     * keepAliveTime. The default is true.
     */
    public void setAllowCoreThreadTimeOut(Boolean allowCoreThreadTimeOut) {
        this.allowCoreThreadTimeOut = allowCoreThreadTimeOut;
    }

    public ThreadPoolRejectedPolicy getRejectedPolicy() {
        return rejectedPolicy;
    }

    /**
     * What the default thread pool profile does with a task when all threads are busy and the queue is full: Abort
     * rejects the task, CallerRuns runs it in the calling thread, and Block waits until there is room in the queue. The
     * default is CallerRuns.
     */
    public void setRejectedPolicy(ThreadPoolRejectedPolicy rejectedPolicy) {
        this.rejectedPolicy = rejectedPolicy;
    }

    public Map<String, ThreadPoolProfileConfigurationProperties> getConfig() {
        return config;
    }

    /**
     * Thread pool profiles by id, each configured with the same options; an option that a profile does not set is taken
     * from the default thread pool profile.
     */
    public void setConfig(Map<String, ThreadPoolProfileConfigurationProperties> config) {
        this.config = config;
    }

    /**
     * Thread pool profiles by id, each configured with the same options; an option that a profile does not set is taken
     * from the default thread pool profile.
     */
    public ThreadPoolConfigurationProperties addConfig(String id, ThreadPoolProfileConfigurationProperties config) {
        this.config.put(id, config);
        return this;
    }

}
