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

import java.util.concurrent.TimeUnit;

import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.util.concurrent.ThreadPoolRejectedPolicy;

@Configurer(extended = true)
public class ThreadPoolProfileConfigurationProperties {

    @Metadata(description = "Sets the id of this thread pool")
    private String id;

    @Metadata(description = "The core pool size (the number of threads to keep in the pool). When not set, the value of the"
                            + " default thread pool profile applies.")
    private Integer poolSize;

    @Metadata(description = "The maximum pool size. When not set, the value of the default thread pool profile applies.")
    private Integer maxPoolSize;

    @Metadata(description = "How long idle threads above the core pool size are kept alive, in timeUnit. When not set, the"
                            + " value of the default thread pool profile applies.")
    private Long keepAliveTime;

    @Metadata(description = "The time unit of keepAliveTime. When not set, the value of the default thread pool profile"
                            + " applies.")
    private TimeUnit timeUnit;

    @Metadata(description = "Sets the maximum number of tasks in the work queue. Use 0 or -1 for no work queue: each task"
                            + " goes directly to a thread, up to maxPoolSize threads, and then the rejected policy applies."
                            + " Use Integer.MAX_VALUE for an unbounded queue. For a scheduled thread pool, 0 or -1 means the"
                            + " queue is not limited.")
    private Integer maxQueueSize;

    @Metadata(description = "Whether the core threads also stop when they are idle longer than keepAliveTime. When not set,"
                            + " the value of the default thread pool profile applies.")
    private Boolean allowCoreThreadTimeOut;

    @Metadata(description = "What the thread pool does with a task when all threads are busy and the queue is full: Abort"
                            + " rejects the task, CallerRuns runs it in the calling thread, and Block waits until there is"
                            + " room in the queue. When not set, the value of the default thread pool profile applies.")
    private ThreadPoolRejectedPolicy rejectedPolicy;

    public String getId() {
        return id;
    }

    /**
     * Sets the id of this thread pool
     */
    public void setId(String id) {
        this.id = id;
    }

    public Integer getPoolSize() {
        return poolSize;
    }

    /**
     * The core pool size (the number of threads to keep in the pool). When not set, the value of the default thread
     * pool profile applies.
     */
    public void setPoolSize(Integer poolSize) {
        this.poolSize = poolSize;
    }

    public Integer getMaxPoolSize() {
        return maxPoolSize;
    }

    /**
     * The maximum pool size. When not set, the value of the default thread pool profile applies.
     */
    public void setMaxPoolSize(Integer maxPoolSize) {
        this.maxPoolSize = maxPoolSize;
    }

    public Long getKeepAliveTime() {
        return keepAliveTime;
    }

    /**
     * How long idle threads above the core pool size are kept alive, in timeUnit. When not set, the value of the
     * default thread pool profile applies.
     */
    public void setKeepAliveTime(Long keepAliveTime) {
        this.keepAliveTime = keepAliveTime;
    }

    public TimeUnit getTimeUnit() {
        return timeUnit;
    }

    /**
     * The time unit of keepAliveTime. When not set, the value of the default thread pool profile applies.
     */
    public void setTimeUnit(TimeUnit timeUnit) {
        this.timeUnit = timeUnit;
    }

    public Integer getMaxQueueSize() {
        return maxQueueSize;
    }

    /**
     * Sets the maximum number of tasks in the work queue. Use 0 or -1 for no work queue: each task goes directly to a
     * thread, up to maxPoolSize threads, and then the rejected policy applies. Use Integer.MAX_VALUE for an unbounded
     * queue. For a scheduled thread pool, 0 or -1 means the queue is not limited.
     */
    public void setMaxQueueSize(Integer maxQueueSize) {
        this.maxQueueSize = maxQueueSize;
    }

    public Boolean getAllowCoreThreadTimeOut() {
        return allowCoreThreadTimeOut;
    }

    /**
     * Whether the core threads also stop when they are idle longer than keepAliveTime. When not set, the value of the
     * default thread pool profile applies.
     */
    public void setAllowCoreThreadTimeOut(Boolean allowCoreThreadTimeOut) {
        this.allowCoreThreadTimeOut = allowCoreThreadTimeOut;
    }

    public ThreadPoolRejectedPolicy getRejectedPolicy() {
        return rejectedPolicy;
    }

    /**
     * What the thread pool does with a task when all threads are busy and the queue is full: Abort rejects the task,
     * CallerRuns runs it in the calling thread, and Block waits until there is room in the queue. When not set, the
     * value of the default thread pool profile applies.
     */
    public void setRejectedPolicy(ThreadPoolRejectedPolicy rejectedPolicy) {
        this.rejectedPolicy = rejectedPolicy;
    }

}
