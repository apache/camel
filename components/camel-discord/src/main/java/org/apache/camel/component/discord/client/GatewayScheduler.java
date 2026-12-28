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

/**
 * The single thread that a gateway session runs on, with its timers.
 */
public interface GatewayScheduler {

    /**
     * Runs a task on the thread of the session, after the tasks that were given before. It never runs the task inside
     * this call.
     */
    void execute(Runnable task);

    /**
     * Runs a task on the thread of the session after a delay.
     *
     * @return cancels the task, without effect when the task has already run
     */
    Runnable schedule(Runnable task, long delayMillis);
}
