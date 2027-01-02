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

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * The time for the waits of the REST client, which tests can play.
 */
interface RestClock {

    RestClock SYSTEM = new RestClock() {
        private final long start = System.nanoTime();

        @Override
        public long millis() {
            return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        }

        @Override
        public void start(CompletableFuture<Boolean> timer, long delayMillis) {
            timer.completeOnTimeout(true, delayMillis, TimeUnit.MILLISECONDS);
        }
    };

    /**
     * The time since some moment in the past. It never goes back.
     */
    long millis();

    /**
     * Completes a timer with true after a delay. Completing it earlier, also before this call, cancels it and frees
     * what it uses.
     */
    void start(CompletableFuture<Boolean> timer, long delayMillis);
}
