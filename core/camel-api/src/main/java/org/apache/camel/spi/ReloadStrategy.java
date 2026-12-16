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
package org.apache.camel.spi;

import org.apache.camel.CamelContextAware;
import org.apache.camel.StaticService;
import org.jspecify.annotations.Nullable;

/**
 * SPI strategy for reloading Camel at runtime when a change is detected.
 * <p>
 * A reload is triggered via {@link #onReload(Object)}, and the strategy tracks success and failure counts
 * ({@link #getReloadCounter()}, {@link #getFailedCounter()}) and the {@link #getLastError() last error}. Concrete
 * strategies target different scopes: {@link ContextReloadStrategy} reloads routes and property placeholders in the
 * running context, while {@link ResourceReloadStrategy} reloads from changed {@link Resource}s.
 * <p>
 * See <a href="https://camel.apache.org/manual/context-reload.html">Context Reload</a> in the Camel user manual.
 *
 * @see ContextReloadStrategy
 * @see ResourceReloadStrategy
 */
public interface ReloadStrategy extends StaticService, CamelContextAware {

    /**
     * Trigger reload.
     *
     * @param source source that triggers the reloading.
     */
    void onReload(Object source);

    /**
     * Trigger a reload and return whether this invocation succeeded.
     * <p>
     * The default implementation preserves compatibility with existing strategies by comparing the failure counter
     * before and after the reload. Implementations that serialize reloads should override this method and return the
     * result of the reload performed under their serialization lock. This avoids one concurrent reload's failure being
     * attributed to another caller.
     * <p>
     * The default implementation synchronizes on this strategy instance; it is not a shared or global lock.
     * Implementations that already use an internal lock, or require a different serialization policy, should override
     * this method and perform the reload and success check under their own lock.
     *
     * @param  source source that triggers the reloading.
     * @return        {@code true} when this invocation completed successfully; {@code false} otherwise.
     * @since         4.25
     */
    default boolean tryReload(Object source) {
        synchronized (this) {
            int failedBefore = getFailedCounter();
            try {
                onReload(source);
            } catch (Exception e) {
                return false;
            }
            return getFailedCounter() == failedBefore;
        }
    }

    /**
     * Number of reloads succeeded.
     */
    int getReloadCounter();

    /**
     * Number of reloads failed.
     */
    int getFailedCounter();

    /**
     * Reset the counters.
     */
    void resetCounters();

    /**
     * Gets the last error if reloading failed
     */
    @Nullable
    Exception getLastError();
}
